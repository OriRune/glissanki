package com.glissanki.ui.screens.timer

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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Song
import com.glissanki.ui.components.CompletionDialog
import com.glissanki.ui.components.GlissankiCard
import com.glissanki.ui.components.GlissankiCardEmphasis
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.UnscheduledLogDialog
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.theme.glissanki

/**
 * Timer screen — M12 implementation.
 *
 * Renders based on [TimerViewModel.phase]:
 * - **IDLE**: setup view. Task loaded → shows task summary + Start. Standalone → shows
 *   optional song picker + duration stepper + Start.
 * - **PREP**: "Get ready" + 15-second countdown + Cancel.
 * - **RUNNING**: large mm:ss countdown + Pause + Cancel.
 * - **PAUSED**: frozen mm:ss + Resume + Cancel.
 * - **COMPLETED**: task mode → [CompletionDialog]; standalone mode → [UnscheduledLogDialog] with
 *   duration pre-filled from the timer. Confirm → logs + resets; Dismiss/Cancel → no log.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerScreen(
    viewModel: TimerViewModel = viewModel(factory = TimerViewModel.Factory),
) {
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val remainingSeconds by viewModel.remainingSeconds.collectAsStateWithLifecycle()
    val task by viewModel.task.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val selectedSongId by viewModel.selectedSongId.collectAsStateWithLifecycle()
    val selectedDurationMinutes by viewModel.selectedDurationMinutes.collectAsStateWithLifecycle()
    val completionState by viewModel.completionForm.state.collectAsStateWithLifecycle()
    val unscheduledLogState by viewModel.unscheduledLogForm.state.collectAsStateWithLifecycle()

    // Completion dialogs — shown while phase == COMPLETED.
    if (phase == TimerPhase.COMPLETED) {
        val loadedTask = task
        if (loadedTask != null) {
            // Scheduled completion: same CompletionDialog used by TodayScreen. completionState
            // stays null until the controller's songs have loaded (report §1.2 fix) — the
            // dialog simply doesn't render yet rather than falling back to a default mastery.
            completionState?.let { state ->
                CompletionDialog(
                    state = state,
                    onRatingChange = viewModel.completionForm::setRating,
                    onNotesChange = viewModel.completionForm::setNotes,
                    onMasteryChange = viewModel.completionForm::setMastery,
                    onNeedsMoreFrequentPracticeChange = viewModel.completionForm::setNeedsMoreFrequentPractice,
                    onAchievedTempoChange = viewModel.completionForm::setAchievedTempoBpm,
                    onConfirm = { viewModel.completeScheduled() },
                    onDismiss = { viewModel.dismissCompletion() },
                )
            }
        } else {
            // Standalone completion: UnscheduledLogDialog, duration pre-filled, pre-selected
            // song (if any) first — including a "log time only" option when the repertoire is
            // empty (report §4.3 item 7). unscheduledLogState stays null until activeSongs has
            // loaded, same wait-for-data treatment as completionState above.
            unscheduledLogState?.let { state ->
                UnscheduledLogDialog(
                    state = state,
                    onSelectSong = viewModel.unscheduledLogForm::selectSong,
                    onDropdownExpandedChange = viewModel.unscheduledLogForm::setDropdownExpanded,
                    onDurationChange = viewModel.unscheduledLogForm::setDuration,
                    onRatingChange = viewModel.unscheduledLogForm::setRating,
                    onMasteryChange = viewModel.unscheduledLogForm::setMastery,
                    onNeedsMoreFrequentPracticeChange = viewModel.unscheduledLogForm::setNeedsMoreFrequentPractice,
                    onNotesChange = viewModel.unscheduledLogForm::setNotes,
                    onConfirm = { viewModel.confirmLogUnscheduled() },
                    onDismiss = { viewModel.dismissCompletion() },
                )
            }
        }
    }

    val glissanki = MaterialTheme.glissanki
    val parchmentGradient = Brush.verticalGradient(
        colors = listOf(
            glissanki.backgroundBase,
            glissanki.surfacePaper,
            glissanki.backgroundBase,
        ),
    )

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.timer_title)) })
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(parchmentGradient),
        ) {
            // ── Decorative musical motifs in the blank space above/below ──────
            TimerMotifRow(
                motifs = "♩  ♫  ♩",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp),
            )
            TimerMotifRow(
                motifs = "♪  ♬  ♪",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 48.dp),
            )

            // ── Phase content — centred in the remaining space ────────────────
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center,
            ) {
                when (phase) {
                    TimerPhase.IDLE -> IdleContent(
                        task = task,
                        activeSongs = activeSongs,
                        selectedSongId = selectedSongId,
                        selectedDurationMinutes = selectedDurationMinutes,
                        onSelectSong = { viewModel.selectSong(it) },
                        onSetDuration = { viewModel.setDuration(it) },
                        onStart = { viewModel.start() },
                    )
                    TimerPhase.PREP -> CountdownContent(
                        label = stringResource(R.string.timer_get_ready),
                        displayText = remainingSeconds.toString(),
                        isPaused = false,
                        canPause = false,
                        onPause = {},
                        onResume = {},
                        onCancel = { viewModel.cancel() },
                    )
                    TimerPhase.RUNNING -> CountdownContent(
                        label = stringResource(R.string.timer_practicing),
                        displayText = formatCountdown(remainingSeconds),
                        isPaused = false,
                        canPause = true,
                        onPause = { viewModel.pause() },
                        onResume = {},
                        onCancel = { viewModel.cancel() },
                    )
                    TimerPhase.PAUSED -> CountdownContent(
                        label = stringResource(R.string.timer_paused_label),
                        displayText = formatCountdown(remainingSeconds),
                        isPaused = true,
                        canPause = false,
                        onPause = {},
                        onResume = { viewModel.resume() },
                        onCancel = { viewModel.cancel() },
                    )
                    TimerPhase.COMPLETED -> CompletedContent()
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Phase composables
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IdleContent(
    task: ScheduledTask?,
    activeSongs: List<Song>,
    selectedSongId: String?,
    selectedDurationMinutes: Int,
    onSelectSong: (String?) -> Unit,
    onSetDuration: (Int) -> Unit,
    onStart: () -> Unit,
) {
    GlissankiCard(
        emphasis = GlissankiCardEmphasis.Standard,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            if (task != null) {
                // Scheduled mode: show task summary.
                val totalMinutes = task.songs.sumOf { it.allocatedMinutes }
                Text(
                    text = stringResource(R.string.timer_scheduled_session),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = formatCountdown(totalMinutes * 60),
                    style = MaterialTheme.typography.displayMedium,
                )
                Spacer(modifier = Modifier.height(Spacing.s))
                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.timer_start)) }
            } else {
                // Standalone mode: song picker + duration stepper.
                Text(
                    text = stringResource(R.string.timer_practice_timer),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                // Optional song dropdown.
                var songDropdownExpanded by remember { mutableStateOf(false) }
                val selectedSong = activeSongs.firstOrNull { it.id == selectedSongId }
                val noSongSelectedLabel = stringResource(R.string.timer_no_song_selected)
                ExposedDropdownMenuBox(
                    expanded = songDropdownExpanded,
                    onExpandedChange = { songDropdownExpanded = it },
                ) {
                    OutlinedTextField(
                        value = selectedSong?.title ?: noSongSelectedLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.timer_song_optional_label)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = songDropdownExpanded)
                        },
                        colors = glissankiTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = songDropdownExpanded,
                        onDismissRequest = { songDropdownExpanded = false },
                    ) {
                        // "None" option.
                        DropdownMenuItem(
                            text = { Text(noSongSelectedLabel) },
                            onClick = {
                                onSelectSong(null)
                                songDropdownExpanded = false
                            },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                        )
                        activeSongs.forEach { song ->
                            DropdownMenuItem(
                                text = { Text(song.title) },
                                onClick = {
                                    onSelectSong(song.id)
                                    songDropdownExpanded = false
                                },
                                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            )
                        }
                    }
                }

                // Duration stepper (5-min steps, 5–180 min).
                StepperRow(
                    label = stringResource(R.string.timer_duration_label),
                    value = selectedDurationMinutes,
                    unit = stringResource(R.string.timer_duration_unit_min),
                    min = 5,
                    max = 180,
                    step = 5,
                    onDecrement = { onSetDuration(selectedDurationMinutes - 5) },
                    onIncrement = { onSetDuration(selectedDurationMinutes + 5) },
                )

                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.timer_start)) }
            }
        }
    }
}

@Composable
private fun CountdownContent(
    label: String,
    displayText: String,
    isPaused: Boolean,
    canPause: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    val glissanki = MaterialTheme.glissanki
    // Warm elevated focus card — music-stand view during active practice.
    GlissankiCard(
        emphasis = GlissankiCardEmphasis.Elevated,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.xl, horizontal = Spacing.l),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Aged-parchment digits: serif font + primary accent for warmth.
            Text(
                text = displayText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = FontFamily.Serif,
                    color = glissanki.primaryAccent,
                ),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(Spacing.s))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.m, Alignment.CenterHorizontally),
            ) {
                if (canPause) {
                    OutlinedButton(onClick = onPause) { Text(stringResource(R.string.timer_pause)) }
                }
                if (isPaused) {
                    Button(onClick = onResume) { Text(stringResource(R.string.timer_resume)) }
                }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.timer_cancel)) }
            }
        }
    }
}

@Composable
private fun CompletedContent() {
    val glissanki = MaterialTheme.glissanki
    // The completion dialog is rendered as an overlay above the Scaffold.
    // This content is shown behind the dialog while it is open.
    GlissankiCard(
        emphasis = GlissankiCardEmphasis.Highlight,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Text(
                text = "00:00",
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = FontFamily.Serif,
                    color = glissanki.primaryAccent,
                ),
            )
            Text(
                text = stringResource(R.string.timer_session_complete),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Decorative motifs (rendered in the blank space above/below the timer card)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A row of musical note characters used as ambient decoration on the Timer screen.
 *
 * Rendered at low opacity so it adds warmth without competing with the timer card.
 * Uses Unicode musical note glyphs (♩ ♫ ♪ ♬) which are widely supported on Android.
 */
@Composable
private fun TimerMotifRow(
    motifs: String,
    modifier: Modifier = Modifier,
) {
    val glissanki = MaterialTheme.glissanki
    Text(
        text = motifs,
        style = MaterialTheme.typography.displaySmall.copy(
            fontFamily = FontFamily.Serif,
            color = glissanki.secondaryAccent.copy(alpha = 0.28f),
        ),
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}
