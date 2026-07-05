package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Rotation-safe state holder for [EditLogDialog], shared by the Today and Song Detail flows
 * (report §4.1) — including the nested delete-confirmation, which previously lived in its own
 * `remember` and was lost on rotation along with everything else.
 *
 * [songId] may be reassigned to null ("log time only") or from null to a real song, mirroring
 * [UnscheduledLogForm]'s song-optional model (report §4.3 item 7).
 */
class EditLogForm {

    data class EditLogFormState(
        /** The original log, for its id/date/duration/masteryLevelBefore (read-only in the UI). */
        val log: PracticeLog,
        val songId: String?,
        val rating: SessionRating,
        val mastery: MasteryLevel,
        val notes: String,
        val songDropdownExpanded: Boolean = false,
        val showDeleteConfirm: Boolean = false,
        /** True while a recording is actively being captured for this log (M40 Step 7). Transient. */
        val isRecording: Boolean = false,
        /** True if a recording actually exists for this log's id (M40 Step 7) — seeded at [open]
         * time from an actual file-existence check, NOT blindly copied from
         * [com.glissanki.domain.model.PracticeLog.hasRecording] (playback-safety: the flag can
         * outlive its file, e.g. after a merge-mode backup import). */
        val hasRecording: Boolean = false,
        /** True while this log's recording is being previewed (M40 Step 7). Transient. */
        val isPlaying: Boolean = false,
    )

    private val _state = MutableStateFlow<EditLogFormState?>(null)

    /** Current form state, or null when the dialog is closed. */
    val state: StateFlow<EditLogFormState?> = _state.asStateFlow()

    /**
     * @param hasRecording Whether a recording file actually exists for [log].id — defaults to
     *   [log]'s stored flag for callers/tests that don't override it, but the real caller
     *   ([com.glissanki.ui.screens.today.TodayViewModel.requestEditLog] and its Song Detail
     *   counterpart) passes the result of an actual file-existence check instead (M40 Step 7,
     *   playback-safety point of the locked decision).
     */
    fun open(log: PracticeLog, hasRecording: Boolean = log.hasRecording) {
        _state.value = EditLogFormState(
            log = log,
            songId = log.songId,
            rating = log.rating,
            mastery = log.masteryLevelAfter,
            notes = log.notes,
            hasRecording = hasRecording,
        )
    }

    fun selectSong(songId: String?) = update { it.copy(songId = songId, songDropdownExpanded = false) }
    fun setSongDropdownExpanded(expanded: Boolean) = update { it.copy(songDropdownExpanded = expanded) }
    fun setRating(rating: SessionRating) = update { it.copy(rating = rating) }
    fun setMastery(mastery: MasteryLevel) = update { it.copy(mastery = mastery) }
    fun setNotes(notes: String) = update { it.copy(notes = notes) }
    fun requestDelete() = update { it.copy(showDeleteConfirm = true) }
    fun cancelDelete() = update { it.copy(showDeleteConfirm = false) }

    /** Marks whether this log's recording is actively being captured (M40 Step 7). */
    fun setIsRecording(value: Boolean) = update { it.copy(isRecording = value) }

    /** Marks whether a recording actually exists for this log (M40 Step 7). */
    fun setHasRecording(value: Boolean) = update { it.copy(hasRecording = value) }

    /** Marks whether this log's recording is being previewed (M40 Step 7). */
    fun setIsPlaying(value: Boolean) = update { it.copy(isPlaying = value) }

    /** The edited log to persist, or null if the form is closed. */
    fun toLog(): PracticeLog? = _state.value?.let { s ->
        s.log.copy(
            songId = s.songId,
            rating = s.rating,
            masteryLevelAfter = s.mastery,
            notes = s.notes,
            hasRecording = s.hasRecording,
        )
    }

    fun dismiss() {
        _state.value = null
    }

    private inline fun update(transform: (EditLogFormState) -> EditLogFormState) {
        _state.update { current -> current?.let(transform) }
    }
}
