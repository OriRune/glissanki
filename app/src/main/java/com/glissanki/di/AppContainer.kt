package com.glissanki.di

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.BackupRepository
import com.glissanki.data.repository.DeveloperRepository
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.repository.SongSchedulingStateRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.data.settings.settingsDataStore
import com.glissanki.data.timer.DataStoreTimerStatePersistence
import com.glissanki.domain.scheduler.AdaptivePracticeScheduler
import com.glissanki.domain.scheduler.BasicPracticeScheduler
import com.glissanki.domain.scheduler.DelegatingPracticeScheduler
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase
import com.glissanki.domain.usecase.ScheduleRecalculator
import com.glissanki.media.RecordingManager
import com.glissanki.service.AlarmManagerTimerCompletionAlarmScheduler
import com.glissanki.ui.screens.timer.MetronomeController
import com.glissanki.ui.screens.timer.PlayerModeController
import com.glissanki.ui.screens.timer.TimerController
import com.glissanki.widget.GlissankiWidget
import com.glissanki.work.BackupScheduler
import com.glissanki.work.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Manual dependency injection container.
 *
 * Holds lazily-initialised application-scoped singletons and is exposed via
 * [com.glissanki.GlissankiApplication.container]. ViewModels retrieve their
 * dependencies from here via the [androidx.lifecycle.ViewModelProvider.Factory]
 * + [APPLICATION_KEY] pattern.
 *
 * All singletons are [lazy] — they are created on first access and reused for the
 * lifetime of the application process. The [database] singleton is the single
 * [GlissankiDatabase] instance shared across all Room-backed repositories.
 *
 * ## Scheduler wiring
 *
 * [songRepository], [practiceLogRepository], [settingsRepository], [backupRepository], and
 * [developerRepository] accept an `onDataChanged`/`onRecalculate` lambda that calls
 * [scheduleRecalculator]`.request(reason)` rather than invoking [recalculateTodaySchedule]
 * directly (M26) — this debounces and Mutex-guards recalculation so a burst of writes (e.g.
 * onboarding, backup import, a multi-song session completion) collapses into exactly one
 * recalculation. The lambdas capture lazy property references without evaluating them at
 * construction time, so there is no circular initialisation — all sides resolve to their
 * singleton values on first access (which always happens after construction is complete).
 *
 * [scheduleRepository]'s own writes ([insertTask], [deletePendingForDate]) are driven
 * BY the use case, not the other way around, so no hook is needed there.
 *
 * ## M13 additions
 * [applicationScope] — a process-lifetime coroutine scope on [Dispatchers.Default]
 * used by [GlissankiApplication.onCreate] for the foreground-service phase observer
 * and by [reminderScheduler] for the settings Flow collector.
 * [timerStatePersistence] — DataStore-backed persistence for the active timer snapshot.
 * [reminderScheduler] — observes settings, keeps the WorkManager daily reminder in sync.
 */
class AppContainer(val context: Context) {

    // -------------------------------------------------------------------------
    // App-lifetime coroutine scope (shared by GlissankiApplication callbacks)
    // -------------------------------------------------------------------------

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // -------------------------------------------------------------------------
    // Database
    // -------------------------------------------------------------------------

    private val database: GlissankiDatabase by lazy {
        GlissankiDatabase.getInstance(context)
    }

    // -------------------------------------------------------------------------
    // Repositories
    // -------------------------------------------------------------------------

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(
            dataStore = context.settingsDataStore,
            onDataChanged = { scheduleRecalculator.request("settings") },
        )
    }

    val songRepository: SongRepository by lazy {
        SongRepository(
            songDao = database.songDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            songTagDao = database.songTagDao(),
            database = database,
            onDataChanged = { scheduleRecalculator.request("song") },
        )
    }

    val practiceLogRepository: PracticeLogRepository by lazy {
        PracticeLogRepository(
            practiceLogDao = database.practiceLogDao(),
            songDao = database.songDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            songSchedulingStateDao = database.songSchedulingStateDao(),
            sectionDao = database.sectionDao(),
            database = database,
            onDataChanged = { scheduleRecalculator.request("log") },
            deleteRecording = { id -> recordingManager.deleteRecording(id) },
        )
    }

    /**
     * Wraps MediaRecorder/MediaPlayer for the practice-session recording attachment feature (M40
     * Step 7). Constructed with [context] directly, mirroring [reminderScheduler]/
     * [backupScheduler] below.
     */
    val recordingManager: RecordingManager by lazy { RecordingManager(context) }

    val scheduleRepository: ScheduleRepository by lazy {
        ScheduleRepository(scheduledTaskDao = database.scheduledTaskDao(), database = database)
    }

    /**
     * Named, ordered song collections (M35d). A setlist's performance date (M36a) feeds the
     * scheduler's ramp, so setting/clearing a date or changing a dated setlist's membership
     * triggers a recalculation, same as [songRepository]/[practiceLogRepository] above.
     */
    val setlistRepository: SetlistRepository by lazy {
        SetlistRepository(
            setlistDao = database.setlistDao(),
            database = database,
            onSchedulingDataChanged = { scheduleRecalculator.request("setlist") },
        )
    }

    /**
     * Named sub-parts of a song (M37a). A section's mastery level or retirement state (M37b)
     * feeds the scheduler's weak-section targeting, so changing either triggers a recalculation,
     * same as [setlistRepository]/[songRepository] above.
     */
    val sectionRepository: SectionRepository by lazy {
        SectionRepository(
            sectionDao = database.sectionDao(),
            onSchedulingDataChanged = { scheduleRecalculator.request("section") },
        )
    }

    /** Read-side access to per-song adaptive-scheduling state (M33). */
    val songSchedulingStateRepository: SongSchedulingStateRepository by lazy {
        SongSchedulingStateRepository(songSchedulingStateDao = database.songSchedulingStateDao())
    }

    // -------------------------------------------------------------------------
    // Scheduler
    // -------------------------------------------------------------------------

    /**
     * A/B-selectable scheduling engine (M33): [DelegatingPracticeScheduler] reads
     * [com.glissanki.domain.model.Settings.schedulerEngine] from each call's own
     * [com.glissanki.domain.scheduler.SchedulerInput] and forwards to [AdaptivePracticeScheduler]
     * (the live default) or [BasicPracticeScheduler], switchable live from Developer Mode.
     */
    val practiceScheduler: PracticeScheduler by lazy {
        DelegatingPracticeScheduler(
            adaptive = AdaptivePracticeScheduler(),
            basic = BasicPracticeScheduler(),
        )
    }

    // -------------------------------------------------------------------------
    // Use cases
    // -------------------------------------------------------------------------

    val completePracticeSession: CompletePracticeSessionUseCase by lazy {
        CompletePracticeSessionUseCase(
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
            sectionRepository = sectionRepository,
        )
    }

    // -------------------------------------------------------------------------
    // Timer infrastructure (M13)
    // -------------------------------------------------------------------------

    /** DataStore-backed persistence for the active timer state snapshot. */
    val timerStatePersistence: DataStoreTimerStatePersistence by lazy {
        DataStoreTimerStatePersistence(context)
    }

    /** AlarmManager-backed completion-notification backstop (M22). */
    val timerCompletionAlarmScheduler: AlarmManagerTimerCompletionAlarmScheduler by lazy {
        AlarmManagerTimerCompletionAlarmScheduler(context)
    }

    val timerController: TimerController by lazy {
        TimerController(
            scheduleRepository = scheduleRepository,
            songRepository = songRepository,
            settingsRepository = settingsRepository,
            completePracticeSession = completePracticeSession,
            sectionRepository = sectionRepository,
            persistence = timerStatePersistence,
            completionAlarm = timerCompletionAlarmScheduler,
            recordingManager = recordingManager,
        )
    }

    /**
     * Drives [timerController] through a whole day's queue of scheduled songs — "Start today's
     * practice" (M39 step 6a/6b). Depends on [timerController] (drives it purely through its
     * existing public API), hence declared right after it. Also depends on [scheduleRepository] —
     * the SAME instance [timerController] itself resolves tasks through — so it can re-resolve
     * each queued song's CURRENT scheduled task fresh, immediately before staging it, rather than
     * trusting a task id that may have been re-minted by a recalculation since queue capture (a
     * real bug found in the M39 step 6b manual walkthrough; see [PlayerModeController.stageAndStart]
     * kdoc).
     */
    val playerModeController: PlayerModeController by lazy {
        PlayerModeController(timerController = timerController, scheduleRepository = scheduleRepository)
    }

    /**
     * Timer-screen-only metronome (M38 step 6) — logic + click playback, not yet wired into
     * [com.glissanki.ui.screens.timer.TimerScreen]/[com.glissanki.ui.screens.timer.TimerViewModel]
     * (a later step). Needs no constructor dependencies of its own: no [Context] (its
     * [android.media.ToneGenerator] playback needs none) and no persistence (it rides on
     * [timerController]'s process-lifetime, with no independent survival of its own — see its
     * kdoc for the locked scope decision).
     */
    val metronomeController: MetronomeController by lazy { MetronomeController() }

    /** Observes settings; keeps WorkManager daily reminder job in sync. */
    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(
            context = context,
            settingsRepository = settingsRepository,
            scope = applicationScope,
        )
    }

    /**
     * One-shot app-scoped signal (M39 step 4) for the daily reminder notification's
     * "Mark practiced" action; see [MarkPracticedRequestBus].
     */
    val markPracticedRequestBus: MarkPracticedRequestBus by lazy { MarkPracticedRequestBus() }

    /**
     * Observes the auto-backup folder + frequency settings; keeps the WorkManager auto-backup
     * periodic job in sync (M40 step 4). [com.glissanki.work.AutoBackupWorker] (the work it
     * schedules) reaches [backupRepository] via [GlissankiApplication.container] at run time, not
     * through this container directly, so declaration order relative to [backupRepository] below
     * doesn't matter — same lazy-property, no-circular-init reasoning as this class's kdoc above.
     */
    val backupScheduler: BackupScheduler by lazy {
        BackupScheduler(
            context = context,
            settingsRepository = settingsRepository,
            scope = applicationScope,
        )
    }

    // -------------------------------------------------------------------------
    // Backup (M16)
    // -------------------------------------------------------------------------

    val backupRepository: BackupRepository by lazy {
        BackupRepository(
            database = database,
            songDao = database.songDao(),
            practiceLogDao = database.practiceLogDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            scheduledTaskDao = database.scheduledTaskDao(),
            settingsRepository = settingsRepository,
            songSchedulingStateDao = database.songSchedulingStateDao(),
            songTagDao = database.songTagDao(),
            setlistDao = database.setlistDao(),
            sectionDao = database.sectionDao(),
            onRecalculate = { scheduleRecalculator.request("backup") },
        )
    }

    // -------------------------------------------------------------------------
    // Developer tools (M18)
    // -------------------------------------------------------------------------

    val developerRepository: DeveloperRepository by lazy {
        DeveloperRepository(
            database = database,
            songDao = database.songDao(),
            practiceLogDao = database.practiceLogDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            scheduledTaskDao = database.scheduledTaskDao(),
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
            settingsRepository = settingsRepository,
            scheduler = practiceScheduler,
            songSchedulingStateRepository = songSchedulingStateRepository,
            onRecalculate = { scheduleRecalculator.request("developer") },
        )
    }

    // -------------------------------------------------------------------------
    // Recalculation
    // -------------------------------------------------------------------------

    val recalculateTodaySchedule: RecalculateTodayScheduleUseCase by lazy {
        RecalculateTodayScheduleUseCase(
            scheduler = practiceScheduler,
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
            settingsRepository = settingsRepository,
            songSchedulingStateRepository = songSchedulingStateRepository,
            setlistRepository = setlistRepository,
            sectionRepository = sectionRepository,
        )
    }

    /**
     * Funnels every `onDataChanged`/`onRecalculate` trigger above through a single debounced,
     * Mutex-guarded job (M26) so a burst of writes (onboarding, backup import, sample-data
     * generation, a multi-song session completion) collapses into exactly one recalculation.
     *
     * Also refreshes the home-screen widget (M39 step 5b) after each recalculation: every trigger
     * that can change what the widget shows (a completed/logged practice session, a song/settings
     * edit, backup import, developer-tool actions) flows through here already, so reusing this
     * existing funnel — rather than adding a second, parallel "on data changed" hook — keeps the
     * widget in sync without a bespoke wiring per call site. [GlissankiWidget.updateAll] is a
     * no-op (and cheap) when no widget is currently placed on a home screen.
     */
    val scheduleRecalculator: ScheduleRecalculator by lazy {
        ScheduleRecalculator(
            scope = applicationScope,
            recalculate = {
                recalculateTodaySchedule()
                GlissankiWidget().updateAll(context)
            },
        )
    }
}

/**
 * One-shot signal (M39 step 4) requesting that the app open the completion dialog for today's
 * first pending task — sent when the user taps "Mark practiced" on the daily reminder
 * notification (see [com.glissanki.notifications.buildReminderNotification]).
 *
 * Mirrors [com.glissanki.ui.common.ActionableSnackbarEvents]'s Channel-backed one-shot shape,
 * this codebase's established idiom for app/VM-scoped one-shot events. [MainActivity] calls
 * [request] when [MainActivity.NAV_TARGET_MARK_PRACTICED] is consumed;
 * [com.glissanki.ui.screens.today.TodayViewModel] collects [events] and, on each one, opens
 * [com.glissanki.ui.screens.today.TodayViewModel.completionForm] for today's first pending
 * (SCHEDULED) task, if any.
 */
class MarkPracticedRequestBus {
    private val _channel = Channel<Unit>(Channel.BUFFERED)

    /** Stream of one-shot "open completion dialog for today's first pending task" requests. */
    val events: Flow<Unit> = _channel.receiveAsFlow()

    /** Emits a request without suspending. Safe to call from any coroutine. */
    fun request() {
        _channel.trySend(Unit)
    }
}
