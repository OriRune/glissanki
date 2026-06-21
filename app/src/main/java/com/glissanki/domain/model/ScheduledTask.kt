package com.glissanki.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * Domain model for a practice task scheduled on a specific date.
 *
 * This is an aggregate: [songs] contains the ordered [ScheduledTaskSong] entries
 * that belong to the task, loaded alongside the task row by the repository.
 */
data class ScheduledTask(
    val id: String,
    val scheduledDate: LocalDate,
    val status: ScheduledTaskStatus,
    /** True if the task is a lightweight optional review (lighter workload). */
    val isOptionalReview: Boolean,
    /** True if multiple songs are grouped into a single session. */
    val isGrouped: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Ordered list of song slots for this task (by [ScheduledTaskSong.displayOrder]). */
    val songs: List<ScheduledTaskSong>,
)
