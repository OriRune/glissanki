package com.glissanki.ui.screens.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Setlist
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Drives the global post-event prompt (M36b) — a one-time nudge shown when a setlist's
 * [Setlist.performanceDate] has passed: "Relax it back" clears the date (self-resolving, since an
 * undated setlist can never match [promptTarget] again), "Keep in rotation" leaves the date as a
 * historical record but records the setlist id in [SettingsRepository.postEventResolvedSetlistIds]
 * so it stops re-prompting.
 *
 * [PerformanceRamp.multiplier][com.glissanki.domain.scheduler.PerformanceRamp.multiplier] already
 * returns 1.0 for a past date, so this prompt is a cleanup nudge, not a scheduling change — hence
 * no `onSchedulingDataChanged` distinction is needed between the two choices.
 */
class PostEventPromptViewModel(
    private val setlistRepository: SetlistRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val today: LocalDate = LocalDate.now()

    /**
     * The nearest-passed, unresolved dated setlist, or null if none. Both [onRelax] and [onKeep]
     * make this re-emit null for the resolved setlist, so the dialog dismisses reactively with no
     * separate visibility flag (CLAUDE.md dialog-hoisting rule satisfied by construction).
     */
    val promptTarget: StateFlow<Setlist?> = combine(
        setlistRepository.observeSetlists(),
        settingsRepository.postEventResolvedSetlistIds,
    ) { setlists, resolved ->
        setlists
            .filter { it.performanceDate?.isBefore(today) == true && it.id !in resolved }
            .maxByOrNull { it.performanceDate!! }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /** "Relax it back" — clears the stale date, relaxing the M36a ramp back to baseline. */
    fun onRelax(setlistId: String) {
        viewModelScope.launch {
            setlistRepository.setPerformanceDate(setlistId, null)
        }
    }

    /** "Keep in rotation" — leaves the date set but suppresses future re-prompting. */
    fun onKeep(setlistId: String) {
        viewModelScope.launch {
            settingsRepository.addPostEventResolvedSetlistId(setlistId)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            PostEventPromptViewModel(
                setlistRepository = app.container.setlistRepository,
                settingsRepository = app.container.settingsRepository,
            )
        }
    }
}
