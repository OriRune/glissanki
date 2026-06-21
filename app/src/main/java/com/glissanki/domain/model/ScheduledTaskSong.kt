package com.glissanki.domain.model

/**
 * Domain model for a song slot within a [ScheduledTask].
 *
 * Represents the join row between a task and one of its songs, including
 * the time allocation and display ordering within the task.
 */
data class ScheduledTaskSong(
    val taskId: String,
    val songId: String,
    /** Minutes allocated to this song within the parent task. */
    val allocatedMinutes: Int,
    /** Zero-based position within the task's song list. */
    val displayOrder: Int,
)
