package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.Song
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * ViewModel for the Repertoire screen.
 *
 * Exposes two song lists (active + retired) as [StateFlow]s. All writes (add, edit,
 * retire, restore, delete) live in [SongEditViewModel] — this VM is read-only.
 */
class RepertoireViewModel(private val repo: SongRepository) : ViewModel() {

    /**
     * Active songs, sorted alphabetically by title. Starts empty while the first
     * Room emission is in flight, then updates reactively on any change.
     */
    val activeSongs: StateFlow<List<Song>> = repo.observeActiveSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /**
     * Retired songs, sorted alphabetically by title. Same lifecycle as [activeSongs].
     */
    val retiredSongs: StateFlow<List<Song>> = repo.observeRetiredSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                RepertoireViewModel(app.container.songRepository)
            }
        }
    }
}
