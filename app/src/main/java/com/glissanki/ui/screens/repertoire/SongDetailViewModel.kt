package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Song
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Song Detail screen.
 *
 * Owns the three reactive streams for the song being viewed ([song], [practiceLogs],
 * [masteryHistory]) and handles the lifecycle actions (NMFP toggle, retire, restore, delete).
 *
 * Difficulty and mastery-level edits go through [SongEditViewModel] via the Edit button
 * on the detail screen. All writes here are fire-and-forget; the Flows re-emit reactively.
 */
class SongDetailViewModel(
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val songId: String,
) : ViewModel() {

    /** All active songs — used to populate the song dropdown in the log-edit dialog. */
    val activeSongs: StateFlow<List<Song>> = songRepository.observeActiveSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val song: StateFlow<Song?> = songRepository.observeSong(songId).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    val practiceLogs: StateFlow<List<PracticeLog>> = practiceLogRepository
        .observeLogsBySong(songId).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val masteryHistory: StateFlow<List<MasteryHistoryEntry>> = songRepository
        .observeMasteryHistory(songId).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * Saves edits to an existing practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.updatePracticeLog].
     */
    fun editPracticeLog(log: PracticeLog) {
        viewModelScope.launch { practiceLogRepository.updatePracticeLog(log) }
    }

    /**
     * Permanently deletes a practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.deletePracticeLog].
     */
    fun deletePracticeLog(id: String) {
        viewModelScope.launch { practiceLogRepository.deletePracticeLog(id) }
    }

    fun toggleNeedsMoreFrequentPractice() {
        val current = song.value ?: return
        viewModelScope.launch {
            songRepository.updateSong(
                current.copy(needsMoreFrequentPractice = !current.needsMoreFrequentPractice)
            )
        }
    }

    fun retire() { viewModelScope.launch { songRepository.retireSong(songId) } }

    fun restore() { viewModelScope.launch { songRepository.restoreSong(songId) } }

    fun delete() { viewModelScope.launch { songRepository.deleteSong(songId) } }

    companion object {
        private const val ARG_SONG_ID = "songId"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                SongDetailViewModel(
                    songRepository = app.container.songRepository,
                    practiceLogRepository = app.container.practiceLogRepository,
                    songId = requireNotNull(createSavedStateHandle()[ARG_SONG_ID]) {
                        "SongDetailViewModel requires a non-null songId"
                    },
                )
            }
        }
    }
}
