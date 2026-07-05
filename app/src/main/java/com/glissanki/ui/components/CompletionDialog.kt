package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.glissanki.R
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import com.glissanki.ui.theme.Spacing

/**
 * Session completion dialog — per-song rating, notes, mastery level, and NMFP toggle.
 *
 * Stateless: all field state lives in the caller's [CompletionForm], which is what makes this
 * dialog rotation- and process-death-safe (report §1.2, §4.1) — [CompletionForm.open] refuses to
 * seed a slot until the real song data has loaded, so this composable never has to fall back to
 * a default mastery level.
 *
 * Single-song tasks render one set of fields with a "How did it go?" subheading. Grouped tasks
 * (multiple songs) render a labeled section per song separated by dividers, so each song gets
 * independent feedback before a single "Complete" confirm.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompletionDialog(
    state: CompletionForm.CompletionFormState,
    onRatingChange: (songId: String, sectionId: String?, SessionRating) -> Unit,
    onNotesChange: (songId: String, sectionId: String?, String) -> Unit,
    onMasteryChange: (songId: String, sectionId: String?, MasteryLevel) -> Unit,
    onNeedsMoreFrequentPracticeChange: (songId: String, sectionId: String?, Boolean) -> Unit,
    onAchievedTempoChange: (songId: String, sectionId: String?, Int?) -> Unit,
    onStartRecording: (songId: String, sectionId: String?) -> Unit,
    onStopRecording: (songId: String, sectionId: String?) -> Unit,
    onPlayRecording: (songId: String, sectionId: String?) -> Unit,
    onStopPlayback: (songId: String, sectionId: String?) -> Unit,
    onDeleteRecording: (songId: String, sectionId: String?) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val unknownSongLabel = stringResource(R.string.completion_dialog_unknown_song)
    val songTitles = state.slots.joinToString(", ") { it.title }.ifBlank { unknownSongLabel }
    val isGrouped = state.slots.size > 1
    val needsMoreFrequentPracticeLabel =
        stringResource(R.string.completion_dialog_needs_more_frequent_practice)
    val notesLabel = stringResource(R.string.completion_dialog_notes_label)
    val achievedTempoLabel = stringResource(R.string.completion_dialog_achieved_tempo_label)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.completion_dialog_title_format, songTitles)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                if (!isGrouped) {
                    Text(
                        text = stringResource(R.string.completion_dialog_how_did_it_go),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                // NMFP is song-level, not per-section (there is no Section counterpart) — a
                // section-split task (M37c) has multiple slots sharing one songId, so the toggle
                // is rendered once per songId group rather than once per slot like the genuinely
                // per-section rating/mastery/notes fields below. Grouping preserves slot order
                // (groupBy returns a LinkedHashMap), so divider placement is unaffected.
                var renderIndex = 0
                state.slots.groupBy { it.songId }.forEach { (songId, songSlots) ->
                    songSlots.forEach { slot ->
                        key(slot.songId, slot.sectionId) {
                            if (isGrouped) {
                                if (renderIndex > 0) HorizontalDivider()
                                Text(
                                    text = if (slot.sectionName != null) {
                                        "${slot.title} (${slot.sectionName})"
                                    } else {
                                        slot.title
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(vertical = Spacing.xs),
                                )
                            }
                            MasteryLevelDropdown(
                                selected = slot.mastery,
                                onSelect = { onMasteryChange(slot.songId, slot.sectionId, it) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                SessionRating.entries.forEachIndexed { i, r ->
                                    SegmentedButton(
                                        selected = slot.rating == r,
                                        onClick = { onRatingChange(slot.songId, slot.sectionId, r) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = i,
                                            count = SessionRating.entries.size,
                                        ),
                                        label = { Text(r.label()) },
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = slot.notes,
                                onValueChange = { onNotesChange(slot.songId, slot.sectionId, it) },
                                label = { Text(notesLabel) },
                                colors = glissankiTextFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 3,
                            )
                            // Optional (M38); blank input means "not recorded" (null), non-digit
                            // characters are filtered out rather than rejecting the whole edit —
                            // matches the target-tempo fields' validation pattern exactly.
                            OutlinedTextField(
                                value = slot.achievedTempoBpm?.toString() ?: "",
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }
                                    onAchievedTempoChange(
                                        slot.songId,
                                        slot.sectionId,
                                        if (digits.isBlank()) null else digits.toIntOrNull(),
                                    )
                                },
                                label = { Text(achievedTempoLabel) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = glissankiTextFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            // Record/Stop/Play/Delete cluster (M40 Step 7) — per slot, since two
                            // sections of the same song can each carry their own recording.
                            RecordingControlRow(
                                isRecording = slot.isRecording,
                                hasRecording = slot.hasRecording,
                                isPlaying = slot.isPlaying,
                                onStartRecording = { onStartRecording(slot.songId, slot.sectionId) },
                                onStopRecording = { onStopRecording(slot.songId, slot.sectionId) },
                                onPlayRecording = { onPlayRecording(slot.songId, slot.sectionId) },
                                onStopPlayback = { onStopPlayback(slot.songId, slot.sectionId) },
                                onDeleteRecording = { onDeleteRecording(slot.songId, slot.sectionId) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        renderIndex++
                    }
                    key(songId) {
                        SwitchRow(
                            label = needsMoreFrequentPracticeLabel,
                            checked = songSlots.first().needsMoreFrequentPractice,
                            onCheckedChange = {
                                onNeedsMoreFrequentPracticeChange(songId, songSlots.first().sectionId, it)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.completion_dialog_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.completion_dialog_cancel)) }
        },
    )
}
