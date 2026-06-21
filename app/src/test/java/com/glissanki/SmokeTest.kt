package com.glissanki

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Milestone 1 smoke test — verifies the JVM unit-test task is wired up correctly.
 *
 * Actual behaviour tests begin in Milestone 2 (Room DAO tests) and
 * Milestone 5 (scheduler unit tests).
 */
class SmokeTest {

    @Test
    fun `unit test infrastructure is working`() {
        assertEquals(1, 1)
    }
}
