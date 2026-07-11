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
import java.time.LocalDate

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
 *   service self-terminates when the phase returns to IDLE or reaches COMPLETED. The same
 *   collector also stops [com.glissanki.ui.screens.timer.MetronomeController] (M41 step 2) once
 *   the phase reaches COMPLETED or IDLE, since `MetronomeSection` — the only place with a Stop
 *   toggle — doesn't render outside RUNNING/PAUSED and would otherwise leave the app-scoped
 *   metronome ticking forever after a session ends.
 * - Requests a schedule recalculation ([AppContainer.scheduleRecalculator]) on app start, and
 *   again on each new day's first foreground (M41 step 1) — otherwise a fresh day can show no
 *   SCHEDULED tasks until some unrelated data write happens to trigger one.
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

    /**
     * Date [container.scheduleRecalculator] last fired an "app-foreground" request for (M41
     * step 1) — set on app start too, so the very first [ProcessLifecycleOwner] `onStart` (which
     * fires immediately after [onCreate] on cold start) doesn't redundantly double the app-start
     * request. Gated per-day, NOT unconditional on every foreground: an unconditional recalc would
     * delete + re-mint every SCHEDULED row (fresh UUIDs) on every single foregrounding, churning
     * LazyColumn keys and invalidating any staged-timer taskId for no reason.
     */
    private var lastForegroundRecalcDate: LocalDate? = null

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

        // Populate today's SCHEDULED tasks on process start (M41 step 1) — debounced/conflated,
        // so this is cheap even when a data-write hook also requests one moments later.
        container.scheduleRecalculator.request("app-start")
        lastForegroundRecalcDate = LocalDate.now()

        // Start the foreground service when the timer becomes active (including on restore
        // from DataStore after process death while a timer was running).
        container.applicationScope.launch {
            var prevPhase = TimerPhase.IDLE
            container.timerController.phase.collect { phase ->
                if (prevPhase == TimerPhase.IDLE && phase != TimerPhase.IDLE) {
                    startTimerServiceSafely()
                }
                // M41 step 2: silence the app-scoped metronome once the session ends. Navigating
                // away from the Timer screen while RUNNING deliberately does NOT stop it (it's
                // app-scoped on purpose) — only an actual end of session (COMPLETED) or a cancel
                // (IDLE) should, since MetronomeSection (the only Stop toggle) stops rendering in
                // both cases and would otherwise leave it ticking with no way to reach it.
                if (phase == TimerPhase.COMPLETED || phase == TimerPhase.IDLE) {
                    container.metronomeController.stop()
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
                // M41 step 1: catch up a day rollover that happened while backgrounded. Date-gated
                // per [lastForegroundRecalcDate]'s kdoc — see there for why this must not fire on
                // every foreground.
                val today = LocalDate.now()
                if (today != lastForegroundRecalcDate) {
                    lastForegroundRecalcDate = today
                    container.scheduleRecalculator.request("app-foreground")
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
