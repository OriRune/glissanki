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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

internal val DAY_LABELS = mapOf(
    DayOfWeek.MONDAY    to "Mo",
    DayOfWeek.TUESDAY   to "Tu",
    DayOfWeek.WEDNESDAY to "We",
    DayOfWeek.THURSDAY  to "Th",
    DayOfWeek.FRIDAY    to "Fr",
    DayOfWeek.SATURDAY  to "Sa",
    DayOfWeek.SUNDAY    to "Su",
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
                label = { Text(DAY_LABELS[day] ?: day.name.take(2)) },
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
        IconButton(
            onClick = onDecrement,
            enabled = value - step >= min,
            modifier = Modifier.semantics { contentDescription = "Decrease $label" },
        ) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = if (unit != null) "$value $unit" else value.toString(),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.width(Spacing.controlWidth),
        )
        IconButton(
            onClick = onIncrement,
            enabled = value + step <= max,
            modifier = Modifier.semantics { contentDescription = "Increase $label" },
        ) {
            Text("+", style = MaterialTheme.typography.titleLarge)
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
            .clickable { showPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Reminder time",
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
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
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
            text = "Theme",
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
                                ThemeMode.SYSTEM -> "System"
                                ThemeMode.LIGHT  -> "Light"
                                ThemeMode.DARK   -> "Dark"
                            }
                        )
                    },
                )
            }
        }
    }
}
