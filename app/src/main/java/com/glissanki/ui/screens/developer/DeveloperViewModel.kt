package com.glissanki.ui.screens.developer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.DbCounts
import com.glissanki.data.repository.DeveloperRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.Settings
import com.glissanki.domain.scheduler.SongPriorityScore
import com.glissanki.util.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel for [DeveloperToolsScreen].
 *
 * All destructive actions follow the two-phase confirm pattern from [BackupViewModel]:
 * 1. User taps → [requestAction] transitions to [ActionState.ConfirmDestructive].
 * 2. User confirms → [confirmAction] executes.
 * 3. [dismiss] returns to [ActionState.Idle] from any state.
 */
class DeveloperViewModel(
    application: Application,
    private val devRepository: DeveloperRepository,
    private val settingsRepository: SettingsRepository,
    songRepository: SongRepository,
) : AndroidViewModel(application) {

    sealed interface ActionState {
        data object Idle : ActionState
        data object Loading : ActionState
        data class ConfirmDestructive(val label: String, val message: String) : ActionState
        data class Success(val message: String) : ActionState
        data class Error(val message: String) : ActionState
    }

    // Which destructive action is pending confirmation.
    private enum class PendingAction { CLEAR_GENERATED, SIMULATE_MISSED }
    private var pendingAction: PendingAction? = null

    private val _actionState = MutableStateFlow<ActionState>(ActionState.Idle)
    val actionState: StateFlow<ActionState> = _actionState.asStateFlow()

    /** Live settings — used to reflect vacation state and debug logging toggle. */
    val settings: StateFlow<Settings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Settings.DEFAULT,
    )

    /** Maps songId → title for use in the priority scores display. */
    val songTitles: StateFlow<Map<String, String>> = songRepository.observeActiveSongs
        .map { songs -> songs.associate { it.id to it.title } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _dbCounts = MutableStateFlow<DbCounts?>(null)
    val dbCounts: StateFlow<DbCounts?> = _dbCounts.asStateFlow()

    private val _priorityScores = MutableStateFlow<List<SongPriorityScore>?>(null)
    val priorityScores: StateFlow<List<SongPriorityScore>?> = _priorityScores.asStateFlow()

    // Missed-days stepper value exposed to the UI.
    private val _missedDaysCount = MutableStateFlow(3)
    val missedDaysCount: StateFlow<Int> = _missedDaysCount.asStateFlow()

    init {
        refresh()
    }

    /** Reloads DB counts and priority scores. Called on init and after every successful action. */
    fun refresh() {
        viewModelScope.launch {
            runCatching { devRepository.databaseCounts() }
                .onSuccess { _dbCounts.value = it }
            runCatching { devRepository.priorityScores() }
                .onSuccess { _priorityScores.value = it }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Simple (no-confirm) actions
    // ─────────────────────────────────────────────────────────────────────────

    fun recalculate() = runAction {
        devRepository.recalculateSchedule()
        "Schedule regenerated."
    }

    fun generateSample() = runAction {
        devRepository.generateSampleRepertoire()
        "Sample repertoire generated."
    }

    fun setMissedDaysCount(n: Int) {
        _missedDaysCount.value = n.coerceIn(1, 30)
    }

    fun toggleVacation() = runAction {
        devRepository.toggleVacation()
        val newState = settingsRepository.settings
        "Vacation mode updated."
    }

    fun setMasteryIndicatorStyle(style: MasteryIndicatorStyle) {
        viewModelScope.launch {
            settingsRepository.setMasteryIndicatorStyle(style)
        }
    }

    fun setDebugLogging(enabled: Boolean) {
        DebugLog.enabled = enabled
        viewModelScope.launch {
            settingsRepository.setDebugLoggingEnabled(enabled)
        }
    }

    fun exportDebug(uri: Uri) {
        viewModelScope.launch {
            _actionState.value = ActionState.Loading
            runCatching {
                val snapshot = devRepository.buildDebugSnapshot()
                DebugLog.d("DeveloperViewModel", "Debug snapshot:\n$snapshot")
                android.util.Log.i("GlissankiDebug", snapshot)
                withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    cr.openOutputStream(uri)?.use { out ->
                        out.write(snapshot.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream for URI: $uri")
                }
            }.onSuccess {
                _actionState.value = ActionState.Success("Debug data exported.")
            }.onFailure { e ->
                _actionState.value = ActionState.Error(e.message ?: "Export failed.")
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Two-phase confirm actions
    // ─────────────────────────────────────────────────────────────────────────

    fun requestClearGenerated() {
        pendingAction = PendingAction.CLEAR_GENERATED
        _actionState.value = ActionState.ConfirmDestructive(
            label = "Clear generated test data",
            message = "All songs, logs, tasks, and history with IDs starting with \"sample-\" " +
                "will be permanently deleted. Your real data is not affected.",
        )
    }

    fun requestSimulateMissed() {
        pendingAction = PendingAction.SIMULATE_MISSED
        _actionState.value = ActionState.ConfirmDestructive(
            label = "Simulate ${_missedDaysCount.value} missed day(s)",
            message = "This will insert MISSED scheduled tasks for the last " +
                "${_missedDaysCount.value} practice day(s) so the scheduler's missed modifier " +
                "activates. The tasks are tagged sample- and can be cleared with " +
                "\"Clear generated test data\".",
        )
    }

    fun confirmAction() {
        val action = pendingAction ?: return
        when (action) {
            PendingAction.CLEAR_GENERATED -> runAction {
                devRepository.clearGeneratedTestData()
                "Generated test data cleared."
            }
            PendingAction.SIMULATE_MISSED -> runAction {
                devRepository.simulateMissedDays(_missedDaysCount.value)
                "Simulated ${_missedDaysCount.value} missed practice day(s)."
            }
        }
        pendingAction = null
    }

    fun dismiss() {
        pendingAction = null
        _actionState.value = ActionState.Idle
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun runAction(block: suspend () -> String) {
        viewModelScope.launch {
            _actionState.value = ActionState.Loading
            runCatching { block() }
                .onSuccess { msg ->
                    _actionState.value = ActionState.Success(msg)
                    refresh()
                }
                .onFailure { e ->
                    _actionState.value = ActionState.Error(e.message ?: "Operation failed.")
                }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Factory
    // ─────────────────────────────────────────────────────────────────────────

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                DeveloperViewModel(
                    application = app,
                    devRepository = app.container.developerRepository,
                    settingsRepository = app.container.settingsRepository,
                    songRepository = app.container.songRepository,
                )
            }
        }
    }
}
