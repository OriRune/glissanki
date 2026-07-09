package com.glissanki.work

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/**
 * App-scoped singleton that keeps the WorkManager daily reminder work in sync with user
 * notification settings ([Settings.notificationsEnabled], [Settings.notificationHour],
 * [Settings.notificationMinute]).
 *
 * [start] observes the settings Flow (distinct on the three notification fields) and
 * re-schedules or cancels the unique periodic work whenever any of them change. This
 * fills the gap that [SettingsRepository.setNotificationsEnabled] and
 * [SettingsRepository.setNotificationTime] do not fire any hook.
 *
 * The initial delay is computed to fire at the next occurrence of the configured time —
 * so if the user enables reminders at 09:00 and the clock is already past 09:00, the
 * first reminder fires the following day at 09:00.
 *
 * Created and started in [GlissankiApplication.onCreate].
 *
 * **Precision (M28, report §5):** this uses `PeriodicWorkRequest`, which is inherently
 * inexact — Doze/App Standby can slide a 09:00 reminder by up to roughly an hour. If a
 * user ever needs guaranteed exact-time reminders, the fix is an `AlarmManager` path
 * mirroring [com.glissanki.service.AlarmManagerTimerCompletionAlarmScheduler]: schedule via
 * `setExactAndAllowWhileIdle(RTC_WAKEUP, ...)` guarded by `canScheduleExactAlarms()` (API 31+,
 * `SCHEDULE_EXACT_ALARM` is already declared in the manifest) with a fallback to the current
 * inexact `PeriodicWorkRequest` path when the exact-alarm permission isn't granted. Not
 * implemented here — daily-reminder precision to the hour is an acceptable tradeoff against
 * the added receiver/permission-request surface.
 */
class ReminderScheduler(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val workManager = WorkManager.getInstance(context)

    companion object {
        private const val WORK_NAME = "glissanki_daily_reminder"
    }

    /**
     * Begins observing settings and keeps the WorkManager periodic job in sync.
     * Safe to call multiple times (subsequent calls are no-ops because the coroutine
     * already started on first [start] invocation).
     */
    fun start() {
        scope.launch {
            settingsRepository.settings
                .map { Triple(it.notificationsEnabled, it.notificationHour, it.notificationMinute) }
                .distinctUntilChanged()
                .collect { (enabled, hour, minute) ->
                    if (enabled) scheduleReminder(hour, minute) else cancelReminder()
                }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Uses [ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE] rather than `UPDATE`: `UPDATE`
     * preserves the existing periodic work's original schedule anchor, so a freshly computed
     * [millisUntilNext] initial delay (relative to *now*) would be discarded — a time change
     * could fire immediately (anchored to the old time) instead of at the new time. Cancelling
     * and re-enqueuing forces the new initial delay to actually take effect.
     */
    private fun scheduleReminder(hour: Int, minute: Int) {
        val initialDelayMs = millisUntilNext(hour, minute)
        val request = PeriodicWorkRequestBuilder<DailyReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            request,
        )
    }

    private fun cancelReminder() {
        workManager.cancelUniqueWork(WORK_NAME)
    }

    /**
     * Returns milliseconds from now until the next occurrence of [hour]:[minute].
     * If that time has already passed today, returns the delay to tomorrow's occurrence.
     */
    private fun millisUntilNext(hour: Int, minute: Int): Long {
        val now = LocalDateTime.now()
        var target = now.toLocalDate().atTime(hour, minute)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return ChronoUnit.MILLIS.between(now, target)
    }
}
