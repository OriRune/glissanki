package com.glissanki.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * JVM unit tests for [RestTokenLogic] (M39 step 2 — "rest token" streak forgiveness, redesigned
 * to persist WHICH gap date was forgiven rather than a decaying weekly boolean; see
 * [RestTokenLogic]'s kdoc for the full rationale).
 *
 * Pure domain logic — no Android context required. [TODAY] mirrors
 * [StreakCalculatorTest.TODAY]'s convention of a fixed Monday reference date so week-boundary
 * reasoning is deterministic.
 */
class RestTokenLogicTest {

    companion object {
        /** Fixed "today" — Monday 2026-06-22, same reference date as [StreakCalculatorTest]. */
        val TODAY: LocalDate = LocalDate.of(2026, 6, 22)

        /**
         * Thursday of TODAY's own week — an alternate "today" reference for
         * [findGapNeedingForgiveness] tests that need a genuine gap EARLIER IN THE CURRENT WEEK
         * than "today" itself. With [TODAY] (a Monday) as the reference, the current week
         * contains only [TODAY], and `date == today` can never classify as GAP (see
         * [StreakCalculator.classifyDay]) — so no "gap earlier this week" scenario is
         * constructible using [TODAY] alone. Using a mid-week "today" instead lets tests exercise
         * the current-week bound without disturbing [TODAY]'s Monday convention (relied on by the
         * `weekStartOf`/`canGrantTokenForWeek` tests above).
         */
        val THIS_WEEK_THURSDAY: LocalDate = TODAY.plusDays(3)
    }

    private val allDays: Set<DayOfWeek> = DayOfWeek.entries.toSet()

    // ─────────────────────────────────────────────────────────────────────────
    // weekStartOf
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `weekStartOf a Monday returns itself`() {
        assertEquals(TODAY, RestTokenLogic.weekStartOf(TODAY))
    }

    @Test
    fun `weekStartOf a Sunday returns the preceding Monday`() {
        val sunday = TODAY.plusDays(6) // 2026-06-28, the Sunday ending TODAY's week
        assertEquals(TODAY, RestTokenLogic.weekStartOf(sunday))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // canGrantTokenForWeek
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `empty forgiven-dates set means a token can be granted`() {
        assertTrue(RestTokenLogic.canGrantTokenForWeek(existingForgivenDates = emptySet(), weekStart = TODAY))
    }

    @Test
    fun `a forgiven date in the current week means no token can be granted`() {
        val forgivenInThisWeek = TODAY.plusDays(2) // Wednesday of TODAY's own week
        assertFalse(
            RestTokenLogic.canGrantTokenForWeek(
                existingForgivenDates = setOf(forgivenInThisWeek),
                weekStart = TODAY,
            ),
        )
    }

    @Test
    fun `a forgiven date only in a previous week means a token can still be granted`() {
        val forgivenLastWeek = TODAY.minusWeeks(1)
        assertTrue(
            RestTokenLogic.canGrantTokenForWeek(
                existingForgivenDates = setOf(forgivenLastWeek),
                weekStart = TODAY,
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // findGapNeedingForgiveness
    // ─────────────────────────────────────────────────────────────────────────

    private fun findGap(
        practiced: Set<LocalDate>,
        practiceDays: Set<DayOfWeek> = allDays,
        today: LocalDate = TODAY,
        vacationEnabled: Boolean = false,
        vacationStart: LocalDate? = null,
        vacationEnd: LocalDate? = null,
        existingForgivenDates: Set<LocalDate> = emptySet(),
    ): LocalDate? = RestTokenLogic.findGapNeedingForgiveness(
        practicedDates = practiced,
        practiceDays = practiceDays,
        today = today,
        vacationEnabled = vacationEnabled,
        vacationStart = vacationStart,
        vacationEnd = vacationEnd,
        existingForgivenDates = existingForgivenDates,
    )

    @Test
    fun `no gap in history returns null`() {
        // Consecutive practice, no gaps at all.
        val practiced = setOf(TODAY, TODAY.minusDays(1), TODAY.minusDays(2))
        assertNull(findGap(practiced = practiced))
    }

    @Test
    fun `empty practicedDates returns null`() {
        assertNull(findGap(practiced = emptySet()))
    }

    @Test
    fun `a genuine gap in an earlier week returns null — the cascade-bug fix`() {
        // Today (a Monday) + two days ago practiced, yesterday missed. Since TODAY is Monday,
        // "yesterday" (Sunday) falls in the PREVIOUS week — an already-settled streak-break, not
        // a live one. Before the fix, this was (incorrectly) returned and auto-forgiven; that is
        // exactly the cascade bug the current-week bound closes. This test would have failed
        // (expected the old, wrong `yesterday` return value) prior to the fix.
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        assertNull(findGap(practiced = practiced))
    }

    @Test
    fun `a gap already in existingForgivenDates is not returned again`() {
        // Same single-gap setup, but that gap's date is already recorded as forgiven — nothing
        // new needs forgiving, and there's no other gap further back, so this returns null.
        val practiced = setOf(TODAY, TODAY.minusDays(2))
        val yesterday = TODAY.minusDays(1)
        assertNull(findGap(practiced = practiced, existingForgivenDates = setOf(yesterday)))
    }

    @Test
    fun `two gaps in an earlier week — neither the nearer nor the farther one is returned`() {
        // Today practiced; yesterday AND two days ago both missed (two gaps, both in the
        // previous week since TODAY is Monday); three days ago practiced. Before the fix, the
        // nearer gap (yesterday) was returned and forgiven despite being out of the current
        // week — this is the same cascade-triggering shape as the test above, just with a
        // second, older gap behind it to prove the bound rejects it too rather than falling
        // through to it.
        val practiced = setOf(TODAY, TODAY.minusDays(3))
        assertNull(findGap(practiced = practiced))
    }

    @Test
    fun `a genuine gap within the current week is still returned`() {
        // "Today" is Thursday of TODAY's own week (see THIS_WEEK_THURSDAY kdoc for why a
        // mid-week reference is needed to construct this case at all). Monday and Wednesday
        // practiced; Tuesday genuinely missed — a live, in-week gap, which must still be found
        // and returned exactly as before the fix.
        val practiced = setOf(TODAY, TODAY.plusDays(2)) // Monday, Wednesday
        val tuesday = TODAY.plusDays(1)
        assertEquals(tuesday, findGap(practiced = practiced, today = THIS_WEEK_THURSDAY))
    }

    @Test
    fun `when the nearer in-week gap is already forgiven, the next unforgiven in-week gap further back is returned`() {
        // "Today" is Thursday of TODAY's own week. Monday is a genuine unforgiven gap; Tuesday
        // is a gap too but already forgiven; Wednesday practiced. Walking back from Thursday
        // (unpracticed today, neutral), the walk passes over forgiven Tuesday (treated as
        // neutral) and finds Monday — still within the current week, so still eligible. An
        // older practiced date (a week prior) is included purely so `earliest` doesn't itself
        // cut the walk off before it reaches Monday — the current-week bound is what's under
        // test here, not the earliest-practiced-date bound.
        val practiced = setOf(TODAY.minusWeeks(1), TODAY.plusDays(2)) // a week ago, and Wednesday
        val monday = TODAY
        val tuesday = TODAY.plusDays(1)
        assertEquals(
            monday,
            findGap(
                practiced = practiced,
                today = THIS_WEEK_THURSDAY,
                existingForgivenDates = setOf(tuesday),
            ),
        )
    }

    @Test
    fun `a vacation day does not interfere with in-week gap detection`() {
        // "Today" is Thursday of TODAY's own week. Monday practiced. Tuesday is a vacation day
        // with no log (neutral, not a gap). Wednesday is a genuine missed scheduled day.
        val practiced = setOf(TODAY) // Monday
        val vacationDay = TODAY.plusDays(1) // Tuesday
        val genuineGap = TODAY.plusDays(2) // Wednesday
        assertEquals(
            genuineGap,
            findGap(
                practiced = practiced,
                today = THIS_WEEK_THURSDAY,
                vacationEnabled = true,
                vacationStart = vacationDay,
                vacationEnd = vacationDay,
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Regression: the detect-and-grant cascade must not happen (report finding, M39 step 2)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `detect-and-grant loop does not cascade through multiple past weeks' unforgiven gaps`() {
        // Mirrors what TodayViewModel's and StatsViewModel's `combine` blocks actually do:
        // detect a forgivable gap, grant it (write it into existingForgivenDates), and — since
        // granting re-triggers the same combine block in production — re-run detection again.
        // Before the fix, each re-run found the NEXT-older unforgiven gap (a different week) and
        // granted that too, cascading through the entire backlog in one burst. This test builds
        // a history with unforgiven gaps in three distinct PAST weeks plus one genuine gap in
        // the CURRENT week, then runs the detect-and-grant step repeatedly and asserts that only
        // the current week's gap is EVER granted, regardless of how many times detection re-runs.
        val referenceToday = THIS_WEEK_THURSDAY

        val practiced = mutableSetOf<LocalDate>()
        practiced += TODAY // this week's Monday
        practiced += TODAY.plusDays(2) // this week's Wednesday
        // Tuesday of the current week is left unpracticed — the one genuine, in-scope gap.

        // Three earlier weeks, each missing only its own Wednesday — the historical backlog
        // that must never be auto-forgiven no matter how many times detection re-runs.
        for (weeksBack in 1..3) {
            val weekStart = TODAY.minusWeeks(weeksBack.toLong())
            for (offset in 0..6) {
                val day = weekStart.plusDays(offset.toLong())
                if (day.dayOfWeek != DayOfWeek.WEDNESDAY) practiced += day
            }
        }

        var forgiven = emptySet<LocalDate>()
        repeat(10) {
            val gap = RestTokenLogic.findGapNeedingForgiveness(
                practicedDates = practiced,
                practiceDays = allDays,
                today = referenceToday,
                vacationEnabled = false,
                vacationStart = null,
                vacationEnd = null,
                existingForgivenDates = forgiven,
            )
            if (gap != null && RestTokenLogic.canGrantTokenForWeek(forgiven, RestTokenLogic.weekStartOf(gap))) {
                forgiven = forgiven + gap
            }
        }

        // Only this week's Tuesday gap is ever granted — the three earlier weeks' Wednesday
        // gaps remain unforgiven despite ten simulated re-runs of the detect-and-grant loop.
        assertEquals(setOf(TODAY.plusDays(1)), forgiven)
    }
}
