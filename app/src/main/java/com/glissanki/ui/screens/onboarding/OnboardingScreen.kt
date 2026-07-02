package com.glissanki.ui.screens.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.ui.theme.Spacing
import com.glissanki.domain.model.Settings
import com.glissanki.ui.components.DAY_LABELS
import com.glissanki.ui.components.DAY_ORDER
import com.glissanki.ui.components.NotificationTimeRow
import com.glissanki.ui.components.PracticeDaysRow
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.SwitchRow
import com.glissanki.ui.components.glissankiTextFieldColors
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
 *   5 Instruments    — what instruments the user plays (multi-select + custom entry)
 *   6 Finish         — summary + "Get Started"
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
    var selectedInstruments by remember { mutableStateOf<List<String>>(emptyList()) }

    var step by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {

        // ── Top row: step indicator + skip ───────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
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

        // ── Scrollable step content (fades between steps) ─────────────────────
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "onboarding_step_content",
            modifier = Modifier.weight(1f),
        ) { currentStep ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screenHorizontal),
            ) {
                Spacer(modifier = Modifier.height(Spacing.xl))
                when (currentStep) {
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
                    5 -> InstrumentsStep(
                        selectedInstruments = selectedInstruments,
                        onToggle = { instrument ->
                            selectedInstruments = if (instrument in selectedInstruments) {
                                selectedInstruments - instrument
                            } else {
                                selectedInstruments + instrument
                            }
                        },
                        onAddCustom = { instrument ->
                            if (instrument.isNotBlank() && instrument !in selectedInstruments) {
                                selectedInstruments = selectedInstruments + instrument
                            }
                        },
                        onRemove = { instrument ->
                            selectedInstruments = selectedInstruments - instrument
                        },
                    )
                    6 -> FinishStep(
                        practiceDays = practiceDays,
                        sessionLength = sessionLength,
                        maxSessions = maxSessions,
                        notificationsEnabled = notificationsEnabled,
                        notifHour = notifHour,
                        notifMinute = notifMinute,
                        instruments = selectedInstruments,
                    )
                }
                Spacer(modifier = Modifier.height(Spacing.l))
            }
        }

        // ── Bottom navigation ─────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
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
                        userInstruments = selectedInstruments,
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

private const val TOTAL_STEPS = 6 // indices 0..6

/**
 * A row of [totalSteps] dots. Dots at indices ≤ [currentStep] are filled with
 * [MaterialTheme.colorScheme.primary]; the rest use [MaterialTheme.colorScheme.outlineVariant].
 * The active dot is slightly larger for emphasis.
 */
/**
 * A row of [totalSteps] dots. Dots at indices ≤ [currentStep] are filled with
 * [MaterialTheme.colorScheme.primary]; the rest use [MaterialTheme.colorScheme.outlineVariant].
 * The active dot is slightly larger; both size and colour animate on step change.
 */
@Composable
private fun StepIndicator(
    currentStep: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(totalSteps) { i ->
            val dotSize by animateDpAsState(
                targetValue = if (i == currentStep) Spacing.m else Spacing.s,
                label = "dot_size_$i",
            )
            val dotColor by animateColorAsState(
                targetValue = if (i <= currentStep) MaterialTheme.colorScheme.primary
                              else MaterialTheme.colorScheme.outlineVariant,
                label = "dot_color_$i",
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(dotColor),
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
        Spacer(modifier = Modifier.height(Spacing.m))
        Text(
            text = "Let's set up your practice schedule.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(Spacing.s))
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
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "Glissanki will schedule sessions on these days.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.l))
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
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "This is the time allocated per practice session.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.l))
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
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "The maximum number of pieces Glissanki will schedule each day.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.l))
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
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "Get a daily notification when it's time to practice.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.l))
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
    instruments: List<String>,
) {
    Column {
        Text(
            text = "You're all set!",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(Spacing.m))
        Text(
            text = "Here's a summary of your settings:",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(Spacing.l))
        SummaryRow(label = "Practice days", value = formatPracticeDays(practiceDays))
        SummaryRow(label = "Session length", value = "$sessionLength min")
        SummaryRow(label = "Max sessions",   value = "$maxSessions per day")
        SummaryRow(
            label = "Reminder",
            value = if (notificationsEnabled) "%02d:%02d".format(notifHour, notifMinute) else "Off",
        )
        SummaryRow(
            label = "Instruments",
            value = instruments.ifEmpty { listOf("None selected") }.joinToString(", "),
        )
        Spacer(modifier = Modifier.height(Spacing.l))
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
            .padding(vertical = Spacing.xs),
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
// Step 5 — Instruments
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Onboarding step that lets the user pick which instruments they play.
 *
 * Displays a two-column grid of [FilterChip]s for [STANDARD_ORCHESTRA_INSTRUMENTS].
 * Selected instruments appear at the top as removable [InputChip]s. A free-text
 * [OutlinedTextField] allows adding custom entries not in the standard list.
 */
@Composable
private fun InstrumentsStep(
    selectedInstruments: List<String>,
    onToggle: (String) -> Unit,
    onAddCustom: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var customInput by remember { mutableStateOf("") }

    Column {
        Text(
            text = "What do you play?",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "Select all that apply. You can add more later in the Settings tab.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ── Selected instruments (removable chips) ────────────────────────────
        if (selectedInstruments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(Spacing.l))
            Text(
                text = "Selected",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(Spacing.xs))
            val chunkedSelected = selectedInstruments.chunked(2)
            chunkedSelected.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    row.forEach { instrument ->
                        InputChip(
                            selected = true,
                            onClick = { onRemove(instrument) },
                            label = { Text(instrument) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // ── Standard instrument chip grid ─────────────────────────────────────
        Spacer(modifier = Modifier.height(Spacing.l))
        Text(
            text = "Standard instruments",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.xs))
        val chunked = STANDARD_ORCHESTRA_INSTRUMENTS.chunked(2)
        chunked.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                row.forEach { instrument ->
                    FilterChip(
                        selected = instrument in selectedInstruments,
                        onClick = { onToggle(instrument) },
                        label = { Text(instrument) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }

        // ── Custom instrument entry ───────────────────────────────────────────
        Spacer(modifier = Modifier.height(Spacing.l))
        Text(
            text = "Not listed? Add your own",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(Spacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            OutlinedTextField(
                value = customInput,
                onValueChange = { customInput = it },
                label = { Text("Instrument name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        val trimmed = customInput.trim()
                        if (trimmed.isNotBlank()) {
                            onAddCustom(trimmed)
                            customInput = ""
                        }
                    },
                ),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    val trimmed = customInput.trim()
                    if (trimmed.isNotBlank()) {
                        onAddCustom(trimmed)
                        customInput = ""
                    }
                },
                enabled = customInput.isNotBlank(),
            ) { Text("Add") }
        }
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
