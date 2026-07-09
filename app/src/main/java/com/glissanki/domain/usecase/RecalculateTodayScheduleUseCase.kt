package com.glissanki.domain.usecase

import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.repository.PracticeLogRepository
import com.glissanki.domain.repository.ScheduleRepository
import com.glissanki.domain.repository.SettingsRepository
import com.glissanki.domain.repository.SongRepository
import com.glissanki.domain.repository.SongSchedulingStateRepository
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.SchedulerInput
import com.glissanki.util.DebugLog
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Materialises today's practice schedule into real [ScheduledTask] rows.
 *
 * This is the bridge between the pure scheduling engine and the persistence layer. It:
 * 1. Assembles a [SchedulerInput] snapshot from all four repositories.
 * 2. Asks [scheduler] for today's session drafts.
 * 3. Deletes only SCHEDULED (not yet acted-upon) tasks for today, preserving COMPLETED,
 *    DEFERRED, MISSED, and CANCELLED records.
 * 4. Persists each draft as a new [ScheduledTask] aggregate.
 *
 * The [now], [newId], and [today] providers default to live implementations and can be
 * overridden in tests for deterministic output.
 *
 * Called by [SongRepository], [PracticeLogRepository], and [SettingsRepository] via their
 * `onDataChanged` hooks whenever data that affects scheduling changes.
 */
class RecalculateTodayScheduleUseCase(
    private val scheduler: PracticeScheduler,
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val scheduleRepository: ScheduleRepository,
    private val settingsRepository: SettingsRepository,
    /** M33 — null in tests/callers that predate the adaptive engine; empty map falls back safely. */
    private val songSchedulingStateRepository: SongSchedulingStateRepository? = null,
    /** M36a — null in tests/callers that predate performance dates; empty map falls back safely. */
    private val setlistRepository: SetlistRepository? = null,
    /** M37b — null in tests/callers that predate sections; empty map falls back safely. */
    private val sectionRepository: SectionRepository? = null,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val today: () -> LocalDate = LocalDate::now,
) {

    /**
     * Runs a full recalculation for today.
     *
     * Idempotent: calling this multiple times is safe — each call clears stale SCHEDULED tasks
     * before writing fresh ones.
     */
    suspend operator fun invoke() {
        val todayDate = today()

        // ── 1. Assemble input snapshot ────────────────────────────────────────
        // A "Running short today" shrink (M34) only overrides dailyTimeBudgetMinutes for the
        // date it was set on — comparing against the injected `today()` here (not inside the
        // repository) keeps this decision deterministic/test-seamed like the rest of the class.
        val baseSettings = settingsRepository.settings.first()
        val runningShort = settingsRepository.runningShortBudget.first()
        val effectiveSettings = if (runningShort != null && runningShort.date == todayDate) {
            baseSettings.copy(dailyTimeBudgetMinutes = runningShort.minutes)
        } else {
            baseSettings
        }
        val input = SchedulerInput(
            activeSongs = songRepository.getActiveSongs(),
            practiceLogs = practiceLogRepository.getAllLogs(),
            existingTasks = scheduleRepository.getAllTasks(),
            settings = effectiveSettings,
            today = todayDate,
            schedulingStates = songSchedulingStateRepository?.getAll() ?: emptyMap(),
            performanceDates = setlistRepository?.getUpcomingPerformanceDatesBySong(todayDate) ?: emptyMap(),
            sectionsBySong = sectionRepository?.getActiveSectionsBySong() ?: emptyMap(),
        )

        // ── 2. Generate today's draft sessions ────────────────────────────────
        val drafts = scheduler.generateTodaySchedule(input)
        DebugLog.d("Scheduler", "RecalculateTodaySchedule: ${drafts.size} draft(s) for $todayDate")

        // ── 3. Replace pending tasks with the fresh drafts, atomically ────────
        // (preserves completed / deferred / missed tasks; a failure mid-replace leaves today
        // untouched rather than half-deleted — see ScheduleRepository.replaceScheduledForDate)
        val tasks = drafts.map { draft ->
            val taskId = newId()
            val timestamp = now()
            ScheduledTask(
                id = taskId,
                scheduledDate = todayDate,
                status = ScheduledTaskStatus.SCHEDULED,
                isOptionalReview = draft.isOptionalReview,
                isGrouped = draft.isGrouped,
                createdAt = timestamp,
                updatedAt = timestamp,
                songs = draft.songs.map { alloc ->
                    ScheduledTaskSong(
                        taskId = taskId,
                        songId = alloc.songId,
                        allocatedMinutes = alloc.allocatedMinutes,
                        displayOrder = alloc.displayOrder,
                        sectionId = alloc.sectionId,
                    )
                },
            )
        }
        scheduleRepository.replaceScheduledForDate(todayDate, tasks)
    }
}
