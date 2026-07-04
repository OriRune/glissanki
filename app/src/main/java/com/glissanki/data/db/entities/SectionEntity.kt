package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A named sub-part of a song (M37a) — e.g. "development", "m. 34-52 shift" — with its own mastery
 * level, so the scheduler can eventually (M37b) target a song's weakest sections during acquisition
 * instead of always practicing the whole piece. Mirrors [SetlistEntity]'s identity shape (own `id`,
 * renameable, own timestamps) but is cascade-owned by a single [SongEntity] like [SongTagEntity],
 * since a section has no independent existence apart from its song.
 *
 * Soft-retired via [retiredAt] (mirrors [SongEntity.retiredAt]) rather than hard-deleted, so a
 * section's practice history (see [PracticeLogEntity.sectionId]) always resolves to a real row.
 */
@Entity(
    tableName = "sections",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("song_id")],
)
data class SectionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "mastery_level")
    val masteryLevel: Int,

    @ColumnInfo(name = "display_order")
    val displayOrder: Int,

    @ColumnInfo(name = "retired_at")
    val retiredAt: Long? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    /** User-set target tempo in BPM (M38). Null means "unset". See [com.glissanki.domain.model.Section.targetTempoBpm]. */
    @ColumnInfo(name = "target_tempo_bpm")
    val targetTempoBpm: Int? = null,
)
