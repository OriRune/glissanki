package com.glissanki.service

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.glissanki.GlissankiApplication
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Song
import com.glissanki.notifications.NotificationChannels
import com.glissanki.notifications.buildCompletionNotification
import com.glissanki.notifications.buildRunningNotification
import com.glissanki.ui.screens.timer.TimerController
import com.glissanki.ui.screens.timer.TimerPhase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the practice timer alive when the app is backgrounded
 * or the phone is locked.
 *
 * ## Lifecycle
 * Started by [GlissankiApplication] when [TimerController.phase] transitions from
 * IDLE to any active state (PREP / RUNNING / PAUSED). Self-terminates when the phase
 * returns to IDLE (cancel) or reaches COMPLETED.
 *
 * ## Notification
 * While running, posts an ongoing low-importance notification on
 * [NotificationChannels.CHANNEL_TIMER_RUNNING] with live countdown text and
 * Pause/Resume + Cancel action buttons. On completion, posts a high-importance alert on
 * [NotificationChannels.CHANNEL_TIMER_COMPLETION] and drops the foreground notification.
 *
 * ## Actions
 * Notification action buttons send [pauseIntent], [resumeIntent], and [cancelIntent]
 * back here via `onStartCommand`. The service forwards them to [TimerController].
 */
class PracticeTimerService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.glissanki.timer.START"
        const val ACTION_PAUSE = "com.glissanki.timer.PAUSE"
        const val ACTION_RESUME = "com.glissanki.timer.RESUME"
        const val ACTION_CANCEL = "com.glissanki.timer.CANCEL"

        fun startIntent(context: Context): Intent =
            Intent(context, PracticeTimerService::class.java).setAction(ACTION_START)

        fun pauseIntent(context: Context): Intent =
            Intent(context, PracticeTimerService::class.java).setAction(ACTION_PAUSE)

        fun resumeIntent(context: Context): Intent =
            Intent(context, PracticeTimerService::class.java).setAction(ACTION_RESUME)

        fun cancelIntent(context: Context): Intent =
            Intent(context, PracticeTimerService::class.java).setAction(ACTION_CANCEL)
    }

    private val controller: TimerController
        get() = (application as GlissankiApplication).container.timerController

    private val notificationManager: NotificationManager
        get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    // Flag to know whether startForeground has been called — we only call it once.
    private var foregroundStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_PAUSE -> {
                controller.pause()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                controller.resume()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                controller.cancel()
                return START_NOT_STICKY
            }
        }

        // ACTION_START or null (START_STICKY restart with no pending intent):
        // Must call startForeground promptly (within 5s of startForegroundService).
        val phase = controller.phase.value
        if (phase != TimerPhase.IDLE && !foregroundStarted) {
            val remaining = controller.remainingSeconds.value
            val title = buildTitle(controller.task.value, controller.songsById.value)
            startForeground(
                NotificationChannels.NOTIFICATION_ID_TIMER_RUNNING,
                buildRunningNotification(this, phase, remaining, title),
            )
            foregroundStarted = true
        }

        // Start the phase/countdown collector once per service instance.
        if (!collectorStarted) {
            collectorStarted = true
            startCollector()
        }

        return START_NOT_STICKY
    }

    private var collectorStarted = false

    private fun startCollector() {
        lifecycleScope.launch {
            combine(
                controller.phase,
                controller.remainingSeconds,
                controller.task,
                controller.songsById,
            ) { phase, remaining, task, songsById ->
                CollectorState(phase, remaining, task, songsById)
            }.collect { state ->
                when (state.phase) {
                    TimerPhase.IDLE -> {
                        // Timer was cancelled — remove ongoing notification and stop.
                        notificationManager.cancel(NotificationChannels.NOTIFICATION_ID_TIMER_RUNNING)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    TimerPhase.COMPLETED -> {
                        // Post high-importance completion alert, then drop foreground.
                        notificationManager.notify(
                            NotificationChannels.NOTIFICATION_ID_TIMER_COMPLETION,
                            buildCompletionNotification(this@PracticeTimerService),
                        )
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    else -> {
                        // PREP / RUNNING / PAUSED — update the ongoing notification.
                        val title = buildTitle(state.task, state.songsById)
                        val notification = buildRunningNotification(
                            context = this@PracticeTimerService,
                            phase = state.phase,
                            remainingSeconds = state.remainingSeconds,
                            title = title,
                        )
                        if (foregroundStarted) {
                            // Update the existing foreground notification in-place.
                            notificationManager.notify(
                                NotificationChannels.NOTIFICATION_ID_TIMER_RUNNING,
                                notification,
                            )
                        } else {
                            // First emission before onStartCommand called startForeground —
                            // promote to foreground now.
                            startForeground(
                                NotificationChannels.NOTIFICATION_ID_TIMER_RUNNING,
                                notification,
                            )
                            foregroundStarted = true
                        }
                    }
                }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun buildTitle(task: ScheduledTask?, songsById: Map<String, Song>): String {
        if (task != null) {
            val names = task.songs.mapNotNull { songsById[it.songId]?.title }
            if (names.isNotEmpty()) return names.joinToString(", ")
        }
        return "Practice Timer"
    }
}

/** Snapshot emitted by the combined collector to avoid destructuring 4-arg lambda. */
private data class CollectorState(
    val phase: TimerPhase,
    val remainingSeconds: Int,
    val task: ScheduledTask?,
    val songsById: Map<String, Song>,
)
