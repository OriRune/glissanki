package com.glissanki.ui.screens.repertoire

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SongStatus
import com.glissanki.ui.components.StepperRow

/**
 * Add / Edit Song screen.
 *
 * In **Add mode** ([SongEditViewModel.isEdit] == false), the form starts blank with
 * default values and creates a new song on Save.
 *
 * In **Edit mode** ([SongEditViewModel.isEdit] == true), the form is seeded once the
 * song loads from Room and updates the song on Save. Additional lifecycle actions
 * (Retire/Restore/Delete) are shown at the bottom of the form.
 *
 * [onDone] is called after any action that should close this screen. It pops the
 * back stack; the Repertoire list updates reactively via its Room Flow.
 *
 * Note: Until Milestone 8 (Song Detail), this screen is also the tap-through
 * destination when the user taps a song row in the Repertoire list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongEditScreen(
    onDone: () -> Unit = {},
    viewModel: SongEditViewModel = viewModel(factory = SongEditViewModel.Factory),
) {
    val song by viewModel.song.collectAsStateWithLifecycle()

    // ── Draft state ───────────────────────────────────────────────────────────
    var title         by remember { mutableStateOf("") }
    var composerArtist by remember { mutableStateOf("") }
    var instrument    by remember { mutableStateOf("") }
    var difficulty    by remember { mutableIntStateOf(1) }
    var masteryLevel  by remember { mutableStateOf(MasteryLevel.NEW_UNFAMILIAR) }

    // Seed drafts once the song loads in Edit mode.
    // LaunchedEffect re-triggers on key change, so this seeds exactly once per song.
    LaunchedEffect(song?.id) {
        song?.let { s ->
            title          = s.title
            composerArtist = s.composerArtist
            instrument     = s.instrument
            difficulty     = s.difficulty
            masteryLevel   = s.masteryLevel
        }
    }

    // ── Delete confirmation dialog ────────────────────────────────────────────
    var showDeleteDialog by remember { mutableStateOf(false) }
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
                        onDone()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            },
        )
    }

    // ── Screen ────────────────────────────────────────────────────────────────
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (viewModel.isEdit) "Edit song" else "Add song") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.save(title, composerArtist, instrument, difficulty, masteryLevel)
                            onDone()
                        },
                        enabled = title.isNotBlank(),
                    ) {
                        Text("Save")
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // ── Text fields ───────────────────────────────────────────────────
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = composerArtist,
                onValueChange = { composerArtist = it },
                label = { Text("Composer / artist") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = instrument,
                onValueChange = { instrument = it },
                label = { Text("Instrument") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))

            // ── Difficulty stepper ────────────────────────────────────────────
            StepperRow(
                label = "Difficulty",
                value = difficulty,
                unit = null,
                min = 1,
                max = 5,
                step = 1,
                onDecrement = { difficulty-- },
                onIncrement = { difficulty++ },
            )

            // ── Mastery level dropdown ────────────────────────────────────────
            Spacer(modifier = Modifier.height(4.dp))
            MasteryLevelDropdown(
                selected = masteryLevel,
                onSelect = { masteryLevel = it },
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Edit-only lifecycle actions ───────────────────────────────────
            if (viewModel.isEdit) {
                val currentSong = song
                if (currentSong != null) {
                    Spacer(modifier = Modifier.height(24.dp))

                    // Retire / Restore
                    if (currentSong.status == SongStatus.ACTIVE) {
                        OutlinedButton(
                            onClick = { viewModel.retire(); onDone() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Retire")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { viewModel.restore(); onDone() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Restore to Active")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Delete (destructive, gated by confirmation dialog)
                    Button(
                        onClick = { showDeleteDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Delete song")
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables (screen-specific)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MasteryLevelDropdown(
    selected: MasteryLevel,
    onSelect: (MasteryLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            label = { Text("Mastery level") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            MasteryLevel.entries.forEach { level ->
                DropdownMenuItem(
                    text = { Text(level.label) },
                    onClick = {
                        onSelect(level)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}
