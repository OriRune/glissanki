package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongSchedulingState

/**
 * Pure FSRS-lite stability update rules (M33 — algorithm report Phase 3 sketch).
 *
 * [SongSchedulingState.stabilityDays] replaces the fixed per-mastery-level target interval as the
 * denominator [AdaptivePracticeScheduler] divides `daysSinceLastPractice` by: it grows on
 * well-rated sessions and shrinks on HARD ratings, so intervals actually adapt to performance
 * instead of only ever depending on the user-set mastery level.
 *
 * Design constraints (matching [BasicPracticeScheduler]): pure domain logic, no Android/Room/
 * Compose imports, no wall-clock calls, fully deterministic.
 */
object StabilityUpdate {
    private const val HARD_DECAY_FACTOR = 0.70
    private const val NORMAL_GROWTH_FACTOR = 1.05
    private const val EASY_GROWTH_FACTOR = 1.15
    private const val EASY_GROWTH_CAP_DAYS = 14.0
    private const val MIN_STABILITY_DAYS = 1.0
    private const val DIFFICULTY_PIVOT = 3
    private const val DIFFICULTY_GROWTH_PENALTY_STEP = 0.05

    /**
     * Seed stability for a song at [masteryLevel], matching
     * [BasicPracticeScheduler]'s `targetIntervalForLevel` table exactly — the adaptive engine
     * starts from the same baseline the fixed-interval engine would have used, and only diverges
     * from there as real sessions are logged.
     */
    fun initialStability(masteryLevel: MasteryLevel): Double = when (masteryLevel.level) {
        1 -> 1.0
        2 -> 1.0
        3 -> 2.0
        4 -> 3.0
        5 -> 5.0
        6 -> 8.0
        7 -> 12.0
        else -> 1.0 // defensive; MasteryLevel is constrained to 1..7
    }

    /**
     * Applies one session's rating to [previous] stability, returning the new value.
     *
     * - HARD: `max(1.0, previous * 0.70)` — a lapse meaningfully shortens the next interval.
     * - NORMAL: grows by 5%, tempered by [difficulty] and capped at the current mastery level's
     *   [initialStability] (a song can't drift arbitrarily far from what its mastery level says
     *   it should be via NORMAL ratings alone — only EASY, capped at [EASY_GROWTH_CAP_DAYS], is
     *   allowed to grow a song past its level's baseline).
     * - EASY: grows by 15%, tempered by [difficulty], capped at [EASY_GROWTH_CAP_DAYS] (14 days).
     *
     * [difficulty] slows growth for harder songs via `difficultyGrowthPenalty = 1 - ((difficulty
     * .coerceIn(1,5) - 3) * 0.05)` (report Phase 3) — applied only to growth, not to the HARD
     * decay, since decay isn't a "growth rate" to temper.
     */
    fun updateStability(
        previous: Double,
        rating: SessionRating,
        difficulty: Int,
        masteryLevel: MasteryLevel,
    ): Double {
        val growthPenalty = 1.0 - ((difficulty.coerceIn(1, 5) - DIFFICULTY_PIVOT) * DIFFICULTY_GROWTH_PENALTY_STEP)
        return when (rating) {
            SessionRating.HARD ->
                (previous * HARD_DECAY_FACTOR).coerceAtLeast(MIN_STABILITY_DAYS)
            SessionRating.NORMAL -> {
                val grown = previous * (1.0 + (NORMAL_GROWTH_FACTOR - 1.0) * growthPenalty)
                grown.coerceAtMost(initialStability(masteryLevel))
            }
            SessionRating.EASY -> {
                val grown = previous * (1.0 + (EASY_GROWTH_FACTOR - 1.0) * growthPenalty)
                grown.coerceAtMost(EASY_GROWTH_CAP_DAYS)
            }
        }
    }

    /** A freshly-seeded state for [song], as if it had never been practiced. */
    fun initial(song: Song): SongSchedulingState = SongSchedulingState(
        songId = song.id,
        stabilityDays = initialStability(song.masteryLevel),
        hardRatingStreak = 0,
        easyRatingStreak = 0,
        lastUpdatedDate = null,
    )

    /** Advances [state] by one logged session, updating stability and the streak counters. */
    fun apply(
        state: SongSchedulingState,
        rating: SessionRating,
        difficulty: Int,
        masteryLevel: MasteryLevel,
        practiceDate: java.time.LocalDate,
    ): SongSchedulingState = state.copy(
        stabilityDays = updateStability(state.stabilityDays, rating, difficulty, masteryLevel),
        hardRatingStreak = if (rating == SessionRating.HARD) state.hardRatingStreak + 1 else 0,
        easyRatingStreak = if (rating == SessionRating.EASY) state.easyRatingStreak + 1 else 0,
        lastUpdatedDate = practiceDate,
    )

    /**
     * Deterministic replay of [song]'s full chronological log history, producing its current
     * [SongSchedulingState] from scratch. Used both by the `MIGRATION_6_7` backfill (seeding the
     * new table for existing repertoires) and by backup import when an older backup (v1/v2, or a
     * v3 backup missing a specific song's state) has no serialized state to restore directly.
     *
     * Ordering is by ([PracticeLog.practiceDate], [PracticeLog.completedAt]) so same-day sessions
     * replay in the order they actually happened, matching [BasicPracticeScheduler]'s own
     * same-day "most recent session wins" convention for anything order-sensitive.
     */
    fun replay(song: Song, logs: List<PracticeLog>): SongSchedulingState {
        val songLogs = logs
            .filter { it.songId == song.id }
            .sortedWith(compareBy({ it.practiceDate }, { it.completedAt }))
        var state = initial(song)
        for (log in songLogs) {
            state = apply(state, log.rating, song.difficulty, song.masteryLevel, log.practiceDate)
        }
        return state
    }
}
