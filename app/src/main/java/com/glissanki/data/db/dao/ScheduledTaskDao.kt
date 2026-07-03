package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.relations.ScheduledTaskWithSongs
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

    /**
     * Task + song rows for [date] in a single batched query (M29, report §3.3) — replaces the
     * per-task `getSongsForTask` loop. `@Transaction` also makes this Flow's invalidation tracker
     * watch `scheduled_task_songs` in addition to `scheduled_tasks`, so it re-emits when only a
     * task's song set changes.
     */
    @Transaction
    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date = :date ORDER BY created_at ASC")
    fun observeByDateWithSongs(date: String): Flow<List<ScheduledTaskWithSongs>>

    @Transaction
    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date = :date ORDER BY created_at ASC")
    suspend fun getByDateWithSongs(date: String): List<ScheduledTaskWithSongs>

    @Transaction
    @Query("SELECT * FROM scheduled_tasks ORDER BY scheduled_date ASC")
    suspend fun getAllWithSongs(): List<ScheduledTaskWithSongs>

    @Transaction
    @Query("SELECT * FROM scheduled_tasks WHERE scheduled_date >= :fromDate ORDER BY scheduled_date ASC")
    suspend fun getFutureFromWithSongs(fromDate: String): List<ScheduledTaskWithSongs>

    // Retained for BackupRepositoryTest's direct DAO assertions and the TimerControllerTest
    // fakes; ScheduleRepository itself now reads via the *WithSongs relation methods above.
    @Query("SELECT * FROM scheduled_task_songs WHERE task_id = :taskId ORDER BY display_order ASC")
    suspend fun getSongsForTask(taskId: String): List<ScheduledTaskSongEntity>

    @Query("SELECT * FROM scheduled_task_songs WHERE task_id = :taskId ORDER BY display_order ASC")
    fun observeSongsForTask(taskId: String): Flow<List<ScheduledTaskSongEntity>>

    @Query("SELECT * FROM scheduled_task_songs ORDER BY task_id ASC, display_order ASC")
    suspend fun getAllTaskSongs(): List<ScheduledTaskSongEntity>

    @Query("DELETE FROM scheduled_tasks WHERE scheduled_date = :date AND status = :status")
    suspend fun deletePendingForDate(date: String, status: String)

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
