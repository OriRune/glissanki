package com.glissanki.ui.screens.timer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.glissanki.R
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.dao.SongTagDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.db.entities.SongTagEntity
import com.glissanki.data.db.relations.ScheduledTaskWithSongs
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.timer.SavedTimerState
import com.glissanki.domain.timer.TimerCompletionAlarmScheduler
import com.glissanki.domain.timer.TimerStatePersistence
import com.glissanki.domain.usecase.CompletePracticeSessionUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/**
 * JVM unit tests for [TimerController] (M22 — first test coverage for this class).
 *
 * All Android-context dependencies are faked or, for [SettingsRepository], backed by a real
 * JVM-only DataStore (mirroring [com.glissanki.data.settings.SettingsRepositoryTest]). The
 * controller's own [TimerController.clock], [TimerController.scope]-injected test scope, a
 * [FakeTimerStatePersistence], and a [FakeTimerCompletionAlarmScheduler] make the phase
 * machine, restore logic, and alarm wiring fully deterministic and Android-free.
 */
class TimerControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var nowMillis = 1_000_000_000L
    private val clock: () -> Long = { nowMillis }

    private var fileCounter = 0

    private fun TestScope.buildController(
        saved: SavedTimerState? = null,
        scheduledTaskDao: ScheduledTaskDao = FakeScheduledTaskDao(),
        /** M38 tempo-milestone nudge tests pass a stateful [FakeSongDaoWithSongs] so
         * [TimerController.songsById] reflects real seeded data instead of always-empty. */
        songDao: SongDao = FakeSongDao(),
        /** M38 tempo-milestone nudge tests pass a stateful [FakePracticeLogDaoWithLogs] seeded
         * with prior sessions, so [com.glissanki.domain.usecase.StatsAggregator.tempoMilestoneReached]
         * has real history to evaluate instead of always-empty. */
        practiceLogDao: PracticeLogDao = FakePracticeLogDao(),
    ): Triple<TimerController, FakeTimerStatePersistence, FakeTimerCompletionAlarmScheduler> {
        val persistence = FakeTimerStatePersistence(saved)
        val alarmScheduler = FakeTimerCompletionAlarmScheduler()
        val settingsRepository = SettingsRepository(
            PreferenceDataStoreFactory.create(
                scope = this,
                produceFile = { tempFolder.newFile("timer_test_${fileCounter++}.preferences_pb") },
            ),
        )
        val songRepository = SongRepository(songDao, FakeMasteryHistoryDao(), FakeSongTagDao())
        val scheduleRepository = ScheduleRepository(scheduledTaskDao)
        val practiceLogRepository = PracticeLogRepository(practiceLogDao, songDao, FakeMasteryHistoryDao())
        val completePracticeSession = CompletePracticeSessionUseCase(
            songRepository = songRepository,
            practiceLogRepository = practiceLogRepository,
            scheduleRepository = scheduleRepository,
        )
        val controller = TimerController(
            scheduleRepository = scheduleRepository,
            songRepository = songRepository,
            settingsRepository = settingsRepository,
            completePracticeSession = completePracticeSession,
            persistence = persistence,
            completionAlarm = alarmScheduler,
            clock = clock,
            // backgroundScope: the controller's ticker and stateIn() sharing coroutines are
            // intentionally long-lived (they outlive individual test assertions the same way
            // they outlive the app's foreground). runTest awaits ordinary child coroutines of
            // `this` before returning, which would hang/fail on these by design; backgroundScope
            // is cancelled automatically when the test body ends instead.
            scope = backgroundScope,
        )
        return Triple(controller, persistence, alarmScheduler)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Phase transitions
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun start_fromIdle_entersPrepWithFullPrepDuration() = runTest {
        val (controller, _, _) = buildController()
        runCurrent()

        controller.start()
        runCurrent()

        assertEquals(TimerPhase.PREP, controller.phase.value)
        assertEquals(15, controller.remainingSeconds.value)
    }

    @Test
    fun prepReachingZero_transitionsToRunningWithMainDuration() = runTest {
        val (controller, _, _) = buildController()
        runCurrent()
        controller.setDuration(20)
        controller.start()
        runCurrent()

        // Advance real time past the 15s prep window and let the ticker observe it.
        nowMillis += 15_000L
        advanceTimeBy(15_250L)
        runCurrent()

        assertEquals(TimerPhase.RUNNING, controller.phase.value)
        assertEquals(20 * 60, controller.remainingSeconds.value)
    }

    @Test
    fun runningReachingZero_transitionsToCompleted() = runTest {
        val (controller, _, _) = buildController()
        runCurrent()
        controller.setDuration(1) // 60s main duration, fast to exhaust
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()
        assertEquals(TimerPhase.RUNNING, controller.phase.value)

        nowMillis += 60_000L
        advanceTimeBy(60_250L) // RUNNING -> COMPLETED
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(0, controller.remainingSeconds.value)
    }

    @Test
    fun runningReachingZero_savesCompletedSnapshot_doesNotClear() = runTest {
        // M41 step 8: reaching COMPLETED must persist (not clear) so a process death before the
        // completion/unscheduled-log form is submitted doesn't silently lose the session.
        val (controller, persistence, _) = buildController()
        runCurrent()
        controller.setDuration(1)
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()

        nowMillis += 60_000L
        advanceTimeBy(60_250L) // RUNNING -> COMPLETED
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(TimerPhase.COMPLETED.name, persistence.saved?.phaseName)
        assertFalse("must not clear on completion -- the form isn't submitted yet", persistence.cleared)
    }

    @Test
    fun pauseThenResume_preservesRemainingSecondsAndReturnsToRunning() = runTest {
        val (controller, _, _) = buildController()
        runCurrent()
        controller.setDuration(10)
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // -> RUNNING, 600s remaining
        runCurrent()

        nowMillis += 100_000L // 100s elapse while RUNNING
        advanceTimeBy(100_000L)
        runCurrent()
        controller.pause()
        runCurrent()

        assertEquals(TimerPhase.PAUSED, controller.phase.value)
        val remainingAtPause = controller.remainingSeconds.value
        assertTrue("expected ticking to have consumed some time", remainingAtPause < 600)

        // Time passing while paused must not affect the remaining value.
        nowMillis += 30_000L
        controller.resume()
        runCurrent()

        assertEquals(TimerPhase.RUNNING, controller.phase.value)
        assertEquals(remainingAtPause, controller.remainingSeconds.value)
    }

    @Test
    fun cancel_fromAnyActivePhase_returnsToIdleAndClearsTask() = runTest {
        val (controller, _, _) = buildController()
        runCurrent()
        controller.start()
        runCurrent()

        controller.cancel()
        runCurrent()

        assertEquals(TimerPhase.IDLE, controller.phase.value)
        assertEquals(0, controller.remainingSeconds.value)
        assertNull(controller.task.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Task staging (M28 — stageTask takes an explicit date, not a live LocalDate.now() read)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun stageTask_looksUpTasksForThePassedDate_notLiveNow() = runTest {
        val stagedDate = LocalDate.of(2024, 1, 10)
        val otherDate = LocalDate.of(2024, 1, 11)
        val taskOnStagedDate = ScheduledTaskEntity(
            id = "task-1",
            scheduledDate = stagedDate.toString(),
            status = "SCHEDULED",
            isOptionalReview = false,
            isGrouped = false,
            createdAt = 0L,
            updatedAt = 0L,
        )
        val dao = FakeScheduledTaskDaoWithTasks(mapOf(stagedDate.toString() to listOf(taskOnStagedDate)))
        val (controller, _, _) = buildController(scheduledTaskDao = dao)
        runCurrent()

        controller.stageTask("task-1", stagedDate)
        runCurrent()
        assertEquals("task-1", controller.task.value?.id)

        controller.cancel()
        runCurrent()

        // The task only exists under stagedDate — staging with a different date must not find
        // it, proving the lookup uses the passed date rather than a live LocalDate.now() read.
        controller.stageTask("task-1", otherDate)
        runCurrent()
        assertNull(controller.task.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Persistence round-trip
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun start_savesSnapshotWithPrepPhase() = runTest {
        val (controller, persistence, _) = buildController()
        runCurrent()

        controller.start()
        runCurrent()

        val saved = persistence.saved
        assertEquals(TimerPhase.PREP.name, saved?.phaseName)
    }

    @Test
    fun pause_savesSnapshot_andResetToIdle_clearsIt() = runTest {
        val (controller, persistence, _) = buildController()
        runCurrent()
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L)
        runCurrent()

        controller.pause()
        runCurrent()
        assertEquals(TimerPhase.PAUSED.name, persistence.saved?.phaseName)

        controller.cancel()
        runCurrent()
        assertNull(persistence.saved)
        assertTrue(persistence.cleared)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Restore — PREP
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun restore_freshPrepSnapshot_staysInPrepWithRemainingTime() = runTest {
        val saved = SavedTimerState(
            phaseName = TimerPhase.PREP.name,
            endAtMillis = nowMillis + 10_000L,
            remainingSeconds = 0,
            taskId = null,
            selectedSongId = null,
            selectedDurationMinutes = 25,
        )
        val (controller, _, alarmScheduler) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.PREP, controller.phase.value)
        assertEquals(10, controller.remainingSeconds.value)
        assertTrue("no alarm should be scheduled while still in PREP", alarmScheduler.scheduledAt.isEmpty())
    }

    @Test
    fun restore_expiredPrepSnapshot_entersRunningWithFullMainDuration_notCompleted() = runTest {
        // M22 regression: an expired PREP snapshot must NOT fabricate a completed session.
        val saved = SavedTimerState(
            phaseName = TimerPhase.PREP.name,
            endAtMillis = nowMillis - 5_000L, // prep window already elapsed
            remainingSeconds = 0,
            taskId = null,
            selectedSongId = null,
            selectedDurationMinutes = 25,
        )
        val (controller, persistence, alarmScheduler) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.RUNNING, controller.phase.value)
        assertEquals(25 * 60, controller.remainingSeconds.value)
        assertEquals(TimerPhase.RUNNING.name, persistence.saved?.phaseName)
        assertEquals(1, alarmScheduler.scheduledAt.size)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Restore — RUNNING
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun restore_freshRunningSnapshot_resumesWithCorrectRemaining() = runTest {
        val saved = SavedTimerState(
            phaseName = TimerPhase.RUNNING.name,
            endAtMillis = nowMillis + 120_000L,
            remainingSeconds = 0,
            taskId = null,
            selectedSongId = null,
            selectedDurationMinutes = 25,
        )
        val (controller, _, alarmScheduler) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.RUNNING, controller.phase.value)
        assertEquals(120, controller.remainingSeconds.value)
        assertEquals(1, alarmScheduler.scheduledAt.size)
        assertEquals(nowMillis + 120_000L, alarmScheduler.scheduledAt.last())
    }

    @Test
    fun restore_expiredRunningSnapshot_savesCompletedSnapshot_doesNotClear() = runTest {
        // M41 step 8: an expired-RUNNING restore still fabricates a real COMPLETED result (the
        // session ran out while the process was dead), but now SAVES that COMPLETED snapshot
        // rather than clearing it, so a second process death before the completion/unscheduled-
        // log form is submitted still restores instead of silently losing the session.
        val saved = SavedTimerState(
            phaseName = TimerPhase.RUNNING.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = null,
            selectedSongId = null,
            selectedDurationMinutes = 25,
        )
        val (controller, persistence, alarmScheduler) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(0, controller.remainingSeconds.value)
        assertEquals(TimerPhase.COMPLETED.name, persistence.saved?.phaseName)
        assertFalse("must not clear -- the form isn't submitted yet", persistence.cleared)
        assertTrue("expired RUNNING restore must cancel any stray alarm", alarmScheduler.cancelCount > 0)
    }

    @Test
    fun restore_expiredRunningSnapshotWithStaleTaskId_reResolvesByTaskSongIdSet_keepsSongIdsInResavedSnapshot() = runTest {
        // Review fix: the expired-RUNNING path must re-resolve a stale taskId the same way the
        // COMPLETED branch does, and the COMPLETED snapshot it saves must keep the recovery keys.
        val songId = "song-1"
        val staleTaskId = "task-old"
        val reMintedTaskId = "task-new"
        val today = LocalDate.now()
        val songDao = FakeSongDaoWithSongs(
            listOf(
                SongEntity(
                    id = songId, title = "Test Song", composerArtist = "Composer", instrument = "Piano",
                    difficulty = 3, masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    needsMoreFrequentPractice = false, status = "ACTIVE", createdAt = 0L, updatedAt = 0L,
                    retiredAt = null, targetTempoBpm = 90,
                )
            )
        )
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(
            tasksByDate = mapOf(
                today.toString() to listOf(
                    ScheduledTaskEntity(
                        id = reMintedTaskId, scheduledDate = today.toString(), status = "SCHEDULED",
                        isOptionalReview = false, isGrouped = false, createdAt = 0L, updatedAt = 0L,
                    )
                )
            ),
            songsByTaskId = mapOf(
                reMintedTaskId to listOf(ScheduledTaskSongEntity(taskId = reMintedTaskId, songId = songId, allocatedMinutes = 10, displayOrder = 0))
            ),
        )
        val saved = SavedTimerState(
            phaseName = TimerPhase.RUNNING.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = staleTaskId,
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf(songId),
            mainDurationMinutes = 10,
        )
        val (controller, persistence, _) = buildController(saved, scheduledTaskDao = scheduledTaskDao, songDao = songDao)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(reMintedTaskId, controller.task.value?.id)
        assertEquals(listOf(songId), persistence.saved?.taskSongIds)
    }

    @Test
    fun restore_expiredRunningSnapshotWithUnresolvableTask_seedsDurationFromSaved_reSavesRecoveryKeys() = runTest {
        // Review fix: previously this path skipped re-resolution entirely and re-saved a
        // COMPLETED snapshot derived from a null _task -- losing taskSongIds and recomputing
        // mainDurationMinutes from the (unrelated) default _selectedDurationMinutes.
        val saved = SavedTimerState(
            phaseName = TimerPhase.RUNNING.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = "task-gone",
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf("song-gone"),
            mainDurationMinutes = 42,
        )
        val (controller, persistence, _) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertNull(controller.task.value)
        assertEquals(42, controller.unscheduledLogForm.state.value?.durationMinutes)
        assertEquals(listOf("song-gone"), persistence.saved?.taskSongIds)
        assertEquals(42, persistence.saved?.mainDurationMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Restore — COMPLETED (M41 step 8 — completed-but-unsubmitted session recovery)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun restore_completedSnapshotWithResolvableTaskId_restoresTaskAndOpensCompletionForm() = runTest {
        val songId = "song-1"
        val taskId = "task-1"
        val today = LocalDate.now()
        val songDao = FakeSongDaoWithSongs(
            listOf(
                SongEntity(
                    id = songId, title = "Test Song", composerArtist = "Composer", instrument = "Piano",
                    difficulty = 3, masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    needsMoreFrequentPractice = false, status = "ACTIVE", createdAt = 0L, updatedAt = 0L,
                    retiredAt = null, targetTempoBpm = 90,
                )
            )
        )
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(
            tasksByDate = mapOf(
                today.toString() to listOf(
                    ScheduledTaskEntity(
                        id = taskId, scheduledDate = today.toString(), status = "SCHEDULED",
                        isOptionalReview = false, isGrouped = false, createdAt = 0L, updatedAt = 0L,
                    )
                )
            ),
            songsByTaskId = mapOf(
                taskId to listOf(ScheduledTaskSongEntity(taskId = taskId, songId = songId, allocatedMinutes = 10, displayOrder = 0))
            ),
        )
        val saved = SavedTimerState(
            phaseName = TimerPhase.COMPLETED.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = taskId,
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf(songId),
            mainDurationMinutes = 10,
        )
        val (controller, persistence, _) = buildController(saved, scheduledTaskDao = scheduledTaskDao, songDao = songDao)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(taskId, controller.task.value?.id)
        assertEquals(songId, controller.completionForm.state.value?.slots?.singleOrNull()?.songId)
        assertFalse("a COMPLETED snapshot must not be cleared before submit/dismiss", persistence.cleared)
    }

    @Test
    fun restore_completedSnapshotWithStaleTaskId_reResolvesByTaskSongIdSet() = runTest {
        // The daily recalculation re-mints task ids on every completion (M41 step 1), so the
        // persisted taskId can go stale between the process dying and this restore running.
        val songId = "song-1"
        val staleTaskId = "task-old"
        val reMintedTaskId = "task-new"
        val today = LocalDate.now()
        val songDao = FakeSongDaoWithSongs(
            listOf(
                SongEntity(
                    id = songId, title = "Test Song", composerArtist = "Composer", instrument = "Piano",
                    difficulty = 3, masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    needsMoreFrequentPractice = false, status = "ACTIVE", createdAt = 0L, updatedAt = 0L,
                    retiredAt = null, targetTempoBpm = 90,
                )
            )
        )
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(
            tasksByDate = mapOf(
                today.toString() to listOf(
                    ScheduledTaskEntity(
                        id = reMintedTaskId, scheduledDate = today.toString(), status = "SCHEDULED",
                        isOptionalReview = false, isGrouped = false, createdAt = 0L, updatedAt = 0L,
                    )
                )
            ),
            songsByTaskId = mapOf(
                reMintedTaskId to listOf(ScheduledTaskSongEntity(taskId = reMintedTaskId, songId = songId, allocatedMinutes = 10, displayOrder = 0))
            ),
        )
        val saved = SavedTimerState(
            phaseName = TimerPhase.COMPLETED.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = staleTaskId,
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf(songId),
            mainDurationMinutes = 10,
        )
        val (controller, _, _) = buildController(saved, scheduledTaskDao = scheduledTaskDao, songDao = songDao)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertEquals(reMintedTaskId, controller.task.value?.id)
    }

    @Test
    fun restore_completedSnapshotWithUnresolvableTask_opensUnscheduledFormSeededWithDuration() = runTest {
        // Neither the taskId nor the song-id set resolves to a live SCHEDULED task (e.g. it was
        // completed/removed on a previous day) -- the session must still not be silently lost.
        val saved = SavedTimerState(
            phaseName = TimerPhase.COMPLETED.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = "task-gone",
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf("song-gone"),
            mainDurationMinutes = 42,
        )
        val (controller, persistence, _) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertNull(controller.task.value)
        assertEquals(42, controller.unscheduledLogForm.state.value?.durationMinutes)
        assertFalse("session must remain recoverable, not silently discarded", persistence.cleared)
    }

    @Test
    fun completeScheduled_afterRestoredCompletedSnapshot_clearsPersistence() = runTest {
        val songId = "song-1"
        val taskId = "task-1"
        val today = LocalDate.now()
        val songDao = FakeSongDaoWithSongs(
            listOf(
                SongEntity(
                    id = songId, title = "Test Song", composerArtist = "Composer", instrument = "Piano",
                    difficulty = 3, masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    needsMoreFrequentPractice = false, status = "ACTIVE", createdAt = 0L, updatedAt = 0L,
                    retiredAt = null, targetTempoBpm = 90,
                )
            )
        )
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(
            tasksByDate = mapOf(
                today.toString() to listOf(
                    ScheduledTaskEntity(
                        id = taskId, scheduledDate = today.toString(), status = "SCHEDULED",
                        isOptionalReview = false, isGrouped = false, createdAt = 0L, updatedAt = 0L,
                    )
                )
            ),
            songsByTaskId = mapOf(
                taskId to listOf(ScheduledTaskSongEntity(taskId = taskId, songId = songId, allocatedMinutes = 10, displayOrder = 0))
            ),
        )
        val saved = SavedTimerState(
            phaseName = TimerPhase.COMPLETED.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = taskId,
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf(songId),
            mainDurationMinutes = 10,
        )
        val (controller, persistence, _) = buildController(saved, scheduledTaskDao = scheduledTaskDao, songDao = songDao)
        runCurrent()
        assertEquals(songId, controller.completionForm.state.value?.slots?.singleOrNull()?.songId)

        controller.completeScheduled()
        runCurrent()

        assertEquals(TimerPhase.IDLE, controller.phase.value)
        assertTrue(persistence.cleared)
    }

    @Test
    fun dismissCompletion_afterRestoredCompletedSnapshot_clearsPersistence() = runTest {
        val saved = SavedTimerState(
            phaseName = TimerPhase.COMPLETED.name,
            endAtMillis = nowMillis - 1_000L,
            remainingSeconds = 0,
            taskId = "task-gone",
            selectedSongId = null,
            selectedDurationMinutes = 25,
            taskSongIds = listOf("song-gone"),
            mainDurationMinutes = 42,
        )
        val (controller, persistence, _) = buildController(saved)
        runCurrent()
        assertNotNull(controller.unscheduledLogForm.state.value)

        controller.dismissCompletion()
        runCurrent()

        assertEquals(TimerPhase.IDLE, controller.phase.value)
        assertTrue(persistence.cleared)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Restore — PAUSED / no snapshot
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun restore_pausedSnapshot_usesRemainingSecondsDirectly() = runTest {
        val saved = SavedTimerState(
            phaseName = TimerPhase.PAUSED.name,
            endAtMillis = 0L, // stale — must be ignored for PAUSED
            remainingSeconds = 42,
            taskId = null,
            selectedSongId = null,
            selectedDurationMinutes = 25,
        )
        val (controller, _, _) = buildController(saved)
        runCurrent()

        assertEquals(TimerPhase.PAUSED, controller.phase.value)
        assertEquals(42, controller.remainingSeconds.value)
    }

    @Test
    fun restore_noSnapshot_staysIdle() = runTest {
        val (controller, persistence, alarmScheduler) = buildController(saved = null)
        runCurrent()

        assertEquals(TimerPhase.IDLE, controller.phase.value)
        assertEquals(0, controller.remainingSeconds.value)
        assertFalse("clear() should not be called when there was nothing to restore", persistence.cleared)
        assertTrue(alarmScheduler.scheduledAt.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Alarm scheduler wiring
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun enteringRunning_schedulesAlarm_pauseCancelsIt() = runTest {
        val (controller, _, alarmScheduler) = buildController()
        runCurrent()
        controller.setDuration(5)
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()

        assertEquals(1, alarmScheduler.scheduledAt.size)

        controller.pause()
        runCurrent()
        assertEquals(1, alarmScheduler.cancelCount)
    }

    @Test
    fun cancel_cancelsAnyPendingAlarm() = runTest {
        val (controller, _, alarmScheduler) = buildController()
        runCurrent()
        controller.setDuration(5)
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L)
        runCurrent()
        assertEquals(1, alarmScheduler.scheduledAt.size)

        controller.cancel()
        runCurrent()

        assertTrue(alarmScheduler.cancelCount > 0)
    }

    @Test
    fun normalCompletion_cancelsAlarm() = runTest {
        val (controller, _, alarmScheduler) = buildController()
        runCurrent()
        controller.setDuration(1)
        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L)
        runCurrent()
        val cancelCountAtRunning = alarmScheduler.cancelCount

        nowMillis += 60_000L
        advanceTimeBy(60_250L)
        runCurrent()

        assertEquals(TimerPhase.COMPLETED, controller.phase.value)
        assertTrue(alarmScheduler.cancelCount > cancelCountAtRunning)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tempo-milestone nudge (M38) — completeScheduled's crossing emission + action-performed bump
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_crossingTempoMilestone_emitsSnackbarEvent_andActionAppliesMasteryBump() = runTest {
        val songId = "song-1"
        val taskId = "task-1"
        val scheduledDate = LocalDate.of(2026, 7, 3)

        val songDao = FakeSongDaoWithSongs(
            listOf(
                SongEntity(
                    id = songId,
                    title = "Test Song",
                    composerArtist = "Composer",
                    instrument = "Piano",
                    difficulty = 3,
                    masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    needsMoreFrequentPractice = false,
                    status = "ACTIVE",
                    createdAt = 0L,
                    updatedAt = 0L,
                    retiredAt = null,
                    targetTempoBpm = 90,
                )
            )
        )
        // Sessions 1 & 2 (whole-song, section_id null) already hit target — this session's
        // completion is the 3rd consecutive hit, crossing the M38 threshold.
        val practiceLogDao = FakePracticeLogDaoWithLogs(
            listOf(
                PracticeLogEntity(
                    id = "log-1", songId = songId, sectionId = null, startedAt = 0L, completedAt = 1_000L,
                    practiceDate = "2026-07-01", durationMinutes = 20, rating = "NORMAL", notes = "",
                    masteryLevelBefore = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    wasScheduled = true, scheduledTaskId = null, createdAt = 1_000L, updatedAt = 1_000L,
                    achievedTempoBpm = 92,
                ),
                PracticeLogEntity(
                    id = "log-2", songId = songId, sectionId = null, startedAt = 0L, completedAt = 2_000L,
                    practiceDate = "2026-07-02", durationMinutes = 20, rating = "NORMAL", notes = "",
                    masteryLevelBefore = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE.level,
                    wasScheduled = true, scheduledTaskId = null, createdAt = 2_000L, updatedAt = 2_000L,
                    achievedTempoBpm = 95,
                ),
            )
        )
        val scheduledTaskDao = FakeScheduledTaskDaoWithTasks(
            tasksByDate = mapOf(
                scheduledDate.toString() to listOf(
                    ScheduledTaskEntity(
                        id = taskId,
                        scheduledDate = scheduledDate.toString(),
                        status = "SCHEDULED",
                        isOptionalReview = false,
                        isGrouped = false,
                        createdAt = 0L,
                        updatedAt = 0L,
                    )
                )
            ),
            songsByTaskId = mapOf(
                taskId to listOf(
                    ScheduledTaskSongEntity(taskId = taskId, songId = songId, allocatedMinutes = 1, displayOrder = 0)
                )
            ),
        )

        val (controller, _, _) = buildController(
            scheduledTaskDao = scheduledTaskDao,
            songDao = songDao,
            practiceLogDao = practiceLogDao,
        )
        runCurrent()

        controller.stageTask(taskId, scheduledDate)
        runCurrent()
        assertEquals(taskId, controller.task.value?.id)

        controller.start()
        runCurrent()
        nowMillis += 15_000L
        advanceTimeBy(15_250L) // PREP -> RUNNING
        runCurrent()
        nowMillis += 60_000L
        advanceTimeBy(60_250L) // RUNNING -> COMPLETED (1 allocated minute = 60s main duration)
        runCurrent()
        assertEquals(TimerPhase.COMPLETED, controller.phase.value)

        // completionForm must have auto-opened (§1.2 wait-for-songsById race) with the one slot.
        val slot = controller.completionForm.state.value?.slots?.singleOrNull()
        assertEquals(songId, slot?.songId)

        controller.completionForm.setAchievedTempoBpm(songId, null, 100)
        runCurrent()

        controller.completeScheduled()
        runCurrent()

        assertEquals(TimerPhase.IDLE, controller.phase.value)
        val event = controller.tempoMilestoneEvents.first()
        assertEquals(R.string.today_tempo_milestone_snackbar, event.messageResId)
        assertEquals(R.string.today_tempo_milestone_action, event.actionResId)

        // Never auto-applies — the song's mastery must still be L3 until the action is tapped.
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, songDao.getById(songId)?.masteryLevel)

        controller.onTempoMilestoneActionPerformed()
        runCurrent()

        assertEquals(MasteryLevel.AT_TEMPO_WITH_REFERENCE.level, songDao.getById(songId)?.masteryLevel)
    }
}

// ─────────────────────────────────────────────────────────────────────────
// Fakes
// ─────────────────────────────────────────────────────────────────────────

internal class FakeTimerStatePersistence(initial: SavedTimerState?) : TimerStatePersistence {
    var saved: SavedTimerState? = initial
        private set
    var cleared = false
        private set

    override suspend fun save(snapshot: SavedTimerState) {
        saved = snapshot
        cleared = false
    }

    override suspend fun load(): SavedTimerState? = saved

    override suspend fun clear() {
        saved = null
        cleared = true
    }
}

internal class FakeTimerCompletionAlarmScheduler : TimerCompletionAlarmScheduler {
    val scheduledAt = mutableListOf<Long>()
    var cancelCount = 0
        private set

    override fun schedule(endAtMillis: Long) {
        scheduledAt.add(endAtMillis)
    }

    override fun cancel() {
        cancelCount++
    }
}

internal class FakeSongDao : SongDao {
    override suspend fun insert(song: SongEntity) = Unit
    override suspend fun update(song: SongEntity) = Unit
    override suspend fun delete(song: SongEntity) = Unit
    override suspend fun getById(id: String): SongEntity? = null
    override fun observeById(id: String): Flow<SongEntity?> = flowOf(null)
    override fun observeByStatus(status: String): Flow<List<SongEntity>> = flowOf(emptyList())
    override fun observeAll(): Flow<List<SongEntity>> = flowOf(emptyList())
    override suspend fun getByStatus(status: String): List<SongEntity> = emptyList()
    override suspend fun getAll(): List<SongEntity> = emptyList()
    override suspend fun deleteAll() = Unit
    override suspend fun count(): Int = 0
    override suspend fun deleteByIdPrefix(prefix: String) = Unit
}

internal class FakeMasteryHistoryDao : MasteryHistoryDao {
    override suspend fun insert(entry: MasteryHistoryEntity) = Unit
    override suspend fun delete(entry: MasteryHistoryEntity) = Unit
    override fun observeBySong(songId: String): Flow<List<MasteryHistoryEntity>> = flowOf(emptyList())
    override suspend fun getBySong(songId: String): List<MasteryHistoryEntity> = emptyList()
    override fun observeAll(): Flow<List<MasteryHistoryEntity>> = flowOf(emptyList())
    override suspend fun getByPracticeLogId(logId: String): List<MasteryHistoryEntity> = emptyList()
    override suspend fun getAll(): List<MasteryHistoryEntity> = emptyList()
    override suspend fun deleteAll() = Unit
    override suspend fun count(): Int = 0
    override suspend fun deleteBySongIdPrefix(prefix: String) = Unit
}

internal class FakeSongTagDao : SongTagDao {
    override suspend fun insert(tag: SongTagEntity) = Unit
    override suspend fun deleteForSong(songId: String) = Unit
    override fun observeAll(): Flow<List<SongTagEntity>> = flowOf(emptyList())
    override fun observeTagsForSong(songId: String): Flow<List<String>> = flowOf(emptyList())
    override fun observeDistinctTags(): Flow<List<String>> = flowOf(emptyList())
    override suspend fun getAll(): List<SongTagEntity> = emptyList()
    override suspend fun deleteAll() = Unit
}

internal class FakeScheduledTaskDao : ScheduledTaskDao {
    override suspend fun insertTask(task: ScheduledTaskEntity) = Unit
    override suspend fun insertTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun updateTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun getTaskById(id: String): ScheduledTaskEntity? = null
    override fun observeByDate(date: String): Flow<List<ScheduledTaskEntity>> = flowOf(emptyList())
    override suspend fun getByDate(date: String): List<ScheduledTaskEntity> = emptyList()
    override fun observeByDateWithSongs(date: String): Flow<List<ScheduledTaskWithSongs>> = flowOf(emptyList())
    override suspend fun getByDateWithSongs(date: String): List<ScheduledTaskWithSongs> = emptyList()
    override suspend fun getAllWithSongs(): List<ScheduledTaskWithSongs> = emptyList()
    override suspend fun getFutureFromWithSongs(fromDate: String): List<ScheduledTaskWithSongs> = emptyList()
    override suspend fun getSongsForTask(taskId: String): List<ScheduledTaskSongEntity> = emptyList()
    override suspend fun getAllTaskSongs(): List<ScheduledTaskSongEntity> = emptyList()
    override fun observeSongsForTask(taskId: String): Flow<List<ScheduledTaskSongEntity>> = flowOf(emptyList())
    override suspend fun deletePendingForDate(date: String, status: String) = Unit
    override suspend fun getFutureFrom(fromDate: String): List<ScheduledTaskEntity> = emptyList()
    override suspend fun getAll(): List<ScheduledTaskEntity> = emptyList()
    override suspend fun deleteAllTaskSongs() = Unit
    override suspend fun deleteAll() = Unit
    override suspend fun count(): Int = 0
    override suspend fun countTaskSongs(): Int = 0
    override suspend fun deleteTasksByIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsByTaskIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsBySongIdPrefix(prefix: String) = Unit
}

/**
 * Like [FakeScheduledTaskDao], but returns caller-supplied tasks keyed by ISO date string, with
 * each task's song slots looked up from [songsByTaskId] (M38 nudge tests need real slots — a
 * bare [ScheduledTaskEntity] with no songs can never open [TimerController.completionForm]).
 * [songsByTaskId] defaults to empty, matching the previous always-`emptyList()` behavior for
 * existing callers that don't care about slots.
 */
internal class FakeScheduledTaskDaoWithTasks(
    private val tasksByDate: Map<String, List<ScheduledTaskEntity>>,
    private val songsByTaskId: Map<String, List<ScheduledTaskSongEntity>> = emptyMap(),
) : ScheduledTaskDao {
    private fun withSongs(task: ScheduledTaskEntity) =
        ScheduledTaskWithSongs(task, songsByTaskId[task.id].orEmpty())

    override suspend fun insertTask(task: ScheduledTaskEntity) = Unit
    override suspend fun insertTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun updateTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun getTaskById(id: String): ScheduledTaskEntity? = null
    override fun observeByDate(date: String): Flow<List<ScheduledTaskEntity>> = flowOf(tasksByDate[date].orEmpty())
    override suspend fun getByDate(date: String): List<ScheduledTaskEntity> = tasksByDate[date].orEmpty()
    override fun observeByDateWithSongs(date: String): Flow<List<ScheduledTaskWithSongs>> =
        flowOf(tasksByDate[date].orEmpty().map(::withSongs))
    override suspend fun getByDateWithSongs(date: String): List<ScheduledTaskWithSongs> =
        tasksByDate[date].orEmpty().map(::withSongs)
    override suspend fun getAllWithSongs(): List<ScheduledTaskWithSongs> =
        tasksByDate.values.flatten().map(::withSongs)
    override suspend fun getFutureFromWithSongs(fromDate: String): List<ScheduledTaskWithSongs> = emptyList()
    override suspend fun getSongsForTask(taskId: String): List<ScheduledTaskSongEntity> = emptyList()
    override suspend fun getAllTaskSongs(): List<ScheduledTaskSongEntity> = emptyList()
    override fun observeSongsForTask(taskId: String): Flow<List<ScheduledTaskSongEntity>> = flowOf(emptyList())
    override suspend fun deletePendingForDate(date: String, status: String) = Unit
    override suspend fun getFutureFrom(fromDate: String): List<ScheduledTaskEntity> = emptyList()
    override suspend fun getAll(): List<ScheduledTaskEntity> = tasksByDate.values.flatten()
    override suspend fun deleteAllTaskSongs() = Unit
    override suspend fun deleteAll() = Unit
    override suspend fun count(): Int = 0
    override suspend fun countTaskSongs(): Int = 0
    override suspend fun deleteTasksByIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsByTaskIdPrefix(prefix: String) = Unit
    override suspend fun deleteTaskSongsBySongIdPrefix(prefix: String) = Unit
}

internal class FakePracticeLogDao : PracticeLogDao {
    override suspend fun insert(log: PracticeLogEntity) = Unit
    override suspend fun update(log: PracticeLogEntity) = Unit
    override suspend fun delete(log: PracticeLogEntity) = Unit
    override suspend fun getById(id: String): PracticeLogEntity? = null
    override fun observeBySong(songId: String): Flow<List<PracticeLogEntity>> = flowOf(emptyList())
    override fun observeByDate(date: String): Flow<List<PracticeLogEntity>> = flowOf(emptyList())
    override suspend fun getByDate(date: String): List<PracticeLogEntity> = emptyList()
    override suspend fun getBySong(songId: String): List<PracticeLogEntity> = emptyList()
    override fun observeAll(): Flow<List<PracticeLogEntity>> = flowOf(emptyList())
    override suspend fun countBySong(songId: String): Int = 0
    override suspend fun totalMinutesBySong(songId: String): Int? = null
    override suspend fun totalMinutes(): Int? = null
    override suspend fun totalCount(): Int = 0
    override suspend fun getMostRecentBySong(songId: String): PracticeLogEntity? = null
    override suspend fun getRecentForSong(songId: String, limit: Int): List<PracticeLogEntity> = emptyList()
    override suspend fun getRecentForSection(sectionId: String, limit: Int): List<PracticeLogEntity> = emptyList()
    override suspend fun getAll(): List<PracticeLogEntity> = emptyList()
    override suspend fun deleteAll() = Unit
    override suspend fun deleteBySongIdPrefix(prefix: String) = Unit
}

/**
 * Stateful [SongDao] fake (M38 nudge tests) — unlike [FakeSongDao] (always empty/null), this
 * actually stores and serves seeded/updated [SongEntity] rows, so [TimerController.songsById]
 * reflects real data and [com.glissanki.ui.common.applyTempoMilestoneCrossing]'s
 * [SongRepository.updateSong] call is observable afterwards via [getById].
 */
internal class FakeSongDaoWithSongs(initial: List<SongEntity> = emptyList()) : SongDao {
    private val songs = MutableStateFlow(initial.associateBy { it.id })

    override suspend fun insert(song: SongEntity) {
        songs.update { it + (song.id to song) }
    }

    override suspend fun update(song: SongEntity) {
        songs.update { it + (song.id to song) }
    }

    override suspend fun delete(song: SongEntity) {
        songs.update { it - song.id }
    }

    override suspend fun getById(id: String): SongEntity? = songs.value[id]
    override fun observeById(id: String): Flow<SongEntity?> = songs.map { it[id] }
    override fun observeByStatus(status: String): Flow<List<SongEntity>> =
        songs.map { map -> map.values.filter { it.status == status } }
    override fun observeAll(): Flow<List<SongEntity>> = songs.map { it.values.toList() }
    override suspend fun getByStatus(status: String): List<SongEntity> =
        songs.value.values.filter { it.status == status }
    override suspend fun getAll(): List<SongEntity> = songs.value.values.toList()
    override suspend fun deleteAll() { songs.value = emptyMap() }
    override suspend fun count(): Int = songs.value.size
    override suspend fun deleteByIdPrefix(prefix: String) {
        songs.update { map -> map.filterKeys { !it.startsWith(prefix) } }
    }
}

/**
 * Stateful [PracticeLogDao] fake (M38 nudge tests) — unlike [FakePracticeLogDao] (always empty),
 * this stores inserted logs and actually implements [getRecentForSong]/[getRecentForSection] (the
 * same `ORDER BY completed_at DESC LIMIT :limit` semantics as the real Room query), so
 * [com.glissanki.domain.usecase.StatsAggregator.tempoMilestoneReached] has real history to
 * evaluate through [TimerController.completeScheduled] end-to-end.
 */
internal class FakePracticeLogDaoWithLogs(initial: List<PracticeLogEntity> = emptyList()) : PracticeLogDao {
    private val logs = MutableStateFlow(initial)

    override suspend fun insert(log: PracticeLogEntity) {
        logs.update { it + log }
    }

    override suspend fun update(log: PracticeLogEntity) {
        logs.update { list -> list.map { if (it.id == log.id) log else it } }
    }

    override suspend fun delete(log: PracticeLogEntity) {
        logs.update { list -> list.filterNot { it.id == log.id } }
    }

    override suspend fun getById(id: String): PracticeLogEntity? = logs.value.firstOrNull { it.id == id }
    override fun observeBySong(songId: String): Flow<List<PracticeLogEntity>> =
        logs.map { list -> list.filter { it.songId == songId }.sortedByDescending { it.completedAt } }
    override fun observeByDate(date: String): Flow<List<PracticeLogEntity>> =
        logs.map { list -> list.filter { it.practiceDate == date }.sortedByDescending { it.completedAt } }
    override suspend fun getByDate(date: String): List<PracticeLogEntity> =
        logs.value.filter { it.practiceDate == date }.sortedByDescending { it.completedAt }
    override suspend fun getBySong(songId: String): List<PracticeLogEntity> =
        logs.value.filter { it.songId == songId }.sortedByDescending { it.completedAt }
    override fun observeAll(): Flow<List<PracticeLogEntity>> =
        logs.map { list -> list.sortedByDescending { it.completedAt } }
    override suspend fun countBySong(songId: String): Int = logs.value.count { it.songId == songId }
    override suspend fun totalMinutesBySong(songId: String): Int? =
        logs.value.filter { it.songId == songId }.sumOf { it.durationMinutes }
    override suspend fun totalMinutes(): Int? = logs.value.sumOf { it.durationMinutes }
    override suspend fun totalCount(): Int = logs.value.size
    override suspend fun getMostRecentBySong(songId: String): PracticeLogEntity? =
        logs.value.filter { it.songId == songId }.maxByOrNull { it.completedAt }
    override suspend fun getRecentForSong(songId: String, limit: Int): List<PracticeLogEntity> =
        logs.value.filter { it.songId == songId && it.sectionId == null }
            .sortedByDescending { it.completedAt }
            .take(limit)
    override suspend fun getRecentForSection(sectionId: String, limit: Int): List<PracticeLogEntity> =
        logs.value.filter { it.sectionId == sectionId }
            .sortedByDescending { it.completedAt }
            .take(limit)
    override suspend fun getAll(): List<PracticeLogEntity> = logs.value.sortedByDescending { it.completedAt }
    override suspend fun deleteAll() { logs.value = emptyList() }
    override suspend fun deleteBySongIdPrefix(prefix: String) {
        logs.update { list -> list.filterNot { it.songId?.startsWith(prefix) == true } }
    }
}
