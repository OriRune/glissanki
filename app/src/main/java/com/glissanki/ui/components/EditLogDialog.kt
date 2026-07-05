package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import com.glissanki.ui.theme.glissanki
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.glissanki.R
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.util.formatMinutes
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import java.time.format.DateTimeFormatter

/**
 * Dialog for editing an existing [com.glissanki.domain.model.PracticeLog].
 *
 * Stateless: all field state (including the nested delete-confirmation) lives in the caller's
 * [EditLogForm], which is what makes this dialog rotation-safe (report §4.1).
 *
 * **Editable fields:** Song (dropdown, including a "no song" option), Rating (segmented), Mastery
 * level after (dropdown, hidden when no song is selected), Notes.
 * **Read-only (shown for context):** Practice date, Duration.
 * **Not shown:** Date/time of session, scheduled flag — not meaningful to edit.
 *
 * Mastery level before is preserved from the existing log (not user-editable). The repository's
 * [com.glissanki.data.repository.PracticeLogRepository.updatePracticeLog] handles mastery-history
 * reconciliation using the last-word heuristic.
 *
 * [songs] must include the log's current song even if it's retired — the caller is responsible
 * for ensuring the current song appears in the list (e.g. prepend it if absent from activeSongs).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditLogDialog(
    state: EditLogForm.EditLogFormState,
    songs: List<Song>,
    onSelectSong: (songId: String?) -> Unit,
    onSongDropdownExpandedChange: (Boolean) -> Unit,
    onRatingChange: (SessionRating) -> Unit,
    onMasteryChange: (MasteryLevel) -> Unit,
    onNotesChange: (String) -> Unit,
    onRequestDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onPlayRecording: () -> Unit,
    onStopPlayback: () -> Unit,
    onDeleteRecording: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val log = state.log
    val noSongLabel = stringResource(R.string.edit_log_dialog_no_song_label)
    val deleteLabel = stringResource(R.string.edit_log_dialog_delete)
    val cancelLabel = stringResource(R.string.edit_log_dialog_cancel)

    if (state.showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text(stringResource(R.string.edit_log_dialog_delete_confirm_title)) },
            text = { Text(stringResource(R.string.edit_log_dialog_delete_confirm_text)) },
            confirmButton = {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.glissanki.warningMuted,
                    ),
                ) { Text(deleteLabel) }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) { Text(cancelLabel) }
            },
        )
    }

    val selectedSongTitle = if (state.songId == null) {
        noSongLabel
    } else {
        songs.firstOrNull { it.id == state.songId }?.title
            ?: stringResource(R.string.edit_log_dialog_unknown_song)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_log_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                // Date + duration — read-only context line
                Text(
                    text = stringResource(
                        R.string.edit_log_dialog_date_duration_format,
                        formatDate(log),
                        formatMinutes(log.durationMinutes),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Song dropdown (allows re-assigning the log to a different song, or to none)
                ExposedDropdownMenuBox(
                    expanded = state.songDropdownExpanded,
                    onExpandedChange = onSongDropdownExpandedChange,
                ) {
                    OutlinedTextField(
                        value = selectedSongTitle,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.edit_log_dialog_song_label)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = state.songDropdownExpanded)
                        },
                        colors = glissankiTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = state.songDropdownExpanded,
                        onDismissRequest = { onSongDropdownExpandedChange(false) },
                    ) {
                        DropdownMenuItem(
                            text = { Text(noSongLabel) },
                            onClick = { onSelectSong(null) },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                        )
                        songs.forEach { song ->
                            DropdownMenuItem(
                                text = { Text(song.title) },
                                onClick = { onSelectSong(song.id) },
                                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            )
                        }
                    }
                }

                // Rating
                Text(
                    text = stringResource(R.string.edit_log_dialog_rating_label),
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

                // Mastery level after (before is read-only, preserved in the log) — only
                // meaningful for a log attached to a real song.
                if (state.songId != null) {
                    MasteryLevelDropdown(
                        selected = state.mastery,
                        onSelect = onMasteryChange,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Notes
                OutlinedTextField(
                    value = state.notes,
                    onValueChange = onNotesChange,
                    label = { Text(stringResource(R.string.edit_log_dialog_notes_label)) },
                    colors = glissankiTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )

                // Record/Stop/Play/Delete cluster (M40 Step 7) — the log already has a real id,
                // so recording targets `recordings/<log.id>.m4a` directly, no rename needed.
                RecordingControlRow(
                    isRecording = state.isRecording,
                    hasRecording = state.hasRecording,
                    isPlaying = state.isPlaying,
                    onStartRecording = onStartRecording,
                    onStopRecording = onStopRecording,
                    onPlayRecording = onPlayRecording,
                    onStopPlayback = onStopPlayback,
                    onDeleteRecording = onDeleteRecording,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text(stringResource(R.string.edit_log_dialog_save)) }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onRequestDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.glissanki.warningMuted,
                    ),
                ) { Text(deleteLabel) }
                TextButton(
                    modifier = Modifier.padding(start = Spacing.xs),
                    onClick = onDismiss,
                ) { Text(cancelLabel) }
            }
        },
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Private helpers
// ─────────────────────────────────────────────────────────────────────────────

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

private fun formatDate(log: com.glissanki.domain.model.PracticeLog): String =
    runCatching { log.practiceDate.format(dateFormatter) }.getOrDefault(log.practiceDate.toString())
