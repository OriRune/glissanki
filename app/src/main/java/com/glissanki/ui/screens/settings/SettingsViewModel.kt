package com.glissanki.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.AutoBackupFrequency
import com.glissanki.domain.model.AutoBackupStatus
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.usecase.VacationWindowValidation
import com.glissanki.domain.usecase.validateVacationWindow
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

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

    /** See [incrementSessionLength] / [SettingsRepository.incrementDailyTimeBudget]. */
    fun incrementDailyTimeBudget(delta: Int, min: Int, max: Int) {
        viewModelScope.launch { repo.incrementDailyTimeBudget(delta, min, max) }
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
    fun setVacationDates(startDate: LocalDate?, endDate: LocalDate?) {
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

    /**
     * Persisted auto-backup destination folder tree URI (M40 step 3 — plumbing only). Device-local,
     * not part of [settings]/[Settings] — see [SettingsRepository.autoBackupFolderUri].
     */
    val autoBackupFolderUri: StateFlow<String?> = repo.autoBackupFolderUri.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /** See [SettingsRepository.setAutoBackupFolderUri]. Caller must already hold a persisted grant. */
    fun setAutoBackupFolderUri(uri: String?) {
        viewModelScope.launch { repo.setAutoBackupFolderUri(uri) }
    }

    /** Persisted auto-backup frequency (M40 step 4). See [SettingsRepository.autoBackupFrequency]. */
    val autoBackupFrequency: StateFlow<AutoBackupFrequency> = repo.autoBackupFrequency.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AutoBackupFrequency.DAILY,
    )

    fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
        viewModelScope.launch { repo.setAutoBackupFrequency(frequency) }
    }

    /** Persisted include-recordings-in-backup toggle (M40 Step 7). See
     * [SettingsRepository.includeRecordingsInBackup]. */
    val includeRecordingsInBackup: StateFlow<Boolean> = repo.includeRecordingsInBackup.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    fun setIncludeRecordingsInBackup(enabled: Boolean) {
        viewModelScope.launch { repo.setIncludeRecordingsInBackup(enabled) }
    }

    /** Persisted auto-backup keep-last-N count (M40 step 4). See [SettingsRepository.autoBackupKeepLastN]. */
    val autoBackupKeepLastN: StateFlow<Int> = repo.autoBackupKeepLastN.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsRepository.DEFAULT_AUTO_BACKUP_KEEP_LAST_N,
    )

    /** See [incrementSessionLength] / [SettingsRepository.incrementAutoBackupKeepLastN]. */
    fun incrementAutoBackupKeepLastN(delta: Int, min: Int, max: Int) {
        viewModelScope.launch { repo.incrementAutoBackupKeepLastN(delta, min, max) }
    }

    /** Outcome of the most recent auto-backup run (M40 step 4). See [SettingsRepository.lastAutoBackupStatus]. */
    val lastAutoBackupStatus: StateFlow<AutoBackupStatus?> = repo.lastAutoBackupStatus.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    // -------------------------------------------------------------------------
    // Factory
    // -------------------------------------------------------------------------

    companion object {
        /**
         * ViewModelProvider.Factory that reads the [SettingsRepository] from
         * [GlissankiApplication.container]. Passed to [androidx.lifecycle.viewmodel.compose.viewModel]
         * as the default factory parameter on [SettingsScreen].
         */
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            SettingsViewModel(app.container.settingsRepository)
        }
    }
}
