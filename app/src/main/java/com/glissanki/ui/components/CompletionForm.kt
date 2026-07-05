package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Rotation- and process-death-safe state holder for [CompletionDialog], shared by the Today and
 * Timer flows (report §1.2, §4.1).
 *
 * [open] seeds each song slot from the *real* song data and — this is the §1.2 fix — refuses to
 * open unless every song in [ScheduledTask.songs] is present in the given `songsById` map, so a
 * dialog can never fall back to [MasteryLevel.NEW_UNFAMILIAR] for a song whose mastery hasn't
 * loaded yet. [state] lives here rather than in `remember {}`, so it survives configuration
 * changes and process-death restore.
 */
class CompletionForm {

    data class Slot(
        val songId: String,
        val title: String,
        val rating: SessionRating = SessionRating.NORMAL,
        val notes: String = "",
        val mastery: MasteryLevel,
        val needsMoreFrequentPractice: Boolean,
        /** The section this slot targets (M37c), or null for a whole-song slot. */
        val sectionId: String? = null,
        /** Display-only section name, resolved once at [open] time. Null when [sectionId] is
         * null, or when the section couldn't be resolved (e.g. retired after scheduling). */
        val sectionName: String? = null,
        /** User-recorded tempo achieved during this session, in BPM (M38). Null means "not
         * recorded" — genuinely per-slot, since two sections of the same song can be practiced
         * at different tempos in the same session (unlike NMFP, which is song-level). */
        val achievedTempoBpm: Int? = null,
        /**
         * Pre-generated id for the [com.glissanki.domain.model.PracticeLog] this slot will
         * create on confirm (M40 Step 7) — generated once when the slot is constructed in
         * [open] and preserved across every [updateSlot] `.copy()` for the life of the dialog.
         * Recording controls capture straight to `recordings/<recordingLogId>.m4a`; since this is
         * the SAME id [toInputs] passes through as [SongCompletionInput.id], no rename is needed
         * once the log is actually persisted.
         */
        val recordingLogId: String = UUID.randomUUID().toString(),
        /** True while this slot's recording is actively being captured. Transient — not carried
         * into [toInputs]; reset to false whenever a recording starts/stops. */
        val isRecording: Boolean = false,
        /** True once a recording has been successfully captured (and not since deleted) for this
         * slot. Mirrors [com.glissanki.domain.model.PracticeLog.hasRecording]. */
        val hasRecording: Boolean = false,
        /** True while this slot's just-captured recording is being previewed. Transient. */
        val isPlaying: Boolean = false,
    )

    data class CompletionFormState(
        val task: ScheduledTask,
        val slots: List<Slot>,
    )

    private val _state = MutableStateFlow<CompletionFormState?>(null)

    /** Current form state, or null when the dialog is closed. */
    val state: StateFlow<CompletionFormState?> = _state.asStateFlow()

    /**
     * Opens the form for [task], seeding each slot from [songsById]. Returns false (and leaves
     * [state] unchanged) if any of [task]'s songs is missing from [songsById] — the caller
     * should keep the dialog closed and retry once song data has loaded.
     *
     * One [Slot] is created per [ScheduledTask.songs] entry — never deduplicated by songId — so
     * a section-split slot (M37c: two [com.glissanki.domain.model.ScheduledTaskSong] rows sharing
     * one songId, one per named section) produces two independent slots. A section-targeted slot
     * seeds [Slot.mastery] from the *section's* current mastery (via [sectionsBySong]), not the
     * song's; if the section can't be resolved (e.g. retired after scheduling), it falls back to
     * the song's mastery and leaves [Slot.sectionName] null, exactly like a whole-song slot.
     */
    fun open(
        task: ScheduledTask,
        songsById: Map<String, Song>,
        sectionsBySong: Map<String, List<Section>> = emptyMap(),
    ): Boolean {
        if (task.songs.any { songsById[it.songId] == null }) return false
        _state.value = CompletionFormState(
            task = task,
            slots = task.songs.map { slot ->
                val song = songsById.getValue(slot.songId)
                val section = slot.sectionId?.let { id ->
                    sectionsBySong[slot.songId]?.firstOrNull { it.id == id }
                }
                Slot(
                    songId = slot.songId,
                    title = song.title,
                    mastery = section?.masteryLevel ?: song.masteryLevel,
                    needsMoreFrequentPractice = song.needsMoreFrequentPractice,
                    sectionId = slot.sectionId,
                    sectionName = section?.name,
                )
            },
        )
        return true
    }

    fun setRating(songId: String, sectionId: String?, rating: SessionRating) =
        updateSlot(songId, sectionId) { it.copy(rating = rating) }

    fun setNotes(songId: String, sectionId: String?, notes: String) =
        updateSlot(songId, sectionId) { it.copy(notes = notes) }

    fun setMastery(songId: String, sectionId: String?, mastery: MasteryLevel) =
        updateSlot(songId, sectionId) { it.copy(mastery = mastery) }

    /**
     * Achieved tempo is genuinely per-slot (unlike NMFP) — two sections of the same song can be
     * practiced at different tempos in the same session, so this only touches the matching
     * `(songId, sectionId)` slot, mirroring [setNotes]/[setRating]/[setMastery].
     */
    fun setAchievedTempoBpm(songId: String, sectionId: String?, value: Int?) =
        updateSlot(songId, sectionId) { it.copy(achievedTempoBpm = value) }

    /** Marks whether this slot's recording is actively being captured (M40 Step 7). */
    fun setIsRecording(songId: String, sectionId: String?, value: Boolean) =
        updateSlot(songId, sectionId) { it.copy(isRecording = value) }

    /** Marks whether a recording has actually been captured for this slot (M40 Step 7). */
    fun setHasRecording(songId: String, sectionId: String?, value: Boolean) =
        updateSlot(songId, sectionId) { it.copy(hasRecording = value) }

    /** Marks whether this slot's recording is actively being previewed (M40 Step 7). */
    fun setIsPlaying(songId: String, sectionId: String?, value: Boolean) =
        updateSlot(songId, sectionId) { it.copy(isPlaying = value) }

    /**
     * NMFP is a song-level flag (there is no per-[Section] counterpart) — a section-split task
     * (M37c) has multiple slots sharing one [songId], and this must update ALL of them so they
     * stay identical by construction. This is deliberately unlike [setRating]/[setNotes]/
     * [setMastery], which are genuinely per-slot and only touch the `(songId, sectionId)` match.
     * [sectionId] is accepted (and ignored for matching) purely to keep the call-site signature
     * uniform with the other per-slot setters in [CompletionDialog].
     */
    fun setNeedsMoreFrequentPractice(songId: String, sectionId: String?, value: Boolean) {
        _state.update { current ->
            current?.copy(
                slots = current.slots.map {
                    if (it.songId == songId) it.copy(needsMoreFrequentPractice = value) else it
                },
            )
        }
    }

    /** Converts the current slots to the payload [com.glissanki.domain.usecase.CompletePracticeSessionUseCase] expects. */
    fun toInputs(): List<SongCompletionInput> =
        _state.value?.slots.orEmpty().map { slot ->
            SongCompletionInput(
                songId = slot.songId,
                rating = slot.rating,
                notes = slot.notes,
                masteryLevelAfter = slot.mastery,
                needsMoreFrequentPractice = slot.needsMoreFrequentPractice,
                sectionId = slot.sectionId,
                achievedTempoBpm = slot.achievedTempoBpm,
                id = slot.recordingLogId,
                hasRecording = slot.hasRecording,
            )
        }

    /** The task currently open, or null if the form is closed. */
    fun currentTask(): ScheduledTask? = _state.value?.task

    /**
     * Every slot's [Slot.recordingLogId] paired with whether it actually captured a recording
     * (M40 Step 7) — used by the caller to clean up an orphaned temp recording file when the
     * dialog is dismissed WITHOUT confirming (the slot's pre-generated id never became a real
     * [com.glissanki.domain.model.PracticeLog.id] in that case, so its file would otherwise leak).
     */
    fun recordingIdsWithRecordings(): List<String> =
        _state.value?.slots.orEmpty().filter { it.hasRecording }.map { it.recordingLogId }

    fun dismiss() {
        _state.value = null
    }

    private inline fun updateSlot(songId: String, sectionId: String?, transform: (Slot) -> Slot) {
        _state.update { current ->
            current?.copy(
                slots = current.slots.map {
                    if (it.songId == songId && it.sectionId == sectionId) transform(it) else it
                },
            )
        }
    }
}
