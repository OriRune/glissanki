package com.glissanki.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.glissanki.data.db.entities.SongTagEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO for the `song_tags` junction table (M35c). Tags are plain strings with no independent
 * identity — see [SongTagEntity]'s KDoc. [SongRepository][com.glissanki.data.repository.SongRepository]
 * combines [observeAll]/[observeTagsForSong] with the [com.glissanki.data.db.entities.SongEntity]
 * flows to populate [com.glissanki.domain.model.Song.tags]; it never reads tags through a
 * `@Relation` since a relation here would just return this same entity list.
 */
@Dao
interface SongTagDao {

    /**
     * [OnConflictStrategy.IGNORE] as a belt-and-suspenders against inserting a duplicate
     * (song_id, tag) pair — callers already de-duplicate via
     * [com.glissanki.data.repository.normalizeTags] before inserting.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: SongTagEntity)

    @Query("DELETE FROM song_tags WHERE song_id = :songId")
    suspend fun deleteForSong(songId: String)

    @Query("SELECT * FROM song_tags")
    fun observeAll(): Flow<List<SongTagEntity>>

    @Query("SELECT tag FROM song_tags WHERE song_id = :songId ORDER BY tag COLLATE NOCASE")
    fun observeTagsForSong(songId: String): Flow<List<String>>

    /**
     * Every distinct tag in use across the whole repertoire, for filter chips / autocomplete.
     *
     * Plain `SELECT DISTINCT tag` would NOT dedupe "Recital" (from one song) against "recital"
     * (from another) — SQLite's default text comparison is case-sensitive, so those are two
     * literal, distinct rows here even though [com.glissanki.data.repository.normalizeTags] only
     * dedupes case-insensitively *within* a single song's tag list. `GROUP BY tag COLLATE NOCASE`
     * buckets case-insensitive duplicates together across all songs, and `MIN(tag)` — a proper
     * aggregate, unlike a bare column reference — deterministically picks one representative
     * casing per bucket (whichever sorts first under the column's default binary collation).
     */
    @Query("SELECT MIN(tag) AS tag FROM song_tags GROUP BY tag COLLATE NOCASE ORDER BY tag COLLATE NOCASE")
    fun observeDistinctTags(): Flow<List<String>>

    /** Backup export — see [com.glissanki.data.repository.BackupRepository.exportBackup]. */
    @Query("SELECT * FROM song_tags")
    suspend fun getAll(): List<SongTagEntity>

    /** Backup import / destructive data tools. */
    @Query("DELETE FROM song_tags")
    suspend fun deleteAll()
}
