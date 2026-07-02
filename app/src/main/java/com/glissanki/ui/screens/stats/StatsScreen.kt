package com.glissanki.ui.screens.stats

import androidx.compose.animation.Crossfade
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.glissanki.ui.components.GlissankiCard
import com.glissanki.ui.components.GlissankiCardEmphasis
import com.glissanki.ui.components.LoadingState
import com.glissanki.ui.theme.Spacing
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import androidx.compose.ui.text.TextStyle
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.glissanki.domain.usecase.InstrumentTotal
import com.glissanki.domain.usecase.MasterySparkline
import com.glissanki.domain.usecase.SongTotal
import com.glissanki.domain.usecase.WeeklyBucket
import com.glissanki.ui.components.EmptyState
import com.glissanki.ui.components.SectionHeader
import com.glissanki.ui.util.formatMinutes
import java.time.format.DateTimeFormatter

private val weekLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

// ─────────────────────────────────────────────────────────────────────────────
// Root screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Stats screen — shows practice metrics and charts.
 *
 * Displays:
 * - Summary metrics: total time, sessions, current/longest streak, active/retired song counts.
 * - Practice time and session-count bar charts (last 12 weeks, weekly buckets).
 * - Practice time by song (horizontal bar list) and by instrument (bar chart).
 * - Mastery-level sparkline per song (line chart).
 * - Retired repertoire section.
 *
 * All data re-computes reactively whenever logs, songs, or settings change.
 * An empty-state message is shown until the first practice log exists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel = viewModel(factory = StatsViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Stats") }) },
    ) { innerPadding ->
        // Phase B + F — tri-state with Crossfade transition
        Crossfade(
            targetState = when {
                uiState.isLoading -> "loading"
                !uiState.hasLogs  -> "empty"
                else              -> "content"
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "stats_state",
        ) { state ->
            when (state) {
                "loading" -> LoadingState()
                "empty"   -> EmptyState(
                    icon = Icons.Outlined.BarChart,
                    title = "No practice data yet",
                    body = "Complete your first practice session and your stats will appear here.",
                )
                else      -> StatsContent(uiState = uiState)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Content
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun StatsContent(uiState: StatsUiState) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // ── Summary ──────────────────────────────────────────────────────────
        item(key = "section_summary") { SectionHeader("Summary") }
        item(key = "summary") {
            GlissankiCard(
                emphasis = GlissankiCardEmphasis.Standard,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal),
            ) {
                SummarySection(uiState = uiState)
            }
        }

        // ── Practice time over time ──────────────────────────────────────────
        if (uiState.weekly.isNotEmpty()) {
            item(key = "section_time") {
                SectionHeader("Practice time — last 12 weeks")
                HorizontalDivider()
            }
            item(key = "chart_time") {
                WeeklyChart(
                    buckets = uiState.weekly,
                    values = { it.totalMinutes },
                    yLabel = { formatMinutes(it.toInt()) },
                )
            }

            // ── Sessions over time ──────────────────────────────────────────
            item(key = "section_sessions") {
                SectionHeader("Sessions — last 12 weeks")
                HorizontalDivider()
            }
            item(key = "chart_sessions") {
                WeeklyChart(
                    buckets = uiState.weekly,
                    values = { it.sessionCount },
                    yLabel = { "${it.toInt()}" },
                )
            }
        }

        // ── Practice time by song ────────────────────────────────────────────
        if (uiState.bySong.isNotEmpty()) {
            item(key = "section_by_song") { SectionHeader("Practice time by song") }
            item(key = "chart_by_song") { BySongBars(songs = uiState.bySong) }
        }

        // ── Practice time by instrument ──────────────────────────────────────
        if (uiState.byInstrument.isNotEmpty()) {
            item(key = "section_by_instrument") { SectionHeader("Practice time by instrument") }
            item(key = "chart_by_instrument") { ByInstrumentChart(instruments = uiState.byInstrument) }
        }

        // ── Mastery over time per song ───────────────────────────────────────
        if (uiState.mastery.isNotEmpty()) {
            item(key = "section_mastery") {
                SectionHeader("Mastery over time")
                HorizontalDivider()
            }
            items(items = uiState.mastery, key = { "mastery_${it.songId}" }) { sparkline ->
                MasterySparklineRow(sparkline = sparkline)
                HorizontalDivider()
            }
        }

        // ── Retired repertoire ───────────────────────────────────────────────
        if (uiState.retiredSongs.isNotEmpty()) {
            item(key = "section_retired") { SectionHeader("Retired repertoire") }
            val retiredById = uiState.bySong.associateBy { it.songId }
            items(
                items = uiState.retiredSongs.sortedBy { it.title },
                key = { "retired_${it.id}" },
            ) { song ->
                val totals = retiredById[song.id]
                RetiredSongRow(
                    title = song.title,
                    totalMinutes = totals?.totalMinutes ?: 0,
                    sessionCount = totals?.sessionCount ?: 0,
                )
                HorizontalDivider()
            }
        }

        item { Spacer(modifier = Modifier.height(Spacing.xl)) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Summary section
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SummarySection(uiState: StatsUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs + Spacing.xs),
    ) {
        MetricRow(label = "Total practice time", value = formatMinutes(uiState.totalMinutes))
        MetricRow(label = "Total sessions", value = "${uiState.totalSessions}")
        MetricRow(label = "Current streak", value = "${uiState.currentStreak} day${if (uiState.currentStreak != 1) "s" else ""}")
        MetricRow(label = "Longest streak", value = "${uiState.longestStreak} day${if (uiState.longestStreak != 1) "s" else ""}")
        MetricRow(label = "Active songs", value = "${uiState.activeCount}")
        MetricRow(label = "Retired songs", value = "${uiState.retiredCount}")
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Weekly bar chart (time or session count)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Vico column chart for a 12-week time series.
 *
 * @param values Extracts the numeric value to plot from each [WeeklyBucket].
 * @param yLabel Formats a y-axis label; receives the raw float value.
 */
@Composable
private fun WeeklyChart(
    buckets: List<WeeklyBucket>,
    values: (WeeklyBucket) -> Int,
    yLabel: (Float) -> String,
) {
    val modelProducer = remember { CartesianChartModelProducer() }
    val yValues = remember(buckets, values) { buckets.map { values(it) } }

    LaunchedEffect(yValues) {
        modelProducer.runTransaction {
            columnModel { series(y = yValues) }
        }
    }

    val bottomFormatter = CartesianValueFormatter { _, x, _ ->
        buckets.getOrNull(x.toInt())?.weekStart?.format(weekLabelFormatter) ?: ""
    }
    val startFormatter = CartesianValueFormatter { _, y, _ -> yLabel(y.toFloat()) }
    val axisLabel = rememberTextComponent(style = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant))

    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberColumnCartesianLayer(),
            startAxis = VerticalAxis.rememberStart(
                label = axisLabel,
                valueFormatter = startFormatter,
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                label = axisLabel,
                valueFormatter = bottomFormatter,
            ),
        ),
        modelProducer = modelProducer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Practice time by song (horizontal bar list)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Proportional bar list for practice time by song. Uses Compose rather than Vico
 * because song titles are long text that would be unreadable on a Vico x-axis.
 */
@Composable
private fun BySongBars(songs: List<SongTotal>) {
    val maxMinutes = songs.maxOf { it.totalMinutes }.coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.rowVertical),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        songs.forEach { song ->
            SongBarRow(
                title = song.title,
                totalMinutes = song.totalMinutes,
                progress = song.totalMinutes.toFloat() / maxMinutes,
            )
        }
    }
    Spacer(Modifier.height(Spacing.s))
}

@Composable
private fun SongBarRow(title: String, totalMinutes: Int, progress: Float) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatMinutes(totalMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Practice time by instrument (Vico column chart)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ByInstrumentChart(instruments: List<InstrumentTotal>) {
    val modelProducer = remember { CartesianChartModelProducer() }
    val minutes = remember(instruments) { instruments.map { it.totalMinutes } }

    LaunchedEffect(minutes) {
        modelProducer.runTransaction {
            columnModel { series(y = minutes) }
        }
    }

    val bottomFormatter = CartesianValueFormatter { _, x, _ ->
        instruments.getOrNull(x.toInt())?.instrument ?: ""
    }
    val startFormatter = CartesianValueFormatter { _, y, _ -> formatMinutes(y.toInt()) }
    val axisLabel = rememberTextComponent(style = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant))

    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberColumnCartesianLayer(),
            startAxis = VerticalAxis.rememberStart(
                label = axisLabel,
                valueFormatter = startFormatter,
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                label = axisLabel,
                valueFormatter = bottomFormatter,
            ),
        ),
        modelProducer = modelProducer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Mastery sparkline per song (Vico line chart)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun MasterySparklineRow(sparkline: MasterySparkline) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = sparkline.title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        MasterySparklineChart(
            points = sparkline.points,
            modifier = Modifier
                .weight(1f)
                .height(Spacing.xl + Spacing.xxl),
        )
    }
}

@Composable
private fun MasterySparklineChart(
    points: List<Int>,
    modifier: Modifier = Modifier,
) {
    val modelProducer = remember { CartesianChartModelProducer() }

    LaunchedEffect(points) {
        modelProducer.runTransaction {
            lineModel { series(y = points) }
        }
    }

    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(),
        ),
        modelProducer = modelProducer,
        modifier = modifier,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Retired song row
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RetiredSongRow(title: String, totalMinutes: Int, sessionCount: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.m - Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatMinutes(totalMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$sessionCount session${if (sessionCount != 1) "s" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
