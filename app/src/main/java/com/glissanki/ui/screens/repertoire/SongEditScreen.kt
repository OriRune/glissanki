package com.glissanki.ui.screens.repertoire

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.glissanki.ui.components.SwitchRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.ui.components.AutocompleteTextField
import com.glissanki.ui.components.MasteryLevelDropdown
import com.glissanki.ui.components.SectionHeader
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
 *
 * Draft field state (report §4.1, M27) lives in [SongEditViewModel], backed by a
 * `SavedStateHandle`, so in-progress input survives rotation and process death — this
 * composable holds no local draft state of its own.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SongEditScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onDone: () -> Unit = {},
    viewModel: SongEditViewModel = viewModel(factory = SongEditViewModel.Factory),
) {
    val distinctComposers  by viewModel.distinctComposers.collectAsStateWithLifecycle()
    val distinctArrangers  by viewModel.distinctArrangers.collectAsStateWithLifecycle()
    val distinctInstruments by viewModel.distinctInstruments.collectAsStateWithLifecycle()

    // ── Draft state (owned by the VM — survives rotation and process death) ───────────────────
    val title by viewModel.title.collectAsStateWithLifecycle()
    val composerArtist by viewModel.composerArtist.collectAsStateWithLifecycle()
    val arranger by viewModel.arranger.collectAsStateWithLifecycle()
    val instrument by viewModel.instrument.collectAsStateWithLifecycle()
    val difficulty by viewModel.difficulty.collectAsStateWithLifecycle()
    val masteryLevelOrdinal by viewModel.masteryLevel.collectAsStateWithLifecycle()
    val masteryLevel = MasteryLevel.fromLevel(masteryLevelOrdinal)
    val scheduleDoubleSessions by viewModel.scheduleDoubleSessions.collectAsStateWithLifecycle()
    val estimatedDurationMinutes by viewModel.estimatedDurationMinutes.collectAsStateWithLifecycle()
    val targetTempoBpm by viewModel.targetTempoBpm.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val referenceLinks by viewModel.referenceLinks.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val distinctTags by viewModel.distinctTags.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Phase A — collect VM error events → snackbar
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    // ── Screen ────────────────────────────────────────────────────────────────
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (viewModel.isEdit) {
                            stringResource(R.string.song_edit_title_edit)
                        } else {
                            stringResource(R.string.song_edit_title_add)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.song_edit_back_description),
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { viewModel.save(onSuccess = onDone) },
                        enabled = title.isNotBlank(),
                    ) {
                        Text(stringResource(R.string.song_edit_save))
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
                onValueChange = { viewModel.setTitle(it) },
                label = { Text(stringResource(R.string.song_edit_label_title)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Composer / artist ─────────────────────────────────────────────
            AutocompleteTextField(
                value = composerArtist,
                onValueChange = { viewModel.setComposerArtist(it) },
                suggestions = distinctComposers,
                label = stringResource(R.string.song_edit_label_composer),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Arranger (optional) ───────────────────────────────────────────
            AutocompleteTextField(
                value = arranger,
                onValueChange = { viewModel.setArranger(it) },
                suggestions = distinctArrangers,
                label = stringResource(R.string.song_edit_label_arranger),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.m))

            // ── Instrument ────────────────────────────────────────────────────
            AutocompleteTextField(
                value = instrument,
                onValueChange = { viewModel.setInstrument(it) },
                suggestions = distinctInstruments,
                label = stringResource(R.string.song_edit_label_instrument),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.s))

            // ── Difficulty stepper ────────────────────────────────────────────
            StepperRow(
                label = stringResource(R.string.song_edit_label_difficulty),
                value = difficulty,
                unit = null,
                min = 1,
                max = 5,
                step = 1,
                onDecrement = { viewModel.setDifficulty(difficulty - 1) },
                onIncrement = { viewModel.setDifficulty(difficulty + 1) },
            )

            // ── Estimated session duration stepper (M34) — same 5–120/step-5 range as the
            // Settings screen's session-length stepper, since this replaces that flat default
            // on a per-song basis.
            Spacer(modifier = Modifier.height(Spacing.xs))
            StepperRow(
                label = stringResource(R.string.song_edit_label_estimated_duration),
                value = estimatedDurationMinutes,
                unit = stringResource(R.string.settings_unit_minutes),
                min = 5,
                max = 120,
                step = 5,
                onDecrement = { viewModel.setEstimatedDurationMinutes((estimatedDurationMinutes - 5).coerceAtLeast(5)) },
                onIncrement = { viewModel.setEstimatedDurationMinutes((estimatedDurationMinutes + 5).coerceAtMost(120)) },
            )

            // ── Target tempo (optional, M38) — blank input means "unset" (null); non-digit
            // characters are filtered out rather than rejecting the whole edit, so a stray paste
            // never crashes the field.
            Spacer(modifier = Modifier.height(Spacing.m))
            OutlinedTextField(
                value = targetTempoBpm?.toString() ?: "",
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }
                    viewModel.setTargetTempoBpm(if (digits.isBlank()) null else digits.toIntOrNull())
                },
                label = { Text(stringResource(R.string.song_edit_label_target_tempo)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Mastery level dropdown ────────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.xs))
            MasteryLevelDropdown(
                selected = masteryLevel,
                onSelect = { viewModel.setMasteryLevel(it) },
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Double sessions toggle ────────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.xs))
            SwitchRow(
                label = stringResource(R.string.song_edit_label_schedule_double_sessions),
                checked = scheduleDoubleSessions,
                onCheckedChange = { viewModel.setScheduleDoubleSessions(it) },
            )

            // ── Notes (optional, multiline) ────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.m))
            OutlinedTextField(
                value = notes,
                onValueChange = { viewModel.setNotes(it) },
                label = { Text(stringResource(R.string.song_edit_label_notes)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Reference links (optional) ─────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.m))
            SectionHeader(stringResource(R.string.song_edit_section_reference_links))
            referenceLinks.forEachIndexed { index, link ->
                ReferenceLinkRow(
                    link = link,
                    onLabelChange = { viewModel.updateReferenceLink(index, it, link.url) },
                    onUrlChange = { viewModel.updateReferenceLink(index, link.label, it) },
                    onRemove = { viewModel.removeReferenceLink(index) },
                )
                Spacer(modifier = Modifier.height(Spacing.s))
            }
            TextButton(onClick = { viewModel.addReferenceLink() }) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.padding(end = Spacing.xs),
                )
                Text(stringResource(R.string.song_edit_add_link))
            }

            // ── Tags (optional, M35c) ───────────────────────────────────────────
            Spacer(modifier = Modifier.height(Spacing.m))
            SectionHeader(stringResource(R.string.song_edit_section_tags))
            var tagInput by remember { mutableStateOf("") }
            if (tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    tags.forEach { tag ->
                        InputChip(
                            selected = false,
                            onClick = { viewModel.removeTag(tag) },
                            label = { Text(tag) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.song_edit_remove_tag, tag),
                                    modifier = Modifier.size(InputChipDefaults.IconSize),
                                )
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(Spacing.xs))
            }
            OutlinedTextField(
                value = tagInput,
                onValueChange = { tagInput = it },
                label = { Text(stringResource(R.string.song_edit_tag_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    viewModel.addTag(tagInput)
                    tagInput = ""
                }),
                trailingIcon = {
                    IconButton(onClick = { viewModel.addTag(tagInput); tagInput = "" }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.song_edit_add_tag),
                        )
                    }
                },
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            // Suggestion chips for tags already used elsewhere in the repertoire, excluding
            // ones already on this song — tapping adds them without retyping.
            val tagSuggestions = distinctTags.filterNot { suggestion ->
                tags.any { it.equals(suggestion, ignoreCase = true) }
            }
            if (tagSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(Spacing.xs))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    tagSuggestions.forEach { suggestion ->
                        AssistChip(onClick = { viewModel.addTag(suggestion) }, label = { Text(suggestion) })
                    }
                }
            }

            Spacer(modifier = Modifier.height(Spacing.xl))
        }
    }
}

/** One editable reference-link row: label + URL fields side by side, plus a delete button. */
@Composable
private fun ReferenceLinkRow(
    link: ReferenceLink,
    onLabelChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            OutlinedTextField(
                value = link.label,
                onValueChange = onLabelChange,
                label = { Text(stringResource(R.string.song_edit_label_link_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(Spacing.xs))
            OutlinedTextField(
                value = link.url,
                onValueChange = onUrlChange,
                label = { Text(stringResource(R.string.song_edit_label_link_url)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = glissankiTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.song_edit_remove_link),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// AutocompleteTextField and MasteryLevelDropdown are in ui/components/ (shared internal components).
