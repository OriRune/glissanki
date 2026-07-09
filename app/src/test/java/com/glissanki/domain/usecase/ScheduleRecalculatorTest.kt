package com.glissanki.domain.usecase

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Verifies [ScheduleRecalculator] collapses bursts of triggers into a single recalculation
 * (M26 §Recalculation storms) using virtual time — no real delays are incurred.
 */
class ScheduleRecalculatorTest {

    // Default debounceMillis is 250; tests advance one millisecond past it to unambiguously
    // cross the delay boundary rather than landing exactly on it.
    private val debounceMillis = 250L

    @Test
    fun burstOfRequests_collapsesToExactlyOneRecalculation() = runTest {
        var count = 0
        val recalculator = ScheduleRecalculator(
            scope = backgroundScope,
            recalculate = { count++ },
            debounceMillis = debounceMillis,
        )
        runCurrent()

        repeat(5) { recalculator.request("burst-$it") }
        runCurrent()
        assertEquals("still debouncing, no recalculation yet", 0, count)

        advanceTimeBy(debounceMillis + 1)
        runCurrent()
        assertEquals("a burst of requests must collapse to exactly one recalculation", 1, count)
    }

    @Test
    fun quiescentSingleRequest_recalculatesOnlyAfterDebounceDelay() = runTest {
        var count = 0
        val recalculator = ScheduleRecalculator(
            scope = backgroundScope,
            recalculate = { count++ },
            debounceMillis = debounceMillis,
        )
        runCurrent()

        recalculator.request("settings")
        advanceTimeBy(debounceMillis - 50)
        runCurrent()
        assertEquals("must not fire before the debounce window elapses", 0, count)

        advanceTimeBy(51)
        runCurrent()
        assertEquals(1, count)
    }

    @Test
    fun requestArrivingDuringRecalculation_triggersExactlyOneFollowUpRun() = runTest {
        var count = 0
        val recalculator = ScheduleRecalculator(
            scope = backgroundScope,
            recalculate = {
                count++
                delay(1_000) // simulate a slow recalculation
            },
            debounceMillis = debounceMillis,
        )
        runCurrent()

        recalculator.request("first")
        advanceTimeBy(debounceMillis + 1)
        runCurrent()
        assertEquals("first recalculation must have started", 1, count)

        // A request arriving while the first recalculation is still running must not be lost.
        recalculator.request("during-run")
        runCurrent()

        advanceTimeBy(1_000) // let the first recalculation's delay finish
        runCurrent()
        assertEquals("must not run again until its own debounce window elapses", 1, count)

        advanceTimeBy(debounceMillis + 1)
        runCurrent()
        assertEquals("the queued request must trigger exactly one follow-up run", 2, count)
    }
}
