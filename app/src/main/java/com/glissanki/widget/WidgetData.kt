package com.glissanki.widget

import com.glissanki.di.AppContainer
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.usecase.StreakCalculator
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** Cap on how many song titles the widget's small surface lists before collapsing into an overflow line. */
internal const val WIDGET_MAX_QUEUE_ITEMS = 5

/**
 * Display-ready snapshot [GlissankiWidgetContent] renders (M39, Step 5b).
 *
 * [queueSummary] is already display-shaped (title lines plus, if truncated, a trailing
 * "+N more" line) — the composable just renders each entry as-is, no business logic.
 */
data class WidgetData(
    val queueSummary: List<String>,
    val streak: Int,
)

/**
 * One-shot (non-Flow) read of everything the widget needs, assembled from existing
 * repository/use-case calls exactly the way [com.glissanki.ui.screens.today.TodayViewModel] and
 * [com.glissanki.ui.screens.stats.StatsViewModel] already do — this function reimplements none
 * of that logic itself.
 *
 * Glance calls [androidx.glance.appwidget.GlanceAppWidget.provideGlance] once per update rather
 * than keeping a live subscription, so every read here is a suspend one-shot call
 * ([com.glissanki.data.repository.ScheduleRepository.getTasksForDate],
 * [com.glissanki.data.repository.PracticeLogRepository.getAllLogs], `settings.first()`) —
 * never a `Flow` collector.
 */
suspend fun loadWidgetData(container: AppContainer): WidgetData {
    val today = LocalDate.now()

    val pendingSongTitles = container.scheduleRepository.getTasksForDate(today)
        .filter { it.status == ScheduledTaskStatus.SCHEDULED }
        .flatMap { task -> task.songs.map { it.songId } }
        .distinct()
        .mapNotNull { songId -> container.songRepository.getSong(songId)?.title }

    val settings = container.settingsRepository.settings.first()
    val practicedDates = container.practiceLogRepository.getAllLogs()
        .map { it.practiceDate }
        .toSet()

    // Deliberately does NOT call SettingsRepository.grantRestTokenIfEligible: that call is a
    // WRITE (it can persist a newly-forgiven gap date) and belongs to a live screen's
    // user-facing flow (TodayViewModel.streak / StatsViewModel.uiState), not a background
    // widget refresh that Glance may invoke at any time. The widget only ever displays
    // forgiveness a foreground screen has already granted — it never grants new forgiveness
    // itself.
    val streak = StreakCalculator.currentStreak(
        practicedDates = practicedDates,
        practiceDays = settings.practiceDays,
        today = today,
        vacationEnabled = settings.vacationModeEnabled,
        vacationStart = settings.vacationStartDate,
        vacationEnd = settings.vacationEndDate,
        forgivenGapDates = settings.restTokenForgivenDates,
    )

    return WidgetData(
        queueSummary = buildQueueSummary(pendingSongTitles),
        streak = streak,
    )
}

/**
 * Pure, testable shaping of [allTitles] into the widget's queue display: the first [maxItems]
 * titles verbatim, plus a trailing "+N more" line when there are more than that. Returns
 * [allTitles] unchanged when it already fits.
 */
internal fun buildQueueSummary(
    allTitles: List<String>,
    maxItems: Int = WIDGET_MAX_QUEUE_ITEMS,
): List<String> {
    if (allTitles.size <= maxItems) return allTitles
    val overflow = allTitles.size - maxItems
    return allTitles.take(maxItems) + "+$overflow more"
}
