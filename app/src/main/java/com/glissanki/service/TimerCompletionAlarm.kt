package com.glissanki.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
import com.glissanki.domain.timer.TimerCompletionAlarmScheduler
import com.glissanki.notifications.NotificationChannels
import com.glissanki.notifications.buildCompletionNotification

private const val ALARM_REQUEST_CODE = 5001

/**
 * AlarmManager-backed implementation of [TimerCompletionAlarmScheduler] (M22).
 *
 * Uses an exact alarm when [AlarmManager.canScheduleExactAlarms] allows it, otherwise
 * falls back to an inexact one — the completion notification may then arrive a little
 * late under Doze, but scheduling never crashes and never requires the user to grant
 * anything.
 */
class AlarmManagerTimerCompletionAlarmScheduler(
    private val context: Context,
) : TimerCompletionAlarmScheduler {

    private val alarmManager: AlarmManager = context.getSystemService<AlarmManager>()!!

    override fun schedule(endAtMillis: Long) {
        val pendingIntent = completionPendingIntent(context)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAtMillis, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAtMillis, pendingIntent)
        }
    }

    override fun cancel() {
        alarmManager.cancel(completionPendingIntent(context))
    }

    private fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || canScheduleExactAlarmsCompat()

    // Extracted so AlarmManager#canScheduleExactAlarms (API 31) is only referenced/verified
    // on API levels where it actually exists.
    @RequiresApi(Build.VERSION_CODES.S)
    private fun canScheduleExactAlarmsCompat(): Boolean = alarmManager.canScheduleExactAlarms()
}

private fun completionPendingIntent(context: Context): PendingIntent {
    val intent = Intent(context, TimerCompletionAlarmReceiver::class.java)
    return PendingIntent.getBroadcast(
        context,
        ALARM_REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * Receives the [AlarmManagerTimerCompletionAlarmScheduler] fallback alarm and posts the
 * completion notification directly.
 *
 * Deliberately does not touch [com.glissanki.ui.screens.timer.TimerController] or its
 * persisted snapshot: on a cold process restart (the scenario this alarm exists for), the
 * controller's async restore may not have completed yet, and this receiver must post
 * quickly and reliably regardless. The existing restore logic in `TimerController.init`
 * reconciles the persisted snapshot correctly (→ COMPLETED) whenever the app is next opened.
 */
class TimerCompletionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationChannels.createChannels(context)
        val notificationManager = context.getSystemService<NotificationManager>() ?: return
        notificationManager.notify(
            NotificationChannels.NOTIFICATION_ID_TIMER_COMPLETION,
            buildCompletionNotification(context),
        )
    }
}
