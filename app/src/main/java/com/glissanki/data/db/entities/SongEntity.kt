package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "songs",
    indices = [
        Index("title"),
        Index("status"),
        Index("instrument"),
        Index("mastery_level"),
    ],
)
data class SongEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "composer_artist")
    val composerArtist: String,

    @ColumnInfo(name = "arranger")
    val arranger: String = "",

    @ColumnInfo(name = "instrument")
    val instrument: String,

    @ColumnInfo(name = "difficulty")
    val difficulty: Int,

    @ColumnInfo(name = "mastery_level")
    val masteryLevel: Int,

    @ColumnInfo(name = "needs_more_frequent_practice")
    val needsMoreFrequentPractice: Boolean,

    @ColumnInfo(name = "schedule_double_sessions")
    val scheduleDoubleSessions: Boolean = false,

    @ColumnInfo(name = "status")
    val status: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    @ColumnInfo(name = "retired_at")
    val retiredAt: Long?,
)
