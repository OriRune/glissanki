package com.glissanki.data.mappers

import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.db.relations.SetlistWithSongs
import com.glissanki.domain.model.Setlist
import com.glissanki.domain.model.SetlistSong
import java.time.Instant
import java.time.LocalDate

// ─────────────────────────────────────────────────────────────────────────────
// SetlistSong — Entity ↔ Domain
// ─────────────────────────────────────────────────────────────────────────────

/** Maps a [SetlistSongEntity] join row to the [SetlistSong] domain model. */
fun SetlistSongEntity.toDomain(): SetlistSong = SetlistSong(
    setlistId = setlistId,
    songId = songId,
    displayOrder = displayOrder,
)

/** Maps a [SetlistSong] domain model back to a [SetlistSongEntity] for Room persistence. */
fun SetlistSong.toEntity(): SetlistSongEntity = SetlistSongEntity(
    setlistId = setlistId,
    songId = songId,
    displayOrder = displayOrder,
)

// ─────────────────────────────────────────────────────────────────────────────
// Setlist — Entity ↔ Domain (aggregate)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps a [SetlistEntity] + its [songRows] join rows to the [Setlist] aggregate domain model.
 * [Relation] does not guarantee row order, so [songRows] is sorted by
 * [SetlistSongEntity.displayOrder] here.
 */
fun SetlistEntity.toDomain(songRows: List<SetlistSongEntity>): Setlist = Setlist(
    id = id,
    name = name,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    songs = songRows.sortedBy { it.displayOrder }.map { it.toDomain() },
    // Guarded like SongMappers' dateAdded: a corrupt/malformed date string falls back to null
    // (no attached performance date) rather than crashing every Flow that maps this table.
    performanceDate = performanceDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
)

/** Maps a [SetlistWithSongs] relation row to the [Setlist] aggregate; see the overload above. */
fun SetlistWithSongs.toDomain(): Setlist = setlist.toDomain(songs)

/**
 * Maps a [Setlist] domain aggregate back to a [SetlistEntity] for Room persistence. The
 * [Setlist.songs] list is NOT written here; callers must persist those separately via
 * [SetlistSong.toEntity].
 */
fun Setlist.toEntity(): SetlistEntity = SetlistEntity(
    id = id,
    name = name,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    performanceDate = performanceDate?.toString(),
)
