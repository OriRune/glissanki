package com.glissanki.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * JVM unit tests for [StreakCalculator].
 *
 * Pure domain logic — no Android context required. All tests use [TODAY] = Monday 2026-06-22
 * as a fixed reference date so that day-of-week reasoning is deterministic.
 *
 * Test coverage:
 * - Empty log → 0 streak.
 * - Single log on today → 1.
 * - Today unpracticed does not break an existing streak.
 * - A gap in past days breaks the streak.
 * - Consecutive run counted correctly.
 * - Non-practice weekdays skipped transparently.
 * - Vacation days skipped transparently.
 * - Vacation disabled even with dates set → vacation days break streak.
 * - Multi-week run.
 * - Weekend-only practice days.
 */
class StreakCalculatorTest {

    companion object {
        /** Fixed "today" — Monday 2026-06-22. */
        val TODAY: LocalDate = LocalDate.of(2026, 6, 22)
    }

    private val allDays: Set<DayOfWeek> = DayOfWeek.entries.toSet()

    /** Helper for currentStreak to reduce boilerplate in test cases. */
    private fun streak(
        practiced: Set<LocalDate> = emptySet(),
        practiceDays: Set<DayOfWeek> = allDays,
        vacationEnabled: Boolean = false,
        vacationStart: LocalDate? = null,
        vacationEnd: LocalDate? = null,
        forgivenGapDates: Set<LocalDate> = emptySet(),
    ): Int = StreakCalculator.currentStreak(
        practicedDates = practiced,
        practiceDays = practiceDays,
        today = TODAY,
        vacationEnabled = vacationEnabled,
        vacationStart = vacationStart,
        vacationEnd = vacationEnd,
        forgivenGapDates = forgivenGapDates,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // Basic cases
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `empty log returns zero`() {
        assertEquals(0, streak())
    }

    @Test
    fun `single log on today returns one`() {
        assertEquals(1, streak(practiced = setOf(TODAY)))
    }

    @Test
    fun `today not yet practiced does not break streak`() {
        // yesterday practiced, today empty → streak is still 1 (today is forgiven)
        assertEquals(1, streak(practiced = setOf(TODAY.minusDays(1))))
    }

    @Test
    fun `gap one day back breaks streak`() {
        // today practiced + two days ago practiced, yesterday missed
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        assertEquals(1, streak(practiced = practiced))
    }

    @Test
    fun `consecutive three-day streak`() {
        val practiced = setOf(TODAY, TODAY.minusDays(1), TODAY.minusDays(2))
        assertEquals(3, streak(practiced = practiced))
    }

    @Test
    fun `five-day streak with today unpracticed`() {
        // Days 1-5 practiced, today (day 0) not yet
        val practiced = (1..5).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(5, streak(practiced = practiced))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Non-practice day skipping
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `non-practice weekday is skipped transparently`() {
        // Practice Mon-Sat only (no Sundays). TODAY = Monday.
        // Sunday = TODAY.minusDays(1) — not a practice day → skipped
        // Saturday = TODAY.minusDays(2) — a practice day, has a log
        val weekdays = DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }.toSet()
        val practiced = setOf(TODAY, TODAY.minusDays(2)) // Mon + Sat
        // Monday (practiced) + Sunday (skipped) + Saturday (practiced) → streak = 2
        assertEquals(2, streak(practiced = practiced, practiceDays = weekdays))
    }

    @Test
    fun `all-weekdays config with gaps counts correctly`() {
        // Mon (today), Mon-1=Sun practiced, Mon-3=Fri practiced, Sat missed
        val practiced = setOf(TODAY, TODAY.minusDays(1), TODAY.minusDays(3))
        // TODAY(Mon)=1, Sun=1, Sat=break → streak 2
        assertEquals(2, streak(practiced = practiced))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Vacation skipping
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `vacation day is skipped transparently`() {
        // Sunday (TODAY-1) is vacation; Saturday (TODAY-2) has a log → streak spans the vacation
        val vacationDay = TODAY.minusDays(1) // Sunday
        val practiced = setOf(TODAY, TODAY.minusDays(2)) // Mon + Sat
        assertEquals(
            2,
            streak(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = vacationDay,
                vacationEnd = vacationDay,
            ),
        )
    }

    @Test
    fun `vacation disabled does not skip days`() {
        // Same setup as above but vacation is disabled → Sunday is a normal practice day with no log → breaks
        val vacationDay = TODAY.minusDays(1)
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        assertEquals(
            1,
            streak(
                practiced = practiced,
                vacationEnabled = false,
                vacationStart = vacationDay,
                vacationEnd = vacationDay,
            ),
        )
    }

    @Test
    fun `multi-day vacation block skipped`() {
        // Vacation: TODAY-1 to TODAY-3 (Sun, Sat, Fri). TODAY-4 (Thu) has a log.
        val practiced = setOf(TODAY, TODAY.minusDays(4))
        assertEquals(
            2,
            streak(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = TODAY.minusDays(3),
                vacationEnd = TODAY.minusDays(1),
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Longer runs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `multi-week run`() {
        val practiced = (0 until 14).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(14, streak(practiced = practiced))
    }

    @Test
    fun `weekend-only practice days`() {
        // Only Sat/Sun are practice days. TODAY = Monday (not a practice day, skipped).
        // Last Sat = TODAY.minusDays(2), last Sun = TODAY.minusDays(1) → both practiced → streak 2.
        val weekends = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        val practiced = setOf(TODAY.minusDays(1), TODAY.minusDays(2)) // Sun + Sat
        assertEquals(2, streak(practiced = practiced, practiceDays = weekends))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // longestStreak
    // ─────────────────────────────────────────────────────────────────────────

    /** Helper for longestStreak to reduce boilerplate in test cases. */
    private fun longest(
        practiced: Set<LocalDate> = emptySet(),
        practiceDays: Set<DayOfWeek> = allDays,
        vacationEnabled: Boolean = false,
        vacationStart: LocalDate? = null,
        vacationEnd: LocalDate? = null,
    ): Int = StreakCalculator.longestStreak(
        practicedDates = practiced,
        practiceDays = practiceDays,
        today = TODAY,
        vacationEnabled = vacationEnabled,
        vacationStart = vacationStart,
        vacationEnd = vacationEnd,
    )

    @Test
    fun `longestStreak empty log returns zero`() {
        assertEquals(0, longest())
    }

    @Test
    fun `longestStreak single practiced day returns one`() {
        assertEquals(1, longest(practiced = setOf(TODAY.minusDays(3))))
    }

    @Test
    fun `longestStreak today unpracticed does not reset counter`() {
        // Days 1-3 practiced, today (0) not yet — longest should be 3, not 0.
        val practiced = (1..3).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(3, longest(practiced = practiced))
    }

    @Test
    fun `longestStreak past run longer than current`() {
        // A 5-day run 3 weeks ago, then a gap, then a 2-day run ending yesterday.
        val longRun = (15..19).map { TODAY.minusDays(it.toLong()) }.toSet() // days 15-19
        val shortRun = (1..2).map { TODAY.minusDays(it.toLong()) }.toSet()  // days 1-2
        assertEquals(5, longest(practiced = longRun + shortRun))
    }

    @Test
    fun `longestStreak consecutive run all days`() {
        val practiced = (0 until 7).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(7, longest(practiced = practiced))
    }

    @Test
    fun `longestStreak vacation day with no log does not break run`() {
        // Days 0,1,2,4,5 practiced; day 3 (vacation) has NO log. A vacation day with no
        // practice is transparent — it doesn't break the run and doesn't add to the count.
        // Expected longest = 5.
        val practiced = setOf(0, 1, 2, 4, 5).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(
            5,
            longest(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = TODAY.minusDays(3),
                vacationEnd = TODAY.minusDays(3),
            ),
        )
    }

    @Test
    fun `longestStreak practicing on a vacation day credits the streak`() {
        // Days 0-5 practiced, INCLUDING day 3 which falls inside the vacation window.
        // Report §2.1 item 6 fix: practicing during vacation must extend the streak rather
        // than being silently ignored — expected longest = 6, not 5.
        val practiced = (0..5).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(
            6,
            longest(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = TODAY.minusDays(3),
                vacationEnd = TODAY.minusDays(3),
            ),
        )
    }

    @Test
    fun `longestStreak non-practice day gap does not break run`() {
        // Practice Mon-Sat only. TODAY = Monday. Sunday = TODAY-1 skipped. Saturday = TODAY-2 practiced.
        val weekdaysSat = DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }.toSet()
        val practiced = setOf(TODAY, TODAY.minusDays(2)) // Mon + Sat
        // Mon(1) + Sunday(skip) + Sat(1) → longest 2.
        assertEquals(2, longest(practiced = practiced, practiceDays = weekdaysSat))
    }

    @Test
    fun `longestStreak two separate runs picks the longer one`() {
        // Run A (days 20-23) = 4; Run B (days 5-7) = 3. Expect 4.
        val runA = (20..23).map { TODAY.minusDays(it.toLong()) }.toSet()
        val runB = (5..7).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(4, longest(practiced = runA + runB))
    }

    @Test
    fun `single practice day per week with gap counts only consecutive weeks`() {
        // Practice Mondays only. TODAY = Mon. Last Mon = TODAY-7.
        // TODAY not yet practiced; TODAY-7 practiced; TODAY-14 not practiced → streak 1.
        val mondaysOnly = setOf(DayOfWeek.MONDAY)
        assertEquals(
            1,
            streak(
                practiced = setOf(TODAY.minusDays(7)),
                practiceDays = mondaysOnly,
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M21 regressions: 730-iteration cap removal, vacation credit (report §2.1 item 6)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `currentStreak practicing on a vacation day credits the streak`() {
        // Days 0-4 practiced, including day 2 which falls inside the vacation window.
        // Previously the vacation check ran before the practiced-date check, so this session
        // was never inspected and contributed nothing — expected streak = 5, not 4.
        val practiced = (0..4).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(
            5,
            streak(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = TODAY.minusDays(2),
                vacationEnd = TODAY.minusDays(2),
            ),
        )
    }

    @Test
    fun `three-year daily streak reports correctly beyond the old 730-iteration cap`() {
        // ~3 years of unbroken daily practice, all-days schedule. The old MAX_ITERATIONS = 730
        // cap under-reported this as 730; the fix walks back to the earliest log instead.
        val days = 3 * 365 + 1 // include a leap day's worth of slack
        val practiced = (0 until days).map { TODAY.minusDays(it.toLong()) }.toSet()
        assertEquals(days, streak(practiced = practiced))
        assertEquals(days, longest(practiced = practiced))
    }

    @Test
    fun `sparse weekly schedule streak is not truncated by the old cap`() {
        // Practice Mondays only, unbroken for 150 consecutive Mondays (~2.9 years). Under the
        // old 730-CALENDAR-DAY cap this only examined ~104 Mondays; the fix bounds the walk by
        // the earliest log instead, so all 150 are counted.
        val mondaysOnly = setOf(DayOfWeek.MONDAY)
        val weeks = 150
        val practiced = (0 until weeks).map { TODAY.minusDays(it.toLong() * 7) }.toSet()
        assertEquals(weeks, streak(practiced = practiced, practiceDays = mondaysOnly))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M39 step 2 (redesigned): rest-token streak forgiveness (forgivenGapDates)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `single gap is forgiven when its date is in forgivenGapDates`() {
        // Today + two days ago practiced, yesterday missed — with no forgiven dates this is the
        // existing "gap one day back breaks streak" case (streak = 1). With yesterday's date
        // forgiven, the gap is neutral and the walk continues through to the earlier practiced
        // day (streak = 2).
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        val yesterday = TODAY.minusDays(1)
        assertEquals(2, streak(practiced = practiced, forgivenGapDates = setOf(yesterday)))
    }

    @Test
    fun `gap is not forgiven when forgivenGapDates is empty — regression guard`() {
        // Same setup as above but forgivenGapDates is empty (the default) — must reproduce
        // today's exact existing behavior unchanged.
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        assertEquals(1, streak(practiced = practiced, forgivenGapDates = emptySet()))
        assertEquals(1, streak(practiced = practiced)) // default param, same result
    }

    @Test
    fun `only the forgiven gap of two consecutive gaps is bridged`() {
        // Today practiced; yesterday AND the day before both missed (two consecutive gaps);
        // three days ago practiced. Only yesterday's date is forgiven — the earlier gap (two
        // days ago) is NOT forgiven, so it still breaks the streak before reaching the
        // three-days-ago log, and the streak stays at 1.
        val practiced = setOf(TODAY, TODAY.minusDays(3))
        val yesterday = TODAY.minusDays(1)
        assertEquals(1, streak(practiced = practiced, forgivenGapDates = setOf(yesterday)))
    }

    @Test
    fun `vacation day and a forgiven gap compose correctly in the same walk`() {
        // Today practiced (streak=1). Yesterday is a vacation day with no log — neutral (SKIP)
        // regardless of forgivenGapDates. Two days ago is a genuine missed scheduled day (GAP),
        // forgiven because its date is in forgivenGapDates. Three days ago practiced (streak=2).
        // Neither the vacation skip nor the forgiven gap interferes with the other's
        // classification/counting.
        val practiced = setOf(TODAY, TODAY.minusDays(3))
        val vacationDay = TODAY.minusDays(1)
        val forgivenGap = TODAY.minusDays(2)
        assertEquals(
            2,
            streak(
                practiced = practiced,
                vacationEnabled = true,
                vacationStart = vacationDay,
                vacationEnd = vacationDay,
                forgivenGapDates = setOf(forgivenGap),
            ),
        )
    }

    @Test
    fun `re-walking with the same forgivenGapDates twice produces the same result both times — no reversion`() {
        // The exact bug this redesign fixes: the old Int-token-count design self-defeatingly
        // decayed to 0 tokens the instant a spend was persisted, so recomputing the streak
        // immediately afterward (with the same historical data) reverted to the shorter,
        // un-forgiven length. A durable per-date fact must not do that: computing currentStreak
        // twice in a row with the identical forgivenGapDates set must yield the identical
        // (longer, forgiven) result both times.
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        val yesterday = TODAY.minusDays(1)
        val forgiven = setOf(yesterday)

        val first = streak(practiced = practiced, forgivenGapDates = forgiven)
        val second = streak(practiced = practiced, forgivenGapDates = forgiven)

        assertEquals(2, first)
        assertEquals(first, second)
    }
}
