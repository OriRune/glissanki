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

    /** ISO-8601 date string (e.g. "2026-07-02"). See [com.glissanki.domain.model.Song.dateAdded]. */
    @ColumnInfo(name = "date_added")
    val dateAdded: String = "1970-01-01",

    @ColumnInfo(name = "estimated_duration_minutes")
    val estimatedDurationMinutes: Int? = null,
)
