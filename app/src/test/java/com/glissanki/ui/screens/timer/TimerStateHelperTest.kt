package com.glissanki.ui.screens.timer

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for [computeRemainingSeconds] and [formatCountdown].
 *
 * Pure computation — no Android context required.
 */
class TimerStateHelperTest {

    // ─────────────────────────────────────────────────────────────────────────
    // computeRemainingSeconds
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun computeRemainingSeconds_exactMultipleOfOneSecond_returnsExactSeconds() {
        // 5 000 ms remaining → 5 seconds
        assertEquals(5, computeRemainingSeconds(endAtEpochMillis = 5_000L, nowMillis = 0L))
    }

    @Test
    fun computeRemainingSeconds_oneMillisRemaining_returnsOne() {
        // 1 ms remaining → ceiling = 1 second (not 0)
        assertEquals(1, computeRemainingSeconds(endAtEpochMillis = 1_001L, nowMillis = 1_000L))
    }

    @Test
    fun computeRemainingSeconds_exactly1500ms_returnsTwo() {
        // 1 500 ms remaining → ceiling = 2 seconds
        assertEquals(2, computeRemainingSeconds(endAtEpochMillis = 11_500L, nowMillis = 10_000L))
    }

    @Test
    fun computeRemainingSeconds_expiredAtExact0_returnsZero() {
        // now == end → 0 ms remaining → 0 seconds
        assertEquals(0, computeRemainingSeconds(endAtEpochMillis = 1_000L, nowMillis = 1_000L))
    }

    @Test
    fun computeRemainingSeconds_expiredPast_clampsToZero() {
        // now is 500 ms past end → negative clamped to 0
        assertEquals(0, computeRemainingSeconds(endAtEpochMillis = 1_000L, nowMillis = 1_500L))
    }

    @Test
    fun computeRemainingSeconds_largeValue_returnsCorrectSeconds() {
        // 25 minutes = 1 500 000 ms
        assertEquals(1_500, computeRemainingSeconds(endAtEpochMillis = 1_500_000L, nowMillis = 0L))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // formatCountdown
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun formatCountdown_zero_returnsZeroZeroColon() {
        assertEquals("0:00", formatCountdown(0))
    }

    @Test
    fun formatCountdown_59seconds_returnsOneDigitMinute() {
        assertEquals("0:59", formatCountdown(59))
    }

    @Test
    fun formatCountdown_60seconds_returnsOneMinuteZeroSeconds() {
        assertEquals("1:00", formatCountdown(60))
    }

    @Test
    fun formatCountdown_90seconds_returns1m30s() {
        assertEquals("1:30", formatCountdown(90))
    }

    @Test
    fun formatCountdown_25minutes_returns25m00s() {
        assertEquals("25:00", formatCountdown(25 * 60))
    }

    @Test
    fun formatCountdown_secondsPaddedToTwoDigits() {
        // 63 seconds = 1:03 (leading zero on 3)
        assertEquals("1:03", formatCountdown(63))
    }
}
