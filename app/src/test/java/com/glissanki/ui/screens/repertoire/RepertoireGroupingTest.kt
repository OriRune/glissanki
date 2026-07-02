package com.glissanki.ui.screens.repertoire

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * JVM unit tests for [groupSongs].
 *
 * The grouping logic is a pure function with no Android or Compose dependency.
 */
class RepertoireGroupingTest {

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun song(
        id: String,
        title: String,
        composerArtist: String = "Bach",
        difficulty: Int = 3,
        masteryLevel: MasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
    ) = Song(
        id = id,
        title = title,
        composerArtist = composerArtist,
        arranger = "",
        instrument = "Piano",
        difficulty = difficulty,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private val songs = listOf(
        song("1", "Zombie", composerArtist = "The Cranberries",  difficulty = 2, masteryLevel = MasteryLevel.MAINTENANCE_ONLY),
        song("2", "Arabesque", composerArtist = "Debussy",        difficulty = 3, masteryLevel = MasteryLevel.NEW_UNFAMILIAR),
        song("3", "Moonlight", composerArtist = "Beethoven",      difficulty = 4, masteryLevel = MasteryLevel.FROM_MEMORY),
        song("4", "Gymnopedie", composerArtist = "Satie",         difficulty = 1, masteryLevel = MasteryLevel.NEW_UNFAMILIAR),
        song("5", "Fur Elise",  composerArtist = "Beethoven",     difficulty = 4, masteryLevel = MasteryLevel.PERFORMANCE_READY),
        song("6", "Clair de Lune", composerArtist = "Debussy",    difficulty = 5, masteryLevel = MasteryLevel.MAINTENANCE_ONLY),
    )

    // ── ALPHABETICAL ─────────────────────────────────────────────────────────

    @Test
    fun `ALPHABETICAL returns single group with null header`() {
        val groups = groupSongs(songs, RepertoireSortMode.ALPHABETICAL)
        assertEquals(1, groups.size)
        assertNull(groups[0].header)
    }

    @Test
    fun `ALPHABETICAL sorts songs by title case-insensitively`() {
        val groups = groupSongs(songs, RepertoireSortMode.ALPHABETICAL)
        val titles = groups[0].songs.map { it.title }
        assertEquals(listOf("Arabesque", "Clair de Lune", "Fur Elise", "Gymnopedie", "Moonlight", "Zombie"), titles)
    }

    @Test
    fun `ALPHABETICAL contains all songs`() {
        val groups = groupSongs(songs, RepertoireSortMode.ALPHABETICAL)
        assertEquals(songs.size, groups[0].songs.size)
    }

    // ── BY_MASTERY ───────────────────────────────────────────────────────────

    @Test
    fun `BY_MASTERY groups are ordered by mastery level ascending`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_MASTERY)
        val levels = groups.map { group ->
            group.songs.first().masteryLevel.level
        }
        assertEquals(levels, levels.sorted())
    }

    @Test
    fun `BY_MASTERY headers are mastery level labels`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_MASTERY)
        groups.forEach { group ->
            assertEquals(group.songs.first().masteryLevel.label, group.header)
        }
    }

    @Test
    fun `BY_MASTERY songs within a group are sorted by title`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_MASTERY)
        val maintenanceGroup = groups.first { it.songs.first().masteryLevel == MasteryLevel.MAINTENANCE_ONLY }
        val titles = maintenanceGroup.songs.map { it.title }
        assertEquals(listOf("Clair de Lune", "Zombie"), titles)
    }

    // ── BY_COMPOSER ──────────────────────────────────────────────────────────

    @Test
    fun `BY_COMPOSER groups are ordered alphabetically by composer name`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_COMPOSER)
        val composers = groups.map { it.header!! }
        assertEquals(composers, composers.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it }))
    }

    @Test
    fun `BY_COMPOSER songs within a group are sorted by title`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_COMPOSER)
        val beethovenGroup = groups.first { it.header == "Beethoven" }
        val titles = beethovenGroup.songs.map { it.title }
        assertEquals(listOf("Fur Elise", "Moonlight"), titles)
    }

    @Test
    fun `BY_COMPOSER blank composer maps to Unknown group`() {
        val songsWithBlank = songs + song("7", "Anonymous Piece", composerArtist = "")
        val groups = groupSongs(songsWithBlank, RepertoireSortMode.BY_COMPOSER)
        val unknownGroup = groups.firstOrNull { it.header == "Unknown" }
        assertEquals(1, unknownGroup?.songs?.size)
        assertEquals("Anonymous Piece", unknownGroup?.songs?.get(0)?.title)
    }

    // ── BY_DIFFICULTY ────────────────────────────────────────────────────────

    @Test
    fun `BY_DIFFICULTY groups are ordered by difficulty ascending`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_DIFFICULTY)
        val diffs = groups.map { it.songs.first().difficulty }
        assertEquals(diffs, diffs.sorted())
    }

    @Test
    fun `BY_DIFFICULTY headers are Difficulty N strings`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_DIFFICULTY)
        groups.forEach { group ->
            assertEquals("Difficulty ${group.songs.first().difficulty}", group.header)
        }
    }

    @Test
    fun `BY_DIFFICULTY songs within a group are sorted by title`() {
        val groups = groupSongs(songs, RepertoireSortMode.BY_DIFFICULTY)
        val diff4Group = groups.first { it.songs.first().difficulty == 4 }
        val titles = diff4Group.songs.map { it.title }
        assertEquals(listOf("Fur Elise", "Moonlight"), titles)
    }

    // ── Edge cases ───────────────────────────────────────────────────────────

    @Test
    fun `empty song list returns single empty group in ALPHABETICAL mode`() {
        val groups = groupSongs(emptyList(), RepertoireSortMode.ALPHABETICAL)
        assertEquals(1, groups.size)
        assertTrue(groups[0].songs.isEmpty())
    }

    @Test
    fun `empty song list returns no groups in BY_MASTERY mode`() {
        val groups = groupSongs(emptyList(), RepertoireSortMode.BY_MASTERY)
        assertTrue(groups.isEmpty())
    }
}
