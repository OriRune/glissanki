package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scheduled_tasks",
    indices = [
        Index("scheduled_date"),
        Index("status"),
    ],
)
data class ScheduledTaskEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "scheduled_date")
    val scheduledDate: String,

    @ColumnInfo(name = "status")
    val status: String,

    @ColumnInfo(name = "is_optional_review")
    val isOptionalReview: Boolean,

    @ColumnInfo(name = "is_grouped")
    val isGrouped: Boolean,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
