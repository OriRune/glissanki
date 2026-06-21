package com.glissanki.ui.screens.repertoire

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.Song

/**
 * Repertoire screen — displays active and retired songs in two alphabetical sections.
 *
 * Sections:
 * - **Active** — songs with [com.glissanki.domain.model.SongStatus.ACTIVE] status,
 *   sorted alphabetically by title.
 * - **Retired** — songs with [com.glissanki.domain.model.SongStatus.RETIRED] status,
 *   sorted alphabetically by title. Omitted entirely when empty.
 *
 * [onAddSong] is invoked when the user taps the FAB.
 * [onSongClick] is invoked with the song's id when the user taps a song row. Until
 * Milestone 8 (Song Detail), this navigates directly to the edit form.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepertoireScreen(
    onAddSong: () -> Unit = {},
    onSongClick: (String) -> Unit = {},
    viewModel: RepertoireViewModel = viewModel(factory = RepertoireViewModel.Factory),
) {
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val retiredSongs by viewModel.retiredSongs.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Repertoire") })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddSong) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = "Add song")
            }
        },
    ) { innerPadding ->
        if (activeSongs.isEmpty() && retiredSongs.isEmpty()) {
            RepertoireEmptyState(modifier = Modifier.padding(innerPadding))
        } else {
            LazyColumn(contentPadding = innerPadding) {

                // ── Active section ─────────────────────────────────────────────
                item { SectionHeader(title = "Active") }
                if (activeSongs.isEmpty()) {
                    item {
                        Text(
                            text = "No active songs.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    items(activeSongs, key = { it.id }) { song ->
                        SongRow(song = song, onClick = { onSongClick(song.id) })
                        HorizontalDivider()
                    }
                }

                // ── Retired section (only when non-empty) ─────────────────────
                if (retiredSongs.isNotEmpty()) {
                    item { SectionHeader(title = "Retired") }
                    items(retiredSongs, key = { it.id }) { song ->
                        SongRow(song = song, onClick = { onSongClick(song.id) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables (screen-specific)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SongRow(song: Song, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = song.title,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "${song.masteryLevel.label}  ·  Difficulty ${song.difficulty}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RepertoireEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "No songs yet. Tap + to add one.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
