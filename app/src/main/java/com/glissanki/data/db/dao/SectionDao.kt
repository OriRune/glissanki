package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.glissanki.data.db.entities.SectionEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO for the `sections` table (M37a — [com.glissanki.domain.model.Section]). Sections are
 * soft-retired (see [SectionEntity.retiredAt]), never hard-deleted, so [observeBySong] filters
 * retired rows out for the normal song-detail list while [getById] still resolves a retired
 * section for undo / practice-history lookups.
 */
@Dao
interface SectionDao {

    @Insert
    suspend fun insert(section: SectionEntity)

    @Update
    suspend fun update(section: SectionEntity)

    @Query("SELECT * FROM sections WHERE id = :id")
    suspend fun getById(id: String): SectionEntity?

    @Query("SELECT * FROM sections WHERE song_id = :songId AND retired_at IS NULL ORDER BY display_order")
    fun observeBySong(songId: String): Flow<List<SectionEntity>>

    /**
     * Every active (non-retired) section across all songs (M37b) — backs
     * [com.glissanki.data.repository.SectionRepository.observeActiveSectionsBySong], the
     * scheduler-facing reactive counterpart to [getAll]'s one-shot bulk read.
     */
    @Query("SELECT * FROM sections WHERE retired_at IS NULL")
    fun observeAllActive(): Flow<List<SectionEntity>>

    @Query("SELECT * FROM sections WHERE song_id = :songId ORDER BY display_order")
    suspend fun getAllBySong(songId: String): List<SectionEntity>

    @Query("SELECT MAX(display_order) FROM sections WHERE song_id = :songId")
    suspend fun getMaxDisplayOrder(songId: String): Int?

    /** Backup export — see [com.glissanki.data.repository.BackupRepository.exportBackup]. */
    @Query("SELECT * FROM sections")
    suspend fun getAll(): List<SectionEntity>

    /** Backup import / destructive data tools. */
    @Query("DELETE FROM sections")
    suspend fun deleteAll()
}
