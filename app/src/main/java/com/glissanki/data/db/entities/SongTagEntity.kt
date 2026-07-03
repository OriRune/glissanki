package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * A single free-form tag (M35c) attached to a song — e.g. "recital", "sight-reading". Tags are
 * plain strings with no independent identity (no tag table, no rename-in-place); the composite
 * primary key doubles as the uniqueness constraint per (song, tag).
 *
 * Mirrors [ScheduledTaskSongEntity]'s junction-table shape: composite PK, `ON DELETE CASCADE`
 * FK to the parent, and an [Index] on the non-prefix column since the PK only indexes the
 * `song_id` prefix — here `tag` needs its own index for `SELECT DISTINCT tag` and tag-filter
 * lookups (see [com.glissanki.data.db.dao.SongTagDao]).
 */
@Entity(
    tableName = "song_tags",
    primaryKeys = ["song_id", "tag"],
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tag")],
)
data class SongTagEntity(
    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "tag")
    val tag: String,
)
