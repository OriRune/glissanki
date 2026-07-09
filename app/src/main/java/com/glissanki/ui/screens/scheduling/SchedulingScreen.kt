package com.glissanki.ui.screens.scheduling

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glissanki.R
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.ForecastDay
import com.glissanki.domain.scheduler.PerformanceRamp
import com.glissanki.domain.scheduler.ScheduledSessionDraft
import com.glissanki.domain.scheduler.SessionSongAllocation
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.components.RecitalChip
import com.glissanki.ui.theme.Spacing
import com.glissanki.ui.util.formatMinutes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// ─────────────────────────────────────────────────────────────────────────────
// File-level helpers (private)
// ─────────────────────────────────────────────────────────────────────────────

private val dayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d")
private val weekHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

/**
 * Resolves [allocations] to one display string per song (M37b: a section-split slot has multiple
 * allocations sharing a songId, one per named section — these collapse into a single
 * "Title (Section A, Section B)" entry rather than repeating the song title). A song with no
 * resolvable title is silently dropped, matching the pre-M37b behavior of just skipping it.
 */
private fun allocationTitles(
    allocations: List<SessionSongAllocation>,
    songsById: Map<String, Song>,
    sectionsBySong: Map<String, List<Section>>,
): List<String> = allocations
    .groupBy { it.songId }
    .mapNotNull { (songId, allocsForSong) ->
        val title = songsById[songId]?.title ?: return@mapNotNull null
        val sectionNames = allocsForSong.mapNotNull { alloc ->
            alloc.sectionId?.let { id -> sectionsBySong[songId]?.firstOrNull { it.id == id }?.name }
        }
        if (sectionNames.isEmpty()) title else "$title (${sectionNames.joinToString(", ")})"
    }

// ─────────────────────────────────────────────────────────────────────────────
// Root screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Scheduling screen — 4-week dynamic practice forecast.
 *
 * Shows 28 days of simulated sessions grouped by week. Sessions are derived from
 * [SchedulingViewModel.forecast], which re-computes whenever songs, logs, or settings change.
 * A loading indicator is shown until the first forecast arrives (forecast == null).
 *
 * Each day row shows:
 * - Vacation days: "Vacation" (no sessions rendered).
 * - Non-practice weekdays: "Rest day".
 * - Practice days: one row per forecasted session with song titles and duration.
 * - Optional-review sessions are labelled "Review".
 * - Grouped sessions (two songs, one slot) have titles joined with " + ".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulingScreen(
    viewModel: SchedulingViewModel = viewModel(factory = SchedulingViewModel.Factory),
) {
    val forecast by viewModel.forecast.collectAsStateWithLifecycle()
    val songsById by viewModel.songsById.collectAsStateWithLifecycle()
    val performanceDatesBySong by viewModel.performanceDatesBySong.collectAsStateWithLifecycle()
    val sectionsBySong by viewModel.sectionsBySong.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.scheduling_title)) }) },
    ) { innerPadding ->
        // Phase B — null = loading (true tri-state; no false-empty flash)
        // Phase F — Crossfade between loading and content
        Crossfade(
            targetState = forecast != null,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "scheduling_content",
        ) { hasData ->
            if (!hasData) {
                LoadingState()
            } else {
                val days = forecast!!
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    val weeks = days.chunked(7)
                    weeks.forEach { week ->
                        item(key = "week_${week.first().date}") {
                            WeekHeader(startDate = week.first().date)
                        }
                        items(items = week, key = { it.date.toString() }) { day ->
                            ForecastDayRow(
                                day = day,
                                songsById = songsById,
                                today = viewModel.today,
                                performanceDatesBySong = performanceDatesBySong,
                                sectionsBySong = sectionsBySong,
                            )
                            HorizontalDivider()
                        }
                    }
                    item { Spacer(modifier = Modifier.height(Spacing.xl)) }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Week header
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun WeekHeader(startDate: LocalDate) {
    Text(
        text = stringResource(R.string.scheduling_week_of, startDate.format(weekHeaderFormatter)),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs + Spacing.xs),
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Day row
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ForecastDayRow(
    day: ForecastDay,
    songsById: Map<String, Song>,
    today: LocalDate,
    performanceDatesBySong: Map<String, LocalDate>,
    sectionsBySong: Map<String, List<Section>>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.m - Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        val formattedDay = day.date.format(dayFormatter)
        val dayLabel = if (day.date == today) {
            stringResource(R.string.scheduling_day_today_format, formattedDay)
        } else {
            formattedDay
        }
        Text(
            text = dayLabel,
            style = MaterialTheme.typography.labelLarge,
            color = if (day.date == today)
                MaterialTheme.colorScheme.primary
            else
                MaterialTheme.colorScheme.onSurface,
        )

        when {
            // Vacation days are labelled regardless of isPracticeDay — a vacation day that falls
            // on a practice weekday has isPracticeDay=true, isVacationDay=true, sessions=[].
            day.isVacationDay -> Text(
                text = stringResource(R.string.scheduling_vacation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            !day.isPracticeDay -> Text(
                text = stringResource(R.string.scheduling_rest_day),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            day.sessions.isEmpty() -> Text(
                text = stringResource(R.string.scheduling_no_sessions_forecast),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> day.sessions.forEach { draft ->
                ForecastSessionRow(
                    draft = draft,
                    songsById = songsById,
                    today = today,
                    performanceDatesBySong = performanceDatesBySong,
                    sectionsBySong = sectionsBySong,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Session row
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ForecastSessionRow(
    draft: ScheduledSessionDraft,
    songsById: Map<String, Song>,
    today: LocalDate,
    performanceDatesBySong: Map<String, LocalDate>,
    sectionsBySong: Map<String, List<Section>>,
) {
    val titles = allocationTitles(draft.songs, songsById, sectionsBySong)
        .joinToString(stringResource(R.string.scheduling_song_separator))
        .ifBlank { stringResource(R.string.scheduling_unknown_song) }

    // Nearest in-window recital across this row's songs (a grouped row can hold two songs).
    val daysUntilRecital = draft.songs
        .mapNotNull { s -> performanceDatesBySong[s.songId] }
        .map { date -> ChronoUnit.DAYS.between(today, date) }
        .filter { it in 0..PerformanceRamp.RAMP_WINDOW_DAYS }
        .minOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.s, top = Spacing.xs, bottom = Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(text = titles, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                text = formatMinutes(draft.durationMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (draft.isOptionalReview) {
                Text(
                    text = stringResource(R.string.scheduling_review_tag),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (daysUntilRecital != null) {
                RecitalChip(daysUntil = daysUntilRecital)
            }
        }
    }
}
