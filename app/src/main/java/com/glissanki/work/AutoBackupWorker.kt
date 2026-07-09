package com.glissanki.work

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.glissanki.GlissankiApplication
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * WorkManager worker that writes a scheduled auto-backup file into the user-chosen SAF folder
 * (M40 step 4) and prunes older backups beyond the persisted keep-last-N count.
 *
 * Scheduled as periodic work by [BackupScheduler]. Each run:
 * 1. Reads [SettingsRepository.autoBackupFolderUri] — no-ops (returns [Result.success] without
 *    touching [SettingsRepository.lastAutoBackupStatus]) if the user has never chosen a folder.
 *    There is nothing to do yet; this is not a failure, so no status is recorded.
 * 2. Otherwise builds a fresh backup via [com.glissanki.data.repository.BackupRepository]'s
 *    `exportBackup`/`serialize`, writes it as a new timestamped file into the folder, and prunes
 *    files beyond [SettingsRepository.autoBackupKeepLastN] (oldest first, via [pruneOldBackups]).
 * 3. Records the outcome via [SettingsRepository.setLastAutoBackupStatus] so a silent background
 *    failure (folder deleted, permission revoked, write error) is surfaced in the Settings screen
 *    — there is no app-wide notification system for this (`docs/M39_M40_Phases.md`, decision 5).
 *
 * Always returns [Result.success] — even a failed backup attempt is recorded as a status, not
 * retried via WorkManager's retry mechanism, since the next scheduled periodic run already covers
 * "try again later" and a retry loop would just repeat the same failure (e.g. a revoked grant)
 * with no backoff-relevant transient cause.
 *
 * Mirrors [DailyReminderWorker]'s dependency-reach idiom: `applicationContext as
 * GlissankiApplication` to reach [GlissankiApplication.container] rather than a DI framework.
 */
class AutoBackupWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as GlissankiApplication
        val settingsRepository = app.container.settingsRepository
        val backupRepository = app.container.backupRepository

        val folderUriString = settingsRepository.autoBackupFolderUri.first() ?: return Result.success()

        try {
            withContext(Dispatchers.IO) {
                val folder = DocumentFile.fromTreeUri(applicationContext, Uri.parse(folderUriString))
                    ?: error("Auto-backup folder is no longer accessible")
                if (!folder.canWrite()) error("Auto-backup folder is not writable (permission revoked?)")

                val backup = backupRepository.exportBackup()
                val json = backupRepository.serialize(backup)

                val fileName = "$FILE_PREFIX${FILENAME_TIMESTAMP_FORMATTER.format(Instant.now())}$FILE_SUFFIX"
                val newFile = folder.createFile(BACKUP_MIME_TYPE, fileName)
                    ?: error("Failed to create a new backup file in the chosen folder")
                val opened = applicationContext.contentResolver.openOutputStream(newFile.uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    true
                } ?: false
                if (!opened) error("Failed to open an output stream for the new backup file")

                pruneOldBackups(folder, settingsRepository.autoBackupKeepLastN.first())
            }

            settingsRepository.setLastAutoBackupStatus(succeeded = true, timestamp = Instant.now())
        } catch (e: Exception) {
            settingsRepository.setLastAutoBackupStatus(
                succeeded = false,
                timestamp = Instant.now(),
                reason = e.message ?: e::class.simpleName ?: "Unknown error",
            )
        }

        return Result.success()
    }

    companion object {
        /** Filename prefix shared by writing new backups and recognising existing ones for pruning. */
        const val FILE_PREFIX = "glissanki-autobackup-"
        const val FILE_SUFFIX = ".json"
        const val BACKUP_MIME_TYPE = "application/json"

        /**
         * Sortable filename timestamp — lexicographic string order matches chronological order,
         * so [pruneOldBackups] can sort by plain filename without stat-ing each file's actual
         * last-modified time (which SAF/[DocumentFile] does not reliably expose across providers).
         */
        private val FILENAME_TIMESTAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss-SSS").withZone(ZoneOffset.UTC)

        /**
         * Deletes the oldest backup files in [folder] beyond [keepLastN], oldest first. Matches
         * files by [FILE_PREFIX]/[FILE_SUFFIX] so unrelated files the user may have placed in the
         * same folder are left untouched. Sorting is by filename (see [FILENAME_TIMESTAMP_FORMATTER]),
         * ascending oldest-to-newest, so `dropLast(keepLastN)` yields exactly the oldest files to
         * delete (or an empty list when there are already at most [keepLastN] of them).
         *
         * Public (not private) so it can be exercised directly in an instrumented test against a
         * [DocumentFile.fromFile] folder — a real SAF tree URI requires a persisted grant only
         * obtainable through the `ACTION_OPEN_DOCUMENT_TREE` picker, which an automated test can't
         * drive, but the pruning logic itself only depends on the generic [DocumentFile] API.
         */
        fun pruneOldBackups(folder: DocumentFile, keepLastN: Int) {
            val backupFiles = folder.listFiles()
                .filter { it.name?.startsWith(FILE_PREFIX) == true && it.name?.endsWith(FILE_SUFFIX) == true }
                .sortedBy { it.name }
            backupFiles.dropLast(keepLastN.coerceAtLeast(0)).forEach { it.delete() }
        }
    }
}
