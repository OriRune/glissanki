package com.glissanki.ui.screens.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.PerformanceRamp
import com.glissanki.domain.scheduler.ScheduledSessionDraft
import com.glissanki.domain.scheduler.SongPriorityScore
import com.glissanki.ui.components.CompletionDialog
import com.glissanki.ui.components.ConfirmDialog
import com.glissanki.ui.components.EditLogDialog
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.GlissankiCard
import com.glissanki.ui.components.GlissankiCardEmphasis
import com.glissanki.ui.components.MasteryLevelDot
import com.glissanki.ui.components.RatingChip
import com.glissanki.ui.components.RecitalChip
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.components.StatusChip
import com.glissanki.ui.components.StatusChipTone
import com.glissanki.ui.components.StepperRow
import com.glissanki.ui.components.UnscheduledLogDialog
import com.glissanki.ui.components.aggregateMasteryLevel
import com.glissanki.ui.components.label
import com.glissanki.ui.screens.timer.TimerPhase
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.util.formatMinutes
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// ─────────────────────────────────────────────────────────────────────────────
// File-level helpers (private)
// ─────────────────────────────────────────────────────────────────────────────

/** Short day+date format, e.g. "Mon, Jun 22". */
private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

/**
 * Nearest in-window recital countdown (M36b) across [songIds], relative to [today] — the same
 * window [PerformanceRamp] ramps within. Null if none of [songIds] has an upcoming performance
 * date within that window.
 */
private fun daysUntilRecital(
    songIds: List<String>,
    today: LocalDate,
    performanceDatesBySong: Map<String, LocalDate>,
): Long? = songIds
    .mapNotNull { performanceDatesBySong[it] }
    .map { date -> ChronoUnit.DAYS.between(today, date) }
    .filter { it in 0..PerformanceRamp.RAMP_WINDOW_DAYS }
    .minOrNull()

/**
 * Resolves (songId, sectionId) pairs (M37b) to one display string per song — a section-split
 * slot/task has multiple entries sharing a songId, one per named section; these collapse into a
 * single "Title (Section A, Section B)" entry rather than repeating the song title. A song with
 * no resolvable title is silently dropped, matching the pre-M37b behavior of just skipping it.
 */
private fun resolveTitles(
    songAndSectionIds: List<Pair<String, String?>>,
    songsById: Map<String, Song>,
    sectionsBySong: Map<String, List<Section>>,
): List<String> = songAndSectionIds
    .groupBy({ it.first }, { it.second })
    .mapNotNull { (songId, sectionIds) ->
        val title = songsById[songId]?.title ?: return@mapNotNull null
        val sectionNames = sectionIds.filterNotNull().mapNotNull { id ->
            sectionsBySong[songId]?.firstOrNull { it.id == id }?.name
        }
        if (sectionNames.isEmpty()) title else "$title (${sectionNames.joinToString(", ")})"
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
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onNavigateToTimerTab: () -> Unit = {},
    viewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory),
) {
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val restTokensAvailable by viewModel.restTokensAvailable.collectAsStateWithLifecycle()
    val songsById by viewModel.songsById.collectAsStateWithLifecycle()
    val activeSongs by viewModel.activeSongs.collectAsStateWithLifecycle()
    val timerPhase by viewModel.timerPhase.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val performanceDatesBySong by viewModel.performanceDatesBySong.collectAsStateWithLifecycle()
    val sectionsBySong by viewModel.sectionsBySong.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Phase A — collect VM error events → snackbar
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msgResId -> snackbarHostState.showSnackbar(context.getString(msgResId)) }
    }

    // "Running short today" (M34) — actionable undo snackbar.
    LaunchedEffect(viewModel) {
        viewModel.actionEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoRunningShort()
            }
        }
    }

    // "Session deferred" (M41 step 3) — actionable undo snackbar, separate channel from
    // "Running short today" above (see TodayViewModel.deferEvents kdoc). event.payload carries
    // the deferred task's id (review fix) so Undo always targets THIS snackbar's task even if
    // another defer happened before the user acted on this one.
    LaunchedEffect(viewModel) {
        viewModel.deferEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                event.payload?.let { viewModel.undoDefer(it) }
            }
        }
    }

    // Tempo-milestone nudge (M38) — "move to L4?" actionable snackbar, separate channel from
    // "Running short today" above (see TodayViewModel.tempoMilestoneEvents kdoc).
    LaunchedEffect(viewModel) {
        viewModel.tempoMilestoneEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = context.getString(event.messageResId, *event.messageArgs.toTypedArray()),
                actionLabel = context.getString(event.actionResId),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.onTempoMilestoneActionPerformed()
            }
        }
    }

    // Re-reads the clock on resume so returning to the app after midnight rolls `today` over
    // without waiting for the ViewModel's own midnight ticker (report §4.2, M28).
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDate()
        onPauseOrDispose {}
    }

    // Holds the taskId the user tapped when a timer was already active. Non-null = show dialog.
    var pendingTimerTaskId by rememberSaveable { mutableStateOf<String?>(null) }

    // Phase D — replace raw AlertDialog with ConfirmDialog for timer-already-active warning
    pendingTimerTaskId?.let { taskId ->
        ConfirmDialog(
            title = stringResource(R.string.today_timer_active_title),
            body = stringResource(R.string.today_timer_active_body),
            confirmLabel = stringResource(R.string.today_timer_active_confirm),
            dismissLabel = stringResource(R.string.today_timer_active_dismiss),
            onConfirm = {
                viewModel.cancelActiveTimer()
                viewModel.stageTimerTask(taskId)
                pendingTimerTaskId = null
                onNavigateToTimerTab()
            },
            onDismiss = { pendingTimerTaskId = null },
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

    // Called by the "Start today's practice" action (M39 step 6b/6c — player mode entry point).
    // viewModel.startPlayerMode already no-ops gracefully on an empty queue or an already-active
    // timer, but the caller still gates the one navigation call on a non-empty queue so an empty
    // day never lands the user on the Timer tab for nothing. Takes SONG ids (one per scheduled
    // task, M39 step 6c) — see DayPage's call site and TodayViewModel.startPlayerMode kdoc.
    val onStartPlayerMode: (List<String>) -> Unit = { songIds ->
        if (songIds.isNotEmpty()) {
            viewModel.startPlayerMode(songIds)
            onNavigateToTimerTab()
        }
    }

    val pagerState = rememberPagerState(initialPage = BASE_PAGE, pageCount = { Int.MAX_VALUE })
    val coroutineScope = rememberCoroutineScope()
    val currentDate = today.plusDays((pagerState.currentPage - BASE_PAGE).toLong())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.today_title)) },
                actions = {
                    // M39 step 2 — rest-token indicator sits alongside the flame chip, same
                    // "small text, only shown when non-zero" treatment as the streak itself.
                    if (restTokensAvailable > 0) {
                        val tokenDescription = stringResource(R.string.today_rest_token_description, restTokensAvailable)
                        Text(
                            text = stringResource(R.string.today_rest_token_indicator, restTokensAvailable),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .padding(end = Spacing.xs)
                                .clearAndSetSemantics { contentDescription = tokenDescription },
                        )
                    }
                    if (streak > 0) {
                        val streakDescription = stringResource(R.string.today_streak_days_description, streak)
                        Text(
                            text = stringResource(R.string.today_streak_flame, streak),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .padding(end = Spacing.screenHorizontal)
                                .clearAndSetSemantics { contentDescription = streakDescription },
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {

            DateNavigationRow(
                date = currentDate,
                today = today,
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
                val pageDate = today.plusDays((page - BASE_PAGE).toLong())
                DayPage(
                    date = pageDate,
                    today = today,
                    songsById = songsById,
                    activeSongs = activeSongs,
                    performanceDatesBySong = performanceDatesBySong,
                    sectionsBySong = sectionsBySong,
                    viewModel = viewModel,
                    onRequestTimer = onRequestTimer,
                    onStartPlayerMode = onStartPlayerMode,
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
            .padding(horizontal = Spacing.rowVertical, vertical = Spacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.today_nav_previous_day),
            )
        }

        val dateLabel = when (date) {
            today -> stringResource(R.string.today_date_today_format, date.format(shortDateFormatter))
            today.minusDays(1) -> stringResource(
                R.string.today_date_yesterday_format,
                date.format(shortDateFormatter),
            )
            else -> date.format(shortDateFormatter)
        }
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )

        if (date != today) {
            TextButton(onClick = onToday) { Text(stringResource(R.string.today_nav_jump_today)) }
        } else {
            Spacer(modifier = Modifier.width(Spacing.controlWidth))
        }

        IconButton(onClick = onNext) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                contentDescription = stringResource(R.string.today_nav_next_day),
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
    performanceDatesBySong: Map<String, LocalDate>,
    sectionsBySong: Map<String, List<Section>>,
    viewModel: TodayViewModel,
    onRequestTimer: (taskId: String) -> Unit = {},
    onStartPlayerMode: (songIds: List<String>) -> Unit = {},
) {
    if (date > today) {
        // Future: read-only forecast, computed once per page entry
        val forecast by produceState<List<ScheduledSessionDraft>>(emptyList(), date) {
            value = viewModel.forecastFor(date)
        }
        FutureDayContent(
            forecast = forecast,
            songsById = songsById,
            today = today,
            performanceDatesBySong = performanceDatesBySong,
            sectionsBySong = sectionsBySong,
        )
    } else {
        // Today or past: live task + log flows. remember(date) reuses the same Flow instance
        // across recompositions, re-subscribing only when the page's date actually changes —
        // otherwise DayPage's own recompositions (unrelated to date) would tear down and
        // re-create the collector on every pass, causing flicker and redundant Room queries.
        val tasks by remember(date) { viewModel.tasksFor(date) }.collectAsStateWithLifecycle(emptyList())
        val logs by remember(date) { viewModel.logsFor(date) }.collectAsStateWithLifecycle(emptyList())

        var showAddCustomSong by rememberSaveable { mutableStateOf(false) }

        val completionState by viewModel.completionForm.state.collectAsStateWithLifecycle()
        val unscheduledLogState by viewModel.unscheduledLogForm.state.collectAsStateWithLifecycle()
        val editLogState by viewModel.editLogForm.state.collectAsStateWithLifecycle()

        editLogState?.let { state ->
            val logSongId = state.log.songId
            val songsForDialog = if (logSongId == null || activeSongs.any { it.id == logSongId }) activeSongs
                else listOfNotNull(songsById[logSongId]) + activeSongs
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

        completionState?.let { state ->
            CompletionDialog(
                state = state,
                onRatingChange = viewModel.completionForm::setRating,
                onNotesChange = viewModel.completionForm::setNotes,
                onMasteryChange = viewModel.completionForm::setMastery,
                onNeedsMoreFrequentPracticeChange = viewModel.completionForm::setNeedsMoreFrequentPractice,
                onAchievedTempoChange = viewModel.completionForm::setAchievedTempoBpm,
                onStartRecording = viewModel::startRecording,
                onStopRecording = viewModel::stopRecording,
                onPlayRecording = viewModel::playRecording,
                onStopPlayback = viewModel::stopRecordingPlayback,
                onDeleteRecording = viewModel::deleteRecording,
                onConfirm = { viewModel.confirmCompletion() },
                onDismiss = { viewModel.dismissCompletion() },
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

        unscheduledLogState?.let { state ->
            UnscheduledLogDialog(
                state = state,
                onSelectSong = viewModel.unscheduledLogForm::selectSong,
                onDropdownExpandedChange = viewModel.unscheduledLogForm::setDropdownExpanded,
                onDurationChange = viewModel.unscheduledLogForm::setDuration,
                onRatingChange = viewModel.unscheduledLogForm::setRating,
                onMasteryChange = viewModel.unscheduledLogForm::setMastery,
                onNeedsMoreFrequentPracticeChange = viewModel.unscheduledLogForm::setNeedsMoreFrequentPractice,
                onNotesChange = viewModel.unscheduledLogForm::setNotes,
                onAchievedTempoChange = viewModel.unscheduledLogForm::setAchievedTempoBpm,
                onConfirm = { viewModel.confirmLogUnscheduled(date) },
                onDismiss = { viewModel.dismissLogUnscheduled() },
            )
        }

        PastOrTodayContent(
            date = date,
            today = today,
            tasks = tasks,
            logs = logs,
            songsById = songsById,
            performanceDatesBySong = performanceDatesBySong,
            sectionsBySong = sectionsBySong,
            onCompleteTask = { viewModel.requestCompletion(it) },
            onDeferTask = { viewModel.deferSession(it) },
            onSkipOptional = { viewModel.skipOptionalReview(it) },
            onAddNextRecommended = { viewModel.addNextRecommended() },
            onAddCustomSong = { showAddCustomSong = true },
            onLogUnscheduled = { viewModel.requestLogUnscheduled() },
            onEditLog = { viewModel.requestEditLog(it) },
            onRequestTimer = onRequestTimer,
            onStartPlayerMode = onStartPlayerMode,
            viewModel = viewModel,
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
    today: LocalDate,
    performanceDatesBySong: Map<String, LocalDate>,
    sectionsBySong: Map<String, List<Section>>,
) {
    if (forecast.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.CalendarToday,
            title = stringResource(R.string.today_forecast_empty),
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            item { SectionHeader(stringResource(R.string.today_section_forecast)) }
            itemsIndexed(
                items = forecast,
                // Indexed rather than content-keyed: a scheduleDoubleSessions song can produce
                // two drafts on the same date with identical songs, which would otherwise collide.
                key = { index, draft -> "$index-${draft.date}-${draft.songs.joinToString { it.songId }}" },
            ) { _, draft ->
                ForecastSessionRow(
                    draft = draft,
                    songsById = songsById,
                    sectionsBySong = sectionsBySong,
                    daysUntilRecital = daysUntilRecital(draft.songs.map { it.songId }, today, performanceDatesBySong),
                    modifier = Modifier.animateItem(),
                )
            }
            item { Spacer(modifier = Modifier.height(Spacing.xl)) }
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
    performanceDatesBySong: Map<String, LocalDate>,
    sectionsBySong: Map<String, List<Section>>,
    onCompleteTask: (ScheduledTask) -> Unit,
    onDeferTask: (String) -> Unit,
    onSkipOptional: (String) -> Unit,
    onAddNextRecommended: () -> Unit,
    onAddCustomSong: () -> Unit,
    onLogUnscheduled: () -> Unit,
    onEditLog: (PracticeLog) -> Unit,
    onRequestTimer: (taskId: String) -> Unit = {},
    onStartPlayerMode: (songIds: List<String>) -> Unit = {},
    viewModel: TodayViewModel,
) {
    val isToday = date == today
    // Score-explanation sheet state (M32, "why is this here today?") — id-based rather than
    // holding the ScheduledTask directly so rememberSaveable can persist it across rotation;
    // the task itself is re-looked-up from the live `tasks` list each recomposition.
    var explainTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    tasks.firstOrNull { it.id == explainTaskId }?.let { task ->
        ScoreExplanationSheet(
            task = task,
            songsById = songsById,
            viewModel = viewModel,
            onDismiss = { explainTaskId = null },
        )
    }

    // Due songs that didn't fit today's time/session budget (M34) — recomputed whenever the
    // materialized schedule for this day changes, since that's what overflow is defined against.
    val overflow by produceState<List<SongPriorityScore>>(emptyList(), date, tasks) {
        value = if (isToday) viewModel.overflowFor(date) else emptyList()
    }

    var showRunningShort by rememberSaveable { mutableStateOf(false) }
    if (showRunningShort) {
        val settings by viewModel.settingsSnapshot.collectAsStateWithLifecycle()
        RunningShortDialog(
            currentBudgetMinutes = settings.dailyTimeBudgetMinutes,
            onConfirm = { newBudget ->
                viewModel.runningShortToday(newBudget)
                showRunningShort = false
            },
            onDismiss = { showRunningShort = false },
        )
    }

    val scheduledTasks = tasks.filter { it.status == ScheduledTaskStatus.SCHEDULED }
    // M41 step 5 — required vs. optional-review are rendered as separate sections below;
    // hasContent and the player-mode song-id list (further down) still use the unsplit
    // scheduledTasks union, since neither cares about the required/optional distinction.
    val (requiredTasks, optionalTasks) = scheduledTasks.partition { !it.isOptionalReview }
    val inactiveTasks = tasks.filter {
        it.status in setOf(
            ScheduledTaskStatus.DEFERRED,
            ScheduledTaskStatus.MISSED,
            ScheduledTaskStatus.CANCELLED,
        )
    }
    val hasContent = scheduledTasks.isNotEmpty() || logs.isNotEmpty() || inactiveTasks.isNotEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {

        // Scheduled sessions (required)
        if (requiredTasks.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.today_section_scheduled)) }
            itemsIndexed(requiredTasks, key = { _, task -> task.id }) { index, task ->
                ScheduledTaskRow(
                    task = task,
                    songsById = songsById,
                    sectionsBySong = sectionsBySong,
                    isToday = isToday,
                    isNextUp = index == 0 && isToday,
                    daysUntilRecital = daysUntilRecital(task.songs.map { it.songId }, today, performanceDatesBySong),
                    onComplete = { onCompleteTask(task) },
                    onDefer = { onDeferTask(task.id) },
                    onSkip = { onSkipOptional(task.id) },
                    onStartTimer = { onRequestTimer(task.id) },
                    onExplain = { explainTaskId = task.id },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        // Optional reviews (M41 step 5) — split from the scheduled section above so the
        // required/optional distinction reads as a section boundary, not a per-row chip.
        if (optionalTasks.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.today_section_optional)) }
            items(optionalTasks, key = { it.id }) { task ->
                ScheduledTaskRow(
                    task = task,
                    songsById = songsById,
                    sectionsBySong = sectionsBySong,
                    isToday = isToday,
                    daysUntilRecital = daysUntilRecital(task.songs.map { it.songId }, today, performanceDatesBySong),
                    onComplete = { onCompleteTask(task) },
                    onDefer = { onDeferTask(task.id) },
                    onSkip = { onSkipOptional(task.id) },
                    onStartTimer = { onRequestTimer(task.id) },
                    onExplain = { explainTaskId = task.id },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        // Completed practice logs
        if (logs.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.today_section_completed)) }
            items(logs, key = { it.id }) { log ->
                LogRow(
                    log = log,
                    songsById = songsById,
                    onClick = { onEditLog(log) },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        // Deferred / missed / cancelled tasks
        if (inactiveTasks.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.today_section_other)) }
            items(inactiveTasks, key = { it.id }) { task ->
                InactiveTaskRow(
                    task = task,
                    songsById = songsById,
                    modifier = Modifier.animateItem(),
                )
            }
        }

        // Over-budget optional songs (M34) — due but didn't fit today's time/session budget.
        if (overflow.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.today_section_overflow)) }
            items(overflow, key = { it.songId }) { score ->
                OverflowSongRow(
                    score = score,
                    songsById = songsById,
                    onAddAnyway = { viewModel.addCustomActiveSong(score.songId) },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        if (!hasContent) {
            item {
                // EmptyState fills its modifier's bounds and centers within them, but a plain
                // fillMaxSize() is a no-op here — a LazyColumn item is measured with unbounded
                // height. fillParentMaxHeight() measures against the list's own viewport instead.
                EmptyState(
                    icon = Icons.Outlined.CalendarToday,
                    title = if (isToday) {
                        stringResource(R.string.today_empty_today)
                    } else {
                        stringResource(R.string.today_empty_past)
                    },
                    modifier = Modifier
                        .fillParentMaxHeight(0.6f)
                        .padding(vertical = Spacing.l),
                )
            }
        }

        item { Spacer(modifier = Modifier.height(Spacing.s)) }

        // Day actions
        if (isToday) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    // "Start today's practice" (M39 step 6b/6c) — player-mode entry point. Only
                    // shown when there's actually a queue to walk; onStartPlayerMode is also
                    // itself a no-op on an empty list (see TodayScreen's own wiring), so this is
                    // belt-and-suspenders against showing player mode with nothing queued.
                    //
                    // Passes each task's FIRST song id, not the task id itself (M39 step 6c fix):
                    // PlayerModeController re-resolves the current task for each queued song fresh
                    // immediately before staging it, since a task id is not stable across a
                    // player-mode run (a recalculation can re-mint one mid-walk). Filters out any
                    // task that somehow has no songs so a defensive gap here can't crash the walk.
                    if (scheduledTasks.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                onStartPlayerMode(scheduledTasks.mapNotNull { it.songs.firstOrNull()?.songId })
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.today_action_start_player_mode)) }
                    }
                    OutlinedButton(
                        onClick = onAddNextRecommended,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.today_action_add_next_recommended)) }
                    OutlinedButton(
                        onClick = onAddCustomSong,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.today_action_add_custom_song)) }
                    OutlinedButton(
                        onClick = onLogUnscheduled,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.today_action_log_unscheduled)) }
                    TextButton(
                        onClick = { showRunningShort = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.today_action_running_short)) }
                }
            }
        } else {
            // Past days: only the log action
            item {
                OutlinedButton(
                    onClick = onLogUnscheduled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal),
                ) { Text(stringResource(R.string.today_action_log_practice)) }
            }
        }

        item { Spacer(modifier = Modifier.height(Spacing.xl)) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Row composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ScheduledTaskRow(
    task: ScheduledTask,
    songsById: Map<String, Song>,
    sectionsBySong: Map<String, List<Section>> = emptyMap(),
    isToday: Boolean,
    isNextUp: Boolean = false,
    daysUntilRecital: Long? = null,
    onComplete: () -> Unit,
    onDefer: () -> Unit,
    onSkip: () -> Unit,
    onStartTimer: () -> Unit = {},
    onExplain: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val unknownSongLabel = stringResource(R.string.today_song_unknown)
    val taskSongs = task.songs.mapNotNull { s -> songsById[s.songId] }
    val songTitles = resolveTitles(task.songs.map { it.songId to it.sectionId }, songsById, sectionsBySong)
        .ifEmpty { listOf(unknownSongLabel) }
        .joinToString(", ")
    val aggregateLevel = taskSongs.aggregateMasteryLevel()
    val totalMinutes = task.songs.sumOf { it.allocatedMinutes }

    // Next-up practice task gets an elevated card; optional reviews are quiet.
    val emphasis = when {
        task.isOptionalReview -> GlissankiCardEmphasis.Quiet
        isNextUp -> GlissankiCardEmphasis.Elevated
        else -> GlissankiCardEmphasis.Standard
    }

    val cardModifier = modifier
        .fillMaxWidth()
        .padding(horizontal = Spacing.screenHorizontal)

    val cardContent: @Composable ColumnScope.() -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Spacing.m, end = Spacing.m, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (aggregateLevel != null) {
                        MasteryLevelDot(level = aggregateLevel)
                    }
                    Text(text = songTitles, style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatMinutes(totalMinutes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (daysUntilRecital != null) {
                        RecitalChip(daysUntil = daysUntilRecital)
                    }
                }
            }

            if (isToday && task.isOptionalReview) {
                TextButton(onClick = onSkip) { Text(stringResource(R.string.today_action_skip)) }
            }
        }

        // Action row (M41 step 4) — timer/complete are the prominent filled actions; defer is a
        // small icon alongside them. Optional reviews only ever get the header row's "Skip"
        // above, not this row (skipping IS their whole action).
        if (isToday && !task.isOptionalReview) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.m, end = Spacing.m, bottom = Spacing.m),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDefer) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.today_action_defer_description),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onStartTimer,
                    modifier = Modifier.weight(1f),
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(modifier = Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.today_action_timer))
                }
                Button(
                    onClick = onComplete,
                    modifier = Modifier.weight(1f),
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(modifier = Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.today_action_complete))
                }
            }
        }
    }

    if (isToday) {
        GlissankiCard(onClick = onExplain, emphasis = emphasis, modifier = cardModifier, content = cardContent)
    } else {
        GlissankiCard(emphasis = emphasis, modifier = cardModifier, content = cardContent)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Over-budget optional row (M34)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A due song that didn't fit today's time/session budget. Quiet styling distinguishes it from
 * the budgeted [ScheduledTaskRow] list above; tapping schedules it anyway via
 * [TodayViewModel.addCustomActiveSong], the same manual-add path used by "Add custom song".
 */
@Composable
private fun OverflowSongRow(
    score: SongPriorityScore,
    songsById: Map<String, Song>,
    onAddAnyway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = songsById[score.songId]?.title ?: stringResource(R.string.today_song_unknown)
    GlissankiCard(
        onClick = onAddAnyway,
        emphasis = GlissankiCardEmphasis.Quiet,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.today_overflow_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// "Running short today" dialog (M34)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Lets the user shrink today's practice budget on the spot. Defaults the stepper to the current
 * budget so a confirm with no adjustment is a no-op; [onConfirm] receives the chosen value.
 */
@Composable
private fun RunningShortDialog(
    currentBudgetMinutes: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by rememberSaveable(currentBudgetMinutes) { mutableStateOf(currentBudgetMinutes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.today_action_running_short)) },
        text = {
            StepperRow(
                label = stringResource(R.string.settings_daily_time_budget_label),
                value = value,
                unit = stringResource(R.string.settings_unit_minutes),
                min = Settings.MIN_DAILY_TIME_BUDGET_MINUTES,
                max = Settings.MAX_DAILY_TIME_BUDGET_MINUTES,
                step = Settings.DAILY_TIME_BUDGET_STEP_MINUTES,
                onDecrement = { value = (value - Settings.DAILY_TIME_BUDGET_STEP_MINUTES).coerceAtLeast(Settings.MIN_DAILY_TIME_BUDGET_MINUTES) },
                onIncrement = { value = (value + Settings.DAILY_TIME_BUDGET_STEP_MINUTES).coerceAtMost(Settings.MAX_DAILY_TIME_BUDGET_MINUTES) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text(stringResource(R.string.today_running_short_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.today_action_cancel)) }
        },
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Score explanation sheet ("Why is this here today?", M32)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Bottom sheet surfacing [TodayViewModel.explainScores]' priority-score decomposition for every
 * song in [task] in plain language — the same [com.glissanki.domain.scheduler.SongPriorityScore]
 * fields already shown (in raw/abbreviated form) to Developer Mode's priority-score inspector.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScoreExplanationSheet(
    task: ScheduledTask,
    songsById: Map<String, Song>,
    viewModel: TodayViewModel,
    onDismiss: () -> Unit,
) {
    val scores by produceState<Map<String, SongPriorityScore>>(emptyMap(), task.id) {
        value = viewModel.explainScores(task.songs.map { it.songId })
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Text(stringResource(R.string.today_explain_sheet_title), style = MaterialTheme.typography.titleLarge)
            task.songs.forEach { slot ->
                val title = songsById[slot.songId]?.title ?: stringResource(R.string.today_song_unknown)
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    val score = scores[slot.songId]
                    if (score == null) {
                        Text(
                            stringResource(R.string.today_explain_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        ScoreExplanationBody(score)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreExplanationBody(score: SongPriorityScore) {
    val lineStyle = MaterialTheme.typography.bodyMedium
    val lineColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lines = buildList {
        add(stringResource(R.string.today_explain_days_since, score.daysSincePractice, score.targetInterval))
        if (score.difficultyModifier != 1.0) {
            add(stringResource(R.string.today_explain_difficulty, score.difficultyModifier))
        }
        if (score.needsMorePracticeModifier != 1.0) {
            add(stringResource(R.string.today_explain_needs_more, score.needsMorePracticeModifier))
        }
        if (score.ratingModifier != 1.0) {
            add(
                stringResource(
                    R.string.today_explain_rating,
                    score.rating.label(),
                    score.ratingModifier,
                )
            )
        }
        if (score.missedDueCount > 0) {
            add(stringResource(R.string.today_explain_missed, score.missedDueCount, score.missedModifier))
        }
        if (score.fuzzModifier != 1.0) {
            add(stringResource(R.string.today_explain_fuzz, score.fuzzModifier))
        }
        add(stringResource(R.string.today_explain_final_score, score.score))
        add(
            if (score.isDue) stringResource(R.string.today_explain_status_due)
            else stringResource(R.string.today_explain_status_optional)
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        lines.forEach { line -> Text(line, style = lineStyle, color = lineColor) }
    }
}

@Composable
private fun LogRow(
    log: PracticeLog,
    songsById: Map<String, Song>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = log.songId?.let { songsById[it] }
    val title = song?.title ?: if (log.songId == null) {
        stringResource(R.string.today_log_time_only)
    } else {
        stringResource(R.string.today_song_unknown)
    }

    GlissankiCard(
        onClick = onClick,
        emphasis = GlissankiCardEmphasis.Standard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (song != null) {
                    MasteryLevelDot(level = song.masteryLevel)
                }
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatMinutes(log.durationMinutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RatingChip(rating = log.rating)
                if (!log.wasScheduled) {
                    StatusChip(text = stringResource(R.string.today_status_unscheduled), tone = StatusChipTone.Neutral)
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
}

@Composable
private fun InactiveTaskRow(
    task: ScheduledTask,
    songsById: Map<String, Song>,
    modifier: Modifier = Modifier,
) {
    val unknownSongLabel = stringResource(R.string.today_song_unknown)
    val taskSongs = task.songs.mapNotNull { s -> songsById[s.songId] }
    val songTitles = taskSongs
        .map { it.title }
        .ifEmpty { listOf(unknownSongLabel) }
        .joinToString(", ")
    val aggregateLevel = taskSongs.aggregateMasteryLevel()
    val statusLabel = when (task.status) {
        ScheduledTaskStatus.DEFERRED -> stringResource(R.string.today_status_deferred)
        ScheduledTaskStatus.MISSED -> stringResource(R.string.today_status_missed)
        ScheduledTaskStatus.CANCELLED -> stringResource(R.string.today_status_cancelled)
        else -> ""
    }

    GlissankiCard(
        emphasis = GlissankiCardEmphasis.Quiet,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (aggregateLevel != null) {
                    MasteryLevelDot(level = aggregateLevel)
                }
                Text(
                    text = songTitles,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (statusLabel.isNotEmpty()) {
                StatusChip(text = statusLabel, tone = StatusChipTone.Muted)
            }
        }
    }
}

@Composable
private fun ForecastSessionRow(
    draft: ScheduledSessionDraft,
    songsById: Map<String, Song>,
    sectionsBySong: Map<String, List<Section>> = emptyMap(),
    daysUntilRecital: Long? = null,
    modifier: Modifier = Modifier,
) {
    val unknownSongLabel = stringResource(R.string.today_song_unknown)
    val draftSongs = draft.songs.mapNotNull { s -> songsById[s.songId] }
    val titles = resolveTitles(draft.songs.map { it.songId to it.sectionId }, songsById, sectionsBySong)
        .ifEmpty { listOf(unknownSongLabel) }
        .joinToString(", ")
    val aggregateLevel = draftSongs.aggregateMasteryLevel()

    GlissankiCard(
        emphasis = GlissankiCardEmphasis.Standard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (aggregateLevel != null) {
                    MasteryLevelDot(level = aggregateLevel)
                }
                Text(text = titles, style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatMinutes(draft.durationMinutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.isOptionalReview) {
                    StatusChip(text = stringResource(R.string.today_status_optional_review), tone = StatusChipTone.Muted)
                }
                if (daysUntilRecital != null) {
                    RecitalChip(daysUntil = daysUntilRecital)
                }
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
        title = { Text(stringResource(R.string.today_dialog_add_custom_song_title)) },
        text = {
            if (songs.isEmpty()) {
                Text(
                    text = stringResource(R.string.today_dialog_no_active_songs),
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
                                .clickable(role = Role.Button) { onSelect(song.id) }
                                .padding(vertical = Spacing.m),
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.today_action_cancel)) }
        },
    )
}
