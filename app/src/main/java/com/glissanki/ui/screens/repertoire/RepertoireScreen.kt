package com.glissanki.ui.screens.repertoire

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import com.glissanki.ui.components.DifficultyChip
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.InfoChip
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.components.MasteryLevelDot
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing

/**
 * Repertoire screen — displays active and retired songs, grouped/sorted per the user's choice.
 *
 * A sort/group picker (Sort icon in the top bar) lets the user switch between Alphabetical,
 * By mastery level, By composer, and By difficulty. The chosen mode is persisted via DataStore.
 * A search field filters by title/composer/arranger (query survives rotation + process death
 * via [RepertoireViewModel]'s SavedStateHandle-backed [RepertoireViewModel.query]).
 *
 * Swiping an active row retires the song with an undo snackbar; retired rows are not swipeable
 * (permanent delete stays on [SongDetailScreen] behind its confirm dialog).
 *
 * Tri-state loading pattern: null = loading, emptyList = no songs, else content.
 *
 * [onAddSong] is invoked when the user taps the FAB.
 * [onSongClick] is invoked with the song's id when the user taps a song row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepertoireScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onAddSong: () -> Unit = {},
    onSongClick: (String) -> Unit = {},
    onOpenSetlists: () -> Unit = {},
    viewModel: RepertoireViewModel = viewModel(factory = RepertoireViewModel.Factory),
) {
    val groupedActiveSongs by viewModel.groupedActiveSongs.collectAsStateWithLifecycle()
    val retiredSongs by viewModel.retiredSongs.collectAsStateWithLifecycle()
    val sortMode by viewModel.sortMode.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val distinctTags by viewModel.distinctTags.collectAsStateWithLifecycle()
    val selectedTags by viewModel.selectedTags.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var sortMenuExpanded by remember { mutableStateOf(false) }

    // Write-failure snackbars (retire errors).
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    // Retire-undo actionable snackbar (M34 pattern reused for swipe-to-retire).
    LaunchedEffect(viewModel) {
        viewModel.actionEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoLastRetire()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.repertoire_title)) },
                actions = {
                    IconButton(onClick = onOpenSetlists) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                            contentDescription = stringResource(R.string.repertoire_open_setlists_description),
                        )
                    }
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
        val retired = retiredSongs ?: emptyList()

        // Phase C — EmptyState with icon when there are no songs at all (blank query, no tag
        // filter selected, first run). A tag filter narrowing everything out is a "no results"
        // case below, not "no songs yet" — so selectedTags must be empty here too.
        if (query.isBlank() && selectedTags.isEmpty() && activeSongs.isEmpty() && retired.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.LibraryMusic,
                title = stringResource(R.string.repertoire_empty_title),
                body = stringResource(R.string.repertoire_empty_body),
                modifier = Modifier.padding(innerPadding),
            )
            return@Scaffold
        }

        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            RepertoireSearchField(
                query = query,
                onQueryChange = viewModel::setQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
            )

            // Tag filter chips (M35c) — shown only once the repertoire has at least one tag.
            if (distinctTags.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                ) {
                    items(distinctTags, key = { it }) { tag ->
                        FilterChip(
                            selected = tag in selectedTags,
                            onClick = { viewModel.toggleTag(tag) },
                            label = { Text(tag) },
                        )
                    }
                }
            }

            // Phase D — no results for the current search query and/or tag filter
            if ((query.isNotBlank() || selectedTags.isNotEmpty()) && activeSongs.isEmpty() && retired.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.repertoire_no_search_results_title),
                    body = stringResource(R.string.repertoire_no_search_results_body),
                    modifier = Modifier.weight(1f),
                )
                return@Scaffold
            }

            LazyColumn(modifier = Modifier.weight(1f)) {

                // ── Active section ─────────────────────────────────────────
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
                            ActiveSongRow(
                                song = song,
                                onClick = { onSongClick(song.id) },
                                onSwipeRetire = { viewModel.retireSong(song.id) },
                                modifier = Modifier.animateItem(),
                            )
                            HorizontalDivider()
                        }
                    }
                }

                // ── Retired section (only when non-empty) ─────────────────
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
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables (screen-specific)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RepertoireSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        placeholder = { Text(stringResource(R.string.repertoire_search_hint)) },
        leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotBlank()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.repertoire_search_clear),
                    )
                }
            }
        },
        singleLine = true,
        colors = glissankiTextFieldColors(),
    )
}

/** An active-song row that can be swiped end-to-start to retire the song (with undo). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveSongRow(
    song: Song,
    onClick: () -> Unit,
    onSwipeRetire: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onSwipeRetire()
            }
            true
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = Spacing.screenHorizontal),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.repertoire_swipe_retire_label),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(
                        imageVector = Icons.Filled.Archive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        },
    ) {
        SongRow(song = song, onClick = onClick)
    }
}

@Composable
private fun SongRow(song: Song, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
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
            if (song.tags.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    song.tags.forEach { tag -> InfoChip(text = tag) }
                }
            }
        }
    }
}
