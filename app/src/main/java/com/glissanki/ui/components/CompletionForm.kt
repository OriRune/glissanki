package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Rotation- and process-death-safe state holder for [CompletionDialog], shared by the Today and
 * Timer flows (report §1.2, §4.1).
 *
 * [open] seeds each song slot from the *real* song data and — this is the §1.2 fix — refuses to
 * open unless every song in [ScheduledTask.songs] is present in the given `songsById` map, so a
 * dialog can never fall back to [MasteryLevel.NEW_UNFAMILIAR] for a song whose mastery hasn't
 * loaded yet. [state] lives here rather than in `remember {}`, so it survives configuration
 * changes and process-death restore.
 */
class CompletionForm {

    data class Slot(
        val songId: String,
        val title: String,
        val rating: SessionRating = SessionRating.NORMAL,
        val notes: String = "",
        val mastery: MasteryLevel,
        val needsMoreFrequentPractice: Boolean,
    )

    data class CompletionFormState(
        val task: ScheduledTask,
        val slots: List<Slot>,
    )

    private val _state = MutableStateFlow<CompletionFormState?>(null)

    /** Current form state, or null when the dialog is closed. */
    val state: StateFlow<CompletionFormState?> = _state.asStateFlow()

    /**
     * Opens the form for [task], seeding each slot from [songsById]. Returns false (and leaves
     * [state] unchanged) if any of [task]'s songs is missing from [songsById] — the caller
     * should keep the dialog closed and retry once song data has loaded.
     */
    fun open(task: ScheduledTask, songsById: Map<String, Song>): Boolean {
        if (task.songs.any { songsById[it.songId] == null }) return false
        _state.value = CompletionFormState(
            task = task,
            slots = task.songs.map { slot ->
                val song = songsById.getValue(slot.songId)
                Slot(
                    songId = slot.songId,
                    title = song.title,
                    mastery = song.masteryLevel,
                    needsMoreFrequentPractice = song.needsMoreFrequentPractice,
                )
            },
        )
        return true
    }

    fun setRating(songId: String, rating: SessionRating) =
        updateSlot(songId) { it.copy(rating = rating) }

    fun setNotes(songId: String, notes: String) =
        updateSlot(songId) { it.copy(notes = notes) }

    fun setMastery(songId: String, mastery: MasteryLevel) =
        updateSlot(songId) { it.copy(mastery = mastery) }

    fun setNeedsMoreFrequentPractice(songId: String, value: Boolean) =
        updateSlot(songId) { it.copy(needsMoreFrequentPractice = value) }

    /** Converts the current slots to the payload [com.glissanki.domain.usecase.CompletePracticeSessionUseCase] expects. */
    fun toInputs(): List<SongCompletionInput> =
        _state.value?.slots.orEmpty().map { slot ->
            SongCompletionInput(
                songId = slot.songId,
                rating = slot.rating,
                notes = slot.notes,
                masteryLevelAfter = slot.mastery,
                needsMoreFrequentPractice = slot.needsMoreFrequentPractice,
            )
        }

    /** The task currently open, or null if the form is closed. */
    fun currentTask(): ScheduledTask? = _state.value?.task

    fun dismiss() {
        _state.value = null
    }

    private inline fun updateSlot(songId: String, transform: (Slot) -> Slot) {
        _state.update { current ->
            current?.copy(slots = current.slots.map { if (it.songId == songId) transform(it) else it })
        }
    }
}
