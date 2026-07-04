package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.glissanki.data.db.entities.PracticeLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PracticeLogDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: PracticeLogEntity)

    @Update
    suspend fun update(log: PracticeLogEntity)

    @Delete
    suspend fun delete(log: PracticeLogEntity)

    @Query("SELECT * FROM practice_logs WHERE id = :id")
    suspend fun getById(id: String): PracticeLogEntity?

    @Query("SELECT * FROM practice_logs WHERE song_id = :songId ORDER BY completed_at DESC")
    fun observeBySong(songId: String): Flow<List<PracticeLogEntity>>

    @Query("SELECT * FROM practice_logs WHERE practice_date = :date ORDER BY completed_at DESC")
    fun observeByDate(date: String): Flow<List<PracticeLogEntity>>

    @Query("SELECT * FROM practice_logs WHERE practice_date = :date ORDER BY completed_at DESC")
    suspend fun getByDate(date: String): List<PracticeLogEntity>

    @Query("SELECT * FROM practice_logs WHERE song_id = :songId ORDER BY completed_at DESC")
    suspend fun getBySong(songId: String): List<PracticeLogEntity>

    @Query("SELECT * FROM practice_logs ORDER BY completed_at DESC")
    fun observeAll(): Flow<List<PracticeLogEntity>>

    @Query("SELECT COUNT(*) FROM practice_logs WHERE song_id = :songId")
    suspend fun countBySong(songId: String): Int

    @Query("SELECT SUM(duration_minutes) FROM practice_logs WHERE song_id = :songId")
    suspend fun totalMinutesBySong(songId: String): Int?

    @Query("SELECT SUM(duration_minutes) FROM practice_logs")
    suspend fun totalMinutes(): Int?

    @Query("SELECT COUNT(*) FROM practice_logs")
    suspend fun totalCount(): Int

    @Query("""
        SELECT * FROM practice_logs
        WHERE song_id = :songId
        ORDER BY completed_at DESC
        LIMIT 1
    """)
    suspend fun getMostRecentBySong(songId: String): PracticeLogEntity?

    /**
     * Most recent [limit] WHOLE-SONG logs for [songId] (M38 tempo-milestone nudge) — excludes
     * section-targeted logs (`section_id IS NULL`), since a section-targeted log's tempo streak
     * belongs to the section, not the parent song, even though [PracticeLogEntity.songId] is set
     * on both kinds of rows (see [com.glissanki.data.repository.PracticeLogRepository.createPracticeLog]).
     */
    @Query("""
        SELECT * FROM practice_logs
        WHERE song_id = :songId AND section_id IS NULL
        ORDER BY completed_at DESC
        LIMIT :limit
    """)
    suspend fun getRecentForSong(songId: String, limit: Int): List<PracticeLogEntity>

    /** Most recent [limit] logs targeting section [sectionId] (M38 tempo-milestone nudge). */
    @Query("""
        SELECT * FROM practice_logs
        WHERE section_id = :sectionId
        ORDER BY completed_at DESC
        LIMIT :limit
    """)
    suspend fun getRecentForSection(sectionId: String, limit: Int): List<PracticeLogEntity>

    @Query("SELECT * FROM practice_logs ORDER BY completed_at DESC")
    suspend fun getAll(): List<PracticeLogEntity>

    @Query("DELETE FROM practice_logs")
    suspend fun deleteAll()

    @Query("DELETE FROM practice_logs WHERE song_id LIKE :prefix || '%'")
    suspend fun deleteBySongIdPrefix(prefix: String)
}
