package com.glissanki.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** M29, report §3.3: [MasteryLevel.fromLevel] must default, not throw, on out-of-range input. */
class MasteryLevelTest {

    @Test
    fun `fromLevel returns correct entry for each valid level`() {
        MasteryLevel.entries.forEach { level ->
            assertEquals(level, MasteryLevel.fromLevel(level.level))
        }
    }

    @Test
    fun `fromLevel defaults to NEW_UNFAMILIAR for level 0`() {
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, MasteryLevel.fromLevel(0))
    }

    @Test
    fun `fromLevel defaults to NEW_UNFAMILIAR for level 8`() {
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, MasteryLevel.fromLevel(8))
    }

    @Test
    fun `fromLevel defaults to NEW_UNFAMILIAR for a negative level`() {
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, MasteryLevel.fromLevel(-1))
    }
}
