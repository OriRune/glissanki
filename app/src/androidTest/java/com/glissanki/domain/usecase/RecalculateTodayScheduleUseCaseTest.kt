package com.glissanki.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.scheduler.BasicPracticeScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented integration tests for [RecalculateTodayScheduleUseCase].
 *
 * Uses an in-memory Room database and a temp-file DataStore for [SettingsRepository].
 * All time and id providers are injected for deterministic output.
 *
 * These tests verify the end-to-end pipeline:
 *   repo writes → onDataChanged hook → use case → scheduler → real ScheduledTask rows.
 */
@RunWith(AndroidJUnit4::class)
class RecalculateTodayScheduleUseCaseTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private val fixedToday = LocalDate.of(2026, 6, 21) // Sunday — in the default all-7-days set
    private var idCounter = 0

    private lateinit var db: GlissankiDatabase
    private lateinit var songRepo: SongRepository
    private lateinit var practiceLogRepo: PracticeLogRepository
    private lateinit var scheduleRepo: ScheduleRepository
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var useCase: RecalculateTodayScheduleUseCase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, GlissankiDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        idCounter = 0
        val sharedNewId: () -> String = { "id-${++idCounter}" }

        val dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { tmpFolder.newFile("test_settings_uc.preferences_pb") },
        )

        settingsRepo = SettingsRepository(dataStore)

        // Build repos without onDataChanged first (useCase constructed below)
        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )
        practiceLogRepo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )
        scheduleRepo = ScheduleRepository(
            scheduledTaskDao = db.scheduledTaskDao(),
            now = { fixedNow },
            database = db,
        )

        useCase = RecalculateTodayScheduleUseCase(
            scheduler = BasicPracticeScheduler(),
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            settingsRepository = settingsRepo,
            now = { fixedNow },
            newId = sharedNewId,
            today = { fixedToday },
        )
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // Basic scheduling
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun newSong_producesScheduledTask() = runTest {
        songRepo.createSong("Moonlight Sonata", "Beethoven", "Piano", 5)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals(ScheduledTaskStatus.SCHEDULED, tasks[0].status)
        assertFalse(tasks[0].isOptionalReview)
        assertEquals(1, tasks[0].songs.size)
    }

    @Test
    fun noActiveSongs_producesNoTasks() = runTest {
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun scheduledTask_hasCorrectSongId() = runTest {
        val songId = songRepo.createSong("Nocturne", "Chopin", "Piano", 4)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals(songId, tasks[0].songs[0].songId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Vacation gating
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun vacationDay_producesNoTasks() = runTest {
        songRepo.createSong("Test", "C", "Piano", 3)
        settingsRepo.setVacationMode(true)
        settingsRepo.setVacationDates(fixedToday, fixedToday)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertTrue(tasks.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Idempotent rerun
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun rerun_replacesScheduledTasks() = runTest {
        songRepo.createSong("Song A", "C", "Piano", 3)
        useCase()
        val firstRunTasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, firstRunTasks.size)
        val firstTaskId = firstRunTasks[0].id

        // Second run should clear and regenerate
        useCase()
        val secondRunTasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, secondRunTasks.size)
        // New task has a new id (the old SCHEDULED was deleted and a fresh one inserted)
        assertTrue(secondRunTasks[0].id != firstTaskId)
    }

    @Test
    fun rerun_preservesCompletedTasks() = runTest {
        // maxSessionsPerDay defaults to 1. M21 regression (report §2.1 item 2): previously the
        // scheduler always started with a full slot budget on recalculation, so completing the
        // day's one session and then recalculating re-inserted a fresh SCHEDULED task for the
        // SAME song — 2 total sessions against a max of 1, and the just-completed song
        // immediately re-offered. The fix subtracts today's COMPLETED count from the slot
        // budget and excludes songs with a non-SCHEDULED task today, so no new slot is left.
        songRepo.createSong("Song A", "C", "Piano", 3)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        scheduleRepo.markCompleted(tasks[0].id)

        useCase()
        val tasksAfter = scheduleRepo.getTasksForDate(fixedToday)

        // COMPLETED task is preserved (deletePendingForDate only removes SCHEDULED).
        val completed = tasksAfter.filter { it.status == ScheduledTaskStatus.COMPLETED }
        assertEquals(1, completed.size)
        // No new SCHEDULED task: the slot budget is exhausted by today's completion, and the
        // completed song is not re-offered the same day.
        val scheduled = tasksAfter.filter { it.status == ScheduledTaskStatus.SCHEDULED }
        assertEquals(0, scheduled.size)
    }

    @Test
    fun rerun_afterCompletion_fillsRemainingBudgetWithADifferentSong() = runTest {
        // Complement to rerun_preservesCompletedTasks: with budget left over, a *different*
        // due song still fills the remaining slot(s) after one song completes today.
        settingsRepo.setMaxSessions(2)
        songRepo.createSong("Song A", "C", "Piano", 3)
        songRepo.createSong("Song B", "C", "Guitar", 3)
        useCase()
        val firstRun = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(2, firstRun.size)
        scheduleRepo.markCompleted(firstRun[0].id)

        useCase()
        val tasksAfter = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasksAfter.count { it.status == ScheduledTaskStatus.COMPLETED })
        assertEquals(1, tasksAfter.count { it.status == ScheduledTaskStatus.SCHEDULED })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Hook end-to-end (via a wired SongRepository)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun hooked_songCreation_triggersRecalculation() = runTest {
        // Wire a SongRepository so createSong automatically triggers the use case
        var hookCallCount = 0
        val wiredSongRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "hooked-${++hookCallCount}" },
            database = db,
            onDataChanged = { useCase() },
        )

        // createSong should automatically produce a ScheduledTask via the hook
        wiredSongRepo.createSong("Hooked Song", "C", "Piano", 3)

        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals(ScheduledTaskStatus.SCHEDULED, tasks[0].status)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Multiple songs and priority ordering
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun twoSongs_maxSessions1_schedulesHigherPriority() = runTest {
        // difficulty 8 → diffMod 1.5 vs difficulty 2 → diffMod 0.9
        val lowId = songRepo.createSong("Easy Song", "C", "Piano", 2)
        val highId = songRepo.createSong("Hard Song", "C", "Guitar", 8)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals(highId, tasks[0].songs[0].songId)
    }

    @Test
    fun twoSongs_maxSessions2_schedulesBotn() = runTest {
        settingsRepo.setMaxSessions(2)
        songRepo.createSong("Song A", "C", "Piano", 3)
        songRepo.createSong("Song B", "C", "Guitar", 4)
        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(2, tasks.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Practiced song falls to optional review
    // ─────────────────────────────────────────────────────────────────────────

    // ─────────────────────────────────────────────────────────────────────────
    // Retired songs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun retiredSong_isExcludedFromSchedule() = runTest {
        val songId = songRepo.createSong("Test Song", "C", "Piano", 3)
        songRepo.retireSong(songId)
        useCase()
        assertTrue(scheduleRepo.getTasksForDate(fixedToday).isEmpty())
    }

    @Test
    fun retiringSong_afterScheduling_removesItFromNextRecalculation() = runTest {
        songRepo.createSong("Song A", "C", "Piano", 3)
        useCase()
        assertEquals(1, scheduleRepo.getTasksForDate(fixedToday).size)

        // Now add a second song and immediately retire it.
        val songBId = songRepo.createSong("Song B", "C", "Guitar", 4)
        songRepo.retireSong(songBId)
        settingsRepo.setMaxSessions(2)
        useCase()

        // Only Song A (still active) should be scheduled.
        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals("Song A", tasks[0].songs[0].let { slot ->
            songRepo.getSong(slot.songId)!!.title
        })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Settings hook
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun settingsHook_maxSessionsChange_triggersRecalculation() = runTest {
        songRepo.createSong("Song A", "C", "Piano", 3)
        songRepo.createSong("Song B", "C", "Guitar", 4)

        // Wire a SettingsRepository whose writes invoke useCase.
        val dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { tmpFolder.newFile("settings_hook_${System.nanoTime()}.preferences_pb") },
        )
        val wiredSettingsRepo = SettingsRepository(dataStore, onDataChanged = { useCase() })
        // Replace the useCase so it reads from wiredSettingsRepo.
        useCase = RecalculateTodayScheduleUseCase(
            scheduler = BasicPracticeScheduler(),
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            settingsRepository = wiredSettingsRepo,
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            today = { fixedToday },
        )

        // Default maxSessions = 1 → one task.
        useCase()
        assertEquals(1, scheduleRepo.getTasksForDate(fixedToday).size)

        // Bumping to 2 via the hook should schedule both songs automatically.
        wiredSettingsRepo.setMaxSessions(2)
        assertEquals(2, scheduleRepo.getTasksForDate(fixedToday).size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Practiced song falls to optional review
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun practicedSong_appearsAsOptionalReview_whenSecondSlotAvailable() = runTest {
        settingsRepo.setMaxSessions(2)
        // L3 (targetInterval=2) so "practiced yesterday" is not-due without being excluded by
        // the M21 same-day floor (a song practiced TODAY is no longer offered as an optional
        // review the same day — report §2.1 item 2).
        val songA = songRepo.createSong(
            "Song A", "C", "Piano", 3, masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
        )
        val songB = songRepo.createSong("Song B", "C", "Guitar", 3)

        // Log a session for songA yesterday → not due, and not excluded by the same-day floor.
        practiceLogRepo.createPracticeLog(
            songId = songA,
            startedAt = fixedNow,
            completedAt = fixedNow,
            practiceDate = fixedToday.minusDays(1),
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            wasScheduled = false,
            scheduledTaskId = null,
        )

        useCase()
        val tasks = scheduleRepo.getTasksForDate(fixedToday)

        // songB should be the DUE task, songA the optional review
        val dueTask = tasks.firstOrNull { !it.isOptionalReview }
        val optTask = tasks.firstOrNull { it.isOptionalReview }

        assertTrue("Expected a due task for Song B", dueTask != null)
        assertEquals(songB, dueTask!!.songs[0].songId)
        assertTrue("Expected an optional review task for Song A", optTask != null)
        assertEquals(songA, optTask!!.songs[0].songId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Performance-date ramp (M36a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun datedSetlist_pullsAMemberSongDueEarlierThanItsRawStabilityWould() = runTest {
        // L6 -> BasicPracticeScheduler.targetIntervalForLevel = 8. Practiced 4 days ago:
        // baseUrgency = 4/8 = 0.5, not due under the raw interval.
        val datedSongId = songRepo.createSong(
            "Recital Piece", "C", "Piano", 3, masteryLevel = MasteryLevel.PERFORMANCE_READY,
        )
        practiceLogRepo.createPracticeLog(
            songId = datedSongId,
            startedAt = fixedNow,
            completedAt = fixedNow,
            practiceDate = fixedToday.minusDays(4),
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelBefore = MasteryLevel.PERFORMANCE_READY,
            masteryLevelAfter = MasteryLevel.PERFORMANCE_READY,
            wasScheduled = false,
            scheduledTaskId = null,
        )

        // Sanity: with no performance date attached, this song is not yet due today. It may
        // still appear as an optional review (optionalReviewsEnabled defaults to true), so check
        // there is no DUE task rather than requiring an empty schedule outright.
        useCase()
        assertTrue(scheduleRepo.getTasksForDate(fixedToday).none { !it.isOptionalReview })

        // Attach a setlist performance date of TODAY: ramp peaks at 2.5x -> effective interval
        // 8/2.5 = 3.2; baseUrgency = 4/3.2 = 1.25 -> due.
        val setlistRepo = SetlistRepository(
            setlistDao = db.setlistDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
        val setlistId = setlistRepo.createSetlist("Recital")
        setlistRepo.addSongToSetlist(setlistId, datedSongId)
        setlistRepo.setPerformanceDate(setlistId, fixedToday)

        val datedUseCase = RecalculateTodayScheduleUseCase(
            scheduler = BasicPracticeScheduler(),
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            settingsRepository = settingsRepo,
            setlistRepository = setlistRepo,
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            today = { fixedToday },
        )
        datedUseCase()

        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertFalse("the ramp should make this a genuinely due session, not an optional review", tasks[0].isOptionalReview)
        assertEquals(datedSongId, tasks[0].songs[0].songId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Section targeting (M37b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun sectionTargeting_sectionIdSurvivesFromDraftIntoThePersistedScheduledTaskSong() = runTest {
        val songId = songRepo.createSong(
            "Sonata", "C", "Piano", 3, masteryLevel = MasteryLevel.LEARNING_SECTIONS,
        )
        val sectionRepo = SectionRepository(
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
        )
        val sectionId = sectionRepo.addSection(songId, "Development")

        val sectionedUseCase = RecalculateTodayScheduleUseCase(
            scheduler = BasicPracticeScheduler(),
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            settingsRepository = settingsRepo,
            sectionRepository = sectionRepo,
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            today = { fixedToday },
        )
        sectionedUseCase()

        val tasks = scheduleRepo.getTasksForDate(fixedToday)
        assertEquals(1, tasks.size)
        assertEquals(1, tasks[0].songs.size)
        assertEquals(sectionId, tasks[0].songs[0].sectionId)
        assertEquals(songId, tasks[0].songs[0].songId)
    }
}
