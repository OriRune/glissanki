package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * JVM unit tests for the pure helpers in MasteryLevelIndicator.kt.
 *
 * [masteryAlpha] and [aggregateMasteryLevel] have no Compose or Android dependency
 * so they run on the JVM directly.
 */
class MasteryLevelIndicatorTest {

    // ── masteryAlpha ─────────────────────────────────────────────────────────

    @Test
    fun `masteryAlpha level 1 returns lowest alpha`() {
        assertTrue(masteryAlpha(1) < masteryAlpha(2))
    }

    @Test
    fun `masteryAlpha level 7 returns full opacity`() {
        assertEquals(1.0f, masteryAlpha(7), 0.001f)
    }

    @Test
    fun `masteryAlpha values increase monotonically across levels 1 to 7`() {
        val alphas = (1..7).map { masteryAlpha(it) }
        for (i in 0 until alphas.size - 1) {
            assertTrue(
                "Alpha at level ${i + 2} should be greater than at level ${i + 1}",
                alphas[i + 1] > alphas[i],
            )
        }
    }

    // ── aggregateMasteryLevel ─────────────────────────────────────────────────

    private fun song(masteryLevel: MasteryLevel) = Song(
        id = masteryLevel.name,
        title = masteryLevel.label,
        composerArtist = "",
        arranger = "",
        instrument = "",
        difficulty = 1,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    @Test
    fun `aggregateMasteryLevel returns null for empty list`() {
        assertNull(emptyList<Song>().aggregateMasteryLevel())
    }

    @Test
    fun `aggregateMasteryLevel returns single song level`() {
        val songs = listOf(song(MasteryLevel.FROM_MEMORY))
        assertEquals(MasteryLevel.FROM_MEMORY, songs.aggregateMasteryLevel())
    }

    @Test
    fun `aggregateMasteryLevel returns lowest level in a mixed list`() {
        val songs = listOf(
            song(MasteryLevel.PERFORMANCE_READY),
            song(MasteryLevel.NEW_UNFAMILIAR),
            song(MasteryLevel.FROM_MEMORY),
        )
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, songs.aggregateMasteryLevel())
    }

    // ── masteryEmoji ──────────────────────────────────────────────────────────

    @Test
    fun `masteryEmoji returns distinct glyph per level for moon style`() {
        val glyphs = (1..7).map { masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, it) }
        assertEquals(7, glyphs.distinct().size)
    }

    @Test
    fun `masteryEmoji returns distinct glyph per level for plant style`() {
        val glyphs = (1..7).map { masteryEmoji(MasteryIndicatorStyle.EMOJI_PLANT, it) }
        assertEquals(7, glyphs.distinct().size)
    }

    @Test
    fun `masteryEmoji returns distinct glyph per level for heat style`() {
        val glyphs = (1..7).map { masteryEmoji(MasteryIndicatorStyle.EMOJI_HEAT, it) }
        assertEquals(7, glyphs.distinct().size)
    }

    @Test
    fun `masteryEmoji clamps level below 1 to level 1`() {
        val atOne = masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, 1)
        val belowOne = masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, 0)
        assertEquals(atOne, belowOne)
    }

    @Test
    fun `masteryEmoji clamps level above 7 to level 7`() {
        val atSeven = masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, 7)
        val aboveSeven = masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, 99)
        assertEquals(atSeven, aboveSeven)
    }

    @Test
    fun `masteryEmoji three styles return different glyphs for same level`() {
        val moon  = masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, 1)
        val plant = masteryEmoji(MasteryIndicatorStyle.EMOJI_PLANT, 1)
        val heat  = masteryEmoji(MasteryIndicatorStyle.EMOJI_HEAT, 1)
        assertNotEquals(moon, plant)
        assertNotEquals(moon, heat)
        assertNotEquals(plant, heat)
    }
}
