package com.glissanki.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SectionEntity
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.db.entities.SongSchedulingStateEntity
import com.glissanki.data.db.entities.SongTagEntity
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.SchedulerEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.DayOfWeek

/**
 * Instrumented tests for [BackupRepository] destructive data-tool methods:
 * [BackupRepository.resetSchedule], [BackupRepository.deletePracticeHistory],
 * and [BackupRepository.deleteAllData]; and (M40 Step 6) the additive
 * [BackupRepository.mergeBackup].
 *
 * Uses an in-memory Room database. The [onRecalculate] lambda is replaced with a
 * flag so tests can assert it was invoked without touching the real scheduler.
 *
 * Export / import paths are covered by the JVM-level [BackupDataTest]; this file
 * focuses on the three destructive operations, mergeBackup, and their FK-safety.
 */
@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: BackupRepository
    private lateinit var settingsRepository: SettingsRepository
    private var recalcInvoked = false

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        db = Room.inMemoryDatabaseBuilder(context, GlissankiDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        // SettingsRepository needs a DataStore backed by a temp file.
        val testScope = TestScope(UnconfinedTestDispatcher())
        val dsFile = File(context.cacheDir, "backup_repo_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }
        settingsRepository = SettingsRepository(dataStore)

        recalcInvoked = false
        repo = BackupRepository(
            database = db,
            songDao = db.songDao(),
            practiceLogDao = db.practiceLogDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            scheduledTaskDao = db.scheduledTaskDao(),
            settingsRepository = settingsRepository,
            songSchedulingStateDao = db.songSchedulingStateDao(),
            songTagDao = db.songTagDao(),
            setlistDao = db.setlistDao(),
            sectionDao = db.sectionDao(),
            onRecalculate = { recalcInvoked = true },
        )
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // Seed helpers
    // ─────────────────────────────────────────────────────────────────────────

    private val now = 1_000_000L

    private suspend fun insertSong(
        id: String = "song-1",
        scheduleDoubleSessions: Boolean = false,
        estimatedDurationMinutes: Int? = null,
        notes: String = "",
        referenceLinks: List<ReferenceLink> = emptyList(),
        tags: List<String> = emptyList(),
        targetTempoBpm: Int? = null,
    ): String {
        db.songDao().insert(
            SongEntity(
                id = id,
                title = "Test Song",
                composerArtist = "Composer",
                instrument = "Piano",
                difficulty = 3,
                masteryLevel = 3,
                needsMoreFrequentPractice = false,
                scheduleDoubleSessions = scheduleDoubleSessions,
                status = "ACTIVE",
                createdAt = now,
                updatedAt = now,
                retiredAt = null,
                estimatedDurationMinutes = estimatedDurationMinutes,
                notes = notes,
                referenceLinks = referenceLinks,
                targetTempoBpm = targetTempoBpm,
            ),
        )
        // M35c: tags live in a separate junction table, not on SongEntity itself.
        tags.forEach { tag -> db.songTagDao().insert(SongTagEntity(songId = id, tag = tag)) }
        return id
    }

    private suspend fun insertLog(
        id: String = "log-1",
        songId: String? = "song-1",
        sectionId: String? = null,
        achievedTempoBpm: Int? = null,
        hasRecording: Boolean = false,
    ): String {
        db.practiceLogDao().insert(
            PracticeLogEntity(
                id = id,
                songId = songId,
                startedAt = now,
                completedAt = now + 1_800_000,
                practiceDate = "2026-06-23",
                durationMinutes = 30,
                rating = "NORMAL",
                notes = "",
                masteryLevelBefore = 3,
                masteryLevelAfter = 3,
                wasScheduled = true,
                scheduledTaskId = null,
                createdAt = now,
                updatedAt = now,
                sectionId = sectionId,
                achievedTempoBpm = achievedTempoBpm,
                hasRecording = hasRecording,
            ),
        )
        return id
    }

    private suspend fun insertHistory(id: String = "hist-1", songId: String = "song-1"): String {
        db.masteryHistoryDao().insert(
            MasteryHistoryEntity(
                id = id,
                songId = songId,
                changedAt = now,
                oldLevel = 2,
                newLevel = 3,
                source = "PRACTICE_COMPLETION",
                practiceLogId = null,
            ),
        )
        return id
    }

    private suspend fun insertTask(id: String = "task-1", songId: String = "song-1"): String {
        db.scheduledTaskDao().insertTask(
            ScheduledTaskEntity(
                id = id,
                scheduledDate = "2026-06-23",
                status = "SCHEDULED",
                isOptionalReview = false,
                isGrouped = false,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.scheduledTaskDao().insertTaskSong(
            ScheduledTaskSongEntity(
                taskId = id,
                songId = songId,
                allocatedMinutes = 30,
                displayOrder = 0,
            ),
        )
        return id
    }

    // ─────────────────────────────────────────────────────────────────────────
    // resetSchedule
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun resetSchedule_invokesOnRecalculate() = runTest {
        repo.resetSchedule()
        assertTrue("onRecalculate must be called by resetSchedule", recalcInvoked)
    }

    @Test
    fun resetSchedule_onEmptyDb_doesNotCrash() = runTest {
        repo.resetSchedule()
        assertTrue(recalcInvoked)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // deletePracticeHistory
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deletePracticeHistory_removesLogsAndHistory() = runTest {
        val songId = insertSong()
        insertLog(songId = songId)
        insertHistory(songId = songId)

        repo.deletePracticeHistory()

        assertEquals(0, db.practiceLogDao().getAll().size)
        assertEquals(0, db.masteryHistoryDao().getAll().size)
    }

    @Test
    fun deletePracticeHistory_preservesSongsAndSchedule() = runTest {
        val songId = insertSong()
        insertLog(songId = songId)
        insertHistory(songId = songId)
        insertTask(songId = songId)

        repo.deletePracticeHistory()

        // Songs untouched — masteryLevel on the entity is unchanged
        val songs = db.songDao().getAll()
        assertEquals(1, songs.size)
        assertEquals(3, songs[0].masteryLevel)

        // Scheduled task and its join row untouched
        val tasks = db.scheduledTaskDao().getAll()
        assertEquals(1, tasks.size)
        val taskSongs = db.scheduledTaskDao().getSongsForTask("task-1")
        assertEquals(1, taskSongs.size)
    }

    @Test
    fun deletePracticeHistory_invokesOnRecalculate() = runTest {
        insertSong()
        repo.deletePracticeHistory()
        assertTrue("onRecalculate must be called by deletePracticeHistory", recalcInvoked)
    }

    @Test
    fun deletePracticeHistory_onEmptyDb_doesNotCrash() = runTest {
        repo.deletePracticeHistory()
        assertTrue(recalcInvoked)
        assertEquals(0, db.practiceLogDao().getAll().size)
        assertEquals(0, db.masteryHistoryDao().getAll().size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // deleteAllData
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deleteAllData_wipesAllFiveTables() = runTest {
        val songId = insertSong()
        insertLog(songId = songId)
        insertHistory(songId = songId)
        insertTask(songId = songId)

        repo.deleteAllData()

        assertEquals(0, db.songDao().getAll().size)
        assertEquals(0, db.practiceLogDao().getAll().size)
        assertEquals(0, db.masteryHistoryDao().getAll().size)
        assertEquals(0, db.scheduledTaskDao().getAll().size)
        // Join table cleared; verify via task lookup
        assertEquals(0, db.scheduledTaskDao().getSongsForTask("task-1").size)
    }

    @Test
    fun deleteAllData_invokesOnRecalculate() = runTest {
        insertSong()
        repo.deleteAllData()
        assertTrue("onRecalculate must be called by deleteAllData", recalcInvoked)
    }

    @Test
    fun deleteAllData_onEmptyDb_doesNotCrash() = runTest {
        repo.deleteAllData()
        assertTrue(recalcInvoked)
        assertEquals(0, db.songDao().getAll().size)
    }

    @Test
    fun deleteAllData_multipleSongsAndLogs_allRemoved() = runTest {
        val songId1 = insertSong("song-1")
        val songId2 = insertSong("song-2")
        insertLog("log-1", songId1)
        insertLog("log-2", songId2)
        insertHistory("hist-1", songId1)
        insertHistory("hist-2", songId2)
        insertTask("task-1", songId1)

        repo.deleteAllData()

        assertEquals(0, db.songDao().getAll().size)
        assertEquals(0, db.practiceLogDao().getAll().size)
        assertEquals(0, db.masteryHistoryDao().getAll().size)
        assertEquals(0, db.scheduledTaskDao().getAll().size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // exportBackup / importBackup round-trip (M23, report §4.3 item 7)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSongLessLog() = runTest {
        insertSong()
        insertLog(id = "log-time-only", songId = null)

        val backup = repo.exportBackup()
        repo.importBackup(backup)

        val logs = db.practiceLogDao().getAll()
        assertEquals(1, logs.size)
        assertNull(logs[0].songId)
        assertEquals(30, logs[0].durationMinutes)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsMixOfSongAttachedAndSongLessLogs() = runTest {
        val songId = insertSong()
        insertLog(id = "log-attached", songId = songId)
        insertLog(id = "log-time-only", songId = null)

        val backup = repo.exportBackup()
        repo.importBackup(backup)

        val logs = db.practiceLogDao().getAll().associateBy { it.id }
        assertEquals(2, logs.size)
        assertEquals(songId, logs["log-attached"]!!.songId)
        assertNull(logs["log-time-only"]!!.songId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M24: lossless round-trip, single recalculation, versioning, malformed input
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsAllSettingsAndScheduleDoubleSessions() = runTest {
        settingsRepository.setPracticeDays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY))
        settingsRepository.setSessionLength(40)
        settingsRepository.setOptionalReviewsEnabled(false)
        settingsRepository.setUserInstruments(listOf("Violin", "Cello"))
        insertSong(scheduleDoubleSessions = true)

        val backup = repo.exportBackup()
        assertEquals(false, backup.settings.optionalReviewsEnabled)
        assertEquals(listOf("Violin", "Cello"), backup.settings.userInstruments)
        assertTrue(backup.songs[0].scheduleDoubleSessions)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        settingsRepository.setOptionalReviewsEnabled(true)
        settingsRepository.setUserInstruments(emptyList())

        repo.importBackup(backup)

        val restored = settingsRepository.settings.first()
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), restored.practiceDays)
        assertEquals(40, restored.sessionLengthMinutes)
        assertEquals(false, restored.optionalReviewsEnabled)
        assertEquals(listOf("Violin", "Cello"), restored.userInstruments)

        val songs = db.songDao().getAll()
        assertEquals(1, songs.size)
        assertTrue(songs[0].scheduleDoubleSessions)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M33: SongSchedulingState backup v3 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSchedulingStateAndSchedulerEngine() = runTest {
        val songId = insertSong()
        db.songSchedulingStateDao().upsert(
            SongSchedulingStateEntity(
                songId = songId,
                stabilityDays = 9.4,
                hardRatingStreak = 0,
                easyRatingStreak = 4,
                lastUpdatedDate = "2026-06-20",
            )
        )
        settingsRepository.setSchedulerEngine(SchedulerEngine.BASIC)

        val backup = repo.exportBackup()
        assertEquals(1, backup.schedulingStates.size)
        assertEquals("BASIC", backup.settings.schedulerEngine)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.songSchedulingStateDao().deleteAll()
        settingsRepository.setSchedulerEngine(SchedulerEngine.ADAPTIVE)

        repo.importBackup(backup)

        val restoredState = db.songSchedulingStateDao().getBySong(songId)
        assertEquals(9.4, restoredState?.stabilityDays ?: 0.0, 0.0001)
        assertEquals(4, restoredState?.easyRatingStreak)
        val restoredSettings = settingsRepository.settings.first()
        assertEquals(SchedulerEngine.BASIC, restoredSettings.schedulerEngine)
    }

    @Test
    fun importBackup_backfillsSchedulingStateViaReplay_whenBackupHasNone() = runTest {
        // Simulates importing a v1/v2 backup (schedulingStates empty) — the imported song's
        // history should still be replayed into a fresh scheduling state rather than left absent.
        // insertSong() defaults to masteryLevel 3 (initial stability 2.0); one NORMAL-rated
        // session replays to min(2.0, 2.0 * 1.05) = 2.0 (capped at the level baseline).
        val songId = insertSong()
        insertLog(id = "log-1", songId = songId)

        val backup = repo.exportBackup()
        assertTrue("A v1/v2-shaped export has no scheduling states", backup.schedulingStates.isEmpty())

        repo.importBackup(backup)

        val restoredState = db.songSchedulingStateDao().getBySong(songId)
        assertTrue("Import should backfill a scheduling state via replay", restoredState != null)
        assertEquals(2.0, restoredState?.stabilityDays ?: 0.0, 0.0001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M34: estimatedDurationMinutes + dailyTimeBudgetMinutes backup v4 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsEstimatedDurationAndDailyTimeBudget() = runTest {
        val songId = insertSong(estimatedDurationMinutes = 40)
        settingsRepository.setDailyTimeBudget(90)

        val backup = repo.exportBackup()
        assertEquals(40, backup.songs.first { it.id == songId }.estimatedDurationMinutes)
        assertEquals(90, backup.settings.dailyTimeBudgetMinutes)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        settingsRepository.setDailyTimeBudget(25)

        repo.importBackup(backup)

        val restoredSong = db.songDao().getById(songId)
        assertEquals(40, restoredSong?.estimatedDurationMinutes)
        val restoredSettings = settingsRepository.settings.first()
        assertEquals(90, restoredSettings.dailyTimeBudgetMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M35b: notes + referenceLinks backup v5 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsNotesAndReferenceLinks() = runTest {
        val links = listOf(
            ReferenceLink(label = "Performance", url = "https://example.com/video"),
            ReferenceLink(url = "https://example.com/score"),
        )
        val songId = insertSong(notes = "Watch the pedaling", referenceLinks = links)

        val backup = repo.exportBackup()
        assertEquals("Watch the pedaling", backup.songs.first { it.id == songId }.notes)
        assertEquals(2, backup.songs.first { it.id == songId }.referenceLinks.size)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.songDao().update(
            db.songDao().getById(songId)!!.copy(notes = "", referenceLinks = emptyList()),
        )

        repo.importBackup(backup)

        val restoredSong = db.songDao().getById(songId)
        assertEquals("Watch the pedaling", restoredSong?.notes)
        assertEquals(links, restoredSong?.referenceLinks)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M35c: tags backup v6 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsTags() = runTest {
        val songId = insertSong(tags = listOf("recital", "sight-reading"))

        val backup = repo.exportBackup()
        assertEquals(setOf("recital", "sight-reading"), backup.songs.first { it.id == songId }.tags.toSet())

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.songTagDao().deleteForSong(songId)
        assertTrue(db.songTagDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restoredTags = db.songTagDao().getAll().filter { it.songId == songId }.map { it.tag }
        assertEquals(setOf("recital", "sight-reading"), restoredTags.toSet())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M35d: setlists backup v7 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSetlists() = runTest {
        val songId = insertSong()
        db.setlistDao().insertSetlist(
            SetlistEntity(id = "sl1", name = "Autumn Recital", createdAt = now, updatedAt = now)
        )
        db.setlistDao().insertSetlistSong(
            SetlistSongEntity(setlistId = "sl1", songId = songId, displayOrder = 0)
        )

        val backup = repo.exportBackup()
        val exportedSetlist = backup.setlists.first { it.id == "sl1" }
        assertEquals("Autumn Recital", exportedSetlist.name)
        assertEquals(listOf(songId), exportedSetlist.songs.map { it.songId })

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.setlistDao().deleteAllSetlistSongs()
        db.setlistDao().deleteAll()
        assertTrue(db.setlistDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restored = db.setlistDao().getAll()
        assertEquals(1, restored.size)
        assertEquals("Autumn Recital", restored[0].name)
        val restoredSongs = db.setlistDao().getAllSetlistSongs().filter { it.setlistId == "sl1" }
        assertEquals(listOf(songId), restoredSongs.map { it.songId })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M36a: setlist performanceDate backup v8 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSetlistPerformanceDate() = runTest {
        db.setlistDao().insertSetlist(
            SetlistEntity(
                id = "sl1", name = "Autumn Recital", createdAt = now, updatedAt = now,
                performanceDate = "2026-08-15",
            )
        )

        val backup = repo.exportBackup()
        assertEquals("2026-08-15", backup.setlists.first { it.id == "sl1" }.performanceDate)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.setlistDao().deleteAllSetlistSongs()
        db.setlistDao().deleteAll()
        assertTrue(db.setlistDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restored = db.setlistDao().getAll().first { it.id == "sl1" }
        assertEquals("2026-08-15", restored.performanceDate)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsNullSetlistPerformanceDate() = runTest {
        db.setlistDao().insertSetlist(
            SetlistEntity(id = "sl1", name = "Autumn Recital", createdAt = now, updatedAt = now, performanceDate = null)
        )

        val backup = repo.exportBackup()
        assertNull(backup.setlists.first { it.id == "sl1" }.performanceDate)

        db.setlistDao().deleteAllSetlistSongs()
        db.setlistDao().deleteAll()
        repo.importBackup(backup)

        assertNull(db.setlistDao().getAll().first { it.id == "sl1" }.performanceDate)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M37a: sections + practice_logs.section_id backup v9 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSectionAndTaggedLog() = runTest {
        val songId = insertSong()
        db.sectionDao().insert(
            SectionEntity(
                id = "sec1", songId = songId, name = "Development",
                masteryLevel = 2, displayOrder = 0, createdAt = now, updatedAt = now,
            )
        )
        insertLog(id = "log-1", songId = songId, sectionId = "sec1")

        val backup = repo.exportBackup()
        val exportedSection = backup.sections.first { it.id == "sec1" }
        assertEquals("Development", exportedSection.name)
        assertEquals("sec1", backup.practiceLogs.first { it.id == "log-1" }.sectionId)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.practiceLogDao().deleteAll()
        db.sectionDao().deleteAll()
        assertTrue(db.sectionDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restoredSection = db.sectionDao().getAll().first { it.id == "sec1" }
        assertEquals("Development", restoredSection.name)
        assertEquals(2, restoredSection.masteryLevel)
        val restoredLog = db.practiceLogDao().getAll().first { it.id == "log-1" }
        assertEquals("sec1", restoredLog.sectionId)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsRetiredSection() = runTest {
        val songId = insertSong()
        db.sectionDao().insert(
            SectionEntity(
                id = "sec1", songId = songId, name = "Coda",
                masteryLevel = 5, displayOrder = 0, retiredAt = now, createdAt = now, updatedAt = now,
            )
        )

        val backup = repo.exportBackup()
        assertEquals(now, backup.sections.first { it.id == "sec1" }.retiredAt?.let { java.time.Instant.parse(it).toEpochMilli() })

        db.sectionDao().deleteAll()
        repo.importBackup(backup)

        val restored = db.sectionDao().getAll().first { it.id == "sec1" }
        assertEquals(now, restored.retiredAt)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M37b: scheduled_task_songs.section_id backup v10 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsScheduledTaskSongSectionId() = runTest {
        val songId = insertSong()
        db.sectionDao().insert(
            SectionEntity(
                id = "sec1", songId = songId, name = "Development",
                masteryLevel = 2, displayOrder = 0, createdAt = now, updatedAt = now,
            )
        )
        db.scheduledTaskDao().insertTask(
            ScheduledTaskEntity(
                id = "task-1", scheduledDate = "2026-06-23", status = "SCHEDULED",
                isOptionalReview = false, isGrouped = false, createdAt = now, updatedAt = now,
            ),
        )
        db.scheduledTaskDao().insertTaskSong(
            ScheduledTaskSongEntity(
                taskId = "task-1", songId = songId, allocatedMinutes = 12, displayOrder = 0,
                sectionId = "sec1",
            ),
        )

        val backup = repo.exportBackup()
        val exportedSong = backup.scheduledTasks.first { it.id == "task-1" }.songs.first()
        assertEquals("sec1", exportedSong.sectionId)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.scheduledTaskDao().deleteAllTaskSongs()
        db.scheduledTaskDao().deleteAll()

        repo.importBackup(backup)

        val restoredTaskSong = db.scheduledTaskDao().getSongsForTask("task-1").first()
        assertEquals("sec1", restoredTaskSong.sectionId)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsNullScheduledTaskSongSectionId() = runTest {
        val songId = insertSong()
        insertTask(songId = songId) // insertTask's helper leaves sectionId null (whole-song slot)

        val backup = repo.exportBackup()
        assertNull(backup.scheduledTasks.first { it.id == "task-1" }.songs.first().sectionId)

        db.scheduledTaskDao().deleteAllTaskSongs()
        db.scheduledTaskDao().deleteAll()
        repo.importBackup(backup)

        assertNull(db.scheduledTaskDao().getSongsForTask("task-1").first().sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M38: tempo-tracking fields backup v11 round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun exportBackup_thenImportBackup_roundTripsSongTargetTempoBpm() = runTest {
        val songId = insertSong(targetTempoBpm = 120)

        val backup = repo.exportBackup()
        assertEquals(120, backup.songs.first { it.id == songId }.targetTempoBpm)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.songDao().update(db.songDao().getById(songId)!!.copy(targetTempoBpm = null))

        repo.importBackup(backup)

        val restoredSong = db.songDao().getById(songId)
        assertEquals(120, restoredSong?.targetTempoBpm)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsNullSongTargetTempoBpm() = runTest {
        val songId = insertSong(targetTempoBpm = null)

        val backup = repo.exportBackup()
        assertNull(backup.songs.first { it.id == songId }.targetTempoBpm)

        repo.importBackup(backup)

        assertNull(db.songDao().getById(songId)?.targetTempoBpm)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsSectionTargetTempoBpm() = runTest {
        val songId = insertSong()
        db.sectionDao().insert(
            SectionEntity(
                id = "sec1", songId = songId, name = "Development",
                masteryLevel = 2, displayOrder = 0, createdAt = now, updatedAt = now,
                targetTempoBpm = 88,
            )
        )

        val backup = repo.exportBackup()
        assertEquals(88, backup.sections.first { it.id == "sec1" }.targetTempoBpm)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.sectionDao().deleteAll()
        assertTrue(db.sectionDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restoredSection = db.sectionDao().getAll().first { it.id == "sec1" }
        assertEquals(88, restoredSection.targetTempoBpm)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsPracticeLogAchievedTempoBpm() = runTest {
        val songId = insertSong()
        insertLog(id = "log-1", songId = songId, achievedTempoBpm = 96)

        val backup = repo.exportBackup()
        assertEquals(96, backup.practiceLogs.first { it.id == "log-1" }.achievedTempoBpm)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.practiceLogDao().deleteAll()
        assertTrue(db.practiceLogDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restoredLog = db.practiceLogDao().getAll().first { it.id == "log-1" }
        assertEquals(96, restoredLog.achievedTempoBpm)
    }

    @Test
    fun exportBackup_thenImportBackup_roundTripsPracticeLogHasRecording() = runTest {
        val songId = insertSong()
        insertLog(id = "log-1", songId = songId, hasRecording = true)
        insertLog(id = "log-2", songId = songId, hasRecording = false)

        val backup = repo.exportBackup()
        assertTrue(backup.practiceLogs.first { it.id == "log-1" }.hasRecording)
        assertFalse(backup.practiceLogs.first { it.id == "log-2" }.hasRecording)

        // Mutate current state so the post-import assertions prove restoration, not survival.
        db.practiceLogDao().deleteAll()
        assertTrue(db.practiceLogDao().getAll().isEmpty())

        repo.importBackup(backup)

        val restoredLogs = db.practiceLogDao().getAll()
        assertTrue(restoredLogs.first { it.id == "log-1" }.hasRecording)
        assertFalse(restoredLogs.first { it.id == "log-2" }.hasRecording)
    }

    @Test
    fun parse_preM40Step7Backup_defaultsHasRecordingToFalse() = runTest {
        // A pre-M40-Step-7 backup JSON has no `hasRecording` key on its practice logs at all —
        // ignoreUnknownKeys/field-default deserialization must fall back to false rather than
        // failing to parse, mirroring every prior additive-field backup-compat test in this file.
        val json = """
            {
              "version": 11,
              "exportedAt": "2026-06-23T00:00:00Z",
              "settings": {
                "practiceDays": [],
                "sessionLengthMinutes": 25,
                "maxSessionsPerDay": 3,
                "notificationsEnabled": false,
                "notificationHour": 18,
                "notificationMinute": 0,
                "themeMode": "SYSTEM",
                "paletteId": "default",
                "vacationModeEnabled": false,
                "vacationStartDate": null,
                "vacationEndDate": null,
                "developerModeEnabled": false
              },
              "songs": [],
              "practiceLogs": [
                {
                  "id": "log-1",
                  "songId": null,
                  "startedAt": "2026-06-23T00:00:00Z",
                  "completedAt": "2026-06-23T00:30:00Z",
                  "practiceDate": "2026-06-23",
                  "durationMinutes": 30,
                  "rating": "NORMAL",
                  "notes": "",
                  "masteryLevelBefore": "NEW_UNFAMILIAR",
                  "masteryLevelAfter": "NEW_UNFAMILIAR",
                  "wasScheduled": false,
                  "scheduledTaskId": null,
                  "createdAt": "2026-06-23T00:00:00Z",
                  "updatedAt": "2026-06-23T00:00:00Z"
                }
              ],
              "masteryHistory": [],
              "scheduledTasks": []
            }
        """.trimIndent()

        val result = repo.parse(json)
        assertTrue(result.isSuccess)
        assertFalse(result.getOrThrow().practiceLogs.single().hasRecording)
    }

    @Test
    fun importBackup_triggersExactlyOneRecalculation() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val testScope = TestScope(UnconfinedTestDispatcher())
        val dsFile = File(context.cacheDir, "backup_repo_test_counting_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }

        var recalcCount = 0
        val countingSettingsRepository = SettingsRepository(dataStore, onDataChanged = { recalcCount++ })
        val countingRepo = BackupRepository(
            database = db,
            songDao = db.songDao(),
            practiceLogDao = db.practiceLogDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            scheduledTaskDao = db.scheduledTaskDao(),
            settingsRepository = countingSettingsRepository,
            onRecalculate = { recalcCount++ },
        )

        insertSong()
        val backup = countingRepo.exportBackup()
        recalcCount = 0

        countingRepo.importBackup(backup)

        assertEquals(
            "importBackup must trigger exactly one recalculation, not one per restored setting",
            1,
            recalcCount,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M40 Step 6: mergeBackup — additive union, existing on-device data always wins
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun mergeBackup_addsNewRowsButLeavesCollidingIdsAndSettingsCompletelyUntouched() = runTest {
        // Seed a full on-device dataset across every backup-covered table.
        val songId1 = insertSong(id = "song-1", tags = listOf("recital"))
        insertLog(id = "log-1", songId = songId1)
        insertHistory(id = "hist-1", songId = songId1)
        insertTask(id = "task-1", songId = songId1)
        db.setlistDao().insertSetlist(SetlistEntity(id = "sl-1", name = "Recital", createdAt = now, updatedAt = now))
        db.setlistDao().insertSetlistSong(SetlistSongEntity(setlistId = "sl-1", songId = songId1, displayOrder = 0))
        db.sectionDao().insert(
            SectionEntity(
                id = "sec-1", songId = songId1, name = "Intro",
                masteryLevel = 2, displayOrder = 0, createdAt = now, updatedAt = now,
            )
        )
        db.songSchedulingStateDao().upsert(
            SongSchedulingStateEntity(
                songId = songId1, stabilityDays = 5.0, hardRatingStreak = 0,
                easyRatingStreak = 1, lastUpdatedDate = "2026-06-01",
            )
        )
        settingsRepository.setSessionLength(45)

        // Snapshot the current (pre-mutation) state as the "incoming" backup file.
        val originalBackup = repo.exportBackup()

        // Diverge the on-device copies of every colliding-id row *after* the snapshot was taken,
        // so a merge that (incorrectly) let the backup's stale values win would be caught below.
        db.songDao().update(db.songDao().getById(songId1)!!.copy(title = "On-Device Edited Title"))
        db.songSchedulingStateDao().upsert(
            db.songSchedulingStateDao().getBySong(songId1)!!.copy(stabilityDays = 12.0)
        )
        settingsRepository.setSessionLength(99)

        // Build the incoming merge backup: the stale song-1 unit (colliding id — must be skipped
        // in full, including its tags/log/history/task/setlist/section/scheduling-state) plus a
        // parallel song-2 unit with fresh ids everywhere (must be inserted in full).
        val incoming = originalBackup.copy(
            songs = originalBackup.songs + originalBackup.songs.first().copy(id = "song-2", title = "New Song"),
            practiceLogs = originalBackup.practiceLogs +
                originalBackup.practiceLogs.first().copy(id = "log-2", songId = "song-2"),
            masteryHistory = originalBackup.masteryHistory +
                originalBackup.masteryHistory.first().copy(id = "hist-2", songId = "song-2"),
            scheduledTasks = originalBackup.scheduledTasks +
                originalBackup.scheduledTasks.first().let { t ->
                    t.copy(id = "task-2", songs = t.songs.map { s -> s.copy(taskId = "task-2", songId = "song-2") })
                },
            setlists = originalBackup.setlists +
                originalBackup.setlists.first().let { s ->
                    s.copy(id = "sl-2", songs = s.songs.map { row -> row.copy(setlistId = "sl-2", songId = "song-2") })
                },
            sections = originalBackup.sections + originalBackup.sections.first().copy(id = "sec-2", songId = "song-2"),
            schedulingStates = originalBackup.schedulingStates +
                originalBackup.schedulingStates.first().copy(songId = "song-2"),
        )

        repo.mergeBackup(incoming)

        // Colliding song-1 unit: completely untouched by the merge.
        val songs = db.songDao().getAll().associateBy { it.id }
        assertEquals(2, songs.size)
        assertEquals("On-Device Edited Title", songs["song-1"]?.title)
        assertEquals(setOf("recital"), db.songTagDao().getAll().filter { it.songId == "song-1" }.map { it.tag }.toSet())
        assertEquals(1, db.practiceLogDao().getAll().count { it.songId == "song-1" })
        assertEquals(1, db.masteryHistoryDao().getAll().count { it.songId == "song-1" })
        assertEquals(1, db.scheduledTaskDao().getAll().count { it.id == "task-1" })
        assertEquals(1, db.setlistDao().getAll().count { it.id == "sl-1" })
        assertEquals(1, db.sectionDao().getAll().count { it.id == "sec-1" })
        assertEquals(12.0, db.songSchedulingStateDao().getBySong("song-1")?.stabilityDays ?: 0.0, 0.0001)
        assertEquals(99, settingsRepository.settings.first().sessionLengthMinutes)

        // New song-2 unit: fully inserted.
        assertEquals("New Song", songs["song-2"]?.title)
        assertEquals(setOf("recital"), db.songTagDao().getAll().filter { it.songId == "song-2" }.map { it.tag }.toSet())
        assertEquals(1, db.practiceLogDao().getAll().count { it.songId == "song-2" })
        assertEquals(1, db.masteryHistoryDao().getAll().count { it.songId == "song-2" })
        val task2Songs = db.scheduledTaskDao().getSongsForTask("task-2")
        assertEquals(1, task2Songs.size)
        assertEquals("song-2", task2Songs.first().songId)
        val sl2Songs = db.setlistDao().getAllSetlistSongs().filter { it.setlistId == "sl-2" }
        assertEquals(1, sl2Songs.size)
        assertEquals("song-2", sl2Songs.first().songId)
        assertEquals(1, db.sectionDao().getAll().count { it.id == "sec-2" && it.songId == "song-2" })
        assertEquals(5.0, db.songSchedulingStateDao().getBySong("song-2")?.stabilityDays ?: 0.0, 0.0001)

        // Nothing was ever deleted.
        assertEquals(2, db.practiceLogDao().getAll().size)
        assertEquals(2, db.masteryHistoryDao().getAll().size)
        assertEquals(2, db.scheduledTaskDao().getAll().size)
        assertEquals(2, db.setlistDao().getAll().size)
        assertEquals(2, db.sectionDao().getAll().size)

        assertTrue("mergeBackup must trigger a recalculation like importBackup does", recalcInvoked)
    }

    @Test
    fun mergeBackup_fullyDuplicateBackup_doesNotCrashOrDuplicateRows() = runTest {
        val songId = insertSong()
        insertLog(id = "log-1", songId = songId)
        insertHistory(id = "hist-1", songId = songId)
        insertTask(id = "task-1", songId = songId)

        val backup = repo.exportBackup()

        // Merging the exact same backup back in must be a no-op — every id already exists, so
        // ABORT-strategy inserts would crash if the dedup filtering were broken.
        repo.mergeBackup(backup)

        assertEquals(1, db.songDao().getAll().size)
        assertEquals(1, db.practiceLogDao().getAll().size)
        assertEquals(1, db.masteryHistoryDao().getAll().size)
        assertEquals(1, db.scheduledTaskDao().getAll().size)
    }

    @Test
    fun parse_v1Backup_appliesDefaultsForNewFields() = runTest {
        val result = repo.parse(v1BackupJson())
        assertTrue(result.isSuccess)
        val backup = result.getOrThrow()

        assertEquals(1, backup.version)
        assertEquals(false, backup.songs[0].scheduleDoubleSessions)
        assertEquals(true, backup.settings.optionalReviewsEnabled)
        assertEquals(emptyList<String>(), backup.settings.userInstruments)

        repo.importBackup(backup)

        val songs = db.songDao().getAll()
        assertEquals(false, songs[0].scheduleDoubleSessions)
        val settings = settingsRepository.settings.first()
        assertEquals(true, settings.optionalReviewsEnabled)
        assertEquals(emptyList<String>(), settings.userInstruments)
    }

    @Test
    fun parse_malformedTimestamp_returnsFailureAndLeavesExistingDataUntouched() = runTest {
        insertSong(id = "existing-song")

        val result = repo.parse(v1BackupJson(songCreatedAt = "not-a-timestamp"))

        assertTrue(result.isFailure)
        assertTrue(
            "Expected the failure message to name the bad timestamp",
            result.exceptionOrNull()?.message?.contains("timestamp") == true,
        )
        // Production flow never calls importBackup unless parse() succeeded — the pre-existing
        // row must still be exactly as it was, proving no partial wipe ever happened.
        val songs = db.songDao().getAll()
        assertEquals(1, songs.size)
        assertEquals("existing-song", songs[0].id)
    }

    @Test
    fun parse_versionGreaterThanCurrent_returnsFailure() = runTest {
        val result = repo.parse(v1BackupJson(version = com.glissanki.domain.backup.GlissankiBackup.CURRENT_VERSION + 1))

        assertTrue(result.isFailure)
        assertTrue(
            result.exceptionOrNull()?.message?.contains("Unsupported backup version") == true,
        )
    }

    /** A minimal v1-shaped backup JSON (no scheduleDoubleSessions/optionalReviewsEnabled/userInstruments). */
    private fun v1BackupJson(version: Int = 1, songCreatedAt: String = "2026-01-01T00:00:00Z") = """
        {
            "version": $version,
            "exportedAt": "2026-01-01T00:00:00Z",
            "settings": {
                "practiceDays": ["MONDAY"],
                "sessionLengthMinutes": 25,
                "maxSessionsPerDay": 1,
                "notificationsEnabled": false,
                "notificationHour": 18,
                "notificationMinute": 0,
                "themeMode": "SYSTEM",
                "paletteId": "glissanki",
                "vacationModeEnabled": false,
                "vacationStartDate": null,
                "vacationEndDate": null,
                "developerModeEnabled": false
            },
            "songs": [
                {
                    "id": "song-1",
                    "title": "Clair de Lune",
                    "composerArtist": "Debussy",
                    "instrument": "Piano",
                    "difficulty": 4,
                    "masteryLevel": "FROM_MEMORY",
                    "needsMoreFrequentPractice": false,
                    "status": "ACTIVE",
                    "createdAt": "$songCreatedAt",
                    "updatedAt": "2026-06-01T00:00:00Z",
                    "retiredAt": null
                }
            ],
            "practiceLogs": [],
            "masteryHistory": [],
            "scheduledTasks": []
        }
    """.trimIndent()
}
