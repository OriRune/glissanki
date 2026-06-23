package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.glissanki.data.db.entities.MasteryHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MasteryHistoryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: MasteryHistoryEntity)

    @Delete
    suspend fun delete(entry: MasteryHistoryEntity)

    @Query("SELECT * FROM mastery_history WHERE song_id = :songId ORDER BY changed_at DESC")
    fun observeBySong(songId: String): Flow<List<MasteryHistoryEntity>>

    @Query("SELECT * FROM mastery_history WHERE song_id = :songId ORDER BY changed_at DESC")
    suspend fun getBySong(songId: String): List<MasteryHistoryEntity>

    @Query("SELECT * FROM mastery_history ORDER BY changed_at DESC")
    fun observeAll(): Flow<List<MasteryHistoryEntity>>

    @Query("SELECT * FROM mastery_history WHERE practice_log_id = :logId")
    suspend fun getByPracticeLogId(logId: String): List<MasteryHistoryEntity>

    @Query("SELECT * FROM mastery_history ORDER BY changed_at DESC")
    suspend fun getAll(): List<MasteryHistoryEntity>

    @Query("DELETE FROM mastery_history")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM mastery_history")
    suspend fun count(): Int

    @Query("DELETE FROM mastery_history WHERE song_id LIKE :prefix || '%'")
    suspend fun deleteBySongIdPrefix(prefix: String)
}
