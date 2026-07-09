package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented tests for [ScheduleRepository].
 *
 * Uses an in-memory Room database and injects fixed [Instant] / id providers for determinism.
 * Songs are also seeded so FK constraints on scheduled_task_songs are satisfied.
 */
@RunWith(AndroidJUnit4::class)
class ScheduleRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: ScheduleRepository
    private lateinit var songRepo: SongRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private val fixedNow2 = Instant.ofEpochMilli(2_000_000L)
    private var idCounter = 0

    private lateinit var songId1: String
    private lateinit var songId2: String

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()

        idCounter = 0
        val sharedNewId: () -> String = { "id-${++idCounter}" }

        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )
        repo = ScheduleRepository(
            scheduledTaskDao = db.scheduledTaskDao(),
            now = { fixedNow },
            database = db,
        )

        songId1 = songRepo.createSong("Song A", "Composer", "Piano", 3)
        songId2 = songRepo.createSong("Song B", "Composer", "Guitar", 4)
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // insertTask
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun insertTask_storesTaskAndSongs() = runTest {
        repo.insertTask(makeTask("t-test", LocalDate.of(2026, 6, 21)))
        val tasks = repo.getTasksForDate(LocalDate.of(2026, 6, 21))
        assertEquals(1, tasks.size)
        assertEquals("t-test", tasks[0].id)
        assertEquals(2, tasks[0].songs.size)
    }

    @Test
    fun insertTask_songsMaintainDisplayOrder() = runTest {
        repo.insertTask(makeTask("t-order", LocalDate.of(2026, 6, 21)))
        val songs = repo.getTasksForDate(LocalDate.of(2026, 6, 21))[0].songs
        assertEquals(0, songs[0].displayOrder)
        assertEquals(songId1, songs[0].songId)
        assertEquals(1, songs[1].displayOrder)
        assertEquals(songId2, songs[1].songId)
    }

    @Test
    fun insertTask_withNoSongs_succeeds() = runTest {
        val task = ScheduledTask(
            id = "t-empty",
            scheduledDate = LocalDate.of(2026, 6, 22),
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = false,
            isGrouped = false,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = emptyList(),
        )
        repo.insertTask(task)
        val result = repo.getTasksForDate(LocalDate.of(2026, 6, 22))
        assertEquals(1, result.size)
        assertTrue(result[0].songs.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // getTasksForDate / observeTasksForDate
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun getTasksForDate_returnsOnlyMatchingDate() = runTest {
        repo.insertTask(makeTask("t-21", LocalDate.of(2026, 6, 21)))
        repo.insertTask(makeTask("t-20", LocalDate.of(2026, 6, 20)))
        val tasks = repo.getTasksForDate(LocalDate.of(2026, 6, 21))
        assertEquals(1, tasks.size)
        assertEquals("t-21", tasks[0].id)
    }

    @Test
    fun observeTasksForDate_emitsInsertedTask() = runTest {
        repo.insertTask(makeTask("t-obs", LocalDate.of(2026, 6, 21)))
        val tasks = repo.observeTasksForDate(LocalDate.of(2026, 6, 21)).first()
        assertEquals(1, tasks.size)
        assertEquals("t-obs", tasks[0].id)
    }

    /**
     * M29 (report §3.3): before the `@Relation`/`@Transaction` fix, this Flow only watched
     * `scheduled_tasks` — a change to the join table alone (a task's song set) never
     * re-triggered it. Uses `runBlocking` (not `runTest`) because the assertion depends on a
     * genuine cross-thread Room invalidation callback, not virtual time.
     */
    @Test
    fun observeTasksForDate_reEmitsWhenOnlyTaskSongsChange() = runBlocking {
        val date = LocalDate.of(2026, 6, 21)
        repo.insertTask(makeTask("t-join", date))

        val emissions = mutableListOf<List<ScheduledTask>>()
        val job = launch {
            repo.observeTasksForDate(date).collect { emissions.add(it) }
        }

        withTimeout(5_000) { while (emissions.isEmpty()) kotlinx.coroutines.yield() }
        assertEquals(2, emissions[0][0].songs.size)

        db.scheduledTaskDao().deleteTaskSong(
            ScheduledTaskSongEntity(taskId = "t-join", songId = songId2, allocatedMinutes = 10, displayOrder = 1)
        )

        withTimeout(5_000) { while (emissions.size < 2) kotlinx.coroutines.yield() }
        assertEquals(1, emissions[1][0].songs.size)

        job.cancel()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Status transitions
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun markCompleted_updatesStatus() = runTest {
        repo.insertTask(makeTask("t-1", LocalDate.of(2026, 6, 21)))
        repo.markCompleted("t-1")
        val status = db.scheduledTaskDao().getTaskById("t-1")!!.status
        assertEquals("COMPLETED", status)
    }

    @Test
    fun markDeferred_updatesStatus() = runTest {
        repo.insertTask(makeTask("t-2", LocalDate.of(2026, 6, 21)))
        repo.markDeferred("t-2")
        assertEquals("DEFERRED", db.scheduledTaskDao().getTaskById("t-2")!!.status)
    }

    @Test
    fun markDeferred_thenMarkScheduled_restoresStatus() = runTest {
        repo.insertTask(makeTask("t-undo-defer", LocalDate.of(2026, 6, 21)))
        repo.markDeferred("t-undo-defer")
        assertEquals("DEFERRED", db.scheduledTaskDao().getTaskById("t-undo-defer")!!.status)
        repo.markScheduled("t-undo-defer")
        assertEquals("SCHEDULED", db.scheduledTaskDao().getTaskById("t-undo-defer")!!.status)
    }

    @Test
    fun markMissed_updatesStatus() = runTest {
        repo.insertTask(makeTask("t-3", LocalDate.of(2026, 6, 21)))
        repo.markMissed("t-3")
        assertEquals("MISSED", db.scheduledTaskDao().getTaskById("t-3")!!.status)
    }

    @Test
    fun markCancelled_updatesStatus() = runTest {
        repo.insertTask(makeTask("t-4", LocalDate.of(2026, 6, 21)))
        repo.markCancelled("t-4")
        assertEquals("CANCELLED", db.scheduledTaskDao().getTaskById("t-4")!!.status)
    }

    @Test
    fun markCompleted_nonexistentId_doesNotCrash() = runTest {
        repo.markCompleted("no-such-task")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // deletePendingForDate
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun deletePendingForDate_removesOnlyScheduledTasks() = runTest {
        val date = LocalDate.of(2026, 6, 21)
        repo.insertTask(makeTask("t-sched", date))
        repo.insertTask(makeTask("t-done", date))
        repo.markCompleted("t-done")

        repo.deletePendingForDate(date)

        val remaining = repo.getTasksForDate(date)
        assertEquals(1, remaining.size)
        assertEquals("t-done", remaining[0].id)
        assertEquals(ScheduledTaskStatus.COMPLETED, remaining[0].status)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // getFutureFrom
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun getFutureFrom_returnsTasksOnAndAfterDate() = runTest {
        repo.insertTask(makeTask("t-past", LocalDate.of(2026, 6, 19)))
        repo.insertTask(makeTask("t-today", LocalDate.of(2026, 6, 21)))
        repo.insertTask(makeTask("t-future", LocalDate.of(2026, 6, 22)))

        val future = repo.getFutureFrom(LocalDate.of(2026, 6, 21))
        val ids = future.map { it.id }.toSet()
        assertTrue("t-today" in ids)
        assertTrue("t-future" in ids)
        assertTrue("t-past" !in ids)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helper
    // ─────────────────────────────────────────────────────────────────────────

    private fun makeTask(id: String, date: LocalDate) = ScheduledTask(
        id = id,
        scheduledDate = date,
        status = ScheduledTaskStatus.SCHEDULED,
        isOptionalReview = false,
        isGrouped = true,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        songs = listOf(
            ScheduledTaskSong(taskId = id, songId = songId1, allocatedMinutes = 20, displayOrder = 0),
            ScheduledTaskSong(taskId = id, songId = songId2, allocatedMinutes = 10, displayOrder = 1),
        ),
    )
}
