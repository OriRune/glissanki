package com.glissanki.ui.screens.setlists

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.Setlist
import com.glissanki.ui.components.ConfirmDialog
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing

/**
 * Setlists list screen (M35d) — reached via a top-bar action on the Repertoire screen (not a
 * bottom-nav tab). Lists every setlist with its song count; the FAB opens a create-name dialog.
 *
 * Tri-state loading pattern: null = loading, emptyList = no setlists yet, else content — mirrors
 * [com.glissanki.ui.screens.repertoire.RepertoireScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetlistListScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onBack: () -> Unit = {},
    onSetlistClick: (String) -> Unit = {},
    viewModel: SetlistListViewModel = viewModel(factory = SetlistListViewModel.Factory),
) {
    val setlists by viewModel.setlists.collectAsStateWithLifecycle()
    val newSetlistName by viewModel.newSetlistName.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(stringResource(R.string.setlist_create)) },
            text = {
                OutlinedTextField(
                    value = newSetlistName,
                    onValueChange = viewModel::setNewSetlistName,
                    placeholder = { Text(stringResource(R.string.setlist_name_hint)) },
                    singleLine = true,
                    colors = glissankiTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCreateDialog = false
                        viewModel.createSetlist(onSuccess = onSetlistClick)
                    },
                    enabled = newSetlistName.isNotBlank(),
                ) { Text(stringResource(R.string.setlist_create)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    pendingDelete?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.setlist_delete),
            body = stringResource(R.string.setlist_delete_confirm),
            confirmLabel = stringResource(R.string.setlist_delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteSetlist(id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setlists_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.song_detail_back_description),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = stringResource(R.string.setlist_create))
            }
        },
    ) { innerPadding ->
        if (setlists == null) {
            LoadingState(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        val currentSetlists = setlists!!

        if (currentSetlists.isEmpty()) {
            EmptyState(
                icon = Icons.AutoMirrored.Outlined.QueueMusic,
                title = stringResource(R.string.setlists_empty),
                modifier = Modifier.padding(innerPadding),
            )
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            items(currentSetlists, key = { it.id }) { setlist ->
                SetlistRow(
                    setlist = setlist,
                    onClick = { onSetlistClick(setlist.id) },
                    onDeleteClick = { pendingDelete = setlist.id },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SetlistRow(setlist: Setlist, onClick: () -> Unit, onDeleteClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(text = setlist.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = pluralStringResource(
                    R.plurals.setlist_song_count,
                    setlist.songs.size,
                    setlist.songs.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDeleteClick) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = stringResource(R.string.setlist_delete),
            )
        }
    }
}
