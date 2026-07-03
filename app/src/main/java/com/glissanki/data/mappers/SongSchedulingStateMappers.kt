package com.glissanki.data.mappers

import com.glissanki.data.db.entities.SongSchedulingStateEntity
import com.glissanki.domain.model.SongSchedulingState
import java.time.LocalDate

/** Maps a [SongSchedulingStateEntity] (Room row) to the [SongSchedulingState] domain model. */
fun SongSchedulingStateEntity.toDomain(): SongSchedulingState = SongSchedulingState(
    songId = songId,
    stabilityDays = stabilityDays,
    hardRatingStreak = hardRatingStreak,
    easyRatingStreak = easyRatingStreak,
    lastUpdatedDate = lastUpdatedDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
)

/** Maps a [SongSchedulingState] domain model back to a [SongSchedulingStateEntity]. */
fun SongSchedulingState.toEntity(): SongSchedulingStateEntity = SongSchedulingStateEntity(
    songId = songId,
    stabilityDays = stabilityDays,
    hardRatingStreak = hardRatingStreak,
    easyRatingStreak = easyRatingStreak,
    lastUpdatedDate = lastUpdatedDate?.toString(),
)
