package com.glissanki.ui.screens.setlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.domain.model.Setlist
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.util.glissankiViewModelFactoryWithSavedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Setlists list screen (M35d).
 *
 * The "new setlist" name draft (report §4.1 / `CLAUDE.md` state-preservation rules) is held here,
 * backed by [savedStateHandle], so it survives rotation and process death — matching
 * [com.glissanki.ui.screens.repertoire.SongEditViewModel]'s draft-field pattern. Dialog visibility
 * itself lives in the screen's `rememberSaveable`, since it holds no meaningful draft of its own.
 */
class SetlistListViewModel(
    private val repo: SetlistRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

    /** Null while loading, then the current list of setlists (possibly empty). */
    val setlists: StateFlow<List<Setlist>?> = repo.observeSetlists().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /** Draft name for the "new setlist" dialog. */
    val newSetlistName: StateFlow<String> = savedStateHandle.getStateFlow(KEY_NEW_NAME, "")

    fun setNewSetlistName(value: String) {
        savedStateHandle[KEY_NEW_NAME] = value
    }

    /**
     * Creates a setlist from the current [newSetlistName] draft, then clears the draft.
     * [onSuccess] is invoked with the new setlist's id only after the write succeeds — the
     * screen uses it to navigate straight to the new (empty) setlist's detail screen.
     */
    fun createSetlist(onSuccess: (String) -> Unit = {}) {
        val name = newSetlistName.value.trim()
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                val id = repo.createSetlist(name)
                savedStateHandle[KEY_NEW_NAME] = ""
                onSuccess(id)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    fun deleteSetlist(id: String) {
        viewModelScope.launch {
            try {
                repo.deleteSetlist(id)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_delete_setlist)
            }
        }
    }

    companion object {
        private const val KEY_NEW_NAME = "draft_new_setlist_name"

        val Factory: ViewModelProvider.Factory = glissankiViewModelFactoryWithSavedState { app, handle ->
            SetlistListViewModel(
                repo = app.container.setlistRepository,
                savedStateHandle = handle,
            )
        }
    }
}
