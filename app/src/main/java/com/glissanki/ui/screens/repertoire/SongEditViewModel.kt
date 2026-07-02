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
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import com.glissanki.ui.common.SnackbarEvents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
    private val settingsRepo: SettingsRepository,
    private val songId: String?,
) : ViewModel() {

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<String> get() = snackbar.events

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

    // ── Autocomplete suggestions ───────────────────────────────────────────────
    // Derived from observeAllSongs so no extra DAO queries are needed. The lists
    // are small (single-user repertoire), so in-memory distinct/sort is fine.

    /** Distinct non-blank composer strings, sorted alphabetically. */
    val distinctComposers: StateFlow<List<String>> = repo.observeAllSongs
        .map { songs -> songs.map { it.composerArtist }.filter { it.isNotBlank() }.toSortedDistinctList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Distinct non-blank arranger strings, sorted alphabetically. */
    val distinctArrangers: StateFlow<List<String>> = repo.observeAllSongs
        .map { songs -> songs.map { it.arranger }.filter { it.isNotBlank() }.toSortedDistinctList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Distinct non-blank instrument strings, sorted alphabetically.
     *
     * Merges instruments derived from existing songs with the user's persisted
     * instrument list from onboarding, so the dropdown is pre-populated even before
     * any songs have been added.
     */
    val distinctInstruments: StateFlow<List<String>> = combine(
        repo.observeAllSongs.map { songs -> songs.map { it.instrument }.filter { it.isNotBlank() } },
        settingsRepo.settings.map { it.userInstruments },
    ) { fromSongs, fromSettings ->
        (fromSettings + fromSongs).toSortedDistinctList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * The instrument of the most recently created song, or empty string if none.
     * Used to pre-fill the Instrument field when adding a new song.
     */
    val mostRecentInstrument: StateFlow<String> = repo.observeAllSongs
        .map { songs -> songs.maxByOrNull { it.createdAt }?.instrument ?: "" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /**
     * Persists the form data.
     * - Add mode: creates a new song via [SongRepository.createSong].
     * - Edit mode: copies the current song with updated fields and calls [SongRepository.updateSong].
     *   The repo auto-records a mastery-history entry if [masteryLevel] changed.
     *
     * [onSuccess] fires only after the write actually succeeds — the screen calls back to
     * navigate away (report §4.2: navigating unconditionally, before the async result was
     * known, unmounted the screen's snackbar collector before a failure could ever show).
     */
    fun save(
        title: String,
        composerArtist: String,
        arranger: String,
        instrument: String,
        difficulty: Int,
        masteryLevel: MasteryLevel,
        scheduleDoubleSessions: Boolean = false,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            try {
                if (!isEdit) {
                    repo.createSong(
                        title = title,
                        composerArtist = composerArtist,
                        instrument = instrument,
                        difficulty = difficulty,
                        masteryLevel = masteryLevel,
                        arranger = arranger,
                        scheduleDoubleSessions = scheduleDoubleSessions,
                    )
                } else {
                    val current = song.value ?: return@launch
                    repo.updateSong(
                        current.copy(
                            title = title,
                            composerArtist = composerArtist,
                            arranger = arranger,
                            instrument = instrument,
                            difficulty = difficulty,
                            masteryLevel = masteryLevel,
                            scheduleDoubleSessions = scheduleDoubleSessions,
                        )
                    )
                }
                onSuccess()
            } catch (e: Exception) {
                snackbar.tryEmit("Couldn't save song")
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
                    settingsRepo = app.container.settingsRepository,
                    songId = createSavedStateHandle()[ARG_SONG_ID],
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private helpers
// ─────────────────────────────────────────────────────────────────────────────

/** Returns a deduplicated, case-insensitively sorted list from this iterable of strings. */
private fun List<String>.toSortedDistinctList(): List<String> =
    distinctBy { it.lowercase() }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
