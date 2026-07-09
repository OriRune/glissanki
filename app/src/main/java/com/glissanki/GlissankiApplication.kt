package com.glissanki

import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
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
 * - Starts [com.glissanki.work.BackupScheduler] (M40 step 4) so WorkManager keeps the
 *   auto-backup periodic job in sync with the chosen destination folder and frequency.
 * - Watches [TimerController.phase] and starts [PracticeTimerService] whenever the
 *   timer transitions from IDLE to an active state (PREP / RUNNING / PAUSED). The
 *   service self-terminates when the phase returns to IDLE or reaches COMPLETED.
 *
 * ## M22 background-start guard
 * `startForegroundService` throws [ForegroundServiceStartNotAllowedException] on API 31+
 * when called while the app has no foreground activity — a real scenario here, since a
 * restored RUNNING/PREP snapshot can flip the phase from IDLE before any Activity is
 * visible (e.g. a background process restart). [startTimerServiceSafely] only starts the
 * service while [ProcessLifecycleOwner] reports the app foregrounded; a lifecycle observer
 * catches the service up the next time the app is actually brought to the foreground. The
 * timer's own countdown state lives in [AppContainer.timerController] (app-scoped), so it
 * keeps ticking correctly in the meantime — only the *notification* is delayed.
 */
class GlissankiApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()

        // Create all notification channels — idempotent, must be done before any notify().
        NotificationChannels.createChannels(this)

        // Keep WorkManager daily reminder in sync with notification settings.
        container.reminderScheduler.start()

        // Keep WorkManager auto-backup periodic job in sync with the chosen folder/frequency.
        container.backupScheduler.start()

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
                    startTimerServiceSafely()
                }
                prevPhase = phase
            }
        }

        // Catch the service up if it couldn't be started above because the app was
        // backgrounded at the time (see class kdoc).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (container.timerController.phase.value != TimerPhase.IDLE) {
                    startTimerServiceSafely()
                }
            }
        })
    }

    private fun startTimerServiceSafely() {
        val isForeground = ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(Lifecycle.State.STARTED)
        if (!isForeground) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startForegroundServiceCatchingRejection()
        } else {
            ContextCompat.startForegroundService(this, PracticeTimerService.startIntent(this))
        }
    }

    // Extracted so the API-31-only exception type is only referenced (and verified) on
    // API levels where it can actually be thrown — avoids relying on ART's lazy class
    // verification for a catch clause referencing a class absent on this app's minSdk 26.
    @RequiresApi(Build.VERSION_CODES.S)
    private fun startForegroundServiceCatchingRejection() {
        try {
            ContextCompat.startForegroundService(this, PracticeTimerService.startIntent(this))
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // Defense in depth: the system's notion of "foreground" can race ours.
            DebugLog.d("GlissankiApplication", "startForegroundService blocked by the system: $e")
        }
    }
}
