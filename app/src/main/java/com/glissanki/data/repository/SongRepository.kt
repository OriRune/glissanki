package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.repository.SongRepository as DomainSongRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Provides access to songs and their mastery history backed by Room.
 *
 * ViewModels receive [Song] domain models only — [SongEntity] is an implementation detail
 * confined to this class and the mapper layer.
 *
 * The [now] and [newId] providers default to [Instant.now] and [UUID.randomUUID] so tests
 * can inject deterministic values without touching time or randomness.
 *
 * Architecture note (spec §SongRepository): changing difficulty or mastery triggers schedule
 * recalculation. The scheduler does not exist yet; see TODO(M5+) markers below.
 */
class SongRepository(
    private val songDao: SongDao,
    private val masteryHistoryDao: MasteryHistoryDao,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Injectable so tests can pin the "date added" stamp on newly created songs. */
    private val today: () -> LocalDate = LocalDate::now,
    /**
     * Optional Room handle used to wrap multi-step writes in a transaction. Null in JVM tests
     * that construct this repository with in-memory fake DAOs (Room can't run on the JVM) —
     * [inTransaction] falls back to running the block un-transacted in that case.
     */
    private val database: GlissankiDatabase? = null,
    /**
     * Called after any write that affects scheduling (create, update, retire, restore, delete).
     * Defaults to a no-op so existing tests that don't wire the scheduler continue to compile.
     * In production, [com.glissanki.di.AppContainer] injects a lambda that invokes
     * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] (indirectly, via a debounced
     * [com.glissanki.domain.usecase.ScheduleRecalculator]).
     */
    private val onDataChanged: suspend () -> Unit = {},
) : DomainSongRepository {

    private suspend fun <R> inTransaction(block: suspend () -> R): R =
        database?.withTransaction { block() } ?: block()

    // -------------------------------------------------------------------------
    // Observe — Flow-based streams
    // -------------------------------------------------------------------------

    /** Emits active songs (alphabetically by title) whenever the underlying data changes. */
    val observeActiveSongs: Flow<List<Song>> =
        songDao.observeByStatus(SongStatus.ACTIVE.name).map { entities -> entities.map { it.toDomain() } }

    /** Emits retired songs (alphabetically by title) whenever the underlying data changes. */
    val observeRetiredSongs: Flow<List<Song>> =
        songDao.observeByStatus(SongStatus.RETIRED.name).map { entities -> entities.map { it.toDomain() } }

    /** Emits all songs whenever the underlying data changes. */
    val observeAllSongs: Flow<List<Song>> =
        songDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    /** Emits a single song (or null if not found) whenever it changes. */
    fun observeSong(id: String): Flow<Song?> =
        songDao.observeById(id).map { it?.toDomain() }

    /** Emits mastery history for a song (oldest first) whenever it changes. */
    fun observeMasteryHistory(songId: String): Flow<List<MasteryHistoryEntry>> =
        masteryHistoryDao.observeBySong(songId).map { entries -> entries.map { it.toDomain() } }

    /** Emits all mastery history entries (newest first) whenever they change — used by StatsViewModel. */
    val observeAllMasteryHistory: Flow<List<MasteryHistoryEntry>> =
        masteryHistoryDao.observeAll().map { entries -> entries.map { it.toDomain() } }

    // -------------------------------------------------------------------------
    // Suspend — one-shot reads
    // -------------------------------------------------------------------------

    /** Returns a snapshot of all active songs. */
    override suspend fun getActiveSongs(): List<Song> =
        songDao.getByStatus(SongStatus.ACTIVE.name).map { it.toDomain() }

    /** Returns a snapshot of the song with [id], or null if not found. */
    override suspend fun getSong(id: String): Song? =
        songDao.getById(id)?.toDomain()

    // -------------------------------------------------------------------------
    // Writes
    // -------------------------------------------------------------------------

    /**
     * Inserts a new active song with the given metadata and returns its generated id.
     *
     * @param masteryLevel Initial mastery level; defaults to [MasteryLevel.NEW_UNFAMILIAR].
     */
    suspend fun createSong(
        title: String,
        composerArtist: String,
        instrument: String,
        difficulty: Int,
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        arranger: String = "",
        scheduleDoubleSessions: Boolean = false,
        estimatedDurationMinutes: Int? = null,
        notes: String = "",
        referenceLinks: List<ReferenceLink> = emptyList(),
    ): String {
        val id = newId()
        val timestamp = now()
        songDao.insert(
            Song(
                id = id,
                title = title,
                composerArtist = composerArtist,
                arranger = arranger,
                instrument = instrument,
                difficulty = difficulty,
                masteryLevel = masteryLevel,
                needsMoreFrequentPractice = false,
                scheduleDoubleSessions = scheduleDoubleSessions,
                status = SongStatus.ACTIVE,
                createdAt = timestamp,
                updatedAt = timestamp,
                retiredAt = null,
                dateAdded = today(),
                estimatedDurationMinutes = estimatedDurationMinutes,
                notes = notes,
                referenceLinks = referenceLinks,
            ).toEntity()
        )
        onDataChanged()
        return id
    }

    /**
     * Saves edits to an existing song. The [Song.updatedAt] timestamp is always refreshed.
     *
     * If [Song.masteryLevel] has changed since the last save, a [MasteryHistoryEntry] is
     * recorded with source [MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE].
     */
    override suspend fun updateSong(song: Song) {
        val timestamp = now()

        inTransaction {
            val existing = songDao.getById(song.id)

            songDao.update(song.copy(updatedAt = timestamp).toEntity())

            if (existing != null && existing.masteryLevel != song.masteryLevel.level) {
                masteryHistoryDao.insert(
                    MasteryHistoryEntity(
                        id = newId(),
                        songId = song.id,
                        changedAt = timestamp.toEpochMilli(),
                        oldLevel = existing.masteryLevel,
                        newLevel = song.masteryLevel.level,
                        source = MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE.name,
                        practiceLogId = null,
                    )
                )
            }
        }
        onDataChanged()
    }

    /**
     * Retires a song (sets status to [SongStatus.RETIRED] and records [Song.retiredAt]).
     * Existing practice logs and mastery history are preserved — only the song's status changes.
     */
    suspend fun retireSong(id: String) {
        val existing = songDao.getById(id) ?: return
        val timestamp = now()
        songDao.update(
            existing.copy(
                status = SongStatus.RETIRED.name,
                retiredAt = timestamp.toEpochMilli(),
                updatedAt = timestamp.toEpochMilli(),
            )
        )
        onDataChanged()
    }

    /**
     * Restores a retired song back to [SongStatus.ACTIVE] status.
     */
    suspend fun restoreSong(id: String) {
        val existing = songDao.getById(id) ?: return
        val timestamp = now()
        songDao.update(
            existing.copy(
                status = SongStatus.ACTIVE.name,
                retiredAt = null,
                updatedAt = timestamp.toEpochMilli(),
            )
        )
        onDataChanged()
    }

    /**
     * Permanently deletes a song. Practice logs and mastery history cascade-delete automatically
     * via the foreign key constraints defined on the Room entities.
     */
    suspend fun deleteSong(id: String) {
        val existing = songDao.getById(id) ?: return
        songDao.delete(existing)
        onDataChanged()
    }
}
