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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for the backup export / import actions on the Settings screen.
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
 * Call [dismiss] to return to [State.Idle] from Success, Error, or to cancel a pending import.
 */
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
                val json = backupRepository.serialize(backup)
                val cr = getApplication<Application>().contentResolver
                cr.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream for URI: $uri")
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
                val cr = getApplication<Application>().contentResolver
                val jsonText = cr.openInputStream(uri)?.use { inp ->
                    inp.readBytes().toString(Charsets.UTF_8)
                } ?: error("Cannot open file for URI: $uri")
                backupRepository.parse(jsonText).getOrThrow()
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
