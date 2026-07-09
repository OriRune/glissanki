package com.glissanki.data.mappers

import com.glissanki.data.db.entities.SongEntity
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import java.time.Instant
import java.time.LocalDate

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
    // Guarded like the enum fields above: a corrupt/malformed date string falls back to the
    // local date of createdAt rather than crashing every Flow that maps this table.
    dateAdded = runCatching { LocalDate.parse(dateAdded) }
        .getOrDefault(Instant.ofEpochMilli(createdAt).atZone(java.time.ZoneOffset.UTC).toLocalDate()),
    estimatedDurationMinutes = estimatedDurationMinutes,
    notes = notes,
    referenceLinks = referenceLinks,
    targetTempoBpm = targetTempoBpm,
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
    dateAdded = dateAdded.toString(),
    estimatedDurationMinutes = estimatedDurationMinutes,
    notes = notes,
    referenceLinks = referenceLinks,
    targetTempoBpm = targetTempoBpm,
)
