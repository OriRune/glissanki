package com.glissanki.ui.screens.setlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.Song
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Setlist Detail screen (M35d) — shows the setlist's songs in running order with up/down reorder
 * and remove controls, an "Add songs" picker, and a rename action in the top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetlistDetailScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onBack: () -> Unit = {},
    viewModel: SetlistDetailViewModel = viewModel(factory = SetlistDetailViewModel.Factory),
) {
    val setlist by viewModel.setlist.collectAsStateWithLifecycle()
    val orderedSongs by viewModel.orderedSongs.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val renameDraft by viewModel.renameDraft.collectAsStateWithLifecycle()
    val pendingSelection by viewModel.pendingSelection.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var showAddSongsSheet by rememberSaveable { mutableStateOf(false) }
    var pickerSearch by rememberSaveable { mutableStateOf("") }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.setlist_rename)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = viewModel::setRenameDraft,
                    singleLine = true,
                    colors = glissankiTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRenameDialog = false
                        viewModel.confirmRename()
                    },
                    enabled = renameDraft.isNotBlank(),
                ) { Text(stringResource(R.string.setlist_rename)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showAddSongsSheet) {
        ModalBottomSheet(onDismissRequest = { showAddSongsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Text(stringResource(R.string.setlist_add_songs), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = pickerSearch,
                    onValueChange = { pickerSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.repertoire_search_hint)) },
                    singleLine = true,
                    colors = glissankiTextFieldColors(),
                )
                val filtered = activeSongs.filter {
                    pickerSearch.isBlank() || it.title.contains(pickerSearch, ignoreCase = true)
                }
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(filtered, key = { it.id }) { song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        ) {
                            Checkbox(
                                checked = song.id in pendingSelection,
                                onCheckedChange = { viewModel.togglePickerSong(song.id) },
                            )
                            Text(text = song.title, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                TextButton(
                    onClick = {
                        showAddSongsSheet = false
                        viewModel.confirmAddSongsPicker()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.common_confirm)) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(setlist?.name ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.song_detail_back_description),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            viewModel.startRename()
                            showRenameDialog = true
                        },
                        enabled = setlist != null,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.setlist_rename),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            PerformanceDateRow(
                date = setlist?.performanceDate,
                onDateChanged = viewModel::setPerformanceDate,
            )
            HorizontalDivider()

            TextButton(
                onClick = {
                    viewModel.openAddSongsPicker()
                    pickerSearch = ""
                    showAddSongsSheet = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Text(
                    text = stringResource(R.string.setlist_add_songs),
                    modifier = Modifier.padding(start = Spacing.xs),
                )
            }

            if (orderedSongs.isEmpty()) {
                EmptyState(
                    icon = Icons.AutoMirrored.Outlined.QueueMusic,
                    title = stringResource(R.string.setlist_empty),
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(orderedSongs, key = { it.id }) { song ->
                        SetlistSongRow(
                            song = song,
                            canMoveUp = orderedSongs.first() != song,
                            canMoveDown = orderedSongs.last() != song,
                            onMoveUp = { viewModel.moveUp(song.id) },
                            onMoveDown = { viewModel.moveDown(song.id) },
                            onRemove = { viewModel.removeSong(song.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun SetlistSongRow(
    song: Song,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = song.title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(R.string.setlist_move_up),
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(R.string.setlist_move_down),
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.setlist_remove_song),
            )
        }
    }
}

// Material3's DatePickerState.selectedDateMillis is deliberately UTC-based (so scrolling the
// picker never shifts a day depending on the device zone) — converting through the system
// zone here would off-by-one the result for any zone behind UTC. Unlike the vacation-date
// picker in SettingsScreen.kt (which this composable otherwise mirrors), this conversion uses
// ZoneOffset.UTC to match the picker's own convention.
private fun epochMillisToLocalDate(millis: Long?): LocalDate? =
    millis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }

private fun localDateToEpochMillis(date: LocalDate?): Long? =
    date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()

/**
 * Clickable "Performance date" row (M36b) — mirrors [com.glissanki.ui.screens.settings]'s vacation
 * date row/[DatePickerDialog] pattern, but this date is clearable (an inline Close action), since
 * [com.glissanki.data.repository.SetlistRepository.setPerformanceDate] accepts `null` to relax the
 * M36a scheduler ramp back to baseline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerformanceDateRow(
    date: LocalDate?,
    onDateChanged: (LocalDate?) -> Unit,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val notSetLabel = stringResource(R.string.settings_date_not_set)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { showPicker = true }
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.actionRowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.setlist_performance_date_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = date?.toString() ?: notSetLabel,
            style = MaterialTheme.typography.bodyLarge,
            color = if (date != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (date != null) {
            IconButton(onClick = { onDateChanged(null) }) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.setlist_performance_date_clear),
                )
            }
        }
    }

    if (showPicker) {
        // Created fresh each time the dialog opens so it always reflects the latest stored date.
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localDateToEpochMillis(date))
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    // Confirming without picking a new date must not clear the stored one.
                    val picked = epochMillisToLocalDate(pickerState.selectedDateMillis) ?: date
                    onDateChanged(picked)
                    showPicker = false
                }) { Text(stringResource(R.string.settings_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}
