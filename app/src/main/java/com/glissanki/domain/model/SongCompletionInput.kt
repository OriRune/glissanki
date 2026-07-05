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
    /**
     * Caller-supplied id for the [PracticeLog] this input will create, or null to let
     * [com.glissanki.domain.repository.PracticeLogRepository.createPracticeLog] generate one (the
     * default). [com.glissanki.ui.components.CompletionForm.Slot] pre-generates one at
     * dialog-open time (M40 Step 7) so a recording captured *during* completion — before the log
     * itself exists — can be written straight to its final `recordings/<id>.m4a` path.
     */
    val id: String? = null,
    /** Whether an audio recording was captured for this session (M40 Step 7). See
     * [com.glissanki.domain.model.PracticeLog.hasRecording]. */
    val hasRecording: Boolean = false,
)
