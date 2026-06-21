package com.glissanki.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.SongEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PracticeLogDaoTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var songDao: com.glissanki.data.db.dao.SongDao
    private lateinit var dao: com.glissanki.data.db.dao.PracticeLogDao

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()
        songDao = db.songDao()
        dao = db.practiceLogDao()
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun song(id: String = "s1") = SongEntity(
        id = id,
        title = "Test Song",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = 1,
        needsMoreFrequentPractice = false,
        status = "ACTIVE",
        createdAt = 1000L,
        updatedAt = 1000L,
        retiredAt = null,
    )

    private fun log(
        id: String = "l1",
        songId: String = "s1",
        practiceDate: String = "2026-06-21",
        durationMinutes: Int = 25,
        rating: String = "NORMAL",
    ) = PracticeLogEntity(
        id = id,
        songId = songId,
        startedAt = 2000L,
        completedAt = 3500L,
        practiceDate = practiceDate,
        durationMinutes = durationMinutes,
        rating = rating,
        notes = "",
        masteryLevelBefore = 1,
        masteryLevelAfter = 1,
        wasScheduled = true,
        scheduledTaskId = null,
        createdAt = 2000L,
        updatedAt = 2000L,
    )

    @Test
    fun insertAndGetById() = runTest {
        songDao.insert(song())
        dao.insert(log())
        val result = dao.getById("l1")
        assertNotNull(result)
        assertEquals("s1", result!!.songId)
    }

    @Test
    fun getByIdReturnsNullWhenMissing() = runTest {
        val result = dao.getById("nonexistent")
        assertNull(result)
    }

    @Test
    fun updateChangesRatingAndNotes() = runTest {
        songDao.insert(song())
        dao.insert(log())
        val updated = log(rating = "EASY").copy(notes = "Great session")
        dao.update(updated)
        val result = dao.getById("l1")
        assertEquals("EASY", result!!.rating)
        assertEquals("Great session", result.notes)
    }

    @Test
    fun deleteRemovesRecord() = runTest {
        songDao.insert(song())
        dao.insert(log())
        dao.delete(log())
        val result = dao.getById("l1")
        assertNull(result)
    }

    @Test
    fun observeByDateReturnsCorrectLogs() = runTest {
        songDao.insert(song())
        dao.insert(log(id = "l1", practiceDate = "2026-06-21"))
        dao.insert(log(id = "l2", practiceDate = "2026-06-20"))
        val logs = dao.observeByDate("2026-06-21").first()
        assertEquals(1, logs.size)
        assertEquals("l1", logs[0].id)
    }

    @Test
    fun observeBySongReturnsCorrectLogs() = runTest {
        songDao.insert(song(id = "s1"))
        songDao.insert(song(id = "s2"))
        dao.insert(log(id = "l1", songId = "s1"))
        dao.insert(log(id = "l2", songId = "s2"))
        val logs = dao.observeBySong("s1").first()
        assertEquals(1, logs.size)
        assertEquals("l1", logs[0].id)
    }

    @Test
    fun totalMinutesBySongSumsCorrectly() = runTest {
        songDao.insert(song())
        dao.insert(log(id = "l1", durationMinutes = 25))
        dao.insert(log(id = "l2", durationMinutes = 30))
        val total = dao.totalMinutesBySong("s1")
        assertEquals(55, total)
    }

    @Test
    fun countBySongCountsCorrectly() = runTest {
        songDao.insert(song())
        dao.insert(log(id = "l1"))
        dao.insert(log(id = "l2"))
        val count = dao.countBySong("s1")
        assertEquals(2, count)
    }

    @Test
    fun getMostRecentBySongReturnsLatest() = runTest {
        songDao.insert(song())
        dao.insert(log(id = "l1").copy(completedAt = 1000L))
        dao.insert(log(id = "l2").copy(completedAt = 2000L))
        val recent = dao.getMostRecentBySong("s1")
        assertEquals("l2", recent!!.id)
    }

    @Test
    fun cascadeDeleteWithSong() = runTest {
        songDao.insert(song())
        dao.insert(log())
        songDao.delete(song())
        val result = dao.getById("l1")
        assertNull(result)
    }
}
