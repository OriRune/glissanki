package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongSchedulingState
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.model.ThemeMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [AdaptivePracticeScheduler] (M33), focused on the behavior that actually
 * differs from [BasicPracticeScheduler]: stability-driven intervals fed via
 * [SchedulerInput.schedulingStates], and the isDue-vs-ordering separation (report §2.2).
 * Session-layout mechanics (grouping, gating, forecast plumbing) mirror
 * [BasicPracticeSchedulerTest] structurally and aren't re-verified exhaustively here.
 */
class AdaptivePracticeSchedulerTest {

    // Fuzz disabled so exact modifier/threshold assertions aren't at the mercy of the hash.
    private val scheduler = AdaptivePracticeScheduler(fuzzModifierOverride = { _, _ -> 1.0 })

    companion object {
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
        // High enough that it's never the binding constraint for the existing slot-count-based
        // assertions below (M34). Dedicated budget-packing tests override this explicitly.
        dailyTimeBudgetMinutes = 10_000,
    )

    private fun song(
        id: String = "s1",
        difficulty: Int = 3,
        masteryLevel: MasteryLevel = MasteryLevel.FROM_MEMORY,
        needsMoreFrequentPractice: Boolean = false,
        dateAdded: LocalDate = TODAY,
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
        estimatedDurationMinutes = estimatedDurationMinutes,
    )

    private fun log(
        songId: String = "s1",
        practiceDate: LocalDate,
        rating: SessionRating = SessionRating.NORMAL,
    ) = PracticeLog(
        id = "l-$songId-$practiceDate",
        songId = songId,
        startedAt = Instant.EPOCH,
        completedAt = Instant.EPOCH,
        practiceDate = practiceDate,
        durationMinutes = 25,
        rating = rating,
        notes = "",
        masteryLevelBefore = MasteryLevel.FROM_MEMORY,
        masteryLevelAfter = MasteryLevel.FROM_MEMORY,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    private fun input(
        songs: List<Song> = emptyList(),
        logs: List<PracticeLog> = emptyList(),
        settings: Settings = defaultSettings,
        today: LocalDate = TODAY,
        schedulingStates: Map<String, SongSchedulingState> = emptyMap(),
        performanceDates: Map<String, LocalDate> = emptyMap(),
        sectionsBySong: Map<String, List<Section>> = emptyMap(),
    ) = SchedulerInput(
        activeSongs = songs,
        practiceLogs = logs,
        existingTasks = emptyList(),
        settings = settings,
        today = today,
        schedulingStates = schedulingStates,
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
    // Stability as the interval denominator
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `a song with no scheduling state falls back to StabilityUpdate initialStability for its level`() = runTest {
        val s = song(masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6 -> 8.0
        val logs = listOf(log(practiceDate = TODAY.minusDays(4)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        assertEquals(8.0, scores[0].stabilityDays, 0.001)
        assertEquals(0.5, scores[0].baseUrgency, 0.001) // 4/8
    }

    @Test
    fun `a grown stability from schedulingStates lengthens the effective interval beyond the level baseline`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY) // L5 baseline 5.0
        val logs = listOf(log(practiceDate = TODAY.minusDays(8)))
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 14.0, hardRatingStreak = 0, easyRatingStreak = 40, lastUpdatedDate = TODAY.minusDays(8)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs, schedulingStates = states), TODAY)
        assertEquals(14.0, scores[0].stabilityDays, 0.001)
        // 8 days since practice / 14-day stability = 0.571 < 1.0 -> not yet due, unlike a fixed
        // 5-day L5 interval which would already be well overdue at 8 days.
        assertFalse("A grown-stability song should not be due yet at 8 days", scores[0].isDue)
    }

    @Test
    fun `a shrunk stability from a HARD-rating streak pulls the review closer`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY) // L5 baseline 5.0
        val logs = listOf(log(practiceDate = TODAY.minusDays(4), rating = SessionRating.HARD))
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 3.0, hardRatingStreak = 2, easyRatingStreak = 0, lastUpdatedDate = TODAY.minusDays(4)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs, schedulingStates = states), TODAY)
        // 4 days / 3.0-day shrunk stability = 1.33 -> already due, unlike the 5-day baseline.
        assertTrue("A shrunk-stability song should be due earlier than its level baseline", scores[0].isDue)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // isDue vs ordering separation (report §2.2, M33 task 4)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `needsMoreFrequentPractice affects ordering but not isDue`() = runTest {
        // L7-equivalent stability 12.0, practiced 9 days ago -> baseUrgency = 9/12 = 0.75 < 1.0.
        // Under BasicPracticeScheduler this would flip to isDue=true via the 1.35x flag modifier
        // (score = 1.0125 >= 1.0). AdaptivePracticeScheduler must NOT do that — isDue is raw
        // baseUrgency only; the flag only raises this song's priority once something else is due.
        val s = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY, needsMoreFrequentPractice = true)
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 12.0, hardRatingStreak = 0, easyRatingStreak = 0, lastUpdatedDate = TODAY.minusDays(9)))
        val logs = listOf(log(practiceDate = TODAY.minusDays(9)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs, schedulingStates = states), TODAY)
        assertEquals(0.75, scores[0].baseUrgency, 0.001)
        assertEquals(1.35, scores[0].needsMorePracticeModifier, 0.001)
        assertTrue("score (used for ordering) should reflect the flag", scores[0].score > scores[0].baseUrgency)
        assertFalse("isDue must depend on raw baseUrgency only, not the flag-inflated score", scores[0].isDue)
    }

    @Test
    fun `HARD rating affects ordering but not isDue`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY, difficulty = 5)
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 12.0, hardRatingStreak = 1, easyRatingStreak = 0, lastUpdatedDate = TODAY.minusDays(10)))
        val logs = listOf(log(practiceDate = TODAY.minusDays(10), rating = SessionRating.HARD))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs, schedulingStates = states), TODAY)
        assertTrue("baseUrgency should be < 1.0", scores[0].baseUrgency < 1.0)
        assertTrue("score should be inflated above 1.0 by HARD + difficulty", scores[0].score >= 1.0)
        assertFalse("isDue must not flip true just because the inflated score crosses 1.0", scores[0].isDue)
    }

    @Test
    fun `never-practiced song is force-due regardless of stability`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s)), TODAY)
        assertTrue(scores[0].isDue)
    }

    @Test
    fun `14-day active-maintenance ceiling still force-dues an EASY-heavy song`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 14.0, hardRatingStreak = 0, easyRatingStreak = 50, lastUpdatedDate = TODAY.minusDays(14)))
        val logs = listOf(log(practiceDate = TODAY.minusDays(14), rating = SessionRating.EASY))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs, schedulingStates = states), TODAY)
        // baseUrgency = 14/14 = 1.0 -> already due on raw urgency alone here, but this confirms
        // the ceiling doesn't get in the way of (and separately would force) due-ness either way.
        assertTrue(scores[0].isDue)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Acceptance: replay-fed session building — grouping/gating still work end to end
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `generateTodaySchedule includes a due song using its schedulingState stability`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY)
        val states = mapOf("s1" to SongSchedulingState("s1", stabilityDays = 2.0, hardRatingStreak = 0, easyRatingStreak = 0, lastUpdatedDate = TODAY.minusDays(3)))
        val logs = listOf(log(practiceDate = TODAY.minusDays(3)))
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), logs = logs, schedulingStates = states))
        assertEquals(1, drafts.size)
        assertFalse(drafts[0].isOptionalReview) // 3 days / 2.0 stability = 1.5 -> due
    }

    @Test
    fun `empty repertoire returns empty list`() = runTest {
        assertTrue(scheduler.generateTodaySchedule(input()).isEmpty())
    }

    @Test
    fun `vacation day returns empty in generateTodaySchedule`() = runTest {
        val settings = defaultSettings.copy(vacationModeEnabled = true, vacationStartDate = TODAY, vacationEndDate = TODAY)
        val s = song()
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s), settings = settings))
        assertTrue(drafts.isEmpty())
    }

    @Test
    fun `forecast day 0 matches generateTodaySchedule when startDate is today`() = runTest {
        val s = song()
        val inp = input(songs = listOf(s))
        val todayDrafts = scheduler.generateTodaySchedule(inp)
        val forecast = scheduler.generateForecast(inp, startDate = TODAY, days = 1)
        assertEquals(todayDrafts.size, forecast[0].sessions.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Daily time budget (M34)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `daily time budget packs due songs by priority, dropping what doesn't fit`() = runTest {
        // FROM_MEMORY (L5) is below the L6 grouping threshold, so these stay solo drafts.
        val songs = listOf(
            song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY, estimatedDurationMinutes = 15),
            song(id = "s2", masteryLevel = MasteryLevel.FROM_MEMORY, estimatedDurationMinutes = 15),
            song(id = "s3", masteryLevel = MasteryLevel.FROM_MEMORY, estimatedDurationMinutes = 15),
        )
        val settings = defaultSettings.copy(maxSessionsPerDay = 10, dailyTimeBudgetMinutes = 30)
        val drafts = scheduler.generateTodaySchedule(input(songs = songs, settings = settings))
        val scheduledIds = drafts.flatMap { it.songs.map { s -> s.songId } }.toSet()
        assertEquals(setOf("s1", "s2"), scheduledIds)
    }

    @Test
    fun `solo draft uses the song's own estimatedDurationMinutes when set`() = runTest {
        val s = song(id = "s1", estimatedDurationMinutes = 40)
        val drafts = scheduler.generateTodaySchedule(input(songs = listOf(s)))
        assertEquals(1, drafts.size)
        assertEquals(40, drafts[0].durationMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Performance-date ramp (M36a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `performanceRampMultiplier is 1_0 for a song with no attached performance date`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6 -> 8.0
        val logs = listOf(log(practiceDate = TODAY.minusDays(4)))
        val scores = scheduler.calculatePriorityScores(input(songs = listOf(s), logs = logs), TODAY)
        assertEquals(1.0, scores[0].performanceRampMultiplier, 0.0001)
        assertEquals(8.0, scores[0].stabilityDays, 0.0001)
    }

    @Test
    fun `a performance date shrinks effective stability and can pull isDue forward`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6 -> 8.0
        val logs = listOf(log(practiceDate = TODAY.minusDays(4)))
        // On the performance date itself: ramp = PEAK_MULTIPLIER = 2.5 -> effective stability = 8/2.5 = 3.2.
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(s), logs = logs, performanceDates = mapOf("s1" to TODAY)),
            TODAY,
        )
        assertEquals(PerformanceRamp.PEAK_MULTIPLIER, scores[0].performanceRampMultiplier, 0.0001)
        assertEquals(3.2, scores[0].stabilityDays, 0.001)
        // 4 days since practice / 3.2-day ramped stability = 1.25 -> due, whereas the raw 8-day
        // stability (baseUrgency = 4/8 = 0.5) would not be.
        assertTrue("the ramp should pull isDue forward relative to raw stability", scores[0].isDue)
    }

    @Test
    fun `the day after a performance date the ramp relaxes back to 1_0`() = runTest {
        val s = song(id = "s1", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val logs = listOf(log(practiceDate = TODAY.minusDays(4)))
        val scores = scheduler.calculatePriorityScores(
            input(songs = listOf(s), logs = logs, performanceDates = mapOf("s1" to TODAY.minusDays(1))),
            TODAY,
        )
        assertEquals(1.0, scores[0].performanceRampMultiplier, 0.0001)
        assertEquals(8.0, scores[0].stabilityDays, 0.0001)
    }

    /**
     * Acceptance criteria (spec §Milestone 36): "A setlist dated 4 weeks out visibly increases
     * those songs' scheduling frequency week over week... After the date passes, frequency
     * returns to stability-driven intervals."
     *
     * Runs a 35-day forecast for two otherwise-identical never-practiced L6 songs (raw stability
     * 8.0 days): [DATED] belongs to a setlist performing exactly [RAMP_WINDOW] (28) days out,
     * [CONTROL] belongs to none. Optional reviews are disabled so only genuinely-due sessions
     * appear, isolating the ramp's effect on cadence from any other scheduling noise.
     */
    @Test
    fun `a dated song recurs more often week over week, then relaxes back to baseline after the date`() = runTest {
        val dated = song(id = "dated", masteryLevel = MasteryLevel.PERFORMANCE_READY) // L6 -> 8.0
        val control = song(id = "control", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val performanceDate = TODAY.plusDays(PerformanceRamp.RAMP_WINDOW_DAYS)
        val settings = defaultSettings.copy(
            maxSessionsPerDay = 5,
            optionalReviewsEnabled = false, // isolate genuinely-due sessions from optional-review noise
        )
        val inp = input(
            songs = listOf(dated, control),
            settings = settings,
            performanceDates = mapOf("dated" to performanceDate),
        )
        val forecast = scheduler.generateForecast(inp, startDate = TODAY, days = 35)

        fun dueSessionCount(songId: String, dayRange: IntRange): Int =
            dayRange.count { dayOffset ->
                forecast[dayOffset].sessions.any { !it.isOptionalReview && it.songs.any { s -> s.songId == songId } }
            }

        val rampWindow = 0..27 // the 4 weeks (0-indexed days) leading up to the performance date
        val firstWeek = 0..6
        val lastWeekBeforeDate = 21..27
        val firstWeekAfterDate = 29..34 // day 28 is the date itself; 29+ is strictly after it

        // "increases those songs' scheduling frequency": more due sessions overall in the run-up.
        assertTrue(
            "dated song should recur more often than the control over the ramp window",
            dueSessionCount("dated", rampWindow) > dueSessionCount("control", rampWindow),
        )
        // "week over week": the dated song's cadence in the final week before the date is at
        // least as tight as its own first week (the control's cadence is unaffected throughout).
        assertTrue(
            "dated song's last-week-before-date frequency should be >= its first-week frequency",
            dueSessionCount("dated", lastWeekBeforeDate) >= dueSessionCount("dated", firstWeek),
        )
        // "after the date passes, frequency returns to stability-driven intervals": once relaxed,
        // the dated song should no longer out-pace the control (both back on an 8-day cadence).
        assertTrue(
            "after the date, the dated song's frequency should no longer exceed the control's",
            dueSessionCount("dated", firstWeekAfterDate) <= dueSessionCount("control", firstWeekAfterDate),
        )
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
        val s1 = song(id = "s1", masteryLevel = MasteryLevel.LEARNING_SECTIONS)
        val s2 = song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val withoutMap = scheduler.generateTodaySchedule(input(songs = listOf(s1, s2)))
        val withEmptyMap = scheduler.generateTodaySchedule(
            input(songs = listOf(s1, s2), sectionsBySong = emptyMap())
        )

        assertEquals(withoutMap, withEmptyMap)
    }
}
