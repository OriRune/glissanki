package com.glissanki.work

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.glissanki.GlissankiApplication
import com.glissanki.domain.usecase.shouldRemind
import com.glissanki.notifications.NotificationChannels
import com.glissanki.notifications.buildReminderNotification
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * WorkManager worker that posts the daily practice reminder notification.
 *
 * Scheduled as a periodic 24-hour unique work by [ReminderScheduler]. Each run:
 * 1. Reads the current settings snapshot.
 * 2. Checks [shouldRemind] — if false (notifications disabled, non-practice day,
 *    or vacation), exits without posting.
 * 3. Posts the reminder notification.
 *
 * Always returns [Result.success] so WorkManager does not retry or mark it as failed.
 */
class DailyReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as GlissankiApplication
        val settings = app.container.settingsRepository.settings.first()

        if (!shouldRemind(LocalDate.now(), settings)) return Result.success()

        // NotificationManagerCompat silently drops the notify() call if the runtime
        // POST_NOTIFICATIONS permission is denied — no try/catch needed.
        NotificationManagerCompat.from(applicationContext).notify(
            NotificationChannels.NOTIFICATION_ID_DAILY_REMINDER,
            buildReminderNotification(applicationContext),
        )

        return Result.success()
    }
}
