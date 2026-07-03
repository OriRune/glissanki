package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [StabilityUpdate] — the FSRS-lite stability rules underpinning
 * [AdaptivePracticeScheduler] (M33).
 */
class StabilityUpdateTest {

    private fun song(
        id: String = "s1",
        difficulty: Int = 3,
        masteryLevel: MasteryLevel = MasteryLevel.FROM_MEMORY,
        dateAdded: LocalDate = LocalDate.of(2026, 1, 1),
    ) = Song(
        id = id,
        title = "Test Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = difficulty,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
        dateAdded = dateAdded,
    )

    private fun log(
        id: String,
        songId: String = "s1",
        practiceDate: LocalDate,
        rating: SessionRating,
        completedAt: Instant = Instant.EPOCH,
    ) = PracticeLog(
        id = id,
        songId = songId,
        startedAt = completedAt,
        completedAt = completedAt,
        practiceDate = practiceDate,
        durationMinutes = 25,
        rating = rating,
        notes = "",
        masteryLevelBefore = MasteryLevel.FROM_MEMORY,
        masteryLevelAfter = MasteryLevel.FROM_MEMORY,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = completedAt,
        updatedAt = completedAt,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Initial stability matches BasicPracticeScheduler's targetIntervalForLevel table
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `initialStability matches the per-level baseline table`() {
        assertEquals(1.0, StabilityUpdate.initialStability(MasteryLevel.NEW_UNFAMILIAR), 0.001)
        assertEquals(1.0, StabilityUpdate.initialStability(MasteryLevel.LEARNING_SECTIONS), 0.001)
        assertEquals(2.0, StabilityUpdate.initialStability(MasteryLevel.SLOW_WITH_REFERENCE), 0.001)
        assertEquals(3.0, StabilityUpdate.initialStability(MasteryLevel.AT_TEMPO_WITH_REFERENCE), 0.001)
        assertEquals(5.0, StabilityUpdate.initialStability(MasteryLevel.FROM_MEMORY), 0.001)
        assertEquals(8.0, StabilityUpdate.initialStability(MasteryLevel.PERFORMANCE_READY), 0.001)
        assertEquals(12.0, StabilityUpdate.initialStability(MasteryLevel.MAINTENANCE_ONLY), 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // HARD decay
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `HARD rating shrinks stability by 30 percent`() {
        val result = StabilityUpdate.updateStability(
            previous = 10.0, rating = SessionRating.HARD, difficulty = 3, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertEquals(7.0, result, 0.001)
    }

    @Test
    fun `HARD rating never shrinks stability below the 1_0-day floor`() {
        val result = StabilityUpdate.updateStability(
            previous = 1.0, rating = SessionRating.HARD, difficulty = 3, masteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        )
        assertEquals(1.0, result, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // NORMAL growth — capped at the mastery level's baseline
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `NORMAL rating grows stability by 5 percent when under the level cap`() {
        val result = StabilityUpdate.updateStability(
            previous = 8.0, rating = SessionRating.NORMAL, difficulty = 3, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertEquals(8.4, result, 0.001)
    }

    @Test
    fun `NORMAL rating growth is capped at the current mastery level's baseline`() {
        val result = StabilityUpdate.updateStability(
            previous = 12.0, rating = SessionRating.NORMAL, difficulty = 3, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertEquals(12.0, result, 0.001) // 12 * 1.05 = 12.6, capped at level-7 baseline of 12.0
    }

    // ─────────────────────────────────────────────────────────────────────────
    // EASY growth — capped at 14 days regardless of level
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `EASY rating grows stability by 15 percent when under the 14-day cap`() {
        val result = StabilityUpdate.updateStability(
            previous = 5.0, rating = SessionRating.EASY, difficulty = 3, masteryLevel = MasteryLevel.FROM_MEMORY,
        )
        assertEquals(5.75, result, 0.001)
    }

    @Test
    fun `EASY rating growth is capped at 14 days`() {
        val result = StabilityUpdate.updateStability(
            previous = 13.0, rating = SessionRating.EASY, difficulty = 3, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertEquals(14.0, result, 0.001) // 13 * 1.15 = 14.95, capped at 14.0
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Difficulty growth penalty
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `harder songs grow stability more slowly`() {
        val easySong = StabilityUpdate.updateStability(
            previous = 5.0, rating = SessionRating.NORMAL, difficulty = 1, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        val hardSong = StabilityUpdate.updateStability(
            previous = 5.0, rating = SessionRating.NORMAL, difficulty = 5, masteryLevel = MasteryLevel.MAINTENANCE_ONLY,
        )
        assertTrue("A lower-difficulty song should grow stability faster", easySong > hardSong)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Acceptance: 50x EASY grows well beyond 5 days; one HARD pulls it back in
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `50 consecutive EASY ratings on an L5 song grow its interval well beyond 5 days`() {
        var stability = StabilityUpdate.initialStability(MasteryLevel.FROM_MEMORY) // 5.0
        repeat(50) {
            stability = StabilityUpdate.updateStability(
                previous = stability, rating = SessionRating.EASY, difficulty = 3, masteryLevel = MasteryLevel.FROM_MEMORY,
            )
        }
        assertTrue("Expected stability to grow well beyond the 5-day L5 baseline, was $stability", stability > 10.0)
    }

    @Test
    fun `one HARD rating after a long EASY streak pulls the next review closer`() {
        var stability = StabilityUpdate.initialStability(MasteryLevel.FROM_MEMORY)
        repeat(50) {
            stability = StabilityUpdate.updateStability(
                previous = stability, rating = SessionRating.EASY, difficulty = 3, masteryLevel = MasteryLevel.FROM_MEMORY,
            )
        }
        val beforeHard = stability
        val afterHard = StabilityUpdate.updateStability(
            previous = beforeHard, rating = SessionRating.HARD, difficulty = 3, masteryLevel = MasteryLevel.FROM_MEMORY,
        )
        assertTrue("A HARD rating must shorten the next interval", afterHard < beforeHard)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Replay — deterministic regardless of input order; matches empty-history seed
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `replay of an empty log history returns the initial seeded state`() {
        val s = song(masteryLevel = MasteryLevel.PERFORMANCE_READY)
        val state = StabilityUpdate.replay(s, emptyList())
        assertEquals(8.0, state.stabilityDays, 0.001)
        assertEquals(0, state.hardRatingStreak)
        assertEquals(0, state.easyRatingStreak)
        assertEquals(null, state.lastUpdatedDate)
    }

    @Test
    fun `replay is deterministic regardless of the input log list order`() {
        val s = song(masteryLevel = MasteryLevel.FROM_MEMORY)
        val logs = listOf(
            log(id = "l1", practiceDate = LocalDate.of(2026, 1, 5), rating = SessionRating.EASY),
            log(id = "l2", practiceDate = LocalDate.of(2026, 1, 10), rating = SessionRating.HARD),
            log(id = "l3", practiceDate = LocalDate.of(2026, 1, 15), rating = SessionRating.NORMAL),
        )
        val forward = StabilityUpdate.replay(s, logs)
        val shuffled = StabilityUpdate.replay(s, logs.reversed())
        assertEquals(forward.stabilityDays, shuffled.stabilityDays, 0.0001)
        assertEquals(forward.hardRatingStreak, shuffled.hardRatingStreak)
        assertEquals(forward.easyRatingStreak, shuffled.easyRatingStreak)
        assertEquals(forward.lastUpdatedDate, shuffled.lastUpdatedDate)
        assertEquals(LocalDate.of(2026, 1, 15), forward.lastUpdatedDate)
    }

    @Test
    fun `replay only considers logs for the given song`() {
        val s = song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY)
        val logs = listOf(
            log(id = "l1", songId = "s1", practiceDate = LocalDate.of(2026, 1, 5), rating = SessionRating.EASY),
            log(id = "l2", songId = "other", practiceDate = LocalDate.of(2026, 1, 6), rating = SessionRating.HARD),
        )
        val state = StabilityUpdate.replay(s, logs)
        assertEquals(0, state.hardRatingStreak) // the HARD log belongs to "other", not "s1"
        assertEquals(1, state.easyRatingStreak)
    }

    @Test
    fun `hardRatingStreak and easyRatingStreak reset on any other rating`() {
        val s = song(masteryLevel = MasteryLevel.FROM_MEMORY)
        val logs = listOf(
            log(id = "l1", practiceDate = LocalDate.of(2026, 1, 1), rating = SessionRating.EASY),
            log(id = "l2", practiceDate = LocalDate.of(2026, 1, 2), rating = SessionRating.EASY),
            log(id = "l3", practiceDate = LocalDate.of(2026, 1, 3), rating = SessionRating.NORMAL),
        )
        val state = StabilityUpdate.replay(s, logs)
        assertEquals(0, state.easyRatingStreak) // reset by the trailing NORMAL
        assertEquals(0, state.hardRatingStreak)
    }
}
