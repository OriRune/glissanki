package com.glissanki.data.mappers

import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.relations.ScheduledTaskWithSongs
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import java.time.Instant
import java.time.LocalDate

// ─────────────────────────────────────────────────────────────────────────────
// ScheduledTaskSong — Entity ↔ Domain
// ─────────────────────────────────────────────────────────────────────────────

/** Maps a [ScheduledTaskSongEntity] join row to the [ScheduledTaskSong] domain model. */
fun ScheduledTaskSongEntity.toDomain(): ScheduledTaskSong = ScheduledTaskSong(
    taskId = taskId,
    songId = songId,
    allocatedMinutes = allocatedMinutes,
    displayOrder = displayOrder,
    sectionId = sectionId,
)

/** Maps a [ScheduledTaskSong] domain model back to a [ScheduledTaskSongEntity] for Room persistence. */
fun ScheduledTaskSong.toEntity(): ScheduledTaskSongEntity = ScheduledTaskSongEntity(
    taskId = taskId,
    songId = songId,
    allocatedMinutes = allocatedMinutes,
    displayOrder = displayOrder,
    sectionId = sectionId,
)

// ─────────────────────────────────────────────────────────────────────────────
// ScheduledTask — Entity ↔ Domain (aggregate)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps a [ScheduledTaskEntity] + its [songRows] join rows to the [ScheduledTask] aggregate
 * domain model, or `null` if [scheduledDate] is unparseable (a corrupt row is skipped rather
 * than defaulted — a wrong date could make the scheduler treat the row as wildly overdue).
 *
 * Status conversion is guarded via [runCatching] to survive corrupt rows.
 */
fun ScheduledTaskEntity.toDomain(songRows: List<ScheduledTaskSongEntity>): ScheduledTask? {
    val date = runCatching { LocalDate.parse(scheduledDate) }.getOrNull() ?: return null
    return ScheduledTask(
        id = id,
        scheduledDate = date,
        status = runCatching { ScheduledTaskStatus.valueOf(status) }
            .getOrDefault(ScheduledTaskStatus.SCHEDULED),
        isOptionalReview = isOptionalReview,
        isGrouped = isGrouped,
        createdAt = Instant.ofEpochMilli(createdAt),
        updatedAt = Instant.ofEpochMilli(updatedAt),
        songs = songRows.map { it.toDomain() },
    )
}

/** Maps a [ScheduledTaskWithSongs] relation row to the [ScheduledTask] aggregate; see the overload above. */
fun ScheduledTaskWithSongs.toDomain(): ScheduledTask? = task.toDomain(songs)

/**
 * Maps a [ScheduledTask] domain aggregate back to a [ScheduledTaskEntity] for Room persistence.
 * The [ScheduledTask.songs] list is NOT written here; callers must persist those separately
 * via [ScheduledTaskSong.toEntity].
 */
fun ScheduledTask.toEntity(): ScheduledTaskEntity = ScheduledTaskEntity(
    id = id,
    scheduledDate = scheduledDate.toString(),
    status = status.name,
    isOptionalReview = isOptionalReview,
    isGrouped = isGrouped,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)
