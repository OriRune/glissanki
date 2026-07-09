package com.glissanki.domain.model

import java.time.Instant
import java.time.LocalDate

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
    /**
     * Calendar date the song was added to the repertoire — drives new-song urgency growth in
     * the scheduler (see [com.glissanki.domain.scheduler.BasicPracticeScheduler]) so a
     * never-practiced song's due-ness increases with calendar time instead of staying frozen.
     * Defaults to the Unix epoch date as a sentinel for fixtures/tests that don't set it
     * explicitly; production code always stamps a real value at song creation.
     */
    val dateAdded: LocalDate = LocalDate.of(1970, 1, 1),
    /**
     * User-estimated minutes this song takes per practice session. Null means "unset" — the
     * scheduler and edit screen fall back to [com.glissanki.domain.model.Settings.sessionLengthMinutes]
     * at read time rather than backfilling existing rows on migration.
     */
    val estimatedDurationMinutes: Int? = null,
    /** Free-form practice notes (M35b). Empty string when not set. */
    val notes: String = "",
    /** User-added reference links (M35b) — e.g. a performance video, a score, a tutorial. */
    val referenceLinks: List<ReferenceLink> = emptyList(),
    /**
     * Lightweight free-form tags (M35c) — e.g. "recital", "sight-reading". Unlike [notes] and
     * [referenceLinks], tags are **not** a `songs` column: they live in the `song_tags` junction
     * table and are populated by [com.glissanki.data.repository.SongRepository]'s observe flows,
     * not by [com.glissanki.data.mappers.SongEntity.toDomain]. Writes go through
     * [com.glissanki.data.repository.SongRepository.setSongTags], never through `updateSong` —
     * see that repository's KDoc for why.
     */
    val tags: List<String> = emptyList(),
    /**
     * User-set target tempo in BPM for this song (M38). Null means "unset" — mirrors
     * [estimatedDurationMinutes]'s "null = unset, no backfill" pattern: existing rows simply
     * start without a target tempo.
     */
    val targetTempoBpm: Int? = null,
)
