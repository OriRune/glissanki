package com.glissanki.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { backupViewModel.prepareImport(it) } }

    // Backup state dialogs
    when (val state = backupState) {
        is BackupViewModel.State.AwaitingConfirmation -> {
            ConfirmDialog(
                title = "Replace all data?",
                body = "This will permanently delete all current data and replace it " +
                    "with ${state.songCount} song(s) and ${state.logCount} " +
                    "practice log(s) from the backup file. This cannot be undone.",
                confirmLabel = "Import",
                destructive = true,
                onConfirm = { backupViewModel.confirmImport() },
                onDismiss = { backupViewModel.dismiss() },
            )
        }
        is BackupViewModel.State.Success -> {
            AlertDialog(
                onDismissRequest = { backupViewModel.dismiss() },
                title = { Text("Done") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.dismiss() }) { Text("OK") }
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
                title = { Text("Error") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.dismiss() }) { Text("OK") }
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
        SectionHeader("Practice")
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
            label = "Session length",
            value = settings.sessionLengthMinutes,
            unit = "min",
            min = 5,
            max = 120,
            step = 5,
            onDecrement = { viewModel.incrementSessionLength(-5, min = 5, max = 120) },
            onIncrement = { viewModel.incrementSessionLength(5, min = 5, max = 120) },
        )
        StepperRow(
            label = "Max sessions per day",
            value = settings.maxSessionsPerDay,
            unit = null,
            min = 1,
            max = 10,
            step = 1,
            onDecrement = { viewModel.incrementMaxSessions(-1, min = 1, max = 10) },
            onIncrement = { viewModel.incrementMaxSessions(1, min = 1, max = 10) },
        )
        SwitchRow(
            label = "Optional reviews",
            checked = settings.optionalReviewsEnabled,
            onCheckedChange = { viewModel.setOptionalReviewsEnabled(it) },
        )

        SettingsDivider()

        SectionHeader("Notifications")
        SwitchRow(
            label = "Daily reminder",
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

        SectionHeader("Appearance")
        ThemeModeRow(
            current = settings.themeMode,
            onSelect = { viewModel.setThemeMode(it) },
        )
        PalettePickerSection(
            selectedPaletteId = settings.paletteId,
            onSelectPalette = { viewModel.setPaletteId(it) },
        )

        SettingsDivider()

        SectionHeader("Vacation")
        SwitchRow(
            label = "Vacation mode",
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

        SectionHeader("Developer")
        SwitchRow(
            label = "Developer mode",
            checked = settings.developerModeEnabled,
            onCheckedChange = { viewModel.setDeveloperModeEnabled(it) },
        )
        if (settings.developerModeEnabled) {
            DataActionRow(
                label = "Developer tools",
                description = "Scheduler debugging, sample data, and database inspection",
                buttonText = "Open",
                enabled = true,
                onClick = onOpenDeveloperTools,
            )
        }

        SettingsDivider()

        SectionHeader("Data")
        if (isBackupBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(Spacing.s))
                Text("Working…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        DataActionRow(
            label = "Export backup",
            description = "Save all songs and practice data to a JSON file",
            buttonText = "Export",
            enabled = !isBackupBusy,
            onClick = { exportLauncher.launch("glissanki-backup-v1-$today.json") },
        )
        DataActionRow(
            label = "Import backup",
            description = "Restore from a backup file (replaces all current data)",
            buttonText = "Import",
            enabled = !isBackupBusy,
            onClick = { importLauncher.launch(arrayOf("application/json")) },
        )
        DataActionRow(
            label = "Reset schedule",
            description = "Regenerate today's pending tasks from current repertoire and settings",
            buttonText = "Reset",
            enabled = !isBackupBusy,
            onClick = { backupViewModel.requestDataAction(DataAction.RESET_SCHEDULE) },
        )
        DataActionRow(
            label = "Delete practice history",
            description = "Permanently delete all practice logs and mastery history",
            buttonText = "Delete",
            enabled = !isBackupBusy,
            onClick = { backupViewModel.requestDataAction(DataAction.DELETE_HISTORY) },
        )
        DataActionRow(
            label = "Delete all data",
            description = "Permanently delete all songs, logs, history, and scheduled tasks",
            buttonText = "Delete",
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
            text = "Notifications are blocked in system settings — reminders won't appear.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOpenSettings) { Text("Open settings") }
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
                    .clickable { onSelectPalette(palette.id) }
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

private val ISO_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun epochMillisToIso(millis: Long?): String? =
    millis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().format(ISO_DATE_FMT)
    }

private fun isoToEpochMillis(iso: String?): Long? =
    iso?.let {
        runCatching {
            LocalDate.parse(it).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VacationDatesRow(
    startDate: String?,
    endDate: String?,
    errorMessage: String?,
    onDatesChanged: (String?, String?) -> Unit,
    onRetry: () -> Unit,
) {
    var showStartPicker by rememberSaveable { mutableStateOf(false) }
    var showEndPicker by rememberSaveable { mutableStateOf(false) }

    // Start date row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showStartPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Start date",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = startDate ?: "Not set",
            style = MaterialTheme.typography.bodyLarge,
            color = if (startDate != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // End date row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showEndPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "End date",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = endDate ?: "Not set",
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
        val startState = rememberDatePickerState(initialSelectedDateMillis = isoToEpochMillis(startDate))
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    // Confirming without picking a new date must not clear the stored one.
                    val iso = epochMillisToIso(startState.selectedDateMillis) ?: startDate
                    onRetry()
                    onDatesChanged(iso, endDate)
                    showStartPicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showStartPicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = startState)
        }
    }

    if (showEndPicker) {
        val endState = rememberDatePickerState(initialSelectedDateMillis = isoToEpochMillis(endDate))
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val iso = epochMillisToIso(endState.selectedDateMillis) ?: endDate
                    onRetry()
                    onDatesChanged(startDate, iso)
                    showEndPicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showEndPicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = endState)
        }
    }
}
