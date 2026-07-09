package com.glissanki.ui.screens.setlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.Setlist
import com.glissanki.domain.model.Song
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.util.glissankiViewModelFactoryWithSavedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * ViewModel for the Setlist Detail screen (M35d).
 *
 * Combines [SetlistRepository.observeSetlist] with [SongRepository.observeAllSongs] to resolve
 * song titles into [orderedSongs] — the setlist aggregate itself only stores song ids + order
 * (see [Setlist]'s KDoc), mirroring how other aggregates in this app resolve their song
 * references against the song repository rather than duplicating title data.
 *
 * The rename draft and the "Add songs" picker's pending selection are **user input**, so per
 * `CLAUDE.md`'s state-preservation rules they live here, backed by [savedStateHandle], rather
 * than as local Compose state in the screen. Dialog/sheet *visibility* itself lives in the
 * screen's `rememberSaveable`, since it holds no meaningful draft of its own once dismissed.
 */
class SetlistDetailViewModel(
    private val repo: SetlistRepository,
    private val songRepository: SongRepository,
    private val setlistId: String,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

    /** Null while loading, then the current setlist aggregate — null forever if it's been deleted. */
    val setlist: StateFlow<Setlist?> = repo.observeSetlist(setlistId).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /** All active songs, offered as the "Add songs" picker's candidate list. */
    val activeSongs: StateFlow<List<Song>> = songRepository.observeActiveSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /**
     * The setlist's songs resolved to full [Song] rows, in running order. A song id with no
     * matching row (e.g. deleted from the repertoire entirely — its junction row should already
     * have cascade-deleted, but a race is defended against here too) is silently dropped rather
     * than crashing the list.
     */
    val orderedSongs: StateFlow<List<Song>> =
        combine(setlist, songRepository.observeAllSongs) { current, allSongs ->
            if (current == null) {
                emptyList()
            } else {
                val byId = allSongs.associateBy { it.id }
                current.songs.mapNotNull { byId[it.songId] }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ── Rename draft (SavedStateHandle-backed) ─────────────────────────────────

    val renameDraft: StateFlow<String> = savedStateHandle.getStateFlow(KEY_RENAME_DRAFT, "")

    fun setRenameDraft(value: String) {
        savedStateHandle[KEY_RENAME_DRAFT] = value
    }

    /** Seeds [renameDraft] from the current setlist name — call when opening the rename dialog. */
    fun startRename() {
        setRenameDraft(setlist.value?.name.orEmpty())
    }

    fun confirmRename() {
        val name = renameDraft.value.trim()
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                repo.renameSetlist(setlistId, name)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    // ── "Add songs" picker (SavedStateHandle-backed pending selection) ────────

    /**
     * Song ids checked in the "Add songs" picker. Same JSON-mirror hybrid as
     * [com.glissanki.ui.screens.repertoire.RepertoireViewModel.selectedTags] — `SavedStateHandle`
     * can't hold a `Set<String>` natively.
     */
    private val _pendingSelection =
        MutableStateFlow(decodeIds(savedStateHandle.get<String>(KEY_PENDING_SELECTION) ?: "[]"))
    val pendingSelection: StateFlow<Set<String>> = _pendingSelection.asStateFlow()

    /** Seeds [pendingSelection] from current membership — call when opening the picker. */
    fun openAddSongsPicker() {
        setPendingSelection(setlist.value?.songs?.map { it.songId }?.toSet().orEmpty())
    }

    fun togglePickerSong(songId: String) {
        val current = _pendingSelection.value
        setPendingSelection(if (songId in current) current - songId else current + songId)
    }

    private fun setPendingSelection(ids: Set<String>) {
        _pendingSelection.value = ids
        savedStateHandle[KEY_PENDING_SELECTION] = encodeIds(ids)
    }

    /**
     * Replaces the setlist's membership with [pendingSelection]: songs already in the setlist
     * that are still checked keep their existing relative order; newly-checked songs are
     * appended after them (in [activeSongs] order).
     */
    fun confirmAddSongsPicker() {
        val selection = pendingSelection.value
        val existingOrder = setlist.value?.songs.orEmpty().map { it.songId }.filter { it in selection }
        val newlyAdded = activeSongs.value.map { it.id }.filter { it in selection && it !in existingOrder }
        val finalOrder = existingOrder + newlyAdded
        viewModelScope.launch {
            try {
                repo.setSetlistSongs(setlistId, finalOrder)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    // ── Performance date (M36b) ─────────────────────────────────────────────────

    /** Sets or clears (via `null`) this setlist's performance date; ramps/relaxes M36a scheduling. */
    fun setPerformanceDate(date: LocalDate?) {
        viewModelScope.launch {
            try {
                repo.setPerformanceDate(setlistId, date)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    // ── Reorder + remove ────────────────────────────────────────────────────────

    fun moveUp(songId: String) = moveSong(songId, delta = -1)

    fun moveDown(songId: String) = moveSong(songId, delta = 1)

    private fun moveSong(songId: String, delta: Int) {
        val ids = setlist.value?.songs.orEmpty().map { it.songId }.toMutableList()
        val index = ids.indexOf(songId)
        val target = index + delta
        if (index < 0 || target !in ids.indices) return
        val moved = ids[index]
        ids[index] = ids[target]
        ids[target] = moved
        viewModelScope.launch {
            try {
                repo.setSetlistSongs(setlistId, ids)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    fun removeSong(songId: String) {
        viewModelScope.launch {
            try {
                repo.removeSongFromSetlist(setlistId, songId)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    companion object {
        /** Must match [com.glissanki.ui.navigation.Destinations.SETLIST_DETAIL_ARG]. */
        private const val ARG_SETLIST_ID = "setlistId"

        private const val KEY_RENAME_DRAFT = "draft_setlist_rename"
        /** JSON-encoded `Set<String>` mirror — see [_pendingSelection]. */
        private const val KEY_PENDING_SELECTION = "draft_setlist_pending_selection"

        private val idsJson = Json { ignoreUnknownKeys = true }

        private fun decodeIds(value: String): Set<String> =
            if (value.isBlank()) emptySet() else runCatching { idsJson.decodeFromString<Set<String>>(value) }
                .getOrDefault(emptySet())

        private fun encodeIds(ids: Set<String>): String = idsJson.encodeToString(ids)

        val Factory: ViewModelProvider.Factory = glissankiViewModelFactoryWithSavedState { app, handle ->
            SetlistDetailViewModel(
                repo = app.container.setlistRepository,
                songRepository = app.container.songRepository,
                setlistId = requireNotNull(handle[ARG_SETLIST_ID]) {
                    "SetlistDetailViewModel requires a non-null setlistId"
                },
                savedStateHandle = handle,
            )
        }
    }
}
