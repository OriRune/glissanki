package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    private lateinit var sectionRepo: SectionRepository
    private lateinit var repo: PracticeLogRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0
    private lateinit var seedSongId: String
    private lateinit var seedSectionId: String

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
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )
        sectionRepo = SectionRepository(
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = sharedNewId,
        )
        repo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )

        seedSongId = songRepo.createSong("Moonlight Sonata", "Beethoven", "Piano", 5)
        seedSectionId = sectionRepo.addSection(seedSongId, "Exposition")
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
    fun createPracticeLog_songLessLog_insertsWithNullSongId() = runTest {
        val id = createLog(
            songId = null,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.NEW_UNFAMILIAR,
        )
        val log = db.practiceLogDao().getById(id)
        assertNotNull(log)
        assertNull(log!!.songId)
        assertEquals(25, log.durationMinutes)
    }

    @Test
    fun createPracticeLog_songLessLog_createsNoMasteryHistoryOrSongUpdate() = runTest {
        // Even if the caller (incorrectly) passes a mastery change, a song-less log must not
        // write history or touch any song row — there's nothing to attribute it to.
        createLog(
            songId = null,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertTrue(db.masteryHistoryDao().getAll().isEmpty())
        // The seed song's mastery is untouched.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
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

    @Test
    fun deletePracticeLog_songLessLog_doesNotCrash() = runTest {
        val id = createLog(songId = null)
        repo.deletePracticeLog(id)
        assertNull(db.practiceLogDao().getById(id))
    }

    @Test
    fun updatePracticeLog_reassignSongLessLogToRealSong_appliesMasteryToNewSong() = runTest {
        val logId = createLog(
            songId = null,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.NEW_UNFAMILIAR,
        )
        val log = repo.observeLogsByDate(LocalDate.of(2026, 6, 21)).first().first { it.id == logId }

        repo.updatePracticeLog(
            log.copy(songId = seedSongId, masteryLevelAfter = MasteryLevel.LEARNING_SECTIONS)
        )

        assertEquals(seedSongId, db.practiceLogDao().getById(logId)!!.songId)
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(seedSongId)!!.masteryLevel)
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
    // deletePracticeLog — mastery reconciliation (M11)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deletePracticeLog_masteryBumpingLog_ownsLevel_revertsLevelAndRemovesHistory() = runTest {
        // Create a log that raises mastery from NEW to LEARNING.
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )

        repo.deletePracticeLog(logId)

        // Log is gone.
        assertNull(db.practiceLogDao().getById(logId))
        // Linked history entry removed.
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())
        // Song mastery reverted to the pre-session level.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    @Test
    fun deletePracticeLog_masteryBumpingLog_notOwner_removesHistoryButLeavesLevel() = runTest {
        // Log1 raises mastery NEW → LEARNING.
        val log1Id = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        // Log2 raises mastery LEARNING → SLOW (log2 is now the last-word owner).
        val log2Id = createLog(
            masteryBefore = MasteryLevel.LEARNING_SECTIONS,
            masteryAfter = MasteryLevel.SLOW_WITH_REFERENCE,
        )

        // Delete log1 — it no longer owns the current level (SLOW).
        repo.deletePracticeLog(log1Id)

        assertNull(db.practiceLogDao().getById(log1Id))
        assertNotNull(db.practiceLogDao().getById(log2Id))
        // Song stays at SLOW (unchanged).
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // Only log2's history entry remains.
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals(log2Id, history[0].practiceLogId)
    }

    @Test
    fun deletePracticeLog_noMasteryChange_noSongOrHistorySideEffects() = runTest {
        // Log with no mastery change (default: both NEW_UNFAMILIAR).
        val logId = createLog()

        repo.deletePracticeLog(logId)

        assertNull(db.practiceLogDao().getById(logId))
        // No history was created, none should exist.
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())
        // Song level untouched.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // updatePracticeLog — mastery reconciliation (M11)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun updatePracticeLog_changeMastery_replacesHistoryWithLogEditAndUpdatesSongLevel() = runTest {
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first()

        // Upgrade mastery further in the edit.
        repo.updatePracticeLog(log.copy(masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE))

        // Song level updated to the new after-level.
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // Old PRACTICE_COMPLETION entry is replaced by a PRACTICE_LOG_EDIT entry.
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals("PRACTICE_LOG_EDIT", history[0].source)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, history[0].oldLevel)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, history[0].newLevel)
        assertEquals(logId, history[0].practiceLogId)
    }

    @Test
    fun updatePracticeLog_resetMasteryToBeforeLevel_removesHistoryAndRevertsLevel() = runTest {
        createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first()

        // User undoes the mastery change: after == before.
        repo.updatePracticeLog(log.copy(masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR))

        // No history entry (no mastery change).
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())
        // Song mastery reverted (log owned the level before the edit).
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    @Test
    fun updatePracticeLog_ratingAndNotesOnly_preservesMasteryStateWithLogEditSource() = runTest {
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first()

        // Edit only rating and notes — mastery unchanged.
        repo.updatePracticeLog(log.copy(rating = SessionRating.HARD, notes = "Tough session"))

        // Log row updated.
        val updated = db.practiceLogDao().getById(logId)!!
        assertEquals("HARD", updated.rating)
        assertEquals("Tough session", updated.notes)
        // Song level preserved (log still owns LEARNING_SECTIONS).
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // History entry replaced with PRACTICE_LOG_EDIT (delete-then-reinsert is always applied
        // when after != before, even for non-mastery edits).
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals("PRACTICE_LOG_EDIT", history[0].source)
        assertEquals(logId, history[0].practiceLogId)
    }

    @Test
    fun updatePracticeLog_changeSong_rollsBackOldSongAndAppliesNewSong() = runTest {
        val otherSongId = songRepo.createSong("Other Song", "", "Guitar", 2)
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first()

        // Move the log to the other song.
        repo.updatePracticeLog(log.copy(songId = otherSongId))

        // Old song (seedSong): mastery reverted — log owned LEARNING_SECTIONS.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // Old song: no history entries linked to it.
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())

        // New song (otherSong): mastery set to LEARNING_SECTIONS.
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(otherSongId)!!.masteryLevel)
        // New song: PRACTICE_LOG_EDIT history entry inserted.
        val newHistory = db.masteryHistoryDao().getBySong(otherSongId)
        assertEquals(1, newHistory.size)
        assertEquals("PRACTICE_LOG_EDIT", newHistory[0].source)
        assertEquals(logId, newHistory[0].practiceLogId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Transaction atomicity (M26)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createPracticeLog_failureDuringMasteryHistoryInsert_leavesNoPartialRows() = runTest {
        val throwingRepo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = ThrowingMasteryHistoryDao(db.masteryHistoryDao()),
            now = { fixedNow },
            newId = { "id-fail" },
            database = db,
        )

        try {
            throwingRepo.createPracticeLog(
                songId = seedSongId,
                startedAt = fixedNow,
                completedAt = fixedNow,
                practiceDate = LocalDate.of(2026, 6, 21),
                durationMinutes = 25,
                rating = SessionRating.NORMAL,
                notes = "",
                masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
                masteryLevelAfter = MasteryLevel.LEARNING_SECTIONS,
                wasScheduled = false,
                scheduledTaskId = null,
            )
            fail("Expected the injected mastery-history failure to propagate")
        } catch (e: IllegalStateException) {
            // Expected — the transaction must have rolled back before this propagates.
        }

        // The whole transaction rolls back: no log row, no history row, song untouched — not a
        // half-written log with no history (which is what an un-transacted write would leave).
        assertNull(db.practiceLogDao().getById("id-fail"))
        assertTrue(db.masteryHistoryDao().getAll().isEmpty())
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    /** Delegates to a real DAO but fails the write M26's atomicity test needs to force. */
    private class ThrowingMasteryHistoryDao(
        private val delegate: MasteryHistoryDao,
    ) : MasteryHistoryDao by delegate {
        override suspend fun insert(entry: MasteryHistoryEntity) {
            throw IllegalStateException("Simulated failure for atomicity test")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // getRecentLogsForSong / getRecentLogsForSection (M38 tempo-milestone nudge)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun getRecentLogsForSong_returnsNewestFirstAndExcludesSectionTargetedLogs() = runTest {
        // Whole-song logs, oldest → newest.
        createLog(durationMinutes = 10)
        createLog(durationMinutes = 20)
        createLog(durationMinutes = 30)
        // A section-targeted log for the same song must never appear in the whole-song read.
        createLog(durationMinutes = 99, sectionId = seedSectionId)

        val recent = repo.getRecentLogsForSong(seedSongId, limit = 3)

        assertEquals(3, recent.size)
        assertEquals(listOf(30, 20, 10), recent.map { it.durationMinutes })
        assertTrue(recent.none { it.sectionId != null })
    }

    @Test
    fun getRecentLogsForSong_respectsLimit() = runTest {
        repeat(5) { i -> createLog(durationMinutes = i + 1) }

        val recent = repo.getRecentLogsForSong(seedSongId, limit = 3)

        assertEquals(3, recent.size)
        assertEquals(listOf(5, 4, 3), recent.map { it.durationMinutes })
    }

    @Test
    fun getRecentLogsForSection_returnsOnlyThatSectionsLogsNewestFirst() = runTest {
        val otherSectionId = sectionRepo.addSection(seedSongId, "Coda")
        createLog(durationMinutes = 10, sectionId = seedSectionId)
        createLog(durationMinutes = 20, sectionId = otherSectionId)
        createLog(durationMinutes = 30, sectionId = seedSectionId)
        createLog(durationMinutes = 40) // whole-song — must not leak into a section-scoped read

        val recent = repo.getRecentLogsForSection(seedSectionId, limit = 3)

        assertEquals(2, recent.size)
        assertEquals(listOf(30, 10), recent.map { it.durationMinutes })
        assertTrue(recent.all { it.sectionId == seedSectionId })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helper
    // ─────────────────────────────────────────────────────────────────────────

    private suspend fun createLog(
        songId: String? = seedSongId,
        date: LocalDate = LocalDate.of(2026, 6, 21),
        durationMinutes: Int = 25,
        rating: SessionRating = SessionRating.NORMAL,
        masteryBefore: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        masteryAfter: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        sectionId: String? = null,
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
        scheduledTaskId = null,
        sectionId = sectionId,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Section-aware mastery reconciliation (M37c)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createPracticeLog_sectionTargeted_updatesSectionMasteryNotSongMastery() = runTest {
        createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )

        // Section mastery updated.
        assertEquals(
            MasteryLevel.LEARNING_SECTIONS.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )
        // Parent song mastery untouched.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // No mastery_history row written for a section-targeted log.
        assertTrue(db.masteryHistoryDao().getAll().isEmpty())
    }

    @Test
    fun deletePracticeLog_sectionMasteryBumpingLog_ownsLevel_revertsSectionLevel() = runTest {
        // Create a section-targeted log that raises mastery from NEW to LEARNING.
        val logId = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )

        repo.deletePracticeLog(logId)

        // Log is gone.
        assertNull(db.practiceLogDao().getById(logId))
        // No history row existed to remove.
        assertTrue(db.masteryHistoryDao().getAll().isEmpty())
        // Section mastery reverted to the pre-session level.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.sectionDao().getById(seedSectionId)!!.masteryLevel)
    }

    @Test
    fun deletePracticeLog_sectionMasteryBumpingLog_notOwner_leavesLevel() = runTest {
        // Log1 raises section mastery NEW → LEARNING.
        val log1Id = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        // Log2 raises section mastery LEARNING → SLOW (log2 is now the last-word owner).
        val log2Id = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.LEARNING_SECTIONS,
            masteryAfter = MasteryLevel.SLOW_WITH_REFERENCE,
        )

        // Delete log1 — it no longer owns the current level (SLOW).
        repo.deletePracticeLog(log1Id)

        assertNull(db.practiceLogDao().getById(log1Id))
        assertNotNull(db.practiceLogDao().getById(log2Id))
        // Section stays at SLOW (unchanged).
        assertEquals(
            MasteryLevel.SLOW_WITH_REFERENCE.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )
    }

    @Test
    fun updatePracticeLog_sectionTargetedLog_preservesSectionIdAcrossEdit() = runTest {
        val logId = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first { it.id == logId }

        // Edit only rating and notes — not the song.
        repo.updatePracticeLog(log.copy(rating = SessionRating.HARD, notes = "Tough section"))

        val updated = db.practiceLogDao().getById(logId)!!
        assertEquals(seedSectionId, updated.sectionId)
        assertEquals("HARD", updated.rating)
        assertEquals("Tough section", updated.notes)
        // Section mastery preserved (log still owns LEARNING_SECTIONS).
        assertEquals(
            MasteryLevel.LEARNING_SECTIONS.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )
    }

    @Test
    fun updatePracticeLog_sectionTargetedLog_changeSong_clearsSectionAndRevertsOldSection() = runTest {
        val otherSongId = songRepo.createSong("Other Song", "", "Guitar", 2)
        val logId = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first { it.id == logId }

        // Move the log to a different song.
        repo.updatePracticeLog(log.copy(songId = otherSongId))

        // Persisted row now has sectionId cleared.
        val updated = db.practiceLogDao().getById(logId)!!
        assertNull(updated.sectionId)
        assertEquals(otherSongId, updated.songId)

        // Old section mastery reverted — the log owned LEARNING_SECTIONS.
        assertEquals(
            MasteryLevel.NEW_UNFAMILIAR.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )

        // New song's mastery applied per the existing whole-song apply logic.
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(otherSongId)!!.masteryLevel)
    }

    @Test
    fun updatePracticeLog_attachSectionToWholeSongLog_sameSong_revertsSongAndAppliesSection() = runTest {
        // Whole-song log bumps the song's mastery NEW → LEARNING.
        val logId = createLog(
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first { it.id == logId }

        // Edit (same song) to attach a section, same mastery levels.
        repo.updatePracticeLog(log.copy(sectionId = seedSectionId))

        val updated = db.practiceLogDao().getById(logId)!!
        assertEquals(seedSectionId, updated.sectionId)

        // Song relinquishes the mastery it no longer owns — reverted to the before-level.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)
        // Section becomes the fresh owner of the after-level.
        assertEquals(
            MasteryLevel.LEARNING_SECTIONS.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )
        // No stale mastery_history row survives the edit (section-targeted logs own none).
        assertTrue(db.masteryHistoryDao().getAll().isEmpty())
    }

    @Test
    fun updatePracticeLog_detachSectionFromLog_sameSong_revertsSectionAndAppliesSong() = runTest {
        // Section-targeted log bumps the section's mastery NEW → LEARNING.
        val logId = createLog(
            sectionId = seedSectionId,
            masteryBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryAfter = MasteryLevel.LEARNING_SECTIONS,
        )
        val log = repo.observeLogsBySong(seedSongId).first().first { it.id == logId }

        // Edit (same song) to clear the section attribution.
        repo.updatePracticeLog(log.copy(sectionId = null))

        val updated = db.practiceLogDao().getById(logId)!!
        assertNull(updated.sectionId)

        // Section relinquishes the mastery it no longer owns — reverted to the before-level.
        assertEquals(
            MasteryLevel.NEW_UNFAMILIAR.level,
            db.sectionDao().getById(seedSectionId)!!.masteryLevel,
        )
        // Song becomes the fresh owner and gets the after-level applied unconditionally — even
        // though the song's current level (untouched, still NEW_UNFAMILIAR) doesn't match the old
        // after-level, since the song was never the owner of that mastery before.
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }
}
