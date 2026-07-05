package com.glissanki.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Wraps [MediaRecorder]/[MediaPlayer] for the practice-session recording attachment feature (M40
 * Step 7 — see the locked decision in `docs/M39_M40_Phases.md`).
 *
 * Recordings are stored at `filesDir/recordings/<practiceLogId>.m4a` (AAC audio in an MPEG-4
 * container) — the filename is deterministic from the owning
 * [com.glissanki.domain.model.PracticeLog.id], so only a boolean `hasRecording` flag needs to be
 * persisted on the log itself, never a separate path string.
 *
 * Constructed with a plain [Context] directly (mirrors [com.glissanki.work.ReminderScheduler] /
 * [com.glissanki.work.BackupScheduler], which take [Context] the same way rather than going
 * through any Hilt-style injection — this app uses a manual [com.glissanki.di.AppContainer]).
 *
 * At most one recording AND one playback can be active at a time app-wide — starting a new one
 * defensively stops whichever was previously active first, though well-behaved callers are
 * expected to stop explicitly (e.g. via the dialog's Stop button) before starting another.
 */
class RecordingManager(private val context: Context) {

    private var activeRecorder: MediaRecorder? = null
    private var activeRecordingId: String? = null
    private var activePlayer: MediaPlayer? = null
    private var activePlaybackId: String? = null

    /**
     * The on-disk location for [practiceLogId]'s recording, whether or not it currently exists.
     *
     * [practiceLogId] normally comes from [com.glissanki.domain.model.PracticeLog.id] (a
     * Room-generated or client-generated UUID), but a [com.glissanki.domain.backup.BackupPracticeLog]
     * imported from an untrusted/tampered backup JSON file could carry an arbitrary attacker-chosen
     * string in its `id` field, which flows into this exact value unvalidated — see
     * [isSafeRecordingId]'s kdoc. Every public method below rejects an unsafe id before touching
     * the filesystem, so this raw path-building helper is private.
     */
    private fun recordingFile(practiceLogId: String): File =
        File(File(context.filesDir, RECORDINGS_DIR), "$practiceLogId.m4a")

    /**
     * True if a recording file actually exists for [practiceLogId] — per the playback-safety
     * point of the locked decision, callers must check this rather than trusting a persisted
     * `hasRecording` flag alone, which can outlive its file (e.g. after a merge-mode backup
     * import that carried the flag but not the audio bytes).
     *
     * Returns false (rather than throwing) for an [isSafeRecordingId]-rejected id, same
     * fail-safe treatment as every other method here.
     */
    fun hasRecordingFile(practiceLogId: String): Boolean =
        isSafeRecordingId(practiceLogId) && recordingFile(practiceLogId).isFile

    /**
     * Starts recording microphone audio to [practiceLogId]'s file, overwriting any prior
     * recording for the same id. Returns false (and leaves no active recorder) if MediaRecorder
     * setup/start throws — e.g. the microphone is busy, or `RECORD_AUDIO` wasn't actually granted
     * despite the caller's own permission check (a revoked-between-check-and-call race). The
     * caller is responsible for having already verified the permission before calling this.
     */
    fun startRecording(practiceLogId: String): Boolean {
        if (!isSafeRecordingId(practiceLogId)) return false
        stopPlayback()
        stopRecording()
        val file = recordingFile(practiceLogId)
        file.parentFile?.mkdirs()
        val recorder = createRecorder()
        return try {
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            activeRecorder = recorder
            activeRecordingId = practiceLogId
            true
        } catch (e: Exception) {
            recorder.release()
            file.delete()
            false
        }
    }

    /** Stops the active recording, if any. Safe to call when nothing is recording. */
    fun stopRecording() {
        val recorder = activeRecorder ?: return
        activeRecorder = null
        activeRecordingId = null
        runCatching { recorder.stop() }
        recorder.release()
    }

    /** True while a recording is actively in progress (for [practiceLogId], if given). */
    fun isRecording(practiceLogId: String? = null): Boolean =
        activeRecorder != null && (practiceLogId == null || activeRecordingId == practiceLogId)

    /**
     * Starts playback of [practiceLogId]'s recording. Returns false (no side effects) if no file
     * exists for it — playback-safety, see [hasRecordingFile] — or if MediaPlayer setup fails.
     * [onCompletion] fires on the main thread when playback finishes naturally, so the caller can
     * reset its "is playing" UI state without polling.
     */
    fun startPlayback(practiceLogId: String, onCompletion: () -> Unit): Boolean {
        if (!isSafeRecordingId(practiceLogId)) return false
        stopRecording()
        stopPlayback()
        val file = recordingFile(practiceLogId)
        if (!file.isFile) return false
        return try {
            val player = MediaPlayer()
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                activePlayer = null
                activePlaybackId = null
                it.release()
                onCompletion()
            }
            player.prepare()
            player.start()
            activePlayer = player
            activePlaybackId = practiceLogId
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Stops active playback, if any. Safe to call when nothing is playing. */
    fun stopPlayback() {
        val player = activePlayer ?: return
        activePlayer = null
        activePlaybackId = null
        runCatching { player.stop() }
        player.release()
    }

    /** True while [practiceLogId]'s recording is actively being previewed. */
    fun isPlaying(practiceLogId: String? = null): Boolean =
        activePlayer != null && (practiceLogId == null || activePlaybackId == practiceLogId)

    /**
     * Deletes [practiceLogId]'s recording file, if any (safe to call when none exists) — used by
     * both the dialog's explicit Delete-recording control and
     * [com.glissanki.data.repository.PracticeLogRepository]'s delete-log cleanup (locked decision
     * point 4). Stops an in-progress recording/playback for this same id first, so the file isn't
     * deleted out from under an active [MediaRecorder]/[MediaPlayer].
     *
     * No-ops for an [isSafeRecordingId]-rejected id — this is the call site the security review
     * flagged as most concerning: [com.glissanki.data.repository.PracticeLogRepository.deletePracticeLog]
     * invokes this automatically (via ordinary log deletion, not just an explicit UI action)
     * whenever the deleted row's `hasRecording` was true, and BOTH `id` and `hasRecording` on a
     * [com.glissanki.domain.model.PracticeLog] can originate from an attacker-tampered backup
     * JSON's `id`/`hasRecording` fields (imported via [com.glissanki.data.repository.BackupRepository]
     * with no validation on `id`'s shape). Without this guard, a crafted id like
     * `"../../../../some/other/file"` would let a routine log deletion delete an arbitrary
     * `.m4a`-suffixed path within the app's own sandbox.
     */
    fun deleteRecording(practiceLogId: String) {
        if (!isSafeRecordingId(practiceLogId)) return
        if (activeRecordingId == practiceLogId) stopRecording()
        if (activePlaybackId == practiceLogId) stopPlayback()
        recordingFile(practiceLogId).delete()
    }

    @Suppress("DEPRECATION") // MediaRecorder(Context) needs API 31+; this app's minSdk is 26.
    private fun createRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    companion object {
        private const val RECORDINGS_DIR = "recordings"

        /**
         * Every legitimate [com.glissanki.domain.model.PracticeLog.id] used as a recording key is
         * a UUID ([java.util.UUID.randomUUID].toString()], generated either by Room/the
         * repository or by [com.glissanki.ui.components.CompletionForm.Slot] client-side) — hex
         * digits and hyphens only. Rejecting anything else (in particular `/`, `\`, and `..`)
         * before it ever reaches [File] construction closes off path traversal via an
         * attacker-supplied `id`/`hasRecording` pair smuggled in through backup import/merge
         * (see [deleteRecording]'s kdoc) — a security-review finding on this exact feature.
         */
        private val SAFE_RECORDING_ID = Regex("^[A-Za-z0-9-]{1,128}$")

        private fun isSafeRecordingId(practiceLogId: String): Boolean =
            SAFE_RECORDING_ID.matches(practiceLogId)
    }
}
