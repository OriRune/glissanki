package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Junction row linking a [SetlistEntity] to a [SongEntity], carrying the song's running order
 * within the setlist (M35d). Mirrors [ScheduledTaskSongEntity]'s shape.
 */
@Entity(
    tableName = "setlist_songs",
    primaryKeys = ["setlist_id", "song_id"],
    foreignKeys = [
        ForeignKey(
            entity = SetlistEntity::class,
            parentColumns = ["id"],
            childColumns = ["setlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // The composite PK only indexes the setlist_id prefix, so a song-keyed lookup (the
    // song-detail membership query, and the CASCADE delete when a song is removed) full-scans
    // without this index — same rationale as ScheduledTaskSongEntity's index_song_id.
    indices = [Index("song_id")],
)
data class SetlistSongEntity(
    @ColumnInfo(name = "setlist_id")
    val setlistId: String,

    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
)
