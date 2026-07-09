package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Per-song adaptive-scheduling state (M33) — see [com.glissanki.domain.model.SongSchedulingState].
 *
 * One row per song, keyed by [songId] (not a synthetic id — a song has exactly one scheduling
 * state, unlike [PracticeLogEntity] which has many rows per song).
 */
@Entity(
    tableName = "song_scheduling_state",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SongSchedulingStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "stability_days")
    val stabilityDays: Double,

    @ColumnInfo(name = "hard_rating_streak")
    val hardRatingStreak: Int,

    @ColumnInfo(name = "easy_rating_streak")
    val easyRatingStreak: Int,

    /** ISO-8601 date string, or null if this state has never been updated by a real session. */
    @ColumnInfo(name = "last_updated_date")
    val lastUpdatedDate: String?,
)
