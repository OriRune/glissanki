package com.glissanki.data.db.relations

import androidx.room.Embedded
import androidx.room.Relation
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity

/**
 * A [SetlistEntity] joined with its [SetlistSongEntity] rows in a single query (M35d), mirroring
 * [ScheduledTaskWithSongs].
 *
 * DAO methods returning this type must be annotated `@Transaction` so Room's Flow invalidation
 * tracker watches both `setlists` and `setlist_songs`. [Relation] does not guarantee row order,
 * so callers must sort [songs] by [SetlistSongEntity.displayOrder] themselves (done in the
 * `toDomain()` mapper).
 */
data class SetlistWithSongs(
    @Embedded val setlist: SetlistEntity,
    @Relation(parentColumn = "id", entityColumn = "setlist_id")
    val songs: List<SetlistSongEntity>,
)
