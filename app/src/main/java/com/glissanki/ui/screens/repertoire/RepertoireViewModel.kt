package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Repertoire screen.
 *
 * Exposes:
 * - [groupedActiveSongs] — the active-songs list grouped / sorted per [sortMode].
 *   A `null` value indicates that the first Room emission is still in flight.
 * - [retiredSongs] — always alphabetical, unchanged.
 * - [sortMode] — the currently-persisted sort/group choice.
 *
 * All writes (add, edit, retire, restore, delete) live in [SongEditViewModel] — this VM
 * only adds the sort/group concern on top of the pre-existing reads.
 */
class RepertoireViewModel(
    private val songRepo: SongRepository,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {

    /** The current sort/group mode, sourced from Settings (persisted via DataStore). */
    val sortMode: StateFlow<RepertoireSortMode> = settingsRepo.settings
        .map { it.repertoireSortMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RepertoireSortMode.ALPHABETICAL)

    /**
     * Active songs grouped and sorted according to [sortMode].
     *
     * `null` = loading (before first Room emission).
     * Empty list = no active songs.
     *
     * Each [SongGroup] carries an optional [SongGroup.header]:
     * - null header → don't render a sub-header (used for ALPHABETICAL mode to preserve
     *   the existing look with just the outer "Active" section header).
     * - non-null header → render a [SectionHeader] composable above the group's songs.
     */
    val groupedActiveSongs: StateFlow<List<SongGroup>?> =
        combine(songRepo.observeActiveSongs, sortMode) { songs, mode ->
            groupSongs(songs, mode)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Retired songs, sorted alphabetically by title.
     * `null` = loading; `emptyList()` = genuinely no retired songs.
     */
    val retiredSongs: StateFlow<List<Song>?> = songRepo.observeRetiredSongs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /** Persists the chosen sort/group mode to DataStore. */
    fun setSortMode(mode: RepertoireSortMode) {
        viewModelScope.launch { settingsRepo.setRepertoireSortMode(mode) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                RepertoireViewModel(
                    songRepo = app.container.songRepository,
                    settingsRepo = app.container.settingsRepository,
                )
            }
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
// Pure grouping logic (JVM-testable)
// ─────────────────────────────────────────────────────────────────────────────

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
