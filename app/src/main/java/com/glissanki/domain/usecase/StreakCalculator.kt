package com.glissanki.domain.usecase

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Pure streak calculator — no repositories, no wall-clock.
 *
 * A streak is defined as consecutive *scheduled practice days* (per [practiceDays])
 * with at least one logged session. Non-practice weekdays and vacation days are skipped —
 * they neither break nor extend the streak. If [today] is a practice day that has not yet
 * been practiced, it is also skipped (the streak is not broken until midnight passes).
 *
 * This is intentionally a pure object with no dependencies so it can be unit-tested on the
 * JVM without any Android context, mirroring the [com.glissanki.domain.scheduler.BasicPracticeScheduler]
 * pattern.
 */
object StreakCalculator {

    private const val MAX_ITERATIONS = 730 // ~2 years cap; prevents infinite loops

    /**
     * Returns the current streak length.
     *
     * @param practicedDates the distinct [com.glissanki.domain.model.PracticeLog.practiceDate]
     *   values from all practice logs.
     * @param practiceDays weekdays on which the user is configured to practice.
     * @param today the current date (injected by callers so tests can control it).
     * @param vacationEnabled whether vacation mode is active.
     * @param vacationStart inclusive start of the vacation range, or null when not set.
     * @param vacationEnd inclusive end of the vacation range, or null when not set.
     */
    /**
     * Returns the longest streak ever recorded.
     *
     * Uses the same practice-day and vacation-skip rules as [currentStreak]. Walks backward
     * from [today] over the same [MAX_ITERATIONS] window, tracking the longest consecutive
     * run of scheduled practice days that were practiced. If [today] is a practice day that
     * has not yet been practiced it is skipped without resetting the running counter —
     * consistent with [currentStreak].
     */
    fun longestStreak(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
    ): Int {
        var current = 0
        var longest = 0
        var date = today
        var iterations = 0

        while (iterations < MAX_ITERATIONS) {
            iterations++

            if (vacationEnabled
                && vacationStart != null
                && vacationEnd != null
                && !date.isBefore(vacationStart)
                && !date.isAfter(vacationEnd)
            ) {
                date = date.minusDays(1)
                continue
            }

            if (date.dayOfWeek !in practiceDays) {
                date = date.minusDays(1)
                continue
            }

            when {
                date in practicedDates -> {
                    current++
                    if (current > longest) longest = current
                }
                date == today -> { /* today not yet practiced — skip without resetting */ }
                else -> current = 0  // past practice day with no log — reset running counter
            }

            date = date.minusDays(1)
        }

        return longest
    }

    fun currentStreak(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
    ): Int {
        var streak = 0
        var date = today
        var iterations = 0

        while (iterations < MAX_ITERATIONS) {
            iterations++

            // Skip vacation days — they count neither for nor against the streak.
            if (vacationEnabled
                && vacationStart != null
                && vacationEnd != null
                && !date.isBefore(vacationStart)
                && !date.isAfter(vacationEnd)
            ) {
                date = date.minusDays(1)
                continue
            }

            // Skip non-practice weekdays — same rule.
            if (date.dayOfWeek !in practiceDays) {
                date = date.minusDays(1)
                continue
            }

            // This is a scheduled practice day.
            when {
                date in practicedDates -> streak++
                date == today -> { /* today not yet practiced — skip without breaking */ }
                else -> break  // past practice day with no log → streak ends
            }

            date = date.minusDays(1)
        }

        return streak
    }
}
