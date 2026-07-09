package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SongStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Instrumented tests for [SongRepository].
 *
 * Uses an in-memory Room database (no file I/O) and injects a fixed [Instant] and a
 * counter-based id provider so every test is fully deterministic.
 */
@RunWith(AndroidJUnit4::class)
class SongRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: SongRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()

        idCounter = 0
        repo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // createSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createSong_insertsActiveSong() = runTest {
        val id = repo.createSong(
            title = "Moonlight Sonata",
            composerArtist = "Beethoven",
            instrument = "Piano",
            difficulty = 5,
        )
        val song = repo.getSong(id)
        assertNotNull(song)
        assertEquals("Moonlight Sonata", song!!.title)
        assertEquals(SongStatus.ACTIVE, song.status)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, song.masteryLevel)
        assertEquals(fixedNow, song.createdAt)
        assertNull(song.retiredAt)
    }

    @Test
    fun createSong_returnsGeneratedId() = runTest {
        val id = repo.createSong("Für Elise", "Beethoven", "Piano", 3)
        assertEquals("id-1", id)
    }

    @Test
    fun createSong_withCustomMasteryLevel() = runTest {
        val id = repo.createSong("Waltz", "Chopin", "Piano", 4, MasteryLevel.FROM_MEMORY)
        assertEquals(MasteryLevel.FROM_MEMORY, repo.getSong(id)!!.masteryLevel)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // observeActiveSongs / observeRetiredSongs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun observeActiveSongs_emitsInsertedSong() = runTest {
        repo.createSong("Nocturne", "Chopin", "Piano", 6)
        val songs = repo.observeActiveSongs.first()
        assertEquals(1, songs.size)
        assertEquals("Nocturne", songs[0].title)
    }

    @Test
    fun observeRetiredSongs_emptyInitially() = runTest {
        repo.createSong("Nocturne", "Chopin", "Piano", 6)
        assertTrue(repo.observeRetiredSongs.first().isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // updateSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun updateSong_changesFields() = runTest {
        val id = repo.createSong("Old Title", "Composer", "Guitar", 3)
        val song = repo.getSong(id)!!
        // Use the data class copy() to change title and difficulty, then save.
        repo.updateSong(song.copy(title = "New Title", difficulty = 7))
        val updated = repo.getSong(id)!!
        assertEquals("New Title", updated.title)
        assertEquals(7, updated.difficulty)
    }

    @Test
    fun updateSong_withMasteryChange_writesMasteryHistory() = runTest {
        val id = repo.createSong("Sonata", "Bach", "Guitar", 3)
        val song = repo.getSong(id)!!

        // Inject a distinct timestamp for the update so we can verify changedAt independently.
        val laterNow = Instant.ofEpochMilli(2_000_000L)
        val repoLater = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { laterNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
        repoLater.updateSong(song.copy(masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE))

        val history = db.masteryHistoryDao().getBySong(id)
        assertEquals(1, history.size)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, history[0].oldLevel)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, history[0].newLevel)
        assertEquals("MANUAL_SONG_DETAIL_CHANGE", history[0].source)
        assertNull(history[0].practiceLogId)
    }

    @Test
    fun updateSong_withoutMasteryChange_doesNotWriteHistory() = runTest {
        val id = repo.createSong("Sonata", "Bach", "Guitar", 3)
        val song = repo.getSong(id)!!
        // Change title only — mastery stays the same.
        repo.updateSong(song.copy(title = "Updated Title"))
        assertTrue(db.masteryHistoryDao().getBySong(id).isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // retireSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun retireSong_changesStatusToRetired() = runTest {
        val id = repo.createSong("Waltz", "Chopin", "Piano", 4)
        repo.retireSong(id)
        val song = repo.getSong(id)!!
        assertEquals(SongStatus.RETIRED, song.status)
        assertEquals(fixedNow, song.retiredAt)
    }

    @Test
    fun retireSong_removesFromActive_appearsInRetired() = runTest {
        val id = repo.createSong("Waltz", "Chopin", "Piano", 4)
        repo.retireSong(id)
        assertTrue(repo.observeActiveSongs.first().none { it.id == id })
        assertTrue(repo.observeRetiredSongs.first().any { it.id == id })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // restoreSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun restoreSong_changesStatusBackToActive() = runTest {
        val id = repo.createSong("Waltz", "Chopin", "Piano", 4)
        repo.retireSong(id)
        repo.restoreSong(id)
        val song = repo.getSong(id)!!
        assertEquals(SongStatus.ACTIVE, song.status)
        assertNull(song.retiredAt)
    }

    @Test
    fun restoreSong_appearsInActiveSongs() = runTest {
        val id = repo.createSong("Waltz", "Chopin", "Piano", 4)
        repo.retireSong(id)
        repo.restoreSong(id)
        assertTrue(repo.observeActiveSongs.first().any { it.id == id })
        assertTrue(repo.observeRetiredSongs.first().none { it.id == id })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // deleteSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deleteSong_removesFromDatabase() = runTest {
        val id = repo.createSong("Nocturne", "Chopin", "Piano", 5)
        repo.deleteSong(id)
        assertNull(repo.getSong(id))
        assertTrue(repo.observeActiveSongs.first().none { it.id == id })
    }

    @Test
    fun deleteSong_nonexistentId_doesNotCrash() = runTest {
        repo.deleteSong("does-not-exist")
        // Should complete without throwing
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tags (M35c)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createSong_withTags_reflectsInObserveSongAndActiveSongs() = runTest {
        val id = repo.createSong(
            title = "Moonlight Sonata",
            composerArtist = "Beethoven",
            instrument = "Piano",
            difficulty = 5,
            tags = listOf("recital", "sight-reading"),
        )

        val viaGetSong = repo.observeSong(id).first()
        assertEquals(setOf("recital", "sight-reading"), viaGetSong?.tags?.toSet())

        val viaActive = repo.observeActiveSongs.first().first { it.id == id }
        assertEquals(setOf("recital", "sight-reading"), viaActive.tags.toSet())
    }

    @Test
    fun createSong_normalizesTags_trimAndDedupe() = runTest {
        val id = repo.createSong(
            title = "Waltz", composerArtist = "Chopin", instrument = "Piano", difficulty = 3,
            tags = listOf("  Recital  ", "recital", "gig", ""),
        )
        // observeSong's tags come back ORDER BY tag COLLATE NOCASE (alphabetical), not insertion
        // order — assert membership/count rather than a specific order.
        val tags = repo.observeSong(id).first()!!.tags
        assertEquals(2, tags.size)
        assertEquals(setOf("Recital", "gig"), tags.toSet())
    }

    @Test
    fun setSongTags_replacesPreviousSet() = runTest {
        val id = repo.createSong(
            title = "Nocturne", composerArtist = "Chopin", instrument = "Piano", difficulty = 4,
            tags = listOf("recital"),
        )
        repo.setSongTags(id, listOf("gig", "wedding"))
        val tags = repo.observeSong(id).first()!!.tags
        assertEquals(setOf("gig", "wedding"), tags.toSet())
        assertTrue("recital" !in tags)
    }

    @Test
    fun setSongTags_emptyList_clearsAllTags() = runTest {
        val id = repo.createSong(
            title = "Nocturne", composerArtist = "Chopin", instrument = "Piano", difficulty = 4,
            tags = listOf("recital"),
        )
        repo.setSongTags(id, emptyList())
        assertTrue(repo.observeSong(id).first()!!.tags.isEmpty())
    }

    @Test
    fun setSongTags_doesNotAffectOtherSongsTags() = runTest {
        val id1 = repo.createSong("A", "C", "Piano", 3, tags = listOf("recital"))
        val id2 = repo.createSong("B", "C", "Piano", 3, tags = listOf("gig"))
        repo.setSongTags(id1, listOf("wedding"))
        assertEquals(listOf("wedding"), repo.observeSong(id1).first()!!.tags)
        assertEquals(listOf("gig"), repo.observeSong(id2).first()!!.tags)
    }

    @Test
    fun deleteSong_cascadeDeletesItsTagRows() = runTest {
        val id = repo.createSong(
            title = "Nocturne", composerArtist = "Chopin", instrument = "Piano", difficulty = 4,
            tags = listOf("recital"),
        )
        repo.deleteSong(id)
        assertTrue(repo.observeDistinctTags.first().isEmpty())
    }

    @Test
    fun observeDistinctTags_dedupesAcrossSongsCaseInsensitively() = runTest {
        repo.createSong("A", "C", "Piano", 3, tags = listOf("Recital"))
        repo.createSong("B", "C", "Piano", 3, tags = listOf("recital", "gig"))
        val distinct = repo.observeDistinctTags.first()
        assertEquals(2, distinct.size)
        assertTrue(distinct.any { it.equals("recital", ignoreCase = true) })
        assertTrue(distinct.any { it.equals("gig", ignoreCase = true) })
    }

    @Test
    fun observeDistinctTags_emptyWhenNoSongsTagged() = runTest {
        repo.createSong("A", "C", "Piano", 3)
        assertTrue(repo.observeDistinctTags.first().isEmpty())
    }
}
