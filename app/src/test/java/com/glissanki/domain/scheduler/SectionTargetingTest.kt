package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [SectionTargeting] — the core of M37b's acceptance criterion: "a song with
 * three sections at L2/L2/L5 gets its weak sections scheduled preferentially."
 */
class SectionTargetingTest {

    private fun song(
        id: String = "s1",
        masteryLevel: MasteryLevel = MasteryLevel.LEARNING_SECTIONS,
    ) = Song(
        id = id,
        title = "Test Song",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
        dateAdded = LocalDate.of(2026, 1, 1),
    )

    private fun section(
        id: String,
        songId: String = "s1",
        masteryLevel: MasteryLevel,
        displayOrder: Int,
    ) = Section(
        id = id,
        songId = songId,
        name = "Section $id",
        masteryLevel = masteryLevel,
        displayOrder = displayOrder,
        isRetired = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    @Test
    fun `splits the slot evenly between sections tied at the lowest mastery level`() {
        // Spec's own example: L2/L2/L5 — the two L2 sections split the slot, L5 gets nothing.
        val weak1 = section("sec-1", masteryLevel = MasteryLevel.LEARNING_SECTIONS, displayOrder = 0)
        val weak2 = section("sec-2", masteryLevel = MasteryLevel.LEARNING_SECTIONS, displayOrder = 1)
        val strong = section("sec-3", masteryLevel = MasteryLevel.FROM_MEMORY, displayOrder = 2)

        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.LEARNING_SECTIONS),
            sections = listOf(weak1, weak2, strong),
            totalMinutes = 24,
        )

        assertEquals(2, result.size)
        assertEquals(setOf("sec-1", "sec-2"), result.map { it.sectionId }.toSet())
        assertTrue("sec-3 (the L5 section) must not be named this slot", result.none { it.sectionId == "sec-3" })
        assertEquals(24, result.sumOf { it.allocatedMinutes })
        assertTrue(result.all { it.allocatedMinutes == 12 })
        assertEquals("s1", result[0].songId)
    }

    @Test
    fun `remainder minutes go to earlier sections by displayOrder`() {
        val weak1 = section("sec-1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 0)
        val weak2 = section("sec-2", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 1)
        val weak3 = section("sec-3", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 2)

        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.NEW_UNFAMILIAR),
            sections = listOf(weak2, weak3, weak1), // deliberately out of displayOrder
            totalMinutes = 25,
        )

        assertEquals(25, result.sumOf { it.allocatedMinutes })
        val bySectionId = result.associateBy { it.sectionId }
        assertEquals(9, bySectionId.getValue("sec-1").allocatedMinutes)
        assertEquals(8, bySectionId.getValue("sec-2").allocatedMinutes)
        assertEquals(8, bySectionId.getValue("sec-3").allocatedMinutes)
    }

    @Test
    fun `a single weakest section gets the whole slot`() {
        val onlySection = section("sec-1", masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE, displayOrder = 0)

        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE),
            sections = listOf(onlySection),
            totalMinutes = 25,
        )

        assertEquals(1, result.size)
        assertEquals("sec-1", result[0].sectionId)
        assertEquals(25, result[0].allocatedMinutes)
    }

    @Test
    fun `returns empty when the song has no sections`() {
        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.NEW_UNFAMILIAR),
            sections = emptyList(),
            totalMinutes = 25,
        )

        assertTrue(result.isEmpty())
    }

    @Test
    fun `returns empty when the song is past acquisition, even with sections`() {
        val section = section("sec-1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 0)

        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.FROM_MEMORY), // L5 — past acquisition
            sections = listOf(section),
            totalMinutes = 25,
        )

        assertTrue(result.isEmpty())
    }

    @Test
    fun `a song exactly at the acquisition boundary (L4) still targets sections`() {
        val section = section("sec-1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR, displayOrder = 0)

        val result = SectionTargeting.selectSectionAllocations(
            song(masteryLevel = MasteryLevel.AT_TEMPO_WITH_REFERENCE), // L4 — last acquisition level
            sections = listOf(section),
            totalMinutes = 25,
        )

        assertEquals(1, result.size)
    }
}
