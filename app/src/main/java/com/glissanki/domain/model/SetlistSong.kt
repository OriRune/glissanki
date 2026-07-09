package com.glissanki.domain.model

/**
 * Domain model for a song slot within a [Setlist].
 *
 * Represents the join row between a setlist and one of its songs, including the display
 * ordering within the setlist.
 */
data class SetlistSong(
    val setlistId: String,
    val songId: String,
    /** Zero-based position within the setlist's song list. */
    val displayOrder: Int,
)
