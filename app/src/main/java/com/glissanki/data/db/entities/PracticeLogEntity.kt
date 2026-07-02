package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "practice_logs",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("song_id"),
        Index("practice_date"),
        Index("completed_at"),
    ],
)
data class PracticeLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "song_id")
    val songId: String?,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long,

    @ColumnInfo(name = "practice_date")
    val practiceDate: String,

    @ColumnInfo(name = "duration_minutes")
    val durationMinutes: Int,

    @ColumnInfo(name = "rating")
    val rating: String,

    @ColumnInfo(name = "notes")
    val notes: String,

    @ColumnInfo(name = "mastery_level_before")
    val masteryLevelBefore: Int,

    @ColumnInfo(name = "mastery_level_after")
    val masteryLevelAfter: Int,

    @ColumnInfo(name = "was_scheduled")
    val wasScheduled: Boolean,

    @ColumnInfo(name = "scheduled_task_id")
    val scheduledTaskId: String?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
