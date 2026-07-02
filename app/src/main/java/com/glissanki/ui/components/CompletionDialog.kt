package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.theme.Spacing
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongCompletionInput

/**
 * Session completion dialog — per-song rating, notes, mastery level, and NMFP toggle.
 *
 * Single-song tasks render one set of fields with a "How did it go?" subheading.
 * Grouped tasks (multiple songs) render a labeled section per song separated by dividers,
 * so each song gets independent feedback before a single "Complete" confirm.
 *
 * State for each song slot is seeded from the song's current mastery level and NMFP value,
 * so leaving the mastery dropdown unchanged records `masteryLevelAfter == masteryLevelBefore`
 * (no history entry created) — matching the "Mastery level: unchanged" default in the roadmap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompletionDialog(
    task: ScheduledTask,
    songsById: Map<String, Song>,
    onConfirm: (List<SongCompletionInput>) -> Unit,
    onDismiss: () -> Unit,
) {
    // Per-song mutable state, seeded from current song values
    val ratings = remember {
        mutableStateMapOf<String, SessionRating>().also { map ->
            task.songs.forEach { slot -> map[slot.songId] = SessionRating.NORMAL }
        }
    }
    val notesBySlot = remember {
        mutableStateMapOf<String, String>().also { map ->
            task.songs.forEach { slot -> map[slot.songId] = "" }
        }
    }
    val masteries = remember {
        mutableStateMapOf<String, MasteryLevel>().also { map ->
            task.songs.forEach { slot ->
                map[slot.songId] = songsById[slot.songId]?.masteryLevel ?: MasteryLevel.NEW_UNFAMILIAR
            }
        }
    }
    val nmfpBySlot = remember {
        mutableStateMapOf<String, Boolean>().also { map ->
            task.songs.forEach { slot ->
                map[slot.songId] = songsById[slot.songId]?.needsMoreFrequentPractice ?: false
            }
        }
    }

    val songTitles = task.songs
        .mapNotNull { songsById[it.songId]?.title }
        .joinToString(", ")
        .ifBlank { "Unknown song" }
    val isGrouped = task.songs.size > 1

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Complete: $songTitles") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                if (!isGrouped) {
                    Text(text = "How did it go?", style = MaterialTheme.typography.bodyMedium)
                }
                task.songs.forEachIndexed { index, slot ->
                    if (isGrouped) {
                        if (index > 0) HorizontalDivider()
                        Text(
                            text = songsById[slot.songId]?.title ?: "Unknown song",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = Spacing.xs),
                        )
                    }
                    MasteryLevelDropdown(
                        selected = masteries[slot.songId] ?: MasteryLevel.NEW_UNFAMILIAR,
                        onSelect = { masteries[slot.songId] = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val slotRating = ratings[slot.songId] ?: SessionRating.NORMAL
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SessionRating.entries.forEachIndexed { i, r ->
                            SegmentedButton(
                                selected = slotRating == r,
                                onClick = { ratings[slot.songId] = r },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = i,
                                    count = SessionRating.entries.size,
                                ),
                                label = { Text(r.label()) },
                            )
                        }
                    }
                    SwitchRow(
                        label = "Needs more frequent practice",
                        checked = nmfpBySlot[slot.songId] ?: false,
                        onCheckedChange = { nmfpBySlot[slot.songId] = it },
                    )
                    OutlinedTextField(
                        value = notesBySlot[slot.songId] ?: "",
                        onValueChange = { notesBySlot[slot.songId] = it },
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
                    val completions = task.songs.map { slot ->
                        SongCompletionInput(
                            songId = slot.songId,
                            rating = ratings[slot.songId] ?: SessionRating.NORMAL,
                            notes = notesBySlot[slot.songId] ?: "",
                            masteryLevelAfter = masteries[slot.songId] ?: MasteryLevel.NEW_UNFAMILIAR,
                            needsMoreFrequentPractice = nmfpBySlot[slot.songId] ?: false,
                        )
                    }
                    onConfirm(completions)
                }
            ) { Text("Complete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
