package com.glissanki.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.glissanki.R
import com.glissanki.domain.model.ThemeMode
import com.glissanki.ui.theme.Spacing
import java.time.DayOfWeek

/**
 * Shared input-control composables used by both
 * [com.glissanki.ui.screens.settings.SettingsScreen] and
 * [com.glissanki.ui.screens.onboarding.OnboardingScreen].
 *
 * All composables and constants are `internal` — visible within the app module only.
 */

// ─────────────────────────────────────────────────────────────────────────────
// Day-of-week helpers
// ─────────────────────────────────────────────────────────────────────────────

internal val DAY_ORDER = listOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY,
)

/** Two-letter day abbreviation for [day], e.g. "Mo" for Monday. */
@Composable
internal fun dayLabel(day: DayOfWeek): String = stringResource(
    when (day) {
        DayOfWeek.MONDAY -> R.string.day_label_monday
        DayOfWeek.TUESDAY -> R.string.day_label_tuesday
        DayOfWeek.WEDNESDAY -> R.string.day_label_wednesday
        DayOfWeek.THURSDAY -> R.string.day_label_thursday
        DayOfWeek.FRIDAY -> R.string.day_label_friday
        DayOfWeek.SATURDAY -> R.string.day_label_saturday
        DayOfWeek.SUNDAY -> R.string.day_label_sunday
    },
)

// ─────────────────────────────────────────────────────────────────────────────
// Practice days
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun PracticeDaysRow(
    selected: Set<DayOfWeek>,
    onToggle: (DayOfWeek) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.s, vertical = Spacing.rowVertical),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        DAY_ORDER.forEach { day ->
            FilterChip(
                selected = day in selected,
                onClick = { onToggle(day) },
                label = { Text(dayLabel(day)) },
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Generic stepper row
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun StepperRow(
    label: String,
    value: Int,
    unit: String?,
    min: Int,
    max: Int,
    step: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        val decreaseDescription = stringResource(R.string.settings_controls_decrease_content_description, label)
        IconButton(
            onClick = onDecrement,
            enabled = value - step >= min,
            modifier = Modifier.semantics { contentDescription = decreaseDescription },
        ) {
            Text(stringResource(R.string.settings_controls_stepper_decrement_symbol), style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = if (unit != null) "$value $unit" else value.toString(),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.width(Spacing.controlWidth),
        )
        val increaseDescription = stringResource(R.string.settings_controls_increase_content_description, label)
        IconButton(
            onClick = onIncrement,
            enabled = value + step <= max,
            modifier = Modifier.semantics { contentDescription = increaseDescription },
        ) {
            Text(stringResource(R.string.settings_controls_stepper_increment_symbol), style = MaterialTheme.typography.titleLarge)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Generic switch row
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Notification time row + time-picker dialog
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationTimeRow(
    hour: Int,
    minute: Int,
    onTimeSet: (Int, Int) -> Unit,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val timeState = rememberTimePickerState(initialHour = hour, initialMinute = minute)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { showPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_controls_reminder_time),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "%02d:%02d".format(hour, minute),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    onTimeSet(timeState.hour, timeState.minute)
                    showPicker = false
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.common_cancel)) }
            },
            text = { TimePicker(state = timeState) },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Theme mode segmented button
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeModeRow(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    val options = ThemeMode.entries
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_controls_theme_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        SingleChoiceSegmentedButtonRow {
            options.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = mode == current,
                    onClick = { onSelect(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = {
                        Text(
                            when (mode) {
                                ThemeMode.SYSTEM -> stringResource(R.string.settings_controls_theme_system)
                                ThemeMode.LIGHT  -> stringResource(R.string.settings_controls_theme_light)
                                ThemeMode.DARK   -> stringResource(R.string.settings_controls_theme_dark)
                            }
                        )
                    },
                )
            }
        }
    }
}
