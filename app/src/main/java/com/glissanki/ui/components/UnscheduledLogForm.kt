package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Rotation- and process-death-safe state holder for [UnscheduledLogDialog], shared by the Today
 * and Timer flows (report §4.1).
 *
 * [selectedSongId] null means "log time only" — a song-less session (report §4.3 item 7: a
 * standalone timer that completes with zero active songs is no longer a discard-only dead end).
 * [open] defaults to the first song in [Song] list when one exists, or "log time only" when the
 * list is empty, so the dialog is always immediately usable.
 */
class UnscheduledLogForm {

    data class UnscheduledLogFormState(
        val songs: List<Song>,
        val selectedSongId: String?,
        val durationMinutes: Int,
        val rating: SessionRating = SessionRating.NORMAL,
        val notes: String = "",
        val mastery: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        val needsMoreFrequentPractice: Boolean = false,
        val dropdownExpanded: Boolean = false,
        /** User-recorded tempo achieved during this session, in BPM (M38 parity with
         * [CompletionForm.Slot.achievedTempoBpm]). Null means "not recorded" — always resets to
         * null on [open]/[selectSong] since it's per-session, not carried over from the song. */
        val achievedTempoBpm: Int? = null,
    ) {
        val selectedSong: Song? get() = songs.firstOrNull { it.id == selectedSongId }
    }

    private val _state = MutableStateFlow<UnscheduledLogFormState?>(null)

    /** Current form state, or null when the dialog is closed. */
    val state: StateFlow<UnscheduledLogFormState?> = _state.asStateFlow()

    /**
     * Opens the form. When [initialSongId] matches a song in [songs] that song is pre-selected;
     * otherwise defaults to the first song, or "log time only" if [songs] is empty.
     */
    fun open(songs: List<Song>, defaultDurationMinutes: Int, initialSongId: String? = null) {
        val initial = if (initialSongId != null) {
            songs.firstOrNull { it.id == initialSongId } ?: songs.firstOrNull()
        } else {
            songs.firstOrNull()
        }
        _state.value = UnscheduledLogFormState(
            songs = songs,
            selectedSongId = initial?.id,
            durationMinutes = defaultDurationMinutes,
            mastery = initial?.masteryLevel ?: MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = initial?.needsMoreFrequentPractice ?: false,
        )
    }

    /**
     * Selects [songId] (null = "log time only"), reseeding mastery/NMFP from the new song and
     * resetting [UnscheduledLogFormState.achievedTempoBpm] to null — an achieved tempo recorded
     * against the previously selected song has no meaning once the song changes.
     */
    fun selectSong(songId: String?) = update { current ->
        val song = current.songs.firstOrNull { it.id == songId }
        current.copy(
            selectedSongId = songId,
            mastery = song?.masteryLevel ?: MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = song?.needsMoreFrequentPractice ?: false,
            dropdownExpanded = false,
            achievedTempoBpm = null,
        )
    }

    fun setDropdownExpanded(expanded: Boolean) = update { it.copy(dropdownExpanded = expanded) }
    fun setDuration(minutes: Int) = update { it.copy(durationMinutes = minutes) }
    fun setRating(rating: SessionRating) = update { it.copy(rating = rating) }
    fun setNotes(notes: String) = update { it.copy(notes = notes) }
    fun setMastery(mastery: MasteryLevel) = update { it.copy(mastery = mastery) }
    fun setNeedsMoreFrequentPractice(value: Boolean) =
        update { it.copy(needsMoreFrequentPractice = value) }

    /**
     * Sets the achieved tempo (BPM) for this session, or null to clear it (M38 parity with
     * [CompletionForm.setAchievedTempoBpm]). Mirrors [setNotes]'s shape exactly.
     */
    fun setAchievedTempoBpm(value: Int?) = update { it.copy(achievedTempoBpm = value) }

    fun dismiss() {
        _state.value = null
    }

    private inline fun update(transform: (UnscheduledLogFormState) -> UnscheduledLogFormState) {
        _state.update { current -> current?.let(transform) }
    }
}
