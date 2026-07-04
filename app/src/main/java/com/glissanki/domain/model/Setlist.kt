package com.glissanki.domain.model

import java.time.Instant
import java.time.LocalDate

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
    /**
     * Target performance date (M36a), e.g. "recital Aug 15". Null means the setlist has no
     * attached date — its member songs schedule as normal, with no ramp (see
     * [com.glissanki.domain.scheduler.PerformanceRamp]).
     */
    val performanceDate: LocalDate? = null,
)
