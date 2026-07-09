package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.glissanki.data.db.entities.SongSchedulingStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SongSchedulingStateDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SongSchedulingStateEntity)

    @Query("SELECT * FROM song_scheduling_state WHERE song_id = :songId")
    suspend fun getBySong(songId: String): SongSchedulingStateEntity?

    @Query("SELECT * FROM song_scheduling_state")
    suspend fun getAll(): List<SongSchedulingStateEntity>

    @Query("SELECT * FROM song_scheduling_state")
    fun observeAll(): Flow<List<SongSchedulingStateEntity>>

    @Query("DELETE FROM song_scheduling_state")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM song_scheduling_state")
    suspend fun count(): Int
}
