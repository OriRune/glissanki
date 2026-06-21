package com.glissanki.data.mappers

import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import java.time.Instant
import java.time.LocalDate

// ─────────────────────────────────────────────────────────────────────────────
// Entity → Domain
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps a [PracticeLogEntity] (Room row) to the [PracticeLog] domain model.
 *
 * The ISO-8601 [PracticeLogEntity.practiceDate] string becomes a [LocalDate];
 * epoch-millis timestamps become [Instant]. Enum conversions are guarded via
 * [runCatching] to survive corrupt rows.
 */
fun PracticeLogEntity.toDomain(): PracticeLog = PracticeLog(
    id = id,
    songId = songId,
    startedAt = Instant.ofEpochMilli(startedAt),
    completedAt = Instant.ofEpochMilli(completedAt),
    practiceDate = LocalDate.parse(practiceDate),
    durationMinutes = durationMinutes,
    rating = runCatching { SessionRating.valueOf(rating) }.getOrDefault(SessionRating.DEFAULT),
    notes = notes,
    masteryLevelBefore = runCatching { MasteryLevel.fromLevel(masteryLevelBefore) }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR),
    masteryLevelAfter = runCatching { MasteryLevel.fromLevel(masteryLevelAfter) }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR),
    wasScheduled = wasScheduled,
    scheduledTaskId = scheduledTaskId,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

// ─────────────────────────────────────────────────────────────────────────────
// Domain → Entity
// ─────────────────────────────────────────────────────────────────────────────

/** Maps a [PracticeLog] domain model back to a [PracticeLogEntity] for Room persistence. */
fun PracticeLog.toEntity(): PracticeLogEntity = PracticeLogEntity(
    id = id,
    songId = songId,
    startedAt = startedAt.toEpochMilli(),
    completedAt = completedAt.toEpochMilli(),
    practiceDate = practiceDate.toString(),
    durationMinutes = durationMinutes,
    rating = rating.name,
    notes = notes,
    masteryLevelBefore = masteryLevelBefore.level,
    masteryLevelAfter = masteryLevelAfter.level,
    wasScheduled = wasScheduled,
    scheduledTaskId = scheduledTaskId,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)
