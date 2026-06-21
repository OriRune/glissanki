package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey

@Entity(
    tableName = "scheduled_task_songs",
    primaryKeys = ["task_id", "song_id"],
    foreignKeys = [
        ForeignKey(
            entity = ScheduledTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ScheduledTaskSongEntity(
    @ColumnInfo(name = "task_id")
    val taskId: String,

    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "allocated_minutes")
    val allocatedMinutes: Int,

    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
)
