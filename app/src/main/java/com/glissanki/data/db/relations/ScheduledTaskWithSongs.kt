package com.glissanki.data.db.relations

import androidx.room.Embedded
import androidx.room.Relation
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity

/**
 * A [ScheduledTaskEntity] joined with its [ScheduledTaskSongEntity] rows in a single query
 * (M29, report §3.3), replacing the previous per-task `getSongsForTask` loop (N+1).
 *
 * DAO methods returning this type must be annotated `@Transaction` so Room's Flow invalidation
 * tracker watches both `scheduled_tasks` and `scheduled_task_songs` — this is also what fixes
 * `observeTasksForDate` not re-emitting when only the join table changed.
 */
data class ScheduledTaskWithSongs(
    @Embedded val task: ScheduledTaskEntity,
    @Relation(parentColumn = "id", entityColumn = "task_id")
    val songs: List<ScheduledTaskSongEntity>,
)
