package com.glissanki.ui.screens.timer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.db.relations.ScheduledTaskWithSongs
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/**
 * JVM unit tests for [PlayerModeController] (M39 step 6a/6c — queue capture + auto-advance, fixed
 * in step 6c to key the queue by SONG id and re-resolve each song's current task fresh at every
 * stage rather than trusting a task id captured once at [PlayerModeController.start]).
 *
 * Wires a REAL [TimerController] (reusing [TimerControllerTest]'s fakes, widened to `internal`
 * visibility for this purpose) to a REAL [PlayerModeController], both sharing one [TestScope]'s
 * `backgroundScope` so their independent internal coroutines (the ticker, the phase-watching
 * collector, the stage-settle checks) all drain together under [runCurrent]. Three fake scheduled
 * tasks ("task-1".."task-3", one song each, 1 allocated minute so RUNNING is fast to exhaust) are
 * driven through the full PREP -> RUNNING -> COMPLETED -> [TimerController.completeScheduled]
 * cycle — the same sequence [TimerControllerTest] itself already exercises — to prove auto-advance
 * fires purely off [TimerController.phase], with no external [TimerController.stageTask] call from
 * the test itself after the initial [PlayerModeController.start].
 */
class PlayerModeControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var nowMillis = 1_000_000_000L
    private val clock: () -> Long = { nowMillis }
    private var fileCounter = 0

    private val date: LocalDate = LocalDate.of(2026, 7, 3)

    /** Default fake task ids — one scheduled task per song, songId = "song-$taskId". */
    private val defaultTaskIds = listOf("task-1", "task-2", "task-3")

    private fun songEntity(id: String) = SongEntity(
        id = id,
        title = "Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
        needsMoreFrequentPractice = false,
        status = "ACTIVE",
        createdAt = 0L,
        updatedAt = 0L,
        retiredAt = null,
    )

    private fun taskEntity(id: String) = ScheduledTaskEntity(
        id = id,
        scheduledDate = date.toString(),
        status = "SCHEDULED",
        isOptionalReview = false,
        isGrouped = false,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun defaultSongDao(): SongDao = FakeSongDaoWithSongs(defaultTaskIds.map { songEntity("song-$it") })

    private fun defaultScheduledTaskDao(): ScheduledTaskDao {
        val tasksByDate = mapOf(date.toString() to defaultTaskIds.map { taskEntity(it) })
        val songsByTaskId = defaultTaskIds.associateWith { id ->
            listOf(ScheduledTaskSongEntity(taskId = id, songId = "song-$id", allocatedMinutes = 1, displayOrder = 0))
        }
        return FakeScheduledTaskDaoWithTasks(tasksByDate, songsByTaskId)
    }

    /**
     * Builds a real [TimerController] + [PlayerModeController] pair sharing `backgroundScope`.
     * Defaults to 3 fake scheduled tasks wired song-$taskId -> $taskId (task-1/song-task-1,
     * task-2/song-task-2, task-3/song-task-3), each with 1 allocated minute — mirrors
     * [TimerControllerTest.buildController]'s own wiring. "missing-task" is deliberately never
     * registered as any song's id, so a queue that includes it exercises the skip-unresolvable-song
     * path without any extra setup.
     *
     * [scheduledTaskDao]/[songDao] are overridable (M39 step 6c) so
     * [recalculationReMintingTaskId_stillAdvancesToNextSong_byResolvingSongIdFresh] below can swap
     * in a dao that changes a song's task id mid-walk, proving [PlayerModeController] re-resolves
     * by songId instead of trusting a stale captured id.
     */
    private fun TestScope.buildControllers(
        scheduledTaskDao: ScheduledTaskDao = defaultScheduledTaskDao(),
        songDao: SongDao = defaultSongDao(),
    ): Pair<TimerController, PlayerModeController> {
        val settingsRepository = SettingsRepository(
            PreferenceDataStoreFactory.create(
                scope = this,
                produceFile = { tempFolder.newFile("player_mode_test_${fileCounter++}.preferences_pb") },
            ),
        )
        val songRepository = SongRepository(songDao, FakeMasteryHistoryDao(), FakeSongTagDao())
        val scheduleRepository = ScheduleRepository(scheduledTaskDao)
        val practiceLogRepository = PracticeLogRepository(FakePracticeLogDao(), songDao, FakeMasteryHistoryDao())
        val completePracticeSession = CompletePracticeSessionUseCase(
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
        )
        val timerController = TimerController(
            scheduleRepository = scheduleRepository,
            songRepository = songRepository,
            settingsRepository = settingsRepository,
            completePracticeSession = completePracticeSession,
            clock = clock,
            scope = backgroundScope,
        )
        val playerModeController = PlayerModeController(
            timerController = timerController,
            scheduleRepository = scheduleRepository,
            scope = backgroundScope,
        )
        return timerController to playerModeController
    }

    /**
     * Drives [controller] (assumed already in PREP, e.g. just staged+started by
     * [PlayerModeController]) through PREP -> RUNNING -> COMPLETED and confirms via
     * [TimerController.completeScheduled] — the "genuine completion" path that should trigger
     * [PlayerModeController]'s auto-advance to the queue's next task.
     */
    private fun TestScope.completeCurrentSession(controller: TimerController) {
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()
        nowMillis += 60_000L
        advanceTimeBy(60_250L) // RUNNING -> COMPLETED (1 allocated minute = 60s main duration)
        runCurrent()
        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        controller.completeScheduled()
        runCurrent()
    }

    @Test
    fun start_stagesAndStartsFirstTask() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()

        playerModeController.start(listOf("song-task-1", "song-task-2", "song-task-3"), date)
        runCurrent()

        assertEquals("task-1", timerController.task.value?.id)
        assertEquals(TimerPhase.PREP, timerController.phase.value)
        val state = playerModeController.state.value
        assertTrue(state.isActive)
        assertEquals(listOf("song-task-1", "song-task-2", "song-task-3"), state.queue)
        assertEquals(0, state.currentIndex)
    }

    @Test
    fun completingFirstTask_autoAdvancesToSecondTask_withoutExternalStageTaskCall() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("song-task-1", "song-task-2", "song-task-3"), date)
        runCurrent()

        completeCurrentSession(timerController)

        assertEquals("task-2", timerController.task.value?.id)
        assertEquals(TimerPhase.PREP, timerController.phase.value)
        val state = playerModeController.state.value
        assertTrue(state.isActive)
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun completingAllThreeTasks_endsPlayerMode_withNoFurtherAdvance() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("song-task-1", "song-task-2", "song-task-3"), date)
        runCurrent()

        completeCurrentSession(timerController) // task-1 -> task-2
        completeCurrentSession(timerController) // task-2 -> task-3
        completeCurrentSession(timerController) // task-3 -> queue exhausted

        assertFalse(playerModeController.state.value.isActive)
        assertEquals(TimerPhase.IDLE, timerController.phase.value)
        assertNull(timerController.task.value)

        // Nothing further gets staged/started once the queue is exhausted.
        runCurrent()
        assertEquals(TimerPhase.IDLE, timerController.phase.value)
        assertNull(timerController.task.value)
    }

    @Test
    fun cancellingMidSequence_endsPlayerMode_ratherThanAutoAdvancing() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("song-task-1", "song-task-2", "song-task-3"), date)
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()
        assertEquals(TimerPhase.RUNNING, timerController.phase.value)

        timerController.cancel()
        runCurrent()

        assertFalse(
            "cancelling before the countdown reached zero must end player mode",
            playerModeController.state.value.isActive,
        )
        assertEquals(TimerPhase.IDLE, timerController.phase.value)
        assertNull("must not auto-advance to task-2 after a cancel", timerController.task.value)
    }

    @Test
    fun invalidSongIdInQueue_isSkipped_ratherThanGettingStuck() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("song-task-1", "missing-task", "song-task-3"), date)
        runCurrent()

        // task-1 completes; auto-advance should try "missing-task" (never registered as any
        // song's id with the fake DAO), fail to resolve a live scheduled task for it, and skip
        // straight to task-3 instead of getting stuck.
        completeCurrentSession(timerController)

        assertEquals("task-3", timerController.task.value?.id)
        assertEquals(TimerPhase.PREP, timerController.phase.value)
        val state = playerModeController.state.value
        assertTrue(state.isActive)
        assertEquals(2, state.currentIndex)
    }

    @Test
    fun start_whileAlreadyActive_isNoOp() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("song-task-1", "song-task-2", "song-task-3"), date)
        runCurrent()
        val stateAfterFirstStart = playerModeController.state.value

        playerModeController.start(listOf("song-task-3", "song-task-2", "song-task-1"), date)
        runCurrent()

        assertEquals("re-entrant start() must not overwrite the in-flight queue", stateAfterFirstStart, playerModeController.state.value)
        assertEquals("task-1", timerController.task.value?.id)
    }

    /**
     * The exact production bug fixed in M39 step 6c (found in step 6b's manual walkthrough):
     * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] runs on every practice-session
     * completion and unconditionally re-mints fresh ids for every currently-SCHEDULED task for the
     * day — so by the time a real multi-minute session has elapsed, the NEXT queued song's task id
     * has typically already changed since [PlayerModeController.start] was called. This seeds a fake
     * [ScheduleRepository] where song-2's task id changes from "task-2-gen0" to "task-2-gen1"
     * between the first and second [FakeScheduledTaskDaoWithRecalculatingIds.getByDateWithSongs]
     * "generation" (simulating that recalculation happening while song-1's session was in
     * progress), and confirms [PlayerModeController] still successfully advances to and starts
     * song-2's CURRENT task — because it re-resolves by songId at the moment of staging, never
     * trusting an id captured earlier.
     */
    @Test
    fun recalculationReMintingTaskId_stillAdvancesToNextSong_byResolvingSongIdFresh() = runTest {
        val recalculatingDao = FakeScheduledTaskDaoWithRecalculatingIds(
            date = date.toString(),
            taskIdsBySongAcrossGenerations = mapOf(
                "song-1" to listOf("task-1"),
                "song-2" to listOf("task-2-gen0", "task-2-gen1"),
                "song-3" to listOf("task-3"),
            ),
        )
        val songDao = FakeSongDaoWithSongs(listOf(songEntity("song-1"), songEntity("song-2"), songEntity("song-3")))
        val (timerController, playerModeController) =
            buildControllers(scheduledTaskDao = recalculatingDao, songDao = songDao)
        runCurrent()

        playerModeController.start(listOf("song-1", "song-2", "song-3"), date)
        runCurrent()
        assertEquals("task-1", timerController.task.value?.id)

        // A recalculation fires while song-1's session is in progress and re-mints song-2's task.
        recalculatingDao.generation = 1

        completeCurrentSession(timerController)

        assertEquals(
            "must resolve song-2's CURRENT task (task-2-gen1), not a stale id captured earlier",
            "task-2-gen1",
            timerController.task.value?.id,
        )
        assertEquals(TimerPhase.PREP, timerController.phase.value)
        val state = playerModeController.state.value
        assertTrue(state.isActive)
        assertEquals(1, state.currentIndex)
    }
}

/**
 * Simulates [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] re-minting a fresh task
 * id for a still-SCHEDULED song mid-walk — the exact production bug
 * [PlayerModeControllerTest.recalculationReMintingTaskId_stillAdvancesToNextSong_byResolvingSongIdFresh]
 * proves is fixed. Each song id in [taskIdsBySongAcrossGenerations] maps to an ordered list of task
 * ids it takes on across "generations" 0, 1, 2, ... (clamped to the list's last entry beyond that);
 * bump [generation] between assertions to simulate a recalculation happening mid-walk.
 */
internal class FakeScheduledTaskDaoWithRecalculatingIds(
    private val date: String,
    private val taskIdsBySongAcrossGenerations: Map<String, List<String>>,
) : ScheduledTaskDao {
    var generation: Int = 0

    private fun currentTaskIdFor(songId: String): String {
        val ids = taskIdsBySongAcrossGenerations.getValue(songId)
        return ids[generation.coerceIn(0, ids.size - 1)]
    }

    private fun currentTasksWithSongs(): List<ScheduledTaskWithSongs> =
        taskIdsBySongAcrossGenerations.keys.map { songId ->
            val taskId = currentTaskIdFor(songId)
            ScheduledTaskWithSongs(
                task = ScheduledTaskEntity(
                    id = taskId,
                    scheduledDate = date,
                    status = "SCHEDULED",
                    isOptionalReview = false,
                    isGrouped = false,
                    createdAt = 0L,
                    updatedAt = 0L,
                ),
                songs = listOf(
                    ScheduledTaskSongEntity(taskId = taskId, songId = songId, allocatedMinutes = 1, displayOrder = 0)
                ),
            )
        }

    override suspend fun insertTask(task: ScheduledTaskEntity) = Unit
    override suspend fun insertTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun updateTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun getTaskById(id: String): ScheduledTaskEntity? =
        currentTasksWithSongs().map { it.task }.firstOrNull { it.id == id }
    override fun observeByDate(date: String): Flow<List<ScheduledTaskEntity>> = flowOf(emptyList())
    override suspend fun getByDate(date: String): List<ScheduledTaskEntity> = emptyList()
    override fun observeByDateWithSongs(date: String): Flow<List<ScheduledTaskWithSongs>> = flowOf(emptyList())
    override suspend fun getByDateWithSongs(date: String): List<ScheduledTaskWithSongs> =
        if (date == this.date) currentTasksWithSongs() else emptyList()
    override suspend fun getAllWithSongs(): List<ScheduledTaskWithSongs> = currentTasksWithSongs()
    override suspend fun getFutureFromWithSongs(fromDate: String): List<ScheduledTaskWithSongs> = emptyList()
    override suspend fun getSongsForTask(taskId: String): List<ScheduledTaskSongEntity> = emptyList()
    override suspend fun getAllTaskSongs(): List<ScheduledTaskSongEntity> = emptyList()
    override fun observeSongsForTask(taskId: String): Flow<List<ScheduledTaskSongEntity>> = flowOf(emptyList())
    override suspend fun deletePendingForDate(date: String, status: String) = Unit
    override suspend fun getFutureFrom(fromDate: String): List<ScheduledTaskEntity> = emptyList()
    override suspend fun getAll(): List<ScheduledTaskEntity> = currentTasksWithSongs().map { it.task }
    override suspend fun deleteAllTaskSongs() = Unit
    override suspend fun deleteAll() = Unit
    override suspend fun count(): Int = 0
    override suspend fun countTaskSongs(): Int = 0
    override suspend fun deleteTasksByIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsByTaskIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsBySongIdPrefix(prefix: String) = Unit
}
