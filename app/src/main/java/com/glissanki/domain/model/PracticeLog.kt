package com.glissanki.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * Domain model for a completed practice session.
 *
 * [practiceDate] is the local calendar date of the session (ISO-8601).
 * [rating] and mastery levels use typed domain enums.
 *
 * [songId] is null for a song-less "log time only" session (e.g. a standalone timer completed
 * with no active songs in the repertoire) — such logs never affect a song's mastery level.
 */
data class PracticeLog(
    val id: String,
    val songId: String?,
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
    val sectionId: String? = null,
    /**
     * User-recorded tempo achieved during this session, in BPM (M38). Null means "not recorded" —
     * mirrors [com.glissanki.domain.model.Song.targetTempoBpm]'s "null = unset, no backfill" pattern.
     */
    val achievedTempoBpm: Int? = null,
    /**
     * Whether an audio recording was captured for this session (M40 Step 7). The backing file
     * lives at `recordings/${id}.m4a` in app-internal storage, named deterministically from [id]
     * — see [com.glissanki.data.db.entities.PracticeLogEntity.hasRecording]'s KDoc. Callers must
     * always verify the file actually exists before offering playback (this flag can outlive its
     * file, e.g. after a merge-mode backup import that carries the flag but not the audio bytes).
     */
    val hasRecording: Boolean = false,
)
