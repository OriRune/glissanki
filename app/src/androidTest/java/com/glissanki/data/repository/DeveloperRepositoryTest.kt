package com.glissanki.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.scheduler.BasicPracticeScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * Instrumented tests for [DeveloperRepository].
 *
 * Uses an in-memory Room database and a real [SettingsRepository] backed by a temp
 * DataStore file (same harness as [BackupRepositoryTest]). [onRecalculate] is
 * replaced with a counter so tests can assert it was invoked.
 */
@RunWith(AndroidJUnit4::class)
class DeveloperRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: DeveloperRepository
    private var recalcCount = 0
    private val fixedToday = LocalDate.of(2026, 6, 23)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, GlissankiDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val testScope = TestScope(UnconfinedTestDispatcher())
        val dsFile = File(context.cacheDir, "dev_repo_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }
        val settingsRepository = SettingsRepository(dataStore)
        val songRepository = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            database = db,
        )
        val practiceLogRepository = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            database = db,
        )
        val scheduleRepository = ScheduleRepository(scheduledTaskDao = db.scheduledTaskDao(), database = db)

        recalcCount = 0
        repo = DeveloperRepository(
            database = db,
            songDao = db.songDao(),
            practiceLogDao = db.practiceLogDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            scheduledTaskDao = db.scheduledTaskDao(),
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
            settingsRepository = settingsRepository,
            scheduler = BasicPracticeScheduler(),
            onRecalculate = { recalcCount++ },
            today = { fixedToday },
        )
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // generateSampleRepertoire
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun generateSampleRepertoire_insertsSamplePrefixedSongs() = runTest {
        repo.generateSampleRepertoire()
        val songs = db.songDao().getAll()
        assertTrue("Expected songs after generate", songs.isNotEmpty())
        assertTrue("All songs must start with sample-", songs.all { it.id.startsWith("sample-") })
    }

    @Test
    fun generateSampleRepertoire_insertsLogsAndHistory() = runTest {
        repo.generateSampleRepertoire()
        val logs = db.practiceLogDao().getAll()
        val history = db.masteryHistoryDao().getAll()
        assertTrue("Expect practice logs", logs.isNotEmpty())
        assertTrue("Expect mastery history", history.isNotEmpty())
        assertTrue("All logs reference sample- songs", logs.all { it.songId?.startsWith("sample-") == true })
    }

    @Test
    fun generateSampleRepertoire_invokesOnRecalculate() = runTest {
        repo.generateSampleRepertoire()
        assertTrue("onRecalculate must be called", recalcCount > 0)
    }

    @Test
    fun generateSampleRepertoire_isIdempotent() = runTest {
        repo.generateSampleRepertoire()
        val countAfterFirst = db.songDao().getAll().size
        repo.generateSampleRepertoire()
        val countAfterSecond = db.songDao().getAll().size
        assertEquals("Second generate should not add more songs", countAfterFirst, countAfterSecond)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // clearGeneratedTestData
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun clearGeneratedTestData_removesSampleRows() = runTest {
        repo.generateSampleRepertoire()
        assertTrue(db.songDao().getAll().isNotEmpty())
        repo.clearGeneratedTestData()
        assertEquals(0, db.songDao().getAll().size)
        assertEquals(0, db.practiceLogDao().getAll().size)
        assertEquals(0, db.masteryHistoryDao().getAll().size)
    }

    @Test
    fun clearGeneratedTestData_preservesRealSongs() = runTest {
        // Insert a real (non-prefixed) song
        val now = System.currentTimeMillis()
        db.songDao().insert(
            SongEntity(
                id = "real-song-1",
                title = "Real Song",
                composerArtist = "Composer",
                instrument = "Piano",
                difficulty = 3,
                masteryLevel = 4,
                needsMoreFrequentPractice = false,
                status = "ACTIVE",
                createdAt = now,
                updatedAt = now,
                retiredAt = null,
            )
        )

        repo.generateSampleRepertoire()
        repo.clearGeneratedTestData()

        val remaining = db.songDao().getAll()
        assertEquals("Only real song survives", 1, remaining.size)
        assertEquals("real-song-1", remaining[0].id)
    }

    @Test
    fun clearGeneratedTestData_invokesOnRecalculate() = runTest {
        repo.clearGeneratedTestData()
        assertTrue(recalcCount > 0)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // simulateMissedDays
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun simulateMissedDays_createsMissedTasks() = runTest {
        repo.generateSampleRepertoire()
        val beforeCount = db.scheduledTaskDao().getAll().size
        repo.simulateMissedDays(3)
        val tasks = db.scheduledTaskDao().getAll()
        val missedTasks = tasks.filter { it.status == "MISSED" && it.id.startsWith("sample-") }
        assertEquals("Expected 3 MISSED tasks", 3, missedTasks.size)
    }

    @Test
    fun simulateMissedDays_onEmptyRepo_doesNotCrash() = runTest {
        repo.simulateMissedDays(3)
        // No active songs → nothing inserted, but no crash either.
        assertEquals(0, db.scheduledTaskDao().getAll().size)
    }

    /** M29, report §3.3: repeat calls used to throw SQLiteConstraintException on the deterministic IDs. */
    @Test
    fun simulateMissedDays_isIdempotent() = runTest {
        repo.generateSampleRepertoire()
        repo.simulateMissedDays(3)
        val countAfterFirst = db.scheduledTaskDao().getAll().count { it.status == "MISSED" }
        repo.simulateMissedDays(3)
        val countAfterSecond = db.scheduledTaskDao().getAll().count { it.status == "MISSED" }
        assertEquals("Second call should replace, not duplicate", countAfterFirst, countAfterSecond)
    }

    @Test
    fun simulateMissedDays_clearedByClearGeneratedData() = runTest {
        repo.generateSampleRepertoire()
        repo.simulateMissedDays(3)
        assertTrue(db.scheduledTaskDao().getAll().any { it.id.startsWith("sample-missed-") })
        repo.clearGeneratedTestData()
        assertFalse(db.scheduledTaskDao().getAll().any { it.id.startsWith("sample-") })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // priorityScores
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun priorityScores_returnsOneEntryPerActiveSong() = runTest {
        repo.generateSampleRepertoire()
        val activeSongs = db.songDao().getAll().filter { it.status == "ACTIVE" }
        val scores = repo.priorityScores()
        assertEquals(
            "One score per active song",
            activeSongs.size,
            scores.size,
        )
    }

    @Test
    fun priorityScores_emptyWhenNoActiveSongs() = runTest {
        val scores = repo.priorityScores()
        assertEquals(0, scores.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // databaseCounts
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun databaseCounts_correctAfterGenerate() = runTest {
        repo.generateSampleRepertoire()
        val counts = repo.databaseCounts()
        assertEquals(8, counts.activeSongs)
        assertEquals(0, counts.retiredSongs)
        assertTrue("Expect practice logs", counts.practiceLogs > 0)
    }

    @Test
    fun databaseCounts_zeroOnEmptyDb() = runTest {
        val counts = repo.databaseCounts()
        assertEquals(0, counts.activeSongs)
        assertEquals(0, counts.practiceLogs)
        assertEquals(0, counts.masteryHistory)
        assertEquals(0, counts.scheduledTasks)
    }
}
