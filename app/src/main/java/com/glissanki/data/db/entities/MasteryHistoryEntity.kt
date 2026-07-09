package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mastery_history",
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
        Index("changed_at"),
        // M29 (report §3.3): getByPracticeLogId queries this column directly.
        Index("practice_log_id"),
    ],
)
data class MasteryHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "changed_at")
    val changedAt: Long,

    @ColumnInfo(name = "old_level")
    val oldLevel: Int,

    @ColumnInfo(name = "new_level")
    val newLevel: Int,

    @ColumnInfo(name = "source")
    val source: String,

    @ColumnInfo(name = "practice_log_id")
    val practiceLogId: String?,
)
