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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import java.time.format.DateTimeFormatter

/**
 * Dialog for editing an existing [PracticeLog].
 *
 * **Editable fields:** Song (dropdown), Rating (segmented), Mastery level after (dropdown), Notes.
 * **Read-only (shown for context):** Practice date, Duration.
 * **Not shown:** Date/time of session, scheduled flag — not meaningful to edit.
 *
 * Mastery level before is preserved from the existing log (not user-editable). The repository's
 * [com.glissanki.data.repository.PracticeLogRepository.updatePracticeLog] handles mastery-history
 * reconciliation using the last-word heuristic.
 *
 * A Delete button triggers an in-dialog confirmation before calling [onDelete].
 *
 * [songs] must include the log's current song even if it's retired — the caller is responsible
 * for ensuring the current song appears in the list (e.g. prepend it if absent from activeSongs).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditLogDialog(
    log: PracticeLog,
    songs: List<Song>,
    onSave: (PracticeLog) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedSongId by remember { mutableStateOf(log.songId) }
    var rating by remember { mutableStateOf(log.rating) }
    var masteryAfter by remember { mutableStateOf(log.masteryLevelAfter) }
    var notes by remember { mutableStateOf(log.notes) }
    var songDropdownExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this log?") },
            text = { Text("This permanently removes the practice record.") },
            confirmButton = {
                TextButton(
                    onClick = { onDelete(log.id) },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    val selectedSongTitle = songs.firstOrNull { it.id == selectedSongId }?.title ?: "Unknown song"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit log") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Date + duration — read-only context line
                Text(
                    text = "${formatDate(log)} · ${formatMinutes(log.durationMinutes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Song dropdown (allows re-assigning the log to a different active song)
                ExposedDropdownMenuBox(
                    expanded = songDropdownExpanded,
                    onExpandedChange = { songDropdownExpanded = it },
                ) {
                    OutlinedTextField(
                        value = selectedSongTitle,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Song") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = songDropdownExpanded)
                        },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = songDropdownExpanded,
                        onDismissRequest = { songDropdownExpanded = false },
                    ) {
                        songs.forEach { song ->
                            DropdownMenuItem(
                                text = { Text(song.title) },
                                onClick = {
                                    selectedSongId = song.id
                                    songDropdownExpanded = false
                                },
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
                            selected = rating == r,
                            onClick = { rating = r },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = SessionRating.entries.size,
                            ),
                            label = { Text(r.label()) },
                        )
                    }
                }

                // Mastery level after (before is read-only, preserved in the log)
                MasteryLevelDropdown(
                    selected = masteryAfter,
                    onSelect = { masteryAfter = it },
                    modifier = Modifier.fillMaxWidth(),
                )

                // Notes
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        log.copy(
                            songId = selectedSongId,
                            rating = rating,
                            masteryLevelAfter = masteryAfter,
                            notes = notes,
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
                TextButton(
                    modifier = Modifier.padding(start = 4.dp),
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

private fun formatDate(log: PracticeLog): String =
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

private fun SessionRating.label(): String = name.lowercase().replaceFirstChar { it.uppercase() }
