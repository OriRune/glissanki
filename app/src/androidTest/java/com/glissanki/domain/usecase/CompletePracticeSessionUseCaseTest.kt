package com.glissanki.domain.usecase

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.SongCompletionInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented tests for [CompletePracticeSessionUseCase].
 *
 * Verifies that the extraction of completion logic from [com.glissanki.ui.screens.today.TodayViewModel]
 * preserves the exact same mastery-history, NMFP, and task-marking behaviour, guarding against
 * regressions to the M9/M10 verified contract.
 *
 * Uses an in-memory Room database with fixed clock / id providers for determinism.
 */
@RunWith(AndroidJUnit4::class)
class CompletePracticeSessionUseCaseTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var songRepo: SongRepository
    private lateinit var practiceLogRepo: PracticeLogRepository
    private lateinit var scheduleRepo: ScheduleRepository
    private lateinit var sectionRepo: SectionRepository
    private lateinit var useCase: CompletePracticeSessionUseCase

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0
    private lateinit var seedSongId: String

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
        practiceLogRepo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = sharedNewId,
            database = db,
        )
        scheduleRepo = ScheduleRepository(
            scheduledTaskDao = db.scheduledTaskDao(),
            now = { fixedNow },
            database = db,
        )
        sectionRepo = SectionRepository(
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = sharedNewId,
        )
        useCase = CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            sectionRepository = sectionRepo,
        )

        seedSongId = songRepo.createSong("Moonlight Sonata", "Beethoven", "Piano", 5)
    }

    @After
    fun tearDown() { db.close() }

    // ─────────────────────────────────────────────────────────────────────────
    // completeScheduled — basic log creation
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_writesOnePracticeLogPerSongSlot() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.EASY,
                    notes = "Went well",
                    masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                    needsMoreFrequentPractice = false,
                )
            ),
        )

        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(1, logs.size)
        assertEquals(25, logs[0].durationMinutes)
        assertEquals(SessionRating.EASY, logs[0].rating)
        assertEquals("Went well", logs[0].notes)
        assertTrue(logs[0].wasScheduled)
        assertEquals(task.id, logs[0].scheduledTaskId)
    }

    @Test
    fun completeScheduled_marksTaskCompleted() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(defaultCompletion(seedSongId)),
        )

        val tasks = scheduleRepo.getTasksForDate(LocalDate.now())
        val completed = tasks.firstOrNull { it.id == task.id }
        assertNotNull("Task must still be present after completion", completed)
        assertEquals(ScheduledTaskStatus.COMPLETED, completed!!.status)
    }

    @Test
    fun completeScheduled_masteryChange_writesHistoryAndUpdatesSong() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.NORMAL,
                    notes = "",
                    masteryLevelAfter = MasteryLevel.LEARNING_SECTIONS,
                    needsMoreFrequentPractice = false,
                )
            ),
        )

        // Mastery history written.
        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals("PRACTICE_COMPLETION", history[0].source)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, history[0].oldLevel)
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, history[0].newLevel)

        // Song mastery updated.
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    @Test
    fun completeScheduled_nmfpChanged_updatesSong() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.NORMAL,
                    notes = "",
                    masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                    needsMoreFrequentPractice = true,
                )
            ),
        )

        assertTrue(db.songDao().getById(seedSongId)!!.needsMoreFrequentPractice)
    }

    @Test
    fun completeScheduled_nmfpUnchanged_doesNotWriteExtraHistory() = runTest {
        // Seed song has NMFP = false (default). Complete with NMFP = false → no spurious MANUAL entry.
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(defaultCompletion(seedSongId)),
        )

        // No mastery-history entries (no mastery change, no NMFP manual-change entry).
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Section-split slots (M37c) — two ScheduledTaskSong rows sharing one songId
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_sectionSplitTask_writesTwoLogsAndUpdatesEachSectionMasteryIndependently() = runTest {
        val secAId = sectionRepo.addSection(seedSongId, "Exposition")
        val secBId = sectionRepo.addSection(seedSongId, "Coda")

        val taskId = "task-${++idCounter}"
        val task = ScheduledTask(
            id = taskId,
            scheduledDate = LocalDate.now(),
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = false,
            isGrouped = false,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = listOf(
                ScheduledTaskSong(taskId = taskId, songId = seedSongId, allocatedMinutes = 10, displayOrder = 0, sectionId = secAId),
                ScheduledTaskSong(taskId = taskId, songId = seedSongId, allocatedMinutes = 15, displayOrder = 1, sectionId = secBId),
            ),
        )
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.NORMAL,
                    notes = "Section A notes",
                    masteryLevelAfter = MasteryLevel.LEARNING_SECTIONS,
                    needsMoreFrequentPractice = false,
                    sectionId = secAId,
                ),
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.HARD,
                    notes = "Section B notes",
                    masteryLevelAfter = MasteryLevel.FROM_MEMORY,
                    needsMoreFrequentPractice = false,
                    sectionId = secBId,
                ),
            ),
        )

        // Two distinct logs written, one per section.
        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(2, logs.size)
        val logA = logs.first { it.sectionId == secAId }
        val logB = logs.first { it.sectionId == secBId }
        assertEquals(10, logA.durationMinutes)
        assertEquals("Section A notes", logA.notes)
        assertEquals(15, logB.durationMinutes)
        assertEquals("Section B notes", logB.notes)

        // Each section's mastery updated independently.
        val sections = db.sectionDao().getAll().associateBy { it.id }
        assertEquals(MasteryLevel.LEARNING_SECTIONS.level, sections.getValue(secAId).masteryLevel)
        assertEquals(MasteryLevel.FROM_MEMORY.level, sections.getValue(secBId).masteryLevel)

        // The parent song's own mastery is untouched by section-targeted logs.
        assertEquals(MasteryLevel.NEW_UNFAMILIAR.level, db.songDao().getById(seedSongId)!!.masteryLevel)

        // Section-targeted logs never write a song-scoped mastery_history row.
        assertTrue(db.masteryHistoryDao().getBySong(seedSongId).isEmpty())

        // Task still marked completed even though its slots share a songId.
        val tasks = scheduleRepo.getTasksForDate(LocalDate.now())
        assertEquals(ScheduledTaskStatus.COMPLETED, tasks.first { it.id == taskId }.status)
    }

    @Test
    fun completeScheduled_sectionTargetedSlot_masteryLevelBeforeUsesSectionsOwnLevel_notSongs() = runTest {
        // Seed song stays at its default (NEW_UNFAMILIAR); bump only the section's mastery so the
        // two diverge — masteryLevelBefore must reflect the SECTION's level, not the song's.
        val secId = sectionRepo.addSection(seedSongId, "Development")
        sectionRepo.setSectionMastery(secId, MasteryLevel.AT_TEMPO_WITH_REFERENCE)

        val taskId = "task-${++idCounter}"
        val task = ScheduledTask(
            id = taskId,
            scheduledDate = LocalDate.now(),
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = false,
            isGrouped = false,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = listOf(
                ScheduledTaskSong(taskId = taskId, songId = seedSongId, allocatedMinutes = 20, displayOrder = 0, sectionId = secId),
            ),
        )
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.NORMAL,
                    notes = "",
                    masteryLevelAfter = MasteryLevel.AT_TEMPO_WITH_REFERENCE,
                    needsMoreFrequentPractice = false,
                    sectionId = secId,
                )
            ),
        )

        val log = practiceLogRepo.observeLogsBySong(seedSongId).first().single()
        assertEquals(MasteryLevel.AT_TEMPO_WITH_REFERENCE, log.masteryLevelBefore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Achieved tempo (M38 Step 3) — pure data field, no mastery/scheduling interaction
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_withAchievedTempo_persistsItOnTheLog() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(
                SongCompletionInput(
                    songId = seedSongId,
                    rating = SessionRating.NORMAL,
                    notes = "",
                    masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                    needsMoreFrequentPractice = false,
                    achievedTempoBpm = 96,
                )
            ),
        )

        val log = practiceLogRepo.observeLogsBySong(seedSongId).first().single()
        assertEquals(96, log.achievedTempoBpm)
    }

    @Test
    fun completeScheduled_withoutAchievedTempo_persistsNull() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(defaultCompletion(seedSongId)),
        )

        val log = practiceLogRepo.observeLogsBySong(seedSongId).first().single()
        assertNull(log.achievedTempoBpm)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tempo-milestone nudge (M38) — end-to-end wiring
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Section-targeted slots share [seedSongId], so this reuses a single [CompletePracticeSessionUseCase]
     * built with a per-call-incrementing clock — [fixedNow] alone would give every session the
     * same `completedAt`, making the DAO's `ORDER BY completed_at DESC` tie-break (and therefore
     * "the last 3") database-implementation-dependent rather than deterministic.
     */
    private fun useCaseWithIncrementingClock(): CompletePracticeSessionUseCase {
        var callCount = 0
        return CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            sectionRepository = sectionRepo,
            now = { fixedNow.plusSeconds((callCount++) * 60L) },
        )
    }

    private fun sectionTask(sectionId: String): ScheduledTask {
        val taskId = "task-${++idCounter}"
        return ScheduledTask(
            id = taskId,
            scheduledDate = LocalDate.now(),
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = false,
            isGrouped = false,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = listOf(
                ScheduledTaskSong(taskId = taskId, songId = seedSongId, allocatedMinutes = 15, displayOrder = 0, sectionId = sectionId),
            ),
        )
    }

    private fun sectionCompletion(sectionId: String, bpm: Int, masteryAfter: MasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE) =
        SongCompletionInput(
            songId = seedSongId,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelAfter = masteryAfter,
            needsMoreFrequentPractice = false,
            sectionId = sectionId,
            achievedTempoBpm = bpm,
        )

    /** Whole-song counterpart of [sectionCompletion] — no [SongCompletionInput.sectionId]. */
    private fun wholeSongCompletion(songId: String, bpm: Int, masteryAfter: MasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE) =
        SongCompletionInput(
            songId = songId,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelAfter = masteryAfter,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = bpm,
        )

    @Test
    fun completeScheduled_thirdConsecutiveSectionTempoHit_crossesMilestone() = runTest {
        val secId = sectionRepo.addSection(seedSongId, "Development")
        sectionRepo.setSectionMastery(secId, MasteryLevel.SLOW_WITH_REFERENCE)
        sectionRepo.setSectionTargetTempo(secId, 90)
        val clockedUseCase = useCaseWithIncrementingClock()

        // Sessions 1 and 2 hit target but haven't yet reached the 3rd-in-a-row threshold.
        val task1 = sectionTask(secId); scheduleRepo.insertTask(task1)
        assertTrue(clockedUseCase.completeScheduled(task1, listOf(sectionCompletion(secId, 92))).isEmpty())

        val task2 = sectionTask(secId); scheduleRepo.insertTask(task2)
        assertTrue(clockedUseCase.completeScheduled(task2, listOf(sectionCompletion(secId, 95))).isEmpty())

        // Session 3 — the 3rd consecutive hit — crosses the threshold.
        val task3 = sectionTask(secId); scheduleRepo.insertTask(task3)
        val crossings = clockedUseCase.completeScheduled(task3, listOf(sectionCompletion(secId, 100)))

        assertEquals(1, crossings.size)
        assertEquals(seedSongId, crossings[0].songId)
        assertEquals(secId, crossings[0].sectionId)
    }

    @Test
    fun completeScheduled_alreadyAdvancedPastL3_doesNotCrossMilestoneEvenWith3Hits() = runTest {
        val secId = sectionRepo.addSection(seedSongId, "Development")
        sectionRepo.setSectionMastery(secId, MasteryLevel.SLOW_WITH_REFERENCE)
        sectionRepo.setSectionTargetTempo(secId, 90)
        val clockedUseCase = useCaseWithIncrementingClock()

        val task1 = sectionTask(secId); scheduleRepo.insertTask(task1)
        clockedUseCase.completeScheduled(task1, listOf(sectionCompletion(secId, 92)))
        val task2 = sectionTask(secId); scheduleRepo.insertTask(task2)
        clockedUseCase.completeScheduled(task2, listOf(sectionCompletion(secId, 95)))

        // This 3rd session hits tempo too, but the user already manually advanced the section to
        // L4 as part of THIS completion — the suggestion would be moot, so it must not fire.
        val task3 = sectionTask(secId); scheduleRepo.insertTask(task3)
        val crossings = clockedUseCase.completeScheduled(
            task3,
            listOf(sectionCompletion(secId, 100, masteryAfter = MasteryLevel.AT_TEMPO_WITH_REFERENCE)),
        )

        assertTrue(crossings.isEmpty())
    }

    @Test
    fun completeScheduled_dipBreaksStreak_doesNotCrossMilestone() = runTest {
        val secId = sectionRepo.addSection(seedSongId, "Development")
        sectionRepo.setSectionMastery(secId, MasteryLevel.SLOW_WITH_REFERENCE)
        sectionRepo.setSectionTargetTempo(secId, 90)
        val clockedUseCase = useCaseWithIncrementingClock()

        val task1 = sectionTask(secId); scheduleRepo.insertTask(task1)
        clockedUseCase.completeScheduled(task1, listOf(sectionCompletion(secId, 92)))

        // A miss (no achievedTempoBpm recorded) breaks the streak.
        val task2 = sectionTask(secId); scheduleRepo.insertTask(task2)
        val missCompletion = SongCompletionInput(
            songId = seedSongId,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
            needsMoreFrequentPractice = false,
            sectionId = secId,
            achievedTempoBpm = null,
        )
        clockedUseCase.completeScheduled(task2, listOf(missCompletion))

        val task3 = sectionTask(secId); scheduleRepo.insertTask(task3)
        val crossings = clockedUseCase.completeScheduled(task3, listOf(sectionCompletion(secId, 100)))

        // Only 1 consecutive hit since the dip (this 3rd session) — not 3 in a row.
        assertTrue(crossings.isEmpty())
    }

    /**
     * All 3 tests above use a section-targeted slot; this exercises the WHOLE-SONG branch
     * (`sectionId == null`, [SongRepository.getSong]/[SongRepository]'s own `targetTempoBpm`,
     * `getRecentLogsForSong`) end-to-end through the use case, which previously had zero coverage.
     */
    @Test
    fun completeScheduled_thirdConsecutiveWholeSongTempoHit_crossesMilestoneWithNullSectionId() = runTest {
        songRepo.updateSong(
            songRepo.getSong(seedSongId)!!.copy(
                masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
                targetTempoBpm = 90,
            )
        )
        val clockedUseCase = useCaseWithIncrementingClock()

        // Sessions 1 and 2 hit target but haven't yet reached the 3rd-in-a-row threshold.
        val task1 = buildTask(seedSongId, allocatedMinutes = 25); scheduleRepo.insertTask(task1)
        assertTrue(clockedUseCase.completeScheduled(task1, listOf(wholeSongCompletion(seedSongId, 92))).isEmpty())

        val task2 = buildTask(seedSongId, allocatedMinutes = 25); scheduleRepo.insertTask(task2)
        assertTrue(clockedUseCase.completeScheduled(task2, listOf(wholeSongCompletion(seedSongId, 95))).isEmpty())

        // Session 3 — the 3rd consecutive hit — crosses the threshold.
        val task3 = buildTask(seedSongId, allocatedMinutes = 25); scheduleRepo.insertTask(task3)
        val crossings = clockedUseCase.completeScheduled(task3, listOf(wholeSongCompletion(seedSongId, 100)))

        assertEquals(1, crossings.size)
        assertEquals(seedSongId, crossings[0].songId)
        assertNull(crossings[0].sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // logUnscheduled — achieved tempo & tempo-milestone nudge (M38 parity with completeScheduled)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun logUnscheduled_withAchievedTempo_persistsItOnTheLog() = runTest {
        useCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = LocalDate.now(),
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = 96,
        )

        val log = practiceLogRepo.observeLogsBySong(seedSongId).first().single()
        assertEquals(96, log.achievedTempoBpm)
    }

    /**
     * Real-DB counterpart of the JVM-fake-based test with the same name in
     * `app/src/test/.../CompletePracticeSessionUseCaseTest.kt` — exercises the whole-song
     * milestone branch (`sectionId == null`) end-to-end through Room, mirroring
     * [completeScheduled_thirdConsecutiveWholeSongTempoHit_crossesMilestoneWithNullSectionId]
     * but via the unscheduled-logging entry point, which previously had zero milestone coverage.
     */
    @Test
    fun logUnscheduled_thirdConsecutiveTempoHit_crossesMilestoneWithNullSectionId() = runTest {
        songRepo.updateSong(
            songRepo.getSong(seedSongId)!!.copy(
                masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
                targetTempoBpm = 90,
            )
        )
        val clockedUseCase = CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            sectionRepository = sectionRepo,
            now = { fixedNow.plusSeconds((++idCounter) * 60L) },
        )

        assertTrue(
            clockedUseCase.logUnscheduled(
                songId = seedSongId,
                durationMinutes = 25,
                rating = SessionRating.NORMAL,
                notes = "",
                date = LocalDate.now(),
                masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
                needsMoreFrequentPractice = false,
                achievedTempoBpm = 92,
            ).isEmpty()
        )
        assertTrue(
            clockedUseCase.logUnscheduled(
                songId = seedSongId,
                durationMinutes = 25,
                rating = SessionRating.NORMAL,
                notes = "",
                date = LocalDate.now(),
                masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
                needsMoreFrequentPractice = false,
                achievedTempoBpm = 95,
            ).isEmpty()
        )

        val crossings = clockedUseCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = LocalDate.now(),
            masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
            needsMoreFrequentPractice = false,
            achievedTempoBpm = 100,
        )

        assertEquals(1, crossings.size)
        assertEquals(seedSongId, crossings[0].songId)
        assertNull(crossings[0].sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // logUnscheduled
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun logUnscheduled_writesUnscheduledLog() = runTest {
        useCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 30,
            rating = SessionRating.HARD,
            notes = "Difficult",
            date = LocalDate.of(2026, 6, 22),
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
        )

        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(1, logs.size)
        assertEquals(30, logs[0].durationMinutes)
        assertEquals(SessionRating.HARD, logs[0].rating)
        assertEquals("Difficult", logs[0].notes)
        assertFalse(logs[0].wasScheduled)
    }

    @Test
    fun logUnscheduled_masteryChange_writesHistoryAndUpdatesSong() = runTest {
        useCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = LocalDate.now(),
            masteryLevelAfter = MasteryLevel.SLOW_WITH_REFERENCE,
            needsMoreFrequentPractice = false,
        )

        val history = db.masteryHistoryDao().getBySong(seedSongId)
        assertEquals(1, history.size)
        assertEquals("PRACTICE_COMPLETION", history[0].source)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, history[0].newLevel)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, db.songDao().getById(seedSongId)!!.masteryLevel)
    }

    @Test
    fun logUnscheduled_nmfpChanged_updatesSong() = runTest {
        useCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 25,
            rating = SessionRating.NORMAL,
            notes = "",
            date = LocalDate.now(),
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = true,
        )

        assertTrue(db.songDao().getById(seedSongId)!!.needsMoreFrequentPractice)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Optional review completion (M20)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_optionalReview_marksCompletedAndWritesLog() = runTest {
        val task = buildTask(seedSongId, allocatedMinutes = 25, isOptionalReview = true)
        scheduleRepo.insertTask(task)

        useCase.completeScheduled(
            task = task,
            completions = listOf(defaultCompletion(seedSongId)),
        )

        // Task marked COMPLETED.
        val tasks = scheduleRepo.getTasksForDate(LocalDate.now())
        val completed = tasks.firstOrNull { it.id == task.id }
        assertNotNull(completed)
        assertEquals(ScheduledTaskStatus.COMPLETED, completed!!.status)

        // Practice log written.
        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(1, logs.size)
        assertTrue(logs[0].wasScheduled)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Multiple same-day sessions (M20)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_multipleSameDaySessions_writesSeparateLogs() = runTest {
        val songBId = songRepo.createSong("Song B", "Composer", "Guitar", 3)

        val task1 = buildTask(seedSongId, allocatedMinutes = 25)
        val task2 = buildTask(songBId, allocatedMinutes = 20)
        scheduleRepo.insertTask(task1)
        scheduleRepo.insertTask(task2)

        useCase.completeScheduled(task = task1, completions = listOf(defaultCompletion(seedSongId)))
        useCase.completeScheduled(task = task2, completions = listOf(defaultCompletion(songBId)))

        // Two separate logs written — one per song.
        val logs1 = practiceLogRepo.observeLogsBySong(seedSongId).first()
        val logs2 = practiceLogRepo.observeLogsBySong(songBId).first()
        assertEquals(1, logs1.size)
        assertEquals(1, logs2.size)
        assertEquals(25, logs1[0].durationMinutes)
        assertEquals(20, logs2[0].durationMinutes)

        // Both tasks marked COMPLETED.
        val tasks = scheduleRepo.getTasksForDate(LocalDate.now())
        val completedIds = tasks.filter { it.status == ScheduledTaskStatus.COMPLETED }.map { it.id }
        assertTrue(task1.id in completedIds)
        assertTrue(task2.id in completedIds)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M21 regression: injected clock, not wall clock (report §2.1 item 3)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun completeScheduled_usesInjectedClockNotWallClock() = runTest {
        // Simulate completing at 00:05 with an injected "yesterday" date — the log must land
        // on the injected date/instant, not the real wall-clock date. Previously
        // CompletePracticeSessionUseCase hard-coded Instant.now()/LocalDate.now(), making
        // midnight-rollover behaviour untestable and clock-dependent.
        val injectedDate = LocalDate.of(2026, 6, 21)
        val injectedNow = Instant.parse("2026-06-22T00:05:00Z")
        val clockedUseCase = CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            now = { injectedNow },
            today = { injectedDate },
        )
        val task = buildTask(seedSongId, allocatedMinutes = 25)
        scheduleRepo.insertTask(task)

        clockedUseCase.completeScheduled(
            task = task,
            completions = listOf(defaultCompletion(seedSongId)),
        )

        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(1, logs.size)
        assertEquals(injectedDate, logs[0].practiceDate)
        assertEquals(injectedNow, logs[0].completedAt)
    }

    @Test
    fun logUnscheduled_usesInjectedNowForTimestamps() = runTest {
        val injectedNow = Instant.parse("2026-06-22T00:05:00Z")
        val clockedUseCase = CompletePracticeSessionUseCase(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            scheduleRepository = scheduleRepo,
            now = { injectedNow },
        )

        clockedUseCase.logUnscheduled(
            songId = seedSongId,
            durationMinutes = 30,
            rating = SessionRating.NORMAL,
            notes = "",
            date = LocalDate.of(2026, 6, 21),
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            needsMoreFrequentPractice = false,
        )

        val logs = practiceLogRepo.observeLogsBySong(seedSongId).first()
        assertEquals(injectedNow, logs[0].completedAt)
        assertEquals(injectedNow.minusSeconds(30 * 60L), logs[0].startedAt)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun buildTask(
        songId: String,
        allocatedMinutes: Int,
        isOptionalReview: Boolean = false,
    ): ScheduledTask {
        val taskId = "task-${++idCounter}"
        return ScheduledTask(
            id = taskId,
            scheduledDate = LocalDate.now(),
            status = ScheduledTaskStatus.SCHEDULED,
            isOptionalReview = isOptionalReview,
            isGrouped = false,
            createdAt = fixedNow,
            updatedAt = fixedNow,
            songs = listOf(
                ScheduledTaskSong(
                    taskId = taskId,
                    songId = songId,
                    allocatedMinutes = allocatedMinutes,
                    displayOrder = 0,
                )
            ),
        )
    }

    private fun defaultCompletion(songId: String) = SongCompletionInput(
        songId = songId,
        rating = SessionRating.NORMAL,
        notes = "",
        masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice = false,
    )
}
