package com.glissanki.ui.screens.repertoire

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * JVM unit tests for [filterSongs].
 *
 * The filtering logic is a pure function with no Android or Compose dependency.
 */
class RepertoireFilterTest {

    private fun song(
        id: String,
        title: String,
        composerArtist: String = "Bach",
        arranger: String = "",
        tags: List<String> = emptyList(),
    ) = Song(
        id = id,
        title = title,
        composerArtist = composerArtist,
        arranger = arranger,
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
        tags = tags,
    )

    private val songs = listOf(
        song("1", "Moonlight Sonata", composerArtist = "Beethoven", tags = listOf("recital")),
        song("2", "Clair de Lune", composerArtist = "Debussy", arranger = "Hough", tags = listOf("recital", "sight-reading")),
        song("3", "Fur Elise", composerArtist = "Beethoven"),
        song("4", "Arabesque No. 1", composerArtist = "Debussy", tags = listOf("Sight-Reading")),
    )

    @Test
    fun `blank query returns the full list unchanged`() {
        assertEquals(songs, filterSongs(songs, ""))
    }

    @Test
    fun `whitespace-only query returns the full list unchanged`() {
        assertEquals(songs, filterSongs(songs, "   "))
    }

    @Test
    fun `matches title case-insensitively`() {
        val result = filterSongs(songs, "moonlight")
        assertEquals(listOf("Moonlight Sonata"), result.map { it.title })
    }

    @Test
    fun `matches partial title substring`() {
        val result = filterSongs(songs, "elise")
        assertEquals(listOf("Fur Elise"), result.map { it.title })
    }

    @Test
    fun `matches composer and returns all matching songs`() {
        val result = filterSongs(songs, "Debussy")
        assertEquals(setOf("Clair de Lune", "Arabesque No. 1"), result.map { it.title }.toSet())
    }

    @Test
    fun `matches arranger`() {
        val result = filterSongs(songs, "hough")
        assertEquals(listOf("Clair de Lune"), result.map { it.title })
    }

    @Test
    fun `query is trimmed before matching`() {
        val result = filterSongs(songs, "  beethoven  ")
        assertEquals(setOf("Moonlight Sonata", "Fur Elise"), result.map { it.title }.toSet())
    }

    @Test
    fun `no match returns an empty list`() {
        assertTrue(filterSongs(songs, "Mozart").isEmpty())
    }

    @Test
    fun `filtering composes with grouping`() {
        val filtered = filterSongs(songs, "Debussy")
        val groups = groupSongs(filtered, RepertoireSortMode.ALPHABETICAL)
        assertEquals(1, groups.size)
        assertEquals(setOf("Clair de Lune", "Arabesque No. 1"), groups[0].songs.map { it.title }.toSet())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M35c: tag filter (AND semantics)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `empty selectedTags returns the full list unchanged`() {
        assertEquals(songs, filterSongs(songs, "", selectedTags = emptySet()))
    }

    @Test
    fun `single tag narrows to songs carrying that tag`() {
        val result = filterSongs(songs, "", selectedTags = setOf("recital"))
        assertEquals(setOf("Moonlight Sonata", "Clair de Lune"), result.map { it.title }.toSet())
    }

    @Test
    fun `multiple selected tags require ALL of them (AND, not OR)`() {
        val result = filterSongs(songs, "", selectedTags = setOf("recital", "sight-reading"))
        assertEquals(listOf("Clair de Lune"), result.map { it.title })
    }

    @Test
    fun `tag matching is case-insensitive`() {
        val result = filterSongs(songs, "", selectedTags = setOf("SIGHT-READING"))
        assertEquals(setOf("Clair de Lune", "Arabesque No. 1"), result.map { it.title }.toSet())
    }

    @Test
    fun `tag filter combines with search query`() {
        val result = filterSongs(songs, "Debussy", selectedTags = setOf("recital"))
        assertEquals(listOf("Clair de Lune"), result.map { it.title })
    }

    @Test
    fun `an unused tag yields an empty list`() {
        assertTrue(filterSongs(songs, "", selectedTags = setOf("wedding")).isEmpty())
    }
}
