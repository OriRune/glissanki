package com.glissanki.ui.screens.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.ui.theme.Spacing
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
 * All draft state (report §4.1, M27) lives in [OnboardingViewModel], backed by a
 * `SavedStateHandle`, so it survives rotation and process death — this composable holds no
 * local draft state of its own (aside from the transient custom-instrument text field).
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
    // Draft state owned by the VM (SavedStateHandle-backed); persisted only on complete()
    // or left as-is on skip().
    val practiceDaysRaw by viewModel.practiceDays.collectAsStateWithLifecycle()
    val practiceDays = practiceDaysRaw.map { DayOfWeek.of(it) }.toSet()
    val sessionLength by viewModel.sessionLength.collectAsStateWithLifecycle()
    val maxSessions by viewModel.maxSessions.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val notifHour by viewModel.notifHour.collectAsStateWithLifecycle()
    val notifMinute by viewModel.notifMinute.collectAsStateWithLifecycle()
    val selectedInstruments by viewModel.selectedInstruments.collectAsStateWithLifecycle()

    val step by viewModel.step.collectAsStateWithLifecycle()

    // Requests POST_NOTIFICATIONS in context, right when the user opts in on this step —
    // not on cold start (report §4.3 item 8, M28). Below API 33 the permission doesn't exist,
    // so the request is simply never launched.
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Settings screen reflects the actual OS grant independently of this draft. */ }
    val onNotificationsEnabledChange: (Boolean) -> Unit = { enabled ->
        viewModel.setNotificationsEnabled(enabled)
        if (enabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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
                totalSteps = OnboardingViewModel.TOTAL_STEPS + 1,
                modifier = Modifier.weight(1f),
            )
            // Hide "Skip" on the final summary step — user has already gone through all steps.
            if (step < OnboardingViewModel.TOTAL_STEPS) {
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
                        onToggle = { day -> viewModel.togglePracticeDay(day) },
                    )
                    2 -> SessionLengthStep(
                        value = sessionLength,
                        onDecrement = { viewModel.setSessionLength(sessionLength - 5) },
                        onIncrement = { viewModel.setSessionLength(sessionLength + 5) },
                    )
                    3 -> MaxSessionsStep(
                        value = maxSessions,
                        onDecrement = { viewModel.setMaxSessions(maxSessions - 1) },
                        onIncrement = { viewModel.setMaxSessions(maxSessions + 1) },
                    )
                    4 -> NotificationStep(
                        enabled = notificationsEnabled,
                        hour = notifHour,
                        minute = notifMinute,
                        onEnabledChange = onNotificationsEnabledChange,
                        onTimeSet = { h, m -> viewModel.setNotificationTime(h, m) },
                    )
                    5 -> InstrumentsStep(
                        selectedInstruments = selectedInstruments,
                        onToggle = { instrument -> viewModel.toggleInstrument(instrument) },
                        onAddCustom = { instrument -> viewModel.addCustomInstrument(instrument) },
                        onRemove = { instrument -> viewModel.removeInstrument(instrument) },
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
                OutlinedButton(onClick = { viewModel.prevStep() }) { Text("Back") }
            }
            Spacer(modifier = Modifier.weight(1f))
            if (step < OnboardingViewModel.TOTAL_STEPS) {
                Button(onClick = { viewModel.nextStep() }) { Text("Next") }
            } else {
                Button(onClick = {
                    viewModel.complete()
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
    var customInput by rememberSaveable { mutableStateOf("") }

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
