package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.repository.ScheduleRepository as DomainScheduleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

/**
 * Provides access to scheduled practice tasks backed by Room.
 *
 * ViewModels receive [ScheduledTask] domain aggregates only — Room entities are an
 * implementation detail confined to this class and the mapper layer.
 *
 * Each [ScheduledTask] is an aggregate: its [ScheduledTask.songs] list is loaded alongside
 * the task row, so callers always get the full picture without additional queries.
 *
 * The [now] provider defaults to [Instant.now] so tests can inject a deterministic timestamp.
 *
 * Architecture note (spec §ScheduleRepository): converting scheduler forecasts into real tasks
 * for the current day is M5 (scheduler) logic, not M4 — [insertTask] is the storage primitive
 * the scheduler will drive.
 */
class ScheduleRepository(
    private val scheduledTaskDao: ScheduledTaskDao,
    private val now: () -> Instant = Instant::now,
    /**
     * Optional Room handle used to wrap multi-step writes in a transaction. Null in JVM tests
     * that construct this repository with in-memory fake DAOs (Room can't run on the JVM) —
     * [inTransaction] falls back to running the block un-transacted in that case.
     */
    private val database: GlissankiDatabase? = null,
) : DomainScheduleRepository {

    private suspend fun <R> inTransaction(block: suspend () -> R): R =
        database?.withTransaction { block() } ?: block()

    // -------------------------------------------------------------------------
    // Observe — Flow-based streams
    // -------------------------------------------------------------------------

    /**
     * Emits all [ScheduledTask] aggregates for [date] whenever the scheduled_tasks table OR
     * the scheduled_task_songs join table changes — the underlying `@Transaction` relation
     * query (M29, report §3.3) makes Room's invalidation tracker watch both tables, so a
     * change to a task's song list re-triggers this Flow.
     *
     * A row with an unparseable [ScheduledTask.scheduledDate] is skipped rather than crashing
     * the whole Flow mapping.
     */
    fun observeTasksForDate(date: LocalDate): Flow<List<ScheduledTask>> =
        scheduledTaskDao.observeByDateWithSongs(date.toString())
            .map { rows -> rows.mapNotNull { it.toDomain() } }

    // -------------------------------------------------------------------------
    // Suspend — one-shot reads
    // -------------------------------------------------------------------------

    /** Returns a snapshot of all [ScheduledTask] aggregates for [date]. */
    suspend fun getTasksForDate(date: LocalDate): List<ScheduledTask> =
        scheduledTaskDao.getByDateWithSongs(date.toString()).mapNotNull { it.toDomain() }

    /**
     * Returns a one-shot snapshot of ALL stored [ScheduledTask] aggregates (all dates, all
     * statuses). Used by the scheduler to build [com.glissanki.domain.scheduler.SchedulerInput]
     * so it can compute per-song missed/deferred counts over the full history.
     */
    override suspend fun getAllTasks(): List<ScheduledTask> =
        scheduledTaskDao.getAllWithSongs().mapNotNull { it.toDomain() }

    /**
     * Returns all tasks scheduled on or after [fromDate] (used by the scheduler to
     * identify which future tasks may need regenerating).
     */
    suspend fun getFutureFrom(fromDate: LocalDate): List<ScheduledTask> =
        scheduledTaskDao.getFutureFromWithSongs(fromDate.toString()).mapNotNull { it.toDomain() }

    // -------------------------------------------------------------------------
    // Suspend — writes
    // -------------------------------------------------------------------------

    /**
     * Persists a [ScheduledTask] aggregate (task row + all its song join rows).
     * The task entity is inserted first to satisfy the foreign key constraint on the join table.
     */
    suspend fun insertTask(task: ScheduledTask) {
        inTransaction {
            scheduledTaskDao.insertTask(task.toEntity())
            task.songs.forEach { song ->
                scheduledTaskDao.insertTaskSong(song.toEntity())
            }
        }
    }

    /**
     * Replaces all pending (SCHEDULED) tasks for [date] with [tasks] in a single transaction —
     * used by [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] so a recalculation
     * either fully replaces today's schedule or leaves it untouched, never half-deleted.
     */
    override suspend fun replaceScheduledForDate(date: LocalDate, tasks: List<ScheduledTask>) {
        inTransaction {
            deletePendingForDate(date)
            tasks.forEach { insertTask(it) }
        }
    }

    /** Marks a task as [ScheduledTaskStatus.COMPLETED]. */
    override suspend fun markCompleted(taskId: String) = updateStatus(taskId, ScheduledTaskStatus.COMPLETED)

    /** Marks a task as [ScheduledTaskStatus.DEFERRED]. */
    suspend fun markDeferred(taskId: String) = updateStatus(taskId, ScheduledTaskStatus.DEFERRED)

    /**
     * Marks a task as [ScheduledTaskStatus.SCHEDULED] — restores an accidentally deferred task
     * (M41 step 3 "undo defer").
     */
    suspend fun markScheduled(taskId: String) = updateStatus(taskId, ScheduledTaskStatus.SCHEDULED)

    /** Marks a task as [ScheduledTaskStatus.MISSED]. */
    suspend fun markMissed(taskId: String) = updateStatus(taskId, ScheduledTaskStatus.MISSED)

    /** Marks a task as [ScheduledTaskStatus.CANCELLED]. */
    suspend fun markCancelled(taskId: String) = updateStatus(taskId, ScheduledTaskStatus.CANCELLED)

    /**
     * Deletes all tasks in [ScheduledTaskStatus.SCHEDULED] state for [date].
     * Used by the scheduler when regenerating a day's schedule.
     */
    suspend fun deletePendingForDate(date: LocalDate) {
        scheduledTaskDao.deletePendingForDate(date.toString(), ScheduledTaskStatus.SCHEDULED.name)
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private suspend fun updateStatus(taskId: String, status: ScheduledTaskStatus) {
        val existing = scheduledTaskDao.getTaskById(taskId) ?: return
        scheduledTaskDao.updateTask(
            existing.copy(
                status = status.name,
                updatedAt = now().toEpochMilli(),
            )
        )
    }
}
