package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import com.glissanki.ui.common.ActionSnackbar
import com.glissanki.ui.common.ActionableSnackbarEvents
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.util.glissankiViewModelFactoryWithSavedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * ViewModel for the Repertoire screen.
 *
 * Exposes:
 * - [groupedActiveSongs] — the active-songs list, search-filtered by [query] then grouped /
 *   sorted per [sortMode]. A `null` value indicates that the first Room emission is still in flight.
 * - [retiredSongs] — search-filtered, always alphabetical otherwise.
 * - [sortMode] — the currently-persisted sort/group choice.
 * - [query] — the in-progress search text (M27 SavedStateHandle pattern — survives rotation
 *   and process death).
 *
 * Adding, editing, and deleting live in [SongEditViewModel] / [SongDetailViewModel] — this VM
 * additionally supports swipe-to-retire directly from the list ([retireSong]/[undoLastRetire]),
 * since that action never needs to leave the Repertoire screen.
 */
class RepertoireViewModel(
    private val songRepo: SongRepository,
    private val settingsRepo: SettingsRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val snackbar = SnackbarEvents()
    private val actionSnackbar = ActionableSnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

    /** One-shot actionable Snackbar events (retire-undo). Collect in the screen via LaunchedEffect. */
    val actionEvents: Flow<ActionSnackbar> get() = actionSnackbar.events

    /** The song id most recently retired via [retireSong], restored by [undoLastRetire]. */
    @Volatile
    private var lastRetiredId: String? = null

    /** The current sort/group mode, sourced from Settings (persisted via DataStore). */
    val sortMode: StateFlow<RepertoireSortMode> = settingsRepo.settings
        .map { it.repertoireSortMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RepertoireSortMode.ALPHABETICAL)

    /** The in-progress search query. Empty string = no filter. */
    val query: StateFlow<String> = savedStateHandle.getStateFlow(KEY_QUERY, "")

    /** Updates the search query. */
    fun setQuery(newQuery: String) {
        savedStateHandle[KEY_QUERY] = newQuery
    }

    /** Every distinct tag in use across the repertoire (M35c), for the filter chip row. */
    val distinctTags: StateFlow<List<String>> = songRepo.observeDistinctTags
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Tags currently selected as an AND filter (M35c). Same hybrid pattern as
     * [SongEditViewModel]'s `referenceLinks`/`tags` drafts — `SavedStateHandle` can't hold a
     * `Set<String>` natively, so a JSON mirror lives under [KEY_SELECTED_TAGS] purely for
     * process-death persistence, while this [MutableStateFlow] serves the UI synchronously.
     */
    private val _selectedTags =
        MutableStateFlow(decodeSelectedTags(savedStateHandle.get<String>(KEY_SELECTED_TAGS) ?: "[]"))
    val selectedTags: StateFlow<Set<String>> = _selectedTags.asStateFlow()

    /** Adds [tag] to the filter if absent, removes it if already selected. */
    fun toggleTag(tag: String) {
        val current = _selectedTags.value
        val updated = if (tag in current) current - tag else current + tag
        _selectedTags.value = updated
        savedStateHandle[KEY_SELECTED_TAGS] = encodeSelectedTags(updated)
    }

    /**
     * Active songs, filtered by [query] and [selectedTags], then grouped and sorted according
     * to [sortMode].
     *
     * `null` = loading (before first Room emission).
     * Empty list = no active songs match.
     *
     * Each [SongGroup] carries an optional [SongGroup.header]:
     * - null header → don't render a sub-header (used for ALPHABETICAL mode to preserve
     *   the existing look with just the outer "Active" section header).
     * - non-null header → render a [SectionHeader] composable above the group's songs.
     */
    val groupedActiveSongs: StateFlow<List<SongGroup>?> =
        combine(songRepo.observeActiveSongs, sortMode, query, selectedTags) { songs, mode, q, tags ->
            groupSongs(filterSongs(songs, q, tags), mode)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Retired songs, filtered by [query] and [selectedTags], sorted alphabetically by title.
     * `null` = loading; `emptyList()` = genuinely no retired songs match.
     */
    val retiredSongs: StateFlow<List<Song>?> =
        combine(songRepo.observeRetiredSongs, query, selectedTags) { songs, q, tags -> filterSongs(songs, q, tags) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Persists the chosen sort/group mode to DataStore. */
    fun setSortMode(mode: RepertoireSortMode) {
        viewModelScope.launch { settingsRepo.setRepertoireSortMode(mode) }
    }

    /** Retires the song, remembering its id so [undoLastRetire] can restore it. */
    fun retireSong(id: String) {
        viewModelScope.launch {
            try {
                songRepo.retireSong(id)
                lastRetiredId = id
                actionSnackbar.tryEmit(
                    ActionSnackbar(
                        messageResId = R.string.repertoire_retire_snackbar,
                        actionResId = R.string.repertoire_retire_undo,
                    )
                )
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_retire_song)
            }
        }
    }

    /** Restores the song most recently retired via [retireSong], if any. */
    fun undoLastRetire() {
        val id = lastRetiredId ?: return
        lastRetiredId = null
        viewModelScope.launch {
            try {
                songRepo.restoreSong(id)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_restore_song)
            }
        }
    }

    companion object {
        private const val KEY_QUERY = "repertoire_query"
        /** JSON-encoded `Set<String>` mirror — see [_selectedTags]. */
        private const val KEY_SELECTED_TAGS = "repertoire_selected_tags"

        private val tagsJson = Json { ignoreUnknownKeys = true }

        private fun decodeSelectedTags(value: String): Set<String> =
            if (value.isBlank()) emptySet() else runCatching { tagsJson.decodeFromString<Set<String>>(value) }
                .getOrDefault(emptySet())

        private fun encodeSelectedTags(tags: Set<String>): String = tagsJson.encodeToString(tags)

        val Factory: ViewModelProvider.Factory = glissankiViewModelFactoryWithSavedState { app, handle ->
            RepertoireViewModel(
                songRepo = app.container.songRepository,
                settingsRepo = app.container.settingsRepository,
                savedStateHandle = handle,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Data type
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A named group of songs produced by [groupSongs].
 *
 * [header] is null in [RepertoireSortMode.ALPHABETICAL] mode (no sub-header rendered).
 * In grouped modes it is the display label for the group (e.g. "Maintenance only",
 * "Johann Sebastian Bach", "Difficulty 3").
 */
data class SongGroup(val header: String?, val songs: List<Song>)

// ─────────────────────────────────────────────────────────────────────────────
// Pure filtering + grouping logic (JVM-testable)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Filters [songs] to those whose title, composer/artist, or arranger contains [query]
 * (case-insensitive, whitespace-trimmed), AND that carry every tag in [selectedTags]
 * (case-insensitive) — M35c's tag filter narrows further, the same way [query] does. A blank
 * [query] and an empty [selectedTags] each pass all songs through unfiltered on their own axis.
 */
internal fun filterSongs(songs: List<Song>, query: String, selectedTags: Set<String> = emptySet()): List<Song> {
    val trimmed = query.trim()
    return songs
        .filter { song ->
            trimmed.isBlank() ||
                song.title.contains(trimmed, ignoreCase = true) ||
                song.composerArtist.contains(trimmed, ignoreCase = true) ||
                song.arranger.contains(trimmed, ignoreCase = true)
        }
        .filter { song ->
            selectedTags.all { selected -> song.tags.any { it.equals(selected, ignoreCase = true) } }
        }
}

/**
 * Groups and sorts [songs] according to [mode].
 *
 * Within every group songs are sorted alphabetically by title (case-insensitive).
 * For [RepertoireSortMode.ALPHABETICAL] a single [SongGroup] with a null header is returned
 * so the screen renders no sub-header — preserving the existing look.
 */
internal fun groupSongs(songs: List<Song>, mode: RepertoireSortMode): List<SongGroup> {
    val titleSorted = songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    return when (mode) {
        RepertoireSortMode.ALPHABETICAL -> listOf(SongGroup(header = null, songs = titleSorted))

        RepertoireSortMode.BY_MASTERY ->
            titleSorted
                .groupBy { it.masteryLevel }
                .entries
                .sortedBy { it.key.level }
                .map { (level, group) -> SongGroup(header = level.label, songs = group) }

        RepertoireSortMode.BY_COMPOSER ->
            titleSorted
                .groupBy { it.composerArtist.ifBlank { "Unknown" } }
                .entries
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
                .map { (composer, group) -> SongGroup(header = composer, songs = group) }

        RepertoireSortMode.BY_DIFFICULTY ->
            titleSorted
                .groupBy { it.difficulty }
                .entries
                .sortedBy { it.key }
                .map { (diff, group) -> SongGroup(header = "Difficulty $diff", songs = group) }
    }
}
