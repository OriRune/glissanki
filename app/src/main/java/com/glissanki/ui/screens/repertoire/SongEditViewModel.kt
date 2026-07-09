package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.util.glissankiViewModelFactoryWithSavedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * ViewModel for the Add/Edit Song screen (five metadata fields).
 *
 * Constructed with an optional [songId]:
 * - null → **Add mode**: [isEdit] is false; [song] always emits null.
 * - non-null → **Edit mode**: [isEdit] is true; [song] observes the song reactively.
 *
 * Draft state (report §4.1, M27) is held **here**, backed by [savedStateHandle], so it survives
 * both configuration changes and process death — not in [SongEditScreen] as local Compose state.
 * Edit-mode seeding from Room and add-mode instrument prefill each run **at most once per VM
 * instance**, gated by a persisted flag in [savedStateHandle] ([KEY_SEEDED] / [KEY_PREFILLED]), so
 * a VM recreated after process death restores the user's uncommitted edits rather than clobbering
 * them with the (possibly stale) database value. This VM only persists data when the user taps
 * Save. Lifecycle actions (Retire/Restore/Delete) live in [SongDetailViewModel].
 */
class SongEditViewModel(
    private val repo: SongRepository,
    private val settingsRepo: SettingsRepository,
    private val songId: String?,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val snackbar = SnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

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

    // ── Draft state (SavedStateHandle-backed — survives rotation and process death) ────────────

    val title: StateFlow<String> = savedStateHandle.getStateFlow(KEY_TITLE, "")
    val composerArtist: StateFlow<String> = savedStateHandle.getStateFlow(KEY_COMPOSER, "")
    val arranger: StateFlow<String> = savedStateHandle.getStateFlow(KEY_ARRANGER, "")
    val instrument: StateFlow<String> = savedStateHandle.getStateFlow(KEY_INSTRUMENT, "")
    /** Free-form practice notes (M35b). */
    val notes: StateFlow<String> = savedStateHandle.getStateFlow(KEY_NOTES, "")
    val difficulty: StateFlow<Int> = savedStateHandle.getStateFlow(KEY_DIFFICULTY, 1)
    val scheduleDoubleSessions: StateFlow<Boolean> =
        savedStateHandle.getStateFlow(KEY_SCHEDULE_DOUBLE, false)

    /**
     * Estimated per-session duration in minutes (M34). Seeded from the song's own value in edit
     * mode, or from [com.glissanki.domain.model.Settings.sessionLengthMinutes] in add mode /
     * when a pre-M34 song has never had one set — see the [KEY_SEEDED] init block below.
     */
    val estimatedDurationMinutes: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_ESTIMATED_DURATION, Settings.DEFAULT.sessionLengthMinutes)

    /**
     * Target tempo in BPM (M38), or null if unset — unlike [estimatedDurationMinutes], "no tempo
     * set" is a valid, common state rather than something that needs a fallback default. Seeded
     * from the song's own value in edit mode — see the [KEY_SEEDED] init block below.
     */
    val targetTempoBpm: StateFlow<Int?> = savedStateHandle.getStateFlow<Int?>(KEY_TARGET_TEMPO, null)

    /**
     * The mastery-level draft, stored as its [MasteryLevel.level] ordinal (a `SavedStateHandle`-
     * native `Int`) rather than the enum itself. Converting via [MasteryLevel.fromLevel] at the
     * point of use keeps this a direct, synchronously-updated handle-backed flow — unlike a
     * `.map { }.stateIn(...)` derived flow, which runs its own collector coroutine and could
     * observe a stale value for one dispatch cycle immediately after a write.
     */
    val masteryLevel: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_MASTERY_LEVEL, MasteryLevel.NEW_UNFAMILIAR.level)

    /**
     * User-added reference links (M35b). Unlike the other draft fields above, this isn't backed
     * directly by [SavedStateHandle.getStateFlow] — a `SavedStateHandle` can't hold a
     * `List<ReferenceLink>` natively. Instead, a JSON mirror lives under [KEY_LINKS] purely for
     * process-death persistence, while this plain [MutableStateFlow] serves the composable list
     * synchronously — a `.map { }.stateIn(...)` derived flow would run its own collector coroutine
     * and could show a stale list for one dispatch cycle right after [addReferenceLink] /
     * [updateReferenceLink] / [removeReferenceLink] (the same hazard noted on [masteryLevel]).
     */
    private val _referenceLinks =
        MutableStateFlow(decodeReferenceLinks(savedStateHandle.get<String>(KEY_LINKS) ?: "[]"))
    val referenceLinks: StateFlow<List<ReferenceLink>> = _referenceLinks.asStateFlow()

    /**
     * User-added tags (M35c). Same hybrid pattern as [_referenceLinks] above — a `SavedStateHandle`
     * can't hold a `List<String>` natively, so a JSON mirror lives under [KEY_TAGS] purely for
     * process-death persistence, while this [MutableStateFlow] serves the composable list
     * synchronously.
     */
    private val _tags =
        MutableStateFlow(decodeTags(savedStateHandle.get<String>(KEY_TAGS) ?: "[]"))
    val tags: StateFlow<List<String>> = _tags.asStateFlow()

    fun setTitle(value: String) { savedStateHandle[KEY_TITLE] = value }
    fun setComposerArtist(value: String) { savedStateHandle[KEY_COMPOSER] = value }
    fun setArranger(value: String) { savedStateHandle[KEY_ARRANGER] = value }
    fun setInstrument(value: String) { savedStateHandle[KEY_INSTRUMENT] = value }
    fun setDifficulty(value: Int) { savedStateHandle[KEY_DIFFICULTY] = value }
    fun setMasteryLevel(value: MasteryLevel) { savedStateHandle[KEY_MASTERY_LEVEL] = value.level }
    fun setScheduleDoubleSessions(value: Boolean) { savedStateHandle[KEY_SCHEDULE_DOUBLE] = value }
    fun setEstimatedDurationMinutes(value: Int) { savedStateHandle[KEY_ESTIMATED_DURATION] = value }
    fun setTargetTempoBpm(value: Int?) { savedStateHandle[KEY_TARGET_TEMPO] = value }
    fun setNotes(value: String) { savedStateHandle[KEY_NOTES] = value }

    /** Appends a blank link row for the user to fill in. */
    fun addReferenceLink() { setReferenceLinks(referenceLinks.value + ReferenceLink(url = "")) }

    /** Overwrites the link at [index] with the given [label] / [url] draft values. */
    fun updateReferenceLink(index: Int, label: String, url: String) {
        val updated = referenceLinks.value.toMutableList()
        if (index in updated.indices) {
            updated[index] = ReferenceLink(label = label, url = url)
            setReferenceLinks(updated)
        }
    }

    fun removeReferenceLink(index: Int) {
        val updated = referenceLinks.value.toMutableList()
        if (index in updated.indices) {
            updated.removeAt(index)
            setReferenceLinks(updated)
        }
    }

    private fun setReferenceLinks(links: List<ReferenceLink>) {
        _referenceLinks.value = links
        savedStateHandle[KEY_LINKS] = encodeReferenceLinks(links)
    }

    /**
     * Adds [raw] as a new tag after trimming, skipping it if blank or already present
     * (case-insensitively) — the same normalization [SongRepository.createSong]/[SongRepository
     * .setSongTags] apply again at save time via `normalizeTags`, so a duplicate slipping past
     * this check (e.g. two chips differing only in case) is still deduplicated on persist.
     */
    fun addTag(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return
        if (tags.value.any { it.equals(trimmed, ignoreCase = true) }) return
        setTags(tags.value + trimmed)
    }

    fun removeTag(tag: String) {
        setTags(tags.value.filterNot { it == tag })
    }

    private fun setTags(newTags: List<String>) {
        _tags.value = newTags
        savedStateHandle[KEY_TAGS] = encodeTags(newTags)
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

    /** Every distinct tag already in use across the repertoire (M35c), for chip suggestions. */
    val distinctTags: StateFlow<List<String>> = repo.observeDistinctTags
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        if (isEdit) {
            // Edit mode: seed drafts from Room exactly once per VM instance. Guarded by
            // KEY_SEEDED so a VM recreated after process death (handle already populated)
            // never overwrites a restored, uncommitted edit with the (possibly stale) DB row.
            viewModelScope.launch {
                if (savedStateHandle.get<Boolean>(KEY_SEEDED) != true) {
                    val s = repo.observeSong(songId!!).filterNotNull().first()
                    savedStateHandle[KEY_TITLE] = s.title
                    savedStateHandle[KEY_COMPOSER] = s.composerArtist
                    savedStateHandle[KEY_ARRANGER] = s.arranger
                    savedStateHandle[KEY_INSTRUMENT] = s.instrument
                    savedStateHandle[KEY_DIFFICULTY] = s.difficulty
                    savedStateHandle[KEY_MASTERY_LEVEL] = s.masteryLevel.level
                    savedStateHandle[KEY_SCHEDULE_DOUBLE] = s.scheduleDoubleSessions
                    savedStateHandle[KEY_ESTIMATED_DURATION] = s.estimatedDurationMinutes
                        ?: settingsRepo.settings.first().sessionLengthMinutes
                    savedStateHandle[KEY_TARGET_TEMPO] = s.targetTempoBpm
                    savedStateHandle[KEY_NOTES] = s.notes
                    setReferenceLinks(s.referenceLinks)
                    setTags(s.tags)
                    savedStateHandle[KEY_SEEDED] = true
                }
            }
        } else {
            // Add mode: pre-fill instrument with the most recently used one, exactly once per
            // VM instance, and only if the draft is still blank — never clobber a restored edit.
            viewModelScope.launch {
                if (savedStateHandle.get<Boolean>(KEY_PREFILLED) != true) {
                    val recent = mostRecentInstrument.filter { it.isNotBlank() }.first()
                    if (instrument.value.isBlank()) {
                        savedStateHandle[KEY_INSTRUMENT] = recent
                    }
                    savedStateHandle[KEY_ESTIMATED_DURATION] = settingsRepo.settings.first().sessionLengthMinutes
                    savedStateHandle[KEY_PREFILLED] = true
                }
            }
        }
    }

    /**
     * Persists the current draft state.
     * - Add mode: creates a new song via [SongRepository.createSong].
     * - Edit mode: copies the current song with updated fields and calls [SongRepository.updateSong].
     *   The repo auto-records a mastery-history entry if the mastery level changed.
     *
     * [onSuccess] fires only after the write actually succeeds — the screen calls back to
     * navigate away (report §4.2: navigating unconditionally, before the async result was
     * known, unmounted the screen's snackbar collector before a failure could ever show).
     */
    fun save(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                val cleanedLinks = referenceLinks.value
                    .map { it.copy(label = it.label.trim(), url = it.url.trim()) }
                    .filter { it.url.isNotBlank() }
                if (!isEdit) {
                    // createSong writes both the song row and its tag rows in one transaction
                    // (see SongRepository) — no separate setSongTags call needed here.
                    repo.createSong(
                        title = title.value,
                        composerArtist = composerArtist.value,
                        instrument = instrument.value,
                        difficulty = difficulty.value,
                        masteryLevel = MasteryLevel.fromLevel(masteryLevel.value),
                        arranger = arranger.value,
                        scheduleDoubleSessions = scheduleDoubleSessions.value,
                        estimatedDurationMinutes = estimatedDurationMinutes.value,
                        targetTempoBpm = targetTempoBpm.value,
                        notes = notes.value,
                        referenceLinks = cleanedLinks,
                        tags = tags.value,
                    )
                } else {
                    val current = song.value ?: return@launch
                    repo.updateSong(
                        current.copy(
                            title = title.value,
                            composerArtist = composerArtist.value,
                            arranger = arranger.value,
                            instrument = instrument.value,
                            difficulty = difficulty.value,
                            masteryLevel = MasteryLevel.fromLevel(masteryLevel.value),
                            scheduleDoubleSessions = scheduleDoubleSessions.value,
                            estimatedDurationMinutes = estimatedDurationMinutes.value,
                            targetTempoBpm = targetTempoBpm.value,
                            notes = notes.value,
                            referenceLinks = cleanedLinks,
                        )
                    )
                    // Tags are never folded into updateSong's Song copy — see setSongTags's KDoc
                    // for the wipe hazard that dedicated write path avoids.
                    repo.setSongTags(current.id, tags.value)
                }
                onSuccess()
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_song)
            }
        }
    }

    companion object {
        /** Must match [com.glissanki.ui.navigation.Destinations.SONG_EDIT_ARG]. */
        private const val ARG_SONG_ID = "songId"

        private const val KEY_TITLE = "draft_title"
        private const val KEY_COMPOSER = "draft_composerArtist"
        private const val KEY_ARRANGER = "draft_arranger"
        private const val KEY_INSTRUMENT = "draft_instrument"
        private const val KEY_DIFFICULTY = "draft_difficulty"
        private const val KEY_MASTERY_LEVEL = "draft_masteryLevel"
        private const val KEY_SCHEDULE_DOUBLE = "draft_scheduleDoubleSessions"
        private const val KEY_ESTIMATED_DURATION = "draft_estimatedDurationMinutes"
        private const val KEY_TARGET_TEMPO = "draft_targetTempoBpm"
        private const val KEY_NOTES = "draft_notes"
        /** JSON-encoded `List<ReferenceLink>` mirror — see [_referenceLinks]. */
        private const val KEY_LINKS = "draft_referenceLinks"
        /** JSON-encoded `List<String>` mirror — see [_tags]. */
        private const val KEY_TAGS = "draft_tags"
        private const val KEY_SEEDED = "draft_seeded"
        private const val KEY_PREFILLED = "draft_prefilled"

        private val linksJson = Json { ignoreUnknownKeys = true }

        private fun decodeReferenceLinks(value: String): List<ReferenceLink> =
            if (value.isBlank()) emptyList() else runCatching { linksJson.decodeFromString<List<ReferenceLink>>(value) }
                .getOrDefault(emptyList())

        private fun encodeReferenceLinks(links: List<ReferenceLink>): String = linksJson.encodeToString(links)

        private fun decodeTags(value: String): List<String> =
            if (value.isBlank()) emptyList() else runCatching { linksJson.decodeFromString<List<String>>(value) }
                .getOrDefault(emptyList())

        private fun encodeTags(tags: List<String>): String = linksJson.encodeToString(tags)

        val Factory: ViewModelProvider.Factory = glissankiViewModelFactoryWithSavedState { app, handle ->
            SongEditViewModel(
                repo = app.container.songRepository,
                settingsRepo = app.container.settingsRepository,
                songId = handle[ARG_SONG_ID],
                savedStateHandle = handle,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private helpers
// ─────────────────────────────────────────────────────────────────────────────

/** Returns a deduplicated, case-insensitively sorted list from this iterable of strings. */
private fun List<String>.toSortedDistinctList(): List<String> =
    distinctBy { it.lowercase() }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
