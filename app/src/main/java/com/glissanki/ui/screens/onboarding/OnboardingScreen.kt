package com.glissanki.ui.screens.onboarding

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.Settings
import com.glissanki.ui.components.DAY_LABELS
import com.glissanki.ui.components.DAY_ORDER
import com.glissanki.ui.components.NotificationTimeRow
import com.glissanki.ui.components.PracticeDaysRow
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.SwitchRow
import java.time.DayOfWeek

/**
 * Multi-step onboarding wizard shown on first launch.
 *
 * Steps:
 *   0 Welcome        — introduction, no input
 *   1 Practice days  — which days to schedule sessions ([PracticeDaysRow])
 *   2 Session length — minutes per session ([StepperRow])
 *   3 Max sessions   — sessions per day ([StepperRow])
 *   4 Notifications  — opt-in + reminder time ([SwitchRow] + [NotificationTimeRow])
 *   5 Finish         — summary + "Get Started"
 *
 * All draft state is held locally in Compose state seeded from [Settings.DEFAULT].
 * Nothing is persisted until the user taps "Get Started" ([OnboardingViewModel.complete])
 * or "Skip" ([OnboardingViewModel.skip]).
 *
 * After either action, [Settings.onboardingComplete] flips to `true` in DataStore,
 * which [com.glissanki.GlissankiApp] observes and uses to reactively swap to the
 * main app shell — no explicit navigation call is needed from [onFinished].
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit = {},
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory),
) {
    // Draft state seeded from defaults; persisted only on complete() or left as-is on skip().
    var practiceDays by remember { mutableStateOf(Settings.DEFAULT.practiceDays) }
    var sessionLength by remember { mutableStateOf(Settings.DEFAULT.sessionLengthMinutes) }
    var maxSessions by remember { mutableStateOf(Settings.DEFAULT.maxSessionsPerDay) }
    var notificationsEnabled by remember { mutableStateOf(Settings.DEFAULT.notificationsEnabled) }
    var notifHour by remember { mutableStateOf(Settings.DEFAULT.notificationHour) }
    var notifMinute by remember { mutableStateOf(Settings.DEFAULT.notificationMinute) }

    var step by remember { mutableStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {

        // ── Top row: step indicator + skip ───────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepIndicator(
                currentStep = step,
                totalSteps = TOTAL_STEPS + 1,
                modifier = Modifier.weight(1f),
            )
            // Hide "Skip" on the final summary step — user has already gone through all steps.
            if (step < TOTAL_STEPS) {
                TextButton(onClick = {
                    viewModel.skip()
                    onFinished()
                }) {
                    Text("Skip")
                }
            }
        }

        // ── Scrollable step content ───────────────────────────────────────────
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            when (step) {
                0 -> WelcomeStep()
                1 -> PracticeDaysStep(
                    selected = practiceDays,
                    onToggle = { day ->
                        practiceDays = if (day in practiceDays) practiceDays - day
                                      else practiceDays + day
                    },
                )
                2 -> SessionLengthStep(
                    value = sessionLength,
                    onDecrement = { sessionLength -= 5 },
                    onIncrement = { sessionLength += 5 },
                )
                3 -> MaxSessionsStep(
                    value = maxSessions,
                    onDecrement = { maxSessions-- },
                    onIncrement = { maxSessions++ },
                )
                4 -> NotificationStep(
                    enabled = notificationsEnabled,
                    hour = notifHour,
                    minute = notifMinute,
                    onEnabledChange = { notificationsEnabled = it },
                    onTimeSet = { h, m -> notifHour = h; notifMinute = m },
                )
                5 -> FinishStep(
                    practiceDays = practiceDays,
                    sessionLength = sessionLength,
                    maxSessions = maxSessions,
                    notificationsEnabled = notificationsEnabled,
                    notifHour = notifHour,
                    notifMinute = notifMinute,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        // ── Bottom navigation ─────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (step > 0) {
                OutlinedButton(onClick = { step-- }) { Text("Back") }
            }
            Spacer(modifier = Modifier.weight(1f))
            if (step < TOTAL_STEPS) {
                Button(onClick = { step++ }) { Text("Next") }
            } else {
                Button(onClick = {
                    viewModel.complete(
                        practiceDays = practiceDays,
                        sessionLengthMinutes = sessionLength,
                        maxSessionsPerDay = maxSessions,
                        notificationsEnabled = notificationsEnabled,
                        notificationHour = notifHour,
                        notificationMinute = notifMinute,
                    )
                    onFinished()
                }) {
                    Text("Get Started")
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step indicator (dot-row)
// ─────────────────────────────────────────────────────────────────────────────

private const val TOTAL_STEPS = 5 // indices 0..5

/**
 * A row of [totalSteps] dots. Dots at indices ≤ [currentStep] are filled with
 * [MaterialTheme.colorScheme.primary]; the rest use [MaterialTheme.colorScheme.outlineVariant].
 * The active dot is slightly larger for emphasis.
 */
@Composable
private fun StepIndicator(
    currentStep: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(totalSteps) { i ->
            Box(
                modifier = Modifier
                    .size(if (i == currentStep) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (i <= currentStep) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 0 — Welcome
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun WelcomeStep() {
    Column {
        Text(
            text = "Welcome to Glissanki",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Let's set up your practice schedule.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "You can change any of these settings later in the Settings tab.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 1 — Practice days
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PracticeDaysStep(
    selected: Set<DayOfWeek>,
    onToggle: (DayOfWeek) -> Unit,
) {
    Column {
        Text(
            text = "Which days do you practice?",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Glissanki will schedule sessions on these days.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        PracticeDaysRow(selected = selected, onToggle = onToggle)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 2 — Session length
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SessionLengthStep(
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Column {
        Text(
            text = "How long is each session?",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "This is the time allocated per practice session.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        StepperRow(
            label = "Session length",
            value = value,
            unit = "min",
            min = 5,
            max = 120,
            step = 5,
            onDecrement = onDecrement,
            onIncrement = onIncrement,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 3 — Max sessions
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun MaxSessionsStep(
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Column {
        Text(
            text = "How many sessions per day?",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "The maximum number of pieces Glissanki will schedule each day.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        StepperRow(
            label = "Max sessions per day",
            value = value,
            unit = null,
            min = 1,
            max = 10,
            step = 1,
            onDecrement = onDecrement,
            onIncrement = onIncrement,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 4 — Notifications
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun NotificationStep(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    onEnabledChange: (Boolean) -> Unit,
    onTimeSet: (Int, Int) -> Unit,
) {
    Column {
        Text(
            text = "Daily reminder",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Get a daily notification when it's time to practice.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        SwitchRow(
            label = "Enable daily reminder",
            checked = enabled,
            onCheckedChange = onEnabledChange,
        )
        if (enabled) {
            NotificationTimeRow(
                hour = hour,
                minute = minute,
                onTimeSet = onTimeSet,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Step 5 — Finish (summary)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun FinishStep(
    practiceDays: Set<DayOfWeek>,
    sessionLength: Int,
    maxSessions: Int,
    notificationsEnabled: Boolean,
    notifHour: Int,
    notifMinute: Int,
) {
    Column {
        Text(
            text = "You're all set!",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Here's a summary of your settings:",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(16.dp))
        SummaryRow(label = "Practice days", value = formatPracticeDays(practiceDays))
        SummaryRow(label = "Session length", value = "$sessionLength min")
        SummaryRow(label = "Max sessions",   value = "$maxSessions per day")
        SummaryRow(
            label = "Reminder",
            value = if (notificationsEnabled) "%02d:%02d".format(notifHour, notifMinute) else "Off",
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "You can change these any time in the Settings tab.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Helpers
// ─────────────────────────────────────────────────────────────────────────────

private fun formatPracticeDays(days: Set<DayOfWeek>): String = when {
    days.size == 7 -> "Every day"
    days.isEmpty() -> "None"
    else -> DAY_ORDER.filter { it in days }.joinToString(", ") { DAY_LABELS[it] ?: it.name.take(2) }
}
