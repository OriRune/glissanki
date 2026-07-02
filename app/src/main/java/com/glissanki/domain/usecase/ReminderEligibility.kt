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
 * Returns true if [date] falls within the settings vacation window.
 *
 * Matches the private `isVacationDay` rule in `BasicPracticeScheduler`:
 * start and end are inclusive; malformed or null dates → false. A reversed window
 * (start after end) is normalized to its inclusive span rather than failing open to
 * "never on vacation" (report §2.1 item 5).
 */
fun isVacationDay(date: LocalDate, settings: Settings): Boolean {
    if (!settings.vacationModeEnabled) return false
    val start = settings.vacationStartDate
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return false
    val end = settings.vacationEndDate
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return false
    val from = minOf(start, end)
    val to = maxOf(start, end)
    return !date.isBefore(from) && !date.isAfter(to)
}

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
