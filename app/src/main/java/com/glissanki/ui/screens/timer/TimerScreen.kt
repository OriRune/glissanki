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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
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
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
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
    val metronomeState by viewModel.metronomeState.collectAsStateWithLifecycle()
    val playerModeState by viewModel.playerModeState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Tempo-milestone nudge (M38) — "move to L4?" actionable snackbar. Timer-tab completions
    // don't route through TodayViewModel, so this mirrors TodayScreen's own collector against
    // TimerViewModel.tempoMilestoneEvents instead.
    LaunchedEffect(viewModel) {
        viewModel.tempoMilestoneEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId, *event.messageArgs.toTypedArray()),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.onTempoMilestoneActionPerformed()
            }
        }
    }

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
                    onStartRecording = viewModel::startRecording,
                    onStopRecording = viewModel::stopRecording,
                    onPlayRecording = viewModel::playRecording,
                    onStopPlayback = viewModel::stopRecordingPlayback,
                    onDeleteRecording = viewModel::deleteRecording,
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
                    onAchievedTempoChange = viewModel.unscheduledLogForm::setAchievedTempoBpm,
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
                    TimerPhase.IDLE -> if (playerModeState.isActive) {
                        // M39 step 6b — smooths over the brief IDLE gap between
                        // PlayerModeController auto-advancing to the next queued task (see its
                        // kdoc: TimerController.resetToIdle() clears `task` to null and flips
                        // `phase` back to IDLE *before* the next task is re-staged+started) and
                        // that next task's PREP countdown actually beginning. Without this branch
                        // the standalone IdleContent song-picker would flash on-screen for that
                        // gap, which would read as "player mode dropped back to manual picking."
                        // Investigation (see PR/commit notes): the gap is not provably
                        // sub-frame — stageTask does a real (async) Room lookup and the
                        // settle-check adds ~20 dispatcher round-trips before start() fires, both
                        // of which can straddle a Compose recomposition — so this is rendered
                        // unconditionally while player mode is active rather than assumed away.
                        PlayerModeTransitionContent(
                            currentIndex = playerModeState.currentIndex,
                            totalCount = playerModeState.queue.size,
                        )
                    } else {
                        IdleContent(
                            task = task,
                            activeSongs = activeSongs,
                            selectedSongId = selectedSongId,
                            selectedDurationMinutes = selectedDurationMinutes,
                            onSelectSong = { viewModel.selectSong(it) },
                            onSetDuration = { viewModel.setDuration(it) },
                            onStart = { viewModel.start() },
                        )
                    }
                    TimerPhase.PREP -> CountdownContent(
                        label = stringResource(R.string.timer_get_ready),
                        displayText = remainingSeconds.toString(),
                        isPaused = false,
                        canPause = false,
                        onPause = {},
                        onResume = {},
                        onCancel = { viewModel.cancel() },
                        playerModeLabel = playerModeSongProgressLabel(playerModeState),
                    )
                    TimerPhase.RUNNING -> CountdownContent(
                        label = stringResource(R.string.timer_practicing),
                        displayText = formatCountdown(remainingSeconds),
                        isPaused = false,
                        canPause = true,
                        onPause = { viewModel.pause() },
                        onResume = {},
                        onCancel = { viewModel.cancel() },
                        metronomeState = metronomeState,
                        onMetronomeBpmChange = { viewModel.setMetronomeBpm(it) },
                        onMetronomeTap = { viewModel.tapMetronomeTempo() },
                        onMetronomeToggle = {
                            if (metronomeState.isPlaying) viewModel.stopMetronome() else viewModel.startMetronome()
                        },
                        onMetronomeBeatsPerMeasureChange = { viewModel.setMetronomeBeatsPerMeasure(it) },
                        playerModeLabel = playerModeSongProgressLabel(playerModeState),
                    )
                    TimerPhase.PAUSED -> CountdownContent(
                        label = stringResource(R.string.timer_paused_label),
                        displayText = formatCountdown(remainingSeconds),
                        isPaused = true,
                        canPause = false,
                        onPause = {},
                        onResume = { viewModel.resume() },
                        onCancel = { viewModel.cancel() },
                        metronomeState = metronomeState,
                        onMetronomeBpmChange = { viewModel.setMetronomeBpm(it) },
                        onMetronomeTap = { viewModel.tapMetronomeTempo() },
                        onMetronomeToggle = {
                            if (metronomeState.isPlaying) viewModel.stopMetronome() else viewModel.startMetronome()
                        },
                        onMetronomeBeatsPerMeasureChange = { viewModel.setMetronomeBeatsPerMeasure(it) },
                        playerModeLabel = playerModeSongProgressLabel(playerModeState),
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
    /** Metronome UI (M38 Step 7) — null hides the section entirely (e.g. during PREP, where a
     * metronome is meaningless: the session hasn't started yet). */
    metronomeState: MetronomeState? = null,
    onMetronomeBpmChange: (Int) -> Unit = {},
    onMetronomeTap: () -> Unit = {},
    onMetronomeToggle: () -> Unit = {},
    onMetronomeBeatsPerMeasureChange: (Int) -> Unit = {},
    /** "Song N of M" (M39 step 6b) — null outside player mode, hiding the row entirely. */
    playerModeLabel: String? = null,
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
            if (playerModeLabel != null) {
                Text(
                    text = playerModeLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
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
            if (metronomeState != null) {
                Spacer(modifier = Modifier.height(Spacing.s))
                MetronomeSection(
                    state = metronomeState,
                    onBpmChange = onMetronomeBpmChange,
                    onTap = onMetronomeTap,
                    onToggle = onMetronomeToggle,
                    onBeatsPerMeasureChange = onMetronomeBeatsPerMeasureChange,
                )
            }
        }
    }
}

/**
 * "Song N of M" (M39 step 6b), 1-indexed from [PlayerModeController.PlayerModeState.currentIndex].
 * Null (hides the row) when player mode isn't active — standalone/single-scheduled-task sessions
 * are unaffected.
 */
@Composable
private fun playerModeSongProgressLabel(playerModeState: PlayerModeController.PlayerModeState): String? {
    if (!playerModeState.isActive) return null
    return stringResource(
        R.string.timer_player_mode_song_progress,
        playerModeState.currentIndex + 1,
        playerModeState.queue.size,
    )
}

/**
 * Rendered instead of [IdleContent] while [phase][TimerPhase.IDLE] and player mode is active (M39
 * step 6b) — see the call site's kdoc for why this brief gap exists and why it's smoothed over
 * rather than left to fall through to the standalone song-picker UI.
 */
@Composable
private fun PlayerModeTransitionContent(currentIndex: Int, totalCount: Int) {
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
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Text(
                text = stringResource(R.string.timer_player_mode_starting, currentIndex + 1, totalCount),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Common time-signature beat counts offered by [MetronomeSection]'s selector. */
private val METRONOME_BEATS_PER_MEASURE_OPTIONS = listOf(2, 3, 4, 6)

/**
 * Metronome UI (M38 Step 7) — BPM display/stepper, tap-tempo, a play/pause toggle independent of
 * the session timer (a user may want the metronome off during part of an active session), a
 * simple beat-in-measure dot indicator, and a beats-per-measure selector for common signatures.
 *
 * Functional MVP, not a polished visualization — per the milestone brief, this is deliberately
 * minimal.
 */
@Composable
private fun MetronomeSection(
    state: MetronomeState,
    onBpmChange: (Int) -> Unit,
    onTap: () -> Unit,
    onToggle: () -> Unit,
    onBeatsPerMeasureChange: (Int) -> Unit,
) {
    val glissanki = MaterialTheme.glissanki
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Text(
            text = stringResource(R.string.timer_metronome_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Beat indicator — one dot per beat in the measure; the current beat is filled/accented
        // while playing (all dots sit unaccented when stopped, since there's no "current" beat).
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            for (beat in 1..state.beatsPerMeasure) {
                val isCurrent = state.isPlaying && beat == state.currentBeat
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(
                            color = if (isCurrent) {
                                glissanki.primaryAccent
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = CircleShape,
                        ),
                )
            }
        }

        StepperRow(
            label = stringResource(R.string.timer_metronome_bpm_label),
            value = state.bpm,
            unit = stringResource(R.string.timer_metronome_bpm_unit),
            min = METRONOME_MIN_BPM,
            max = METRONOME_MAX_BPM,
            step = 1,
            onDecrement = { onBpmChange(state.bpm - 1) },
            onIncrement = { onBpmChange(state.bpm + 1) },
        )

        BpmEditButton(currentBpm = state.bpm, onBpmChange = onBpmChange)

        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.m, Alignment.CenterHorizontally),
        ) {
            OutlinedButton(onClick = onTap) { Text(stringResource(R.string.timer_metronome_tap)) }
            Button(onClick = onToggle) {
                Text(
                    text = if (state.isPlaying) {
                        stringResource(R.string.timer_metronome_stop)
                    } else {
                        stringResource(R.string.timer_metronome_start)
                    },
                )
            }
        }

        Text(
            text = stringResource(R.string.timer_metronome_beats_label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            METRONOME_BEATS_PER_MEASURE_OPTIONS.forEach { beats ->
                FilterChip(
                    selected = state.beatsPerMeasure == beats,
                    onClick = { onBeatsPerMeasureChange(beats) },
                    label = { Text(beats.toString()) },
                )
            }
        }
    }
}

/**
 * Compact "Set tempo" button + dialog (M41 step 7) for typing an exact BPM instead of stepping
 * one at a time. Dialog visibility and the draft text are both [rememberSaveable] per the
 * state-preservation convention (report §4.1 / M27) — this is transient dialog input, not a
 * database-seeded form, so `rememberSaveable` (not a `SavedStateHandle`-backed VM field) is the
 * appropriate minimum.
 *
 * Confirm parses [bpmDraft] with `toIntOrNull()`; non-numeric input simply doesn't commit and the
 * dialog closes with the tempo unchanged. Valid input is clamped to the supported range by
 * [onBpmChange] → [MetronomeController.setBpm] → `clampBpm`, same as the stepper and tap-tempo.
 */
@Composable
private fun BpmEditButton(currentBpm: Int, onBpmChange: (Int) -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var bpmDraft by rememberSaveable { mutableStateOf(currentBpm.toString()) }

    TextButton(onClick = {
        bpmDraft = currentBpm.toString()
        showDialog = true
    }) {
        Text(stringResource(R.string.timer_metronome_bpm_edit))
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.timer_metronome_bpm_edit_title)) },
            text = {
                OutlinedTextField(
                    value = bpmDraft,
                    onValueChange = { bpmDraft = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text(stringResource(R.string.timer_metronome_bpm_range_hint)) },
                    colors = glissankiTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    bpmDraft.toIntOrNull()?.let(onBpmChange)
                    showDialog = false
                }) { Text(stringResource(R.string.timer_metronome_bpm_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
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
