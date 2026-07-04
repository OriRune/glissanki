package com.glissanki.domain.usecase

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Pure logic for the M39 step 2 "rest token" streak-forgiveness feature — no repositories, no
 * wall-clock, mirroring [StreakCalculator]'s own testability convention.
 *
 * One rest token replenishes per calendar week (Monday-anchored, matching
 * [StatsAggregator.weeklyBuckets]'s "Monday-anchored" convention). Spending a token forgives
 * exactly one missed scheduled practice day, permanently, by recording its date in
 * [com.glissanki.domain.model.Settings.restTokenForgivenDates] — [StreakCalculator.currentStreak]
 * treats any date in that set as neutral rather than streak-breaking. This is a redesign (see
 * class-level history below) from an earlier `Int`-token-count version that turned out to be
 * self-defeating.
 *
 * ### Why a durable per-date fact, not a weekly counter
 *
 * [StreakCalculator.currentStreak] is a pure, stateless function re-walked from scratch on every
 * call. A "forgiveness" therefore can't be represented as a transient "token spent this week" flag
 * — that flag naturally decays back to "unavailable" the instant it's persisted, which un-forgives
 * the SAME historical gap on the very next recomputation and reverts the displayed streak back
 * down, in the same session. Representing forgiveness as a durable, permanent fact instead — "gap
 * date X is forgiven, forever, because a token was spent on it" — makes re-walking the streak with
 * that same fact present always reproduce the same (longer, forgiven) streak length: idempotent,
 * with no reversion.
 *
 * This object only computes availability and detects which gap (if any) needs forgiving; it does
 * not persist anything — callers (ViewModels) own writing the forgiven date via
 * [com.glissanki.data.settings.SettingsRepository.addRestTokenForgivenDate].
 */
object RestTokenLogic {

    /**
     * The Monday that starts the week containing [date] — the single source of truth for this
     * app's Monday-anchored week convention, shared by [canGrantTokenForWeek] and its callers
     * (which also use it to compute the value to persist on spend).
     */
    fun weekStartOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * True if no rest token has already been spent in the week starting [weekStart] — i.e. none
     * of [existingForgivenDates] falls within that week. Callers check this before persisting a
     * new forgiven date, so at most one token is granted per calendar week.
     */
    fun canGrantTokenForWeek(existingForgivenDates: Set<LocalDate>, weekStart: LocalDate): Boolean =
        existingForgivenDates.none { weekStartOf(it) == weekStart }

    /**
     * Walks backward from [today] the same way [StreakCalculator.currentStreak] does (sharing its
     * [StreakCalculator.classifyDay] classification, rather than duplicating that logic a third
     * time), looking for the first (most recent) missed scheduled day that isn't already forgiven
     * — but ONLY within the calendar week containing [today] (see below for why).
     *
     * A [StreakCalculator.DayResult.GAP] whose date is already in [existingForgivenDates] is
     * treated as neutral — same as [StreakCalculator.currentStreak] would — so the walk continues
     * past it rather than stopping there. The first GAP that is NOT already forgiven is exactly
     * the gap that would break [StreakCalculator.currentStreak]'s walk, and is returned as the
     * candidate for forgiveness.
     *
     * ### Why the search is bounded to the current week
     *
     * A rest token protects your LIVE, ongoing streak from one recent slip — it is not a mechanism
     * for retroactively repairing arbitrarily old, already-settled streak history. Without this
     * bound, callers (whose `combine()` blocks re-run every time granting a token writes back to
     * settings) would cascade: grant the nearest gap, re-run, find the next-older unforgiven gap
     * in an EARLIER week, grant that too, and so on — auto-forgiving an entire historical backlog
     * in one reactive burst instead of "at most one token per week." Bounding the walk to
     * `weekStartOf(today)` closes this: once the current week's gap (if any) is granted, every
     * later re-run finds nothing left to consider in-scope, and older weeks' gaps are permanently
     * out of scope by design (that streak-break is already historical/settled).
     *
     * The bound applies to the returned candidate GAP date, not to how far the walk itself
     * traverses to reach it — a genuine in-week gap preceded by several SKIP days (vacation, non
     * -practice weekdays, [today] itself if unpracticed) is still found correctly, since those
     * SKIP days are themselves within the current week.
     *
     * Returns null if the walk exits the current week (or reaches the earliest practiced date)
     * without finding such a gap — either there's no gap in the current week at all, the only
     * gap(s) present there are already forgiven, or the nearest unforgiven gap belongs to an
     * earlier, already-settled week — or immediately if [practicedDates] is empty.
     */
    fun findGapNeedingForgiveness(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
        existingForgivenDates: Set<LocalDate>,
    ): LocalDate? {
        val earliest = practicedDates.minOrNull() ?: return null
        val currentWeekStart = weekStartOf(today)
        var date = today
        while (!date.isBefore(earliest) && !date.isBefore(currentWeekStart)) {
            val result = StreakCalculator.classifyDay(
                date, practicedDates, practiceDays, today, vacationEnabled, vacationStart, vacationEnd,
            )
            if (result == StreakCalculator.DayResult.GAP && date !in existingForgivenDates) {
                return date
            }
            date = date.minusDays(1)
        }
        return null
    }
}
