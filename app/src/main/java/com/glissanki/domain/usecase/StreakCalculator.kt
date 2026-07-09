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

    /**
     * Outcome of classifying a single calendar day while walking backward for a streak.
     *
     * Visibility is `internal` (not `private`) so [RestTokenLogic.findGapNeedingForgiveness] can
     * share [classifyDay] instead of duplicating this classification a third time (M39 step 2
     * redesign) — see that function's kdoc.
     */
    internal enum class DayResult { COUNTED, GAP, SKIP }

    /**
     * Classifies [date] for streak purposes, shared by [currentStreak] and [longestStreak]
     * (the two functions previously duplicated this ~90% verbatim) and, since the M39 step 2
     * redesign, also by [RestTokenLogic.findGapNeedingForgiveness].
     *
     * - Vacation day: [DayResult.COUNTED] if it was practiced — practicing through vacation now
     *   credits the streak (report §2.1 item 6: previously the vacation check ran before the
     *   practiced-date check, so a vacation-day session was skipped and never inspected).
     *   Otherwise [DayResult.SKIP] — a vacation day with no practice remains neutral.
     * - Non-practice weekday: [DayResult.SKIP] — neutral either way.
     * - Scheduled practice day: [DayResult.COUNTED] if practiced; [DayResult.SKIP] if it's
     *   [today] and not yet practiced (the streak isn't broken until midnight passes);
     *   otherwise [DayResult.GAP] — a missed scheduled day.
     */
    internal fun classifyDay(
        date: LocalDate,
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
    ): DayResult {
        // Shared with BasicPracticeScheduler/ReminderEligibility (M30, report §6) — was inlined here too.
        val onVacation = isVacationDay(date, vacationEnabled, vacationStart, vacationEnd)

        if (onVacation) {
            return if (date in practicedDates) DayResult.COUNTED else DayResult.SKIP
        }
        if (date.dayOfWeek !in practiceDays) return DayResult.SKIP
        return when {
            date in practicedDates -> DayResult.COUNTED
            date == today -> DayResult.SKIP
            else -> DayResult.GAP
        }
    }

    /**
     * Returns the current streak length.
     *
     * Walks backward from [today] until the earliest date in [practicedDates] (previously
     * capped at 730 iterations, which under-walked sparse schedules — report §2.1 item 6);
     * an empty [practicedDates] returns 0 immediately.
     *
     * @param practicedDates the distinct [com.glissanki.domain.model.PracticeLog.practiceDate]
     *   values from all practice logs.
     * @param practiceDays weekdays on which the user is configured to practice.
     * @param today the current date (injected by callers so tests can control it).
     * @param vacationEnabled whether vacation mode is active.
     * @param vacationStart inclusive start of the vacation range, or null when not set.
     * @param vacationEnd inclusive end of the vacation range, or null when not set.
     * @param forgivenGapDates (M39 step 2 — "rest token" streak forgiveness, redesigned) the set
     *   of dates that have been permanently forgiven by a spent rest token, persisted via
     *   [com.glissanki.data.settings.SettingsRepository.addRestTokenForgivenDate] and read back
     *   from [com.glissanki.domain.model.Settings.restTokenForgivenDates]. Defaults to `emptySet()`
     *   so every pre-existing call site is source-compatible and behaves exactly as before. When
     *   the walk reaches a [DayResult.GAP] whose date is in this set, it is treated exactly like
     *   [DayResult.SKIP]: neutral, doesn't extend the streak but doesn't break it either. This is a
     *   pure set-membership check — no counter, no consumption — so re-walking with the same
     *   [forgivenGapDates] always reproduces the same result. (The previous `Int` token-count
     *   design was self-defeating: forgiveness was represented as a transient "available this
     *   week" flag that flipped to unavailable the instant it was spent, so the very next
     *   recomputation un-forgave the same historical gap and reverted the streak. Representing
     *   forgiveness as a durable fact about a specific date fixes that.)
     */
    fun currentStreak(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
        forgivenGapDates: Set<LocalDate> = emptySet(),
    ): Int {
        val earliest = practicedDates.minOrNull() ?: return 0
        var streak = 0
        var date = today
        while (!date.isBefore(earliest)) {
            when (classifyDay(date, practicedDates, practiceDays, today, vacationEnabled, vacationStart, vacationEnd)) {
                DayResult.COUNTED -> streak++
                DayResult.SKIP -> { /* neutral — keep walking */ }
                DayResult.GAP -> if (date in forgivenGapDates) {
                    // Forgiven — neutral, same as SKIP: keep walking without breaking the streak.
                } else {
                    return streak
                }
            }
            date = date.minusDays(1)
        }
        return streak
    }

    /**
     * Returns the longest streak ever recorded.
     *
     * Uses the same day classification as [currentStreak] but walks the full range down to
     * the earliest practiced date, tracking the longest consecutive run of scheduled (or
     * practiced-vacation) days rather than stopping at the first gap.
     */
    fun longestStreak(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
    ): Int {
        val earliest = practicedDates.minOrNull() ?: return 0
        var current = 0
        var longest = 0
        var date = today
        while (!date.isBefore(earliest)) {
            when (classifyDay(date, practicedDates, practiceDays, today, vacationEnabled, vacationStart, vacationEnd)) {
                DayResult.COUNTED -> {
                    current++
                    if (current > longest) longest = current
                }
                DayResult.SKIP -> { /* neutral — keep walking, don't reset */ }
                DayResult.GAP -> current = 0
            }
            date = date.minusDays(1)
        }
        return longest
    }
}
