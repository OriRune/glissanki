package com.glissanki.domain.model

import java.time.Instant

/**
 * Domain model for a single mastery-level change event.
 *
 * Created whenever a song's [MasteryLevel] transitions — either automatically
 * after a practice session ([MasteryChangeSource.PRACTICE_COMPLETION]) or
 * manually via song-detail editing ([MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE]).
 */
data class MasteryHistoryEntry(
    val id: String,
    val songId: String,
    val changedAt: Instant,
    val oldLevel: MasteryLevel,
    val newLevel: MasteryLevel,
    val source: MasteryChangeSource,
    /** Non-null when the change originated from a practice log. */
    val practiceLogId: String?,
)
