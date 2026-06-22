package com.glissanki.ui.screens.repertoire

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.ui.components.EditLogDialog
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.SwitchRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongDetailScreen(
    onBack: () -> Unit = {},
    onEdit: (String) -> Unit = {},
    viewModel: SongDetailViewModel = viewModel(factory = SongDetailViewModel.Factory),
) {
    val song by viewModel.song.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val practiceLogs by viewModel.practiceLogs.collectAsStateWithLifecycle()
    val masteryHistory by viewModel.masteryHistory.collectAsStateWithLifecycle()

    var showDeleteDialog by remember { mutableStateOf(false) }
    var logToEdit by remember { mutableStateOf<PracticeLog?>(null) }

    logToEdit?.let { log ->
        // Include the log's current song even if it's retired (not in activeSongs).
        val songsForDialog: List<Song> = if (activeSongs.any { it.id == log.songId }) activeSongs
            else listOfNotNull(song) + activeSongs
        EditLogDialog(
            log = log,
            songs = songsForDialog,
            onSave = { updated -> viewModel.editPracticeLog(updated); logToEdit = null },
            onDelete = { id -> viewModel.deletePracticeLog(id); logToEdit = null },
            onDismiss = { logToEdit = null },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete this song?") },
            text = {
                Text("This permanently removes the song and its entire practice history.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete()
                        showDeleteDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { song?.id?.let { onEdit(it) } },
                        enabled = song != null,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Text("Edit")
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
                .padding(vertical = 8.dp),
        ) {
            // ── Metadata ──────────────────────────────────────────────────────
            val currentSong = song
            if (currentSong != null) {
                SectionHeader("Info")
                if (currentSong.status == SongStatus.RETIRED) {
                    DetailRow(label = "Status", value = "Retired")
                }
                if (currentSong.composerArtist.isNotBlank()) {
                    DetailRow(label = "Composer / artist", value = currentSong.composerArtist)
                }
                if (currentSong.instrument.isNotBlank()) {
                    DetailRow(label = "Instrument", value = currentSong.instrument)
                }
                DetailRow(label = "Difficulty", value = currentSong.difficulty.toString())
                DetailRow(label = "Mastery level", value = currentSong.masteryLevel.label)

                Spacer(modifier = Modifier.height(8.dp))

                // ── NMFP toggle ───────────────────────────────────────────────
                SwitchRow(
                    label = "Needs more frequent practice",
                    checked = currentSong.needsMoreFrequentPractice,
                    onCheckedChange = { viewModel.toggleNeedsMoreFrequentPractice() },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))

            // ── Stats ─────────────────────────────────────────────────────────
            SectionHeader("Stats")
            val totalMinutes = practiceLogs.sumOf { it.durationMinutes }
            DetailRow(label = "Sessions", value = practiceLogs.size.toString())
            DetailRow(label = "Total practice time", value = formatMinutes(totalMinutes))

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))

            // ── Practice history ──────────────────────────────────────────────
            SectionHeader("Practice history")
            if (practiceLogs.isEmpty()) {
                DetailEmptyState("No practice sessions yet.")
            } else {
                practiceLogs.forEach { log ->
                    PracticeLogRow(log = log, onClick = { logToEdit = log })
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))

            // ── Mastery history ───────────────────────────────────────────────
            SectionHeader("Mastery history")
            if (masteryHistory.isEmpty()) {
                DetailEmptyState("No mastery changes yet.")
            } else {
                masteryHistory.forEach { entry ->
                    MasteryHistoryRow(entry)
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }

            // ── Actions ───────────────────────────────────────────────────────
            if (currentSong != null) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                if (currentSong.status == SongStatus.ACTIVE) {
                    OutlinedButton(
                        onClick = { viewModel.retire(); onBack() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) { Text("Retire") }
                } else {
                    OutlinedButton(
                        onClick = { viewModel.restore(); onBack() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) { Text("Restore to Active") }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { showDeleteDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) { Text("Delete song") }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DetailEmptyState(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun PracticeLogRow(log: PracticeLog, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = "${formatDate(log.practiceDate.toString())}  ·  ${formatMinutes(log.durationMinutes)}  ·  ${log.rating.name.lowercase().replaceFirstChar { it.uppercase() }}",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (log.notes.isNotBlank()) {
            Text(
                text = log.notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MasteryHistoryRow(entry: MasteryHistoryEntry) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = "${entry.oldLevel.label} → ${entry.newLevel.label}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "${formatInstant(entry.changedAt)}  ·  ${entry.source.displayLabel()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Pure helpers
// ─────────────────────────────────────────────────────────────────────────────

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

private fun formatDate(isoDate: String): String =
    runCatching { java.time.LocalDate.parse(isoDate).format(dateFormatter) }.getOrDefault(isoDate)

private fun formatInstant(instant: Instant): String =
    instant.atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter)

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

private fun MasteryChangeSource.displayLabel(): String = when (this) {
    MasteryChangeSource.PRACTICE_COMPLETION -> "After practice"
    MasteryChangeSource.PRACTICE_LOG_EDIT -> "Log edit"
    MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE -> "Manual change"
}
