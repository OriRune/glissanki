package com.glissanki.ui.screens.developer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SchedulerEngine
import com.glissanki.ui.components.ConfirmDialog
import com.glissanki.ui.components.MasteryLevelDot
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.SwitchRow
import com.glissanki.ui.theme.Spacing
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate

/**
 * Developer tools screen — accessible from Settings when Developer mode is enabled.
 *
 * Provides tools for scheduler and database testing:
 * - Schedule: recalculate.
 * - Sample data: generate sample repertoire; clear generated data.
 * - Simulation: simulate missed days; toggle vacation.
 * - Inspection: DB counts/status; priority score breakdown.
 * - Debug: toggle debug logging; export debug snapshot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperToolsScreen(
    onBack: () -> Unit,
    viewModel: DeveloperViewModel = viewModel(factory = DeveloperViewModel.Factory),
) {
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val dbCounts by viewModel.dbCounts.collectAsStateWithLifecycle()
    val priorityScores by viewModel.priorityScores.collectAsStateWithLifecycle()
    val songTitles by viewModel.songTitles.collectAsStateWithLifecycle()
    val missedDaysCount by viewModel.missedDaysCount.collectAsStateWithLifecycle()

    val today = LocalDate.now().toString()

    val debugExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let { viewModel.exportDebug(it) } }

    val isBusy = actionState is DeveloperViewModel.ActionState.Loading

    // Dialogs
    when (val state = actionState) {
        is DeveloperViewModel.ActionState.ConfirmDestructive -> {
            ConfirmDialog(
                title = state.label,
                body = state.message,
                confirmLabel = "Confirm",
                destructive = true,
                onConfirm = { viewModel.confirmAction() },
                onDismiss = { viewModel.dismiss() },
            )
        }
        is DeveloperViewModel.ActionState.Success -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismiss() },
                title = { Text("Done") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismiss() }) { Text("OK") }
                },
            )
        }
        is DeveloperViewModel.ActionState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismiss() },
                title = { Text("Error") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismiss() }) { Text("OK") }
                },
            )
        }
        else -> {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Developer tools") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(vertical = Spacing.s),
        ) {
            // ── Schedule ─────────────────────────────────────────────────────
            SectionHeader("Schedule")
            DevActionRow(
                label = "Recalculate schedule",
                description = "Regenerate today's pending tasks from current repertoire and settings",
                buttonText = "Run",
                enabled = !isBusy,
                onClick = { viewModel.recalculate() },
            )

            DevDivider()

            // ── Sample data ──────────────────────────────────────────────────
            SectionHeader("Sample data")
            DevActionRow(
                label = "Generate sample repertoire",
                description = "Insert 8 sample songs with practice history so the scheduler has realistic data",
                buttonText = "Generate",
                enabled = !isBusy,
                onClick = { viewModel.generateSample() },
            )
            DevActionRow(
                label = "Clear generated test data",
                description = "Delete all rows with IDs starting with \"sample-\" — real data is unaffected",
                buttonText = "Clear",
                enabled = !isBusy,
                onClick = { viewModel.requestClearGenerated() },
            )

            DevDivider()

            // ── Simulation ───────────────────────────────────────────────────
            SectionHeader("Simulation")
            StepperRow(
                label = "Missed days to simulate",
                value = missedDaysCount,
                unit = "days",
                min = 1,
                max = 30,
                step = 1,
                onDecrement = { viewModel.setMissedDaysCount(missedDaysCount - 1) },
                onIncrement = { viewModel.setMissedDaysCount(missedDaysCount + 1) },
            )
            DevActionRow(
                label = "Simulate missed practice",
                description = "Insert $missedDaysCount MISSED task(s) for past practice days so missedModifier activates",
                buttonText = "Simulate",
                enabled = !isBusy,
                onClick = { viewModel.requestSimulateMissed() },
            )
            DevActionRow(
                label = if (settings.vacationModeEnabled) "Clear vacation (7-day)" else "Simulate vacation (7-day)",
                description = if (settings.vacationModeEnabled)
                    "Vacation active: ${settings.vacationStartDate} → ${settings.vacationEndDate}. Tap to clear."
                else
                    "Enable vacation mode with a 7-day window starting today",
                buttonText = if (settings.vacationModeEnabled) "Clear" else "Set",
                enabled = !isBusy,
                onClick = { viewModel.toggleVacation() },
            )

            DevDivider()

            // ── Inspection ───────────────────────────────────────────────────
            SectionHeader("Database counts")
            if (dbCounts == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.l),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }
            } else {
                val c = dbCounts!!
                DevStatRow("Songs", "${c.activeSongs} active, ${c.retiredSongs} retired")
                DevStatRow("Practice logs", "${c.practiceLogs}")
                DevStatRow("Mastery history", "${c.masteryHistory}")
                DevStatRow("Scheduled tasks", "${c.scheduledTasks} (${c.taskSongs} task-songs)")
            }

            DevDivider()

            // ── Scheduling engine (M33 A/B) ───────────────────────────────────
            SectionHeader("Scheduling engine")
            SchedulerEngine.entries.forEach { engine ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.schedulerEngine == engine,
                        onClick = { viewModel.setSchedulerEngine(engine) },
                    )
                    Text(
                        text = engine.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            DevDivider()

            SectionHeader("Priority scores — today")
            if (priorityScores == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.l),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }
            } else if (priorityScores!!.isEmpty()) {
                Text(
                    text = "No active songs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                )
            } else {
                priorityScores!!.forEach { score ->
                    val title = songTitles[score.songId] ?: score.songId
                    PriorityScoreRow(title = title, score = score)
                }
            }

            DevDivider()

            // ── Mastery indicator style ───────────────────────────────────────
            SectionHeader("Mastery indicator style")
            MasteryIndicatorStyle.entries.forEach { style ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.masteryIndicatorStyle == style,
                        onClick = { viewModel.setMasteryIndicatorStyle(style) },
                    )
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // Live preview row — all 7 levels side by side in the active style
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MasteryLevel.entries.forEach { level ->
                    MasteryLevelDot(level = level)
                }
            }

            DevDivider()

            // ── Debug ────────────────────────────────────────────────────────
            SectionHeader("Debug")
            SwitchRow(
                label = "Debug logging",
                checked = settings.debugLoggingEnabled,
                onCheckedChange = { viewModel.setDebugLogging(it) },
            )
            DevActionRow(
                label = "Export debug data",
                description = "Write DB counts, settings, and priority scores to a .txt file",
                buttonText = "Export",
                enabled = !isBusy,
                onClick = { debugExportLauncher.launch("glissanki-debug-$today.txt") },
            )

            Spacer(modifier = Modifier.height(Spacing.xl))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Local composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DevDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
}

@Composable
private fun DevActionRow(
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

@Composable
private fun DevStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PriorityScoreRow(
    title: String,
    score: com.glissanki.domain.scheduler.SongPriorityScore,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "%.3f".format(score.score) + if (score.isDue) " DUE" else " opt",
                style = MaterialTheme.typography.bodyMedium,
                color = if (score.isDue) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "days ${score.daysSincePractice}/${score.targetInterval}  " +
                "base=%.2f  diff=%.2f  nmfp=%.2f  rate=%.2f  miss=%.2f  missN=%d".format(
                    score.baseUrgency, score.difficultyModifier,
                    score.needsMorePracticeModifier, score.ratingModifier, score.missedModifier,
                    score.missedDueCount,
                ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
