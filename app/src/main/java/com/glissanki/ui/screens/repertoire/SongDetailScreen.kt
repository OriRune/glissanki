package com.glissanki.ui.screens.repertoire

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.ui.components.ConfirmDialog
import com.glissanki.ui.components.EditLogDialog
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.InfoChip
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.components.MasteryChip
import com.glissanki.ui.components.MasteryLevelDot
import com.glissanki.ui.components.MasteryLevelDropdown
import com.glissanki.ui.components.RatingChip
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.SparklineChart
import com.glissanki.ui.components.SwitchRow
import com.glissanki.ui.components.glissankiTextFieldColors
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.theme.glissanki
import com.glissanki.ui.util.formatMinutes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SongDetailScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onBack: () -> Unit = {},
    onEdit: (String) -> Unit = {},
    viewModel: SongDetailViewModel = viewModel(factory = SongDetailViewModel.Factory),
) {
    val song by viewModel.song.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val practiceLogs by viewModel.practiceLogs.collectAsStateWithLifecycle()
    val masteryHistory by viewModel.masteryHistory.collectAsStateWithLifecycle()
    val tempoSparkline by viewModel.tempoSparkline.collectAsStateWithLifecycle()
    val setlistsForSong by viewModel.setlistsForSong.collectAsStateWithLifecycle()
    val allSetlists by viewModel.allSetlists.collectAsStateWithLifecycle()
    val sections by viewModel.sections.collectAsStateWithLifecycle()
    val sectionNameDraft by viewModel.sectionNameDraft.collectAsStateWithLifecycle()
    val sectionMasteryLevelDraft by viewModel.sectionMasteryLevelDraft.collectAsStateWithLifecycle()
    val sectionMasteryDraft = MasteryLevel.fromLevel(sectionMasteryLevelDraft)
    val sectionTargetTempoDraft by viewModel.sectionTargetTempoDraft.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Phase A — collect VM error events → snackbar
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    // Section-retire-undo (M37a) — mirrors RepertoireScreen's swipe-retire-undo snackbar.
    LaunchedEffect(viewModel) {
        viewModel.actionEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoRetireSection()
            }
        }
    }

    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    // Dialog visibility only — each checkbox toggle writes immediately (no draft to preserve).
    var showAddToSetlistDialog by rememberSaveable { mutableStateOf(false) }
    // Dialog visibility only — its draft (name + mastery) is VM-owned; see SongDetailViewModel.
    var showSectionDialog by rememberSaveable { mutableStateOf(false) }
    var isEditingSection by rememberSaveable { mutableStateOf(false) }
    val editLogState by viewModel.editLogForm.state.collectAsStateWithLifecycle()

    if (showAddToSetlistDialog) {
        val memberIds = setlistsForSong.map { it.id }.toSet()
        AlertDialog(
            onDismissRequest = { showAddToSetlistDialog = false },
            title = { Text(stringResource(R.string.song_detail_add_to_setlist)) },
            text = {
                if (allSetlists.isEmpty()) {
                    Text(stringResource(R.string.setlists_empty))
                } else {
                    Column {
                        allSetlists.forEach { setlist ->
                            val isMember = setlist.id in memberIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        viewModel.toggleSetlistMembership(setlist.id, isMember)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isMember,
                                    onCheckedChange = { viewModel.toggleSetlistMembership(setlist.id, isMember) },
                                )
                                Text(text = setlist.name, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddToSetlistDialog = false }) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    if (showSectionDialog) {
        AlertDialog(
            onDismissRequest = { showSectionDialog = false },
            title = {
                Text(
                    stringResource(
                        if (isEditingSection) R.string.song_section_dialog_title_edit
                        else R.string.song_section_dialog_title_add
                    )
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedTextField(
                        value = sectionNameDraft,
                        onValueChange = viewModel::setSectionNameDraft,
                        label = { Text(stringResource(R.string.song_section_name_hint)) },
                        colors = glissankiTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MasteryLevelDropdown(
                        selected = sectionMasteryDraft,
                        onSelect = viewModel::setSectionMasteryDraft,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Optional (M38); blank input means "unset" (null), non-digit characters are
                    // filtered out rather than rejecting the whole edit.
                    OutlinedTextField(
                        value = sectionTargetTempoDraft?.toString() ?: "",
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            viewModel.setSectionTargetTempoDraft(if (digits.isBlank()) null else digits.toIntOrNull())
                        },
                        label = { Text(stringResource(R.string.song_section_target_tempo_label)) },
                        colors = glissankiTextFieldColors(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.confirmSectionDialog()
                    showSectionDialog = false
                }) { Text(stringResource(R.string.settings_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showSectionDialog = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    editLogState?.let { state ->
        // Include the log's current song even if it's retired (not in activeSongs).
        val logSongId = state.log.songId
        val songsForDialog: List<Song> = if (logSongId == null || activeSongs.any { it.id == logSongId }) activeSongs
            else listOfNotNull(song) + activeSongs
        EditLogDialog(
            state = state,
            songs = songsForDialog,
            onSelectSong = viewModel.editLogForm::selectSong,
            onSongDropdownExpandedChange = viewModel.editLogForm::setSongDropdownExpanded,
            onRatingChange = viewModel.editLogForm::setRating,
            onMasteryChange = viewModel.editLogForm::setMastery,
            onNotesChange = viewModel.editLogForm::setNotes,
            onRequestDelete = { viewModel.editLogForm.requestDelete() },
            onCancelDelete = { viewModel.editLogForm.cancelDelete() },
            onStartRecording = { viewModel.startEditLogRecording() },
            onStopRecording = { viewModel.stopEditLogRecording() },
            onPlayRecording = { viewModel.playEditLogRecording() },
            onStopPlayback = { viewModel.stopEditLogPlayback() },
            onDeleteRecording = { viewModel.deleteEditLogRecording() },
            onSave = { viewModel.confirmEditLog() },
            onDelete = { viewModel.confirmDeleteLog() },
            onDismiss = { viewModel.dismissEditLog() },
        )
    }

    // Phase D — replace raw AlertDialog with ConfirmDialog(destructive = true)
    if (showDeleteDialog) {
        ConfirmDialog(
            title = stringResource(R.string.song_detail_delete_dialog_title),
            body = stringResource(R.string.song_detail_delete_dialog_body),
            confirmLabel = stringResource(R.string.song_detail_delete_confirm),
            destructive = true,
            onConfirm = {
                showDeleteDialog = false
                viewModel.delete(onSuccess = onBack)
            },
            onDismiss = { showDeleteDialog = false },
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
                            contentDescription = stringResource(R.string.song_detail_back_description),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showAddToSetlistDialog = true },
                        enabled = song != null,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = stringResource(R.string.song_detail_add_to_setlist),
                        )
                    }
                    TextButton(
                        onClick = { song?.id?.let { onEdit(it) } },
                        enabled = song != null,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            modifier = Modifier.padding(end = Spacing.xs),
                        )
                        Text(stringResource(R.string.song_detail_edit_button))
                    }
                },
            )
        },
    ) { innerPadding ->
        // Phase B — loading state while song hasn't emitted yet
        if (song == null && practiceLogs.isEmpty() && masteryHistory.isEmpty()) {
            LoadingState(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        val currentSong = song

        // M30 (report §6): single top-level LazyColumn — was a Column + verticalScroll that
        // eagerly composed the whole practice/mastery history. Nesting a LazyColumn for just the
        // history sections inside that verticalScroll would crash (infinite-height constraint),
        // so the whole screen body converts to one LazyColumn instead.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(vertical = Spacing.s),
        ) {
            // ── Metadata + NMFP toggle ──────────────────────────────────────────
            if (currentSong != null) {
                item {
                    Column {
                        SectionHeader(stringResource(R.string.song_detail_section_info))
                        if (currentSong.status == SongStatus.RETIRED) {
                            DetailRow(
                                label = stringResource(R.string.song_detail_label_status),
                                value = stringResource(R.string.song_detail_value_retired),
                            )
                        }
                        if (currentSong.composerArtist.isNotBlank()) {
                            DetailRow(
                                label = stringResource(R.string.song_detail_label_composer),
                                value = currentSong.composerArtist,
                            )
                        }
                        if (currentSong.arranger.isNotBlank()) {
                            DetailRow(
                                label = stringResource(R.string.song_detail_label_arranger),
                                value = currentSong.arranger,
                            )
                        }
                        if (currentSong.instrument.isNotBlank()) {
                            DetailRow(
                                label = stringResource(R.string.song_detail_label_instrument),
                                value = currentSong.instrument,
                            )
                        }
                        DetailRow(
                            label = stringResource(R.string.song_detail_label_difficulty),
                            value = currentSong.difficulty.toString(),
                        )
                        if (currentSong.notes.isNotBlank()) {
                            DetailRow(
                                label = stringResource(R.string.song_detail_label_notes),
                                value = currentSong.notes,
                            )
                        }
                        if (currentSong.referenceLinks.isNotEmpty()) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = Spacing.screenHorizontal,
                                    vertical = Spacing.rowVertical,
                                ),
                            ) {
                                Text(
                                    text = stringResource(R.string.song_detail_section_reference_links),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                currentSong.referenceLinks.forEach { link ->
                                    ReferenceLinkRow(link)
                                }
                            }
                        }
                        if (currentSong.tags.isNotEmpty()) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = Spacing.screenHorizontal,
                                    vertical = Spacing.rowVertical,
                                ),
                            ) {
                                Text(
                                    text = stringResource(R.string.song_detail_label_tags),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(Spacing.xs))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    currentSong.tags.forEach { tag -> InfoChip(text = tag) }
                                }
                            }
                        }
                        if (setlistsForSong.isNotEmpty()) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = Spacing.screenHorizontal,
                                    vertical = Spacing.rowVertical,
                                ),
                            ) {
                                Text(
                                    text = stringResource(R.string.song_detail_label_setlists),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(Spacing.xs))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    setlistsForSong.forEach { setlist -> InfoChip(text = setlist.name) }
                                }
                            }
                        }
                        // Mastery level — framed chip for detail context
                        Column(
                            modifier = Modifier.padding(
                                horizontal = Spacing.screenHorizontal,
                                vertical = Spacing.rowVertical,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.song_detail_label_mastery_level),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MasteryChip(
                                level = currentSong.masteryLevel,
                                modifier = Modifier.padding(top = Spacing.xs),
                            )
                        }

                        Spacer(modifier = Modifier.height(Spacing.s))

                        SwitchRow(
                            label = stringResource(R.string.song_detail_label_needs_more_practice),
                            checked = currentSong.needsMoreFrequentPractice,
                            onCheckedChange = { viewModel.toggleNeedsMoreFrequentPractice() },
                        )

                        Spacer(modifier = Modifier.height(Spacing.s))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(Spacing.s))
                    }
                }
            }

            // ── Sections (M37a) ──────────────────────────────────────────────
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader(
                        title = stringResource(R.string.song_sections_header),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        viewModel.startAddSection()
                        isEditingSection = false
                        showSectionDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.song_section_add),
                        )
                    }
                }
            }
            items(sections, key = { it.id }) { section ->
                SectionRow(
                    section = section,
                    onClick = {
                        viewModel.startEditSection(section)
                        isEditingSection = true
                        showSectionDialog = true
                    },
                    onSwipeRetire = { viewModel.retireSection(section.id) },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = Spacing.screenHorizontal))
            }
            if (sections.isNotEmpty()) {
                item { Spacer(modifier = Modifier.height(Spacing.s)) }
            }

            // ── Stats ─────────────────────────────────────────────────────────
            item {
                Column {
                    SectionHeader(stringResource(R.string.song_detail_section_stats))
                    val totalMinutes = practiceLogs.sumOf { it.durationMinutes }
                    DetailRow(
                        label = stringResource(R.string.song_detail_label_sessions),
                        value = practiceLogs.size.toString(),
                    )
                    DetailRow(
                        label = stringResource(R.string.song_detail_label_total_practice_time),
                        value = formatMinutes(totalMinutes),
                    )

                    Spacer(modifier = Modifier.height(Spacing.s))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(Spacing.s))

                    SectionHeader(stringResource(R.string.song_detail_section_practice_history))
                }
            }

            // ── Practice history ──────────────────────────────────────────────
            if (practiceLogs.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.MusicNote,
                        title = stringResource(R.string.song_detail_empty_practice_title),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.l),
                    )
                }
            } else {
                items(practiceLogs) { log ->
                    PracticeLogRow(log = log, onClick = { viewModel.requestEditLog(log) })
                    HorizontalDivider(modifier = Modifier.padding(horizontal = Spacing.screenHorizontal))
                }
            }

            // ── Mastery history ───────────────────────────────────────────────
            item {
                Column {
                    Spacer(modifier = Modifier.height(Spacing.s))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(Spacing.s))
                    SectionHeader(stringResource(R.string.song_detail_section_mastery_history))
                }
            }

            if (masteryHistory.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.History,
                        title = stringResource(R.string.song_detail_empty_mastery_title),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.l),
                    )
                }
            } else {
                items(masteryHistory) { entry ->
                    MasteryHistoryRow(entry)
                    HorizontalDivider(modifier = Modifier.padding(horizontal = Spacing.screenHorizontal))
                }
            }

            // ── Tempo history (M38 Step 5) ──────────────────────────────────────
            item {
                Column {
                    Spacer(modifier = Modifier.height(Spacing.s))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(Spacing.s))
                    SectionHeader(stringResource(R.string.song_detail_section_tempo_history))

                    if (tempoSparkline.isEmpty()) {
                        EmptyState(
                            icon = Icons.AutoMirrored.Outlined.ShowChart,
                            title = stringResource(R.string.song_detail_empty_tempo_title),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.l),
                        )
                    } else {
                        SparklineChart(
                            points = tempoSparkline,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(Spacing.xl + Spacing.xxl)
                                .padding(vertical = Spacing.s),
                        )
                    }
                }
            }

            // ── Actions ───────────────────────────────────────────────────────
            if (currentSong != null) {
                item {
                    Column {
                        Spacer(modifier = Modifier.height(Spacing.l))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(Spacing.l))

                        if (currentSong.status == SongStatus.ACTIVE) {
                            OutlinedButton(
                                onClick = { viewModel.retire(onSuccess = onBack) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.screenHorizontal),
                            ) { Text(stringResource(R.string.song_detail_retire_button)) }
                        } else {
                            OutlinedButton(
                                onClick = { viewModel.restore(onSuccess = onBack) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.screenHorizontal),
                            ) { Text(stringResource(R.string.song_detail_restore_button)) }
                        }

                        Spacer(modifier = Modifier.height(Spacing.s))

                        Button(
                            onClick = { showDeleteDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.glissanki.warningMuted.copy(alpha = 0.14f),
                                contentColor = MaterialTheme.glissanki.warningMuted,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.screenHorizontal),
                        ) { Text(stringResource(R.string.song_detail_delete_song_button)) }

                        Spacer(modifier = Modifier.height(Spacing.xl))
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * A single tappable reference link (M35b). Tapping launches an [Intent.ACTION_VIEW] for [link]'s
 * url — a bare `example.com`-style url (no scheme) is treated as `https://`. A malformed url or a
 * device with no app able to handle it is a silent no-op via [runCatching], matching how other
 * best-effort external launches in this app degrade (no crash, no dialog).
 */
@Composable
private fun ReferenceLinkRow(link: ReferenceLink) {
    val context = LocalContext.current
    val displayText = link.label.ifBlank { link.url }
    Text(
        text = displayText,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) {
                runCatching {
                    val url = if (link.url.contains("://")) link.url else "https://${link.url}"
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
            .padding(vertical = Spacing.xs),
    )
}

@Composable
private fun PracticeLogRow(log: PracticeLog, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.song_detail_log_summary_format,
                    formatDate(log.practiceDate.toString()),
                    formatMinutes(log.durationMinutes),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            RatingChip(rating = log.rating)
        }
        if (log.notes.isNotBlank()) {
            Text(
                text = log.notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A section row (M37a) that can be swiped end-to-start to retire it (with undo) — mirrors
 * [com.glissanki.ui.screens.repertoire.RepertoireScreen]'s `ActiveSongRow` swipe gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionRow(
    section: Section,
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
                        text = stringResource(R.string.song_section_retire_label),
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .clickable(onClick = onClick, role = Role.Button)
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            MasteryLevelDot(level = section.masteryLevel)
            Text(
                text = section.name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MasteryHistoryRow(entry: MasteryHistoryEntry) {
    Column(modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s)) {
        Text(
            text = stringResource(
                R.string.song_detail_mastery_change_format,
                entry.oldLevel.label,
                entry.newLevel.label,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(
                R.string.song_detail_mastery_meta_format,
                formatInstant(entry.changedAt),
                entry.source.displayLabel(),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Composable rather than a pure helper (M31 sweep): resolves display text via stringResource,
// which requires a composition context — only called from MasteryHistoryRow above.
@Composable
private fun MasteryChangeSource.displayLabel(): String = when (this) {
    MasteryChangeSource.PRACTICE_COMPLETION -> stringResource(R.string.song_detail_source_practice_completion)
    MasteryChangeSource.PRACTICE_LOG_EDIT -> stringResource(R.string.song_detail_source_log_edit)
    MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE -> stringResource(R.string.song_detail_source_manual_change)
}

// ─────────────────────────────────────────────────────────────────────────────
// Pure helpers
// ─────────────────────────────────────────────────────────────────────────────

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

private fun formatDate(isoDate: String): String =
    runCatching { java.time.LocalDate.parse(isoDate).format(dateFormatter) }.getOrDefault(isoDate)

private fun formatInstant(instant: Instant): String =
    instant.atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter)
