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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.glissanki.ui.components.MasteryLevelDropdown
import com.glissanki.ui.components.StepperRow

/**
 * Add / Edit Song screen (five metadata fields: title, composer/artist, instrument,
 * difficulty, mastery level).
 *
 * Reached from [SongDetailScreen] (Edit button) or from the Repertoire FAB (Add).
 * Lifecycle actions (Retire/Restore/Delete) live on [SongDetailScreen].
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

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

// MasteryLevelDropdown is in ui/components/MasteryLevelDropdown.kt (shared internal component).
