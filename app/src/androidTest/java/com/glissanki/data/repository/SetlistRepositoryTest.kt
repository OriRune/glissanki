package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Instrumented tests for [SetlistRepository] (M35d).
 *
 * Uses an in-memory Room database and injects a fixed [Instant] and a counter-based id
 * provider so every test is fully deterministic — mirrors [SongRepositoryTest]'s harness.
 * Songs are created via a co-located [SongRepository] instance so setlist membership tests
 * exercise the real cross-table FK/cascade behavior, not a stub.
 */
@RunWith(AndroidJUnit4::class)
class SetlistRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: SetlistRepository
    private lateinit var songRepo: SongRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()

        idCounter = 0
        repo = SetlistRepository(
            setlistDao = db.setlistDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "song-${++idCounter}" },
            database = db,
        )
    }

    @After
    fun tearDown() { db.close() }

    private suspend fun createSong(title: String = "Test Song") = songRepo.createSong(
        title = title,
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // createSetlist / renameSetlist / deleteSetlist
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun createSetlist_insertsEmptySetlist() = runTest {
        val id = repo.createSetlist("Autumn Recital")
        val setlist = repo.observeSetlist(id).first()
        assertEquals("Autumn Recital", setlist?.name)
        assertTrue(setlist?.songs.orEmpty().isEmpty())
    }

    @Test
    fun createSetlist_appearsInObserveSetlists() = runTest {
        repo.createSetlist("Autumn Recital")
        val all = repo.observeSetlists().first()
        assertEquals(1, all.size)
        assertEquals("Autumn Recital", all[0].name)
    }

    @Test
    fun renameSetlist_updatesName() = runTest {
        val id = repo.createSetlist("Old Name")
        repo.renameSetlist(id, "New Name")
        assertEquals("New Name", repo.observeSetlist(id).first()?.name)
    }

    @Test
    fun renameSetlist_nonExistentId_isNoOp() = runTest {
        // Must not throw even though no setlist with this id exists.
        repo.renameSetlist("nope", "New Name")
    }

    @Test
    fun deleteSetlist_removesIt() = runTest {
        val id = repo.createSetlist("Autumn Recital")
        repo.deleteSetlist(id)
        assertNull(repo.observeSetlist(id).first())
    }

    @Test
    fun deleteSetlist_cascadeDeletesItsSongRows() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val songId = createSong()
        repo.addSongToSetlist(setlistId, songId)

        repo.deleteSetlist(setlistId)

        assertTrue(repo.observeSetlistsForSong(songId).first().isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // addSongToSetlist / removeSongFromSetlist
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addSongToSetlist_appendsAtEnd() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")

        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val setlist = repo.observeSetlist(setlistId).first()!!
        assertEquals(listOf(s1, s2), setlist.songs.map { it.songId })
        assertEquals(0, setlist.songs[0].displayOrder)
        assertEquals(1, setlist.songs[1].displayOrder)
    }

    @Test
    fun addSongToSetlist_duplicateIsIgnored() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val songId = createSong()

        repo.addSongToSetlist(setlistId, songId)
        repo.addSongToSetlist(setlistId, songId)

        assertEquals(1, repo.observeSetlist(setlistId).first()!!.songs.size)
    }

    @Test
    fun removeSongFromSetlist_removesOnlyThatSong() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        repo.removeSongFromSetlist(setlistId, s1)

        val remaining = repo.observeSetlist(setlistId).first()!!.songs.map { it.songId }
        assertEquals(listOf(s2), remaining)
    }

    @Test
    fun deleteSong_cascadeRemovesItFromSetlists() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val songId = createSong()
        repo.addSongToSetlist(setlistId, songId)

        songRepo.deleteSong(songId)

        assertTrue(repo.observeSetlist(setlistId).first()!!.songs.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // setSetlistSongs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun setSetlistSongs_replacesMembershipAndOrder() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        val s3 = createSong("Third")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        repo.setSetlistSongs(setlistId, listOf(s3, s1))

        val songs = repo.observeSetlist(setlistId).first()!!.songs
        assertEquals(listOf(s3, s1), songs.map { it.songId })
        assertEquals(0, songs[0].displayOrder)
        assertEquals(1, songs[1].displayOrder)
    }

    @Test
    fun setSetlistSongs_emptyList_clearsMembership() = runTest {
        val setlistId = repo.createSetlist("Autumn Recital")
        val songId = createSong()
        repo.addSongToSetlist(setlistId, songId)

        repo.setSetlistSongs(setlistId, emptyList())

        assertTrue(repo.observeSetlist(setlistId).first()!!.songs.isEmpty())
    }

    @Test
    fun setSetlistSongs_doesNotAffectOtherSetlists() = runTest {
        val setlist1 = repo.createSetlist("First")
        val setlist2 = repo.createSetlist("Second")
        val songId = createSong()
        repo.addSongToSetlist(setlist1, songId)
        repo.addSongToSetlist(setlist2, songId)

        repo.setSetlistSongs(setlist1, emptyList())

        assertTrue(repo.observeSetlist(setlist1).first()!!.songs.isEmpty())
        assertEquals(1, repo.observeSetlist(setlist2).first()!!.songs.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // observeSetlistsForSong (reverse lookup)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun observeSetlistsForSong_returnsOnlySetlistsContainingIt() = runTest {
        val setlist1 = repo.createSetlist("First")
        val setlist2 = repo.createSetlist("Second")
        val songId = createSong()
        repo.addSongToSetlist(setlist1, songId)

        val forSong = repo.observeSetlistsForSong(songId).first()

        assertEquals(1, forSong.size)
        assertEquals("First", forSong[0].name)
    }

    @Test
    fun observeSetlistsForSong_emptyWhenSongInNoSetlists() = runTest {
        val songId = createSong()
        assertTrue(repo.observeSetlistsForSong(songId).first().isEmpty())
    }
}
