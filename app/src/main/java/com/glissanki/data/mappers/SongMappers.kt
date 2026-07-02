package com.glissanki.data.mappers

import com.glissanki.data.db.entities.SongEntity
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import java.time.Instant

// ─────────────────────────────────────────────────────────────────────────────
// Entity → Domain
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps a [SongEntity] (Room row) to the [Song] domain model.
 *
 * Enum conversions are guarded via [runCatching] so that a corrupt database row
 * falls back to a sensible default rather than crashing the app.
 */
fun SongEntity.toDomain(): Song = Song(
    id = id,
    title = title,
    composerArtist = composerArtist,
    arranger = arranger,
    instrument = instrument,
    difficulty = difficulty,
    masteryLevel = runCatching { MasteryLevel.fromLevel(masteryLevel) }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR),
    needsMoreFrequentPractice = needsMoreFrequentPractice,
    scheduleDoubleSessions = scheduleDoubleSessions,
    status = runCatching { SongStatus.valueOf(status) }.getOrDefault(SongStatus.ACTIVE),
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    retiredAt = retiredAt?.let { Instant.ofEpochMilli(it) },
)

// ─────────────────────────────────────────────────────────────────────────────
// Domain → Entity
// ─────────────────────────────────────────────────────────────────────────────

/** Maps a [Song] domain model back to a [SongEntity] for Room persistence. */
fun Song.toEntity(): SongEntity = SongEntity(
    id = id,
    title = title,
    composerArtist = composerArtist,
    arranger = arranger,
    instrument = instrument,
    difficulty = difficulty,
    masteryLevel = masteryLevel.level,
    needsMoreFrequentPractice = needsMoreFrequentPractice,
    scheduleDoubleSessions = scheduleDoubleSessions,
    status = status.name,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    retiredAt = retiredAt?.toEpochMilli(),
)
