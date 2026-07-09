package com.glissanki.ui.components

import com.glissanki.media.RecordingManager

/**
 * Glue between [CompletionForm]'s per-slot recording state and [RecordingManager]'s actual
 * MediaRecorder/MediaPlayer side effects (M40 Step 7). Extracted so [CompletionForm] itself stays
 * a plain, Android-framework-free state holder (consistent with every other form in this
 * package) while [com.glissanki.ui.screens.today.TodayViewModel] and
 * [com.glissanki.ui.screens.timer.TimerController] — the two owners of a [CompletionForm] — share
 * one implementation instead of duplicating this per-slot lookup + side-effect dance twice.
 */
internal object CompletionRecordingActions {

    private fun slotFor(form: CompletionForm, songId: String, sectionId: String?): CompletionForm.Slot? =
        form.state.value?.slots?.firstOrNull { it.songId == songId && it.sectionId == sectionId }

    /** Starts recording for the given slot. No-ops (leaves [CompletionForm.Slot.isRecording]
     * false) if [RecordingManager.startRecording] fails (e.g. a TOCTOU permission race). */
    fun start(form: CompletionForm, recordingManager: RecordingManager, songId: String, sectionId: String?) {
        val slot = slotFor(form, songId, sectionId) ?: return
        if (recordingManager.startRecording(slot.recordingLogId)) {
            form.setIsRecording(songId, sectionId, true)
        }
    }

    fun stop(form: CompletionForm, recordingManager: RecordingManager, songId: String, sectionId: String?) {
        recordingManager.stopRecording()
        form.setIsRecording(songId, sectionId, false)
        form.setHasRecording(songId, sectionId, true)
    }

    /** Starts playback for the given slot. No-ops if [RecordingManager.startPlayback] fails
     * (playback-safety: the file may not actually exist despite the flag). */
    fun play(form: CompletionForm, recordingManager: RecordingManager, songId: String, sectionId: String?) {
        val slot = slotFor(form, songId, sectionId) ?: return
        val started = recordingManager.startPlayback(slot.recordingLogId) {
            form.setIsPlaying(songId, sectionId, false)
        }
        if (started) form.setIsPlaying(songId, sectionId, true)
    }

    fun stopPlayback(form: CompletionForm, recordingManager: RecordingManager, songId: String, sectionId: String?) {
        recordingManager.stopPlayback()
        form.setIsPlaying(songId, sectionId, false)
    }

    fun delete(form: CompletionForm, recordingManager: RecordingManager, songId: String, sectionId: String?) {
        val slot = slotFor(form, songId, sectionId) ?: return
        recordingManager.deleteRecording(slot.recordingLogId)
        form.setHasRecording(songId, sectionId, false)
    }

    /**
     * Closes [form] WITHOUT persisting anything, cleaning up any recording(s) captured during
     * this dialog session first — each [CompletionForm.Slot.recordingLogId] never became a real
     * [com.glissanki.domain.model.PracticeLog.id] in this path, so its file would otherwise leak
     * in `filesDir` forever.
     */
    fun dismiss(form: CompletionForm, recordingManager: RecordingManager) {
        form.recordingIdsWithRecordings().forEach { recordingManager.deleteRecording(it) }
        recordingManager.stopRecording()
        recordingManager.stopPlayback()
        form.dismiss()
    }
}

/** [EditLogForm] counterpart of [CompletionRecordingActions] — see its kdoc. The log here already
 * has a real, persisted id, so every action targets `recordings/<log.id>.m4a` directly. */
internal object EditLogRecordingActions {

    fun start(form: EditLogForm, recordingManager: RecordingManager) {
        val logId = form.state.value?.log?.id ?: return
        if (recordingManager.startRecording(logId)) form.setIsRecording(true)
    }

    fun stop(form: EditLogForm, recordingManager: RecordingManager) {
        recordingManager.stopRecording()
        form.setIsRecording(false)
        form.setHasRecording(true)
    }

    fun play(form: EditLogForm, recordingManager: RecordingManager) {
        val logId = form.state.value?.log?.id ?: return
        val started = recordingManager.startPlayback(logId) { form.setIsPlaying(false) }
        if (started) form.setIsPlaying(true)
    }

    fun stopPlayback(form: EditLogForm, recordingManager: RecordingManager) {
        recordingManager.stopPlayback()
        form.setIsPlaying(false)
    }

    fun delete(form: EditLogForm, recordingManager: RecordingManager) {
        val logId = form.state.value?.log?.id ?: return
        recordingManager.deleteRecording(logId)
        form.setHasRecording(false)
    }

    /**
     * Closes [form] WITHOUT persisting anything. If a NEW recording was captured this session on
     * a log that previously had none ([EditLogForm.EditLogFormState.hasRecording] true but the
     * original [com.glissanki.domain.model.PracticeLog.hasRecording] false), that file is deleted
     * — it never got committed to the log's `hasRecording` flag, so it would otherwise be an
     * invisible orphan (existing but with nothing pointing at it). A recording that existed
     * BEFORE this session opened is left untouched even if overwritten mid-session and then
     * cancelled — reverting an in-place overwrite would need a backup copy, out of scope here.
     */
    fun dismiss(form: EditLogForm, recordingManager: RecordingManager) {
        val state = form.state.value
        if (state != null && state.hasRecording && !state.log.hasRecording) {
            recordingManager.deleteRecording(state.log.id)
        }
        recordingManager.stopRecording()
        recordingManager.stopPlayback()
        form.dismiss()
    }
}
