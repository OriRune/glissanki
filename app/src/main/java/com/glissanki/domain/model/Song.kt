package com.glissanki.domain.model

import java.time.Instant

/**
 * Domain model for a song in the user's repertoire.
 *
 * [masteryLevel] and [status] are typed using the existing domain enums;
 * timestamps use [Instant] rather than raw epoch-millis.
 */
data class Song(
    val id: String,
    val title: String,
    val composerArtist: String,
    /** Optional arranger, separate from the composer / artist. Empty string when not set. */
    val arranger: String = "",
    val instrument: String,
    /** Difficulty rating 1–5 (user-assigned via the song edit stepper). */
    val difficulty: Int,
    val masteryLevel: MasteryLevel,
    /** Set by the user to flag a song as needing extra repetitions. */
    val needsMoreFrequentPractice: Boolean,
    /** When true, the scheduler allocates two practice slots per session for this song. */
    val scheduleDoubleSessions: Boolean = false,
    val status: SongStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Non-null when [status] is [SongStatus.RETIRED]. */
    val retiredAt: Instant?,
)
