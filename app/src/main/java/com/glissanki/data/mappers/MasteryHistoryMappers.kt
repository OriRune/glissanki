package com.glissanki.data.mappers

import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.MasteryLevel
import java.time.Instant

// ─────────────────────────────────────────────────────────────────────────────
// Entity → Domain
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps a [MasteryHistoryEntity] (Room row) to the [MasteryHistoryEntry] domain model.
 *
 * Enum conversions are guarded via [runCatching] to survive corrupt rows.
 */
fun MasteryHistoryEntity.toDomain(): MasteryHistoryEntry = MasteryHistoryEntry(
    id = id,
    songId = songId,
    changedAt = Instant.ofEpochMilli(changedAt),
    oldLevel = runCatching { MasteryLevel.fromLevel(oldLevel) }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR),
    newLevel = runCatching { MasteryLevel.fromLevel(newLevel) }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR),
    source = runCatching { MasteryChangeSource.valueOf(source) }
        .getOrDefault(MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE),
    practiceLogId = practiceLogId,
)

// ─────────────────────────────────────────────────────────────────────────────
// Domain → Entity
// ─────────────────────────────────────────────────────────────────────────────

/** Maps a [MasteryHistoryEntry] domain model back to a [MasteryHistoryEntity] for Room persistence. */
fun MasteryHistoryEntry.toEntity(): MasteryHistoryEntity = MasteryHistoryEntity(
    id = id,
    songId = songId,
    changedAt = changedAt.toEpochMilli(),
    oldLevel = oldLevel.level,
    newLevel = newLevel.level,
    source = source.name,
    practiceLogId = practiceLogId,
)
