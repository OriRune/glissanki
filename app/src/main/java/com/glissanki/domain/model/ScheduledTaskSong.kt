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
    /**
     * The [com.glissanki.domain.model.Section] this slot named (M37b), or null for a whole-song
     * slot. During acquisition a song can have more than one [ScheduledTaskSong] row sharing the
     * same [songId] within a single task — one per named section — each with its own
     * [allocatedMinutes] share of the song's total slot.
     */
    val sectionId: String? = null,
)
