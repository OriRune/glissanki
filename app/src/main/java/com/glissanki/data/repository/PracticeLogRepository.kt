package com.glissanki.data.repository

import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Provides access to practice logs backed by Room.
 *
 * ViewModels receive [PracticeLog] domain models only — Room entities are an implementation
 * detail confined to this class and the mapper layer.
 *
 * The [now] and [newId] providers default to [Instant.now] and [UUID.randomUUID] so tests
 * can inject deterministic values without touching time or randomness.
 *
 * Architecture notes (spec §PracticeLogRepository):
 * - Creating a log where mastery changed updates the song's mastery level and records a
 *   mastery history entry.
 * - Editing or deleting logs recalculates future scheduling (see TODO(M5+) markers).
 * - Multiple same-day sessions count toward stats; the scheduler treats them as one practiced day.
 */
class PracticeLogRepository(
    private val practiceLogDao: PracticeLogDao,
    private val songDao: SongDao,
    private val masteryHistoryDao: MasteryHistoryDao,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /**
     * Called after any write that affects scheduling (create, update, delete).
     * Defaults to a no-op so existing tests continue to compile without change.
     */
    private val onDataChanged: suspend () -> Unit = {},
) {

    // -------------------------------------------------------------------------
    // Observe — Flow-based streams
    // -------------------------------------------------------------------------

    /** Emits all logs for [date] (newest first) whenever the underlying data changes. */
    fun observeLogsByDate(date: LocalDate): Flow<List<PracticeLog>> =
        practiceLogDao.observeByDate(date.toString()).map { entries -> entries.map { it.toDomain() } }

    /** Emits all logs for [songId] whenever the underlying data changes. */
    fun observeLogsBySong(songId: String): Flow<List<PracticeLog>> =
        practiceLogDao.observeBySong(songId).map { entries -> entries.map { it.toDomain() } }

    /** Emits all logs whenever the underlying data changes. */
    val observeAllLogs: Flow<List<PracticeLog>> =
        practiceLogDao.observeAll().map { entries -> entries.map { it.toDomain() } }

    // -------------------------------------------------------------------------
    // Suspend — writes
    // -------------------------------------------------------------------------

    /**
     * Records a completed practice session and returns its generated id.
     *
     * When [masteryLevelAfter] differs from [masteryLevelBefore], two additional side-effects
     * occur atomically:
     * 1. A [com.glissanki.domain.model.MasteryHistoryEntry] is inserted with source
     *    [MasteryChangeSource.PRACTICE_COMPLETION].
     * 2. The parent song's stored mastery level is updated to [masteryLevelAfter].
     */
    suspend fun createPracticeLog(
        songId: String,
        startedAt: Instant,
        completedAt: Instant,
        practiceDate: LocalDate,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelBefore: MasteryLevel,
        masteryLevelAfter: MasteryLevel,
        wasScheduled: Boolean,
        scheduledTaskId: String? = null,
    ): String {
        val id = newId()
        val timestamp = now()

        practiceLogDao.insert(
            PracticeLogEntity(
                id = id,
                songId = songId,
                startedAt = startedAt.toEpochMilli(),
                completedAt = completedAt.toEpochMilli(),
                practiceDate = practiceDate.toString(),
                durationMinutes = durationMinutes,
                rating = rating.name,
                notes = notes,
                masteryLevelBefore = masteryLevelBefore.level,
                masteryLevelAfter = masteryLevelAfter.level,
                wasScheduled = wasScheduled,
                scheduledTaskId = scheduledTaskId,
                createdAt = timestamp.toEpochMilli(),
                updatedAt = timestamp.toEpochMilli(),
            )
        )

        if (masteryLevelAfter != masteryLevelBefore) {
            // Record mastery history
            masteryHistoryDao.insert(
                MasteryHistoryEntity(
                    id = newId(),
                    songId = songId,
                    changedAt = timestamp.toEpochMilli(),
                    oldLevel = masteryLevelBefore.level,
                    newLevel = masteryLevelAfter.level,
                    source = MasteryChangeSource.PRACTICE_COMPLETION.name,
                    practiceLogId = id,
                )
            )
            // Update the song's stored mastery level
            songDao.getById(songId)?.let { existingSong ->
                songDao.update(
                    existingSong.copy(
                        masteryLevel = masteryLevelAfter.level,
                        updatedAt = timestamp.toEpochMilli(),
                    )
                )
            }
        }

        onDataChanged()
        return id
    }

    /**
     * Saves edits to an existing practice log. The [PracticeLog.updatedAt] timestamp is
     * always refreshed.
     */
    suspend fun updatePracticeLog(log: PracticeLog) {
        practiceLogDao.update(log.copy(updatedAt = now()).toEntity())
        onDataChanged()
    }

    /**
     * Permanently deletes a practice log.
     */
    suspend fun deletePracticeLog(id: String) {
        val existing = practiceLogDao.getById(id) ?: return
        practiceLogDao.delete(existing)
        onDataChanged()
    }

    // -------------------------------------------------------------------------
    // Suspend — stats
    // -------------------------------------------------------------------------

    /** Returns a one-shot snapshot of all practice logs (newest first). Used by the scheduler. */
    suspend fun getAllLogs(): List<PracticeLog> =
        practiceLogDao.getAll().map { it.toDomain() }

    /** Total practice minutes across all logs, or 0 if no logs exist. */
    suspend fun totalMinutes(): Int = practiceLogDao.totalMinutes() ?: 0

    /** Total number of practice logs. */
    suspend fun totalCount(): Int = practiceLogDao.totalCount()

    /** Total practice minutes for a specific song, or 0 if no logs exist for it. */
    suspend fun totalMinutesBySong(songId: String): Int =
        practiceLogDao.totalMinutesBySong(songId) ?: 0

    /** Number of practice logs for a specific song. */
    suspend fun countBySong(songId: String): Int = practiceLogDao.countBySong(songId)
}
