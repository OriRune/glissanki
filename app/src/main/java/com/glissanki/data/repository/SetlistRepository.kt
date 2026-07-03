package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.SetlistDao
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.Setlist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

/**
 * Provides access to setlists (M35d) backed by Room.
 *
 * ViewModels receive [Setlist] domain aggregates only — Room entities are an implementation
 * detail confined to this class and the mapper layer. Each [Setlist] is an aggregate: its
 * [Setlist.songs] list is loaded alongside the setlist row, mirroring [ScheduleRepository]'s
 * [com.glissanki.domain.model.ScheduledTask] aggregate.
 *
 * Setlists don't affect scheduling, so there is no `onDataChanged` hook here (same as
 * [ScheduleRepository]) — M36 will add the scheduling link when performance dates arrive.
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
     * Appends [songId] to the end of setlist [setlistId] (song-detail "Add to setlist" toggle-on).
     * A no-op if the song is already a member (insert uses IGNORE).
     */
    suspend fun addSongToSetlist(setlistId: String, songId: String) {
        val nextOrder = setlistDao.maxDisplayOrder(setlistId) + 1
        setlistDao.insertSetlistSong(
            SetlistSongEntity(setlistId = setlistId, songId = songId, displayOrder = nextOrder)
        )
    }

    /** Removes [songId] from setlist [setlistId] (song-detail "Add to setlist" toggle-off). */
    suspend fun removeSongFromSetlist(setlistId: String, songId: String) {
        setlistDao.deleteSetlistSong(setlistId, songId)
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
    }
}
