package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Add/Edit Song screen (five metadata fields).
 *
 * Constructed with an optional [songId]:
 * - null → **Add mode**: [isEdit] is false; [song] always emits null.
 * - non-null → **Edit mode**: [isEdit] is true; [song] observes the song reactively.
 *
 * Draft state is held in [SongEditScreen] as local Compose state and seeded once the song
 * loads. This VM only persists data when the user taps Save. Lifecycle actions
 * (Retire/Restore/Delete) live in [SongDetailViewModel].
 */
class SongEditViewModel(
    private val repo: SongRepository,
    private val songId: String?,
) : ViewModel() {

    /** True when editing an existing song; false when adding a new one. */
    val isEdit: Boolean = songId != null

    /**
     * The song being edited, or null in Add mode or before the first Room emission.
     * Only meaningful when [isEdit] is true.
     */
    val song: StateFlow<Song?> = if (songId != null) {
        repo.observeSong(songId).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )
    } else {
        MutableStateFlow(null)
    }

    /**
     * Persists the form data.
     * - Add mode: creates a new song via [SongRepository.createSong].
     * - Edit mode: copies the current song with updated fields and calls [SongRepository.updateSong].
     *   The repo auto-records a mastery-history entry if [masteryLevel] changed.
     */
    fun save(
        title: String,
        composerArtist: String,
        instrument: String,
        difficulty: Int,
        masteryLevel: MasteryLevel,
    ) {
        viewModelScope.launch {
            if (!isEdit) {
                repo.createSong(
                    title = title,
                    composerArtist = composerArtist,
                    instrument = instrument,
                    difficulty = difficulty,
                    masteryLevel = masteryLevel,
                )
            } else {
                val current = song.value ?: return@launch
                repo.updateSong(
                    current.copy(
                        title = title,
                        composerArtist = composerArtist,
                        instrument = instrument,
                        difficulty = difficulty,
                        masteryLevel = masteryLevel,
                    )
                )
            }
        }
    }

    companion object {
        /** Must match [com.glissanki.ui.navigation.Destinations.SONG_EDIT_ARG]. */
        private const val ARG_SONG_ID = "songId"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                SongEditViewModel(
                    repo = app.container.songRepository,
                    songId = createSavedStateHandle()[ARG_SONG_ID],
                )
            }
        }
    }
}
