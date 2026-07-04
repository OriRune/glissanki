package com.glissanki.data.repository

import com.glissanki.data.db.dao.SectionDao
import com.glissanki.data.db.entities.SectionEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Section
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

/**
 * Provides access to song sections (M37a — [Section]) backed by Room.
 *
 * ViewModels receive [Section] domain models only — Room entities are confined to this class and
 * the mapper layer, mirroring [SetlistRepository]. Unlike [SongRepository]'s stitched-on `tags`,
 * sections are **not** folded into the [com.glissanki.domain.model.Song] aggregate — callers
 * observe them separately (see [com.glissanki.ui.screens.repertoire.SongDetailViewModel]), so
 * there's no read-modify-write path that could silently drop a song's sections.
 *
 * **No [onSchedulingDataChanged]-style hook in M37a** — sections don't yet affect scheduling.
 * M37b, which teaches the scheduler to target weak sections, should add one here (mirroring
 * [SetlistRepository.setPerformanceDate]'s notification on every write that could change what the
 * scheduler sees) once mastery-level and retirement changes are load-bearing for the ramp.
 *
 * The [now] and [newId] providers default to [Instant.now] and [UUID.randomUUID] so tests can
 * inject deterministic values.
 */
class SectionRepository(
    private val sectionDao: SectionDao,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {

    /** Emits active (non-retired) sections for [songId], ordered by [Section.displayOrder]. */
    fun observeBySong(songId: String): Flow<List<Section>> =
        sectionDao.observeBySong(songId).map { rows -> rows.map { it.toDomain() } }

    /** Creates a new section named [name] on [songId], appended after any existing sections. */
    suspend fun addSection(songId: String, name: String): String {
        val id = newId()
        val timestamp = now().toEpochMilli()
        val nextOrder = (sectionDao.getMaxDisplayOrder(songId) ?: -1) + 1
        sectionDao.insert(
            SectionEntity(
                id = id,
                songId = songId,
                name = name,
                masteryLevel = MasteryLevel.NEW_UNFAMILIAR.level,
                displayOrder = nextOrder,
                createdAt = timestamp,
                updatedAt = timestamp,
            )
        )
        return id
    }

    /** Renames section [id] to [name]. No-op if the section no longer exists. */
    suspend fun renameSection(id: String, name: String) {
        val existing = sectionDao.getById(id) ?: return
        sectionDao.update(existing.copy(name = name, updatedAt = now().toEpochMilli()))
    }

    /** Sets section [id]'s mastery level. No-op if the section no longer exists. */
    suspend fun setSectionMastery(id: String, level: MasteryLevel) {
        val existing = sectionDao.getById(id) ?: return
        sectionDao.update(existing.copy(masteryLevel = level.level, updatedAt = now().toEpochMilli()))
    }

    /** Soft-retires section [id]. No-op if the section no longer exists or is already retired. */
    suspend fun retireSection(id: String) {
        val existing = sectionDao.getById(id) ?: return
        if (existing.retiredAt != null) return
        sectionDao.update(existing.copy(retiredAt = now().toEpochMilli(), updatedAt = now().toEpochMilli()))
    }

    /** Un-retires section [id] (undo). No-op if the section no longer exists. */
    suspend fun restoreSection(id: String) {
        val existing = sectionDao.getById(id) ?: return
        sectionDao.update(existing.copy(retiredAt = null, updatedAt = now().toEpochMilli()))
    }
}
