package com.glissanki.di

import android.content.Context
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.data.settings.settingsDataStore
import com.glissanki.domain.scheduler.BasicPracticeScheduler
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase
import com.glissanki.ui.screens.timer.TimerController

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
 * [songRepository], [practiceLogRepository], and [settingsRepository] accept an
 * `onDataChanged` lambda that triggers [recalculateTodaySchedule]. The lambda
 * captures the lazy property reference without evaluating it at construction time,
 * so there is no circular initialisation — both sides resolve to their singleton
 * values on first access (which always happens after construction is complete).
 *
 * [scheduleRepository]'s own writes ([insertTask], [deletePendingForDate]) are driven
 * BY the use case, not the other way around, so no hook is needed there.
 */
class AppContainer(private val context: Context) {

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
            onDataChanged = { recalculateTodaySchedule() },
        )
    }

    val songRepository: SongRepository by lazy {
        SongRepository(
            songDao = database.songDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            onDataChanged = { recalculateTodaySchedule() },
        )
    }

    val practiceLogRepository: PracticeLogRepository by lazy {
        PracticeLogRepository(
            practiceLogDao = database.practiceLogDao(),
            songDao = database.songDao(),
            masteryHistoryDao = database.masteryHistoryDao(),
            onDataChanged = { recalculateTodaySchedule() },
        )
    }

    val scheduleRepository: ScheduleRepository by lazy {
        ScheduleRepository(scheduledTaskDao = database.scheduledTaskDao())
    }

    // -------------------------------------------------------------------------
    // Scheduler
    // -------------------------------------------------------------------------

    val practiceScheduler: PracticeScheduler by lazy {
        BasicPracticeScheduler()
    }

    // -------------------------------------------------------------------------
    // Use cases
    // -------------------------------------------------------------------------

    val completePracticeSession: CompletePracticeSessionUseCase by lazy {
        CompletePracticeSessionUseCase(
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
        )
    }

    val timerController: TimerController by lazy {
        TimerController(
            scheduleRepository = scheduleRepository,
            songRepository = songRepository,
            settingsRepository = settingsRepository,
            completePracticeSession = completePracticeSession,
        )
    }

    val recalculateTodaySchedule: RecalculateTodayScheduleUseCase by lazy {
        RecalculateTodayScheduleUseCase(
            scheduler = practiceScheduler,
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
            settingsRepository = settingsRepository,
        )
    }
}
