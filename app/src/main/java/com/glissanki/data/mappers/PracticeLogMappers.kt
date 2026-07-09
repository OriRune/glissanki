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
 * Maps a [PracticeLogEntity] (Room row) to the [PracticeLog] domain model, or `null` if
 * [practiceDate] is unparseable — a corrupt row is skipped rather than defaulted (report §3.3:
 * silently defaulting the date would misrepresent the log's actual practice day).
 *
 * The ISO-8601 [PracticeLogEntity.practiceDate] string becomes a [LocalDate];
 * epoch-millis timestamps become [Instant]. Enum conversions are guarded via
 * [runCatching] to survive corrupt rows.
 */
fun PracticeLogEntity.toDomain(): PracticeLog? {
    val date = runCatching { LocalDate.parse(practiceDate) }.getOrNull() ?: return null
    return PracticeLog(
        id = id,
        songId = songId,
        startedAt = Instant.ofEpochMilli(startedAt),
        completedAt = Instant.ofEpochMilli(completedAt),
        practiceDate = date,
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
        sectionId = sectionId,
        achievedTempoBpm = achievedTempoBpm,
        hasRecording = hasRecording,
    )
}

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
    sectionId = sectionId,
    achievedTempoBpm = achievedTempoBpm,
    hasRecording = hasRecording,
)
