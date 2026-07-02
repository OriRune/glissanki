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
    )

    private val _state = MutableStateFlow<EditLogFormState?>(null)

    /** Current form state, or null when the dialog is closed. */
    val state: StateFlow<EditLogFormState?> = _state.asStateFlow()

    fun open(log: PracticeLog) {
        _state.value = EditLogFormState(
            log = log,
            songId = log.songId,
            rating = log.rating,
            mastery = log.masteryLevelAfter,
            notes = log.notes,
        )
    }

    fun selectSong(songId: String?) = update { it.copy(songId = songId, songDropdownExpanded = false) }
    fun setSongDropdownExpanded(expanded: Boolean) = update { it.copy(songDropdownExpanded = expanded) }
    fun setRating(rating: SessionRating) = update { it.copy(rating = rating) }
    fun setMastery(mastery: MasteryLevel) = update { it.copy(mastery = mastery) }
    fun setNotes(notes: String) = update { it.copy(notes = notes) }
    fun requestDelete() = update { it.copy(showDeleteConfirm = true) }
    fun cancelDelete() = update { it.copy(showDeleteConfirm = false) }

    /** The edited log to persist, or null if the form is closed. */
    fun toLog(): PracticeLog? = _state.value?.let { s ->
        s.log.copy(songId = s.songId, rating = s.rating, masteryLevelAfter = s.mastery, notes = s.notes)
    }

    fun dismiss() {
        _state.value = null
    }

    private inline fun update(transform: (EditLogFormState) -> EditLogFormState) {
        _state.update { current -> current?.let(transform) }
    }
}
