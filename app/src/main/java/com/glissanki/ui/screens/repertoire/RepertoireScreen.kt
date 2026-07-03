package com.glissanki.ui.screens.repertoire

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import com.glissanki.ui.components.DifficultyChip
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.components.MasteryLevelDot
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.theme.Spacing

/**
 * Repertoire screen — displays active and retired songs, grouped/sorted per the user's choice.
 *
 * A sort/group picker (Sort icon in the top bar) lets the user switch between Alphabetical,
 * By mastery level, By composer, and By difficulty. The chosen mode is persisted via DataStore.
 *
 * Tri-state loading pattern: null = loading, emptyList = no songs, else content.
 *
 * [onAddSong] is invoked when the user taps the FAB.
 * [onSongClick] is invoked with the song's id when the user taps a song row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepertoireScreen(
    onAddSong: () -> Unit = {},
    onSongClick: (String) -> Unit = {},
    viewModel: RepertoireViewModel = viewModel(factory = RepertoireViewModel.Factory),
) {
    val groupedActiveSongs by viewModel.groupedActiveSongs.collectAsStateWithLifecycle()
    val retiredSongs by viewModel.retiredSongs.collectAsStateWithLifecycle()
    val sortMode by viewModel.sortMode.collectAsStateWithLifecycle()

    var sortMenuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.repertoire_title)) },
                actions = {
                    IconButton(onClick = { sortMenuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.Sort,
                            contentDescription = stringResource(R.string.repertoire_sort_group_description),
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                    ) {
                        RepertoireSortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        style = if (mode == sortMode) {
                                            MaterialTheme.typography.bodyMedium.copy(
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        } else {
                                            MaterialTheme.typography.bodyMedium
                                        },
                                    )
                                },
                                onClick = {
                                    viewModel.setSortMode(mode)
                                    sortMenuExpanded = false
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddSong) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.repertoire_add_song_description),
                )
            }
        },
    ) { innerPadding ->
        // Phase B — loading tri-state: null = loading, emptyList = empty, else content
        if (groupedActiveSongs == null) {
            LoadingState(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        val activeSongs = groupedActiveSongs!!.flatMap { it.songs }

        // Phase C — EmptyState with icon when there are no songs at all
        if (activeSongs.isEmpty() && (retiredSongs == null || retiredSongs!!.isEmpty())) {
            EmptyState(
                icon = Icons.Outlined.LibraryMusic,
                title = stringResource(R.string.repertoire_empty_title),
                body = stringResource(R.string.repertoire_empty_body),
                modifier = Modifier.padding(innerPadding),
            )
            return@Scaffold
        }

        LazyColumn(contentPadding = innerPadding) {

            // ── Active section ─────────────────────────────────────────────
            item { SectionHeader(title = stringResource(R.string.repertoire_section_active)) }
            if (activeSongs.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.repertoire_no_active_songs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            horizontal = Spacing.screenHorizontal,
                            vertical = Spacing.s,
                        ),
                    )
                }
            } else {
                groupedActiveSongs!!.forEach { group ->
                    // Sub-header: only for grouped modes (header is null in ALPHABETICAL mode)
                    if (group.header != null) {
                        item(key = "group_${group.header}") {
                            SectionHeader(title = group.header)
                        }
                    }
                    items(group.songs, key = { it.id }) { song ->
                        SongRow(
                            song = song,
                            onClick = { onSongClick(song.id) },
                            modifier = Modifier.animateItem(),
                        )
                        HorizontalDivider()
                    }
                }
            }

            // ── Retired section (only when non-empty) ─────────────────────
            val retired = retiredSongs ?: emptyList()
            if (retired.isNotEmpty()) {
                item(key = "retired_header") {
                    AnimatedVisibility(
                        visible = retired.isNotEmpty(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        SectionHeader(title = stringResource(R.string.repertoire_section_retired))
                    }
                }
                items(retired, key = { "r_${it.id}" }) { song ->
                    SongRow(
                        song = song,
                        onClick = { onSongClick(song.id) },
                        modifier = Modifier.animateItem(),
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables (screen-specific)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SongRow(song: Song, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        MasteryLevelDot(level = song.masteryLevel)
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = song.masteryLevel.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DifficultyChip(difficulty = song.difficulty)
            }
        }
    }
}
