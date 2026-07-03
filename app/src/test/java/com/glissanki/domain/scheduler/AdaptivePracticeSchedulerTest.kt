package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.RepertoireSortMode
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
    ) = SchedulerInput(
        activeSongs = songs,
        practiceLogs = logs,
        existingTasks = emptyList(),
        settings = settings,
        today = today,
        schedulingStates = schedulingStates,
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
}
