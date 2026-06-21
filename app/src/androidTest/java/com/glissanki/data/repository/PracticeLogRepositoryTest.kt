package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented tests for [PracticeLogRepository].
 *
 * Uses an in-memory Room database and injects fixed [Instant] / id providers for determinism.
 * A seed song is created before each test to satisfy the foreign-key constraint on practice logs.
 */
@RunWith(AndroidJUnit4::class)
class PracticeLogRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var songRepo: SongRepository
    private lateinit var repo: PracticeLogRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0
    private lateinit var seedSongId: String

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()

        idCounter = 0
        val sharedNewId: () -> String = { "id-${++idCounter}" }

        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            now = { fixedNow },
            newId = sharedNewId,
        )
        repo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            now = { fixedNow },
            newId = sharedNewId,
        )

        seedSongId = songRepo.createSong("Moonlight Sonata", "Beethoven", "Piano", 5)
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // createPracticeLog
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createPracticeLog_insertsLog() = runTest {
        val id = createLog()
        val log = db.practiceLogDao().getById(id)
        assertNotNull(log)
        assertEquals(seedSongId, log!!.songId)
        assertEquals(25, log.durationMinutes)
        assertEquals("NORMAL", log.rating)
    }

    @Test
    fun createPracticeLog_whenMasteryUnchanged_doesNotWriteHistory() = runTest {
        createLog(masteryBefore = MasteryLevel.NEW_UNFAMILIAR, masteryAfter = MasteryLevel.NEW_UNFAMILIAR)
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())
    }

    @Test
    fun createPracticeLog_whenMasteryChanged_writesHistoryAndUpdatesSong() = runTest {
        createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        // Mastery history created
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, history[0].oldLevel)
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, history[0].newLevel)
        assertEquals("PRACTICE_COMPLETION", history[0].source)

        // Song mastery updated
        val song = db.songDao().getById(seedSongId)!!
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, song.masteryLevel)
    }

    @Test
    fun createPracticeLog_historyLinkedToPracticeLog() = runTest {
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.SLOW_WITH_REFERENCE,
        )
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(logId, history[0].practiceLogId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // observeLogsByDate / observeLogsBySong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun observeLogsByDate_returnsOnlyMatchingDate() = runTest {
        createLog(date = LocalDate.of(2026, 6, 21))
        createLog(date = LocalDate.of(2026, 6, 20))
        val logs = repo.observeLogsByDate(LocalDate.of(2026, 6, 21)).first()
        assertEquals(1, logs.size)
        assertEquals(LocalDate.of(2026, 6, 21), logs[0].practiceDate)
    }

    @Test
    fun observeLogsBySong_returnsOnlyMatchingSong() = runTest {
        val otherId = songRepo.createSong("Other Song", "Other", "Guitar", 2)
        createLog(songId = seedSongId)
        createLog(songId = otherId)
        val logs = repo.observeLogsBySong(seedSongId).first()
        assertEquals(1, logs.size)
        assertEquals(seedSongId, logs[0].songId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // updatePracticeLog
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun updatePracticeLog_changesRatingAndNotes() = runTest {
        val id = createLog()
        val log = repo.observeLogsBySong(seedSongId).first().first()
        repo.updatePracticeLog(log.copy(rating = SessionRating.EASY, notes = "Great!"))

        val updated = db.practiceLogDao().getById(id)!!
        assertEquals("EASY", updated.rating)
        assertEquals("Great!", updated.notes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // deletePracticeLog
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deletePracticeLog_removesLog() = runTest {
        val id = createLog()
        repo.deletePracticeLog(id)
        assertNull(db.practiceLogDao().getById(id))
    }

    @Test
    fun deletePracticeLog_nonexistentId_doesNotCrash() = runTest {
        repo.deletePracticeLog("does-not-exist")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Stats
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun totalMinutesBySong_sumsCorrectly() = runTest {
        createLog(durationMinutes = 25)
        createLog(durationMinutes = 30)
        assertEquals(55, repo.totalMinutesBySong(seedSongId))
    }

    @Test
    fun countBySong_countsCorrectly() = runTest {
        createLog()
        createLog()
        assertEquals(2, repo.countBySong(seedSongId))
    }

    @Test
    fun totalMinutes_sumsAllLogs() = runTest {
        createLog(durationMinutes = 20)
        createLog(durationMinutes = 15)
        assertEquals(35, repo.totalMinutes())
    }

    @Test
    fun totalCount_countsAllLogs() = runTest {
        createLog()
        createLog()
        assertEquals(2, repo.totalCount())
    }

    @Test
    fun totalMinutesBySong_returnsZeroWhenNoLogs() = runTest {
        assertEquals(0, repo.totalMinutesBySong(seedSongId))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helper
    // ─────────────────────────────────────────────────────────────────────────

    private suspend fun createLog(
        songId: String = seedSongId,
        date: LocalDate = LocalDate.of(2026, 6, 21),
        durationMinutes: Int = 25,
        rating: SessionRating = SessionRating.NORMAL,
        masteryBefore: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        masteryAfter: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
    ): String = repo.createPracticeLog(
        songId = songId,
        startedAt = fixedNow,
        completedAt = Instant.ofEpochMilli(fixedNow.toEpochMilli() + durationMinutes * 60_000L),
        practiceDate = date,
        durationMinutes = durationMinutes,
        rating = rating,
        notes = "",
        masteryLevelBefore = masteryBefore,
        masteryLevelAfter = masteryAfter,
        wasScheduled = false,
    )
}
