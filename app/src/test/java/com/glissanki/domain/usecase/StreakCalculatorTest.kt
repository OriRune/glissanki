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

    /** Helper to reduce boilerplate in test cases. */
    private fun streak(
        practiced: Set<LocalDate> = emptySet(),
        practiceDays: Set<DayOfWeek> = allDays,
        vacationEnabled: Boolean = false,
        vacationStart: LocalDate? = null,
        vacationEnd: LocalDate? = null,
    ): Int = StreakCalculator.currentStreak(
        practicedDates = practiced,
        practiceDays = practiceDays,
        today = TODAY,
        vacationEnabled = vacationEnabled,
        vacationStart = vacationStart,
        vacationEnd = vacationEnd,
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
}
