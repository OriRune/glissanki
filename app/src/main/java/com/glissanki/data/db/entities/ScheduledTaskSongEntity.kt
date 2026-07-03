package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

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
    // M29 (report §3.3): the composite PK only indexes the task_id prefix, so a song-keyed
    // lookup (e.g. the CASCADE delete when a song is removed) full-scans without this index.
    indices = [Index("song_id")],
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
