package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Setlist
import com.glissanki.domain.model.Song
import com.glissanki.domain.usecase.StatsAggregator
import com.glissanki.media.RecordingManager
import com.glissanki.ui.common.ActionSnackbar
import com.glissanki.ui.common.ActionableSnackbarEvents
import com.glissanki.ui.common.SnackbarEvents
import com.glissanki.ui.components.EditLogForm
import com.glissanki.ui.components.EditLogRecordingActions
import com.glissanki.ui.util.glissankiViewModelFactoryWithSavedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Song Detail screen.
 *
 * Owns the reactive streams for the song being viewed ([song], [practiceLogs], [masteryHistory],
 * [sections]) and handles the lifecycle actions (NMFP toggle, retire, restore, delete) plus
 * section CRUD (M37a — add/rename/set mastery/retire-with-undo).
 *
 * Difficulty and mastery-level edits go through [SongEditViewModel] via the Edit button
 * on the detail screen. All writes here are fire-and-forget; the Flows re-emit reactively.
 *
 * The section add/edit dialog's draft input (name + chosen mastery) is user input, so per
 * `CLAUDE.md` it lives here backed by [savedStateHandle] — mirroring
 * [com.glissanki.ui.screens.setlists.SetlistDetailViewModel]'s rename draft — while the dialog's
 * *visibility* lives in the screen's `rememberSaveable`.
 */
class SongDetailViewModel(
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val setlistRepository: SetlistRepository,
    private val sectionRepository: SectionRepository,
    private val songId: String,
    private val savedStateHandle: SavedStateHandle,
    /** M40 Step 7 — captures/plays back the edit-log dialog's recordings. */
    private val recordingManager: RecordingManager,
) : ViewModel() {

    private val snackbar = SnackbarEvents()
    private val actionSnackbar = ActionableSnackbarEvents()

    /** One-shot Snackbar messages (write failures). Collect in the screen via LaunchedEffect. */
    val events: Flow<Int> get() = snackbar.events

    /** One-shot actionable Snackbar events (section-retire-undo). Collect via LaunchedEffect. */
    val actionEvents: Flow<ActionSnackbar> get() = actionSnackbar.events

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
     * Achieved-tempo points for this song's practice logs, oldest → newest, for the "Tempo
     * history" sparkline (M38 Step 5). Derived from [practiceLogs] via
     * [StatsAggregator.tempoSparkline] — only ever *collected* by the screen (never read
     * synchronously from a VM method), so the `.map { }.stateIn(WhileSubscribed(5_000))` idiom
     * already used above for [practiceLogs]/[masteryHistory] is safe here; the coroutine-hop
     * caveat on [sectionMasteryLevelDraft] above applies only to state a VM method reads
     * synchronously right after writing it, which doesn't apply to this read-only chart data.
     */
    val tempoSparkline: StateFlow<List<Int>> = practiceLogs
        .map { logs -> StatsAggregator.tempoSparkline(logs) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** Setlists this song currently belongs to (M35d), for the read-only membership chips. */
    val setlistsForSong: StateFlow<List<Setlist>> = setlistRepository
        .observeSetlistsForSong(songId).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** Every setlist, for the "Add to setlist" dialog's checkbox list. */
    val allSetlists: StateFlow<List<Setlist>> = setlistRepository.observeSetlists().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /** Active (non-retired) sections of this song (M37a), ordered for the Sections list. */
    val sections: StateFlow<List<Section>> = sectionRepository.observeBySong(songId).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /** Toggles this song's membership in [setlistId] — writes immediately, no draft needed. */
    fun toggleSetlistMembership(setlistId: String, isMember: Boolean) {
        viewModelScope.launch {
            try {
                if (isMember) {
                    setlistRepository.removeSongFromSetlist(setlistId, songId)
                } else {
                    setlistRepository.addSongToSetlist(setlistId, songId)
                }
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_setlist)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Edit-log dialog state (report §4.1) — see [EditLogForm]
    // ─────────────────────────────────────────────────────────────────────────

    val editLogForm = EditLogForm()

    fun requestEditLog(log: PracticeLog) {
        // M40 Step 7 playback-safety: seed from an actual file-existence check, not the
        // (possibly stale) stored flag — see RecordingManager.hasRecordingFile's kdoc.
        editLogForm.open(log, hasRecording = recordingManager.hasRecordingFile(log.id))
    }

    /** Saves the log currently open in [editLogForm], then closes it. */
    fun confirmEditLog() {
        val log = editLogForm.toLog() ?: return
        recordingManager.stopRecording()
        recordingManager.stopPlayback()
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
        EditLogRecordingActions.dismiss(editLogForm, recordingManager)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Edit-log recording controls (M40 Step 7) — see [EditLogRecordingActions]
    // ─────────────────────────────────────────────────────────────────────────

    fun startEditLogRecording() = EditLogRecordingActions.start(editLogForm, recordingManager)
    fun stopEditLogRecording() = EditLogRecordingActions.stop(editLogForm, recordingManager)
    fun playEditLogRecording() = EditLogRecordingActions.play(editLogForm, recordingManager)
    fun stopEditLogPlayback() = EditLogRecordingActions.stopPlayback(editLogForm, recordingManager)
    fun deleteEditLogRecording() = EditLogRecordingActions.delete(editLogForm, recordingManager)

    /**
     * Saves edits to an existing practice log. Mastery reconciliation (last-word heuristic)
     * is handled by [PracticeLogRepository.updatePracticeLog].
     */
    fun editPracticeLog(log: PracticeLog) {
        viewModelScope.launch {
            try {
                practiceLogRepository.updatePracticeLog(log)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_log_changes)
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
                snackbar.tryEmit(R.string.err_delete_log)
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
                snackbar.tryEmit(R.string.err_update_song)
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
            catch (e: Exception) { snackbar.tryEmit(R.string.err_retire_song) }
        }
    }

    fun restore(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try { songRepository.restoreSong(songId); onSuccess() }
            catch (e: Exception) { snackbar.tryEmit(R.string.err_restore_song) }
        }
    }

    fun delete(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            try { songRepository.deleteSong(songId); onSuccess() }
            catch (e: Exception) { snackbar.tryEmit(R.string.err_delete_song) }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Sections (M37a) — see [SectionRepository]
    // ─────────────────────────────────────────────────────────────────────────

    /** The section currently open in the add/edit dialog, or null when creating a new one. */
    private var editingSectionId: String? = null

    /** The section id most recently retired via [retireSection], restored by [undoRetireSection]. */
    @Volatile
    private var lastRetiredSectionId: String? = null

    val sectionNameDraft: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SECTION_NAME_DRAFT, "")

    /**
     * Backed by the raw [MasteryLevel.level] `Int` — `SavedStateHandle` doesn't hold enums
     * natively — kept as the *raw* `Int` `StateFlow` (not mapped to `MasteryLevel` here) so its
     * `.value` stays synchronously live off `SavedStateHandle`'s own backing store, the same way
     * [sectionNameDraft]/[com.glissanki.ui.screens.setlists.SetlistDetailViewModel.renameDraft] are.
     * A `.map { }.stateIn(...)` layer on top would introduce a coroutine hop between a
     * [setSectionMasteryDraft] call and the derived flow's cached value catching up — invisible in
     * the UI (which collects continuously) but a real race for [confirmSectionDialog], which reads
     * the current draft synchronously right after seeding it. Callers needing the typed enum use
     * [MasteryLevel.fromLevel] at the read site instead.
     */
    val sectionMasteryLevelDraft: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_SECTION_MASTERY_DRAFT, MasteryLevel.NEW_UNFAMILIAR.level)

    /**
     * Target tempo draft in BPM (M38), or null if unset — a direct `SavedStateHandle`-backed
     * `Int?` `StateFlow`, mirroring [sectionNameDraft]/[sectionMasteryLevelDraft] above so
     * [confirmSectionDialog] reads a synchronously-current value with no coroutine-hop hazard.
     */
    val sectionTargetTempoDraft: StateFlow<Int?> =
        savedStateHandle.getStateFlow<Int?>(KEY_SECTION_TARGET_TEMPO, null)

    fun setSectionNameDraft(value: String) {
        savedStateHandle[KEY_SECTION_NAME_DRAFT] = value
    }

    fun setSectionMasteryDraft(level: MasteryLevel) {
        savedStateHandle[KEY_SECTION_MASTERY_DRAFT] = level.level
    }

    fun setSectionTargetTempoDraft(value: Int?) {
        savedStateHandle[KEY_SECTION_TARGET_TEMPO] = value
    }

    /** Seeds the draft for creating a brand-new section — call when opening "Add section". */
    fun startAddSection() {
        editingSectionId = null
        setSectionNameDraft("")
        setSectionMasteryDraft(MasteryLevel.NEW_UNFAMILIAR)
        setSectionTargetTempoDraft(null)
    }

    /** Seeds the draft from [section] — call when opening a section row to edit it. */
    fun startEditSection(section: Section) {
        editingSectionId = section.id
        setSectionNameDraft(section.name)
        setSectionMasteryDraft(section.masteryLevel)
        setSectionTargetTempoDraft(section.targetTempoBpm)
    }

    /** Saves the add/edit dialog's current draft as a new section or an update to the one being edited. */
    fun confirmSectionDialog() {
        val name = sectionNameDraft.value.trim()
        if (name.isBlank()) return
        val level = MasteryLevel.fromLevel(sectionMasteryLevelDraft.value)
        val targetTempoBpm = sectionTargetTempoDraft.value
        val existingId = editingSectionId
        viewModelScope.launch {
            try {
                if (existingId == null) {
                    val id = sectionRepository.addSection(songId, name)
                    sectionRepository.setSectionMastery(id, level)
                    sectionRepository.setSectionTargetTempo(id, targetTempoBpm)
                } else {
                    sectionRepository.renameSection(existingId, name)
                    sectionRepository.setSectionMastery(existingId, level)
                    sectionRepository.setSectionTargetTempo(existingId, targetTempoBpm)
                }
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_section)
            }
        }
    }

    /** Retires [id], remembering it so [undoRetireSection] can restore it. */
    fun retireSection(id: String) {
        viewModelScope.launch {
            try {
                sectionRepository.retireSection(id)
                lastRetiredSectionId = id
                actionSnackbar.tryEmit(
                    ActionSnackbar(
                        messageResId = R.string.song_section_retired_snackbar,
                        actionResId = R.string.repertoire_retire_undo,
                    )
                )
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_section)
            }
        }
    }

    /** Restores the section most recently retired via [retireSection], if any. */
    fun undoRetireSection() {
        val id = lastRetiredSectionId ?: return
        lastRetiredSectionId = null
        viewModelScope.launch {
            try {
                sectionRepository.restoreSection(id)
            } catch (e: Exception) {
                snackbar.tryEmit(R.string.err_save_section)
            }
        }
    }

    companion object {
        private const val ARG_SONG_ID = "songId"

        private const val KEY_SECTION_NAME_DRAFT = "draft_section_name"
        private const val KEY_SECTION_MASTERY_DRAFT = "draft_section_mastery_level"
        private const val KEY_SECTION_TARGET_TEMPO = "draft_section_target_tempo"

        val Factory: ViewModelProvider.Factory = glissankiViewModelFactoryWithSavedState { app, handle ->
            SongDetailViewModel(
                songRepository = app.container.songRepository,
                practiceLogRepository = app.container.practiceLogRepository,
                setlistRepository = app.container.setlistRepository,
                sectionRepository = app.container.sectionRepository,
                songId = requireNotNull(handle[ARG_SONG_ID]) {
                    "SongDetailViewModel requires a non-null songId"
                },
                savedStateHandle = handle,
                recordingManager = app.container.recordingManager,
            )
        }
    }
}
