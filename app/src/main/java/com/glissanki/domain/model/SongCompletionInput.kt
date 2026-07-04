package com.glissanki.domain.model

/**
 * Per-song completion feedback collected by the CompletionDialog and forwarded to
 * [com.glissanki.domain.usecase.CompletePracticeSessionUseCase.completeScheduled].
 *
 * Each [ScheduledTaskSong] in a grouped task gets its own instance so that rating, notes,
 * mastery update, and NMFP are tracked independently.
 */
data class SongCompletionInput(
    val songId: String,
    val rating: SessionRating,
    val notes: String,
    /** User-selected mastery level; defaults to the song's current level (i.e. "unchanged"). */
    val masteryLevelAfter: MasteryLevel,
    val needsMoreFrequentPractice: Boolean,
    /** The section this input targets (M37c), or null for a whole-song slot. */
    val sectionId: String? = null,
    /** User-recorded tempo achieved during this session, in BPM (M38). Null means "not recorded".
     * See [com.glissanki.domain.model.PracticeLog.achievedTempoBpm]. */
    val achievedTempoBpm: Int? = null,
)
