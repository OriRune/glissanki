package com.glissanki.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.glissanki.MainActivity
import com.glissanki.service.PracticeTimerService
import com.glissanki.ui.screens.timer.TimerPhase
import com.glissanki.ui.screens.timer.formatCountdown

/**
 * Builds the ongoing countdown notification shown by [PracticeTimerService] while the
 * timer is active (PREP / RUNNING / PAUSED).
 *
 * Posted on [NotificationChannels.CHANNEL_TIMER_RUNNING] (LOW importance / silent) so
 * per-second updates don't buzz. Pause/Resume and Cancel action buttons delegate to
 * the service via PendingIntents.
 *
 * @param phase           Current timer phase — controls which action buttons are shown and
 *                        how the content text is worded.
 * @param remainingSeconds Current countdown value in seconds.
 * @param title           Notification title — typically the session song name(s) or
 *                        "Practice Timer" for standalone mode.
 */
fun buildRunningNotification(
    context: Context,
    phase: TimerPhase,
    remainingSeconds: Int,
    title: String,
): Notification {
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    val pausePi = PendingIntent.getService(
        context, 0, PracticeTimerService.pauseIntent(context), flags
    )
    val resumePi = PendingIntent.getService(
        context, 1, PracticeTimerService.resumeIntent(context), flags
    )
    val cancelPi = PendingIntent.getService(
        context, 2, PracticeTimerService.cancelIntent(context), flags
    )
    val tapPi = PendingIntent.getActivity(
        context,
        3,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_TARGET_TIMER)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val contentText = when (phase) {
        TimerPhase.PREP -> "Get ready — ${remainingSeconds}s"
        TimerPhase.PAUSED -> "Paused — ${formatCountdown(remainingSeconds)} remaining"
        else -> "${formatCountdown(remainingSeconds)} remaining"
    }

    return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_TIMER_RUNNING)
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle(title)
        .setContentText(contentText)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(tapPi)
        .apply {
            when (phase) {
                TimerPhase.RUNNING -> {
                    addAction(0, "Pause", pausePi)
                    addAction(0, "Cancel", cancelPi)
                }
                TimerPhase.PAUSED -> {
                    addAction(0, "Resume", resumePi)
                    addAction(0, "Cancel", cancelPi)
                }
                else -> addAction(0, "Cancel", cancelPi)
            }
        }
        .build()
}

/**
 * Builds the one-shot high-importance completion alert posted when the countdown reaches zero.
 *
 * Posted on [NotificationChannels.CHANNEL_TIMER_COMPLETION] (HIGH importance) so it
 * appears on the lock screen. Tapping it opens the app at the Timer tab where the
 * [CompletionDialog] / [UnscheduledLogDialog] is already showing.
 */
fun buildCompletionNotification(context: Context): Notification {
    val tapPi = PendingIntent.getActivity(
        context,
        4,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_TARGET_TIMER)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_TIMER_COMPLETION)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Practice session complete!")
        .setContentText("Tap to log your session.")
        .setAutoCancel(true)
        .setContentIntent(tapPi)
        .build()
}
