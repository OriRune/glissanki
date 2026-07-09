package com.glissanki.ui.screens.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.di.MarkPracticedRequestBus
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.PerformanceRamp
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.ScheduledSessionDraft
import com.glissanki.domain.scheduler.SchedulerInput
import com.glissanki.domain.scheduler.SongPriorityScore
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import com.glissanki.domain.usecase.RestTokenLogic
import com.glissanki.domain.usecase.ScheduleRecalculator
import com.glissanki.domain.usecase.StreakCalculator
import com.glissanki.domain.usecase.TempoMilestoneCrossing
import com.glissanki.ui.common.ActionSnackbar
import com.glissanki.ui.common.ActionableSnackbarEvents
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.common.applyTempoMilestoneCrossing
import com.glissanki.ui.common.resolveTempoMilestoneLabel
import com.glissanki.media.RecordingManager
import com.glissanki.ui.components.CompletionForm
import com.glissanki.ui.components.CompletionRecordingActions
import com.glissanki.ui.components.EditLogForm
import com.glissanki.ui.components.EditLogRecordingActions
import com.glissanki.ui.components.UnscheduledLogForm
import com.glissanki.ui.screens.timer.PlayerModeController
import com.glissanki.ui.screens.timer.TimerController
import com.glissanki.ui.screens.timer.TimerPhase
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * ViewModel for the Today screen.
 *
 * Owns three categories of state:
 * 1. **Global** — streak, active songs lookup map, settings snapshot.
 * 2. **Per-day** — [tasksFor]/[logsFor] return Flows the UI subscribes to per page;
 *    [forecastFor] is a suspend function called via `produceState` for future pages.
 * 3. **Actions** — complete/defer/skip a session, add sessions, log unscheduled practice.
 *
 * [today] is a reactive [StateFlow] (report §4.2, M28): it's refreshed on lifecycle-resume via
 * [refreshDate] and by an internal midnight ticker, so an app left open across midnight rolls
 * over to the new day without needing a relaunch. All internal reads use `today.value` at the
 * point of use (never captured once), so writes and lookups always target the live date.
 *
 * All write actions are fire-and-forget via [viewModelScope]; the UI reacts to the updated
 * Flows rather than waiting on return values.
 */
class TodayViewModel(
    private val scheduleRepository: ScheduleRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val songRepository: SongRepository,
    private val settingsRepository: SettingsRepository,
    private val practiceScheduler: PracticeScheduler,
    private val completePracticeSession: CompletePracticeSessionUseCase,
    private val timerController: TimerController,
    private val playerModeController: PlayerModeController,
    private val setlistRepository: SetlistRepository,
    private val sectionRepository: SectionRepository,
    private val markPracticedRequestBus: MarkPracticedRequestBus,
    /** M40 Step 7 — captures/plays back the completion and edit-log dialogs' recordings. */
    private val recordingManager: RecordingManager,
    /** M41 Step 1 — requests a recalc on midnight rollover while the screen is open. */
    private val scheduleRecalculator: ScheduleRecalculator,
) : ViewModel() {

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

    private val actionSnackbar = ActionableSnackbarEvents()

    /** One-shot actionable Snackbar messages (M34 — "Running short today" undo). */
    val actionEvents: Flow<ActionSnackbar> get() = actionSnackbar.events

    private val deferSnackbar = ActionableSnackbarEvents()

    /**
     * One-shot actionable Snackbar messages (M41 step 3 — "Session deferred" undo). Kept on its
     * own channel rather than [actionSnackbar] for the same reason [tempoMilestoneSnackbar] is
     * split out below — [actionSnackbar]'s collector unconditionally maps every action tap to
     * [undoRunningShort].
     */
    val deferEvents: Flow<ActionSnackbar> get() = deferSnackbar.events

    /**
     * Separate channel (M38 tempo-milestone nudge) rather than overloading [actionSnackbar] —
     * same rationale as [ActionableSnackbarEvents]'s own kdoc for why it's split from
     * [SnackbarEvents]: a shared channel would force the screen to disambiguate "which action did
     * the user just tap" from an otherwise-identical [ActionSnackbar] payload.
     */
    private val tempoMilestoneSnackbar = ActionableSnackbarEvents()

    /** One-shot actionable Snackbar messages (M38 — "move to L4?" tempo-milestone nudge). */
    val tempoMilestoneEvents: Flow<ActionSnackbar> get() = tempoMilestoneSnackbar.events

    /** The crossing [tempoMilestoneEvents]'s most recently emitted event refers to, consumed (and
     * cleared) by [onTempoMilestoneActionPerformed]. */
    private var pendingTempoMilestoneCrossing: TempoMilestoneCrossing? = null

    private val _today = MutableStateFlow(LocalDate.now())

    /** The current date, refreshed on resume and at each local midnight (see class KDoc). */
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /** Re-reads the clock. Call from the screen on lifecycle RESUME. */
    fun refreshDate() {
        _today.value = LocalDate.now()
    }

    init {
        viewModelScope.launch {
            while (true) {
                val now = LocalDateTime.now()
                val nextMidnight = now.toLocalDate().plusDays(1).atTime(LocalTime.MIDNIGHT)
                delay(ChronoUnit.MILLIS.between(now, nextMidnight))
                _today.value = LocalDate.now()
                // M41 step 1: also covers an app left open across midnight -- otherwise today's
                // SCHEDULED tasks would only repopulate on the next data write.
                scheduleRecalculator.request("midnight")
            }
        }
    }

    /**
     * Consumes the "Mark practiced" notification action (M39 step 4): on each
     * [MarkPracticedRequestBus] event, opens [completionForm] for today's first pending
     * (SCHEDULED) task. Does nothing if there is none (everything already completed, or nothing
     * scheduled today) — see [onMarkPracticedRequested].
     */
    init {
        viewModelScope.launch {
            markPracticedRequestBus.events.collect { onMarkPracticedRequested() }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Global state
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Current practice streak — consecutive scheduled practice days (per settings) with ≥1 log.
     * Non-practice and vacation days are skipped; today unpracticed does not break the streak.
     *
     * M39 step 2 (redesigned) — the displayed value is simply [StreakCalculator.currentStreak]
     * with [Settings.restTokenForgivenDates] passed straight through as `forgivenGapDates`; no
     * dual "with/without token" computation needed anymore (see [RestTokenLogic]'s kdoc for why
     * the earlier weekly-counter design was self-defeating). Separately, this also detects and
     * grants a NEW forgivable gap (if any) via [SettingsRepository.grantRestTokenIfEligible] — a
     * durable, one-time grant, bounded to at most the CURRENT week's gap (see
     * [RestTokenLogic.findGapNeedingForgiveness]'s kdoc: this bound is what prevents this
     * `combine` block re-running on every grant — since granting writes to `settings`, which this
     * block observes — from cascading through the user's entire historical gap backlog in one
     * burst). The NEXT `settings` emission then includes the granted date in
     * `restTokenForgivenDates`, so this same `currentStreak` call naturally (and permanently)
     * reports the longer, forgiven streak from then on — no reversion.
     */
    val streak: StateFlow<Int> = combine(
        practiceLogRepository.observeAllLogs,
        settingsRepository.settings,
        today,
    ) { logs, settings, today ->
        val practicedDates = logs.map { it.practiceDate }.toSet()
        val displayedStreak = StreakCalculator.currentStreak(
            practicedDates = practicedDates,
            practiceDays = settings.practiceDays,
            today = today,
            vacationEnabled = settings.vacationModeEnabled,
            vacationStart = settings.vacationStartDate,
            vacationEnd = settings.vacationEndDate,
            forgivenGapDates = settings.restTokenForgivenDates,
        )
        settingsRepository.grantRestTokenIfEligible(
            practicedDates = practicedDates,
            practiceDays = settings.practiceDays,
            today = today,
            vacationEnabled = settings.vacationModeEnabled,
            vacationStart = settings.vacationStartDate,
            vacationEnd = settings.vacationEndDate,
            existingForgivenDates = settings.restTokenForgivenDates,
        )
        displayedStreak
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0,
    )

    /**
     * Rest tokens available this week (0 or 1) — surfaced next to the streak flame chip (M39
     * step 2) so the user can see a safety net exists before they need it. 1 iff there is
     * currently a gap that COULD be forgiven ([RestTokenLogic.findGapNeedingForgiveness] is
     * non-null) AND a token can still be granted for that gap's week
     * ([RestTokenLogic.canGrantTokenForWeek]) — i.e. a token hasn't already been spent this week
     * and there's something for it to do. Otherwise 0 (including the case where a token was
     * already spent this week, or there's no gap in the streak at all right now).
     */
    val restTokensAvailable: StateFlow<Int> = combine(
        practiceLogRepository.observeAllLogs,
        settingsRepository.settings,
        today,
    ) { logs, settings, today ->
        val practicedDates = logs.map { it.practiceDate }.toSet()
        val gapNeedingForgiveness = RestTokenLogic.findGapNeedingForgiveness(
            practicedDates = practicedDates,
            practiceDays = settings.practiceDays,
            today = today,
            vacationEnabled = settings.vacationModeEnabled,
            vacationStart = settings.vacationStartDate,
            vacationEnd = settings.vacationEndDate,
            existingForgivenDates = settings.restTokenForgivenDates,
        )
        val available = gapNeedingForgiveness != null &&
            RestTokenLogic.canGrantTokenForWeek(settings.restTokenForgivenDates, RestTokenLogic.weekStartOf(gapNeedingForgiveness))
        if (available) 1 else 0
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0,
    )

    /**
     * All active songs — used by the "Add custom song" picker.
     */
    val activeSongs: StateFlow<List<Song>> = songRepository.observeActiveSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /**
     * All songs (active + retired) indexed by id — used for title lookup on tasks and logs,
     * including retired songs that may appear in historical records.
     */
    val songsById: StateFlow<Map<String, Song>> = combine(
        songRepository.observeActiveSongs,
        songRepository.observeRetiredSongs,
    ) { active, retired ->
        (active + retired).associateBy { it.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    /**
     * Live settings snapshot — used by the UI for session length defaults and other display.
     */
    val settingsSnapshot: StateFlow<Settings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Settings.DEFAULT,
    )

    /**
     * Nearest upcoming performance date per song (M36b) — used to render "Recital in N days"
     * chips on task rows. Re-reduced against [today] so a midnight rollover shifts the window.
     */
    val performanceDatesBySong: StateFlow<Map<String, LocalDate>> = combine(
        setlistRepository.observeUpcomingPerformanceDateRows(),
        today,
    ) { rows, today -> PerformanceRamp.nearestUpcomingBySong(rows, today) }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    /**
     * Active sections per song (M37b), for task rows to resolve a section-targeted allocation's
     * name — surfaced separately, same rationale as [performanceDatesBySong].
     */
    val sectionsBySong: StateFlow<Map<String, List<Section>>> = sectionRepository.observeActiveSectionsBySong()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
        )

    // ─────────────────────────────────────────────────────────────────────────
    // Completion dialog state (report §1.2, §4.1) — see [CompletionForm]
    // ─────────────────────────────────────────────────────────────────────────

    val completionForm = CompletionForm()

    // ─────────────────────────────────────────────────────────────────────────
    // Unscheduled-log dialog state (report §4.1, §4.3 item 7) — see [UnscheduledLogForm]
    // ─────────────────────────────────────────────────────────────────────────

    val unscheduledLogForm = UnscheduledLogForm()

    /** Opens [unscheduledLogForm], defaulting duration from [settingsSnapshot]. */
    fun requestLogUnscheduled() {
        unscheduledLogForm.open(activeSongs.value, settingsSnapshot.value.sessionLengthMinutes)
    }

    /** Logs the session currently open in [unscheduledLogForm] for [date], then closes it. */
    fun confirmLogUnscheduled(date: LocalDate) {
        val s = unscheduledLogForm.state.value ?: return
        logUnscheduledPractice(
            songId = s.selectedSongId,
            durationMinutes = s.durationMinutes,
            rating = s.rating,
            notes = s.notes,
            date = date,
            masteryLevelAfter = s.mastery,
            needsMoreFrequentPractice = s.needsMoreFrequentPractice,
            achievedTempoBpm = s.achievedTempoBpm,
        )
        unscheduledLogForm.dismiss()
    }

    /** Closes [unscheduledLogForm] without writing anything. */
    fun dismissLogUnscheduled() {
        unscheduledLogForm.dismiss()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Edit-log dialog state (report §4.1) — see [EditLogForm]
    // ─────────────────────────────────────────────────────────────────────────

    val editLogForm = EditLogForm()

    fun requestEditLog(log: PracticeLog) {
        // M40 Step 7 playback-safety: seed from an actual file-existence check, not the
        // (possibly stale) stored flag — see RecordingManager.hasRecordingFile's kdoc.
        editLogForm.open(log, hasRecording = recordingManager.hasRecordingFile(log.id))
    }

    /** Saves the log currently open in [editLogForm], then closes it. */
    fun confirmEditLog() {
        val log = editLogForm.toLog() ?: return
        recordingManager.stopRecording()
        recordingManager.stopPlayback()
        editPracticeLog(log)
        editLogForm.dismiss()
    }

    /** Deletes the log currently open in [editLogForm], then closes it. */
    fun confirmDeleteLog() {
        val id = editLogForm.state.value?.log?.id ?: return
        deletePracticeLog(id)
        editLogForm.dismiss()
    }

    /** Closes [editLogForm] without saving. */
    fun dismissEditLog() {
        EditLogRecordingActions.dismiss(editLogForm, recordingManager)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Edit-log recording controls (M40 Step 7) — see [EditLogRecordingActions]
    // ─────────────────────────────────────────────────────────────────────────

    fun startEditLogRecording() = EditLogRecordingActions.start(editLogForm, recordingManager)
    fun stopEditLogRecording() = EditLogRecordingActions.stop(editLogForm, recordingManager)
    fun playEditLogRecording() = EditLogRecordingActions.play(editLogForm, recordingManager)
    fun stopEditLogPlayback() = EditLogRecordingActions.stopPlayback(editLogForm, recordingManager)
    fun deleteEditLogRecording() = EditLogRecordingActions.delete(editLogForm, recordingManager)

    // ─────────────────────────────────────────────────────────────────────────
    // Timer bridge — delegates to the app-scoped TimerController singleton
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Current timer phase — collected by TodayScreen to decide whether to show a warning
     * dialog when the user tries to start a new timer while one is already active.
     */
    val timerPhase: StateFlow<TimerPhase> get() = timerController.phase

    /**
     * Stages a scheduled task in the controller so the Timer screen can immediately display
     * its song list and duration when the user navigates to that tab.
     * No-op if a timer is already running (IDLE guard is in the controller).
     */
    fun stageTimerTask(taskId: String) = timerController.stageTask(taskId, today.value)

    /** Cancels the active timer without writing a log. Called before staging a new task. */
    fun cancelActiveTimer() = timerController.cancel()

    /**
     * Starts player mode (M39 step 6b — "Start today's practice"): captures [songIds] (already
     * ordered by the caller — [TodayScreen] derives them from the same `scheduledTasks` ordering
     * it already renders, one song id per task) and hands them to the app-scoped
     * [playerModeController], mirroring how [stageTimerTask]/[cancelActiveTimer] above already
     * bridge straight to the app-scoped [timerController] singleton rather than routing through
     * [com.glissanki.ui.screens.timer.TimerViewModel].
     *
     * [songIds] are SONG ids, not task ids (M39 step 6c fix) — a [ScheduledTask.id] is not stable
     * across a player-mode run ([com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] can
     * re-mint a fresh one mid-walk), so [playerModeController] re-resolves each song's current task
     * fresh immediately before staging it rather than trusting an id captured here.
     *
     * No-ops (gracefully — no crash, no player-mode walk with an empty/blocked queue) if [songIds]
     * is empty (nothing to play) or a timer session is already active ([TimerPhase] != IDLE):
     * [PlayerModeController.start] would otherwise mark itself active and then silently skip
     * every queued id in turn (each [TimerController.stageTask] call inside it is itself a no-op
     * while non-IDLE) until the queue is exhausted, ending player mode having done nothing except
     * leave the already-running session untouched — better to just not start at all.
     */
    fun startPlayerMode(songIds: List<String>) {
        if (songIds.isEmpty() || timerController.phase.value != TimerPhase.IDLE) return
        playerModeController.start(songIds, today.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Per-day data
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Scheduled (and historical) tasks for [date].
     *
     * For today: SCHEDULED tasks plus any COMPLETED / DEFERRED / MISSED / CANCELLED records.
     * For past days: only historical records (COMPLETED / DEFERRED / MISSED / CANCELLED) survive,
     * since [RecalculateTodayScheduleUseCase] only ever writes SCHEDULED tasks for today.
     */
    fun tasksFor(date: LocalDate): Flow<List<ScheduledTask>> =
        scheduleRepository.observeTasksForDate(date)

    /** Practice logs for [date], newest-first. */
    fun logsFor(date: LocalDate): Flow<List<PracticeLog>> =
        practiceLogRepository.observeLogsByDate(date)

    /**
     * Forecasted sessions for a future [date].
     *
     * Builds a [SchedulerInput] snapshot and runs [PracticeScheduler.generateForecast] from
     * [today] to [date], returning the matching [ForecastDay.sessions]. Returns an empty list
     * on non-practice or vacation days.
     *
     * This is a suspend function — callers should invoke it via `produceState` so it doesn't
     * block the composition. The scheduler compute runs on [Dispatchers.Default] (report §4.2,
     * mirrors [com.glissanki.ui.screens.scheduling.SchedulingViewModel]'s `flowOn(Dispatchers.Default)`)
     * so it never blocks the main thread.
     */
    suspend fun forecastFor(date: LocalDate): List<ScheduledSessionDraft> = withContext(Dispatchers.Default) {
        val today = today.value
        val daysBetween = ChronoUnit.DAYS.between(today, date).toInt()
        if (daysBetween <= 0) return@withContext emptyList()
        val input = buildSchedulerInput(today) ?: return@withContext emptyList()
        val forecast = practiceScheduler.generateForecast(
            input = input,
            startDate = today,
            days = daysBetween + 1,
        )
        forecast.find { it.date == date }?.sessions ?: emptyList()
    }

    /**
     * Priority-score decomposition for [songIds] as of [today] (M32, "why is this here today?").
     *
     * Reuses the same [SchedulerInput] snapshot machinery as [forecastFor] and
     * [addNextRecommended]; scores always reflect today's real state (not a forecast), matching
     * what [PracticeScheduler.generateTodaySchedule] actually based its decision on.
     */
    suspend fun explainScores(songIds: List<String>): Map<String, SongPriorityScore> =
        withContext(Dispatchers.Default) {
            val today = today.value
            val input = buildSchedulerInput(today) ?: return@withContext emptyMap()
            practiceScheduler.calculatePriorityScores(input, today)
                .filter { it.songId in songIds }
                .associateBy { it.songId }
        }

    /**
     * Due songs for [date] that didn't fit today's time/session budget (M34) — the scheduler
     * already excluded them from [PracticeScheduler.generateTodaySchedule]'s accepted drafts, so
     * this recomputes the full priority list and subtracts whatever actually got a
     * SCHEDULED/COMPLETED task, surfacing the rest as a labeled "over budget · optional" bucket.
     */
    suspend fun overflowFor(date: LocalDate): List<SongPriorityScore> = withContext(Dispatchers.Default) {
        val input = buildSchedulerInput(date) ?: return@withContext emptyList()
        val scores = practiceScheduler.calculatePriorityScores(input, date)
        val scheduledOrCompletedIds = scheduleRepository.getTasksForDate(date)
            .filter { it.status == ScheduledTaskStatus.SCHEDULED || it.status == ScheduledTaskStatus.COMPLETED }
            .flatMap { it.songs.map { s -> s.songId } }
            .toSet()
        scores.filter { it.isDue && it.songId !in scheduledOrCompletedIds }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Actions
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Opens [completionForm] for [task]. No-ops (leaves the dialog closed) if any of the task's
     * songs hasn't loaded into [songsById] yet — see [CompletionForm.open] (report §1.2 fix).
     */
    fun requestCompletion(task: ScheduledTask) {
        completionForm.open(task, songsById.value, sectionsBySong.value)
    }

    /**
     * Finds today's first pending (SCHEDULED) task and opens [completionForm] for it — the
     * "Mark practiced" notification action (M39 step 4) and widget tap-through (M39 step 5c).
     * "Pending" matches [TodayScreen]'s own `scheduledTasks` bucketing (status == SCHEDULED;
     * COMPLETED/DEFERRED/MISSED/CANCELLED are all already resolved). No-ops gracefully if there
     * is none, mirroring [buildSchedulerInput]'s `runCatching` idiom so a transient DB read
     * failure can't crash the app from a notification/widget-triggered background call.
     *
     * On a cold start (app process not yet running when the notification/widget tap arrives),
     * this collector — started from [ViewModel] construction — can run before [songsById] (a
     * `WhileSubscribed` `StateFlow`) has picked up its first subscriber-driven emission from
     * Room, so `songsById.value` may still be its empty initial snapshot. [CompletionForm.open]
     * already documents the contract for this: it refuses to open and "the caller should keep
     * the dialog closed and retry once song data has loaded" — the `withTimeoutOrNull` below is
     * that retry, bounded so a task referencing a song that can never resolve (e.g. deleted
     * after scheduling) can't suspend this coroutine forever; [requestCompletion] still no-ops
     * exactly as before if the timeout elapses.
     */
    private fun onMarkPracticedRequested() {
        viewModelScope.launch {
            val pending = runCatching { scheduleRepository.getTasksForDate(today.value) }
                .getOrNull()
                ?.firstOrNull { it.status == ScheduledTaskStatus.SCHEDULED }
                ?: return@launch
            withTimeoutOrNull(5_000) {
                songsById.first { loaded -> pending.songs.all { it.songId in loaded } }
            }
            requestCompletion(pending)
        }
    }

    /**
     * Completes the scheduled session currently open in [completionForm]: creates one
     * [PracticeLog] per song slot, updates mastery when changed (via [createPracticeLog]'s
     * side-effect which inserts a [MasteryHistoryEntry] with source PRACTICE_COMPLETION), updates
     * NMFP when changed (via [SongRepository.updateSong]), then marks the task COMPLETED.
     *
     * Ordering is important to avoid a duplicate history entry:
     * 1. [createPracticeLog] — writes the log, mastery history, and the song's `masteryLevel`.
     * 2. Re-fetch the song (`getSong`) so its `masteryLevel` is already the new value.
     * 3. [updateSong] with `needsMoreFrequentPractice` changed — since mastery matches, no
     *    spurious `MANUAL_SONG_DETAIL_CHANGE` entry is created. Skipped when NMFP is unchanged.
     */
    fun confirmCompletion() {
        val task = completionForm.currentTask() ?: return
        val completions = completionForm.toInputs()
        recordingManager.stopRecording()
        recordingManager.stopPlayback()
        viewModelScope.launch {
            try {
                val crossings = completePracticeSession.completeScheduled(task, completions)
                completionForm.dismiss()
                emitTempoMilestoneSnackbar(crossings)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_complete_session)
            }
        }
    }

    /**
     * Surfaces the first M38 tempo-milestone [crossings] entry (if any) as an actionable
     * suggestion snackbar. Only ever the first — a single grouped completion crossing the
     * threshold for multiple slots at once is rare, and one snackbar at a time matches
     * [runningShortToday]'s own single-actionable-snackbar precedent. No-ops (silently) if the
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
     * called when the user taps the snackbar's action button (report §4.1-adjacent contract: a
     * suggestion never auto-applies). No-op if there's no pending crossing (e.g. called twice, or
     * the snackbar timed out and this is a stray call).
     */
    fun onTempoMilestoneActionPerformed() {
        val crossing = pendingTempoMilestoneCrossing ?: return
        pendingTempoMilestoneCrossing = null
        viewModelScope.launch {
            try {
                applyTempoMilestoneCrossing(crossing, songRepository, sectionRepository)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_update_song)
            }
        }
    }

    /** Closes [completionForm] without writing anything. */
    fun dismissCompletion() {
        CompletionRecordingActions.dismiss(completionForm, recordingManager)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Completion-dialog recording controls (M40 Step 7) — see [CompletionRecordingActions]
    // ─────────────────────────────────────────────────────────────────────────

    fun startRecording(songId: String, sectionId: String?) =
        CompletionRecordingActions.start(completionForm, recordingManager, songId, sectionId)

    fun stopRecording(songId: String, sectionId: String?) =
        CompletionRecordingActions.stop(completionForm, recordingManager, songId, sectionId)

    fun playRecording(songId: String, sectionId: String?) =
        CompletionRecordingActions.play(completionForm, recordingManager, songId, sectionId)

    fun stopRecordingPlayback(songId: String, sectionId: String?) =
        CompletionRecordingActions.stopPlayback(completionForm, recordingManager, songId, sectionId)

    fun deleteRecording(songId: String, sectionId: String?) =
        CompletionRecordingActions.delete(completionForm, recordingManager, songId, sectionId)

    /**
     * Saves edits to an existing practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.updatePracticeLog].
     */
    fun editPracticeLog(log: PracticeLog) {
        viewModelScope.launch {
            try {
                practiceLogRepository.updatePracticeLog(log)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_log_changes)
            }
        }
    }

    /**
     * Permanently deletes a practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.deletePracticeLog].
     */
    fun deletePracticeLog(id: String) {
        viewModelScope.launch {
            try {
                practiceLogRepository.deletePracticeLog(id)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_delete_log)
            }
        }
    }

    /**
     * Defers a due session (marks DEFERRED; increases missed-due count in future priority).
     * Shows an actionable snackbar so the user can [undoDefer] (M41 step 3) — carries [taskId] as
     * the event's [ActionSnackbar.payload] (review fix) rather than a single shared "last
     * deferred" var, so deferring task A then task B before acting on either snackbar can't cross
     * the wires and undo the wrong one.
     */
    fun deferSession(taskId: String) {
        viewModelScope.launch {
            try {
                scheduleRepository.markDeferred(taskId)
                deferSnackbar.tryEmit(
                    ActionSnackbar(
                        messageResId = R.string.today_defer_snackbar,
                        actionResId = R.string.today_defer_undo,
                        payload = taskId,
                    )
                )
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_defer_session)
            }
        }
    }

    /** Undoes [deferSession] for [taskId] (the deferring event's payload), restoring the task to
     * SCHEDULED. */
    fun undoDefer(taskId: String) {
        viewModelScope.launch {
            try {
                scheduleRepository.markScheduled(taskId)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_undo_defer)
            }
        }
    }

    /**
     * Skips an optional review (marks CANCELLED).
     *
     * Optional reviews are penalty-free: the scheduler's missedModifier only counts non-optional
     * MISSED/DEFERRED, so cancelling an optional review does not inflate future priority.
     */
    fun skipOptionalReview(taskId: String) {
        viewModelScope.launch {
            try {
                scheduleRepository.markCancelled(taskId)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_skip_review)
            }
        }
    }

    /**
     * Adds the top-priority active song (not already in today's tasks) as a new SCHEDULED task.
     *
     * No-ops if every active song is already scheduled today or if there are no active songs.
     */
    fun addNextRecommended() {
        viewModelScope.launch {
            try {
                val today = today.value
                val input = buildSchedulerInput(today) ?: return@launch
                val scores = practiceScheduler.calculatePriorityScores(input, today)
                val existingSongIds = scheduleRepository.getTasksForDate(today)
                    .flatMap { t -> t.songs.map { it.songId } }
                    .toSet()
                val topSong = scores.firstOrNull { it.songId !in existingSongIds } ?: return@launch
                val duration = input.activeSongs.find { it.id == topSong.songId }
                    ?.estimatedDurationMinutes ?: input.settings.sessionLengthMinutes
                insertManualTask(topSong.songId, duration, today)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_add_session)
            }
        }
    }

    /**
     * Adds a manually chosen active [songId] as a new SCHEDULED task for today.
     */
    fun addCustomActiveSong(songId: String) {
        viewModelScope.launch {
            try {
                val settings = settingsRepository.settings.first()
                val duration = activeSongs.value.find { it.id == songId }
                    ?.estimatedDurationMinutes ?: settings.sessionLengthMinutes
                insertManualTask(songId, duration)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_add_session)
            }
        }
    }

    /**
     * Shrinks today's practice budget to [newBudgetMinutes] ("Running short today", M34).
     * Persisted as a same-day override via [SettingsRepository.setRunningShortBudget], whose
     * `onDataChanged` hook immediately re-recalculates today's schedule, dropping the
     * lowest-priority uncompleted items. Shows an actionable snackbar so the user can [undoRunningShort].
     */
    fun runningShortToday(newBudgetMinutes: Int) {
        viewModelScope.launch {
            try {
                settingsRepository.setRunningShortBudget(today.value, newBudgetMinutes.coerceAtLeast(0))
                actionSnackbar.tryEmit(
                    ActionSnackbar(
                        messageResId = R.string.today_running_short_snackbar,
                        actionResId = R.string.today_running_short_undo,
                    )
                )
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_adjust_budget)
            }
        }
    }

    /** Undoes [runningShortToday], restoring the full daily budget and re-adding dropped items. */
    fun undoRunningShort() {
        viewModelScope.launch {
            try {
                settingsRepository.clearRunningShortBudget()
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_adjust_budget)
            }
        }
    }

    /**
     * Logs an unscheduled practice session for [songId] on [date]. [songId] is null for a
     * song-less "log time only" session (report §4.3 item 7).
     *
     * [date] may be today or any past day. Applies the same mastery + NMFP side-effects as
     * [confirmCompletion]: mastery history is written by [createPracticeLog] when the
     * level changes; NMFP is updated via [SongRepository.updateSong] only when changed. Also
     * surfaces the M38 tempo-milestone nudge via [emitTempoMilestoneSnackbar], same as
     * [confirmCompletion] — an unscheduled session hitting target tempo is just as real a signal.
     */
    fun logUnscheduledPractice(
        songId: String?,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        date: LocalDate,
        masteryLevelAfter: MasteryLevel,
        needsMoreFrequentPractice: Boolean,
        achievedTempoBpm: Int? = null,
    ) {
        viewModelScope.launch {
            try {
                val crossings = completePracticeSession.logUnscheduled(
                    songId,
                    durationMinutes,
                    rating,
                    notes,
                    date,
                    masteryLevelAfter,
                    needsMoreFrequentPractice,
                    achievedTempoBpm,
                )
                emitTempoMilestoneSnackbar(crossings)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_log_practice)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────────────

    /** Builds a [SchedulerInput] snapshot from all four repositories. Returns null on failure. */
    private suspend fun buildSchedulerInput(today: LocalDate = this.today.value): SchedulerInput? = runCatching {
        SchedulerInput(
            activeSongs = songRepository.getActiveSongs(),
            practiceLogs = practiceLogRepository.getAllLogs(),
            existingTasks = scheduleRepository.getAllTasks(),
            settings = settingsRepository.settings.first(),
            today = today,
            performanceDates = setlistRepository.getUpcomingPerformanceDatesBySong(today),
            sectionsBySong = sectionRepository.getActiveSectionsBySong(),
        )
    }.getOrNull()

    /** Persists a single-song SCHEDULED task for [today]. */
    private suspend fun insertManualTask(songId: String, allocatedMinutes: Int, today: LocalDate = this.today.value) {
        val taskId = UUID.randomUUID().toString()
        val now = Instant.now()
        scheduleRepository.insertTask(
            ScheduledTask(
                id = taskId,
                scheduledDate = today,
                status = ScheduledTaskStatus.SCHEDULED,
                isOptionalReview = false,
                isGrouped = false,
                createdAt = now,
                updatedAt = now,
                songs = listOf(
                    ScheduledTaskSong(
                        taskId = taskId,
                        songId = songId,
                        allocatedMinutes = allocatedMinutes,
                        displayOrder = 0,
                    )
                ),
            )
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Factory
    // ─────────────────────────────────────────────────────────────────────────

    companion object {
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            TodayViewModel(
                scheduleRepository = app.container.scheduleRepository,
                practiceLogRepository = app.container.practiceLogRepository,
                songRepository = app.container.songRepository,
                settingsRepository = app.container.settingsRepository,
                practiceScheduler = app.container.practiceScheduler,
                completePracticeSession = app.container.completePracticeSession,
                timerController = app.container.timerController,
                playerModeController = app.container.playerModeController,
                setlistRepository = app.container.setlistRepository,
                sectionRepository = app.container.sectionRepository,
                markPracticedRequestBus = app.container.markPracticedRequestBus,
                recordingManager = app.container.recordingManager,
                scheduleRecalculator = app.container.scheduleRecalculator,
            )
        }
    }
}
