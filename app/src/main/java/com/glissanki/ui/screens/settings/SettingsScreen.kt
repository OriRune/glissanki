package com.glissanki.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.AutoBackupFrequency
import com.glissanki.domain.model.AutoBackupStatus
import com.glissanki.domain.model.Settings
import com.glissanki.ui.components.ConfirmDialog
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.components.NotificationTimeRow
import com.glissanki.ui.components.PracticeDaysRow
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.SwitchRow
import com.glissanki.ui.components.ThemeModeRow
import com.glissanki.ui.theme.GlissankiPalettes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Settings screen — displays and edits all app settings backed by DataStore.
 *
 * Sections:
 * - Practice: days of week, session length, max sessions per day
 * - Notifications: enabled toggle + time picker
 * - Appearance: palette picker + Material You toggle + theme mode
 * - Vacation: enabled toggle + date range pickers
 * - Developer: developer mode toggle
 *
 * The ViewModel is obtained via [SettingsViewModel.Factory], which reads the
 * repository from [com.glissanki.GlissankiApplication.container].
 *
 * Input controls ([PracticeDaysRow], [StepperRow], [SwitchRow], [NotificationTimeRow],
 * [ThemeModeRow]) are shared with the onboarding wizard — they live in
 * [com.glissanki.ui.components].
 */
@Composable
fun SettingsScreen(
    onOpenDeveloperTools: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
    backupViewModel: BackupViewModel = viewModel(factory = BackupViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val backupState by backupViewModel.state.collectAsStateWithLifecycle()

    val today = remember { LocalDate.now().toString() }

    // Real OS notification-permission/channel state (report §4.3 item 8, M28) — independent of
    // the settings.notificationsEnabled DataStore flag, which only reflects the app's own intent.
    val context = LocalContext.current
    var notificationsGranted by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    // Refresh on resume so returning from system settings (after granting/revoking) updates this.
    LifecycleResumeEffect(Unit) {
        notificationsGranted = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { notificationsGranted = NotificationManagerCompat.from(context).areNotificationsEnabled() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let { backupViewModel.exportBackup(it) } }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let { backupViewModel.exportCsv(it) } }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { backupViewModel.prepareImport(it) } }

    // Auto-backup destination folder (M40 step 3 — plumbing only; the writer is step 4). A grant
    // from ACTION_OPEN_DOCUMENT_TREE that isn't persisted via takePersistableUriPermission is lost
    // on the next reboot, so that call must happen before the URI is saved to SettingsRepository.
    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.setAutoBackupFolderUri(it.toString())
        }
    }
    val autoBackupFolderUri by viewModel.autoBackupFolderUri.collectAsStateWithLifecycle()
    val autoBackupFolderNoneLabel = stringResource(R.string.settings_auto_backup_folder_none)
    val autoBackupFolderLabel = remember(autoBackupFolderUri) {
        autoBackupFolderUri?.let { uriString ->
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uriString))?.name }.getOrNull()
                ?: uriString
        } ?: autoBackupFolderNoneLabel
    }

    // Backup state dialogs
    when (val state = backupState) {
        is BackupViewModel.State.AwaitingConfirmation -> {
            ConfirmDialog(
                title = stringResource(R.string.settings_replace_data_title),
                body = stringResource(
                    R.string.settings_replace_data_body,
                    state.songCount,
                    state.logCount,
                    formatExportedAt(state.exportedAt),
                    state.currentSongCount,
                    state.currentLogCount,
                ),
                confirmLabel = stringResource(R.string.settings_import_action),
                destructive = true,
                secondaryLabel = stringResource(R.string.settings_merge_data_action),
                onSecondary = { backupViewModel.confirmMerge() },
                onConfirm = { backupViewModel.confirmImport() },
                onDismiss = { backupViewModel.dismiss() },
            )
        }
        is BackupViewModel.State.Success -> {
            AlertDialog(
                onDismissRequest = { backupViewModel.dismiss() },
                title = { Text(stringResource(R.string.settings_backup_done_title)) },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.dismiss() }) { Text(stringResource(R.string.settings_ok)) }
                },
            )
        }
        is BackupViewModel.State.ConfirmDestructive -> {
            ConfirmDialog(
                title = state.title,
                body = state.message,
                confirmLabel = state.confirmLabel,
                destructive = true,
                onConfirm = { backupViewModel.confirmDataAction() },
                onDismiss = { backupViewModel.dismiss() },
            )
        }
        is BackupViewModel.State.Error -> {
            AlertDialog(
                onDismissRequest = { backupViewModel.dismiss() },
                title = { Text(stringResource(R.string.settings_backup_error_title)) },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.dismiss() }) { Text(stringResource(R.string.settings_ok)) }
                },
            )
        }
        else -> {}
    }

    val isBackupBusy = backupState is BackupViewModel.State.Loading

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = Spacing.s),
    ) {
        SectionHeader(stringResource(R.string.settings_section_practice))
        PracticeDaysRow(
            selected = settings.practiceDays,
            onToggle = { day ->
                val updated = if (day in settings.practiceDays) {
                    settings.practiceDays - day
                } else {
                    settings.practiceDays + day
                }
                viewModel.setPracticeDays(updated)
            },
        )
        StepperRow(
            label = stringResource(R.string.settings_session_length_label),
            value = settings.sessionLengthMinutes,
            unit = stringResource(R.string.settings_unit_minutes),
            min = 5,
            max = 120,
            step = 5,
            onDecrement = { viewModel.incrementSessionLength(-5, min = 5, max = 120) },
            onIncrement = { viewModel.incrementSessionLength(5, min = 5, max = 120) },
        )
        StepperRow(
            label = stringResource(R.string.settings_max_sessions_label),
            value = settings.maxSessionsPerDay,
            unit = null,
            min = 1,
            max = 10,
            step = 1,
            onDecrement = { viewModel.incrementMaxSessions(-1, min = 1, max = 10) },
            onIncrement = { viewModel.incrementMaxSessions(1, min = 1, max = 10) },
        )
        StepperRow(
            label = stringResource(R.string.settings_daily_time_budget_label),
            value = settings.dailyTimeBudgetMinutes,
            unit = stringResource(R.string.settings_unit_minutes),
            min = Settings.MIN_DAILY_TIME_BUDGET_MINUTES,
            max = Settings.MAX_DAILY_TIME_BUDGET_MINUTES,
            step = Settings.DAILY_TIME_BUDGET_STEP_MINUTES,
            onDecrement = {
                viewModel.incrementDailyTimeBudget(
                    -Settings.DAILY_TIME_BUDGET_STEP_MINUTES,
                    min = Settings.MIN_DAILY_TIME_BUDGET_MINUTES,
                    max = Settings.MAX_DAILY_TIME_BUDGET_MINUTES,
                )
            },
            onIncrement = {
                viewModel.incrementDailyTimeBudget(
                    Settings.DAILY_TIME_BUDGET_STEP_MINUTES,
                    min = Settings.MIN_DAILY_TIME_BUDGET_MINUTES,
                    max = Settings.MAX_DAILY_TIME_BUDGET_MINUTES,
                )
            },
        )
        SwitchRow(
            label = stringResource(R.string.settings_optional_reviews_label),
            checked = settings.optionalReviewsEnabled,
            onCheckedChange = { viewModel.setOptionalReviewsEnabled(it) },
        )

        SettingsDivider()

        SectionHeader(stringResource(R.string.settings_section_notifications))
        SwitchRow(
            label = stringResource(R.string.settings_daily_reminder_label),
            checked = settings.notificationsEnabled,
            onCheckedChange = { enabled ->
                viewModel.setNotificationsEnabled(enabled)
                if (enabled &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
        if (settings.notificationsEnabled) {
            NotificationTimeRow(
                hour = settings.notificationHour,
                minute = settings.notificationMinute,
                onTimeSet = { h, m -> viewModel.setNotificationTime(h, m) },
            )
            if (!notificationsGranted) {
                NotificationBlockedWarning(onOpenSettings = { openNotificationSettings(context) })
            }
        }

        SettingsDivider()

        SectionHeader(stringResource(R.string.settings_section_appearance))
        ThemeModeRow(
            current = settings.themeMode,
            onSelect = { viewModel.setThemeMode(it) },
        )
        PalettePickerSection(
            selectedPaletteId = settings.paletteId,
            onSelectPalette = { viewModel.setPaletteId(it) },
        )

        SettingsDivider()

        SectionHeader(stringResource(R.string.settings_section_vacation))
        SwitchRow(
            label = stringResource(R.string.settings_vacation_mode_label),
            checked = settings.vacationModeEnabled,
            onCheckedChange = { viewModel.setVacationMode(it) },
        )
        if (settings.vacationModeEnabled) {
            val vacationDateError by viewModel.vacationDateError.collectAsStateWithLifecycle()
            VacationDatesRow(
                startDate = settings.vacationStartDate,
                endDate = settings.vacationEndDate,
                errorMessage = vacationDateError,
                onDatesChanged = { start, end -> viewModel.setVacationDates(start, end) },
                onRetry = { viewModel.clearVacationDateError() },
            )
        }

        SettingsDivider()

        SectionHeader(stringResource(R.string.settings_section_developer))
        SwitchRow(
            label = stringResource(R.string.settings_developer_mode_label),
            checked = settings.developerModeEnabled,
            onCheckedChange = { viewModel.setDeveloperModeEnabled(it) },
        )
        if (settings.developerModeEnabled) {
            DataActionRow(
                label = stringResource(R.string.settings_developer_tools_label),
                description = stringResource(R.string.settings_developer_tools_description),
                buttonText = stringResource(R.string.settings_open_button),
                enabled = true,
                onClick = onOpenDeveloperTools,
            )
        }

        SettingsDivider()

        SectionHeader(stringResource(R.string.settings_section_data))
        if (isBackupBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(Spacing.s))
                Text(stringResource(R.string.settings_working_label), style = MaterialTheme.typography.bodyMedium)
            }
        }
        DataActionRow(
            label = stringResource(R.string.settings_export_backup_label),
            description = stringResource(R.string.settings_export_backup_description),
            buttonText = stringResource(R.string.settings_export_button),
            enabled = !isBackupBusy,
            onClick = { exportLauncher.launch("glissanki-backup-v1-$today.json") },
        )
        DataActionRow(
            label = stringResource(R.string.settings_export_csv_label),
            description = stringResource(R.string.settings_export_csv_description),
            buttonText = stringResource(R.string.settings_export_button),
            enabled = !isBackupBusy,
            onClick = { exportCsvLauncher.launch("glissanki-practice-log-$today.csv") },
        )
        DataActionRow(
            label = stringResource(R.string.settings_auto_backup_folder_label),
            description = stringResource(R.string.settings_auto_backup_folder_description, autoBackupFolderLabel),
            buttonText = stringResource(R.string.settings_choose_button),
            enabled = !isBackupBusy,
            onClick = { folderPickerLauncher.launch(null) },
        )
        val autoBackupFrequency by viewModel.autoBackupFrequency.collectAsStateWithLifecycle()
        val autoBackupKeepLastN by viewModel.autoBackupKeepLastN.collectAsStateWithLifecycle()
        val lastAutoBackupStatus by viewModel.lastAutoBackupStatus.collectAsStateWithLifecycle()
        AutoBackupFrequencyRow(
            current = autoBackupFrequency,
            onSelect = { viewModel.setAutoBackupFrequency(it) },
        )
        StepperRow(
            label = stringResource(R.string.settings_auto_backup_keep_label),
            value = autoBackupKeepLastN,
            unit = stringResource(R.string.settings_unit_backups),
            min = AUTO_BACKUP_KEEP_MIN,
            max = AUTO_BACKUP_KEEP_MAX,
            step = 1,
            onDecrement = { viewModel.incrementAutoBackupKeepLastN(-1, min = AUTO_BACKUP_KEEP_MIN, max = AUTO_BACKUP_KEEP_MAX) },
            onIncrement = { viewModel.incrementAutoBackupKeepLastN(1, min = AUTO_BACKUP_KEEP_MIN, max = AUTO_BACKUP_KEEP_MAX) },
        )
        AutoBackupStatusRow(status = lastAutoBackupStatus)
        val includeRecordingsInBackup by viewModel.includeRecordingsInBackup.collectAsStateWithLifecycle()
        SwitchRow(
            label = stringResource(R.string.settings_include_recordings_in_backup_label),
            checked = includeRecordingsInBackup,
            onCheckedChange = { viewModel.setIncludeRecordingsInBackup(it) },
        )
        DataActionRow(
            label = stringResource(R.string.settings_import_backup_label),
            description = stringResource(R.string.settings_import_backup_description),
            buttonText = stringResource(R.string.settings_import_action),
            enabled = !isBackupBusy,
            onClick = { importLauncher.launch(arrayOf("application/json")) },
        )
        DataActionRow(
            label = stringResource(R.string.settings_reset_schedule_label),
            description = stringResource(R.string.settings_reset_schedule_description),
            buttonText = stringResource(R.string.settings_reset_button),
            enabled = !isBackupBusy,
            onClick = { backupViewModel.requestDataAction(DataAction.RESET_SCHEDULE) },
        )
        DataActionRow(
            label = stringResource(R.string.settings_delete_history_label),
            description = stringResource(R.string.settings_delete_history_description),
            buttonText = stringResource(R.string.settings_delete_button),
            enabled = !isBackupBusy,
            onClick = { backupViewModel.requestDataAction(DataAction.DELETE_HISTORY) },
        )
        DataActionRow(
            label = stringResource(R.string.settings_delete_all_label),
            description = stringResource(R.string.settings_delete_all_description),
            buttonText = stringResource(R.string.settings_delete_button),
            enabled = !isBackupBusy,
            onClick = { backupViewModel.requestDataAction(DataAction.DELETE_ALL) },
        )

        Spacer(modifier = Modifier.height(Spacing.xl))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Notification permission warning
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun NotificationBlockedWarning(onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_notifications_blocked_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.settings_open_system_settings_button)) }
    }
}

/** Deep-links to this app's system notification settings (report §4.3 item 8, M28). */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    context.startActivity(intent)
}

// ─────────────────────────────────────────────────────────────────────────────
// Divider
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SettingsDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
}

// ─────────────────────────────────────────────────────────────────────────────
// Data action row (export / import)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DataActionRow(
    label: String,
    description: String,
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onClick, enabled = enabled) { Text(buttonText) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Auto-backup subsection (M40 step 4)
// ─────────────────────────────────────────────────────────────────────────────

/** Keep-last-N stepper bounds — generous enough to cover daily-for-a-month or weekly-for-a-year. */
private const val AUTO_BACKUP_KEEP_MIN = 1
private const val AUTO_BACKUP_KEEP_MAX = 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoBackupFrequencyRow(
    current: AutoBackupFrequency,
    onSelect: (AutoBackupFrequency) -> Unit,
) {
    val options = AutoBackupFrequency.entries
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_auto_backup_frequency_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        SingleChoiceSegmentedButtonRow {
            options.forEachIndexed { index, frequency ->
                SegmentedButton(
                    selected = frequency == current,
                    onClick = { onSelect(frequency) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = {
                        Text(
                            when (frequency) {
                                AutoBackupFrequency.DAILY -> stringResource(R.string.settings_auto_backup_frequency_daily)
                                AutoBackupFrequency.WEEKLY -> stringResource(R.string.settings_auto_backup_frequency_weekly)
                            },
                        )
                    },
                )
            }
        }
    }
}

/** "Last backup succeeded/failed at <time>[: <reason>]", or a placeholder if it has never run. */
@Composable
private fun AutoBackupStatusRow(status: AutoBackupStatus?) {
    val text = when {
        status == null -> stringResource(R.string.settings_auto_backup_status_none)
        status.succeeded -> stringResource(
            R.string.settings_auto_backup_status_succeeded,
            formatStatusTimestamp(status.timestamp),
        )
        else -> stringResource(
            R.string.settings_auto_backup_status_failed,
            formatStatusTimestamp(status.timestamp),
            status.reason.orEmpty(),
        )
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (status?.succeeded == false) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
    )
}

private val statusTimestampFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")

private fun formatStatusTimestamp(instant: Instant): String =
    instant.atZone(ZoneId.systemDefault()).format(statusTimestampFormatter)

// ─────────────────────────────────────────────────────────────────────────────
// Palette picker
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Palette selection section within the Appearance settings block.
 *
 * Shows a radio list of the three curated palettes, each with a three-dot color
 * swatch (primary / secondary / tertiary from the light token set). Tapping a
 * row immediately re-themes the entire app because the selection flows through
 * Settings → GlissankiTheme.
 */
@Composable
private fun PalettePickerSection(
    selectedPaletteId: String,
    onSelectPalette: (String) -> Unit,
) {
    Column {
        GlissankiPalettes.forEach { palette ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) { onSelectPalette(palette.id) }
                    .padding(horizontal = Spacing.s, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = palette.id == selectedPaletteId,
                    onClick = { onSelectPalette(palette.id) },
                )
                Text(
                    text = palette.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = Spacing.xs),
                )
                // Three-dot swatch: primary / secondary / tertiary accent colours
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    modifier = Modifier.padding(end = Spacing.s),
                ) {
                    val isSelected = palette.id == selectedPaletteId
                    listOf(
                        palette.lightTokens.primaryAccent,
                        palette.lightTokens.secondaryAccent,
                        palette.lightTokens.tertiaryAccent,
                    ).forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(
                                    if (isSelected) Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.outline,
                                        shape = CircleShape,
                                    ) else Modifier
                                ),
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Vacation date pickers (Settings-specific — not reused in onboarding)
// ─────────────────────────────────────────────────────────────────────────────

private fun epochMillisToLocalDate(millis: Long?): LocalDate? =
    millis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }

private fun localDateToEpochMillis(date: LocalDate?): Long? =
    date?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()

// ─────────────────────────────────────────────────────────────────────────────
// Import-preview date formatting (M40 step 1)
// ─────────────────────────────────────────────────────────────────────────────

private val exportedAtFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

private fun formatExportedAt(instant: Instant): String =
    instant.atZone(ZoneId.systemDefault()).toLocalDate().format(exportedAtFormatter)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VacationDatesRow(
    startDate: LocalDate?,
    endDate: LocalDate?,
    errorMessage: String?,
    onDatesChanged: (LocalDate?, LocalDate?) -> Unit,
    onRetry: () -> Unit,
) {
    var showStartPicker by rememberSaveable { mutableStateOf(false) }
    var showEndPicker by rememberSaveable { mutableStateOf(false) }

    val notSetLabel = stringResource(R.string.settings_date_not_set)

    // Start date row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { showStartPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_vacation_start_date_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = startDate?.toString() ?: notSetLabel,
            style = MaterialTheme.typography.bodyLarge,
            color = if (startDate != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // End date row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { showEndPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_vacation_end_date_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = endDate?.toString() ?: notSetLabel,
            style = MaterialTheme.typography.bodyLarge,
            color = if (endDate != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (errorMessage != null) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
        )
    }

    if (showStartPicker) {
        // Created fresh each time the dialog opens so it always reflects the latest stored
        // date, not whatever was stored the first time this row composed.
        val startState = rememberDatePickerState(initialSelectedDateMillis = localDateToEpochMillis(startDate))
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    // Confirming without picking a new date must not clear the stored one.
                    val picked = epochMillisToLocalDate(startState.selectedDateMillis) ?: startDate
                    onRetry()
                    onDatesChanged(picked, endDate)
                    showStartPicker = false
                }) { Text(stringResource(R.string.settings_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showStartPicker = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
        ) {
            DatePicker(state = startState)
        }
    }

    if (showEndPicker) {
        val endState = rememberDatePickerState(initialSelectedDateMillis = localDateToEpochMillis(endDate))
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val picked = epochMillisToLocalDate(endState.selectedDateMillis) ?: endDate
                    onRetry()
                    onDatesChanged(startDate, picked)
                    showEndPicker = false
                }) { Text(stringResource(R.string.settings_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showEndPicker = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
        ) {
            DatePicker(state = endState)
        }
    }
}
