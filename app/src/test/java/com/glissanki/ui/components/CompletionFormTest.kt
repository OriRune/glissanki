package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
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

        form.setRating("s1", SessionRating.HARD)

        val slots = form.state.value!!.slots
        assertEquals(SessionRating.HARD, slots.first { it.songId == "s1" }.rating)
        assertEquals(SessionRating.NORMAL, slots.first { it.songId == "s2" }.rating)
    }

    @Test
    fun setNotes_setMastery_setNmfp_roundTripThroughToInputs() {
        val form = CompletionForm()
        form.open(task(songIds = listOf("s1")), mapOf("s1" to song(id = "s1")))

        form.setNotes("s1", "Focused on the bridge")
        form.setMastery("s1", MasteryLevel.FROM_MEMORY)
        form.setNeedsMoreFrequentPractice("s1", true)

        val input = form.toInputs().single()
        assertEquals("Focused on the bridge", input.notes)
        assertEquals(MasteryLevel.FROM_MEMORY, input.masteryLevelAfter)
        assertTrue(input.needsMoreFrequentPractice)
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
