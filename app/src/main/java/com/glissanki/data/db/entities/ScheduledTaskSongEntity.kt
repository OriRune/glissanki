package com.glissanki.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "scheduled_task_songs",
    // M37b: was `["task_id", "song_id"]` — a section-split slot (see [SectionEntity]) emits
    // *multiple* rows for the same (task, song) pair, one per named section, so `song_id` can no
    // longer be part of the uniqueness constraint. `display_order` is already guaranteed unique
    // within a task (the scheduler assigns it 0-based per draft), so the key moves to
    // (task_id, display_order) instead — this also sidesteps the ambiguity of a nullable column
    // inside a composite primary key.
    primaryKeys = ["task_id", "display_order"],
    foreignKeys = [
        ForeignKey(
            entity = ScheduledTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["song_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // M29 (report §3.3): the composite PK only indexes the task_id prefix, so a song-keyed
    // lookup (e.g. the CASCADE delete when a song is removed) full-scans without this index.
    indices = [Index("song_id")],
)
data class ScheduledTaskSongEntity(
    @ColumnInfo(name = "task_id")
    val taskId: String,

    @ColumnInfo(name = "song_id")
    val songId: String,

    @ColumnInfo(name = "allocated_minutes")
    val allocatedMinutes: Int,

    @ColumnInfo(name = "display_order")
    val displayOrder: Int,

    /**
     * The [SectionEntity] this slot named (M37b), or null for a whole-song slot — the vast
     * majority of slots, including every slot scheduled before M37b shipped. Plain nullable
     * column with **no** `@ForeignKey`, mirroring
     * [com.glissanki.data.db.entities.PracticeLogEntity.sectionId]'s rationale: sections are
     * soft-retired, never hard-deleted, so a dangling reference can't occur.
     */
    @ColumnInfo(name = "section_id")
    val sectionId: String? = null,
)
