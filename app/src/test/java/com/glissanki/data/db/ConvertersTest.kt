package com.glissanki.data.db

import com.glissanki.domain.model.ReferenceLink
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for [Converters] — the app's first Room `TypeConverter` (M35b), which persists
 * a `List<ReferenceLink>` as a JSON-encoded `TEXT` column. Pure, no Android/Room dependency.
 */
class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `empty list round-trips`() {
        val encoded = converters.fromReferenceLinks(emptyList())
        assertEquals(emptyList<ReferenceLink>(), converters.toReferenceLinks(encoded))
    }

    @Test
    fun `list with label and url round-trips`() {
        val links = listOf(
            ReferenceLink(label = "Performance", url = "https://example.com/video"),
            ReferenceLink(url = "https://example.com/score"),
        )
        val encoded = converters.fromReferenceLinks(links)
        assertEquals(links, converters.toReferenceLinks(encoded))
    }

    @Test
    fun `blank string decodes to empty list`() {
        assertEquals(emptyList<ReferenceLink>(), converters.toReferenceLinks(""))
    }

    @Test
    fun `literal empty array decodes to empty list`() {
        assertEquals(emptyList<ReferenceLink>(), converters.toReferenceLinks("[]"))
    }

    @Test
    fun `malformed json decodes to empty list rather than throwing`() {
        assertEquals(emptyList<ReferenceLink>(), converters.toReferenceLinks("not json"))
    }
}
