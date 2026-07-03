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
    )

    private val songs = listOf(
        song("1", "Moonlight Sonata", composerArtist = "Beethoven"),
        song("2", "Clair de Lune", composerArtist = "Debussy", arranger = "Hough"),
        song("3", "Fur Elise", composerArtist = "Beethoven"),
        song("4", "Arabesque No. 1", composerArtist = "Debussy"),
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
}
