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
 * [onSchedulingDataChanged] (M37b) is invoked whenever a change could alter which section(s) the
 * scheduler names inside a song's slot: a mastery-level change or a retire/restore. Mirrors
 * [SetlistRepository.setPerformanceDate]'s notification pattern. `addSection`/`renameSection`
 * don't notify — a brand-new section starts at [MasteryLevel.NEW_UNFAMILIAR] (already the weakest
 * possible level, so no existing selection becomes stale) and a rename doesn't change eligibility.
 *
 * The [now] and [newId] providers default to [Instant.now] and [UUID.randomUUID] so tests can
 * inject deterministic values.
 */
class SectionRepository(
    private val sectionDao: SectionDao,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val onSchedulingDataChanged: suspend () -> Unit = {},
) {

    /** Emits active (non-retired) sections for [songId], ordered by [Section.displayOrder]. */
    fun observeBySong(songId: String): Flow<List<Section>> =
        sectionDao.observeBySong(songId).map { rows -> rows.map { it.toDomain() } }

    /**
     * Snapshot of every song's active (non-retired) sections, keyed by songId and ordered by
     * [Section.displayOrder] — the scheduler-facing bulk read M37a deferred to M37b. Backed by
     * [SectionDao.getAll] (added in M37a for backup export; reused here for the same
     * read-everything-once shape).
     */
    suspend fun getActiveSectionsBySong(): Map<String, List<Section>> =
        groupActiveSectionsBySong(sectionDao.getAll())

    /**
     * Reactive counterpart to [getActiveSectionsBySong] — re-emits whenever any section's
     * mastery level or retirement state changes, for [SchedulingViewModel]'s forecast recompute.
     */
    fun observeActiveSectionsBySong(): Flow<Map<String, List<Section>>> =
        sectionDao.observeAllActive().map { rows -> groupActiveSectionsBySong(rows) }

    private fun groupActiveSectionsBySong(rows: List<SectionEntity>): Map<String, List<Section>> =
        rows.filter { it.retiredAt == null }
            .groupBy { it.songId }
            .mapValues { (_, songRows) -> songRows.map { it.toDomain() }.sortedBy { it.displayOrder } }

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
        onSchedulingDataChanged()
    }

    /**
     * Sets section [id]'s target tempo in BPM (M38), or clears it if [bpm] is null. No-op if the
     * section no longer exists. Unlike [setSectionMastery], this does **not** call
     * [onSchedulingDataChanged] — tempo is a practice-reference value with no bearing on which
     * section the scheduler names inside a song's slot (that's driven by mastery level and
     * retirement state only, per the class doc above), so notifying here would trigger an
     * unnecessary recalculation.
     */
    suspend fun setSectionTargetTempo(id: String, bpm: Int?) {
        val existing = sectionDao.getById(id) ?: return
        sectionDao.update(existing.copy(targetTempoBpm = bpm, updatedAt = now().toEpochMilli()))
    }

    /** Soft-retires section [id]. No-op if the section no longer exists or is already retired. */
    suspend fun retireSection(id: String) {
        val existing = sectionDao.getById(id) ?: return
        if (existing.retiredAt != null) return
        sectionDao.update(existing.copy(retiredAt = now().toEpochMilli(), updatedAt = now().toEpochMilli()))
        onSchedulingDataChanged()
    }

    /** Un-retires section [id] (undo). No-op if the section no longer exists. */
    suspend fun restoreSection(id: String) {
        val existing = sectionDao.getById(id) ?: return
        sectionDao.update(existing.copy(retiredAt = null, updatedAt = now().toEpochMilli()))
        onSchedulingDataChanged()
    }
}
