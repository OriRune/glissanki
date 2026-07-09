package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.glissanki.R
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.theme.Spacing
import com.glissanki.domain.model.SessionRating

/**
 * Log unscheduled practice dialog.
 *
 * Stateless: all field state lives in the caller's [UnscheduledLogForm], which is what makes
 * this dialog rotation-safe (report §4.1). Fields: song (dropdown, with a "no song" label
 * option — report §4.3 item 7, a session with no song attached is a valid, loggable outcome),
 * duration ([StepperRow]), rating (segmented button), mastery level + NMFP (hidden when no song
 * is selected — a song-less log has nothing to attribute them to), notes, achieved tempo
 * (optional, M38 parity with [CompletionDialog]'s field — also hidden when no song is selected,
 * since there is no song to attribute the tempo to).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnscheduledLogDialog(
    state: UnscheduledLogForm.UnscheduledLogFormState,
    onSelectSong: (songId: String?) -> Unit,
    onDropdownExpandedChange: (Boolean) -> Unit,
    onDurationChange: (Int) -> Unit,
    onRatingChange: (SessionRating) -> Unit,
    onMasteryChange: (MasteryLevel) -> Unit,
    onNeedsMoreFrequentPracticeChange: (Boolean) -> Unit,
    onNotesChange: (String) -> Unit,
    onAchievedTempoChange: (Int?) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val noSongLabel = stringResource(R.string.unscheduled_log_dialog_no_song_label)
    val achievedTempoLabel = stringResource(R.string.unscheduled_log_dialog_achieved_tempo_label)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.unscheduled_log_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {

                // Song dropdown — always includes a "log time only" option.
                ExposedDropdownMenuBox(
                    expanded = state.dropdownExpanded,
                    onExpandedChange = onDropdownExpandedChange,
                ) {
                    OutlinedTextField(
                        value = state.selectedSong?.title ?: noSongLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.unscheduled_log_dialog_song_label)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = state.dropdownExpanded)
                        },
                        colors = glissankiTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = state.dropdownExpanded,
                        onDismissRequest = { onDropdownExpandedChange(false) },
                    ) {
                        DropdownMenuItem(
                            text = { Text(noSongLabel) },
                            onClick = { onSelectSong(null) },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                        )
                        state.songs.forEach { song ->
                            DropdownMenuItem(
                                text = { Text(song.title) },
                                onClick = { onSelectSong(song.id) },
                                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            )
                        }
                    }
                }

                // Duration stepper (5-min steps, 5–180 min)
                StepperRow(
                    label = stringResource(R.string.unscheduled_log_dialog_duration_label),
                    value = state.durationMinutes,
                    unit = stringResource(R.string.unscheduled_log_dialog_duration_unit),
                    min = 5,
                    max = 180,
                    step = 5,
                    onDecrement = { onDurationChange(state.durationMinutes - 5) },
                    onIncrement = { onDurationChange(state.durationMinutes + 5) },
                )

                // Mastery + NMFP only apply to a real song.
                if (state.selectedSong != null) {
                    MasteryLevelDropdown(
                        selected = state.mastery,
                        onSelect = onMasteryChange,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow(
                        label = stringResource(
                            R.string.unscheduled_log_dialog_needs_more_frequent_practice,
                        ),
                        checked = state.needsMoreFrequentPractice,
                        onCheckedChange = onNeedsMoreFrequentPracticeChange,
                    )
                }

                // Rating
                Text(
                    text = stringResource(R.string.unscheduled_log_dialog_rating_label),
                    style = MaterialTheme.typography.bodyMedium,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SessionRating.entries.forEachIndexed { index, r ->
                        SegmentedButton(
                            selected = state.rating == r,
                            onClick = { onRatingChange(r) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = SessionRating.entries.size,
                            ),
                            label = { Text(r.label()) },
                        )
                    }
                }

                // Notes
                OutlinedTextField(
                    value = state.notes,
                    onValueChange = onNotesChange,
                    label = { Text(stringResource(R.string.unscheduled_log_dialog_notes_label)) },
                    colors = glissankiTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )

                // Achieved tempo — optional (M38 parity with CompletionDialog's field); only
                // applies to a real song, same rationale as the mastery/NMFP fields above. Blank
                // input means "not recorded" (null); non-digit characters are filtered out rather
                // than rejecting the whole edit — matches CompletionDialog's validation exactly.
                if (state.selectedSong != null) {
                    OutlinedTextField(
                        value = state.achievedTempoBpm?.toString() ?: "",
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            onAchievedTempoChange(if (digits.isBlank()) null else digits.toIntOrNull())
                        },
                        label = { Text(achievedTempoLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = glissankiTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.unscheduled_log_dialog_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.unscheduled_log_dialog_cancel)) }
        },
    )
}
