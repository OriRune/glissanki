package com.glissanki.ui.screens.timer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin ViewModel wrapper around [TimerController].
 *
 * All timer state and logic live in the app-scoped [TimerController] singleton. Because the
 * controller owns the countdown ticker coroutine and all StateFlows, recreating this ViewModel
 * on a bottom-bar tab switch is a harmless no-op — the ticker keeps running and the UI
 * immediately re-collects the same live state when the Timer tab is revisited.
 *
 * Property names are kept identical to the pre-refactor monolithic ViewModel so that
 * [TimerScreen] requires no changes.
 */
class TimerViewModel(private val controller: TimerController) : ViewModel() {

    // Delegated StateFlows — same names, same types, same behaviour as before.
    val task: StateFlow<ScheduledTask?> get() = controller.task
    val activeSongs: StateFlow<List<Song>> get() = controller.activeSongs
    val songsById: StateFlow<Map<String, Song>> get() = controller.songsById
    val settingsSnapshot: StateFlow<Settings> get() = controller.settingsSnapshot
    val phase: StateFlow<TimerPhase> get() = controller.phase
    val remainingSeconds: StateFlow<Int> get() = controller.remainingSeconds
    val selectedSongId: StateFlow<String?> get() = controller.selectedSongId
    val selectedDurationMinutes: StateFlow<Int> get() = controller.selectedDurationMinutes

    // Delegated actions.
    fun start() = controller.start()
    fun pause() = controller.pause()
    fun resume() = controller.resume()
    fun cancel() = controller.cancel()
    fun selectSong(songId: String?) = controller.selectSong(songId)
    fun setDuration(minutes: Int) = controller.setDuration(minutes)
    fun completeScheduled(completions: List<SongCompletionInput>) =
        controller.completeScheduled(completions)
    fun logUnscheduled(
        songId: String,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelAfter: MasteryLevel,
        needsMoreFrequentPractice: Boolean,
    ) = controller.logUnscheduled(songId, durationMinutes, rating, notes, masteryLevelAfter, needsMoreFrequentPractice)
    fun dismissCompletion() = controller.dismissCompletion()

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                TimerViewModel(app.container.timerController)
            }
        }
    }
}
