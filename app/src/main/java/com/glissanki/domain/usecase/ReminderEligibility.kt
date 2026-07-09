package com.glissanki.domain.usecase

import com.glissanki.domain.model.Settings
import java.time.LocalDate

/**
 * Determines whether a practice reminder should fire on [date].
 *
 * The rule matches the app's practice-day / vacation logic used by [StreakCalculator]
 * and [BasicPracticeScheduler]:
 * - The date's weekday must be in [Settings.practiceDays].
 * - The date must not fall within the vacation window (inclusive both ends) when
 *   [Settings.vacationModeEnabled] is true.
 *
 * Extracted as top-level functions so they are JVM-testable without Android runtime.
 */

/**
 * Returns true if [date] falls within an inclusive vacation window.
 *
 * The single canonical implementation (M30, report §6 — previously duplicated verbatim in
 * `BasicPracticeScheduler` and inlined a third time in `StreakCalculator.classifyDay`). Null
 * [vacationStart]/[vacationEnd] or [vacationEnabled] = false → false. A reversed window (start
 * after end) is normalized to its inclusive span rather than failing open to "never on vacation"
 * (report §2.1 item 5).
 */
fun isVacationDay(
    date: LocalDate,
    vacationEnabled: Boolean,
    vacationStart: LocalDate?,
    vacationEnd: LocalDate?,
): Boolean {
    if (!vacationEnabled) return false
    if (vacationStart == null || vacationEnd == null) return false
    val from = minOf(vacationStart, vacationEnd)
    val to = maxOf(vacationStart, vacationEnd)
    return !date.isBefore(from) && !date.isAfter(to)
}

/** Convenience overload for callers that already have a full [Settings] snapshot. */
fun isVacationDay(date: LocalDate, settings: Settings): Boolean =
    isVacationDay(date, settings.vacationModeEnabled, settings.vacationStartDate, settings.vacationEndDate)

/**
 * Returns true if a daily reminder should be posted on [date] given [settings].
 *
 * False when notifications are disabled, when [date] is not a scheduled practice weekday,
 * or when [date] falls inside a vacation window.
 */
fun shouldRemind(date: LocalDate, settings: Settings): Boolean {
    if (!settings.notificationsEnabled) return false
    if (date.dayOfWeek !in settings.practiceDays) return false
    if (isVacationDay(date, settings)) return false
    return true
}
