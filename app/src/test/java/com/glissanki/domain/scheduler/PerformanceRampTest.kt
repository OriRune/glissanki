package com.glissanki.domain.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * JVM unit tests for [PerformanceRamp] — the M36a ease-in ramp curve underpinning performance-date
 * scheduling in both [AdaptivePracticeScheduler] and [BasicPracticeScheduler].
 */
class PerformanceRampTest {

    // ─────────────────────────────────────────────────────────────────────────
    // multiplier
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `multiplier is 1_0 when daysUntil is null (no attached date)`() {
        assertEquals(1.0, PerformanceRamp.multiplier(null), 0.0001)
    }

    @Test
    fun `multiplier is 1_0 for a date that has already passed`() {
        assertEquals(1.0, PerformanceRamp.multiplier(-1L), 0.0001)
        assertEquals(1.0, PerformanceRamp.multiplier(-30L), 0.0001)
    }

    @Test
    fun `multiplier is 1_0 beyond the ramp window`() {
        assertEquals(1.0, PerformanceRamp.multiplier(PerformanceRamp.RAMP_WINDOW_DAYS + 1), 0.0001)
        assertEquals(1.0, PerformanceRamp.multiplier(90L), 0.0001)
    }

    @Test
    fun `multiplier is 1_0 exactly at the window start`() {
        assertEquals(1.0, PerformanceRamp.multiplier(PerformanceRamp.RAMP_WINDOW_DAYS), 0.0001)
    }

    @Test
    fun `multiplier peaks at PEAK_MULTIPLIER on the date itself`() {
        assertEquals(PerformanceRamp.PEAK_MULTIPLIER, PerformanceRamp.multiplier(0L), 0.0001)
    }

    @Test
    fun `multiplier eases in quadratically at documented sample points`() {
        // t = (28 - daysUntil) / 28; multiplier = 1 + 1.5 * t^2
        assertEquals(1.0, PerformanceRamp.multiplier(28L), 0.001)
        assertEquals(1.375, PerformanceRamp.multiplier(14L), 0.001)
        assertEquals(1.84375, PerformanceRamp.multiplier(7L), 0.001)
        assertEquals(2.5, PerformanceRamp.multiplier(0L), 0.001)
    }

    @Test
    fun `multiplier is monotonically non-decreasing as the date nears`() {
        val daysUntilDescending = (PerformanceRamp.RAMP_WINDOW_DAYS downTo 0L).toList()
        val multipliers = daysUntilDescending.map { PerformanceRamp.multiplier(it) }
        for (i in 1 until multipliers.size) {
            assertTrue(
                "multiplier should not decrease as daysUntil shrinks: $multipliers",
                multipliers[i] >= multipliers[i - 1],
            )
        }
    }

    @Test
    fun `multiplier relaxes back to 1_0 the day after the date`() {
        assertEquals(PerformanceRamp.PEAK_MULTIPLIER, PerformanceRamp.multiplier(0L), 0.0001)
        assertEquals(1.0, PerformanceRamp.multiplier(-1L), 0.0001)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // nearestUpcomingBySong
    // ─────────────────────────────────────────────────────────────────────────

    private val today = LocalDate.of(2026, 7, 3)

    @Test
    fun `nearestUpcomingBySong ignores dates strictly before today`() {
        val rows = listOf("s1" to today.minusDays(1))
        assertEquals(emptyMap<String, LocalDate>(), PerformanceRamp.nearestUpcomingBySong(rows, today))
    }

    @Test
    fun `nearestUpcomingBySong includes a date equal to today`() {
        val rows = listOf("s1" to today)
        assertEquals(mapOf("s1" to today), PerformanceRamp.nearestUpcomingBySong(rows, today))
    }

    @Test
    fun `nearestUpcomingBySong takes the minimum future date when a song is in multiple dated setlists`() {
        val near = today.plusDays(7)
        val far = today.plusDays(30)
        val rows = listOf("s1" to far, "s1" to near)
        assertEquals(mapOf("s1" to near), PerformanceRamp.nearestUpcomingBySong(rows, today))
    }

    @Test
    fun `nearestUpcomingBySong reduces independently per song`() {
        val rows = listOf(
            "s1" to today.plusDays(10),
            "s2" to today.plusDays(3),
            "s2" to today.plusDays(20),
        )
        assertEquals(
            mapOf("s1" to today.plusDays(10), "s2" to today.plusDays(3)),
            PerformanceRamp.nearestUpcomingBySong(rows, today),
        )
    }

    @Test
    fun `nearestUpcomingBySong returns empty for no rows`() {
        assertEquals(emptyMap<String, LocalDate>(), PerformanceRamp.nearestUpcomingBySong(emptyList(), today))
    }
}
