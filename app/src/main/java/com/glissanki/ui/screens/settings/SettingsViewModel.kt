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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    fun setVacationDates(startDate: String?, endDate: String?) {
        viewModelScope.launch { repo.setVacationDates(startDate, endDate) }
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
