package com.glissanki.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MasteryIndicatorStyleTest {

    @Test
    fun `fromName returns correct entry for each valid name`() {
        MasteryIndicatorStyle.entries.forEach { style ->
            assertEquals(style, MasteryIndicatorStyle.fromName(style.name))
        }
    }

    @Test
    fun `fromName returns GRADUATED_OPACITY for null`() {
        assertEquals(MasteryIndicatorStyle.GRADUATED_OPACITY, MasteryIndicatorStyle.fromName(null))
    }

    @Test
    fun `fromName returns GRADUATED_OPACITY for unknown name`() {
        assertEquals(MasteryIndicatorStyle.GRADUATED_OPACITY, MasteryIndicatorStyle.fromName("UNKNOWN"))
    }

    @Test
    fun `fromName returns GRADUATED_OPACITY for empty string`() {
        assertEquals(MasteryIndicatorStyle.GRADUATED_OPACITY, MasteryIndicatorStyle.fromName(""))
    }

    @Test
    fun `all five styles have distinct names`() {
        val names = MasteryIndicatorStyle.entries.map { it.name }
        assertEquals(names.size, names.distinct().size)
    }
}
