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
import androidx.compose.material3.SnackbarHostState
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
import com.glissanki.ui.components.SwitchRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.ui.components.AutocompleteTextField
import com.glissanki.ui.components.MasteryLevelDropdown
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing

/**
 * Add / Edit Song screen (title, composer/artist, arranger, instrument, difficulty, mastery level).
 *
 * Reached from [SongDetailScreen] (Edit button) or from the Repertoire FAB (Add).
 * Lifecycle actions (Retire/Restore/Delete) live on [SongDetailScreen].
 *
 * Text fields carry appropriate KeyboardCapitalization hints:
 *   - Title → Sentences (capitalise first word)
 *   - Composer/artist, Arranger, Instrument → Words (names and proper nouns)
 *
 * Composer, Arranger, and Instrument fields are [AutocompleteTextField]s that suggest
 * previously-entered values as the user types (case-insensitive substring match).
 * In Add mode the Instrument field is pre-filled with the most recently used instrument.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongEditScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onDone: () -> Unit = {},
    viewModel: SongEditViewModel = viewModel(factory = SongEditViewModel.Factory),
) {
    val song by viewModel.song.collectAsStateWithLifecycle()
    val distinctComposers  by viewModel.distinctComposers.collectAsStateWithLifecycle()
    val distinctArrangers  by viewModel.distinctArrangers.collectAsStateWithLifecycle()
    val distinctInstruments by viewModel.distinctInstruments.collectAsStateWithLifecycle()
    val mostRecentInstrument by viewModel.mostRecentInstrument.collectAsStateWithLifecycle()

    // Phase A — collect VM error events → snackbar
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg -> snackbarHostState.showSnackbar(msg) }
    }

    // ── Draft state ───────────────────────────────────────────────────────────
    var title          by remember { mutableStateOf("") }
    var composerArtist by remember { mutableStateOf("") }
    var arranger       by remember { mutableStateOf("") }
    var instrument     by remember { mutableStateOf("") }
    var difficulty             by remember { mutableIntStateOf(1) }
    var masteryLevel           by remember { mutableStateOf(MasteryLevel.NEW_UNFAMILIAR) }
    var scheduleDoubleSessions by remember { mutableStateOf(false) }

    // Edit mode: seed drafts once the song loads (keys on song.id so this runs exactly once).
    LaunchedEffect(song?.id) {
        song?.let { s ->
            title                  = s.title
            composerArtist         = s.composerArtist
            arranger               = s.arranger
            instrument             = s.instrument
            difficulty             = s.difficulty
            masteryLevel           = s.masteryLevel
            scheduleDoubleSessions = s.scheduleDoubleSessions
        }
    }

    // Add mode: pre-fill instrument with the most recently used one (seed once, never clobber
    // user edits — only apply when instrument draft is still blank and we're not in edit mode).
    LaunchedEffect(mostRecentInstrument) {
        if (!viewModel.isEdit && instrument.isBlank() && mostRecentInstrument.isNotBlank()) {
            instrument = mostRecentInstrument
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
                            viewModel.save(
                                title = title,
                                composerArtist = composerArtist,
                                arranger = arranger,
                                instrument = instrument,
                                difficulty = difficulty,
                                masteryLevel = masteryLevel,
                                scheduleDoubleSessions = scheduleDoubleSessions,
                                onSuccess = onDone,
                            )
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
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
        ) {
            // ── Title ─────────────────────────────────────────────────────────
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title *") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Composer / artist ─────────────────────────────────────────────
            AutocompleteTextField(
                value = composerArtist,
                onValueChange = { composerArtist = it },
                suggestions = distinctComposers,
                label = "Composer / artist",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Arranger (optional) ───────────────────────────────────────────
            AutocompleteTextField(
                value = arranger,
                onValueChange = { arranger = it },
                suggestions = distinctArrangers,
                label = "Arranger",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Instrument ────────────────────────────────────────────────────
            AutocompleteTextField(
                value = instrument,
                onValueChange = { instrument = it },
                suggestions = distinctInstruments,
                label = "Instrument",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.s))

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
            Spacer(modifier = Modifier.height(Spacing.xs))
            MasteryLevelDropdown(
                selected = masteryLevel,
                onSelect = { masteryLevel = it },
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Double sessions toggle ────────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.xs))
            SwitchRow(
                label = "Schedule double sessions",
                checked = scheduleDoubleSessions,
                onCheckedChange = { scheduleDoubleSessions = it },
            )

            Spacer(modifier = Modifier.height(Spacing.xl))
        }
    }
}

// AutocompleteTextField and MasteryLevelDropdown are in ui/components/ (shared internal components).
