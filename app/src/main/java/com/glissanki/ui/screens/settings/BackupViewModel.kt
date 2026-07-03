package com.glissanki.ui.screens.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.BackupRepository
import com.glissanki.domain.backup.GlissankiBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel for the backup export / import actions and destructive data tools on the Settings screen.
 *
 * Flow for **export**:
 * 1. User taps Export → system file picker opens (caller launches it).
 * 2. User picks a save location → [exportBackup] is called with the resulting URI.
 * 3. State transitions Idle → Loading → Success (or Error).
 *
 * Flow for **import**:
 * 1. User taps Import → system file picker opens.
 * 2. User picks a file → [prepareImport] reads and validates it.
 * 3. State transitions to [State.AwaitingConfirmation] so the UI can show a dialog.
 * 4. User confirms → [confirmImport] performs the atomic database replacement.
 * 5. State transitions to Success (or Error on failure).
 *
 * Flow for **destructive data tools** (Reset schedule / Delete history / Delete all):
 * 1. User taps an action → [requestDataAction] transitions to [State.ConfirmDestructive].
 * 2. UI shows the confirmation dialog with the action's title/message.
 * 3. User confirms → [confirmDataAction] performs the operation.
 * 4. State transitions to Success (or Error on failure).
 *
 * Call [dismiss] to return to [State.Idle] from any terminal or pending state.
 */
/** Which destructive data-tool the user has requested. */
enum class DataAction { RESET_SCHEDULE, DELETE_HISTORY, DELETE_ALL }

class BackupViewModel(
    application: Application,
    private val backupRepository: BackupRepository,
) : AndroidViewModel(application) {

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data class AwaitingConfirmation(
            val backup: GlissankiBackup,
            val songCount: Int,
            val logCount: Int,
        ) : State
        /** A destructive data-tool action awaiting the user's final confirmation. */
        data class ConfirmDestructive(
            val action: DataAction,
            val title: String,
            val message: String,
            val confirmLabel: String,
        ) : State
        data class Success(val message: String) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    // ─────────────────────────────────────────────────────────────────────────
    // Export
    // ─────────────────────────────────────────────────────────────────────────

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                val backup = backupRepository.exportBackup()
                withContext(Dispatchers.IO) {
                    val json = backupRepository.serialize(backup)
                    val cr = getApplication<Application>().contentResolver
                    cr.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream for URI: $uri")
                }
            }.onSuccess {
                _state.value = State.Success("Backup exported successfully.")
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: "Export failed.")
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Import
    // ─────────────────────────────────────────────────────────────────────────

    fun prepareImport(uri: Uri) {
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val jsonText = cr.openInputStream(uri)?.use { inp ->
                        inp.readBytes().toString(Charsets.UTF_8)
                    } ?: error("Cannot open file for URI: $uri")
                    backupRepository.parse(jsonText).getOrThrow()
                }
            }.onSuccess { backup ->
                _state.value = State.AwaitingConfirmation(
                    backup = backup,
                    songCount = backup.songs.size,
                    logCount = backup.practiceLogs.size,
                )
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: "Invalid backup file.")
            }
        }
    }

    fun confirmImport() {
        val pending = _state.value as? State.AwaitingConfirmation ?: return
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                backupRepository.importBackup(pending.backup)
            }.onSuccess {
                _state.value = State.Success("Backup imported successfully.")
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: "Import failed.")
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Destructive data tools
    // ─────────────────────────────────────────────────────────────────────────

    private val exportNudge = " Export a backup first if you want to keep this data."

    /**
     * Moves to [State.ConfirmDestructive] so the UI can display a warning dialog.
     * Call [confirmDataAction] if the user proceeds, or [dismiss] to cancel.
     */
    fun requestDataAction(action: DataAction) {
        _state.value = when (action) {
            DataAction.RESET_SCHEDULE -> State.ConfirmDestructive(
                action = action,
                title = "Reset today's schedule?",
                message = "The current pending schedule will be cleared and regenerated " +
                    "from your repertoire and settings. Completed and missed tasks are unaffected.",
                confirmLabel = "Reset",
            )
            DataAction.DELETE_HISTORY -> State.ConfirmDestructive(
                action = action,
                title = "Delete practice history?",
                message = "All practice logs and mastery-history entries will be permanently " +
                    "deleted. Your songs and their current mastery levels are preserved." +
                    exportNudge,
                confirmLabel = "Delete",
            )
            DataAction.DELETE_ALL -> State.ConfirmDestructive(
                action = action,
                title = "Delete all data?",
                message = "All songs, practice logs, mastery history, and scheduled tasks " +
                    "will be permanently deleted. Settings are kept." +
                    exportNudge,
                confirmLabel = "Delete",
            )
        }
    }

    /**
     * Executes the action stored in [State.ConfirmDestructive].
     * No-ops if the current state is not [State.ConfirmDestructive].
     */
    fun confirmDataAction() {
        val pending = _state.value as? State.ConfirmDestructive ?: return
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                when (pending.action) {
                    DataAction.RESET_SCHEDULE -> backupRepository.resetSchedule()
                    DataAction.DELETE_HISTORY -> backupRepository.deletePracticeHistory()
                    DataAction.DELETE_ALL -> backupRepository.deleteAllData()
                }
            }.onSuccess {
                _state.value = when (pending.action) {
                    DataAction.RESET_SCHEDULE -> State.Success("Schedule regenerated.")
                    DataAction.DELETE_HISTORY -> State.Success("Practice history deleted.")
                    DataAction.DELETE_ALL -> State.Success("All data deleted.")
                }
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: "Operation failed.")
            }
        }
    }

    fun dismiss() {
        _state.value = State.Idle
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Factory
    // ─────────────────────────────────────────────────────────────────────────

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                BackupViewModel(
                    application = app,
                    backupRepository = app.container.backupRepository,
                )
            }
        }
    }
}
