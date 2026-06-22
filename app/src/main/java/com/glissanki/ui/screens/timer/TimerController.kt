package com.glissanki.ui.screens.timer

import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Phases of the practice timer state machine. */
enum class TimerPhase { IDLE, PREP, RUNNING, PAUSED, COMPLETED }

private const val PREP_SECONDS = 15
private const val TICK_INTERVAL_MS = 250L

/**
 * App-scoped singleton that owns all practice timer state.
 *
 * Extracted from [com.glissanki.ui.screens.timer.TimerViewModel] so that timer state
 * survives bottom-bar tab switches. Because the controller lives in
 * [com.glissanki.di.AppContainer] (process lifetime), recreating [TimerViewModel]
 * on every tab switch is a harmless no-op — each new VM just re-references the same
 * controller instance and its already-running ticker.
 *
 * ## State machine
 * ```
 * IDLE → [start()] → PREP → (auto at 0) → RUNNING ⇄ [pause()/resume()] → PAUSED
 *                                              ↓ (at 0)
 *                                          COMPLETED
 * Any non-IDLE → [cancel()] → IDLE (no log)
 * ```
 *
 * ## Staging a scheduled task
 * Call [stageTask] (no-op unless IDLE) to pre-load a [ScheduledTask] before the user
 * taps Start. [resetToIdle] clears the staged task so the controller returns to
 * standalone mode after every completion or cancel.
 *
 * ## Timer math
 * Uses a target wall-clock epoch ([endAtMillis]) so pause/resume is accurate regardless of
 * how long the screen is hidden. [clock] is injected for testability.
 *
 * This is the natural M13 foundation: a foreground service will call the same
 * start/pause/resume actions on this controller.
 */
class TimerController(
    private val scheduleRepository: ScheduleRepository,
    private val songRepository: SongRepository,
    private val settingsRepository: SettingsRepository,
    private val completePracticeSession: CompletePracticeSessionUseCase,
    /** Injectable wall-clock supplier (ms since epoch). Defaults to System.currentTimeMillis. */
    internal val clock: () -> Long = { System.currentTimeMillis() },
    /** Coroutine scope for the ticker and init work. Defaults to an app-lifetime scope. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {

    // ─────────────────────────────────────────────────────────────────────────
    // Immutable data loaded on demand
    // ─────────────────────────────────────────────────────────────────────────

    /** The scheduled task to complete, or null for standalone mode. */
    private val _task = MutableStateFlow<ScheduledTask?>(null)
    val task: StateFlow<ScheduledTask?> = _task.asStateFlow()

    /** All active songs — used for standalone song picker. */
    val activeSongs: StateFlow<List<Song>> = songRepository.observeActiveSongs.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /** Active + retired songs by id — used by CompletionDialog for title/mastery lookup. */
    val songsById: StateFlow<Map<String, Song>> = combine(
        songRepository.observeActiveSongs,
        songRepository.observeRetiredSongs,
    ) { active, retired ->
        (active + retired).associateBy { it.id }
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    /** Live settings — used for [Settings.sessionLengthMinutes] default. */
    val settingsSnapshot: StateFlow<Settings> = settingsRepository.settings.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Settings.DEFAULT,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Timer state
    // ─────────────────────────────────────────────────────────────────────────

    private val _phase = MutableStateFlow(TimerPhase.IDLE)
    val phase: StateFlow<TimerPhase> = _phase.asStateFlow()

    /** Remaining time in the current countdown (PREP or RUNNING). 0 when IDLE/COMPLETED. */
    private val _remainingSeconds = MutableStateFlow(0)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    // ─────────────────────────────────────────────────────────────────────────
    // Standalone configuration
    // ─────────────────────────────────────────────────────────────────────────

    /** Pre-selected song id for standalone mode (null = user will pick at completion). */
    private val _selectedSongId = MutableStateFlow<String?>(null)
    val selectedSongId: StateFlow<String?> = _selectedSongId.asStateFlow()

    /** Duration chosen by the user for standalone mode. Seeded from settings once loaded. */
    private val _selectedDurationMinutes = MutableStateFlow(25)
    val selectedDurationMinutes: StateFlow<Int> = _selectedDurationMinutes.asStateFlow()

    // ─────────────────────────────────────────────────────────────────────────
    // Init — seed duration from settings (once, at first lazy creation)
    // ─────────────────────────────────────────────────────────────────────────

    init {
        scope.launch {
            _selectedDurationMinutes.value = settingsRepository.settings.first().sessionLengthMinutes
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Ticker coroutine
    // ─────────────────────────────────────────────────────────────────────────

    private var tickJob: Job? = null
    private var endAtMillis: Long = 0L

    private fun startTicking(durationSeconds: Int) {
        tickJob?.cancel()
        endAtMillis = clock() + durationSeconds * 1000L
        tickJob = scope.launch {
            while (isActive) {
                val remaining = computeRemainingSeconds(endAtMillis, clock())
                _remainingSeconds.value = remaining
                if (remaining == 0) {
                    onCountdownReachedZero()
                    break
                }
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun onCountdownReachedZero() {
        when (_phase.value) {
            TimerPhase.PREP -> {
                val mainSeconds = mainDurationSeconds()
                _phase.value = TimerPhase.RUNNING
                startTicking(mainSeconds)
            }
            TimerPhase.RUNNING -> {
                _remainingSeconds.value = 0
                _phase.value = TimerPhase.COMPLETED
            }
            else -> { /* no-op */ }
        }
    }

    private fun mainDurationSeconds(): Int {
        val t = _task.value
        return if (t != null) {
            t.songs.sumOf { it.allocatedMinutes } * 60
        } else {
            _selectedDurationMinutes.value * 60
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — task staging
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Loads and stages a scheduled task identified by [taskId] for today.
     *
     * No-op if the timer is not IDLE — call [cancel] first to discard an active session.
     * The staged task is cleared by [resetToIdle] (which runs on cancel / completion /
     * dismissal), returning the controller to standalone mode for the next session.
     */
    fun stageTask(taskId: String) {
        if (_phase.value != TimerPhase.IDLE) return
        scope.launch {
            _task.value = scheduleRepository.getTasksForDate(LocalDate.now())
                .firstOrNull { it.id == taskId }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — timer control
    // ─────────────────────────────────────────────────────────────────────────

    /** Starts the 15-second prep countdown. No-op if not IDLE. */
    fun start() {
        if (_phase.value != TimerPhase.IDLE) return
        _remainingSeconds.value = PREP_SECONDS
        _phase.value = TimerPhase.PREP
        startTicking(PREP_SECONDS)
    }

    /** Pauses the main countdown. No-op if not RUNNING. */
    fun pause() {
        if (_phase.value != TimerPhase.RUNNING) return
        tickJob?.cancel()
        _phase.value = TimerPhase.PAUSED
        // _remainingSeconds retains its last-ticked value while paused.
    }

    /** Resumes from PAUSED. No-op if not PAUSED. */
    fun resume() {
        if (_phase.value != TimerPhase.PAUSED) return
        val remaining = _remainingSeconds.value
        _phase.value = TimerPhase.RUNNING
        startTicking(remaining)
    }

    /** Cancels the timer and resets to IDLE. No practice log is written. */
    fun cancel() {
        resetToIdle()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — standalone configuration
    // ─────────────────────────────────────────────────────────────────────────

    fun selectSong(songId: String?) {
        _selectedSongId.value = songId
    }

    fun setDuration(minutes: Int) {
        _selectedDurationMinutes.value = minutes
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — completion (called from dialog confirm callbacks)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Completes a scheduled session: delegates to [CompletePracticeSessionUseCase.completeScheduled]
     * then resets to IDLE. Only valid when [task] is non-null and phase is COMPLETED.
     */
    fun completeScheduled(completions: List<SongCompletionInput>) {
        val t = _task.value ?: return
        scope.launch {
            completePracticeSession.completeScheduled(t, completions)
            resetToIdle()
        }
    }

    /**
     * Logs an unscheduled session for standalone mode: delegates to
     * [CompletePracticeSessionUseCase.logUnscheduled] then resets to IDLE.
     */
    fun logUnscheduled(
        songId: String,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelAfter: MasteryLevel,
        needsMoreFrequentPractice: Boolean,
    ) {
        scope.launch {
            completePracticeSession.logUnscheduled(
                songId = songId,
                durationMinutes = durationMinutes,
                rating = rating,
                notes = notes,
                date = LocalDate.now(),
                masteryLevelAfter = masteryLevelAfter,
                needsMoreFrequentPractice = needsMoreFrequentPractice,
            )
            resetToIdle()
        }
    }

    /** Dismisses the completion popup without writing a log. Resets to IDLE. */
    fun dismissCompletion() {
        resetToIdle()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun resetToIdle() {
        tickJob?.cancel()
        _phase.value = TimerPhase.IDLE
        _remainingSeconds.value = 0
        _task.value = null          // return to standalone mode
        _selectedSongId.value = null
    }
}
