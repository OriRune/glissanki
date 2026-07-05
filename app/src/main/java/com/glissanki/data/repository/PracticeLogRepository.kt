package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.SectionDao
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
    /**
     * Optional (M37c) — resolves the section-level mastery target for logs with a non-null
     * [PracticeLog.sectionId]. Null in JVM tests using fake DAOs (Room can't run on the JVM);
     * section-targeted mastery reconciliation simply skips in that case, matching how
     * [songSchedulingStateDao] being null already degrades the stability update above.
     */
    private val sectionDao: SectionDao? = null,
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
    /**
     * Called by [deletePracticeLog] with the deleted log's id when [PracticeLog.hasRecording] was
     * true (M40 Step 7, locked decision point 4), so the backing `.m4a` file is cleaned up
     * alongside the row rather than orphaned in `filesDir`. Defaults to a no-op so existing tests
     * (and any caller predating this feature) compile unchanged; wired to
     * [com.glissanki.media.RecordingManager.deleteRecording] by
     * [com.glissanki.di.AppContainer].
     */
    private val deleteRecording: (String) -> Unit = {},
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
        sectionId: String?,
        achievedTempoBpm: Int?,
        id: String?,
        hasRecording: Boolean,
    ): String {
        val id = id ?: newId()
        val timestamp = now()

        inTransaction {
            practiceLogDao.insert(
                PracticeLogEntity(
                    id = id,
                    songId = songId,
                    sectionId = sectionId,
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
                    achievedTempoBpm = achievedTempoBpm,
                    hasRecording = hasRecording,
                )
            )

            if (songId != null && masteryLevelAfter != masteryLevelBefore) {
                if (sectionId != null) {
                    // Section-targeted log: update only the section's mastery level. No
                    // mastery_history row is written — that table is song-scoped only (locked
                    // invariant, M37c) — and the parent song's mastery is never touched here.
                    sectionDao?.getById(sectionId)?.let { existingSection ->
                        sectionDao.update(
                            existingSection.copy(
                                masteryLevel = masteryLevelAfter.level,
                                updatedAt = timestamp.toEpochMilli(),
                            )
                        )
                    }
                } else {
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
     * A section belongs to a specific song, so a cross-song edit forces [effectiveLog]'s
     * [PracticeLog.sectionId] to null — the edited log becomes a whole-song log rather than
     * carrying a section attribution that no longer makes sense (M37c).
     *
     * Mastery reconciliation (last-word heuristic), branched between song and section targets:
     * 1. The linked mastery-history entry (if any) is deleted and re-inserted with source
     *    [MasteryChangeSource.PRACTICE_LOG_EDIT] — but only for whole-song logs
     *    ([effectiveLog]'s [PracticeLog.sectionId] is null). Section-targeted edits never touch
     *    `mastery_history` (that table is song-scoped only). If the new after-level ==
     *    before-level, the history entry is removed and not replaced.
     * 2. If the old row's target (song or section) is no longer the edit's target, that old
     *    target's mastery is reverted when this log was the last-word owner
     *    (target.masteryLevel == old log's after-level).
     * 3. The new target's mastery is updated when this log owns the level (fresh target where
     *    current level == old after-level, or target change where it always applies). If the
     *    edit clears the mastery change entirely (after == before, same target), the target is
     *    reverted instead when this log was the last-word owner.
     *
     * [PracticeLog.masteryLevelBefore] is not user-editable and is preserved from the stored log.
     */
    suspend fun updatePracticeLog(log: PracticeLog) {
        val ts = now()

        inTransaction {
            val old = practiceLogDao.getById(log.id)

            // A song change invalidates any section attribution (the section belongs to the old
            // song only) — force the edited row back to a whole-song log in that case.
            val effectiveLog = if (old != null && old.songId != log.songId) log.copy(sectionId = null) else log

            // 1. Persist the edited row.
            practiceLogDao.update(effectiveLog.copy(updatedAt = ts).toEntity())

            // 2. Linked history: delete-then-reinsert (idempotent; handles PRACTICE_COMPLETION
            //    and PRACTICE_LOG_EDIT equally). Song-less and section-targeted logs never own a
            //    mastery history entry.
            val logSongId = effectiveLog.songId
            // Delete-cleanup always runs, even for logs newly attaching a section — a stale
            // history row from a prior whole-song state must not survive the edit. Only the
            // reinsert half is gated to whole-song logs (section-targeted logs never own one).
            masteryHistoryDao.getByPracticeLogId(effectiveLog.id).forEach { masteryHistoryDao.delete(it) }
            if (effectiveLog.sectionId == null) {
                if (logSongId != null && effectiveLog.masteryLevelAfter != effectiveLog.masteryLevelBefore) {
                    masteryHistoryDao.insert(
                        MasteryHistoryEntity(
                            id = newId(),
                            songId = logSongId,
                            changedAt = ts.toEpochMilli(),
                            oldLevel = effectiveLog.masteryLevelBefore.level,
                            newLevel = effectiveLog.masteryLevelAfter.level,
                            source = MasteryChangeSource.PRACTICE_LOG_EDIT.name,
                            practiceLogId = effectiveLog.id,
                        )
                    )
                }
            }

            if (old != null) {
                val oldSongId = old.songId
                // 3. Old-target rollback: if the edit no longer targets the old row's section (or,
                //    for a whole-song old row, if the log moved to a new song) and that old
                //    target's current mastery was owned by this log, revert the old target.
                if (old.sectionId != null) {
                    if (old.sectionId != effectiveLog.sectionId && old.masteryLevelAfter != old.masteryLevelBefore) {
                        sectionDao?.getById(old.sectionId)?.let { oldSection ->
                            if (oldSection.masteryLevel == old.masteryLevelAfter) {
                                sectionDao.update(
                                    oldSection.copy(
                                        masteryLevel = old.masteryLevelBefore,
                                        updatedAt = ts.toEpochMilli(),
                                    )
                                )
                            }
                        }
                    }
                } else if (
                    oldSongId != null &&
                    old.masteryLevelAfter != old.masteryLevelBefore &&
                    (old.songId != effectiveLog.songId || effectiveLog.sectionId != null)
                ) {
                    // The song is no longer the owner of this log's mastery credit — either the
                    // log moved to a different song, or (same song) a section was newly attached,
                    // making the section the fresh owner instead of the song. Either way the old
                    // song must relinquish credit it no longer should hold.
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

                // 4. Target mastery apply / revert (last-word heuristic), branched on the new
                //    target. Song-less logs have nothing to apply/revert.
                val effectiveSectionId = effectiveLog.sectionId
                if (effectiveSectionId != null) {
                    sectionDao?.getById(effectiveSectionId)?.let { targetSection ->
                        if (effectiveLog.masteryLevelAfter != effectiveLog.masteryLevelBefore) {
                            // Mastery still present after edit: apply new level to the target
                            // section when this log owns it. For a fresh section target, always
                            // apply. For edits within the same section, only when the section's
                            // current level == the old after-level.
                            val shouldApply = when {
                                old.sectionId != effectiveSectionId -> true
                                targetSection.masteryLevel == old.masteryLevelAfter -> true
                                else -> false
                            }
                            if (shouldApply) {
                                sectionDao.update(
                                    targetSection.copy(
                                        masteryLevel = effectiveLog.masteryLevelAfter.level,
                                        updatedAt = ts.toEpochMilli(),
                                    )
                                )
                            }
                        } else if (old.masteryLevelAfter != old.masteryLevelBefore && old.sectionId == effectiveSectionId) {
                            // Mastery cleared by edit (after == before, was changed before, same
                            // section): if this log owned the level, revert the section.
                            if (targetSection.masteryLevel == old.masteryLevelAfter) {
                                sectionDao.update(
                                    targetSection.copy(
                                        masteryLevel = old.masteryLevelBefore,
                                        updatedAt = ts.toEpochMilli(),
                                    )
                                )
                            }
                        }
                        // Else: no mastery change before or after — section level is unaffected.
                    }
                } else {
                    logSongId?.let { songDao.getById(it) }?.let { targetSong ->
                        if (effectiveLog.masteryLevelAfter != effectiveLog.masteryLevelBefore) {
                            // Mastery still present after edit: apply new level to the target song when
                            // this log owns it. For song moves, always apply (the log is new to this song).
                            // Likewise, a log that used to target a section (same song) is a fresh target
                            // for the song too — the song was never the owner of that mastery level before,
                            // so it must always apply rather than checking targetSong's current level.
                            // For same-song, same-target-type edits, only when the song's current level
                            // == the old after-level.
                            val shouldApply = when {
                                old.songId != effectiveLog.songId -> true
                                old.sectionId != null -> true
                                targetSong.masteryLevel == old.masteryLevelAfter -> true
                                else -> false
                            }
                            if (shouldApply) {
                                songDao.update(
                                    targetSong.copy(
                                        masteryLevel = effectiveLog.masteryLevelAfter.level,
                                        updatedAt = ts.toEpochMilli(),
                                    )
                                )
                            }
                        } else if (old.masteryLevelAfter != old.masteryLevelBefore && old.songId == effectiveLog.songId) {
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
        }

        onDataChanged()
    }

    /**
     * Permanently deletes a practice log.
     *
     * Mastery reconciliation (last-word heuristic):
     * - The linked mastery-history entry (if any) is removed (a no-op for section-targeted logs,
     *   which never had one).
     * - If this log raised the mastery of its target (song or section) and still owns that level
     *   (target.masteryLevel == this log's after-level), the target reverts to this log's
     *   before-level. Out-of-order deletes (log is not the last-word owner) leave the target
     *   level untouched.
     * - If [PracticeLog.hasRecording] was true, the backing `.m4a` file is deleted via
     *   [deleteRecording] (M40 Step 7, locked decision point 4) so it doesn't linger orphaned in
     *   `filesDir` after its owning row is gone.
     */
    suspend fun deletePracticeLog(id: String) {
        val ts = now()

        inTransaction {
            val existing = practiceLogDao.getById(id) ?: return@inTransaction

            // Delete any linked mastery-history entry (PRACTICE_COMPLETION or PRACTICE_LOG_EDIT).
            // Harmless no-op for section-targeted logs, which never wrote one.
            masteryHistoryDao.getByPracticeLogId(id).forEach { masteryHistoryDao.delete(it) }

            // Last-word revert: restore the target's mastery level only when this log is the
            // current owner. Section-targeted logs revert the section; whole-song logs revert
            // the song.
            val existingSectionId = existing.sectionId
            val existingSongId = existing.songId
            if (existingSectionId != null && existing.masteryLevelAfter != existing.masteryLevelBefore) {
                sectionDao?.getById(existingSectionId)?.let { section ->
                    if (section.masteryLevel == existing.masteryLevelAfter) {
                        sectionDao.update(
                            section.copy(
                                masteryLevel = existing.masteryLevelBefore,
                                updatedAt = ts.toEpochMilli(),
                            )
                        )
                    }
                }
            } else if (existingSectionId == null && existingSongId != null && existing.masteryLevelAfter != existing.masteryLevelBefore) {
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
            if (existing.hasRecording) deleteRecording(id)
        }
        onDataChanged()
    }

    // -------------------------------------------------------------------------
    // Suspend — stats
    // -------------------------------------------------------------------------

    /** Returns a one-shot snapshot of all practice logs (newest first). Used by the scheduler. */
    override suspend fun getAllLogs(): List<PracticeLog> =
        practiceLogDao.getAll().mapNotNull { it.toDomain() }

    /** Most recent [limit] whole-song logs for [songId] (M38 tempo-milestone nudge). */
    override suspend fun getRecentLogsForSong(songId: String, limit: Int): List<PracticeLog> =
        practiceLogDao.getRecentForSong(songId, limit).mapNotNull { it.toDomain() }

    /** Most recent [limit] logs targeting section [sectionId] (M38 tempo-milestone nudge). */
    override suspend fun getRecentLogsForSection(sectionId: String, limit: Int): List<PracticeLog> =
        practiceLogDao.getRecentForSection(sectionId, limit).mapNotNull { it.toDomain() }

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
