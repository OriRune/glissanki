package com.glissanki.work

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import com.glissanki.GlissankiApplication
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

/**
 * Instrumented tests for [AutoBackupWorker].
 *
 * Two concerns are verified:
 * 1. The no-folder-chosen no-op path (via the real worker + real [GlissankiApplication.container]
 *    settings, mirroring [DailyReminderWorkerTest]'s harness).
 * 2. [AutoBackupWorker.pruneOldBackups]'s keep-last-N pruning logic — the acceptance-criterion
 *    piece (`docs/M39_M40_Phases.md` step 4: "seed N+2 files, run, assert exactly N remain, oldest
 *    pruned first"). This is exercised directly against a [DocumentFile.fromFile] folder rather
 *    than through a real `content://` SAF tree URI: a real tree URI requires a persisted grant
 *    only obtainable by driving the `ACTION_OPEN_DOCUMENT_TREE` picker UI, which an automated test
 *    can't do — but [AutoBackupWorker.pruneOldBackups] only depends on the generic [DocumentFile]
 *    API, so a file-backed [DocumentFile] exercises the exact same code path.
 */
@RunWith(AndroidJUnit4::class)
class AutoBackupWorkerTest {

    private lateinit var context: Context
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val app = context as GlissankiApplication
        settingsRepository = app.container.settingsRepository
        tempDir = File(context.cacheDir, "auto_backup_prune_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // No folder chosen → no-op, status untouched
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun worker_noOpsAndAlwaysSucceedsWhenNoFolderChosen() = runTest {
        val originalFolderUri = settingsRepository.autoBackupFolderUri.first()
        val sentinelTimestamp = Instant.parse("2020-01-01T00:00:00Z")
        try {
            settingsRepository.setAutoBackupFolderUri(null)
            settingsRepository.setLastAutoBackupStatus(succeeded = true, timestamp = sentinelTimestamp)

            val worker = TestListenableWorkerBuilder<AutoBackupWorker>(context).build()
            val result = worker.doWork()

            assertEquals(Result.success(), result)
            // No folder means nothing to do — the sentinel status must be left exactly as set.
            val status = settingsRepository.lastAutoBackupStatus.first()
            assertEquals(sentinelTimestamp, status?.timestamp)
            assertTrue(status?.succeeded == true)
        } finally {
            settingsRepository.setAutoBackupFolderUri(originalFolderUri)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Keep-last-N pruning
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun pruneOldBackups_keepsOnlyNewestN_deletesOldestFirst() {
        // Seed N+2 backup files with lexicographically increasing (oldest-to-newest) names, plus
        // one unrelated file that must survive untouched regardless of the prefix/suffix match.
        val keepLastN = 3
        val fileNames = (1..keepLastN + 2).map { i ->
            "${AutoBackupWorker.FILE_PREFIX}2024-01-%02d${AutoBackupWorker.FILE_SUFFIX}".format(i)
        }
        fileNames.forEach { name -> File(tempDir, name).writeText("{}") }
        val unrelatedFile = File(tempDir, "not-a-backup.txt").apply { writeText("keep me") }

        val folder = DocumentFile.fromFile(tempDir)
        AutoBackupWorker.pruneOldBackups(folder, keepLastN)

        val remainingNames = folder.listFiles().mapNotNull { it.name }.toSet()

        // The unrelated file is never touched by the prefix/suffix-filtered pruning.
        assertTrue(unrelatedFile.exists())
        assertTrue(remainingNames.contains(unrelatedFile.name))

        // Exactly the newest keepLastN backup files remain — the oldest two are pruned.
        val remainingBackupNames = remainingNames - unrelatedFile.name
        assertEquals(keepLastN, remainingBackupNames.size)
        assertEquals(fileNames.takeLast(keepLastN).toSet(), remainingBackupNames)
    }

    @Test
    fun pruneOldBackups_noOpWhenFewerThanKeepLastNExist() {
        val fileNames = listOf(1, 2).map { i ->
            "${AutoBackupWorker.FILE_PREFIX}2024-02-0$i${AutoBackupWorker.FILE_SUFFIX}"
        }
        fileNames.forEach { name -> File(tempDir, name).writeText("{}") }

        val folder = DocumentFile.fromFile(tempDir)
        AutoBackupWorker.pruneOldBackups(folder, keepLastN = 5)

        val remainingNames = folder.listFiles().mapNotNull { it.name }.toSet()
        assertEquals(fileNames.toSet(), remainingNames)
    }
}
