package com.glissanki.domain.model

import java.time.Instant

/**
 * Domain model for a named, ordered collection of songs (M35d).
 *
 * This is an aggregate: [songs] contains the ordered [SetlistSong] join rows, loaded alongside
 * the setlist row by the repository. Song titles are not stored here — callers resolve them
 * against the song repository, mirroring how [ScheduledTask] resolves its songs elsewhere.
 */
data class Setlist(
    val id: String,
    val name: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Ordered list of song slots for this setlist (by [SetlistSong.displayOrder]). */
    val songs: List<SetlistSong>,
)
