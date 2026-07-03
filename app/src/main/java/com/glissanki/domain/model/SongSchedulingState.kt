package com.glissanki.domain.model

import java.time.LocalDate

/**
 * Per-song adaptive-scheduling state (M33, FSRS-lite — algorithm report Phase 3).
 *
 * [stabilityDays] is the current effective interval driver: it grows on well-rated sessions and
 * shrinks on HARD ratings, replacing the fixed per-mastery-level [targetIntervalForLevel]-only
 * cadence used by [com.glissanki.domain.scheduler.BasicPracticeScheduler]. [hardRatingStreak] and
 * [easyRatingStreak] are consecutive-rating counters (reset by any other rating) kept for future
 * lapse-handling refinements and Developer Mode inspection; they do not currently feed the score
 * formula themselves. [lastUpdatedDate] is null only for a state that has never been updated by
 * an actual practice session (i.e. still at its seeded initial value).
 *
 * Produced and updated by [com.glissanki.domain.scheduler.StabilityUpdate]; persisted via
 * `SongSchedulingStateEntity`/`SongSchedulingStateDao`.
 */
data class SongSchedulingState(
    val songId: String,
    val stabilityDays: Double,
    val hardRatingStreak: Int,
    val easyRatingStreak: Int,
    val lastUpdatedDate: LocalDate?,
)
