package com.glissanki.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.usecase.VacationWindowValidation
import com.glissanki.domain.usecase.validateVacationWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek

/**
 * ViewModel for the Settings screen.
 *
 * Holds a [StateFlow] of the current [Settings] snapshot and exposes one update
 * method per setting. All writes are fire-and-forget coroutines on [viewModelScope].
 */
class SettingsViewModel(private val repo: SettingsRepository) : ViewModel() {

    /**
     * Current settings, backed by DataStore. Starts with [Settings.DEFAULT] while
     * the first DataStore emission is in flight, then updates whenever any value
     * changes. Stops collecting 5 seconds after the last subscriber disappears
     * (WhileSubscribed keeps the upstream alive briefly across configuration changes).
     */
    val settings: StateFlow<Settings> = repo.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Settings.DEFAULT,
    )

    // -------------------------------------------------------------------------
    // Update methods
    // -------------------------------------------------------------------------

    fun setPracticeDays(days: Set<DayOfWeek>) {
        viewModelScope.launch { repo.setPracticeDays(days) }
    }

    fun setSessionLength(minutes: Int) {
        viewModelScope.launch { repo.setSessionLength(minutes) }
    }

    fun setMaxSessions(max: Int) {
        viewModelScope.launch { repo.setMaxSessions(max) }
    }

    /**
     * Applies [delta] to whatever value is currently persisted, not a UI-collected snapshot —
     * see [SettingsRepository.incrementSessionLength] for why this avoids the lost-update race
     * that plain `setSessionLength(snapshot + delta)` had on rapid taps.
     */
    fun incrementSessionLength(delta: Int, min: Int, max: Int) {
        viewModelScope.launch { repo.incrementSessionLength(delta, min, max) }
    }

    /** See [incrementSessionLength] / [SettingsRepository.incrementMaxSessions]. */
    fun incrementMaxSessions(delta: Int, min: Int, max: Int) {
        viewModelScope.launch { repo.incrementMaxSessions(delta, min, max) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.setNotificationsEnabled(enabled) }
    }

    fun setNotificationTime(hour: Int, minute: Int) {
        viewModelScope.launch { repo.setNotificationTime(hour, minute) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repo.setThemeMode(mode) }
    }

    fun setVacationMode(enabled: Boolean) {
        viewModelScope.launch { repo.setVacationMode(enabled) }
    }

    private val _vacationDateError = MutableStateFlow<String?>(null)

    /**
     * Transient validation error from the most recent [setVacationDates] call, or null.
     * The picker UI (M25) surfaces this and calls [clearVacationDateError] on dismiss/retry.
     */
    val vacationDateError: StateFlow<String?> = _vacationDateError.asStateFlow()

    /**
     * Validates [startDate]/[endDate] (report §2.1 item 5) before persisting. An invalid or
     * reversed window is rejected — nothing is written, and [vacationDateError] is set so the
     * UI can surface it.
     */
    fun setVacationDates(startDate: String?, endDate: String?) {
        when (val result = validateVacationWindow(startDate, endDate)) {
            is VacationWindowValidation.Invalid -> _vacationDateError.value = result.reason
            VacationWindowValidation.Valid -> {
                _vacationDateError.value = null
                viewModelScope.launch { repo.setVacationDates(startDate, endDate) }
            }
        }
    }

    fun clearVacationDateError() {
        _vacationDateError.value = null
    }

    fun setDeveloperModeEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.setDeveloperModeEnabled(enabled) }
    }

    fun setPaletteId(id: String) {
        viewModelScope.launch { repo.setPaletteId(id) }
    }

    fun setOptionalReviewsEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.setOptionalReviewsEnabled(enabled) }
    }

    // -------------------------------------------------------------------------
    // Factory
    // -------------------------------------------------------------------------

    companion object {
        /**
         * ViewModelProvider.Factory that reads the [SettingsRepository] from
         * [GlissankiApplication.container]. Passed to [androidx.lifecycle.viewmodel.compose.viewModel]
         * as the default factory parameter on [SettingsScreen].
         */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                SettingsViewModel(app.container.settingsRepository)
            }
        }
    }
}
