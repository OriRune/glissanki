package com.glissanki.ui.screens.settings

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.ui.components.ConfirmDialog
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

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let { backupViewModel.exportBackup(it) } }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { backupViewModel.prepareImport(it) } }

    // Backup state dialogs
    when (val state = backupState) {
        is BackupViewModel.State.AwaitingConfirmation -> {
            AlertDialog(
                onDismissRequest = { backupViewModel.dismiss() },
                title = { Text("Replace all data?") },
                text = {
                    Text(
                        "This will permanently delete all current data and replace it " +
                            "with ${state.songCount} song(s) and ${state.logCount} " +
                            "practice log(s) from the backup file. This cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.confirmImport() }) { Text("Import") }
                },
                dismissButton = {
                    TextButton(onClick = { backupViewModel.dismiss() }) { Text("Cancel") }
                },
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
            .padding(vertical = 8.dp),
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
            onDecrement = { viewModel.setSessionLength(settings.sessionLengthMinutes - 5) },
            onIncrement = { viewModel.setSessionLength(settings.sessionLengthMinutes + 5) },
        )
        StepperRow(
            label = "Max sessions per day",
            value = settings.maxSessionsPerDay,
            unit = null,
            min = 1,
            max = 10,
            step = 1,
            onDecrement = { viewModel.setMaxSessions(settings.maxSessionsPerDay - 1) },
            onIncrement = { viewModel.setMaxSessions(settings.maxSessionsPerDay + 1) },
        )

        SettingsDivider()

        SectionHeader("Notifications")
        SwitchRow(
            label = "Daily reminder",
            checked = settings.notificationsEnabled,
            onCheckedChange = { viewModel.setNotificationsEnabled(it) },
        )
        if (settings.notificationsEnabled) {
            NotificationTimeRow(
                hour = settings.notificationHour,
                minute = settings.notificationMinute,
                onTimeSet = { h, m -> viewModel.setNotificationTime(h, m) },
            )
        }

        SettingsDivider()

        SectionHeader("Appearance")
        ThemeModeRow(
            current = settings.themeMode,
            onSelect = { viewModel.setThemeMode(it) },
        )
        PalettePickerSection(
            selectedPaletteId = settings.paletteId,
            dynamicColor = settings.dynamicColor,
            onSelectPalette = { viewModel.setPaletteId(it) },
            onSetDynamicColor = { viewModel.setDynamicColor(it) },
        )

        SettingsDivider()

        SectionHeader("Vacation")
        SwitchRow(
            label = "Vacation mode",
            checked = settings.vacationModeEnabled,
            onCheckedChange = { viewModel.setVacationMode(it) },
        )
        if (settings.vacationModeEnabled) {
            VacationDatesRow(
                startDate = settings.vacationStartDate,
                endDate = settings.vacationEndDate,
                onDatesChanged = { start, end -> viewModel.setVacationDates(start, end) },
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

        Spacer(modifier = Modifier.height(24.dp))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Divider
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SettingsDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
            .padding(horizontal = 16.dp, vertical = 8.dp),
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
 * Shows a radio list of available palettes, each with a three-dot color swatch
 * (primary / secondary / tertiary from the light scheme). Tapping a row
 * immediately re-themes the entire app because the selection flows through
 * Settings → GlissankiTheme.
 *
 * The "Material You" switch demotes the selected palette to a fallback — when
 * active on Android 12+, wallpaper-derived colors take over. A caption explains
 * this so users aren't confused if their selected palette appears to have no effect.
 */
@Composable
private fun PalettePickerSection(
    selectedPaletteId: String,
    dynamicColor: Boolean,
    onSelectPalette: (String) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
) {
    Column {
        GlissankiPalettes.forEach { palette ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPalette(palette.id) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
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
                        .padding(start = 4.dp),
                )
                // Three-dot swatch: primary / secondary / tertiary from the light scheme
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    listOf(
                        palette.light.primary,
                        palette.light.secondary,
                        palette.light.tertiary,
                    ).forEach { color ->
                        val isSelected = palette.id == selectedPaletteId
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

        SwitchRow(
            label = "Material You (wallpaper colors)",
            checked = dynamicColor,
            onCheckedChange = onSetDynamicColor,
        )
        Text(
            text = "On Android 12+, this overrides the palette above with colors from your wallpaper.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VacationDatesRow(
    startDate: String?,
    endDate: String?,
    onDatesChanged: (String?, String?) -> Unit,
) {
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    val startState = rememberDatePickerState()
    val endState   = rememberDatePickerState()

    // Start date row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showStartPicker = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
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

    if (showStartPicker) {
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val iso = epochMillisToIso(startState.selectedDateMillis)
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
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val iso = epochMillisToIso(endState.selectedDateMillis)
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
