package com.glissanki.domain.usecase

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.repository.PracticeLogRepository
import com.glissanki.domain.repository.ScheduleRepository
import com.glissanki.domain.repository.SongRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [CompletePracticeSessionUseCase] (M30, report §6) — made possible by the
 * domain-side [SongRepository]/[PracticeLogRepository]/[ScheduleRepository] role interfaces, so
 * this runs against plain in-memory fakes instead of real Room (see the pre-existing instrumented
 * `CompletePracticeSessionUseCaseTest`, which still verifies the real mastery-history/DB behavior
 * these fakes don't model). These tests focus on what the use case itself orchestrates: which
 * repository calls it makes, with what arguments, and in what conditions.
 */
class CompletePracticeSessionUseCaseTest {

    private lateinit var songRepo: FakeSongRepository
    private lateinit var practiceLogRepo: FakePracticeLogRepository
    private lateinit var scheduleRepo: FakeScheduleRepository
    private lateinit var useCase: CompletePracticeSessionUseCase

    private val fixedNow = Instant.parse("2026-06-21T18:00:00Z")
    private val fixedToday = LocalDate.of(2026, 6, 21)
    private lateinit var seedSong: Song

    @Before
    fun setUp() {
        seedSong = testSong(id = "s1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, needsMoreFrequentPractice = false)
        songRepo = FakeSongRepository(mutableMapOf(seedSong.id to seedSong))
        practiceLogRepo = FakePracticeLogRepository()
        scheduleRepo = FakeScheduleRepository()
        useCase = CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            now = { fixedNow },
            today = { fixedToday },
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // completeScheduled
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_writesOneLogPerSongSlot_andMarksTaskCompleted() = runTest {
        val task = buildTask(seedSong.id, allocatedMinutes = 25)

        useCase.completeScheduled(task, listOf(defaultCompletion(seedSong.id)))

        assertEquals(1, practiceLogRepo.created.size)
        val log = practiceLogRepo.created[0]
        assertEquals(seedSong.id, log.songId)
        assertEquals(25, log.durationMinutes)
        assertTrue(log.wasScheduled)
        assertEquals(task.id, log.scheduledTaskId)
        assertEquals(fixedNow, log.completedAt)
        assertEquals(fixedNow.minusSeconds(25 * 60L), log.startedAt)
        assertEquals(fixedToday, log.practiceDate)
        assertEquals(setOf(task.id), scheduleRepo.completed)
    }

    @Test
    fun completeScheduled_nmfpChanged_updatesSongViaFreshFetch() = runTest {
        val task = buildTask(seedSong.id, allocatedMinutes = 25)

        useCase.completeScheduled(
            task,
            listOf(
                SongCompletionInput(
                    songId = seedSong.id,
                    rating = SessionRating.NORMAL,
                    notes = "",
                    masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                    needsMoreFrequentPractice = true,
                )
            ),
        )

        assertEquals(1, songRepo.updated.size)
        assertTrue(songRepo.updated[0].needsMoreFrequentPractice)
    }

    @Test
    fun completeScheduled_nmfpUnchanged_doesNotUpdateSong() = runTest {
        val task = buildTask(seedSong.id, allocatedMinutes = 25)

        useCase.completeScheduled(task, listOf(defaultCompletion(seedSong.id)))

        assertTrue("updateSong must not be called when NMFP is unchanged", songRepo.updated.isEmpty())
    }

    @Test
    fun completeScheduled_missingCompletionForSlot_skipsThatSlot() = runTest {
        val otherSong = testSong(id = "s2")
        songRepo.songs[otherSong.id] = otherSong
        val task = ScheduledTask(
            id = "t1",
            scheduledDate = fixedToday,
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = false,
            isGrouped = true,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = listOf(
                ScheduledTaskSong(taskId = "t1", songId = seedSong.id, allocatedMinutes = 20, displayOrder = 0),
                ScheduledTaskSong(taskId = "t1", songId = otherSong.id, allocatedMinutes = 10, displayOrder = 1),
            ),
        )

        // Only a completion for seedSong — otherSong's slot has no matching input.
        useCase.completeScheduled(task, listOf(defaultCompletion(seedSong.id)))

        assertEquals(1, practiceLogRepo.created.size)
        assertEquals(seedSong.id, practiceLogRepo.created[0].songId)
        // The task is still marked completed even though one slot was skipped.
        assertEquals(setOf(task.id), scheduleRepo.completed)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // logUnscheduled
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun logUnscheduled_songLess_writesLogWithoutTouchingSongRepository() = runTest {
        useCase.logUnscheduled(
            songId = null,
            durationMinutes = 30,
            rating = SessionRating.HARD,
            notes = "Standalone",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
        )

        assertEquals(1, practiceLogRepo.created.size)
        val log = practiceLogRepo.created[0]
        assertNull(log.songId)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, log.masteryLevelBefore)
        assertTrue(songRepo.getCalls.isEmpty())
        assertTrue(songRepo.updated.isEmpty())
    }

    @Test
    fun logUnscheduled_withSong_usesSongsMasteryAsBefore() = runTest {
        val song = testSong(id = "s3", masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE)
        songRepo.songs[song.id] = song

        useCase.logUnscheduled(
            songId = song.id,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.AT_TEMPO_WITH_REFERENCE,
            needsMoreFrequentPractice = false,
        )

        val log = practiceLogRepo.created[0]
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE, log.masteryLevelBefore)
        assertEquals(MasteryLevel.AT_TEMPO_WITH_REFERENCE, log.masteryLevelAfter)
        assertFalse(log.wasScheduled)
    }

    @Test
    fun logUnscheduled_nmfpChanged_updatesSong() = runTest {
        useCase.logUnscheduled(
            songId = seedSong.id,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = true,
        )

        assertEquals(1, songRepo.updated.size)
        assertTrue(songRepo.updated[0].needsMoreFrequentPractice)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // logUnscheduled — achieved tempo (M38 parity with completeScheduled)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun logUnscheduled_withAchievedTempo_persistsItOnTheLog() = runTest {
        useCase.logUnscheduled(
            songId = seedSong.id,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = 96,
        )

        assertEquals(96, practiceLogRepo.created.single().achievedTempoBpm)
    }

    @Test
    fun logUnscheduled_withoutAchievedTempo_persistsNull() = runTest {
        useCase.logUnscheduled(
            songId = seedSong.id,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
        )

        assertNull(practiceLogRepo.created.single().achievedTempoBpm)
    }

    @Test
    fun logUnscheduled_songLess_withAchievedTempo_writesLogButNeverCrossesMilestone() = runTest {
        // songId == null has no song to check a tempo streak against — must no-op the milestone
        // check entirely rather than crash on a null song lookup.
        val crossings = useCase.logUnscheduled(
            songId = null,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = 96,
        )

        assertEquals(96, practiceLogRepo.created.single().achievedTempoBpm)
        assertTrue(crossings.isEmpty())
    }

    @Test
    fun logUnscheduled_thirdConsecutiveTempoHit_crossesMilestoneWithNullSectionId() = runTest {
        songRepo.songs[seedSong.id] = seedSong.copy(
            masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            targetTempoBpm = 90,
        )

        // Sessions 1 and 2 hit target but haven't yet reached the 3rd-in-a-row threshold.
        assertTrue(
            useCase.logUnscheduled(
                songId = seedSong.id,
                durationMinutes = 25,
                rating = SessionRating.NORMAL,
                notes = "",
                date = fixedToday,
                masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
                needsMoreFrequentPractice = false,
                achievedTempoBpm = 92,
            ).isEmpty()
        )
        assertTrue(
            useCase.logUnscheduled(
                songId = seedSong.id,
                durationMinutes = 25,
                rating = SessionRating.NORMAL,
                notes = "",
                date = fixedToday,
                masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
                needsMoreFrequentPractice = false,
                achievedTempoBpm = 95,
            ).isEmpty()
        )

        // Session 3 — the 3rd consecutive hit — crosses the threshold.
        val crossings = useCase.logUnscheduled(
            songId = seedSong.id,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = fixedToday,
            masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = 100,
        )

        assertEquals(1, crossings.size)
        assertEquals(seedSong.id, crossings[0].songId)
        assertNull(crossings[0].sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun testSong(
        id: String,
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice: Boolean = false,
    ) = Song(
        id = id,
        title = "Test Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = needsMoreFrequentPractice,
        status = SongStatus.ACTIVE,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        retiredAt = null,
    )

    private fun buildTask(songId: String, allocatedMinutes: Int) = ScheduledTask(
        id = "task-1",
        scheduledDate = fixedToday,
        status = ScheduledTaskStatus.SCHEDULED,
        isOptionalReview = false,
        isGrouped = false,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        songs = listOf(
            ScheduledTaskSong(taskId = "task-1", songId = songId, allocatedMinutes = allocatedMinutes, displayOrder = 0)
        ),
    )

    private fun defaultCompletion(songId: String) = SongCompletionInput(
        songId = songId,
        rating = SessionRating.NORMAL,
        notes = "",
        masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice = false,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Fakes
// ─────────────────────────────────────────────────────────────────────────────

private class FakeSongRepository(val songs: MutableMap<String, Song>) : SongRepository {
    val getCalls = mutableListOf<String>()
    val updated = mutableListOf<Song>()

    override suspend fun getSong(id: String): Song? {
        getCalls += id
        return songs[id]
    }

    override suspend fun updateSong(song: Song) {
        updated += song
        songs[song.id] = song
    }

    override suspend fun getActiveSongs(): List<Song> = songs.values.filter { it.status == SongStatus.ACTIVE }
}

private class FakePracticeLogRepository : PracticeLogRepository {
    val created = mutableListOf<PracticeLog>()
    private var idCounter = 0

    override suspend fun createPracticeLog(
        songId: String?,
        startedAt: Instant,
        completedAt: Instant,
        practiceDate: LocalDate,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelBefore: MasteryLevel,
        masteryLevelAfter: MasteryLevel,
        wasScheduled: Boolean,
        scheduledTaskId: String?,
        sectionId: String?,
        achievedTempoBpm: Int?,
        id: String?,
        hasRecording: Boolean,
    ): String {
        val resolvedId = id ?: "log-${++idCounter}"
        created += PracticeLog(
            id = resolvedId,
            songId = songId,
            startedAt = startedAt,
            completedAt = completedAt,
            practiceDate = practiceDate,
            durationMinutes = durationMinutes,
            rating = rating,
            notes = notes,
            masteryLevelBefore = masteryLevelBefore,
            masteryLevelAfter = masteryLevelAfter,
            wasScheduled = wasScheduled,
            scheduledTaskId = scheduledTaskId,
            createdAt = completedAt,
            updatedAt = completedAt,
            sectionId = sectionId,
            achievedTempoBpm = achievedTempoBpm,
            hasRecording = hasRecording,
        )
        return resolvedId
    }

    override suspend fun getAllLogs(): List<PracticeLog> = created.toList()

    override suspend fun getRecentLogsForSong(songId: String, limit: Int): List<PracticeLog> =
        created.asReversed().filter { it.songId == songId && it.sectionId == null }.take(limit)

    override suspend fun getRecentLogsForSection(sectionId: String, limit: Int): List<PracticeLog> =
        created.asReversed().filter { it.sectionId == sectionId }.take(limit)
}

private class FakeScheduleRepository : ScheduleRepository {
    val completed = mutableSetOf<String>()
    val replacedForDate = mutableMapOf<LocalDate, List<ScheduledTask>>()

    override suspend fun markCompleted(taskId: String) {
        completed += taskId
    }

    override suspend fun getAllTasks(): List<ScheduledTask> = replacedForDate.values.flatten()

    override suspend fun replaceScheduledForDate(date: LocalDate, tasks: List<ScheduledTask>) {
        replacedForDate[date] = tasks
    }
}
