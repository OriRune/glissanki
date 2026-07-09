package com.glissanki.domain.usecase

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.repository.PracticeLogRepository
import com.glissanki.domain.repository.RunningShortBudget
import com.glissanki.domain.repository.ScheduleRepository
import com.glissanki.domain.repository.SettingsRepository
import com.glissanki.domain.repository.SongRepository
import com.glissanki.domain.scheduler.ForecastDay
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.ScheduledSessionDraft
import com.glissanki.domain.scheduler.SchedulerInput
import com.glissanki.domain.scheduler.SessionSongAllocation
import com.glissanki.domain.scheduler.SongPriorityScore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [RecalculateTodayScheduleUseCase] (M30, report §6) — made possible by the
 * domain-side repository role interfaces, so this runs against plain in-memory fakes and a fake
 * scheduler instead of real Room/DataStore (see the pre-existing instrumented
 * `RecalculateTodayScheduleUseCaseTest`, which still verifies the real `BasicPracticeScheduler`
 * end-to-end). These tests focus on what the use case itself orchestrates: assembling
 * [SchedulerInput] correctly and turning the scheduler's drafts into persisted [ScheduledTask]s.
 */
class RecalculateTodayScheduleUseCaseTest {

    private lateinit var songRepo: FakeSongRepositoryForRecalc
    private lateinit var practiceLogRepo: FakePracticeLogRepositoryForRecalc
    private lateinit var scheduleRepo: FakeScheduleRepositoryForRecalc
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var scheduler: FakeScheduler
    private lateinit var useCase: RecalculateTodayScheduleUseCase

    private val fixedNow = Instant.parse("2026-06-21T12:00:00Z")
    private val fixedToday = LocalDate.of(2026, 6, 21)
    private var idCounter = 0

    @Before
    fun setUp() {
        idCounter = 0
        songRepo = FakeSongRepositoryForRecalc()
        practiceLogRepo = FakePracticeLogRepositoryForRecalc()
        scheduleRepo = FakeScheduleRepositoryForRecalc()
        settingsRepo = FakeSettingsRepository(Settings.DEFAULT)
        scheduler = FakeScheduler()
        useCase = RecalculateTodayScheduleUseCase(
            scheduler = scheduler,
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            settingsRepository = settingsRepo,
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            today = { fixedToday },
        )
    }

    @Test
    fun invoke_assemblesSchedulerInputFromAllFourSources() = runTest {
        val song = testSong("s1")
        songRepo.activeSongs = listOf(song)

        useCase()

        val input = scheduler.receivedInput!!
        assertEquals(listOf(song), input.activeSongs)
        assertEquals(fixedToday, input.today)
        assertSame(settingsRepo.settingsValue, input.settings)
    }

    @Test
    fun invoke_persistsDraftsAsScheduledTasksViaReplaceScheduledForDate() = runTest {
        scheduler.draftsToReturn = listOf(
            ScheduledSessionDraft(
                date = fixedToday,
                songs = listOf(SessionSongAllocation(songId = "s1", allocatedMinutes = 25, displayOrder = 0)),
                durationMinutes = 25,
                isOptionalReview = false,
                isGrouped = false,
            )
        )

        useCase()

        val persisted = scheduleRepo.replacedForDate[fixedToday]
        requireNotNull(persisted)
        assertEquals(1, persisted.size)
        val task = persisted[0]
        assertEquals(fixedToday, task.scheduledDate)
        assertEquals(ScheduledTaskStatus.SCHEDULED, task.status)
        assertEquals(fixedNow, task.createdAt)
        assertEquals(1, task.songs.size)
        assertEquals("s1", task.songs[0].songId)
        assertEquals(25, task.songs[0].allocatedMinutes)
        assertEquals(task.id, task.songs[0].taskId)
    }

    @Test
    fun invoke_noDrafts_stillCallsReplaceWithEmptyList() = runTest {
        scheduler.draftsToReturn = emptyList()

        useCase()

        assertEquals(emptyList<ScheduledTask>(), scheduleRepo.replacedForDate[fixedToday])
    }

    @Test
    fun invoke_usesInjectedClockNotWallClock() = runTest {
        useCase()
        assertEquals(fixedToday, scheduler.receivedInput!!.today)
    }

    @Test
    fun invoke_runningShortBudgetForToday_overridesDailyTimeBudget() = runTest {
        settingsRepo.runningShortBudgetValue = RunningShortBudget(date = fixedToday, minutes = 10)

        useCase()

        assertEquals(10, scheduler.receivedInput!!.settings.dailyTimeBudgetMinutes)
    }

    @Test
    fun invoke_runningShortBudgetForAnotherDate_isIgnored() = runTest {
        settingsRepo.runningShortBudgetValue =
            RunningShortBudget(date = fixedToday.minusDays(1), minutes = 10)

        useCase()

        assertEquals(Settings.DEFAULT.dailyTimeBudgetMinutes, scheduler.receivedInput!!.settings.dailyTimeBudgetMinutes)
    }

    private fun testSong(id: String) = Song(
        id = id,
        title = "Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        retiredAt = null,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Fakes
// ─────────────────────────────────────────────────────────────────────────────

private class FakeSongRepositoryForRecalc : SongRepository {
    var activeSongs: List<Song> = emptyList()
    override suspend fun getSong(id: String): Song? = activeSongs.find { it.id == id }
    override suspend fun updateSong(song: Song) {}
    override suspend fun getActiveSongs(): List<Song> = activeSongs
}

private class FakePracticeLogRepositoryForRecalc : PracticeLogRepository {
    override suspend fun createPracticeLog(
        songId: String?,
        startedAt: Instant,
        completedAt: Instant,
        practiceDate: LocalDate,
        durationMinutes: Int,
        rating: com.glissanki.domain.model.SessionRating,
        notes: String,
        masteryLevelBefore: com.glissanki.domain.model.MasteryLevel,
        masteryLevelAfter: com.glissanki.domain.model.MasteryLevel,
        wasScheduled: Boolean,
        scheduledTaskId: String?,
        sectionId: String?,
        achievedTempoBpm: Int?,
        id: String?,
        hasRecording: Boolean,
    ): String = "unused"

    override suspend fun getAllLogs(): List<com.glissanki.domain.model.PracticeLog> = emptyList()

    override suspend fun getRecentLogsForSong(songId: String, limit: Int): List<com.glissanki.domain.model.PracticeLog> = emptyList()

    override suspend fun getRecentLogsForSection(sectionId: String, limit: Int): List<com.glissanki.domain.model.PracticeLog> = emptyList()
}

private class FakeScheduleRepositoryForRecalc : ScheduleRepository {
    val replacedForDate = mutableMapOf<LocalDate, List<ScheduledTask>>()

    override suspend fun markCompleted(taskId: String) {}
    override suspend fun getAllTasks(): List<ScheduledTask> = replacedForDate.values.flatten()
    override suspend fun replaceScheduledForDate(date: LocalDate, tasks: List<ScheduledTask>) {
        replacedForDate[date] = tasks
    }
}

private class FakeSettingsRepository(val settingsValue: Settings) : SettingsRepository {
    override val settings = MutableStateFlow(settingsValue)
    var runningShortBudgetValue: RunningShortBudget? = null
    override val runningShortBudget get() = MutableStateFlow(runningShortBudgetValue)
}

private class FakeScheduler : PracticeScheduler {
    var draftsToReturn: List<ScheduledSessionDraft> = emptyList()
    var receivedInput: SchedulerInput? = null

    override suspend fun generateTodaySchedule(input: SchedulerInput): List<ScheduledSessionDraft> {
        receivedInput = input
        return draftsToReturn
    }

    override suspend fun generateForecast(input: SchedulerInput, startDate: LocalDate, days: Int): List<ForecastDay> =
        emptyList()

    override suspend fun calculatePriorityScores(input: SchedulerInput, date: LocalDate): List<SongPriorityScore> =
        emptyList()
}
