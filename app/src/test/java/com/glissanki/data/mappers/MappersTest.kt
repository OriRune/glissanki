package com.glissanki.data.mappers

import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SectionEntity
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.db.relations.SetlistWithSongs
import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for the entity ↔ domain mapper extension functions.
 *
 * No Android context or Room is required — mappers are pure functions. Tests assert:
 * - Round-trips: entity.toDomain().toEntity() == entity
 * - Specific field conversions: enum, Instant, LocalDate, null handling
 */
class MappersTest {

    // ─────────────────────────────────────────────────────────────────────────
    // Song
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `SongEntity active round-trips through toDomain and toEntity`() {
        val entity = songEntity()
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `SongEntity retired with retiredAt round-trips`() {
        val entity = songEntity(status = "RETIRED", retiredAt = 3_000_000L)
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `SongEntity with non-blank arranger round-trips`() {
        val entity = songEntity(arranger = "Leopold Mozart")
        val domain = entity.toDomain()
        assertEquals("Leopold Mozart", domain.arranger)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `Song toDomain maps masteryLevel enum correctly`() {
        assertEquals(
            MasteryLevel.PERFORMANCE_READY,
            songEntity(masteryLevel = 6).toDomain().masteryLevel,
        )
    }

    @Test
    fun `Song toDomain maps SongStatus ACTIVE correctly`() {
        assertEquals(SongStatus.ACTIVE, songEntity(status = "ACTIVE").toDomain().status)
    }

    @Test
    fun `Song toDomain maps SongStatus RETIRED correctly`() {
        assertEquals(SongStatus.RETIRED, songEntity(status = "RETIRED").toDomain().status)
    }

    @Test
    fun `Song toDomain maps epoch millis to Instant`() {
        val epochMillis = 1_717_000_000_000L
        assertEquals(
            Instant.ofEpochMilli(epochMillis),
            songEntity(createdAt = epochMillis).toDomain().createdAt,
        )
    }

    @Test
    fun `Song toDomain maps null retiredAt to null`() {
        assertNull(songEntity(retiredAt = null).toDomain().retiredAt)
    }

    @Test
    fun `SongEntity with notes and referenceLinks round-trips`() {
        val entity = songEntity(
            notes = "Watch the LH voicing in bar 12",
            referenceLinks = listOf(
                ReferenceLink(label = "Reference performance", url = "https://example.com/video"),
                ReferenceLink(url = "https://example.com/score"),
            ),
        )
        val domain = entity.toDomain()
        assertEquals("Watch the LH voicing in bar 12", domain.notes)
        assertEquals(2, domain.referenceLinks.size)
        assertEquals("Reference performance", domain.referenceLinks[0].label)
        assertEquals("https://example.com/score", domain.referenceLinks[1].url)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `Song toDomain defaults notes and referenceLinks when unset`() {
        val domain = songEntity().toDomain()
        assertEquals("", domain.notes)
        assertEquals(emptyList<ReferenceLink>(), domain.referenceLinks)
    }

    // ── targetTempoBpm (M38) ──────────────────────────────────────────────

    @Test
    fun `SongEntity with a targetTempoBpm round-trips`() {
        val entity = songEntity(targetTempoBpm = 120)
        val domain = entity.toDomain()
        assertEquals(120, domain.targetTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `SongEntity with a null targetTempoBpm round-trips`() {
        val entity = songEntity(targetTempoBpm = null)
        val domain = entity.toDomain()
        assertNull(domain.targetTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PracticeLog
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `PracticeLogEntity round-trips through toDomain and toEntity`() {
        val entity = logEntity()
        assertEquals(entity, entity.toDomain()!!.toEntity())
    }

    @Test
    fun `PracticeLogEntity with scheduledTaskId round-trips`() {
        val entity = logEntity(scheduledTaskId = "task-99")
        assertEquals(entity, entity.toDomain()!!.toEntity())
    }

    @Test
    fun `PracticeLogEntity with a sectionId round-trips`() {
        val entity = logEntity(sectionId = "sec1")
        val domain = entity.toDomain()!!
        assertEquals("sec1", domain.sectionId)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `PracticeLogEntity with a null sectionId round-trips`() {
        val entity = logEntity(sectionId = null)
        val domain = entity.toDomain()!!
        assertNull(domain.sectionId)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `PracticeLogEntity with an achievedTempoBpm round-trips`() {
        val entity = logEntity(achievedTempoBpm = 96)
        val domain = entity.toDomain()!!
        assertEquals(96, domain.achievedTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `PracticeLogEntity with a null achievedTempoBpm round-trips`() {
        val entity = logEntity(achievedTempoBpm = null)
        val domain = entity.toDomain()!!
        assertNull(domain.achievedTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `PracticeLog toDomain maps rating EASY correctly`() {
        assertEquals(SessionRating.EASY, logEntity(rating = "EASY").toDomain()!!.rating)
    }

    @Test
    fun `PracticeLog toDomain maps rating HARD correctly`() {
        assertEquals(SessionRating.HARD, logEntity(rating = "HARD").toDomain()!!.rating)
    }

    @Test
    fun `PracticeLog toDomain maps practiceDate as LocalDate`() {
        assertEquals(
            LocalDate.of(2026, 7, 4),
            logEntity(practiceDate = "2026-07-04").toDomain()!!.practiceDate,
        )
    }

    @Test
    fun `PracticeLog toDomain maps masteryLevelBefore correctly`() {
        assertEquals(
            MasteryLevel.LEARNING_SECTIONS,
            logEntity(masteryLevelBefore = 2).toDomain()!!.masteryLevelBefore,
        )
    }

    @Test
    fun `PracticeLog toDomain returns null for an unparseable practiceDate`() {
        // M29, report §3.3: a corrupt date must be skipped, not crash the caller's mapNotNull.
        assertNull(logEntity(practiceDate = "not-a-date").toDomain())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MasteryHistoryEntry
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `MasteryHistoryEntity round-trips through toDomain and toEntity`() {
        val entity = masteryHistoryEntity()
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `MasteryHistoryEntity without practiceLogId round-trips`() {
        val entity = masteryHistoryEntity(practiceLogId = null)
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `MasteryHistoryEntry toDomain maps PRACTICE_COMPLETION source correctly`() {
        assertEquals(
            MasteryChangeSource.PRACTICE_COMPLETION,
            masteryHistoryEntity(source = "PRACTICE_COMPLETION").toDomain().source,
        )
    }

    @Test
    fun `MasteryHistoryEntry toDomain maps MANUAL_SONG_DETAIL_CHANGE source correctly`() {
        assertEquals(
            MasteryChangeSource.MANUAL_SONG_DETAIL_CHANGE,
            masteryHistoryEntity(source = "MANUAL_SONG_DETAIL_CHANGE").toDomain().source,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ScheduledTaskSong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `ScheduledTaskSongEntity round-trips through toDomain and toEntity`() {
        val entity = ScheduledTaskSongEntity(
            taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 0,
        )
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `ScheduledTaskSongEntity with a sectionId round-trips`() {
        val entity = ScheduledTaskSongEntity(
            taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 0, sectionId = "sec1",
        )
        val domain = entity.toDomain()
        assertEquals("sec1", domain.sectionId)
        assertEquals(entity, domain.toEntity())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ScheduledTask (aggregate)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `ScheduledTaskEntity round-trips through toDomain(empty) and toEntity`() {
        val entity = taskEntity()
        assertEquals(entity, entity.toDomain(emptyList())!!.toEntity())
    }

    @Test
    fun `ScheduledTask toDomain maps scheduledDate as LocalDate`() {
        assertEquals(
            LocalDate.of(2026, 12, 25),
            taskEntity(scheduledDate = "2026-12-25").toDomain(emptyList())!!.scheduledDate,
        )
    }

    @Test
    fun `ScheduledTask toDomain maps status COMPLETED correctly`() {
        assertEquals(
            ScheduledTaskStatus.COMPLETED,
            taskEntity(status = "COMPLETED").toDomain(emptyList())!!.status,
        )
    }

    @Test
    fun `ScheduledTask toDomain maps status DEFERRED correctly`() {
        assertEquals(
            ScheduledTaskStatus.DEFERRED,
            taskEntity(status = "DEFERRED").toDomain(emptyList())!!.status,
        )
    }

    @Test
    fun `ScheduledTask toDomain includes all provided song rows`() {
        val songs = listOf(
            ScheduledTaskSongEntity(taskId = "t1", songId = "s1", allocatedMinutes = 20, displayOrder = 0),
            ScheduledTaskSongEntity(taskId = "t1", songId = "s2", allocatedMinutes = 10, displayOrder = 1),
        )
        val domain = taskEntity().toDomain(songs)!!
        assertEquals(2, domain.songs.size)
        assertEquals("s1", domain.songs[0].songId)
        assertEquals("s2", domain.songs[1].songId)
    }

    @Test
    fun `ScheduledTask toEntity does not include songs`() {
        // Only the task entity fields round-trip — songs are persisted separately.
        val entity = taskEntity()
        val songs = listOf(
            ScheduledTaskSongEntity(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 0),
        )
        val roundTripped = entity.toDomain(songs)!!.toEntity()
        assertEquals(entity, roundTripped)
    }

    @Test
    fun `ScheduledTask toDomain returns null for an unparseable scheduledDate`() {
        // M29, report §3.3: a corrupt date must be skipped, not crash the caller's mapNotNull.
        assertNull(taskEntity(scheduledDate = "not-a-date").toDomain(emptyList()))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // SetlistSong (M35d)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `SetlistSongEntity round-trips through toDomain and toEntity`() {
        val entity = SetlistSongEntity(setlistId = "sl1", songId = "s1", displayOrder = 0)
        assertEquals(entity, entity.toDomain().toEntity())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Setlist (aggregate) (M35d)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `SetlistEntity round-trips through toDomain(empty) and toEntity`() {
        val entity = setlistEntity()
        assertEquals(entity, entity.toDomain(emptyList()).toEntity())
    }

    @Test
    fun `Setlist toDomain includes all provided song rows`() {
        val songs = listOf(
            SetlistSongEntity(setlistId = "sl1", songId = "s1", displayOrder = 0),
            SetlistSongEntity(setlistId = "sl1", songId = "s2", displayOrder = 1),
        )
        val domain = setlistEntity().toDomain(songs)
        assertEquals(2, domain.songs.size)
        assertEquals("s1", domain.songs[0].songId)
        assertEquals("s2", domain.songs[1].songId)
    }

    @Test
    fun `Setlist toDomain sorts song rows by displayOrder regardless of input order`() {
        // @Relation doesn't guarantee row order, so the mapper must sort defensively.
        val songs = listOf(
            SetlistSongEntity(setlistId = "sl1", songId = "s2", displayOrder = 1),
            SetlistSongEntity(setlistId = "sl1", songId = "s1", displayOrder = 0),
        )
        val domain = setlistEntity().toDomain(songs)
        assertEquals("s1", domain.songs[0].songId)
        assertEquals("s2", domain.songs[1].songId)
    }

    @Test
    fun `Setlist toEntity does not include songs`() {
        // Only the setlist entity fields round-trip — songs are persisted separately.
        val entity = setlistEntity()
        val songs = listOf(SetlistSongEntity(setlistId = "sl1", songId = "s1", displayOrder = 0))
        val roundTripped = entity.toDomain(songs).toEntity()
        assertEquals(entity, roundTripped)
    }

    @Test
    fun `SetlistWithSongs toDomain matches the explicit toDomain(songRows) overload`() {
        val songs = listOf(SetlistSongEntity(setlistId = "sl1", songId = "s1", displayOrder = 0))
        val relation = SetlistWithSongs(setlist = setlistEntity(), songs = songs)
        assertEquals(setlistEntity().toDomain(songs), relation.toDomain())
    }

    // ── performanceDate (M36a) ─────────────────────────────────────────────

    @Test
    fun `SetlistEntity round-trips a set performanceDate`() {
        val entity = setlistEntity(performanceDate = "2026-08-15")
        val domain = entity.toDomain(emptyList())
        assertEquals(LocalDate.of(2026, 8, 15), domain.performanceDate)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `SetlistEntity round-trips a null performanceDate`() {
        val entity = setlistEntity(performanceDate = null)
        val domain = entity.toDomain(emptyList())
        assertNull(domain.performanceDate)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `SetlistEntity toDomain falls back to null for an unparseable performanceDate string`() {
        // Guarded like SongEntity's dateAdded: a corrupt string must not crash the mapper.
        val entity = setlistEntity(performanceDate = "not-a-date")
        val domain = entity.toDomain(emptyList())
        assertNull(domain.performanceDate)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Section (M37a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `SectionEntity active round-trips through toDomain and toEntity`() {
        val entity = sectionEntity()
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `SectionEntity retired with retiredAt round-trips`() {
        // toEntity() reconstructs a retired section's retiredAt from updatedAt (see its KDoc) —
        // retiredAt must equal updatedAt here for the round-trip to be exact.
        val entity = sectionEntity(retiredAt = 1_000_000L)
        assertEquals(entity, entity.toDomain().toEntity())
    }

    @Test
    fun `Section toDomain maps masteryLevel enum correctly`() {
        assertEquals(
            MasteryLevel.LEARNING_SECTIONS,
            sectionEntity(masteryLevel = 2).toDomain().masteryLevel,
        )
    }

    @Test
    fun `Section toDomain maps null retiredAt to isRetired false`() {
        assertEquals(false, sectionEntity(retiredAt = null).toDomain().isRetired)
    }

    @Test
    fun `Section toDomain maps non-null retiredAt to isRetired true`() {
        assertEquals(true, sectionEntity(retiredAt = 3_000_000L).toDomain().isRetired)
    }

    @Test
    fun `SectionEntity with a targetTempoBpm round-trips`() {
        val entity = sectionEntity(targetTempoBpm = 88)
        val domain = entity.toDomain()
        assertEquals(88, domain.targetTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    @Test
    fun `SectionEntity with a null targetTempoBpm round-trips`() {
        val entity = sectionEntity(targetTempoBpm = null)
        val domain = entity.toDomain()
        assertNull(domain.targetTempoBpm)
        assertEquals(entity, domain.toEntity())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun songEntity(
        id: String = "s1",
        title: String = "Moonlight Sonata",
        arranger: String = "",
        masteryLevel: Int = 3,
        status: String = "ACTIVE",
        createdAt: Long = 1_000_000L,
        retiredAt: Long? = null,
        notes: String = "",
        referenceLinks: List<ReferenceLink> = emptyList(),
        targetTempoBpm: Int? = null,
    ) = SongEntity(
        id = id, title = title, composerArtist = "Beethoven", arranger = arranger,
        instrument = "Piano", difficulty = 5, masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false, status = status,
        createdAt = createdAt, updatedAt = 2_000_000L, retiredAt = retiredAt,
        notes = notes, referenceLinks = referenceLinks, targetTempoBpm = targetTempoBpm,
    )

    private fun logEntity(
        id: String = "l1",
        practiceDate: String = "2026-06-21",
        rating: String = "NORMAL",
        masteryLevelBefore: Int = 2,
        masteryLevelAfter: Int = 3,
        scheduledTaskId: String? = null,
        sectionId: String? = null,
        achievedTempoBpm: Int? = null,
    ) = PracticeLogEntity(
        id = id, songId = "s1", sectionId = sectionId, startedAt = 1_000_000L, completedAt = 1_100_000L,
        practiceDate = practiceDate, durationMinutes = 25, rating = rating, notes = "Good session",
        masteryLevelBefore = masteryLevelBefore, masteryLevelAfter = masteryLevelAfter,
        wasScheduled = true, scheduledTaskId = scheduledTaskId,
        createdAt = 1_000_000L, updatedAt = 1_000_000L, achievedTempoBpm = achievedTempoBpm,
    )

    private fun masteryHistoryEntity(
        id: String = "mh1",
        source: String = "PRACTICE_COMPLETION",
        practiceLogId: String? = "l1",
    ) = MasteryHistoryEntity(
        id = id, songId = "s1", changedAt = 1_500_000L,
        oldLevel = 2, newLevel = 3, source = source, practiceLogId = practiceLogId,
    )

    private fun taskEntity(
        id: String = "t1",
        scheduledDate: String = "2026-06-21",
        status: String = "SCHEDULED",
    ) = ScheduledTaskEntity(
        id = id, scheduledDate = scheduledDate, status = status,
        isOptionalReview = false, isGrouped = false,
        createdAt = 1_000_000L, updatedAt = 1_000_000L,
    )

    private fun setlistEntity(
        id: String = "sl1",
        name: String = "Autumn Recital",
        performanceDate: String? = null,
    ) = SetlistEntity(
        id = id, name = name, createdAt = 1_000_000L, updatedAt = 1_000_000L, performanceDate = performanceDate,
    )

    private fun sectionEntity(
        id: String = "sec1",
        songId: String = "s1",
        name: String = "Development",
        masteryLevel: Int = 1,
        displayOrder: Int = 0,
        retiredAt: Long? = null,
        targetTempoBpm: Int? = null,
    ) = SectionEntity(
        id = id, songId = songId, name = name, masteryLevel = masteryLevel,
        displayOrder = displayOrder, retiredAt = retiredAt,
        createdAt = 1_000_000L, updatedAt = 1_000_000L, targetTempoBpm = targetTempoBpm,
    )
}
