package com.glissanki.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.entities.SongEntity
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

@RunWith(AndroidJUnit4::class)
class SongDaoTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var dao: com.glissanki.data.db.dao.SongDao

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = db.songDao()
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun song(
        id: String = "1",
        title: String = "Moonlight Sonata",
        status: String = "ACTIVE",
        masteryLevel: Int = 1,
        difficulty: Int = 3,
    ) = SongEntity(
        id = id,
        title = title,
        composerArtist = "Beethoven",
        instrument = "Piano",
        difficulty = difficulty,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = status,
        createdAt = 1000L,
        updatedAt = 1000L,
        retiredAt = null,
    )

    @Test
    fun insertAndGetById() = runTest {
        dao.insert(song())
        val result = dao.getById("1")
        assertNotNull(result)
        assertEquals("Moonlight Sonata", result!!.title)
    }

    @Test
    fun getByIdReturnsNullWhenMissing() = runTest {
        val result = dao.getById("nonexistent")
        assertNull(result)
    }

    @Test
    fun updateChangesFields() = runTest {
        dao.insert(song())
        val updated = song(title = "Für Elise", masteryLevel = 3)
        dao.update(updated)
        val result = dao.getById("1")
        assertEquals("Für Elise", result!!.title)
        assertEquals(3, result.masteryLevel)
    }

    @Test
    fun deleteRemovesRecord() = runTest {
        dao.insert(song())
        dao.delete(song())
        val result = dao.getById("1")
        assertNull(result)
    }

    @Test
    fun observeActiveEmitsOnlyActiveSongs() = runTest {
        dao.insert(song(id = "1", status = "ACTIVE"))
        dao.insert(song(id = "2", status = "RETIRED"))
        val active = dao.observeByStatus("ACTIVE").first()
        assertEquals(1, active.size)
        assertEquals("1", active[0].id)
    }

    @Test
    fun observeRetiredEmitsOnlyRetiredSongs() = runTest {
        dao.insert(song(id = "1", status = "ACTIVE"))
        dao.insert(song(id = "2", status = "RETIRED"))
        val retired = dao.observeByStatus("RETIRED").first()
        assertEquals(1, retired.size)
        assertEquals("2", retired[0].id)
    }

    @Test
    fun observeActiveSortedAlphabetically() = runTest {
        dao.insert(song(id = "1", title = "Waltz"))
        dao.insert(song(id = "2", title = "Aria"))
        dao.insert(song(id = "3", title = "Nocturne"))
        val active = dao.observeByStatus("ACTIVE").first()
        assertEquals(listOf("Aria", "Nocturne", "Waltz"), active.map { it.title })
    }

    @Test
    fun getActiveReturnsActiveSongs() = runTest {
        dao.insert(song(id = "1", status = "ACTIVE"))
        dao.insert(song(id = "2", status = "RETIRED"))
        val active = dao.getByStatus("ACTIVE")
        assertEquals(1, active.size)
        assertEquals("ACTIVE", active[0].status)
    }

    @Test
    fun insertMultipleSongsAndQueryAll() = runTest {
        dao.insert(song(id = "1", title = "A"))
        dao.insert(song(id = "2", title = "B"))
        dao.insert(song(id = "3", title = "C"))
        val all = dao.observeAll().first()
        assertEquals(3, all.size)
    }

    @Test
    fun retireSongUpdatesStatus() = runTest {
        dao.insert(song(id = "1", status = "ACTIVE"))
        val retired = song(id = "1", status = "RETIRED")
        dao.update(retired)
        val active = dao.observeByStatus("ACTIVE").first()
        assertTrue(active.isEmpty())
        val retiredList = dao.observeByStatus("RETIRED").first()
        assertEquals(1, retiredList.size)
    }
}
