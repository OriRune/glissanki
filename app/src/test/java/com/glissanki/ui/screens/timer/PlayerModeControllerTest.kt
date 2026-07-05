package com.glissanki.ui.screens.timer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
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
 * JVM unit tests for [PlayerModeController] (M39 step 6a — queue capture + auto-advance).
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

    /**
     * Builds a real [TimerController] + [PlayerModeController] pair sharing `backgroundScope`,
     * wired to 3 fake scheduled tasks: task-1/song-task-1, task-2/song-task-2, task-3/song-task-3,
     * each with 1 allocated minute — mirrors [TimerControllerTest.buildController]'s own wiring.
     * "missing-task" is deliberately never registered, so a queue that includes it exercises the
     * skip-invalid-task path without any extra setup.
     */
    private fun TestScope.buildControllers(): Pair<TimerController, PlayerModeController> {
        val taskIds = listOf("task-1", "task-2", "task-3")
        val songDao = FakeSongDaoWithSongs(taskIds.map { songEntity("song-$it") })
        val tasksByDate = mapOf(date.toString() to taskIds.map { taskEntity(it) })
        val songsByTaskId = taskIds.associateWith { id ->
            listOf(ScheduledTaskSongEntity(taskId = id, songId = "song-$id", allocatedMinutes = 1, displayOrder = 0))
        }
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(tasksByDate, songsByTaskId)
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
        val playerModeController = PlayerModeController(timerController, scope = backgroundScope)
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

        playerModeController.start(listOf("task-1", "task-2", "task-3"), date)
        runCurrent()

        assertEquals("task-1", timerController.task.value?.id)
        assertEquals(TimerPhase.PREP, timerController.phase.value)
        val state = playerModeController.state.value
        assertTrue(state.isActive)
        assertEquals(listOf("task-1", "task-2", "task-3"), state.queue)
        assertEquals(0, state.currentIndex)
    }

    @Test
    fun completingFirstTask_autoAdvancesToSecondTask_withoutExternalStageTaskCall() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("task-1", "task-2", "task-3"), date)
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
        playerModeController.start(listOf("task-1", "task-2", "task-3"), date)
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
        playerModeController.start(listOf("task-1", "task-2", "task-3"), date)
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
    fun invalidTaskIdInQueue_isSkipped_ratherThanGettingStuck() = runTest {
        val (timerController, playerModeController) = buildControllers()
        runCurrent()
        playerModeController.start(listOf("task-1", "missing-task", "task-3"), date)
        runCurrent()

        // task-1 completes; auto-advance should try "missing-task" (never registered with the
        // fake DAO), fail to resolve it, and skip straight to task-3 instead of getting stuck.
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
        playerModeController.start(listOf("task-1", "task-2", "task-3"), date)
        runCurrent()
        val stateAfterFirstStart = playerModeController.state.value

        playerModeController.start(listOf("task-3", "task-2", "task-1"), date)
        runCurrent()

        assertEquals("re-entrant start() must not overwrite the in-flight queue", stateAfterFirstStart, playerModeController.state.value)
        assertEquals("task-1", timerController.task.value?.id)
    }
}
