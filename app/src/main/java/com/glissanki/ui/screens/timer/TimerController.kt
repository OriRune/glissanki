package com.glissanki.ui.screens.timer

import com.glissanki.R
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.timer.NoOpTimerCompletionAlarmScheduler
import com.glissanki.domain.timer.NoOpTimerStatePersistence
import com.glissanki.domain.timer.SavedTimerState
import com.glissanki.domain.timer.TimerCompletionAlarmScheduler
import com.glissanki.domain.timer.TimerStatePersistence
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import com.glissanki.domain.usecase.TempoMilestoneCrossing
import com.glissanki.ui.common.ActionSnackbar
import com.glissanki.ui.common.ActionableSnackbarEvents
import com.glissanki.media.RecordingManager
import com.glissanki.ui.common.applyTempoMilestoneCrossing
import com.glissanki.ui.common.resolveTempoMilestoneLabel
import com.glissanki.ui.components.CompletionForm
import com.glissanki.ui.components.CompletionRecordingActions
import com.glissanki.ui.components.UnscheduledLogForm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Phases of the practice timer state machine. */
enum class TimerPhase { IDLE, PREP, RUNNING, PAUSED, COMPLETED }

private const val PREP_SECONDS = 15
private const val TICK_INTERVAL_MS = 250L

/** Combined snapshot used to drive [TimerController.completionForm]'s open/dismiss (M37c: added
 * [sectionsBySong] alongside the pre-existing phase/task/songsById triple). */
private data class CompletionSnapshot(
    val phase: TimerPhase,
    val task: ScheduledTask?,
    val songsById: Map<String, Song>,
    val sectionsBySong: Map<String, List<Section>>,
)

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
 * ## Persistence
 * [persistence] is saved on every significant transition and cleared on [resetToIdle].
 * On [init], any previously saved snapshot is restored — so if the app process is recreated
 * (e.g. after extreme memory pressure despite the foreground service), the active timer
 * resumes from where it left off. Defaults to [NoOpTimerStatePersistence] for JVM tests.
 *
 * A COMPLETED snapshot is the one exception to "saved on transition, cleared on
 * [resetToIdle]": reaching COMPLETED (whether live via [onCountdownReachedZero] or on restore,
 * see [restorePersistedState]) still SAVES rather than clears, because the completion/
 * unscheduled-log form hasn't been submitted yet — clearing there would silently lose a
 * finished-but-unsubmitted session to a second process death (M41 step 8). It's cleared only
 * when the user actually submits or dismisses (both route through [resetToIdle]).
 *
 * ## M13 foreground service
 * [PracticeTimerService] observes [phase] and [remainingSeconds] to drive an ongoing
 * countdown notification. It calls [start]/[pause]/[resume]/[cancel] from notification
 * action PendingIntents.
 */
class TimerController(
    private val scheduleRepository: ScheduleRepository,
    private val songRepository: SongRepository,
    private val settingsRepository: SettingsRepository,
    private val completePracticeSession: CompletePracticeSessionUseCase,
    /** M37c — null in tests/callers that predate sections; empty map falls back safely, same
     * precedent as [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]. */
    private val sectionRepository: SectionRepository? = null,
    /** Persistence for cross-process survival. No-op in JVM tests. */
    private val persistence: TimerStatePersistence = NoOpTimerStatePersistence,
    /** AlarmManager-backed completion backstop (M22). No-op in JVM tests. */
    private val completionAlarm: TimerCompletionAlarmScheduler = NoOpTimerCompletionAlarmScheduler,
    /** Injectable wall-clock supplier (ms since epoch). Defaults to System.currentTimeMillis. */
    internal val clock: () -> Long = { System.currentTimeMillis() },
    /** Coroutine scope for the ticker and init work. Defaults to an app-lifetime scope. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /**
     * M40 Step 7 — captures/plays back [completionForm]'s recordings. Null in JVM tests (no
     * Android MediaRecorder there), matching [sectionRepository]'s nullable-in-tests precedent;
     * every recording action below is a no-op when null.
     */
    private val recordingManager: RecordingManager? = null,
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

    /** Active sections per song (M37c) — feeds [completionForm] so a section-targeted slot's
     * mastery dropdown seeds from the section's own current level, not the song's. */
    val sectionsBySong: StateFlow<Map<String, List<Section>>> =
        (sectionRepository?.observeActiveSectionsBySong() ?: flowOf(emptyMap())).stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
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
    // Completion dialog state (report §1.2, §4.1) — see [CompletionForm]
    // ─────────────────────────────────────────────────────────────────────────

    val completionForm = CompletionForm()

    /** Song-less "log time only" logging is supported (report §4.3 item 7) — see [UnscheduledLogForm]. */
    val unscheduledLogForm = UnscheduledLogForm()

    // ─────────────────────────────────────────────────────────────────────────
    // Tempo-milestone nudge (M38) — see TodayViewModel.tempoMilestoneEvents kdoc for why this is
    // its own channel. TimerController didn't previously own any snackbar bus of its own (unlike
    // TodayViewModel/its actionSnackbar) — this is the first Timer-tab-completion suggestion, so
    // it's added here rather than plumbed back to a caller that doesn't have one either.
    // ─────────────────────────────────────────────────────────────────────────

    private val tempoMilestoneSnackbar = ActionableSnackbarEvents()

    /** One-shot actionable Snackbar messages (M38 — "move to L4?" tempo-milestone nudge). */
    val tempoMilestoneEvents: Flow<ActionSnackbar> get() = tempoMilestoneSnackbar.events

    /** The crossing [tempoMilestoneEvents]'s most recently emitted event refers to, consumed (and
     * cleared) by [onTempoMilestoneActionPerformed]. */
    private var pendingTempoMilestoneCrossing: TempoMilestoneCrossing? = null

    // ─────────────────────────────────────────────────────────────────────────
    // Init — seed duration from settings; restore any persisted timer state
    // ─────────────────────────────────────────────────────────────────────────

    init {
        scope.launch {
            _selectedDurationMinutes.value = settingsRepository.settings.first().sessionLengthMinutes
            restorePersistedState()
        }
        // Opens [completionForm] once a scheduled COMPLETED session's songs have loaded — this
        // is the §1.2 fix for the process-death race, where `phase` can flip to COMPLETED via
        // [restorePersistedState] before [songsById] has emitted anything but the empty initial
        // value. Re-collects on every songsById update, so a slow-loading song retries the open
        // rather than falling back to a default mastery level. Closes the form outside COMPLETED
        // so a cancel/dismiss/re-stage is always reflected.
        scope.launch {
            combine(phase, task, songsById, sectionsBySong, ::CompletionSnapshot)
                .collect { snapshot ->
                    val (p, t, songs, sections) = snapshot
                    if (p == TimerPhase.COMPLETED && t != null) {
                        if (completionForm.state.value == null) completionForm.open(t, songs, sections)
                    } else {
                        completionForm.dismiss()
                    }
                }
        }
        // Opens [unscheduledLogForm] for standalone completions (task == null), same
        // wait-for-data treatment as completionForm above so a slow-loading repertoire retries
        // rather than defaulting to "log time only" purely from load timing.
        scope.launch {
            combine(phase, task, activeSongs) { p, t, songs -> Triple(p, t, songs) }
                .collect { (p, t, songs) ->
                    if (p == TimerPhase.COMPLETED && t == null) {
                        if (unscheduledLogForm.state.value == null) {
                            val selectedId = _selectedSongId.value
                            val ordered = if (selectedId != null) {
                                val selected = songs.firstOrNull { it.id == selectedId }
                                listOfNotNull(selected) + songs.filter { it.id != selectedId }
                            } else {
                                songs
                            }
                            unscheduledLogForm.open(ordered, _selectedDurationMinutes.value, selectedId)
                        }
                    } else {
                        unscheduledLogForm.dismiss()
                    }
                }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Ticker coroutine
    // ─────────────────────────────────────────────────────────────────────────

    private var tickJob: Job? = null
    private var endAtMillis: Long = 0L

    /**
     * Starts (or resumes) the ticker toward [endAt] (defaults to `now + durationSeconds`).
     * [endAt] is overridden by restore paths that want to preserve the original persisted
     * target instant rather than re-anchoring to the current wall clock.
     */
    private fun startTicking(durationSeconds: Int, endAt: Long = clock() + durationSeconds * 1000L) {
        tickJob?.cancel()
        endAtMillis = endAt
        tickJob = scope.launch {
            while (isActive) {
                val remaining = computeRemainingSeconds(endAtMillis, clock())
                _remainingSeconds.value = remaining
                if (remaining <= 0) {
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
                completionAlarm.schedule(endAtMillis)
                saveSnapshot()
            }
            TimerPhase.RUNNING -> {
                _remainingSeconds.value = 0
                _phase.value = TimerPhase.COMPLETED
                completionAlarm.cancel()
                // Persist the COMPLETED snapshot rather than clearing it — the completion/
                // unscheduled-log form hasn't been submitted yet, so a process death right now
                // must still be recoverable (M41 step 8, see class kdoc "Persistence").
                saveSnapshot()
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
     * Loads and stages a scheduled task identified by [taskId] for [date].
     *
     * [date] is passed in by the caller (rather than read from [LocalDate.now] here) so it
     * matches whatever date the caller's own task list is showing — important across a
     * midnight rollover, where a live `now()` read here could resolve a different date than
     * the list the user staged the task from (report §4.2).
     *
     * No-op if the timer is not IDLE — call [cancel] first to discard an active session.
     * The staged task is cleared by [resetToIdle] (which runs on cancel / completion /
     * dismissal), returning the controller to standalone mode for the next session.
     */
    fun stageTask(taskId: String, date: LocalDate) {
        if (_phase.value != TimerPhase.IDLE) return
        scope.launch {
            _task.value = scheduleRepository.getTasksForDate(date)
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
        saveSnapshot()
    }

    /** Pauses the main countdown. No-op if not RUNNING. */
    fun pause() {
        if (_phase.value != TimerPhase.RUNNING) return
        tickJob?.cancel()
        _phase.value = TimerPhase.PAUSED
        completionAlarm.cancel()
        // _remainingSeconds retains its last-ticked value while paused.
        saveSnapshot()
    }

    /** Resumes from PAUSED. No-op if not PAUSED. */
    fun resume() {
        if (_phase.value != TimerPhase.PAUSED) return
        val remaining = _remainingSeconds.value
        _phase.value = TimerPhase.RUNNING
        startTicking(remaining)
        completionAlarm.schedule(endAtMillis)
        saveSnapshot()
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
     * Completes the scheduled session currently open in [completionForm]: delegates to
     * [CompletePracticeSessionUseCase.completeScheduled] then resets to IDLE. Only valid when
     * [completionForm] is open (phase COMPLETED, task non-null, songs loaded).
     */
    fun completeScheduled() {
        val t = completionForm.currentTask() ?: return
        val completions = completionForm.toInputs()
        recordingManager?.stopRecording()
        recordingManager?.stopPlayback()
        scope.launch {
            val crossings = completePracticeSession.completeScheduled(t, completions)
            resetToIdle()
            emitTempoMilestoneSnackbar(crossings)
        }
    }

    /**
     * Surfaces the first M38 tempo-milestone [crossings] entry (if any) as an actionable
     * suggestion snackbar — mirrors [com.glissanki.ui.screens.today.TodayViewModel]'s own
     * `emitTempoMilestoneSnackbar`. Only the first (one snackbar at a time); no-ops if the
     * crossing's song/section can no longer be resolved to a label.
     */
    private fun emitTempoMilestoneSnackbar(crossings: List<TempoMilestoneCrossing>) {
        val crossing = crossings.firstOrNull() ?: return
        val label = resolveTempoMilestoneLabel(crossing, songsById.value, sectionsBySong.value) ?: return
        pendingTempoMilestoneCrossing = crossing
        tempoMilestoneSnackbar.tryEmit(
            ActionSnackbar(
                messageResId = R.string.today_tempo_milestone_snackbar,
                actionResId = R.string.today_tempo_milestone_action,
                messageArgs = listOf(label),
            )
        )
    }

    /**
     * Applies the mastery bump [emitTempoMilestoneSnackbar]'s last-emitted event suggested — only
     * called when the user taps the snackbar's action button (suggest, never auto-apply). No-op
     * if there's no pending crossing.
     */
    fun onTempoMilestoneActionPerformed() {
        val crossing = pendingTempoMilestoneCrossing ?: return
        pendingTempoMilestoneCrossing = null
        scope.launch {
            applyTempoMilestoneCrossing(crossing, songRepository, sectionRepository)
        }
    }

    /**
     * Logs the session currently open in [unscheduledLogForm] for standalone mode: delegates to
     * [CompletePracticeSessionUseCase.logUnscheduled] then resets to IDLE. `songId` is null for
     * a song-less "log time only" session (report §4.3 item 7). Also surfaces the M38
     * tempo-milestone nudge via [emitTempoMilestoneSnackbar], mirroring [completeScheduled].
     */
    fun confirmLogUnscheduled() {
        val s = unscheduledLogForm.state.value ?: return
        scope.launch {
            val crossings = completePracticeSession.logUnscheduled(
                songId = s.selectedSongId,
                durationMinutes = s.durationMinutes,
                rating = s.rating,
                notes = s.notes,
                date = LocalDate.now(),
                masteryLevelAfter = s.mastery,
                needsMoreFrequentPractice = s.needsMoreFrequentPractice,
                achievedTempoBpm = s.achievedTempoBpm,
            )
            resetToIdle()
            emitTempoMilestoneSnackbar(crossings)
        }
    }

    /** Dismisses the completion popup without writing a log. Resets to IDLE. */
    fun dismissCompletion() {
        // Cleans up any recording(s) captured this session BEFORE resetToIdle clears the task
        // (which asynchronously dismisses [completionForm] via the reactive collector in [init])
        // — see [CompletionRecordingActions.dismiss]'s kdoc for why this matters (M40 Step 7).
        recordingManager?.let { rm ->
            completionForm.recordingIdsWithRecordings().forEach { rm.deleteRecording(it) }
            rm.stopRecording()
            rm.stopPlayback()
        }
        resetToIdle()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Completion-dialog recording controls (M40 Step 7) — see [CompletionRecordingActions]
    // ─────────────────────────────────────────────────────────────────────────

    fun startRecording(songId: String, sectionId: String?) {
        recordingManager?.let { CompletionRecordingActions.start(completionForm, it, songId, sectionId) }
    }

    fun stopRecording(songId: String, sectionId: String?) {
        recordingManager?.let { CompletionRecordingActions.stop(completionForm, it, songId, sectionId) }
    }

    fun playRecording(songId: String, sectionId: String?) {
        recordingManager?.let { CompletionRecordingActions.play(completionForm, it, songId, sectionId) }
    }

    fun stopRecordingPlayback(songId: String, sectionId: String?) {
        recordingManager?.let { CompletionRecordingActions.stopPlayback(completionForm, it, songId, sectionId) }
    }

    fun deleteRecording(songId: String, sectionId: String?) {
        recordingManager?.let { CompletionRecordingActions.delete(completionForm, it, songId, sectionId) }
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
        completionAlarm.cancel()
        scope.launch { persistence.clear() }
    }

    /**
     * Saves the current timer state for cross-process restoration. Fire-and-forget.
     *
     * [taskSongIdsOverride] / [mainDurationMinutesOverride], when non-null, replace the
     * values normally derived from live state (`_task`/`mainDurationSeconds()`) — used by
     * the expired-RUNNING restore path (review fix), which reaches COMPLETED with `_task`
     * possibly still null (unresolved) and must not let that null derivation clobber the
     * already-persisted recovery keys with empty/wrong values.
     */
    private fun saveSnapshot(
        taskSongIdsOverride: List<String>? = null,
        mainDurationMinutesOverride: Int? = null,
    ) {
        scope.launch {
            persistence.save(
                SavedTimerState(
                    phaseName = _phase.value.name,
                    endAtMillis = endAtMillis,
                    remainingSeconds = _remainingSeconds.value,
                    taskId = _task.value?.id,
                    selectedSongId = _selectedSongId.value,
                    selectedDurationMinutes = _selectedDurationMinutes.value,
                    // M41 step 8 — re-resolution key + fallback duration for a COMPLETED
                    // snapshot whose taskId no longer resolves; see [SavedTimerState] kdoc.
                    taskSongIds = taskSongIdsOverride
                        ?: _task.value?.songs?.map { it.songId }.orEmpty(),
                    mainDurationMinutes = mainDurationMinutesOverride
                        ?: (mainDurationSeconds() / 60),
                )
            )
        }
    }

    /**
     * Restores a previously persisted timer state. Called from [init].
     *
     * For RUNNING: recomputes remaining from [SavedTimerState.endAtMillis] vs current wall
     * clock. If the target time has already passed, enters COMPLETED (the session ran out
     * while the process was dead) — this is a real result the user practiced toward — and
     * saves that COMPLETED snapshot rather than clearing (M41 step 8, see below). Runs the
     * same [resolveCompletedRestore] re-resolution as the COMPLETED branch first (review
     * fix) so the snapshot it saves carries real recovery keys rather than ones derived
     * from a possibly-null `_task`.
     *
     * For PREP: if the 15-second prep window has already elapsed, the user never saw the
     * session start, so restoring straight into COMPLETED would fabricate a session that
     * was never practiced. Instead this transitions into RUNNING with the full main
     * duration, i.e. the countdown begins fresh from restore (M22 fix — was previously
     * jumping to COMPLETED like an expired RUNNING session).
     *
     * For PAUSED: restores [SavedTimerState.remainingSeconds] directly (endAtMillis is stale).
     *
     * For COMPLETED (M41 step 8): the session already finished but wasn't submitted before the
     * process died. [taskId] was already re-attempted above; [resolveCompletedRestore] re-resolves
     * by [SavedTimerState.taskSongIds] if that still didn't resolve (the daily-schedule
     * recalculation re-mints task ids on every completion) — the first SCHEDULED task for today
     * whose song-id set matches, same philosophy as [PlayerModeController]'s own song-id
     * re-resolution. If the task remains unresolvable (e.g. it was itself completed/removed on a
     * previous day), the task is left null so [init]'s reactive collector opens
     * [unscheduledLogForm] instead, seeded with [SavedTimerState.mainDurationMinutes] so the
     * recovered log still carries the real practiced duration. Persistence is NOT cleared here —
     * only [resetToIdle] (submit/dismiss) clears a COMPLETED snapshot.
     */
    private suspend fun restorePersistedState() {
        val saved = persistence.load() ?: return
        val restoredPhase = runCatching { TimerPhase.valueOf(saved.phaseName) }
            .getOrDefault(TimerPhase.IDLE)

        // Restore standalone configuration regardless of phase.
        _selectedSongId.value = saved.selectedSongId
        _selectedDurationMinutes.value = saved.selectedDurationMinutes

        // Restore staged task if any.
        val taskId = saved.taskId
        if (taskId != null) {
            _task.value = scheduleRepository.getTasksForDate(LocalDate.now())
                .firstOrNull { it.id == taskId }
        }

        when (restoredPhase) {
            TimerPhase.PREP -> {
                val remaining = computeRemainingSeconds(saved.endAtMillis, clock())
                if (remaining <= 0) {
                    _phase.value = TimerPhase.RUNNING
                    startTicking(mainDurationSeconds())
                    completionAlarm.schedule(endAtMillis)
                    saveSnapshot()
                } else {
                    _remainingSeconds.value = remaining
                    _phase.value = TimerPhase.PREP
                    startTicking(remaining, endAt = saved.endAtMillis)
                }
            }
            TimerPhase.RUNNING -> {
                val remaining = computeRemainingSeconds(saved.endAtMillis, clock())
                if (remaining <= 0) {
                    // The session expired while the process was dead → complete immediately,
                    // and persist that COMPLETED snapshot (M41 step 8) rather than clearing —
                    // a second process death before the form is submitted must still restore.
                    // Re-resolve first (review fix) so a stale taskId doesn't silently drop into
                    // "no task" — and pass the *saved* recovery keys through to saveSnapshot
                    // explicitly, since _task may still be null here (unresolvable) and must not
                    // be allowed to derive an empty taskSongIds/wrong mainDurationMinutes.
                    resolveCompletedRestore(saved)
                    endAtMillis = saved.endAtMillis
                    _remainingSeconds.value = 0
                    _phase.value = TimerPhase.COMPLETED
                    completionAlarm.cancel()
                    saveSnapshot(
                        taskSongIdsOverride = saved.taskSongIds,
                        mainDurationMinutesOverride = saved.mainDurationMinutes,
                    )
                } else {
                    _remainingSeconds.value = remaining
                    _phase.value = TimerPhase.RUNNING
                    startTicking(remaining, endAt = saved.endAtMillis)
                    // Re-establish the alarm on this (possibly fresh) process instance —
                    // idempotent: same PendingIntent request code + FLAG_UPDATE_CURRENT.
                    completionAlarm.schedule(endAtMillis)
                }
            }
            TimerPhase.PAUSED -> {
                _remainingSeconds.value = saved.remainingSeconds
                _phase.value = TimerPhase.PAUSED
            }
            TimerPhase.COMPLETED -> {
                resolveCompletedRestore(saved)
                _remainingSeconds.value = 0
                _phase.value = TimerPhase.COMPLETED
                // Not cleared — only [resetToIdle] (submit/dismiss) clears a COMPLETED snapshot.
            }
            TimerPhase.IDLE -> {
                // IDLE snapshots should not exist (persistence is cleared on this transition),
                // but if found, clear it and stay IDLE.
                persistence.clear()
            }
        }
    }

    /**
     * Re-resolves [SavedTimerState.taskId] by song-id set among today's SCHEDULED tasks when
     * the by-id lookup in [restorePersistedState] came up empty, and seeds
     * [_selectedDurationMinutes] from [SavedTimerState.mainDurationMinutes] when the task
     * remains unresolvable. Shared by the COMPLETED branch and the "expired while process
     * dead" RUNNING branch of [restorePersistedState] — both land in COMPLETED and need the
     * same recovery-key re-resolution (review fix; previously only the COMPLETED branch did
     * this, so the expired-RUNNING path could save a COMPLETED snapshot with the task/duration
     * recovery keys silently destroyed).
     */
    private suspend fun resolveCompletedRestore(saved: SavedTimerState) {
        // Re-resolve by song-id set if the by-id lookup above came up empty — the daily
        // recalculation re-mints task ids on every completion, so a task id captured
        // before this process died is not trustworthy (M41 step 8, see kdoc above).
        if (_task.value == null && saved.taskId != null && saved.taskSongIds.isNotEmpty()) {
            val wantedSongIds = saved.taskSongIds.toSet()
            _task.value = scheduleRepository.getTasksForDate(LocalDate.now())
                .firstOrNull {
                    it.status == ScheduledTaskStatus.SCHEDULED &&
                        it.songs.map { s -> s.songId }.toSet() == wantedSongIds
                }
        }
        if (_task.value == null && saved.mainDurationMinutes > 0) {
            // Unresolvable task (e.g. completed/removed on a previous day) → the
            // reactive collector in [init] falls back to [unscheduledLogForm]; seed it
            // with the real practiced duration instead of losing it.
            _selectedDurationMinutes.value = saved.mainDurationMinutes
        }
    }
}
