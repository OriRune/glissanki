package com.glissanki.ui.screens.timer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.ui.common.ActionSnackbar
import com.glissanki.ui.components.CompletionForm
import com.glissanki.ui.components.UnscheduledLogForm
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/**
 * Thin ViewModel wrapper around [TimerController], [MetronomeController], and
 * [PlayerModeController].
 *
 * All timer state and logic live in the app-scoped [TimerController] singleton. Because the
 * controller owns the countdown ticker coroutine and all StateFlows, recreating this ViewModel
 * on a bottom-bar tab switch is a harmless no-op — the ticker keeps running and the UI
 * immediately re-collects the same live state when the Timer tab is revisited. Same reasoning
 * applies to [metronomeController] (M38 Step 7) and [playerModeController] (M39 step 6, added
 * here in step 6b) — both are app-scoped singletons living in `AppContainer`.
 *
 * Property names are kept identical to the pre-refactor monolithic ViewModel so that
 * [TimerScreen] requires no changes.
 */
class TimerViewModel(
    private val controller: TimerController,
    private val metronomeController: MetronomeController,
    private val playerModeController: PlayerModeController,
) : ViewModel() {

    // Delegated StateFlows — same names, same types, same behaviour as before.
    val task: StateFlow<ScheduledTask?> get() = controller.task
    val activeSongs: StateFlow<List<Song>> get() = controller.activeSongs
    val songsById: StateFlow<Map<String, Song>> get() = controller.songsById
    val settingsSnapshot: StateFlow<Settings> get() = controller.settingsSnapshot
    val phase: StateFlow<TimerPhase> get() = controller.phase
    val remainingSeconds: StateFlow<Int> get() = controller.remainingSeconds
    val selectedSongId: StateFlow<String?> get() = controller.selectedSongId
    val selectedDurationMinutes: StateFlow<Int> get() = controller.selectedDurationMinutes
    val completionForm: CompletionForm get() = controller.completionForm
    val unscheduledLogForm: UnscheduledLogForm get() = controller.unscheduledLogForm

    /** Metronome tempo/time-signature/playback state (M38 Step 7). */
    val metronomeState: StateFlow<MetronomeState> get() = metronomeController.state

    /** Player-mode queue/progress state (M39 step 6b) — drives the "Song N of M" display and the
     * IDLE-gap smoothing in [TimerScreen]. */
    val playerModeState: StateFlow<PlayerModeController.PlayerModeState> get() = playerModeController.state

    /** One-shot actionable Snackbar messages (M38 — "move to L4?" tempo-milestone nudge), delegated
     * from [controller] — see [TimerController.tempoMilestoneEvents] kdoc. */
    val tempoMilestoneEvents: Flow<ActionSnackbar> get() = controller.tempoMilestoneEvents

    // Delegated actions.
    /**
     * Starts the practice session. Before delegating to [TimerController.start], resolves a
     * default metronome BPM from the staged task's targeted song/section — mirroring
     * [com.glissanki.ui.components.CompletionForm.open]'s own section-then-song resolution path
     * — and applies it via [MetronomeController.setBpm], but only when a target is actually
     * resolved; [resolveDefaultBpm] returning `null` (neither section nor song has a target tempo
     * set) leaves the metronome's current BPM — e.g. the user's own manual/tap-tempo choice —
     * untouched. This runs *before* [TimerController.start] rather than after, so the metronome
     * section (only rendered once RUNNING) never briefly shows a stale BPM before catching up.
     */
    fun start() {
        resolveStartBpm()?.let { metronomeController.setBpm(it) }
        controller.start()
    }

    /**
     * Resolves the (song, section) pair whose target tempo should seed the metronome for the
     * session about to start, using the same data [controller] already exposes for the
     * completion dialog. For a staged scheduled task, uses the first song slot (in display
     * order) — the Timer screen's RUNNING view has no finer-grained "currently active song"
     * concept for grouped/multi-song tasks, so the first slot is the best available signal, same
     * as [TimerController.mainDurationSeconds] treats the task's songs as a single combined
     * block rather than per-song sub-timers. For standalone mode (no staged task), uses the
     * user's pre-selected song, if any, with no section (standalone mode has no section
     * selection).
     */
    private fun resolveStartBpm(): Int? {
        val task = controller.task.value
        val songsById = controller.songsById.value
        val song: Song?
        val section: Section?
        if (task != null) {
            val slot = task.songs.firstOrNull()
            song = slot?.let { songsById[it.songId] }
            section = slot?.sectionId?.let { sectionId ->
                controller.sectionsBySong.value[slot.songId]?.firstOrNull { it.id == sectionId }
            }
        } else {
            song = songsById[controller.selectedSongId.value]
            section = null
        }
        return resolveDefaultBpm(song, section)
    }

    fun pause() = controller.pause()
    fun resume() = controller.resume()
    fun cancel() = controller.cancel()
    fun selectSong(songId: String?) = controller.selectSong(songId)
    fun setDuration(minutes: Int) = controller.setDuration(minutes)
    fun completeScheduled() = controller.completeScheduled()
    fun confirmLogUnscheduled() = controller.confirmLogUnscheduled()
    fun dismissCompletion() = controller.dismissCompletion()
    fun onTempoMilestoneActionPerformed() = controller.onTempoMilestoneActionPerformed()

    // Completion-dialog recording controls (M40 Step 7).
    fun startRecording(songId: String, sectionId: String?) = controller.startRecording(songId, sectionId)
    fun stopRecording(songId: String, sectionId: String?) = controller.stopRecording(songId, sectionId)
    fun playRecording(songId: String, sectionId: String?) = controller.playRecording(songId, sectionId)
    fun stopRecordingPlayback(songId: String, sectionId: String?) = controller.stopRecordingPlayback(songId, sectionId)
    fun deleteRecording(songId: String, sectionId: String?) = controller.deleteRecording(songId, sectionId)

    /** Starts player mode (M39 step 6b) — see [PlayerModeController.start]. Exposed here (in
     * addition to [com.glissanki.ui.screens.today.TodayViewModel]'s own bridge, which is what
     * "Start today's practice" actually calls, mirroring how that screen already bridges directly
     * to [TimerController] for the single-song "Timer" button) so [TimerViewModel] fully wraps
     * [playerModeController]'s public API, matching this class's existing delegate-everything
     * pattern for [controller]/[metronomeController]. */
    fun startPlayerMode(taskIds: List<String>, date: LocalDate) = playerModeController.start(taskIds, date)

    // Delegated metronome actions (M38 Step 7).
    fun setMetronomeBpm(bpm: Int) = metronomeController.setBpm(bpm)
    fun setMetronomeBeatsPerMeasure(count: Int) = metronomeController.setBeatsPerMeasure(count)
    fun tapMetronomeTempo() = metronomeController.tap()
    fun startMetronome() = metronomeController.start()
    fun stopMetronome() = metronomeController.stop()

    companion object {
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            TimerViewModel(
                app.container.timerController,
                app.container.metronomeController,
                app.container.playerModeController,
            )
        }
    }
}
