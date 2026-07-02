package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.theme.Spacing
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song

/**
 * Log unscheduled practice dialog.
 *
 * Fields: song (dropdown over [songs], default = first or pre-selected), duration ([StepperRow],
 * default = [defaultDurationMinutes]), rating (segmented button, default = Normal), mastery level
 * (dropdown, default = current), NMFP toggle (default = current), notes (optional text field).
 *
 * When [initialSongId] is non-null the matching song is pre-selected; otherwise defaults to the
 * first song in [songs]. Mastery and NMFP reset to the selected song's current values whenever
 * the song changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnscheduledLogDialog(
    songs: List<Song>,
    defaultDurationMinutes: Int,
    onConfirm: (songId: String, durationMinutes: Int, rating: SessionRating, notes: String, masteryLevelAfter: MasteryLevel, needsMoreFrequentPractice: Boolean) -> Unit,
    onDismiss: () -> Unit,
    initialSongId: String? = null,
) {
    val initialSong = if (initialSongId != null) {
        songs.firstOrNull { it.id == initialSongId } ?: songs.firstOrNull()
    } else {
        songs.firstOrNull()
    }
    var selectedSong by remember { mutableStateOf(initialSong) }
    var duration by remember { mutableIntStateOf(defaultDurationMinutes) }
    var rating by remember { mutableStateOf(SessionRating.NORMAL) }
    var notes by remember { mutableStateOf("") }
    var mastery by remember { mutableStateOf(initialSong?.masteryLevel ?: MasteryLevel.NEW_UNFAMILIAR) }
    var nmfp by remember { mutableStateOf(initialSong?.needsMoreFrequentPractice ?: false) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    // Reset mastery and NMFP to the newly selected song's current values.
    LaunchedEffect(selectedSong?.id) {
        selectedSong?.let {
            mastery = it.masteryLevel
            nmfp = it.needsMoreFrequentPractice
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log practice") },
        text = {
            if (songs.isEmpty()) {
                Text(
                    text = "No active songs available.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {

                    // Song dropdown
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = it },
                    ) {
                        OutlinedTextField(
                            value = selectedSong?.title ?: "Select song",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Song") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded)
                            },
                            colors = glissankiTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false },
                        ) {
                            songs.forEach { song ->
                                DropdownMenuItem(
                                    text = { Text(song.title) },
                                    onClick = {
                                        selectedSong = song
                                        dropdownExpanded = false
                                    },
                                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                )
                            }
                        }
                    }

                    // Duration stepper (5-min steps, 5–180 min)
                    StepperRow(
                        label = "Duration",
                        value = duration,
                        unit = "min",
                        min = 5,
                        max = 180,
                        step = 5,
                        onDecrement = { duration -= 5 },
                        onIncrement = { duration += 5 },
                    )

                    // Mastery level
                    MasteryLevelDropdown(
                        selected = mastery,
                        onSelect = { mastery = it },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // NMFP toggle
                    SwitchRow(
                        label = "Needs more frequent practice",
                        checked = nmfp,
                        onCheckedChange = { nmfp = it },
                    )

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

                    // Notes
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes") },
                        colors = glissankiTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    selectedSong?.let { onConfirm(it.id, duration, rating, notes, mastery, nmfp) }
                },
                enabled = selectedSong != null && songs.isNotEmpty(),
            ) {
                Text("Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
