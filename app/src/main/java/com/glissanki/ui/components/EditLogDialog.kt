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
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.theme.Spacing
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import java.time.format.DateTimeFormatter

private const val NO_SONG_LABEL = "No song (log time only)"

/**
 * Dialog for editing an existing [com.glissanki.domain.model.PracticeLog].
 *
 * Stateless: all field state (including the nested delete-confirmation) lives in the caller's
 * [EditLogForm], which is what makes this dialog rotation-safe (report §4.1).
 *
 * **Editable fields:** Song (dropdown, including "$NO_SONG_LABEL"), Rating (segmented), Mastery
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
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val log = state.log

    if (state.showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text("Delete this log?") },
            text = { Text("This permanently removes the practice record.") },
            confirmButton = {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.glissanki.warningMuted,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) { Text("Cancel") }
            },
        )
    }

    val selectedSongTitle = if (state.songId == null) {
        NO_SONG_LABEL
    } else {
        songs.firstOrNull { it.id == state.songId }?.title ?: "Unknown song"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit log") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                // Date + duration — read-only context line
                Text(
                    text = "${formatDate(log)} · ${formatMinutes(log.durationMinutes)}",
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
                        label = { Text("Song") },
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
                            text = { Text(NO_SONG_LABEL) },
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
                Text(text = "Rating", style = MaterialTheme.typography.bodyMedium)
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
                    label = { Text("Notes") },
                    colors = glissankiTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onRequestDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.glissanki.warningMuted,
                    ),
                ) { Text("Delete") }
                TextButton(
                    modifier = Modifier.padding(start = Spacing.xs),
                    onClick = onDismiss,
                ) { Text("Cancel") }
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

private fun formatMinutes(total: Int): String {
    if (total == 0) return "0m"
    val h = total / 60
    val m = total % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}
