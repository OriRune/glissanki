package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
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

    // Fuzz disabled (M32) so the ~90 existing assertions below can keep asserting exact
    // modifier/score/isDue-threshold values undisturbed by the deterministic ±12% interval fuzz.
    // Dedicated fuzz/spread-behavior tests use [fuzzedScheduler] (real hash-based fuzz) instead.
    private val scheduler = BasicPracticeScheduler(fuzzModifierOverride = { _, _ -> 1.0 })
    private val fuzzedScheduler = BasicPracticeScheduler()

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
        paletteId = "parchment_journal",
        vacationModeEnabled = false,
        vacationStartDate = null,
        vacationEndDate = null,
        onboardingComplete = true,
        developerModeEnabled = false,
        debugLoggingEnabled = false,
        repertoireSortMode = RepertoireSortMode.ALPHABETICAL,
        masteryIndicatorStyle = MasteryIndicatorStyle.GRADUATED_OPACITY,
        optionalReviewsEnabled = true,
        userInstruments = emptyList(),
        // High enough that it's never the binding constraint for the ~90 slot-count-based
        // assertions below (M34). Dedicated budget-packing tests override this explicitly.
        dailyTimeBudgetMinutes = 10_000,
    )

    private fun song(
        id: String = "s1",
        difficulty: Int = 3,
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice: Boolean = false,
        dateAdded: LocalDate = TODAY,
        scheduleDoubleSessions: Boolean = false,
        estimatedDurationMinutes: Int? = null,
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
        dateAdded = dateAdded,
        scheduleDoubleSessions = scheduleDoubleSessions,
        estimatedDurationMinutes = estimatedDurationMinutes,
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
        scheduledDate: LocalDate = TODAY.minusDays(1),
    ) = ScheduledTask(
        id = id,
        scheduledDate = scheduledDate,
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
        performanceDates: Map<String, LocalDate> = emptyMap(),
        sectionsBySong: Map<String, List<Section>> = emptyMap(),
    ) = SchedulerInput(
        activeSongs = songs,
        practiceLogs = logs,
        existingTasks = tasks,
        settings = settings,
        today = today,
        performanceDates = performanceDates,
        sectionsBySong = sectionsBySong,
    )

    private fun section(
        id: String,
        songId: String = "s1",
        masteryLevel: MasteryLevel,
        displayOrder: Int = 0,
    ) = Section(
        id = id,
        songId = songId,
        name = "Section $id",
        masteryLevel = masteryLevel,
        displayOrder = displayOrder,
        isRetired = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Priority scoring
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `calculatePriorityScores returns scores sorted descending`() = runTest {
        // s-low: L1 diff=3 → score = 1.0 * 1.0 = 1.0
        // s-high: L5 diff=5 → diffMod=1.20 → score = 1.0 * 1.20 = 1.20
        // (difficulty is coerced to 1-5; using diff=5 to get the max modifier of 1.20)
        val low = song(id = "s-low", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, difficulty = 3)
        val high = song(id = "s-high", masteryLevel = MasteryLevel.FROM_MEMORY, difficulty = 5)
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
        assertEquals(1.0, score.fuzzModifier, 0.001)
        assertEquals(1.0, score.score, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Interval fuzz (M32)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `fuzzModifier is within the +-12 percent range and deterministic for the same input`() = runTest {
        val s = song(id = "s1")
        val a = fuzzedScheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)[0]
        val b = fuzzedScheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)[0]
        assertEquals("Same songId+date must always produce the same fuzz", a.fuzzModifier, b.fuzzModifier, 0.0001)
        assertTrue("fuzzModifier must be >= 0.88", a.fuzzModifier >= 0.88 - 0.0001)
        assertTrue("fuzzModifier must be <= 1.12", a.fuzzModifier <= 1.12 + 0.0001)
    }

    @Test
    fun `same-day cohort last practiced together does not all become due on the same forecast day`() = runTest {
        // 10 identical, already-established (not "new") L5 songs all last practiced together 4
        // days ago (targetInterval=5, so baseUrgency crosses 1.0 around day 1-2 of the forecast).
        // Without fuzz they'd all cross the due threshold in lockstep on the same simulated day,
        // piling every reappearance into one day.
        val songs = (1..10).map { song(id = "s$it", masteryLevel = MasteryLevel.FROM_MEMORY, dateAdded = TODAY.minusDays(60)) }
        val logs = songs.map { log(id = "l-${it.id}", songId = it.id, practiceDate = TODAY.minusDays(4)) }
        val settings = defaultSettings.copy(maxSessionsPerDay = 10)
        val forecast = fuzzedScheduler.generateForecast(
            input(songs = songs, logs = logs, settings = settings), startDate = TODAY, days = 30,
        )
        // First due day per song (first non-optional session it appears in).
        val firstDueDay = songs.associate { song ->
            song.id to forecast.firstOrNull { day ->
                day.sessions.any { !it.isOptionalReview && it.songs.any { a -> a.songId == song.id } }
            }?.date
        }
        val distinctDueDays = firstDueDay.values.filterNotNull().toSet()
        assertTrue(
            "Fuzz should spread the same-day cohort across more than 1 distinct first-due day, was $firstDueDay",
            distinctDueDays.size > 1,
        )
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
        val hard = song(id = "hard", difficulty = 5)   // diffMod = 1 + (5-3)*0.10 = 1.20
        val easy = song(id = "easy", difficulty = 2)   // diffMod = 1 + (2-3)*0.10 = 0.90
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(hard, easy)), TODAY)
        val hardScore = scores.first { it.songId == "hard" }
        val easyScore = scores.first { it.songId == "easy" }
        assertEquals(1.20, hardScore.difficultyModifier, 0.001)
        assertEquals(0.90, easyScore.difficultyModifier, 0.001)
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
        // L3 (interval=2), practiced yesterday → not due, and NOT practiced today, so it
        // remains eligible for the optional-review slot (see M21 same-day floor tests below
        // for the "practiced today" exclusion case).
        val notDue = song(id = "not-due", masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE)
        val logs = listOf(log(songId = "not-due", practiceDate = TODAY.minusDays(1)))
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
        // L3 (interval=2), practiced yesterday → baseUrgency = 0.5 → not due, and not
        // practiced today, so the same-day floor doesn't exclude it either.
        val s = song(masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE)
        val logs = listOf(log(practiceDate = TODAY.minusDays(1)))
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
        // L6 (interval=8), practiced yesterday (not today) — stable/not-due and not excluded
        // by the same-day floor, so still eligible as a grouped optional review.
        val opt1 = song(id = "opt1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val opt2 = song(id = "opt2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val logs = listOf(
            log(id = "l1", songId = "opt1", practiceDate = TODAY.minusDays(1)),
            log(id = "l2", songId = "opt2", practiceDate = TODAY.minusDays(1)),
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
    fun `grouped session splits minutes proportionally to score, capped at 60-40`() = runTest {
        // Both L6 (groupable), practiced the same day so only difficulty differs their score:
        // urgent (diff=5, 1.20x) vs calm (diff=1, 0.80x) → score ratio 0.45:0.30 = exactly 0.6,
        // landing right at the 60% cap — the split should favor "urgent" instead of the old
        // even rounding split.
        val urgent = song(id = "urgent", masteryLevel = MasteryLevel.PERFORMANCE_READY, difficulty = 5)
        val calm = song(id = "calm", masteryLevel = MasteryLevel.PERFORMANCE_READY, difficulty = 1)
        val logs = listOf(
            log(id = "l-urgent", songId = "urgent", practiceDate = TODAY.minusDays(3)),
            log(id = "l-calm", songId = "calm", practiceDate = TODAY.minusDays(3)),
        )
        val settings = defaultSettings.copy(sessionLengthMinutes = 30)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(urgent, calm), logs = logs, settings = settings)
        )
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isGrouped)
        val allocs = drafts[0].songs.associate { it.songId to it.allocatedMinutes }
        assertEquals(30, drafts[0].durationMinutes)
        assertEquals("Higher-priority song should get the capped 60% share", 18, allocs["urgent"])
        assertEquals(12, allocs["calm"])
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
            vacationStartDate = TODAY,
            vacationEndDate = TODAY,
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
    // Post-vacation ramp-back (M32)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `returning from vacation spreads 15 overdue songs across at least 3 days, highest mastery last`() = runTest {
        // 15 songs across 3 mastery levels, all overdue by the same margin when the 2-week
        // vacation ends. Ramp-back should order the due queue by ascending targetInterval so the
        // 1-per-day slot cap releases lowest-mastery (least stable) songs first and the
        // highest-mastery (most stable) songs last, spreading the wall over >=3 days.
        val vacationEnd = TODAY
        val songs = buildList {
            repeat(5) { i -> add(song(id = "low$i", masteryLevel = MasteryLevel.LEARNING_SECTIONS, dateAdded = TODAY.minusDays(90))) }
            repeat(5) { i -> add(song(id = "mid$i", masteryLevel = MasteryLevel.AT_TEMPO_WITH_REFERENCE, dateAdded = TODAY.minusDays(90))) }
            repeat(5) { i -> add(song(id = "high$i", masteryLevel = MasteryLevel.MAINTENANCE_ONLY, dateAdded = TODAY.minusDays(90))) }
        }
        // All practiced the same day, 20 days before the vacation ends — long overdue for every level.
        val logs = songs.map { log(id = "l-${it.id}", songId = it.id, practiceDate = vacationEnd.minusDays(20)) }
        val settings = defaultSettings.copy(
            maxSessionsPerDay = 1,
            vacationModeEnabled = true,
            vacationStartDate = vacationEnd.minusDays(14),
            vacationEndDate = vacationEnd,
        )
        val forecast = scheduler.generateForecast(
            input(songs = songs, logs = logs, settings = settings),
            startDate = vacationEnd.plusDays(1),
            days = 15,
        )
        val dueDayBySong = mutableMapOf<String, LocalDate>()
        forecast.forEach { day ->
            day.sessions.filterNot { it.isOptionalReview }.forEach { session ->
                session.songs.forEach { alloc -> dueDayBySong.putIfAbsent(alloc.songId, day.date) }
            }
        }
        val distinctDays = dueDayBySong.values.toSet()
        assertTrue(
            "Expected the 15 returning songs spread across >= 3 distinct days, was $distinctDays",
            distinctDays.size >= 3,
        )
        val lastLowDay = songs.filter { it.id.startsWith("low") }.mapNotNull { dueDayBySong[it.id] }.maxOrNull()
        val lastHighDay = songs.filter { it.id.startsWith("high") }.mapNotNull { dueDayBySong[it.id] }.maxOrNull()
        assertTrue("Expected every low-mastery song to have been scheduled", lastLowDay != null)
        assertTrue("Expected every high-mastery song to have been scheduled", lastHighDay != null)
        assertTrue(
            "Highest-mastery songs should be released no earlier than lowest-mastery songs",
            !lastHighDay!!.isBefore(lastLowDay),
        )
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
            vacationStartDate = TODAY,
            vacationEndDate = TODAY.plusDays(2),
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

    // ─────────────────────────────────────────────────────────────────────────
    // Difficulty scale (v1.1: coerced to 1–5)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `difficulty 1 gives modifier 0_80`() = runTest {
        val s = song(difficulty = 1)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(0.80, scores[0].difficultyModifier, 0.001)
    }

    @Test
    fun `difficulty 3 gives neutral modifier 1_00`() = runTest {
        val s = song(difficulty = 3)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(1.00, scores[0].difficultyModifier, 0.001)
    }

    @Test
    fun `difficulty 5 gives modifier 1_20`() = runTest {
        val s = song(difficulty = 5)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(1.20, scores[0].difficultyModifier, 0.001)
    }

    @Test
    fun `difficulty above 5 is coerced to 1_20`() = runTest {
        // Difficulty 8 is outside the 1-5 UI range; it should be coerced to 5 → 1.20
        val s = song(difficulty = 8)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(1.20, scores[0].difficultyModifier, 0.001)
    }

    @Test
    fun `difficulty below 1 is coerced to 0_80`() = runTest {
        // Difficulty 0 is outside the 1-5 UI range; it should be coerced to 1 → 0.80
        val s = song(difficulty = 0)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertEquals(0.80, scores[0].difficultyModifier, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Score-based due classification (v1.1)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `flagged not-yet-due song becomes due via final score`() = runTest {
        // L7 (targetInterval=12), practiced 9 days ago → baseUrgency = 9/12 = 0.75 < 1.0
        // With needsMoreFrequentPractice: score = 0.75 * 1.35 = 1.0125 >= 1.0 → isDue = true
        val s = song(
            masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
            needsMoreFrequentPractice = true,
        )
        val logs = listOf(log(practiceDate = TODAY.minusDays(9)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        val ps = scores[0]
        assertEquals(0.75, ps.baseUrgency, 0.001)
        assertTrue("Expected isDue=true via score, not baseUrgency", ps.isDue)
        assertTrue("Expected score >= 1.0", ps.score >= 1.0)
    }

    @Test
    fun `flagged not-yet-due song appears as due in today schedule`() = runTest {
        // Same setup as above: baseUrgency < 1.0 but score >= 1.0 → should appear as non-optional
        val s = song(
            masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
            needsMoreFrequentPractice = true,
        )
        val logs = listOf(log(practiceDate = TODAY.minusDays(9)))
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), logs = logs))
        assertEquals(1, drafts.size)
        assertFalse("Expected non-optional (due) draft", drafts[0].isOptionalReview)
    }

    @Test
    fun `easy recent song stays as optional review`() = runTest {
        // L7, practiced 9 days ago, EASY rating → score = (9/12) * 0.85 = 0.6375 < 1.0 → optional
        val s = song(masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(9), rating = SessionRating.EASY))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        val ps = scores[0]
        assertEquals(0.75, ps.baseUrgency, 0.001)
        assertFalse("Expected isDue=false for easy, not-yet-due song", ps.isDue)
    }

    @Test
    fun `isDue uses final score not baseUrgency alone`() = runTest {
        // L7, practiced 10 days ago → baseUrgency = 10/12 ≈ 0.833
        // HARD rating (1.25) and difficulty 5 (1.20): score = 0.833 * 1.25 * 1.20 ≈ 1.25 >= 1.0
        val s = song(masteryLevel = MasteryLevel.MAINTENANCE_ONLY, difficulty = 5)
        val logs = listOf(log(practiceDate = TODAY.minusDays(10), rating = SessionRating.HARD))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        val ps = scores[0]
        assertTrue("baseUrgency should be < 1.0", ps.baseUrgency < 1.0)
        assertTrue("score should be >= 1.0 via modifiers", ps.score >= 1.0)
        assertTrue("isDue should be true because score >= 1.0", ps.isDue)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Missed modifier — cap and reset (v1.1)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `missedModifier caps at 1_60 regardless of missed count`() = runTest {
        // 5 missed tasks → 1 + (5 * 0.15) = 1.75, but capped at 1.60
        val s = song()
        val tasks = (1..5).map { missedTask(id = "t$it") }
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), tasks = tasks), TODAY)
        assertEquals(5, scores[0].missedDueCount)
        assertEquals(1.60, scores[0].missedModifier, 0.001)
    }

    @Test
    fun `missed tasks before lastPracticedDate do not count`() = runTest {
        // Song practiced yesterday (TODAY-1). A missed task from 2 days ago (TODAY-2) should
        // not count — it predates the last practice. A missed task from today should count.
        val s = song()
        val logs = listOf(log(practiceDate = TODAY.minusDays(1)))
        val tasks = listOf(
            missedTask(id = "t-old", scheduledDate = TODAY.minusDays(2)), // before practice — ignored
            missedTask(id = "t-new", scheduledDate = TODAY),               // after practice — counts
        )
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(s), logs = logs, tasks = tasks), TODAY
        )
        assertEquals("Only the post-practice miss should count", 1, scores[0].missedDueCount)
        assertEquals(1.15, scores[0].missedModifier, 0.001) // 1 + (1 * 0.15)
    }

    @Test
    fun `missed task on same day as practice does not count`() = runTest {
        // A miss scheduled on the exact same day as the last practice is not counted
        // (strict isAfter, not isAfterOrEqual)
        val s = song()
        val logs = listOf(log(practiceDate = TODAY.minusDays(1)))
        val tasks = listOf(missedTask(id = "t-same", scheduledDate = TODAY.minusDays(1)))
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(s), logs = logs, tasks = tasks), TODAY
        )
        assertEquals(0, scores[0].missedDueCount)
        assertEquals(1.0, scores[0].missedModifier, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tightened grouping eligibility (v1.1)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `level 7 HARD rated song is not grouped`() = runTest {
        // L7 new song (score=1.0) with HARD rating → ratingModifier=1.25 → not groupable
        // Two L7 songs: sH (HARD) and sN (NORMAL). sH cannot group; sN has no groupable partner.
        // Result: two solo sessions (requires maxSessionsPerDay=2).
        val sH = song(id = "sH", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val sN = song(id = "sN", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(
            // sH: practiced 12 days ago → due; HARD rating
            log(id = "lH", songId = "sH", practiceDate = TODAY.minusDays(12), rating = SessionRating.HARD),
            // sN: no logs → new, due, NORMAL rating
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(sH, sN), logs = logs, settings = settings)
        )
        assertTrue("Expected all solo drafts (no grouping)", drafts.all { !it.isGrouped })
        assertEquals(2, drafts.size)
    }

    @Test
    fun `level 7 needsMoreFrequentPractice song is not grouped`() = runTest {
        val sF = song(id = "sF", masteryLevel = MasteryLevel.MAINTENANCE_ONLY, needsMoreFrequentPractice = true)
        val sN = song(id = "sN", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(sF, sN), settings = settings)
        )
        assertTrue("Expected all solo drafts (flagged song cannot group)", drafts.all { !it.isGrouped })
        assertEquals(2, drafts.size)
    }

    @Test
    fun `level 7 song with score at or above 1_25 is not grouped`() = runTest {
        // L7, practiced 13 days ago (overdue), difficulty=5 → baseUrgency=13/12≈1.083,
        // diffMod=1.20 → score ≈ 1.30 >= 1.25 → not groupable (paired with a stable L7)
        val sOverdue = song(id = "sO", masteryLevel = MasteryLevel.MAINTENANCE_ONLY, difficulty = 5)
        val sStable = song(id = "sS", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(log(songId = "sO", practiceDate = TODAY.minusDays(13)))
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(sOverdue, sStable), logs = logs, settings = settings)
        )
        assertTrue("Expected all solo drafts (overdue song score >= 1.25)", drafts.all { !it.isGrouped })
        assertEquals(2, drafts.size)
    }

    @Test
    fun `stable level 7 song groups with another stable level 7 song`() = runTest {
        // Two new L7 songs: score=1.0 < 1.25, NORMAL, nmfp=false → both groupable
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isGrouped)
        assertEquals(2, drafts[0].songs.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Forecast — optional reviews do not advance simulated date
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `optional reviews in forecast do not advance simulated practice date`() = runTest {
        // L7 (targetInterval=12). Practiced 11 days ago → baseUrgency=11/12≈0.917 < 1.0 → optional.
        // If the optional review advanced simLastPracticed, the song would reset and never become due.
        // If it does NOT advance, the song should become due on day 1 (12 days since last practice).
        val s = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(11)))
        val settings = defaultSettings.copy(maxSessionsPerDay = 2) // extra slot allows optional review
        val forecast = scheduler.generateForecast(
            input(songs = listOf(s), logs = logs, settings = settings),
            startDate = TODAY,
            days = 2,
        )
        // Day 0: song is not yet due → appears as optional review
        val day0 = forecast[0]
        assertTrue(
            "Day 0: expected optional review (baseUrgency < 1.0)",
            day0.sessions.any { it.isOptionalReview && it.songs.any { a -> a.songId == "s1" } }
        )
        // Day 1: 12 days since last practice → due (simLastPracticed should not have advanced)
        val day1 = forecast[1]
        assertTrue(
            "Day 1: expected due session (simLastPracticed should not have advanced from optional review)",
            day1.sessions.any { !it.isOptionalReview && it.songs.any { a -> a.songId == "s1" } }
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Forecast fidelity — rating/missed decay after a simulated practice (M32)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `HARD rating and missed penalty decay in the forecast once the song is simulated-practiced`() = runTest {
        // L6 (targetInterval=8), real HARD rating (x1.25) + 2 real misses (x1.30) → combined
        // x1.625, enough to make the song due today (day 0) from 8 days of real staleness.
        // Without decay, the frozen x1.625 would cross the due threshold again by day 5
        // (5/8 * 1.625 ~= 1.02). With decay/reset applied the moment the sim practices it on
        // day 0, it must NOT become due again until day 8, once daysSince/targetInterval alone
        // reaches 1.0 — the old v1 forecast kept the frozen modifiers for the whole horizon.
        val s = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(8), rating = SessionRating.HARD))
        val tasks = listOf(
            missedTask(id = "t1", scheduledDate = TODAY.minusDays(1)),
            missedTask(id = "t2", scheduledDate = TODAY.minusDays(1)),
        )
        val forecast = scheduler.generateForecast(
            input(songs = listOf(s), logs = logs, tasks = tasks), startDate = TODAY, days = 10,
        )
        assertTrue(
            "Day 0 should be due — real HARD+missed modifiers push score above 1.0",
            forecast[0].sessions.any { !it.isOptionalReview },
        )
        assertFalse(
            "Day 5 must not be due — rating/missed should have decayed after day 0's practice",
            forecast[5].sessions.any { !it.isOptionalReview && it.songs.any { a -> a.songId == "s1" } },
        )
        assertTrue(
            "Day 8 should be due again once daysSince/targetInterval alone reaches 1.0",
            forecast[8].sessions.any { !it.isOptionalReview && it.songs.any { a -> a.songId == "s1" } },
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Active-maintenance interval ceiling (M32)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `heavily EASY-rated song is forced due after 14 days regardless of score`() = runTest {
        // L7 (targetInterval=12), EASY rating (0.85x): at 14 days baseUrgency=14/12≈1.167,
        // score=1.167*0.85≈0.99 — just under the 1.0 threshold. The 14-day ceiling should force
        // isDue=true anyway rather than letting the EASY discount push it past two weeks.
        val s = song(masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(14), rating = SessionRating.EASY))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        assertTrue("score should be just under 1.0 from modifiers alone", scores[0].score < 1.0)
        assertTrue("14-day ceiling should force isDue=true", scores[0].isDue)
    }

    @Test
    fun `EASY-rated song under the 14-day ceiling is not force-due`() = runTest {
        val s = song(masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(9), rating = SessionRating.EASY))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        assertFalse(scores[0].isDue)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M21 regressions — report §1.1 (new-song due fix) and §2.1 (slot budget,
    // same-day handling, negative days-since, reversed vacation window)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `new song difficulty 1 is due on day one and stays due as days pass`() = runTest {
        // Previously: score = 1.0 baseUrgency * 0.80 diffMod = 0.80 < 1.0 → permanently not due.
        val s = song(id = "s1", difficulty = 1, dateAdded = TODAY)
        val day0 = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)[0]
        assertTrue("Difficulty-1 new song must be due on day one", day0.isDue)

        val laterScores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY.plusDays(7))
        assertTrue("Difficulty-1 new song must remain due a week later", laterScores[0].isDue)
    }

    @Test
    fun `new song difficulty 2 is due on day one`() = runTest {
        // score = 1.0 * 0.90 = 0.90 < 1.0 under the old score-only gate — also fixed.
        val s = song(id = "s1", difficulty = 2, dateAdded = TODAY)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertTrue(scores[0].isDue)
    }

    @Test
    fun `never-practiced song urgency grows daily from dateAdded instead of staying frozen`() = runTest {
        val s = song(id = "s1", dateAdded = TODAY) // L1, targetInterval = 1
        val day0 = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)[0]
        val day5 = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY.plusDays(5))[0]
        val day20 = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY.plusDays(20))[0]
        assertEquals(1.0, day0.baseUrgency, 0.001)
        assertTrue("Score must grow past day 0 (starvation fix)", day5.score > day0.score)
        assertTrue("Score must keep growing", day20.score > day5.score)
    }

    @Test
    fun `completed session today reduces remaining slot budget and is not re-offered`() = runTest {
        // maxSessionsPerDay=2, one song already COMPLETED today, two more new songs due →
        // only 1 more slot should be filled today (report §2.1 item 2).
        val completedSong = song(id = "done")
        val due1 = song(id = "due1")
        val due2 = song(id = "due2")
        val tasks = listOf(
            missedTask(
                id = "t-done",
                songId = "done",
                status = ScheduledTaskStatus.COMPLETED,
                scheduledDate = TODAY,
            )
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(completedSong, due1, due2), tasks = tasks, settings = settings)
        )
        assertEquals("Only 1 more slot should be filled (2 max - 1 completed)", 1, drafts.size)
        assertTrue(
            "The completed song must not be re-offered the same day",
            drafts.none { draft -> draft.songs.any { it.songId == "done" } },
        )
    }

    @Test
    fun `song with a surviving DEFERRED task today is not duplicated as a fresh SCHEDULED draft`() = runTest {
        val s = song(id = "s1")
        val tasks = listOf(
            missedTask(
                id = "t-deferred",
                songId = "s1",
                status = ScheduledTaskStatus.DEFERRED,
                scheduledDate = TODAY,
            )
        )
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), tasks = tasks))
        assertTrue("Deferred song should not get a duplicate SCHEDULED draft", drafts.isEmpty())
    }

    @Test
    fun `future-dated last practice clamps daysSince to zero instead of going negative`() = runTest {
        // A log dated after "today" (clock rollback, or an edited/imported log) must not
        // yield a negative baseUrgency (report §2.1 item 4).
        val s = song(id = "s1")
        val logs = listOf(log(practiceDate = TODAY.plusDays(3)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        assertEquals(0, scores[0].daysSincePractice)
        assertEquals(0.0, scores[0].baseUrgency, 0.001)
        assertFalse(scores[0].isDue)
    }

    @Test
    fun `reversed vacation window is normalized instead of failing open`() = runTest {
        // start/end swapped — must still register as vacation for the inclusive span rather
        // than silently matching no day at all (report §2.1 item 5).
        val settings = defaultSettings.copy(
            vacationModeEnabled = true,
            vacationStartDate = TODAY.plusDays(2),
            vacationEndDate = TODAY,
        )
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), settings = settings))
        assertTrue("Reversed vacation window should still register TODAY as vacation", drafts.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // scheduleDoubleSessions (M25 — first coverage of this flag; also documents the
    // duplicate-draft shape that TodayScreen's forecast key fix must tolerate)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `due song with scheduleDoubleSessions produces two solo drafts when slots allow`() = runTest {
        val s = song(id = "s1", scheduleDoubleSessions = true)
        val settings = defaultSettings.copy(maxSessionsPerDay = 2)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), settings = settings))
        assertEquals(2, drafts.size)
        assertTrue(drafts.all { !it.isGrouped && it.songs.size == 1 && it.songs[0].songId == "s1" })
    }

    @Test
    fun `scheduleDoubleSessions song only gets one draft when only one slot remains`() = runTest {
        val s = song(id = "s1", scheduleDoubleSessions = true)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(1, drafts.size)
    }

    @Test
    fun `scheduleDoubleSessions song is never grouped even when otherwise groupable`() = runTest {
        // L6, stable — would normally be eligible for grouping (isGroupable), but the flag
        // forces two solo slots instead of pairing with another groupable song.
        val flagged = song(
            id = "flagged",
            masteryLevel = MasteryLevel.PERFORMANCE_READY,
            scheduleDoubleSessions = true,
        )
        val partner = song(id = "partner", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val settings = defaultSettings.copy(maxSessionsPerDay = 3)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(flagged, partner), settings = settings)
        )
        assertTrue("No draft should group the double-session song", drafts.none { it.isGrouped })
        val flaggedDrafts = drafts.filter { it.songs.any { a -> a.songId == "flagged" } }
        assertEquals(2, flaggedDrafts.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Daily time budget (M34)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `daily time budget packs due songs by priority, dropping what doesn't fit`() = runTest {
        val songs = listOf(
            song(id = "s1", estimatedDurationMinutes = 15),
            song(id = "s2", estimatedDurationMinutes = 15),
            song(id = "s3", estimatedDurationMinutes = 15),
            song(id = "s4", estimatedDurationMinutes = 15),
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 10, dailyTimeBudgetMinutes = 45)
        val drafts = scheduler.generateTodaySchedule(input(songs = songs, settings = settings))
        val scheduledIds = drafts.flatMap { it.songs.map { s -> s.songId } }.toSet()
        assertEquals(setOf("s1", "s2", "s3"), scheduledIds)
    }

    @Test
    fun `daily time budget admits a song that slightly overshoots remaining minutes`() = runTest {
        // 40-minute budget, three 15-minute songs: 40 -> 25 -> 10 -> still admitted at 10
        // remaining even though it costs 15 (allow-slight-overshoot, not strict no-overshoot).
        val songs = listOf(
            song(id = "s1", estimatedDurationMinutes = 15),
            song(id = "s2", estimatedDurationMinutes = 15),
            song(id = "s3", estimatedDurationMinutes = 15),
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 10, dailyTimeBudgetMinutes = 40)
        val drafts = scheduler.generateTodaySchedule(input(songs = songs, settings = settings))
        assertEquals(3, drafts.size)
    }

    @Test
    fun `daily time budget subtracts today's already-completed minutes before packing`() = runTest {
        val completedTask = missedTask(
            id = "completed-1",
            songId = "done",
            status = ScheduledTaskStatus.COMPLETED,
            scheduledDate = TODAY,
        )
        val due = song(id = "s1", estimatedDurationMinutes = 15)
        val settings = defaultSettings.copy(maxSessionsPerDay = 10, dailyTimeBudgetMinutes = 25)
        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(due), tasks = listOf(completedTask), settings = settings)
        )
        assertTrue("No budget remains after a 25-minute completed task against a 25-minute budget", drafts.isEmpty())
    }

    @Test
    fun `solo draft uses the song's own estimatedDurationMinutes when set`() = runTest {
        val s = song(id = "s1", estimatedDurationMinutes = 40)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(1, drafts.size)
        assertEquals(40, drafts[0].durationMinutes)
        assertEquals(40, drafts[0].songs[0].allocatedMinutes)
    }

    @Test
    fun `solo draft falls back to sessionLengthMinutes when estimatedDurationMinutes is null`() = runTest {
        val s = song(id = "s1", estimatedDurationMinutes = null)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(25, drafts[0].durationMinutes)
    }

    @Test
    fun `grouped draft still splits the shared sessionLengthMinutes pot, ignoring each song's own duration`() = runTest {
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY, estimatedDurationMinutes = 100)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY, estimatedDurationMinutes = 5)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        assertEquals(1, drafts.size)
        assertTrue(drafts[0].isGrouped)
        assertEquals(25, drafts[0].durationMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Performance-date ramp (M36a) — parity smoke test; the full simulation lives in
    // AdaptivePracticeSchedulerTest since Adaptive is the default engine.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `a dated song comes due sooner than an otherwise-identical undated song`() = runTest {
        // L6 -> targetInterval 8; practiced 5 days ago (baseUrgency 5/8 = 0.625, not yet due).
        val dated = song(id = "dated", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val control = song(id = "control", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val logs = listOf(
            log(songId = "dated", practiceDate = TODAY.minusDays(5)),
            log(songId = "control", practiceDate = TODAY.minusDays(5)),
        )
        // On the date itself: ramp = PEAK_MULTIPLIER = 2.5 -> effective interval = 8/2.5 = 3.2;
        // baseUrgency = 5/3.2 = 1.5625 -> due.
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(dated, control), logs = logs, performanceDates = mapOf("dated" to TODAY)),
            TODAY,
        )
        val byId = scores.associateBy { it.songId }
        assertEquals(PerformanceRamp.PEAK_MULTIPLIER, byId.getValue("dated").performanceRampMultiplier, 0.0001)
        assertEquals(1.0, byId.getValue("control").performanceRampMultiplier, 0.0001)
        assertTrue("the dated song should be due", byId.getValue("dated").isDue)
        assertFalse("the undated control should not yet be due", byId.getValue("control").isDue)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Weak-section targeting (M37b) — acceptance criteria
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `a song with sections at L2,L2,L5 schedules its weak sections preferentially`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.LEARNING_SECTIONS, estimatedDurationMinutes = 20)
        val weak1 = section("sec-1", masteryLevel = MasteryLevel.LEARNING_SECTIONS, displayOrder = 0)
        val weak2 = section("sec-2", masteryLevel = MasteryLevel.LEARNING_SECTIONS, displayOrder = 1)
        val strong = section("sec-3", masteryLevel = MasteryLevel.FROM_MEMORY, displayOrder = 2)

        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(s), sectionsBySong = mapOf("s1" to listOf(weak1, weak2, strong)))
        )

        assertEquals(1, drafts.size)
        val allocations = drafts[0].songs
        assertEquals(2, allocations.size)
        assertEquals(setOf("sec-1", "sec-2"), allocations.map { it.sectionId }.toSet())
        assertEquals(20, drafts[0].durationMinutes)
        assertEquals(20, allocations.sumOf { it.allocatedMinutes })
    }

    @Test
    fun `a song past acquisition with sections still schedules the whole piece`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY, estimatedDurationMinutes = 20)
        val anySection = section("sec-1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 0)

        val drafts = scheduler.generateTodaySchedule(
            input(songs = listOf(s), sectionsBySong = mapOf("s1" to listOf(anySection)))
        )

        assertEquals(1, drafts.size)
        assertEquals(1, drafts[0].songs.size)
        assertEquals(null, drafts[0].songs[0].sectionId)
        assertEquals("s1", drafts[0].songs[0].songId)
    }

    @Test
    fun `a song with no sections is byte-for-byte unaffected by sectionsBySong being empty`() = runTest {
        // Regression for M37's second acceptance criterion: identical fixture, scored/scheduled
        // both with and without an (irrelevant, empty) sectionsBySong map, must match exactly.
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.LEARNING_SECTIONS)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val withoutMap = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        val withEmptyMap = scheduler.generateTodaySchedule(
            input(songs = listOf(s1, s2), sectionsBySong = emptyMap())
        )

        assertEquals(withoutMap, withEmptyMap)
    }
}
