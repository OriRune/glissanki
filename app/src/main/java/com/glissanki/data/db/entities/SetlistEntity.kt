package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A named, ordered collection of songs (M35d). Unlike [SongTagEntity], a setlist has its own
 * identity — a user can rename it, and it survives even while it has no songs — so it is a
 * proper identity table rather than a plain-string junction.
 */
@Entity(tableName = "setlists")
data class SetlistEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    /**
     * Target performance date (M36a), e.g. "recital Aug 15" — an ISO [java.time.LocalDate]
     * string, mirroring [SongEntity.dateAdded]'s TEXT-date convention (no [Converters] needed).
     * Null means the setlist has no attached date and never ramps (see
     * [com.glissanki.domain.scheduler.PerformanceRamp]).
     */
    @ColumnInfo(name = "performance_date")
    val performanceDate: String? = null,
)
