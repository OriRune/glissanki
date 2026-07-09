package com.glissanki.ui.screens.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.R
import com.glissanki.data.repository.BackupRepository
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.backup.GlissankiBackup
import com.glissanki.domain.usecase.CsvExporter
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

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
 * 4. User picks a mode: [confirmImport] performs the atomic destructive replacement, or
 *    [confirmMerge] (M40 Step 6) additively unions in only what's new, touching nothing already
 *    on-device — see [BackupRepository.mergeBackup] for the exact algorithm.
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
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
) : AndroidViewModel(application) {

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data class AwaitingConfirmation(
            val backup: GlissankiBackup,
            val songCount: Int,
            val logCount: Int,
            /** When the incoming file was exported (parsed from [GlissankiBackup.exportedAt]). */
            val exportedAt: Instant,
            /** Current on-device counts, queried fresh in [prepareImport], to contrast against. */
            val currentSongCount: Int,
            val currentLogCount: Int,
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

    private fun getString(@androidx.annotation.StringRes resId: Int): String =
        getApplication<Application>().getString(resId)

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
                _state.value = State.Success(getString(R.string.backup_export_success))
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_export_failed_default))
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CSV export (M40 step 2)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Exports the current repertoire + practice log as a CSV file at [uri].
     *
     * Reuses the same busy/success/error [State] shape as [exportBackup] rather than inventing a
     * parallel one — from the UI's perspective this is just another one-shot "pick a location,
     * write bytes" export. Loads all songs (active + retired, so logs against retired songs still
     * resolve a title) via [SongRepository.observeAllSongs]'s first emission, and all logs via
     * [PracticeLogRepository.getAllLogs], then hands them to the pure [CsvExporter].
     */
    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                val songs = songRepository.observeAllSongs.first()
                val logs = practiceLogRepository.getAllLogs()
                val csv = CsvExporter.export(songs, logs)
                withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    cr.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream for URI: $uri")
                }
            }.onSuccess {
                _state.value = State.Success(getString(R.string.backup_export_csv_success))
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_export_csv_failed_default))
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
                val backup = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val jsonText = cr.openInputStream(uri)?.use { inp ->
                        inp.readBytes().toString(Charsets.UTF_8)
                    } ?: error("Cannot open file for URI: $uri")
                    backupRepository.parse(jsonText).getOrThrow()
                }
                State.AwaitingConfirmation(
                    backup = backup,
                    songCount = backup.songs.size,
                    logCount = backup.practiceLogs.size,
                    exportedAt = Instant.parse(backup.exportedAt),
                    currentSongCount = songRepository.totalCount(),
                    currentLogCount = practiceLogRepository.totalCount(),
                )
            }.onSuccess { awaitingConfirmation ->
                _state.value = awaitingConfirmation
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_import_invalid_default))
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
                _state.value = State.Success(getString(R.string.backup_import_success))
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_operation_failed_default))
            }
        }
    }

    /**
     * Additive-union merge (M40 Step 6) — alongside [confirmImport]'s destructive replace, this
     * adds only what's new from the already-parsed [State.AwaitingConfirmation.backup] without
     * touching anything already on-device. See [BackupRepository.mergeBackup] for the locked
     * merge algorithm.
     */
    fun confirmMerge() {
        val pending = _state.value as? State.AwaitingConfirmation ?: return
        viewModelScope.launch {
            _state.value = State.Loading
            runCatching {
                backupRepository.mergeBackup(pending.backup)
            }.onSuccess {
                _state.value = State.Success(getString(R.string.backup_merge_success))
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_operation_failed_default))
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Destructive data tools
    // ─────────────────────────────────────────────────────────────────────────

    private val exportNudge get() = getString(R.string.backup_export_nudge)

    /**
     * Moves to [State.ConfirmDestructive] so the UI can display a warning dialog.
     * Call [confirmDataAction] if the user proceeds, or [dismiss] to cancel.
     */
    fun requestDataAction(action: DataAction) {
        _state.value = when (action) {
            DataAction.RESET_SCHEDULE -> State.ConfirmDestructive(
                action = action,
                title = getString(R.string.backup_reset_schedule_title),
                message = getString(R.string.backup_reset_schedule_message),
                confirmLabel = getString(R.string.backup_reset_schedule_confirm),
            )
            DataAction.DELETE_HISTORY -> State.ConfirmDestructive(
                action = action,
                title = getString(R.string.backup_delete_history_title),
                message = getString(R.string.backup_delete_history_message) + exportNudge,
                confirmLabel = getString(R.string.backup_delete_confirm),
            )
            DataAction.DELETE_ALL -> State.ConfirmDestructive(
                action = action,
                title = getString(R.string.backup_delete_all_title),
                message = getString(R.string.backup_delete_all_message) + exportNudge,
                confirmLabel = getString(R.string.backup_delete_confirm),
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
                    DataAction.RESET_SCHEDULE -> State.Success(getString(R.string.backup_reset_schedule_success))
                    DataAction.DELETE_HISTORY -> State.Success(getString(R.string.backup_delete_history_success))
                    DataAction.DELETE_ALL -> State.Success(getString(R.string.backup_delete_all_success))
                }
            }.onFailure { e ->
                _state.value = State.Error(e.message ?: getString(R.string.backup_operation_failed_default))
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
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            BackupViewModel(
                application = app,
                backupRepository = app.container.backupRepository,
                songRepository = app.container.songRepository,
                practiceLogRepository = app.container.practiceLogRepository,
            )
        }
    }
}
