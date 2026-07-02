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
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.components.EditLogForm
import kotlinx.coroutines.flow.Flow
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

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<String> get() = snackbar.events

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

    // ─────────────────────────────────────────────────────────────────────────
    // Edit-log dialog state (report §4.1) — see [EditLogForm]
    // ─────────────────────────────────────────────────────────────────────────

    val editLogForm = EditLogForm()

    fun requestEditLog(log: PracticeLog) {
        editLogForm.open(log)
    }

    /** Saves the log currently open in [editLogForm], then closes it. */
    fun confirmEditLog() {
        val log = editLogForm.toLog() ?: return
        editPracticeLog(log)
        editLogForm.dismiss()
    }

    /** Deletes the log currently open in [editLogForm], then closes it. */
    fun confirmDeleteLog() {
        val id = editLogForm.state.value?.log?.id ?: return
        deletePracticeLog(id)
        editLogForm.dismiss()
    }

    /** Closes [editLogForm] without saving. */
    fun dismissEditLog() {
        editLogForm.dismiss()
    }

    /**
     * Saves edits to an existing practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.updatePracticeLog].
     */
    fun editPracticeLog(log: PracticeLog) {
        viewModelScope.launch {
            try {
                practiceLogRepository.updatePracticeLog(log)
            } catch (e: Exception) {
                snackbar.tryEmit("Couldn't save log changes")
            }
        }
    }

    /**
     * Permanently deletes a practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.deletePracticeLog].
     */
    fun deletePracticeLog(id: String) {
        viewModelScope.launch {
            try {
                practiceLogRepository.deletePracticeLog(id)
            } catch (e: Exception) {
                snackbar.tryEmit("Couldn't delete log")
            }
        }
    }

    fun toggleNeedsMoreFrequentPractice() {
        val current = song.value ?: return
        viewModelScope.launch {
            try {
                songRepository.updateSong(
                    current.copy(needsMoreFrequentPractice = !current.needsMoreFrequentPractice)
                )
            } catch (e: Exception) {
                snackbar.tryEmit("Couldn't update song")
            }
        }
    }

    /**
     * [onSuccess] fires only after the repository call actually succeeds — the screen calls
     * back to navigate away (report §4.2: navigating unconditionally, before the async result
     * was known, unmounted the screen's snackbar collector before a failure could ever show).
     */
    fun retire(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try { songRepository.retireSong(songId); onSuccess() }
            catch (e: Exception) { snackbar.tryEmit("Couldn't retire song") }
        }
    }

    fun restore(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try { songRepository.restoreSong(songId); onSuccess() }
            catch (e: Exception) { snackbar.tryEmit("Couldn't restore song") }
        }
    }

    fun delete(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try { songRepository.deleteSong(songId); onSuccess() }
            catch (e: Exception) { snackbar.tryEmit("Couldn't delete song") }
        }
    }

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
