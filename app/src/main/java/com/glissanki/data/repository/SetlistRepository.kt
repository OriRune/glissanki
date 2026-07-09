package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.SetlistDao
import com.glissanki.data.db.dao.SongPerformanceDateRow
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.Setlist
import com.glissanki.domain.scheduler.PerformanceRamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Provides access to setlists (M35d) backed by Room.
 *
 * ViewModels receive [Setlist] domain aggregates only — Room entities are an implementation
 * detail confined to this class and the mapper layer. Each [Setlist] is an aggregate: its
 * [Setlist.songs] list is loaded alongside the setlist row, mirroring [ScheduleRepository]'s
 * [com.glissanki.domain.model.ScheduledTask] aggregate.
 *
 * [onSchedulingDataChanged] (M36a) is invoked whenever a change could alter which songs ramp
 * toward a performance date: setting/clearing a setlist's date, or a membership change on an
 * already-dated setlist. Mirrors [SongRepository]/[PracticeLogRepository]'s `onDataChanged` hooks
 * — wired in [com.glissanki.di.AppContainer] to
 * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase].
 *
 * The [now] and [newId] providers default to [Instant.now] and [UUID.randomUUID] so tests can
 * inject deterministic values.
 */
class SetlistRepository(
    private val setlistDao: SetlistDao,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /**
     * Optional Room handle used to wrap multi-step writes in a transaction. Null in JVM tests
     * that construct this repository with in-memory fake DAOs (Room can't run on the JVM) —
     * [inTransaction] falls back to running the block un-transacted in that case.
     */
    private val database: GlissankiDatabase? = null,
    private val onSchedulingDataChanged: suspend () -> Unit = {},
) {

    private suspend fun <R> inTransaction(block: suspend () -> R): R =
        database?.withTransaction { block() } ?: block()

    // -------------------------------------------------------------------------
    // Observe — Flow-based streams
    // -------------------------------------------------------------------------

    /** Emits all [Setlist] aggregates, alphabetical by name, whenever setlists or their song rows change. */
    fun observeSetlists(): Flow<List<Setlist>> =
        setlistDao.observeAllWithSongs().map { rows -> rows.map { it.toDomain() } }

    /** Emits a single [Setlist] aggregate by [id], or `null` if it doesn't exist (e.g. deleted). */
    fun observeSetlist(id: String): Flow<Setlist?> =
        setlistDao.observeWithSongs(id).map { it?.toDomain() }

    /**
     * Emits the setlists that contain [songId] (song rows not populated — this is a
     * membership-only lookup for the song-detail chips, mirroring
     * [SongRepository.observeDistinctTags]'s lightweight-read intent).
     */
    fun observeSetlistsForSong(songId: String): Flow<List<Setlist>> =
        setlistDao.observeSetlistsForSong(songId).map { rows -> rows.map { it.toDomain(emptyList()) } }

    /**
     * Raw (songId, performanceDate) rows for every membership in a dated setlist (M36a) — a song
     * belonging to more than one dated setlist appears once per membership, **not** reduced to a
     * single nearest-upcoming date. This repository has no clock of its own, so callers with a
     * fixed `today` (e.g. [com.glissanki.ui.screens.scheduling.SchedulingViewModel]) reduce via
     * [PerformanceRamp.nearestUpcomingBySong] downstream.
     */
    fun observeUpcomingPerformanceDateRows(): Flow<List<Pair<String, LocalDate>>> =
        setlistDao.observePerformanceDateRows().map { rows -> rows.mapNotNull { it.toPairOrNull() } }

    // -------------------------------------------------------------------------
    // Suspend — reads
    // -------------------------------------------------------------------------

    /**
     * Snapshot of each song's nearest upcoming dated-setlist performance date as of [today] — the
     * primitive [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] threads into
     * [com.glissanki.domain.scheduler.SchedulerInput.performanceDates].
     */
    suspend fun getUpcomingPerformanceDatesBySong(today: LocalDate): Map<String, LocalDate> {
        val rows = setlistDao.getPerformanceDateRows().mapNotNull { it.toPairOrNull() }
        return PerformanceRamp.nearestUpcomingBySong(rows, today)
    }

    // -------------------------------------------------------------------------
    // Suspend — writes
    // -------------------------------------------------------------------------

    /** Creates a new, empty setlist named [name] and returns its id. */
    suspend fun createSetlist(name: String): String {
        val id = newId()
        val timestamp = now()
        setlistDao.insertSetlist(
            SetlistEntity(
                id = id,
                name = name,
                createdAt = timestamp.toEpochMilli(),
                updatedAt = timestamp.toEpochMilli(),
            )
        )
        return id
    }

    /** Renames the setlist [id] to [name]. No-op if the setlist no longer exists. */
    suspend fun renameSetlist(id: String, name: String) {
        val existing = setlistDao.getById(id) ?: return
        setlistDao.updateSetlist(existing.copy(name = name, updatedAt = now().toEpochMilli()))
    }

    /** Deletes the setlist [id]; its [setlist_songs] rows cascade-delete with it. */
    suspend fun deleteSetlist(id: String) {
        setlistDao.deleteSetlist(id)
    }

    /**
     * Sets (or clears, when [date] is `null`) setlist [setlistId]'s target performance date
     * (M36a). No-op if the setlist no longer exists. Always notifies [onSchedulingDataChanged] —
     * setting *or* clearing a date changes whether this setlist's songs ramp.
     */
    suspend fun setPerformanceDate(setlistId: String, date: LocalDate?) {
        val existing = setlistDao.getById(setlistId) ?: return
        setlistDao.updateSetlist(
            existing.copy(performanceDate = date?.toString(), updatedAt = now().toEpochMilli())
        )
        onSchedulingDataChanged()
    }

    /**
     * Appends [songId] to the end of setlist [setlistId] (song-detail "Add to setlist" toggle-on).
     * A no-op if the song is already a member (insert uses IGNORE).
     */
    suspend fun addSongToSetlist(setlistId: String, songId: String) {
        val nextOrder = setlistDao.maxDisplayOrder(setlistId) + 1
        setlistDao.insertSetlistSong(
            SetlistSongEntity(setlistId = setlistId, songId = songId, displayOrder = nextOrder)
        )
        notifyIfDated(setlistId)
    }

    /** Removes [songId] from setlist [setlistId] (song-detail "Add to setlist" toggle-off). */
    suspend fun removeSongFromSetlist(setlistId: String, songId: String) {
        setlistDao.deleteSetlistSong(setlistId, songId)
        notifyIfDated(setlistId)
    }

    /**
     * Replaces setlist [setlistId]'s full song membership and order with [orderedSongIds] in one
     * transaction — the primitive behind the "Add songs" picker's Done action and up/down reorder
     * (the caller computes the new ordered id list and passes it here).
     */
    suspend fun setSetlistSongs(setlistId: String, orderedSongIds: List<String>) {
        inTransaction {
            setlistDao.deleteSongsForSetlist(setlistId)
            orderedSongIds.forEachIndexed { index, songId ->
                setlistDao.insertSetlistSong(
                    SetlistSongEntity(setlistId = setlistId, songId = songId, displayOrder = index)
                )
            }
        }
        notifyIfDated(setlistId)
    }

    /**
     * Membership changes only matter to the ramp when [setlistId] itself has a performance date
     * (M36a) — an undated setlist's membership never affects scheduling.
     */
    private suspend fun notifyIfDated(setlistId: String) {
        if (setlistDao.getById(setlistId)?.performanceDate != null) onSchedulingDataChanged()
    }

    private fun SongPerformanceDateRow.toPairOrNull(): Pair<String, LocalDate>? =
        runCatching { LocalDate.parse(performanceDate) }.getOrNull()?.let { songId to it }
}
