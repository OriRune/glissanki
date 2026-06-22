package com.glissanki.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/**
 * Centralises all notification channel ids, notification ids, and channel creation.
 *
 * [createChannels] must be called once from [GlissankiApplication.onCreate].
 * Because [minSdk] is 26, notification channels are always required — there is no
 * API-level guard here.
 */
object NotificationChannels {

    // ── Channel ids ────────────────────────────────────────────────────────────

    /** Low/silent channel for the live countdown notification while a timer is running. */
    const val CHANNEL_TIMER_RUNNING = "timer_running"

    /** High-importance channel for the one-shot completion alert. */
    const val CHANNEL_TIMER_COMPLETION = "timer_completion"

    /** Default importance channel for the daily practice reminder. */
    const val CHANNEL_DAILY_REMINDER = "daily_reminder"

    // ── Notification ids ───────────────────────────────────────────────────────

    /** Ongoing notification id used by [PracticeTimerService] while the timer is active. */
    const val NOTIFICATION_ID_TIMER_RUNNING = 1001

    /** One-shot notification id posted when the countdown reaches zero. */
    const val NOTIFICATION_ID_TIMER_COMPLETION = 1002

    /** Daily reminder notification id. */
    const val NOTIFICATION_ID_DAILY_REMINDER = 1003

    // ── Channel registration ──────────────────────────────────────────────────

    /**
     * Creates all three notification channels. Safe to call multiple times (the OS
     * is idempotent on existing channels). Must be called before any notification
     * is posted — typically in [Application.onCreate].
     */
    fun createChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Timer running — LOW importance so per-second updates don't make noise.
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TIMER_RUNNING,
                "Practice Timer",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Live countdown shown while a practice session is running."
                setSound(null, null)
                enableVibration(false)
            }
        )

        // Timer complete — HIGH importance so the alert is visible on the lock screen.
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TIMER_COMPLETION,
                "Session Complete",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alert when a practice session timer finishes."
            }
        )

        // Daily reminder — DEFAULT importance (sound on, no vibration override).
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DAILY_REMINDER,
                "Daily Reminder",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Daily nudge to keep up your practice routine."
            }
        )
    }
}
