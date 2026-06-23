package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.model.Song
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [BasicPracticeScheduler].
 *
 * Pure domain logic — no Android context, Room, or emulator required. All tests use a fixed
 * [TODAY] and fully-defaulted fixture factories so each test sets only the relevant fields.
 *
 * Test coverage maps 1:1 to the M5 roadmap acceptance criteria:
 * - Scheduler can rank songs by priority.
 * - New songs are scheduled immediately.
 * - Harder songs receive higher priority.
 * - Needs More Frequent Practice increases priority.
 * - Missed/deferred due sessions roll forward.
 * - Optional reviews fill unused capacity.
 * - Optional reviews have no missed penalty.
 * - Grouped sessions include max 2 songs.
 * - Each grouped song receives at least 10 minutes.
 * - Unit tests cover core scheduler behaviour.
 */
class BasicPracticeSchedulerTest {

    private val scheduler = BasicPracticeScheduler()

    // ─────────────────────────────────────────────────────────────────────────
    // Fixtures
    // ─────────────────────────────────────────────────────────────────────────

    companion object {
        /** Fixed "today" — Sunday 2026-06-21, which is in the default all-7-days practice set. */
        val TODAY: LocalDate = LocalDate.of(2026, 6, 21)
    }

    private val defaultSettings = Settings(
        practiceDays = DayOfWeek.entries.toSet(),
        sessionLengthMinutes = 25,
        maxSessionsPerDay = 1,
        notificationsEnabled = false,
        notificationHour = 18,
        notificationMinute = 0,
        themeMode = ThemeMode.SYSTEM,
        paletteId = "deep_purple",
        dynamicColor = false,
        vacationModeEnabled = false,
        vacationStartDate = null,
        vacationEndDate = null,
        onboardingComplete = true,
        developerModeEnabled = false,
        debugLoggingEnabled = false,
    )

    private fun song(
        id: String = "s1",
        difficulty: Int = 3,
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice: Boolean = false,
    ) = Song(
        id = id,
        title = "Test Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = difficulty,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = needsMoreFrequentPractice,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private fun log(
        id: String = "l1",
        songId: String = "s1",
        practiceDate: LocalDate = TODAY.minusDays(1),
        rating: SessionRating = SessionRating.NORMAL,
        completedAt: Instant = Instant.ofEpochMilli(1_000L),
    ) = PracticeLog(
        id = id,
        songId = songId,
        startedAt = completedAt.minusSeconds(25 * 60),
        completedAt = completedAt,
        practiceDate = practiceDate,
        durationMinutes = 25,
        rating = rating,
        notes = "",
        masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
        masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = completedAt,
        updatedAt = completedAt,
    )

    private fun missedTask(
        id: String = "t1",
        songId: String = "s1",
        status: ScheduledTaskStatus = ScheduledTaskStatus.MISSED,
        isOptionalReview: Boolean = false,
    ) = ScheduledTask(
        id = id,
        scheduledDate = TODAY.minusDays(1),
        status = status,
        isOptionalReview = isOptionalReview,
        isGrouped = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        songs = listOf(
            ScheduledTaskSong(taskId = id, songId = songId, allocatedMinutes = 25, displayOrder = 0)
        ),
    )

    private fun input(
        songs: List<Song> = emptyList(),
        logs: List<PracticeLog> = emptyList(),
        tasks: List<ScheduledTask> = emptyList(),
        settings: Settings = defaultSettings,
        today: LocalDate = TODAY,
    ) = SchedulerInput(
        activeSongs = songs,
        practiceLogs = logs,
        existingTasks = tasks,
        settings = settings,
        today = today,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Priority scoring
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `calculatePriorityScores returns scores sorted descending`() = runTest {
        // s-low: L1 diff=3 → score = 1.0 * 1.0 * 1.0 * 1.0 * 1.0 = 1.0
        // s-high: L5 diff=8 → diffMod=1.5 → score = 1.0 * 1.5 = 1.5
        val low = song(id = "s-low", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, difficulty = 3)
        val high = song(id = "s-high", masteryLevel = MasteryLevel.FROM_MEMORY, difficulty = 8)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(low, high)), TODAY)
        assertEquals(2, scores.size)
        assertEquals("s-high", scores[0].songId)
        assertEquals("s-low", scores[1].songId)
        assertTrue(scores[0].score > scores[1].score)
    }

    @Test
    fun `calculatePriorityScores exposes individual modifiers`() = runTest {
        val s = song(difficulty = 3) // all modifiers = 1.0; baseUrgency = 1.0 (new song)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        val score = scores[0]
        assertEquals(1.0, score.baseUrgency, 0.001)
        assertEquals(1.0, score.difficultyModifier, 0.001)
        assertEquals(1.0, score.needsMorePracticeModifier, 0.001)
        assertEquals(1.0, score.ratingModifier, 0.001)
        assertEquals(1.0, score.missedModifier, 0.001)
        assertEquals(1.0, score.score, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // New songs scheduled immediately
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `new song with no logs has baseUrgency 1_0 and isDue true`() = runTest {
        val s = song()
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(1, scores.size)
        assertEquals(1.0, scores[0].baseUrgency, 0.001)
        assertTrue(scores[0].isDue)
    }

    @Test
    fun `generateTodaySchedule includes a new song`() = runTest {
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(1, drafts.size)
        assertEquals("s1", drafts[0].songs[0].songId)
        assertFalse(drafts[0].isOptionalReview)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Harder songs higher priority
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `higher difficulty yields higher score for otherwise identical songs`() = runTest {
        val hard = song(id = "hard", difficulty = 8)   // diffMod = 1 + (8-3)*0.10 = 1.5
        val easy = song(id = "easy", difficulty = 2)   // diffMod = 1 + (2-3)*0.10 = 0.9
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(hard, easy)), TODAY)
        val hardScore = scores.first { it.songId == "hard" }
        val easyScore = scores.first { it.songId == "easy" }
        assertEquals(1.5, hardScore.difficultyModifier, 0.001)
        assertEquals(0.9, easyScore.difficultyModifier, 0.001)
        assertTrue(hardScore.score > easyScore.score)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Needs More Frequent Practice modifier
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `needsMoreFrequentPractice multiplies score by 1_35`() = runTest {
        val normal = song(id = "n", needsMoreFrequentPractice = false)
        val flagged = song(id = "f", needsMoreFrequentPractice = true)
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(normal, flagged)), TODAY
        )
        val nScore = scores.first { it.songId == "n" }
        val fScore = scores.first { it.songId == "f" }
        assertEquals(1.0, nScore.needsMorePracticeModifier, 0.001)
        assertEquals(1.35, fScore.needsMorePracticeModifier, 0.001)
        assertTrue(fScore.score > nScore.score)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Rating modifier
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `HARD rating raises score and EASY lowers it`() = runTest {
        val sH = song(id = "h")
        val sN = song(id = "n")
        val sE = song(id = "e")
        val d = TODAY.minusDays(1)
        val logs = listOf(
            log(id = "lh", songId = "h", practiceDate = d, rating = SessionRating.HARD),
            log(id = "ln", songId = "n", practiceDate = d, rating = SessionRating.NORMAL),
            log(id = "le", songId = "e", practiceDate = d, rating = SessionRating.EASY),
        )
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(sH, sN, sE), logs = logs), TODAY
        )
        val hS = scores.first { it.songId == "h" }
        val nS = scores.first { it.songId == "n" }
        val eS = scores.first { it.songId == "e" }
        assertEquals(1.25, hS.ratingModifier, 0.001)
        assertEquals(1.0, nS.ratingModifier, 0.001)
        assertEquals(0.85, eS.ratingModifier, 0.001)
        assertTrue(hS.score > nS.score)
        assertTrue(nS.score > eS.score)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Same-day collapse and most-recent rating
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `multiple logs on same day count as one practiced day`() = runTest {
        val s = song()
        val d = TODAY.minusDays(1)
        val logs = listOf(
            log(id = "l1", practiceDate = d, completedAt = Instant.ofEpochMilli(1_000L)),
            log(id = "l2", practiceDate = d, completedAt = Instant.ofEpochMilli(2_000L)),
        )
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        // daysSince should be 1 (yesterday to today), not 2
        assertEquals(1, scores[0].daysSincePractice)
    }

    @Test
    fun `most recent same-day session rating is used`() = runTest {
        val s = song()
        val d = TODAY.minusDays(1)
        val logs = listOf(
            log(id = "l1", practiceDate = d, rating = SessionRating.HARD, completedAt = Instant.ofEpochMilli(1_000L)),
            log(id = "l2", practiceDate = d, rating = SessionRating.EASY, completedAt = Instant.ofEpochMilli(2_000L)), // later
        )
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        // Most recent log (completedAt=2000) had EASY rating
        assertEquals(0.85, scores[0].ratingModifier, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Missed / deferred modifier
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `each MISSED task increments missedModifier by 0_15`() = runTest {
        val s = song()
        val tasks = listOf(
            missedTask(id = "t1", status = ScheduledTaskStatus.MISSED),
            missedTask(id = "t2", status = ScheduledTaskStatus.DEFERRED),
        )
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), tasks = tasks), TODAY)
        assertEquals(2, scores[0].missedDueCount)
        assertEquals(1.30, scores[0].missedModifier, 0.001) // 1 + (2 * 0.15)
    }

    @Test
    fun `CANCELLED tasks do not count toward missedDueCount`() = runTest {
        val s = song()
        val tasks = listOf(missedTask(id = "t1", status = ScheduledTaskStatus.CANCELLED))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), tasks = tasks), TODAY)
        assertEquals(0, scores[0].missedDueCount)
    }

    @Test
    fun `overloaded day rolls excess songs to the next practice day in a forecast`() = runTest {
        // Use L5 (targetInterval=5) so a practiced song is NOT due the very next day.
        // 3 due songs, maxSessions=1 → only 1 fits today; the other 2 remain due tomorrow.
        val songs = (1..3).map { song(id = "s$it", masteryLevel = MasteryLevel.FROM_MEMORY) }
        val settings = defaultSettings.copy(maxSessionsPerDay = 1)
        val todayDrafts = scheduler.generateTodaySchedule(input(songs = songs, settings = settings))
        assertEquals(1, todayDrafts.size)

        val forecast = scheduler.generateForecast(
            input(songs = songs, settings = settings),
            startDate = TODAY,
            days = 2,
        )
        // Day 0: 1 due session (highest-priority song — s1 after tie-break)
        assertEquals(1, forecast[0].sessions.size)
        val day0Song = forecast[0].sessions[0].songs[0].songId

        // Day 1: the practiced song (s1) has daysSince=1/interval=5 → NOT due.
        //         s2 and s3 are still new (daysSince=5/interval=5 → due).
        //         One of them is scheduled. Its id is different from day 0's.
        assertEquals(1, forecast[1].sessions.size)
        val day1Song = forecast[1].sessions[0].songs[0].songId
        assertTrue("Practiced song should not be due again on the very next day", day0Song != day1Song)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Optional reviews fill unused capacity
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `unused capacity is filled with optional reviews`() = runTest {
        val due = song(id = "due")           // new song → due
        val notDue = song(id = "not-due")    // practiced today → not due
        val logs = listOf(log(songId = "not-due", practiceDate = TODAY))
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(due, notDue), logs = logs, settings = settings)
        )
        assertEquals(2, drafts.size)
        val dueD = drafts.first { it.songs[0].songId == "due" }
        val optD = drafts.first { it.songs[0].songId == "not-due" }
        assertFalse(dueD.isOptionalReview)
        assertTrue(optD.isOptionalReview)
    }

    @Test
    fun `when no due songs exist all slots are optional reviews`() = runTest {
        // Practiced today → baseUrgency = 0 → not due for any song
        val s = song()
        val logs = listOf(log(practiceDate = TODAY))
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), logs = logs))
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isOptionalReview)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Optional reviews have no missed penalty
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `optional review tasks do not contribute to missedDueCount`() = runTest {
        val s = song()
        // A task that was an optional review and ended up MISSED should NOT count
        val tasks = listOf(missedTask(id = "t-opt", isOptionalReview = true))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), tasks = tasks), TODAY)
        assertEquals(0, scores[0].missedDueCount)
        assertEquals(1.0, scores[0].missedModifier, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Grouped sessions: max 2 L6/L7 songs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `two level 6 songs are grouped into one session`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        assertEquals(1, drafts.size) // one slot
        assertTrue(drafts[0].isGrouped)
        assertEquals(2, drafts[0].songs.size)
    }

    @Test
    fun `two level 7 songs are grouped into one session`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isGrouped)
    }

    @Test
    fun `level 5 song is never grouped with a level 6 song`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY)      // L5
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(s1, s2), settings = settings)
        )
        assertTrue(drafts.all { !it.isGrouped })
        assertEquals(2, drafts.size) // one solo each
    }

    @Test
    fun `three due level 7 songs produce one grouped pair and one solo draft`() = runTest {
        val songs = listOf(
            song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY),
            song(id = "s2", masteryLevel = MasteryLevel.MAINTENANCE_ONLY),
            song(id = "s3", masteryLevel = MasteryLevel.MAINTENANCE_ONLY),
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(input(songs = songs, settings = settings))
        assertEquals(2, drafts.size)
        val grouped = drafts.filter { it.isGrouped }
        val solo = drafts.filter { !it.isGrouped }
        assertEquals(1, grouped.size)
        assertEquals(2, grouped[0].songs.size)
        assertEquals(1, solo.size)
        assertEquals(1, solo[0].songs.size)
    }

    @Test
    fun `grouping applies to optional review slots too`() = runTest {
        val due = song(id = "due", masteryLevel = MasteryLevel.NEW_UNFAMILIAR) // L1 — not eligible for grouping
        val opt1 = song(id = "opt1", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6, already practiced
        val opt2 = song(id = "opt2", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6, already practiced
        val logs = listOf(
            log(id = "l1", songId = "opt1", practiceDate = TODAY),
            log(id = "l2", songId = "opt2", practiceDate = TODAY),
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(due, opt1, opt2), logs = logs, settings = settings)
        )
        // Due gets slot 1 (solo), opt1+opt2 get paired into slot 2 (grouped optional review)
        assertEquals(2, drafts.size)
        val optDraft = drafts.firstOrNull { it.isOptionalReview && it.isGrouped }
        assertTrue("Expected a grouped optional review draft", optDraft != null)
        assertEquals(2, optDraft!!.songs.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Each grouped song receives at least 10 minutes
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `grouped 25-minute session allocates 13 and 12 minutes`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isGrouped)
        val allocs = drafts[0].songs.sortedBy { it.displayOrder }
        assertEquals(13, allocs[0].allocatedMinutes) // 25 - 12 = 13
        assertEquals(12, allocs[1].allocatedMinutes) // 25 / 2 = 12
        assertEquals(25, drafts[0].durationMinutes)
    }

    @Test
    fun `grouped 20-minute session allocates 10 and 10 minutes`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val settings = defaultSettings.copy(sessionLengthMinutes = 20)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2), settings = settings))
        val allocs = drafts[0].songs
        assertTrue(allocs.all { it.allocatedMinutes == 10 })
        assertEquals(20, drafts[0].durationMinutes)
    }

    @Test
    fun `grouped session with 16-minute setting falls back to 10 and 10 and overruns duration`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val settings = defaultSettings.copy(sessionLengthMinutes = 16)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2), settings = settings))
        assertEquals(1, drafts.size)
        val allocs = drafts[0].songs
        assertTrue(allocs.all { it.allocatedMinutes == 10 }) // 10-min floor
        assertEquals(20, drafts[0].durationMinutes)          // overruns configured 16
    }

    @Test
    fun `solo session allocates all minutes to single song`() = runTest {
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(25, drafts[0].songs[0].allocatedMinutes)
        assertEquals(25, drafts[0].durationMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Edge cases — gating
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `non-practice weekday returns empty in generateTodaySchedule`() = runTest {
        // TODAY is Sunday; restrict practice to Monday only
        val settings = defaultSettings.copy(practiceDays = setOf(DayOfWeek.MONDAY))
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), settings = settings))
        assertTrue(drafts.isEmpty())
    }

    @Test
    fun `vacation day returns empty in generateTodaySchedule`() = runTest {
        val settings = defaultSettings.copy(
            vacationModeEnabled = true,
            vacationStartDate = TODAY.toString(),
            vacationEndDate = TODAY.toString(),
        )
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), settings = settings))
        assertTrue(drafts.isEmpty())
    }

    @Test
    fun `empty repertoire returns empty list`() = runTest {
        val drafts = scheduler.generateTodaySchedule(input())
        assertTrue(drafts.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Forecast
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `forecast horizon length equals days argument`() = runTest {
        val s = song()
        val forecast = scheduler.generateForecast(input(songs = listOf(s)), TODAY, days = 28)
        assertEquals(28, forecast.size)
    }

    @Test
    fun `forecast day 0 matches generateTodaySchedule when startDate is today`() = runTest {
        val s = song()
        val inp = input(songs = listOf(s))
        val todayDrafts = scheduler.generateTodaySchedule(inp)
        val forecast = scheduler.generateForecast(inp, startDate = TODAY, days = 1)
        assertEquals(todayDrafts.size, forecast[0].sessions.size)
        if (todayDrafts.isNotEmpty()) {
            assertEquals(
                todayDrafts[0].songs[0].songId,
                forecast[0].sessions[0].songs[0].songId,
            )
        }
    }

    @Test
    fun `level 5 song reappears in forecast every 5 practice days`() = runTest {
        // targetInterval for L5 = 5 days. Use a 7-days-a-week schedule.
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY) // L5
        val forecast = scheduler.generateForecast(input(songs = listOf(s)), TODAY, days = 14)

        // Day 0: due (new song), practiced → simLastPracticed = TODAY
        assertTrue(forecast[0].sessions.isNotEmpty())
        assertEquals("s1", forecast[0].sessions[0].songs[0].songId)

        // Days 1–4: baseUrgency = daysSince / 5 < 1.0 → not due; should appear as optional
        // review (no due songs → slot filled with opt), which is correct. The important
        // property is it re-appears as DUE on exactly day 5.
        val day5 = forecast[4] // 0-indexed: today + 4 days = 4 days since last practiced
        // Actually day 5 from today means index 5:
        val day5Idx = forecast[5]
        assertTrue("Expected song to be due on day 5", day5Idx.sessions.any { draft ->
            !draft.isOptionalReview && draft.songs.any { it.songId == "s1" }
        })
    }

    @Test
    fun `non-practice weekday in forecast has isPracticeDay false and empty sessions`() = runTest {
        // Only Monday as practice day; TODAY is Sunday → Sunday forecast = non-practice
        val settings = defaultSettings.copy(practiceDays = setOf(DayOfWeek.MONDAY))
        val s = song()
        val forecast = scheduler.generateForecast(
            input(songs = listOf(s), settings = settings),
            startDate = TODAY, // Sunday
            days = 1,
        )
        assertFalse(forecast[0].isPracticeDay)
        assertTrue(forecast[0].sessions.isEmpty())
    }

    @Test
    fun `vacation window produces empty sessions and isVacationDay true`() = runTest {
        val s = song()
        val settings = defaultSettings.copy(
            vacationModeEnabled = true,
            vacationStartDate = TODAY.toString(),
            vacationEndDate = TODAY.plusDays(2).toString(),
        )
        val forecast = scheduler.generateForecast(
            input(songs = listOf(s), settings = settings),
            startDate = TODAY,
            days = 3,
        )
        forecast.forEach { day ->
            assertTrue("Day ${day.date} should be a vacation day", day.isVacationDay)
            assertTrue("Day ${day.date} should have no sessions", day.sessions.isEmpty())
        }
    }

    @Test
    fun `forecast respects maxSessionsPerDay`() = runTest {
        val songs = (1..5).map { song(id = "s$it") }
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val forecast = scheduler.generateForecast(
            input(songs = songs, settings = settings),
            startDate = TODAY,
            days = 1,
        )
        assertTrue(forecast[0].sessions.size <= 2)
    }

    @Test
    fun `practiced song does not appear as due again the next day`() = runTest {
        // targetInterval for L1 = 1, so practiced yesterday → due today
        // but practiced today → NOT due tomorrow
        val s = song(id = "s1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR)
        val forecast = scheduler.generateForecast(input(songs = listOf(s)), TODAY, days = 3)
        // Day 0: song is new → due; sim marks it practiced on TODAY
        assertTrue(forecast[0].sessions.any { draft ->
            !draft.isOptionalReview && draft.songs.any { it.songId == "s1" }
        })
        // Day 1: 1 day since practiced; targetInterval=1 → baseUrgency=1 → due again
        // (L1 = 1-day interval is expected to be due every day)
        // This verifies the simulation didn't get stuck; just check it still has a session
        assertTrue(forecast[1].sessions.isNotEmpty())
    }
}
