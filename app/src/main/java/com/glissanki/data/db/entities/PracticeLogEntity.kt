package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "practice_logs",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("song_id"),
        Index("practice_date"),
        Index("completed_at"),
        Index("section_id"),
    ],
)
data class PracticeLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "song_id")
    val songId: String?,

    /**
     * The [SectionEntity] this log targeted (M37), or null for a whole-song log — the vast
     * majority of logs, including every log written before M37a shipped. Deliberately a plain
     * nullable column with **no** `@ForeignKey`: sections are soft-retired, never hard-deleted, so
     * a dangling reference can't occur, and a real FK would force a `practice_logs` table-recreate
     * migration (like [com.glissanki.data.db.GlissankiDatabase.MIGRATION_4_5]) for no benefit.
     */
    @ColumnInfo(name = "section_id")
    val sectionId: String? = null,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long,

    @ColumnInfo(name = "practice_date")
    val practiceDate: String,

    @ColumnInfo(name = "duration_minutes")
    val durationMinutes: Int,

    @ColumnInfo(name = "rating")
    val rating: String,

    @ColumnInfo(name = "notes")
    val notes: String,

    @ColumnInfo(name = "mastery_level_before")
    val masteryLevelBefore: Int,

    @ColumnInfo(name = "mastery_level_after")
    val masteryLevelAfter: Int,

    @ColumnInfo(name = "was_scheduled")
    val wasScheduled: Boolean,

    @ColumnInfo(name = "scheduled_task_id")
    val scheduledTaskId: String?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    /** User-recorded achieved tempo in BPM (M38). Null means "not recorded". See [com.glissanki.domain.model.PracticeLog.achievedTempoBpm]. */
    @ColumnInfo(name = "achieved_tempo_bpm")
    val achievedTempoBpm: Int? = null,

    /**
     * Whether an audio recording was captured for this session (M40 Step 7). The backing file, if
     * any, lives at `recordings/${id}.m4a` in app-internal storage — the filename is deterministic
     * from [id], so no separate path column is needed. See
     * [com.glissanki.domain.model.PracticeLog.hasRecording]'s KDoc for the playback-safety caveat:
     * this flag can outlive its file (e.g. after a merge-mode backup import), so callers must
     * always check actual file existence before offering playback, not just this column.
     */
    @ColumnInfo(name = "has_recording")
    val hasRecording: Boolean = false,
)
