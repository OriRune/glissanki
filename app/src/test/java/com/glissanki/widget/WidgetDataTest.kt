package com.glissanki.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for [buildQueueSummary] — the only pure, non-Glance-dependent piece of the
 * widget's data-loading logic (M39, Step 5b). [loadWidgetData] itself wires together existing
 * repository/`StreakCalculator` calls and isn't meaningfully unit-testable without a Room/Glance
 * harness, per this step's task brief.
 */
class WidgetDataTest {

    @Test
    fun `empty list stays empty`() {
        assertEquals(emptyList<String>(), buildQueueSummary(emptyList()))
    }

    @Test
    fun `list at or under the cap is returned unchanged`() {
        val titles = listOf("Autumn Leaves", "Blue Bossa", "All of Me")
        assertEquals(titles, buildQueueSummary(titles, maxItems = 5))
    }

    @Test
    fun `list exactly at the cap is returned unchanged with no overflow line`() {
        val titles = listOf("A", "B", "C")
        assertEquals(titles, buildQueueSummary(titles, maxItems = 3))
    }

    @Test
    fun `list over the cap is truncated with a trailing overflow line`() {
        val titles = listOf("A", "B", "C", "D", "E", "F", "G")
        val result = buildQueueSummary(titles, maxItems = 5)
        assertEquals(listOf("A", "B", "C", "D", "E", "+2 more"), result)
    }

    @Test
    fun `overflow count reflects exactly how many titles were dropped`() {
        val titles = (1..12).map { "Song $it" }
        val result = buildQueueSummary(titles, maxItems = 5)
        assertEquals(6, result.size) // 5 titles + 1 overflow line
        assertEquals("+7 more", result.last())
    }

    @Test
    fun `default maxItems is 5`() {
        val titles = (1..6).map { "Song $it" }
        val result = buildQueueSummary(titles)
        assertEquals(6, result.size)
        assertEquals("+1 more", result.last())
    }
}
