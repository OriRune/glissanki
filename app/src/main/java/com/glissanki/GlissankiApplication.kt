package com.glissanki

import android.app.Application
import androidx.core.content.ContextCompat
import com.glissanki.di.AppContainer
import com.glissanki.notifications.NotificationChannels
import com.glissanki.service.PracticeTimerService
import com.glissanki.ui.screens.timer.TimerPhase
import com.glissanki.util.DebugLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Application class for Glissanki.
 *
 * Exposes [container], the manual DI container holding application-scoped singletons
 * (repositories, database, etc.). ViewModels obtain their dependencies from here via
 * the [androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
 * factory pattern.
 *
 * ## M13 responsibilities added in [onCreate]
 * - Creates all notification channels (idempotent; always required on minSdk 26+).
 * - Starts [ReminderScheduler] so WorkManager keeps the daily reminder in sync with
 *   the user's notification settings.
 * - Watches [TimerController.phase] and starts [PracticeTimerService] whenever the
 *   timer transitions from IDLE to an active state (PREP / RUNNING / PAUSED). The
 *   service self-terminates when the phase returns to IDLE or reaches COMPLETED.
 */
class GlissankiApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()

        // Create all notification channels — idempotent, must be done before any notify().
        NotificationChannels.createChannels(this)

        // Keep WorkManager daily reminder in sync with notification settings.
        container.reminderScheduler.start()

        // Initialise the gated logger from the persisted setting.
        container.applicationScope.launch {
            DebugLog.enabled = container.settingsRepository.settings.first().debugLoggingEnabled
        }

        // Start the foreground service when the timer becomes active (including on restore
        // from DataStore after process death while a timer was running).
        container.applicationScope.launch {
            var prevPhase = TimerPhase.IDLE
            container.timerController.phase.collect { phase ->
                if (prevPhase == TimerPhase.IDLE && phase != TimerPhase.IDLE) {
                    ContextCompat.startForegroundService(
                        this@GlissankiApplication,
                        PracticeTimerService.startIntent(this@GlissankiApplication),
                    )
                }
                prevPhase = phase
            }
        }
    }
}
