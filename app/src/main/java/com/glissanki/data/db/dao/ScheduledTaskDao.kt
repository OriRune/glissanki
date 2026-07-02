package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: ScheduledTaskEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTaskSong(taskSong: ScheduledTaskSongEntity)

    @Update
    suspend fun updateTask(task: ScheduledTaskEntity)

    @Delete
    suspend fun deleteTask(task: ScheduledTaskEntity)

    @Delete
    suspend fun deleteTaskSong(taskSong: ScheduledTaskSongEntity)

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun getTaskById(id: String): ScheduledTaskEntity?

    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date = :date ORDER BY created_at ASC")
    fun observeByDate(date: String): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date = :date ORDER BY created_at ASC")
    suspend fun getByDate(date: String): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_task_songs WHERE task_id = :taskId ORDER BY display_order ASC")
    suspend fun getSongsForTask(taskId: String): List<ScheduledTaskSongEntity>

    @Query("SELECT * FROM scheduled_task_songs ORDER BY task_id ASC, display_order ASC")
    suspend fun getAllTaskSongs(): List<ScheduledTaskSongEntity>

    @Query("SELECT * FROM scheduled_task_songs WHERE task_id = :taskId ORDER BY display_order ASC")
    fun observeSongsForTask(taskId: String): Flow<List<ScheduledTaskSongEntity>>

    @Query("DELETE FROM scheduled_tasks WHERE scheduled_date = :date AND status = 'SCHEDULED'")
    suspend fun deletePendingForDate(date: String)

    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date >= :fromDate ORDER BY scheduled_date ASC")
    suspend fun getFutureFrom(fromDate: String): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks ORDER BY scheduled_date ASC")
    suspend fun getAll(): List<ScheduledTaskEntity>

    @Query("DELETE FROM scheduled_task_songs")
    suspend fun deleteAllTaskSongs()

    @Query("DELETE FROM scheduled_tasks")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM scheduled_tasks")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM scheduled_task_songs")
    suspend fun countTaskSongs(): Int

    @Query("DELETE FROM scheduled_tasks WHERE id LIKE :prefix || '%'")
    suspend fun deleteTasksByIdPrefix(prefix: String)

    @Query("DELETE FROM scheduled_task_songs WHERE task_id LIKE :prefix || '%'")
    suspend fun deleteTaskSongsByTaskIdPrefix(prefix: String)

    @Query("DELETE FROM scheduled_task_songs WHERE song_id LIKE :prefix || '%'")
    suspend fun deleteTaskSongsBySongIdPrefix(prefix: String)
}
