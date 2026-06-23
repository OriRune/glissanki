package com.glissanki.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [filterSuggestions].
 *
 * The function is pure (no Compose or Android dependency), so it can run on the JVM directly.
 */
class AutocompleteFilterTest {

    private val composers = listOf(
        "Antonio Vivaldi",
        "Johann Sebastian Bach",
        "Claude Debussy",
        "Frédéric Chopin",
    )

    @Test
    fun `substring match by first name (case-insensitive)`() {
        val result = filterSuggestions("antonio", composers)
        assertEquals(listOf("Antonio Vivaldi"), result)
    }

    @Test
    fun `substring match by last name (case-insensitive)`() {
        val result = filterSuggestions("vivaldi", composers)
        assertEquals(listOf("Antonio Vivaldi"), result)
    }

    @Test
    fun `match is case-insensitive for mixed case query`() {
        val result = filterSuggestions("BACH", composers)
        assertEquals(listOf("Johann Sebastian Bach"), result)
    }

    @Test
    fun `partial middle of string matches`() {
        val result = filterSuggestions("sebast", composers)
        assertEquals(listOf("Johann Sebastian Bach"), result)
    }

    @Test
    fun `exact match is excluded from suggestions`() {
        // If the user already typed the full composer name exactly, don't show it again
        val result = filterSuggestions("Antonio Vivaldi", composers)
        assertFalse(result.contains("Antonio Vivaldi"))
    }

    @Test
    fun `blank query returns empty list`() {
        val result = filterSuggestions("", composers)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `whitespace-only query returns empty list`() {
        val result = filterSuggestions("   ", composers)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `query with no match returns empty list`() {
        val result = filterSuggestions("zzz", composers)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `multiple composers match a common substring`() {
        // "an" matches both "Antonio Vivaldi" and "Johann Sebastian Bach"
        val result = filterSuggestions("an", composers)
        assertTrue(result.contains("Antonio Vivaldi"))
        assertTrue(result.contains("Johann Sebastian Bach"))
    }

    @Test
    fun `results are capped at 6`() {
        val many = (1..10).map { "Composer $it" }
        val result = filterSuggestions("Composer", many)
        assertEquals(6, result.size)
    }

    @Test
    fun `empty suggestion list returns empty`() {
        val result = filterSuggestions("Bach", emptyList())
        assertTrue(result.isEmpty())
    }
}
