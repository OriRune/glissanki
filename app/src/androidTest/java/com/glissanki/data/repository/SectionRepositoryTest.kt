package com.glissanki.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.domain.model.MasteryLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Instrumented tests for [SectionRepository] (M37a).
 *
 * Uses an in-memory Room database and injects a fixed [Instant] and a counter-based id
 * provider so every test is fully deterministic — mirrors [SetlistRepositoryTest]'s harness.
 * Songs are created via a co-located [SongRepository] instance so cascade-delete tests exercise
 * the real cross-table FK behavior, not a stub.
 */
@RunWith(AndroidJUnit4::class)
class SectionRepositoryTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: SectionRepository
    private lateinit var songRepo: SongRepository

    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private var idCounter = 0
    private var schedulingChangedCount = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            GlissankiDatabase::class.java,
        ).allowMainThreadQueries().build()

        idCounter = 0
        schedulingChangedCount = 0
        repo = SectionRepository(
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            onSchedulingDataChanged = { schedulingChangedCount++ },
        )
        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "song-${++idCounter}" },
            database = db,
        )
    }

    @After
    fun tearDown() { db.close() }

    private suspend fun createSong(title: String = "Test Song") = songRepo.createSong(
        title = title,
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // addSection / renameSection / setSectionMastery
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addSection_insertsWithNewUnfamiliarMasteryAndAppendedOrder() = runTest {
        val songId = createSong()

        val id = repo.addSection(songId, "Development")

        val sections = repo.observeBySong(songId).first()
        assertEquals(1, sections.size)
        assertEquals(id, sections[0].id)
        assertEquals("Development", sections[0].name)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, sections[0].masteryLevel)
        assertEquals(0, sections[0].displayOrder)
    }

    @Test
    fun addSection_appendsAfterExistingSections() = runTest {
        val songId = createSong()
        repo.addSection(songId, "First")
        repo.addSection(songId, "Second")

        val sections = repo.observeBySong(songId).first()
        assertEquals(listOf("First", "Second"), sections.map { it.name })
        assertEquals(0, sections[0].displayOrder)
        assertEquals(1, sections[1].displayOrder)
    }

    @Test
    fun renameSection_updatesName() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Old Name")

        repo.renameSection(id, "New Name")

        assertEquals("New Name", repo.observeBySong(songId).first()[0].name)
    }

    @Test
    fun renameSection_nonExistentId_isNoOp() = runTest {
        // Must not throw even though no section with this id exists.
        repo.renameSection("nope", "New Name")
    }

    @Test
    fun setSectionMastery_updatesLevel() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")

        repo.setSectionMastery(id, MasteryLevel.AT_TEMPO_WITH_REFERENCE)

        assertEquals(
            MasteryLevel.AT_TEMPO_WITH_REFERENCE,
            repo.observeBySong(songId).first()[0].masteryLevel,
        )
    }

    @Test
    fun setSectionMastery_nonExistentId_isNoOp() = runTest {
        repo.setSectionMastery("nope", MasteryLevel.FROM_MEMORY)
    }

    @Test
    fun setSectionTargetTempo_updatesBpm() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")

        repo.setSectionTargetTempo(id, 120)

        assertEquals(120, repo.observeBySong(songId).first()[0].targetTempoBpm)
    }

    @Test
    fun setSectionTargetTempo_nullClearsIt() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")
        repo.setSectionTargetTempo(id, 120)

        repo.setSectionTargetTempo(id, null)

        assertEquals(null, repo.observeBySong(songId).first()[0].targetTempoBpm)
    }

    @Test
    fun setSectionTargetTempo_nonExistentId_isNoOp() = runTest {
        repo.setSectionTargetTempo("nope", 120)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // retireSection / restoreSection
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun retireSection_excludesItFromObserveBySong() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")

        repo.retireSection(id)

        assertTrue(repo.observeBySong(songId).first().isEmpty())
    }

    @Test
    fun retireSection_thenRestoreSection_reappearsInObserveBySong() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")
        repo.retireSection(id)

        repo.restoreSection(id)

        val sections = repo.observeBySong(songId).first()
        assertEquals(1, sections.size)
        assertEquals(id, sections[0].id)
    }

    @Test
    fun retireSection_doesNotAffectOtherSectionsOfSameSong() = runTest {
        val songId = createSong()
        val kept = repo.addSection(songId, "Keep")
        val retired = repo.addSection(songId, "Retire")

        repo.retireSection(retired)

        val remaining = repo.observeBySong(songId).first().map { it.id }
        assertEquals(listOf(kept), remaining)
    }

    @Test
    fun retireSection_nonExistentId_isNoOp() = runTest {
        repo.retireSection("nope")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // observeBySong ordering + cascade delete
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun observeBySong_ordersByDisplayOrder() = runTest {
        val songId = createSong()
        val first = repo.addSection(songId, "First")
        val second = repo.addSection(songId, "Second")
        val third = repo.addSection(songId, "Third")

        val ids = repo.observeBySong(songId).first().map { it.id }

        assertEquals(listOf(first, second, third), ids)
    }

    @Test
    fun observeBySong_isSongScoped() = runTest {
        val songId1 = createSong("First Song")
        val songId2 = createSong("Second Song")
        repo.addSection(songId1, "Song 1 Section")
        repo.addSection(songId2, "Song 2 Section")

        val sections1 = repo.observeBySong(songId1).first()

        assertEquals(1, sections1.size)
        assertEquals("Song 1 Section", sections1[0].name)
    }

    @Test
    fun deleteSong_cascadeRemovesItsSections() = runTest {
        val songId = createSong()
        repo.addSection(songId, "Development")

        songRepo.deleteSong(songId)

        assertTrue(repo.observeBySong(songId).first().isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // getActiveSectionsBySong / observeActiveSectionsBySong (M37b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun getActiveSectionsBySong_groupsBySongAndExcludesRetired() = runTest {
        val songId1 = createSong("First Song")
        val songId2 = createSong("Second Song")
        repo.addSection(songId1, "Kept")
        val retired = repo.addSection(songId1, "Retired")
        repo.addSection(songId2, "Other Song's Section")
        repo.retireSection(retired)

        val bySong = repo.getActiveSectionsBySong()

        assertEquals(setOf(songId1, songId2), bySong.keys)
        assertEquals(listOf("Kept"), bySong.getValue(songId1).map { it.name })
        assertEquals(listOf("Other Song's Section"), bySong.getValue(songId2).map { it.name })
    }

    @Test
    fun getActiveSectionsBySong_emptyWhenNoSections() = runTest {
        createSong()
        assertTrue(repo.getActiveSectionsBySong().isEmpty())
    }

    @Test
    fun observeActiveSectionsBySong_reemitsWhenMasteryOrRetirementChanges() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")

        assertEquals(
            MasteryLevel.NEW_UNFAMILIAR,
            repo.observeActiveSectionsBySong().first().getValue(songId).single().masteryLevel,
        )

        repo.setSectionMastery(id, MasteryLevel.FROM_MEMORY)
        assertEquals(
            MasteryLevel.FROM_MEMORY,
            repo.observeActiveSectionsBySong().first().getValue(songId).single().masteryLevel,
        )

        repo.retireSection(id)
        assertTrue(repo.observeActiveSectionsBySong().first().isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Scheduling-change hook (M37b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addSection_doesNotNotifySchedulingHook() = runTest {
        val songId = createSong()
        schedulingChangedCount = 0

        repo.addSection(songId, "Development")

        assertEquals(0, schedulingChangedCount)
    }

    @Test
    fun renameSection_doesNotNotifySchedulingHook() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Old Name")
        schedulingChangedCount = 0

        repo.renameSection(id, "New Name")

        assertEquals(0, schedulingChangedCount)
    }

    @Test
    fun setSectionMastery_notifiesSchedulingHook() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")
        schedulingChangedCount = 0

        repo.setSectionMastery(id, MasteryLevel.FROM_MEMORY)

        assertEquals(1, schedulingChangedCount)
    }

    @Test
    fun retireSection_thenRestoreSection_eachNotifySchedulingHook() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")
        schedulingChangedCount = 0

        repo.retireSection(id)
        assertEquals(1, schedulingChangedCount)

        repo.restoreSection(id)
        assertEquals(2, schedulingChangedCount)
    }

    @Test
    fun setSectionTargetTempo_doesNotNotifySchedulingHook() = runTest {
        val songId = createSong()
        val id = repo.addSection(songId, "Development")
        schedulingChangedCount = 0

        repo.setSectionTargetTempo(id, 120)

        assertEquals(0, schedulingChangedCount)
    }
}
