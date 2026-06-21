package com.glissanki.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * Domain model for a completed practice session.
 *
 * [practiceDate] is the local calendar date of the session (ISO-8601).
 * [rating] and mastery levels use typed domain enums.
 */
data class PracticeLog(
    val id: String,
    val songId: String,
    val startedAt: Instant,
    val completedAt: Instant,
    val practiceDate: LocalDate,
    val durationMinutes: Int,
    val rating: SessionRating,
    val notes: String,
    val masteryLevelBefore: MasteryLevel,
    val masteryLevelAfter: MasteryLevel,
    /** True if the session fulfilled a scheduled task. */
    val wasScheduled: Boolean,
    /** Non-null when the session was linked to a [ScheduledTask]. */
    val scheduledTaskId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)
