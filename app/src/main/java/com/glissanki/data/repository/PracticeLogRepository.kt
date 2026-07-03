package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.dao.SongSchedulingStateDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.repository.PracticeLogRepository as DomainPracticeLogRepository
import com.glissanki.domain.scheduler.StabilityUpdate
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
    /**
     * Optional (M33) — updates the song's [com.glissanki.domain.model.SongSchedulingState] stability
     * on every logged session. Null in JVM tests using fake DAOs (Room can't run on the JVM);
     * [createPracticeLog] simply skips the stability update in that case, matching how [database]
     * being null already degrades transaction-wrapping.
     */
    private val songSchedulingStateDao: SongSchedulingStateDao? = null,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /**
     * Optional Room handle used to wrap multi-step writes in a transaction. Null in JVM tests
     * that construct this repository with in-memory fake DAOs (Room can't run on the JVM) —
     * [inTransaction] falls back to running the block un-transacted in that case.
     */
    private val database: GlissankiDatabase? = null,
    /**
     * Called after any write that affects scheduling (create, update, delete).
     * Defaults to a no-op so existing tests continue to compile without change.
     */
    private val onDataChanged: suspend () -> Unit = {},
) : DomainPracticeLogRepository {

    private suspend fun <R> inTransaction(block: suspend () -> R): R =
        database?.withTransaction { block() } ?: block()

    // -------------------------------------------------------------------------
    // Observe — Flow-based streams
    // -------------------------------------------------------------------------

    /** Emits all logs for [date] (newest first) whenever the underlying data changes. */
    fun observeLogsByDate(date: LocalDate): Flow<List<PracticeLog>> =
        practiceLogDao.observeByDate(date.toString()).map { entries -> entries.mapNotNull { it.toDomain() } }

    /** Emits all logs for [songId] whenever the underlying data changes. */
    fun observeLogsBySong(songId: String): Flow<List<PracticeLog>> =
        practiceLogDao.observeBySong(songId).map { entries -> entries.mapNotNull { it.toDomain() } }

    /** Emits all logs whenever the underlying data changes. */
    val observeAllLogs: Flow<List<PracticeLog>> =
        practiceLogDao.observeAll().map { entries -> entries.mapNotNull { it.toDomain() } }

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
    override suspend fun createPracticeLog(
        songId: String?,
        startedAt: Instant,
        completedAt: Instant,
        practiceDate: LocalDate,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelBefore: MasteryLevel,
        masteryLevelAfter: MasteryLevel,
        wasScheduled: Boolean,
        scheduledTaskId: String?,
    ): String {
        val id = newId()
        val timestamp = now()

        inTransaction {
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

            if (songId != null && masteryLevelAfter != masteryLevelBefore) {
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

            // M33: advance the song's adaptive-scheduling stability by this session's rating.
            // Uses masteryLevelAfter (the level effective going forward, not the possibly-stale
            // pre-session level) for the per-level growth cap, and the song's own difficulty
            // (unaffected by this log) for the growth-penalty. Skipped for song-less "log time
            // only" sessions, matching the NMFP skip above.
            if (songId != null && songSchedulingStateDao != null) {
                songDao.getById(songId)?.let { song ->
                    val previous = songSchedulingStateDao.getBySong(songId)?.toDomain()
                        ?: StabilityUpdate.initial(song.toDomain())
                    val updated = StabilityUpdate.apply(
                        state = previous,
                        rating = rating,
                        difficulty = song.difficulty,
                        masteryLevel = masteryLevelAfter,
                        practiceDate = practiceDate,
                    )
                    songSchedulingStateDao.upsert(updated.toEntity())
                }
            }
        }

        onDataChanged()
        return id
    }

    /**
     * Saves edits to an existing practice log. The [PracticeLog.updatedAt] timestamp is
     * always refreshed.
     *
     * Mastery reconciliation (last-word heuristic):
     * 1. The linked mastery-history entry (if any) is deleted and re-inserted with source
     *    [MasteryChangeSource.PRACTICE_LOG_EDIT]. If the new after-level == before-level, the
     *    history entry is removed and not replaced.
     * 2. If the log's song changed, the old song's mastery is reverted when this log was the
     *    last-word owner (song.masteryLevel == old log's after-level).
     * 3. The target song's mastery is updated when this log owns the level (same-song edit where
     *    current level == old after-level, or song move where it always applies). If the edit
     *    clears the mastery change entirely (after == before, same song), the song is reverted
     *    instead when this log was the last-word owner.
     *
     * [PracticeLog.masteryLevelBefore] is not user-editable and is preserved from the stored log.
     */
    suspend fun updatePracticeLog(log: PracticeLog) {
        val ts = now()

        inTransaction {
            val old = practiceLogDao.getById(log.id)

            // 1. Persist the edited row.
            practiceLogDao.update(log.copy(updatedAt = ts).toEntity())

            // 2. Linked history: delete-then-reinsert (idempotent; handles PRACTICE_COMPLETION
            //    and PRACTICE_LOG_EDIT equally). Song-less logs never own a mastery history entry.
            masteryHistoryDao.getByPracticeLogId(log.id).forEach { masteryHistoryDao.delete(it) }
            val logSongId = log.songId
            if (logSongId != null && log.masteryLevelAfter != log.masteryLevelBefore) {
                masteryHistoryDao.insert(
                    MasteryHistoryEntity(
                        id = newId(),
                        songId = logSongId,
                        changedAt = ts.toEpochMilli(),
                        oldLevel = log.masteryLevelBefore.level,
                        newLevel = log.masteryLevelAfter.level,
                        source = MasteryChangeSource.PRACTICE_LOG_EDIT.name,
                        practiceLogId = log.id,
                    )
                )
            }

            if (old != null) {
                val oldSongId = old.songId
                // 3. Old-song rollback: if the log moved to a new song and the old song's current
                //    mastery was owned by this log, revert the old song.
                if (oldSongId != null && old.songId != log.songId && old.masteryLevelAfter != old.masteryLevelBefore) {
                    songDao.getById(oldSongId)?.let { oldSong ->
                        if (oldSong.masteryLevel == old.masteryLevelAfter) {
                            songDao.update(
                                oldSong.copy(
                                    masteryLevel = old.masteryLevelBefore,
                                    updatedAt = ts.toEpochMilli(),
                                )
                            )
                        }
                    }
                }

                // 4. Target-song mastery apply / revert (last-word heuristic). Song-less logs have
                //    nothing to apply/revert.
                logSongId?.let { songDao.getById(it) }?.let { targetSong ->
                    if (log.masteryLevelAfter != log.masteryLevelBefore) {
                        // Mastery still present after edit: apply new level to the target song when
                        // this log owns it. For song moves, always apply (the log is new to this song).
                        // For same-song edits, only when the song's current level == the old after-level.
                        val shouldApply = when {
                            old.songId != log.songId -> true
                            targetSong.masteryLevel == old.masteryLevelAfter -> true
                            else -> false
                        }
                        if (shouldApply) {
                            songDao.update(
                                targetSong.copy(
                                    masteryLevel = log.masteryLevelAfter.level,
                                    updatedAt = ts.toEpochMilli(),
                                )
                            )
                        }
                    } else if (old.masteryLevelAfter != old.masteryLevelBefore && old.songId == log.songId) {
                        // Mastery cleared by edit (after == before, was changed before, same song):
                        // if this log owned the level, revert the song.
                        if (targetSong.masteryLevel == old.masteryLevelAfter) {
                            songDao.update(
                                targetSong.copy(
                                    masteryLevel = old.masteryLevelBefore,
                                    updatedAt = ts.toEpochMilli(),
                                )
                            )
                        }
                    }
                    // Else: no mastery change before or after — song level is unaffected.
                }
            }
        }

        onDataChanged()
    }

    /**
     * Permanently deletes a practice log.
     *
     * Mastery reconciliation (last-word heuristic):
     * - The linked mastery-history entry (if any) is removed.
     * - If this log raised the song's mastery and still owns that level
     *   (song.masteryLevel == this log's after-level), the song reverts to this log's before-level.
     *   Out-of-order deletes (log is not the last-word owner) leave the song level untouched.
     */
    suspend fun deletePracticeLog(id: String) {
        val ts = now()

        inTransaction {
            val existing = practiceLogDao.getById(id) ?: return@inTransaction

            // Delete any linked mastery-history entry (PRACTICE_COMPLETION or PRACTICE_LOG_EDIT).
            masteryHistoryDao.getByPracticeLogId(id).forEach { masteryHistoryDao.delete(it) }

            // Last-word revert: restore the song's mastery level only when this log is the current owner.
            val existingSongId = existing.songId
            if (existingSongId != null && existing.masteryLevelAfter != existing.masteryLevelBefore) {
                songDao.getById(existingSongId)?.let { song ->
                    if (song.masteryLevel == existing.masteryLevelAfter) {
                        songDao.update(
                            song.copy(
                                masteryLevel = existing.masteryLevelBefore,
                                updatedAt = ts.toEpochMilli(),
                            )
                        )
                    }
                }
            }

            practiceLogDao.delete(existing)
        }
        onDataChanged()
    }

    // -------------------------------------------------------------------------
    // Suspend — stats
    // -------------------------------------------------------------------------

    /** Returns a one-shot snapshot of all practice logs (newest first). Used by the scheduler. */
    override suspend fun getAllLogs(): List<PracticeLog> =
        practiceLogDao.getAll().mapNotNull { it.toDomain() }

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
