package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.db.relations.SetlistWithSongs
import kotlinx.coroutines.flow.Flow

@Dao
interface SetlistDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSetlist(setlist: SetlistEntity)

    @Update
    suspend fun updateSetlist(setlist: SetlistEntity)

    @Query("SELECT * FROM setlists WHERE id = :id")
    suspend fun getById(id: String): SetlistEntity?

    @Query("DELETE FROM setlists WHERE id = :id")
    suspend fun deleteSetlist(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSetlistSong(row: SetlistSongEntity)

    @Query("DELETE FROM setlist_songs WHERE setlist_id = :id AND song_id = :songId")
    suspend fun deleteSetlistSong(id: String, songId: String)

    @Query("DELETE FROM setlist_songs WHERE setlist_id = :id")
    suspend fun deleteSongsForSetlist(id: String)

    @Query("SELECT COALESCE(MAX(display_order), -1) FROM setlist_songs WHERE setlist_id = :id")
    suspend fun maxDisplayOrder(id: String): Int

    /**
     * `@Transaction` makes this Flow's invalidation tracker watch `setlist_songs` in addition to
     * `setlists`, so it re-emits when only a setlist's song set changes.
     */
    @Transaction
    @Query("SELECT * FROM setlists ORDER BY name COLLATE NOCASE")
    fun observeAllWithSongs(): Flow<List<SetlistWithSongs>>

    @Transaction
    @Query("SELECT * FROM setlists WHERE id = :id")
    fun observeWithSongs(id: String): Flow<SetlistWithSongs?>

    /** Reverse lookup for the song-detail membership chips — which setlists contain [songId]. */
    @Query(
        """
        SELECT s.* FROM setlists s
        INNER JOIN setlist_songs ss ON s.id = ss.setlist_id
        WHERE ss.song_id = :songId
        ORDER BY s.name COLLATE NOCASE
        """
    )
    fun observeSetlistsForSong(songId: String): Flow<List<SetlistEntity>>

    @Query("SELECT * FROM setlists")
    suspend fun getAll(): List<SetlistEntity>

    @Query("SELECT * FROM setlist_songs")
    suspend fun getAllSetlistSongs(): List<SetlistSongEntity>

    @Query("DELETE FROM setlists")
    suspend fun deleteAll()

    @Query("DELETE FROM setlist_songs")
    suspend fun deleteAllSetlistSongs()

    /**
     * One row per (song, dated setlist) membership (M36a) — a song in more than one dated
     * setlist appears more than once here. [com.glissanki.data.repository.SetlistRepository]
     * reduces these to each song's single nearest-upcoming date via
     * [com.glissanki.domain.scheduler.PerformanceRamp.nearestUpcomingBySong].
     */
    @Query(
        """
        SELECT ss.song_id AS songId, s.performance_date AS performanceDate
        FROM setlist_songs ss
        INNER JOIN setlists s ON ss.setlist_id = s.id
        WHERE s.performance_date IS NOT NULL
        """
    )
    fun observePerformanceDateRows(): Flow<List<SongPerformanceDateRow>>

    @Query(
        """
        SELECT ss.song_id AS songId, s.performance_date AS performanceDate
        FROM setlist_songs ss
        INNER JOIN setlists s ON ss.setlist_id = s.id
        WHERE s.performance_date IS NOT NULL
        """
    )
    suspend fun getPerformanceDateRows(): List<SongPerformanceDateRow>
}

/** Raw projection row backing [SetlistDao.observePerformanceDateRows]/[SetlistDao.getPerformanceDateRows]. */
data class SongPerformanceDateRow(
    val songId: String,
    /** ISO [java.time.LocalDate] string — see [SetlistEntity.performanceDate]. */
    val performanceDate: String,
)
