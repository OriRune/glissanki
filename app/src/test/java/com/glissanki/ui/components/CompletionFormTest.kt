package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [CompletionForm].
 *
 * [open]'s guard against seeding from missing song data is the report §1.2 regression fix:
 * before M23, [CompletionDialog] fell back to [MasteryLevel.NEW_UNFAMILIAR] whenever `songsById`
 * hadn't loaded a song yet, silently downgrading a song's mastery on confirm.
 */
class CompletionFormTest {

    private fun song(
        id: String = "s1",
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice: Boolean = false,
    ) = Song(
        id = id,
        title = "Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = needsMoreFrequentPractice,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private fun task(
        id: String = "t1",
        songIds: List<String> = listOf("s1"),
    ) = ScheduledTask(
        id = id,
        scheduledDate = LocalDate.of(2026, 7, 2),
        status = ScheduledTaskStatus.SCHEDULED,
        isOptionalReview = false,
        isGrouped = songIds.size > 1,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        songs = songIds.mapIndexed { index, songId ->
            ScheduledTaskSong(taskId = id, songId = songId, allocatedMinutes = 25, displayOrder = index)
        },
    )

    /** Builds a task whose [ScheduledTask.songs] are given explicitly (M37c: section-split slots). */
    private fun taskWithSlots(id: String = "t1", slots: List<ScheduledTaskSong>) = ScheduledTask(
        id = id,
        scheduledDate = LocalDate.of(2026, 7, 2),
        status = ScheduledTaskStatus.SCHEDULED,
        isOptionalReview = false,
        isGrouped = slots.map { it.songId }.distinct().size > 1,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        songs = slots,
    )

    private fun section(
        id: String,
        songId: String = "s1",
        name: String = "Section $id",
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        displayOrder: Int = 0,
        isRetired: Boolean = false,
    ) = Section(
        id = id,
        songId = songId,
        name = name,
        masteryLevel = masteryLevel,
        displayOrder = displayOrder,
        isRetired = isRetired,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    @Test
    fun open_songLoaded_seedsFromRealMasteryLevel_regressionForSectionOnePointTwo() {
        val form = CompletionForm()
        val opened = form.open(task(songIds = listOf("s1")), mapOf("s1" to song(masteryLevel = MasteryLevel.MAINTENANCE_ONLY)))

        assertTrue(opened)
        assertEquals(MasteryLevel.MAINTENANCE_ONLY, form.state.value?.slots?.single()?.mastery)
        // Confirming without touching the dropdown must NOT downgrade mastery to level 1.
        assertEquals(MasteryLevel.MAINTENANCE_ONLY, form.toInputs().single().masteryLevelAfter)
    }

    @Test
    fun open_songMissingFromSongsById_returnsFalseAndStaysClosed() {
        val form = CompletionForm()
        val opened = form.open(task(songIds = listOf("s1")), emptyMap())

        assertFalse(opened)
        assertNull(form.state.value)
    }

    @Test
    fun open_groupedTask_oneSongMissing_returnsFalseAndStaysClosed() {
        val form = CompletionForm()
        val opened = form.open(
            task(songIds = listOf("s1", "s2")),
            mapOf("s1" to song(id = "s1")), // s2 missing
        )

        assertFalse(opened)
        assertNull(form.state.value)
    }

    @Test
    fun setRating_updatesOnlyTargetedSlot() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1", "s2")), mapOf("s1" to song(id = "s1"), "s2" to song(id = "s2")))

        form.setRating("s1", null, SessionRating.HARD)

        val slots = form.state.value!!.slots
        assertEquals(SessionRating.HARD, slots.first { it.songId == "s1" }.rating)
        assertEquals(SessionRating.NORMAL, slots.first { it.songId == "s2" }.rating)
    }

    @Test
    fun setNotes_setMastery_setNmfp_roundTripThroughToInputs() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1")), mapOf("s1" to song(id = "s1")))

        form.setNotes("s1", null, "Focused on the bridge")
        form.setMastery("s1", null, MasteryLevel.FROM_MEMORY)
        form.setNeedsMoreFrequentPractice("s1", null, true)

        val input = form.toInputs().single()
        assertEquals("Focused on the bridge", input.notes)
        assertEquals(MasteryLevel.FROM_MEMORY, input.masteryLevelAfter)
        assertTrue(input.needsMoreFrequentPractice)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M37c — section-split slots (two ScheduledTaskSong rows sharing one songId)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun open_sectionSplitTask_producesTwoIndependentSlots() {
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-a"),
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 1, sectionId = "sec-b"),
            ),
        )
        val secA = section(id = "sec-a", name = "Exposition", masteryLevel = MasteryLevel.LEARNING_SECTIONS)
        val secB = section(id = "sec-b", name = "Coda", masteryLevel = MasteryLevel.FROM_MEMORY)

        val opened = form.open(t, mapOf("s1" to song(id = "s1", masteryLevel = MasteryLevel.MAINTENANCE_ONLY)), mapOf("s1" to listOf(secA, secB)))

        assertTrue(opened)
        val slots = form.state.value!!.slots
        assertEquals(2, slots.size)

        val slotA = slots.single { it.sectionId == "sec-a" }
        assertEquals("Exposition", slotA.sectionName)
        assertEquals(MasteryLevel.LEARNING_SECTIONS, slotA.mastery)

        val slotB = slots.single { it.sectionId == "sec-b" }
        assertEquals("Coda", slotB.sectionName)
        assertEquals(MasteryLevel.FROM_MEMORY, slotB.mastery)
    }

    @Test
    fun setRating_sectionSplitTask_updatesOnlyTargetedSection() {
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-a"),
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 1, sectionId = "sec-b"),
            ),
        )
        form.open(
            t,
            mapOf("s1" to song(id = "s1")),
            mapOf("s1" to listOf(section(id = "sec-a"), section(id = "sec-b"))),
        )

        form.setRating("s1", "sec-a", SessionRating.HARD)

        val slots = form.state.value!!.slots
        assertEquals(SessionRating.HARD, slots.single { it.sectionId == "sec-a" }.rating)
        assertEquals(SessionRating.NORMAL, slots.single { it.sectionId == "sec-b" }.rating)
    }

    @Test
    fun open_sectionUnresolvable_fallsBackToSongMasteryAndNullSectionName() {
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-missing"),
            ),
        )

        val opened = form.open(
            t,
            mapOf("s1" to song(id = "s1", masteryLevel = MasteryLevel.SLOW_WITH_REFERENCE)),
            mapOf("s1" to listOf(section(id = "sec-other"))), // sec-missing not present
        )

        assertTrue(opened)
        val slot = form.state.value!!.slots.single()
        assertNull(slot.sectionName)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE, slot.mastery)
    }

    @Test
    fun toInputs_sectionSplitTask_includesSectionIdPerSlot() {
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-a"),
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 1, sectionId = "sec-b"),
            ),
        )
        form.open(
            t,
            mapOf("s1" to song(id = "s1")),
            mapOf("s1" to listOf(section(id = "sec-a"), section(id = "sec-b"))),
        )

        val inputs = form.toInputs()

        assertEquals(setOf("sec-a", "sec-b"), inputs.map { it.sectionId }.toSet())
    }

    @Test
    fun setNeedsMoreFrequentPractice_sectionSplitTask_updatesBothSlots() {
        // NMFP is song-level, not per-section (report/M37c follow-up bug) — a section-split task
        // (two slots sharing songId "s1") must NOT be able to disagree on NMFP, since only one
        // value is ever persisted to the Song. Toggling it on ONE slot must update BOTH.
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-a"),
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 1, sectionId = "sec-b"),
            ),
        )
        form.open(
            t,
            mapOf("s1" to song(id = "s1", needsMoreFrequentPractice = false)),
            mapOf("s1" to listOf(section(id = "sec-a"), section(id = "sec-b"))),
        )

        form.setNeedsMoreFrequentPractice("s1", "sec-a", true)

        val slots = form.state.value!!.slots
        assertTrue(slots.single { it.sectionId == "sec-a" }.needsMoreFrequentPractice)
        assertTrue(slots.single { it.sectionId == "sec-b" }.needsMoreFrequentPractice)
        // toInputs must carry the same value for every SongCompletionInput of this songId, so
        // CompletePracticeSessionUseCase's per-slot loop can't silently disagree on the flag.
        assertTrue(form.toInputs().all { it.needsMoreFrequentPractice })
    }

    @Test
    fun setNeedsMoreFrequentPractice_wholeSongTask_updatesSingleSlotUnaffected() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1", "s2")), mapOf("s1" to song(id = "s1"), "s2" to song(id = "s2")))

        form.setNeedsMoreFrequentPractice("s1", null, true)

        val slots = form.state.value!!.slots
        assertTrue(slots.single { it.songId == "s1" }.needsMoreFrequentPractice)
        assertFalse(slots.single { it.songId == "s2" }.needsMoreFrequentPractice)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // M38 Step 3 — achieved tempo (genuinely per-slot, unlike NMFP)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun setAchievedTempoBpm_updatesOnlyTargetedSlot() {
        // Unlike NMFP (song-level, always updates every slot sharing a songId), achieved tempo
        // is genuinely per-slot — two sections of the same song can be practiced at different
        // tempos in the same session. This guards against a future regression toward the NMFP
        // pattern.
        val form = CompletionForm()
        val t = taskWithSlots(
            slots = listOf(
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 10, displayOrder = 0, sectionId = "sec-a"),
                ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 15, displayOrder = 1, sectionId = "sec-b"),
            ),
        )
        form.open(
            t,
            mapOf("s1" to song(id = "s1")),
            mapOf("s1" to listOf(section(id = "sec-a"), section(id = "sec-b"))),
        )

        form.setAchievedTempoBpm("s1", "sec-a", 96)

        val slots = form.state.value!!.slots
        assertEquals(96, slots.single { it.sectionId == "sec-a" }.achievedTempoBpm)
        assertNull(slots.single { it.sectionId == "sec-b" }.achievedTempoBpm)
    }

    @Test
    fun toInputs_carriesAchievedTempoBpmThrough() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1")), mapOf("s1" to song(id = "s1")))

        form.setAchievedTempoBpm("s1", null, 120)

        assertEquals(120, form.toInputs().single().achievedTempoBpm)
    }

    @Test
    fun toInputs_achievedTempoBpmDefaultsToNull() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1")), mapOf("s1" to song(id = "s1")))

        assertNull(form.toInputs().single().achievedTempoBpm)
    }

    @Test
    fun dismiss_closesFormAndClearsCurrentTask() {
        val form = CompletionForm()
        form.open(task(), mapOf("s1" to song()))

        form.dismiss()

        assertNull(form.state.value)
        assertNull(form.currentTask())
        assertTrue(form.toInputs().isEmpty())
    }

    @Test
    fun currentTask_reflectsOpenTask() {
        val form = CompletionForm()
        val t = task(id = "t42")
        form.open(t, mapOf("s1" to song()))

        assertEquals("t42", form.currentTask()?.id)
    }
}
