package com.glissanki.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.glissanki.MainActivity

/**
 * Builds the daily practice reminder notification.
 *
 * Uses generic text per the M13 spec — no song names in v1.
 * Tapping the notification opens the app at the Today (home) tab. A separate
 * "Open timer" action button navigates straight to the Timer tab instead. A third
 * "Mark practiced" action button (M39 step 4) opens Today and requests the completion dialog
 * for today's first pending task via [com.glissanki.di.MarkPracticedRequestBus].
 */
fun buildReminderNotification(context: Context): Notification {
    val tapPi = PendingIntent.getActivity(
        context,
        5,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val openTimerPi = PendingIntent.getActivity(
        context,
        6,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_TARGET_TIMER)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val markPracticedPi = PendingIntent.getActivity(
        context,
        7,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, MainActivity.NAV_TARGET_MARK_PRACTICED)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_DAILY_REMINDER)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Time to practice!")
        .setContentText("You have practice scheduled today.")
        .setAutoCancel(true)
        .setContentIntent(tapPi)
        .addAction(0, "Open timer", openTimerPi)
        .addAction(0, "Mark practiced", markPracticedPi)
        .build()
}
