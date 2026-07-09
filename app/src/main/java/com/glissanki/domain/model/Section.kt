package com.glissanki.domain.model

import java.time.Instant

/**
 * Domain model for a named sub-part of a song (M37a) — e.g. "development", "m. 34-52 shift".
 *
 * A section has its own [masteryLevel], independent of its owning song's, so the scheduler can
 * eventually (M37b) target a song's weakest sections during acquisition instead of always
 * practicing the whole piece. A section's practice history is not a field here — it's simply the
 * [PracticeLog]s whose [PracticeLog.sectionId] matches this section's [id].
 *
 * Soft-retired via [isRetired] (mirrors [Song.retiredAt]/[Song.status]) rather than deleted, so
 * existing practice logs always resolve to a real section.
 */
data class Section(
    val id: String,
    val songId: String,
    val name: String,
    val masteryLevel: MasteryLevel,
    val displayOrder: Int,
    val isRetired: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    /**
     * User-set target tempo in BPM for this section (M38). Null means "unset" — mirrors
     * [com.glissanki.domain.model.Song.targetTempoBpm]'s "null = unset, no backfill" pattern.
     */
    val targetTempoBpm: Int? = null,
)
