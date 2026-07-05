package com.glissanki.work

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.AutoBackupFrequency
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * App-scoped singleton that keeps the WorkManager auto-backup periodic work in sync with the
 * user's chosen destination folder ([SettingsRepository.autoBackupFolderUri], M40 step 3) and
 * backup frequency ([SettingsRepository.autoBackupFrequency], M40 step 4).
 *
 * Mirrors [ReminderScheduler]'s shape: [start] observes both settings (distinct on the pair) and
 * re-schedules or cancels the unique periodic work whenever either changes. No folder chosen
 * means there is nothing to back up to, so the work is cancelled (or simply never enqueued) in
 * that state — [AutoBackupWorker] would also just no-op if it ever ran, but not enqueuing at all
 * avoids a pointless periodic wakeup.
 *
 * Uses [ExistingPeriodicWorkPolicy.UPDATE] rather than [ReminderScheduler]'s
 * `CANCEL_AND_REENQUEUE`: unlike the daily reminder, auto-backup has no specific time-of-day
 * anchor that needs recomputing on every change (a fresh `initialDelay` relative to "now") — the
 * work should simply keep running on its existing schedule anchor at the newly selected interval,
 * which is exactly what `UPDATE` preserves.
 *
 * Created and started in [com.glissanki.GlissankiApplication.onCreate].
 */
class BackupScheduler(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val workManager = WorkManager.getInstance(context)

    companion object {
        private const val WORK_NAME = "glissanki_auto_backup"
    }

    /**
     * Begins observing settings and keeps the WorkManager periodic job in sync. Safe to call
     * multiple times (subsequent calls are no-ops because the coroutine already started on the
     * first [start] invocation).
     */
    fun start() {
        scope.launch {
            combine(
                settingsRepository.autoBackupFolderUri,
                settingsRepository.autoBackupFrequency,
            ) { folderUri, frequency -> folderUri to frequency }
                .distinctUntilChanged()
                .collect { (folderUri, frequency) ->
                    if (folderUri != null) scheduleAutoBackup(frequency) else cancelAutoBackup()
                }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun scheduleAutoBackup(frequency: AutoBackupFrequency) {
        val (interval, unit) = when (frequency) {
            AutoBackupFrequency.DAILY -> 24L to TimeUnit.HOURS
            AutoBackupFrequency.WEEKLY -> 7L to TimeUnit.DAYS
        }
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(interval, unit).build()
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun cancelAutoBackup() {
        workManager.cancelUniqueWork(WORK_NAME)
    }
}
