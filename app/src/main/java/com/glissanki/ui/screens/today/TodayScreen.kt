package com.glissanki.ui.screens.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.ScheduledSessionDraft
import com.glissanki.ui.components.CompletionDialog
import com.glissanki.ui.components.EditLogDialog
import com.glissanki.ui.components.MasteryLevelDropdown
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.SwitchRow
import com.glissanki.ui.components.UnscheduledLogDialog
import com.glissanki.ui.components.label
import com.glissanki.ui.screens.timer.TimerPhase
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// ─────────────────────────────────────────────────────────────────────────────
// File-level helpers (private)
// ─────────────────────────────────────────────────────────────────────────────

/** Short day+date format, e.g. "Mon, Jun 22". */
private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

/** Formats total minutes as a human-readable string: 0 → "0m", 40 → "40m", 135 → "2h 15m". */
private fun formatMinutes(total: Int): String {
    if (total == 0) return "0m"
    val h = total / 60
    val m = total % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}

/** Page index that maps to [TodayViewModel.today]. All other pages are ± offsets from this. */
private const val BASE_PAGE = Int.MAX_VALUE / 2

// ─────────────────────────────────────────────────────────────────────────────
// Root screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Today screen — the practical home screen.
 *
 * A [HorizontalPager] shows one day at a time:
 * - **Today / past**: scheduled sessions (Complete / Defer actions on today), completed logs,
 *   inactive tasks (deferred / missed / cancelled), and day-action buttons.
 * - **Future**: read-only forecast from [TodayViewModel.forecastFor].
 *
 * A streak chip in the [TopAppBar] shows consecutive scheduled practice days kept.
 * The date-navigation row provides prev/next arrows and a "Today" affordance when off-screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    onNavigateToTimerTab: () -> Unit = {},
    viewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory),
) {
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val songsById by viewModel.songsById.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val settings by viewModel.settingsSnapshot.collectAsStateWithLifecycle()
    val timerPhase by viewModel.timerPhase.collectAsStateWithLifecycle()

    // Holds the taskId the user tapped when a timer was already active. Non-null = show dialog.
    var pendingTimerTaskId by remember { mutableStateOf<String?>(null) }

    // Warning dialog — shown when user taps a task's Timer button while a session is active.
    pendingTimerTaskId?.let { taskId ->
        AlertDialog(
            onDismissRequest = { pendingTimerTaskId = null },
            title = { Text("Timer already active") },
            text = { Text("A practice timer is already running. Cancel it and start a new one?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.cancelActiveTimer()
                        viewModel.stageTimerTask(taskId)
                        pendingTimerTaskId = null
                        onNavigateToTimerTab()
                    },
                ) { Text("Cancel timer & start") }
            },
            dismissButton = {
                TextButton(onClick = { pendingTimerTaskId = null }) {
                    Text("Keep current timer")
                }
            },
        )
    }

    // Called by ScheduledTaskRow "Timer" buttons. Branches on whether a timer is already active.
    val onRequestTimer: (String) -> Unit = { taskId ->
        if (timerPhase != TimerPhase.IDLE) {
            pendingTimerTaskId = taskId
        } else {
            viewModel.stageTimerTask(taskId)
            onNavigateToTimerTab()
        }
    }

    val pagerState = rememberPagerState(initialPage = BASE_PAGE, pageCount = { Int.MAX_VALUE })
    val coroutineScope = rememberCoroutineScope()
    val currentDate = viewModel.today.plusDays((pagerState.currentPage - BASE_PAGE).toLong())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Today") },
                actions = {
                    if (streak > 0) {
                        Text(
                            text = "🔥 $streak",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(end = 16.dp),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {

            DateNavigationRow(
                date = currentDate,
                today = viewModel.today,
                onPrevious = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                    }
                },
                onNext = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                },
                onToday = {
                    coroutineScope.launch { pagerState.animateScrollToPage(BASE_PAGE) }
                },
            )

            HorizontalDivider()

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageDate = viewModel.today.plusDays((page - BASE_PAGE).toLong())
                DayPage(
                    date = pageDate,
                    today = viewModel.today,
                    songsById = songsById,
                    activeSongs = activeSongs,
                    sessionLengthMinutes = settings.sessionLengthMinutes,
                    viewModel = viewModel,
                    onRequestTimer = onRequestTimer,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Date navigation header
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DateNavigationRow(
    date: LocalDate,
    today: LocalDate,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Previous day",
            )
        }

        val dateLabel = when (date) {
            today -> "Today · ${date.format(shortDateFormatter)}"
            today.minusDays(1) -> "Yesterday · ${date.format(shortDateFormatter)}"
            else -> date.format(shortDateFormatter)
        }
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )

        if (date != today) {
            TextButton(onClick = onToday) { Text("Today") }
        } else {
            Spacer(modifier = Modifier.width(72.dp))
        }

        IconButton(onClick = onNext) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                contentDescription = "Next day",
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Day page (dispatches to future vs today/past)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPage(
    date: LocalDate,
    today: LocalDate,
    songsById: Map<String, Song>,
    activeSongs: List<Song>,
    sessionLengthMinutes: Int,
    viewModel: TodayViewModel,
    onRequestTimer: (taskId: String) -> Unit = {},
) {
    if (date > today) {
        // Future: read-only forecast, computed once per page entry
        val forecast by produceState<List<ScheduledSessionDraft>>(emptyList(), date) {
            value = viewModel.forecastFor(date)
        }
        FutureDayContent(forecast = forecast, songsById = songsById)
    } else {
        // Today or past: live task + log flows
        val tasks by viewModel.tasksFor(date).collectAsStateWithLifecycle(emptyList())
        val logs by viewModel.logsFor(date).collectAsStateWithLifecycle(emptyList())

        var taskToComplete by remember { mutableStateOf<ScheduledTask?>(null) }
        var logToEdit by remember { mutableStateOf<PracticeLog?>(null) }
        var showAddCustomSong by remember { mutableStateOf(false) }
        var showLogUnscheduled by remember { mutableStateOf(false) }

        logToEdit?.let { log ->
            val songsForDialog = if (activeSongs.any { it.id == log.songId }) activeSongs
                else listOfNotNull(songsById[log.songId]) + activeSongs
            EditLogDialog(
                log = log,
                songs = songsForDialog,
                onSave = { updated -> viewModel.editPracticeLog(updated); logToEdit = null },
                onDelete = { id -> viewModel.deletePracticeLog(id); logToEdit = null },
                onDismiss = { logToEdit = null },
            )
        }

        taskToComplete?.let { task ->
            CompletionDialog(
                task = task,
                songsById = songsById,
                onConfirm = { completions ->
                    viewModel.completeScheduledSession(task, completions)
                    taskToComplete = null
                },
                onDismiss = { taskToComplete = null },
            )
        }

        if (showAddCustomSong) {
            SongPickerDialog(
                songs = activeSongs,
                onSelect = { songId ->
                    viewModel.addCustomActiveSong(songId)
                    showAddCustomSong = false
                },
                onDismiss = { showAddCustomSong = false },
            )
        }

        if (showLogUnscheduled) {
            UnscheduledLogDialog(
                songs = activeSongs,
                defaultDurationMinutes = sessionLengthMinutes,
                onConfirm = { songId, duration, rating, notes, masteryLevelAfter, nmfp ->
                    viewModel.logUnscheduledPractice(songId, duration, rating, notes, date, masteryLevelAfter, nmfp)
                    showLogUnscheduled = false
                },
                onDismiss = { showLogUnscheduled = false },
            )
        }

        PastOrTodayContent(
            date = date,
            today = today,
            tasks = tasks,
            logs = logs,
            songsById = songsById,
            onCompleteTask = { taskToComplete = it },
            onDeferTask = { viewModel.deferSession(it) },
            onSkipOptional = { viewModel.skipOptionalReview(it) },
            onAddNextRecommended = { viewModel.addNextRecommended() },
            onAddCustomSong = { showAddCustomSong = true },
            onLogUnscheduled = { showLogUnscheduled = true },
            onEditLog = { logToEdit = it },
            onRequestTimer = onRequestTimer,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Future-day content (forecast, read-only)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun FutureDayContent(
    forecast: List<ScheduledSessionDraft>,
    songsById: Map<String, Song>,
) {
    if (forecast.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "No sessions forecast for this day.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item { SectionHeader("Forecast") }
            items(
                items = forecast,
                key = { draft -> draft.date.toString() + draft.songs.joinToString { it.songId } },
            ) { draft ->
                ForecastSessionRow(draft = draft, songsById = songsById)
                HorizontalDivider()
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Today / past-day content
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PastOrTodayContent(
    date: LocalDate,
    today: LocalDate,
    tasks: List<ScheduledTask>,
    logs: List<PracticeLog>,
    songsById: Map<String, Song>,
    onCompleteTask: (ScheduledTask) -> Unit,
    onDeferTask: (String) -> Unit,
    onSkipOptional: (String) -> Unit,
    onAddNextRecommended: () -> Unit,
    onAddCustomSong: () -> Unit,
    onLogUnscheduled: () -> Unit,
    onEditLog: (PracticeLog) -> Unit,
    onRequestTimer: (taskId: String) -> Unit = {},
) {
    val isToday = date == today
    val scheduledTasks = tasks.filter { it.status == ScheduledTaskStatus.SCHEDULED }
    val inactiveTasks = tasks.filter {
        it.status in setOf(
            ScheduledTaskStatus.DEFERRED,
            ScheduledTaskStatus.MISSED,
            ScheduledTaskStatus.CANCELLED,
        )
    }
    val hasContent = scheduledTasks.isNotEmpty() || logs.isNotEmpty() || inactiveTasks.isNotEmpty()

    LazyColumn(modifier = Modifier.fillMaxSize()) {

        // Scheduled sessions
        if (scheduledTasks.isNotEmpty()) {
            item { SectionHeader("Scheduled") }
            items(scheduledTasks, key = { it.id }) { task ->
                ScheduledTaskRow(
                    task = task,
                    songsById = songsById,
                    isToday = isToday,
                    onComplete = { onCompleteTask(task) },
                    onDefer = { onDeferTask(task.id) },
                    onSkip = { onSkipOptional(task.id) },
                    onStartTimer = { onRequestTimer(task.id) },
                )
                HorizontalDivider()
            }
        }

        // Completed practice logs
        if (logs.isNotEmpty()) {
            item { SectionHeader("Completed") }
            items(logs, key = { it.id }) { log ->
                LogRow(log = log, songsById = songsById, onClick = { onEditLog(log) })
                HorizontalDivider()
            }
        }

        // Deferred / missed / cancelled tasks
        if (inactiveTasks.isNotEmpty()) {
            item { SectionHeader("Other") }
            items(inactiveTasks, key = { it.id }) { task ->
                InactiveTaskRow(task = task, songsById = songsById)
                HorizontalDivider()
            }
        }

        // Empty state
        if (!hasContent) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isToday) "Nothing scheduled yet." else "No sessions on this day.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }

        // Day actions
        if (isToday) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onAddNextRecommended,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add next recommended") }
                    OutlinedButton(
                        onClick = onAddCustomSong,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add custom song") }
                    OutlinedButton(
                        onClick = onLogUnscheduled,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Log unscheduled practice") }
                }
            }
        } else {
            // Past days: only the log action
            item {
                OutlinedButton(
                    onClick = onLogUnscheduled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) { Text("Log practice") }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Row composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ScheduledTaskRow(
    task: ScheduledTask,
    songsById: Map<String, Song>,
    isToday: Boolean,
    onComplete: () -> Unit,
    onDefer: () -> Unit,
    onSkip: () -> Unit,
    onStartTimer: () -> Unit = {},
) {
    val songTitles = task.songs
        .mapNotNull { s -> songsById[s.songId]?.title }
        .joinToString(", ")
        .ifBlank { "Unknown song" }
    val totalMinutes = task.songs.sumOf { it.allocatedMinutes }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = songTitles, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = formatMinutes(totalMinutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (task.isOptionalReview) {
                    Text(
                        text = "Optional review",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (isToday) {
            if (task.isOptionalReview) {
                TextButton(onClick = onSkip) { Text("Skip") }
            } else {
                TextButton(onClick = onDefer) { Text("Defer") }
                TextButton(onClick = onStartTimer) { Text("Timer") }
                TextButton(onClick = onComplete) { Text("Complete") }
            }
        }
    }
}

@Composable
private fun LogRow(
    log: PracticeLog,
    songsById: Map<String, Song>,
    onClick: () -> Unit,
) {
    val title = songsById[log.songId]?.title ?: "Unknown song"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = formatMinutes(log.durationMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = log.rating.label(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!log.wasScheduled) {
                Text(
                    text = "Unscheduled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

@Composable
private fun InactiveTaskRow(
    task: ScheduledTask,
    songsById: Map<String, Song>,
) {
    val songTitles = task.songs
        .mapNotNull { s -> songsById[s.songId]?.title }
        .joinToString(", ")
        .ifBlank { "Unknown song" }
    val statusLabel = when (task.status) {
        ScheduledTaskStatus.DEFERRED -> "Deferred"
        ScheduledTaskStatus.MISSED -> "Missed"
        ScheduledTaskStatus.CANCELLED -> "Skipped"
        else -> ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = songTitles,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (statusLabel.isNotEmpty()) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ForecastSessionRow(
    draft: ScheduledSessionDraft,
    songsById: Map<String, Song>,
) {
    val titles = draft.songs
        .mapNotNull { s -> songsById[s.songId]?.title }
        .joinToString(", ")
        .ifBlank { "Unknown song" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = titles, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = formatMinutes(draft.durationMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (draft.isOptionalReview) {
                Text(
                    text = "Optional review",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}


// ─────────────────────────────────────────────────────────────────────────────
// Dialogs
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Song picker dialog for "Add custom song" action.
 * Shows a scrollable list of active songs; tapping one inserts it as a new scheduled session.
 */
@Composable
private fun SongPickerDialog(
    songs: List<Song>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add custom song") },
        text = {
            if (songs.isEmpty()) {
                Text(
                    text = "No active songs available.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn {
                    items(songs, key = { it.id }) { song ->
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(song.id) }
                                .padding(vertical = 12.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
