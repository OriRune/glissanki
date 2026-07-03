package com.glissanki.ui.screens.timer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import com.glissanki.domain.timer.SavedTimerState
import com.glissanki.domain.timer.TimerCompletionAlarmScheduler
import com.glissanki.domain.timer.TimerStatePersistence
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
    ): Triple<TimerController, FakeTimerStatePersistence, FakeTimerCompletionAlarmScheduler> {
        val persistence = FakeTimerStatePersistence(saved)
        val alarmScheduler = FakeTimerCompletionAlarmScheduler()
        val settingsRepository = SettingsRepository(
            PreferenceDataStoreFactory.create(
                scope = this,
                produceFile = { tempFolder.newFile("timer_test_${fileCounter++}.preferences_pb") },
            ),
        )
        val songRepository = SongRepository(FakeSongDao(), FakeMasteryHistoryDao(), FakeSongTagDao())
        val scheduleRepository = ScheduleRepository(scheduledTaskDao)
        val practiceLogRepository = PracticeLogRepository(FakePracticeLogDao(), FakeSongDao(), FakeMasteryHistoryDao())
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
    fun restore_expiredRunningSnapshot_entersCompleted() = runTest {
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
        assertTrue(persistence.cleared)
        assertTrue("expired RUNNING restore must cancel any stray alarm", alarmScheduler.cancelCount > 0)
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
}

// ─────────────────────────────────────────────────────────────────────────
// Fakes
// ─────────────────────────────────────────────────────────────────────────

private class FakeTimerStatePersistence(initial: SavedTimerState?) : TimerStatePersistence {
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

private class FakeTimerCompletionAlarmScheduler : TimerCompletionAlarmScheduler {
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

private class FakeSongDao : SongDao {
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

private class FakeMasteryHistoryDao : MasteryHistoryDao {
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

private class FakeSongTagDao : SongTagDao {
    override suspend fun insert(tag: SongTagEntity) = Unit
    override suspend fun deleteForSong(songId: String) = Unit
    override fun observeAll(): Flow<List<SongTagEntity>> = flowOf(emptyList())
    override fun observeTagsForSong(songId: String): Flow<List<String>> = flowOf(emptyList())
    override fun observeDistinctTags(): Flow<List<String>> = flowOf(emptyList())
    override suspend fun getAll(): List<SongTagEntity> = emptyList()
    override suspend fun deleteAll() = Unit
}

private class FakeScheduledTaskDao : ScheduledTaskDao {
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

/** Like [FakeScheduledTaskDao], but returns caller-supplied tasks keyed by ISO date string. */
private class FakeScheduledTaskDaoWithTasks(
    private val tasksByDate: Map<String, List<ScheduledTaskEntity>>,
) : ScheduledTaskDao {
    override suspend fun insertTask(task: ScheduledTaskEntity) = Unit
    override suspend fun insertTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun updateTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTask(task: ScheduledTaskEntity) = Unit
    override suspend fun deleteTaskSong(taskSong: ScheduledTaskSongEntity) = Unit
    override suspend fun getTaskById(id: String): ScheduledTaskEntity? = null
    override fun observeByDate(date: String): Flow<List<ScheduledTaskEntity>> = flowOf(tasksByDate[date].orEmpty())
    override suspend fun getByDate(date: String): List<ScheduledTaskEntity> = tasksByDate[date].orEmpty()
    override fun observeByDateWithSongs(date: String): Flow<List<ScheduledTaskWithSongs>> =
        flowOf(tasksByDate[date].orEmpty().map { ScheduledTaskWithSongs(it, emptyList()) })
    override suspend fun getByDateWithSongs(date: String): List<ScheduledTaskWithSongs> =
        tasksByDate[date].orEmpty().map { ScheduledTaskWithSongs(it, emptyList()) }
    override suspend fun getAllWithSongs(): List<ScheduledTaskWithSongs> =
        tasksByDate.values.flatten().map { ScheduledTaskWithSongs(it, emptyList()) }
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

private class FakePracticeLogDao : PracticeLogDao {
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
    override suspend fun getAll(): List<PracticeLogEntity> = emptyList()
    override suspend fun deleteAll() = Unit
    override suspend fun deleteBySongIdPrefix(prefix: String) = Unit
}
