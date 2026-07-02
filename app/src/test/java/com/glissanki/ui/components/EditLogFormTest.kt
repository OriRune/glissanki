package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [EditLogForm], including the nested delete-confirmation state that
 * previously lived in its own `remember` and was lost on rotation (report §4.1).
 */
class EditLogFormTest {

    private fun log(
        id: String = "l1",
        songId: String? = "s1",
        rating: SessionRating = SessionRating.NORMAL,
        masteryLevelAfter: MasteryLevel = MasteryLevel.LEARNING_SECTIONS,
        notes: String = "",
    ) = PracticeLog(
        id = id,
        songId = songId,
        startedAt = Instant.EPOCH,
        completedAt = Instant.EPOCH,
        practiceDate = LocalDate.of(2026, 7, 2),
        durationMinutes = 25,
        rating = rating,
        notes = notes,
        masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
        masteryLevelAfter = masteryLevelAfter,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    @Test
    fun open_seedsStateFromLog() {
        val form = EditLogForm()
        form.open(log(songId = "s1", rating = SessionRating.HARD, masteryLevelAfter = MasteryLevel.FROM_MEMORY, notes = "hi"))

        val state = form.state.value!!
        assertEquals("s1", state.songId)
        assertEquals(SessionRating.HARD, state.rating)
        assertEquals(MasteryLevel.FROM_MEMORY, state.mastery)
        assertEquals("hi", state.notes)
        assertFalse(state.showDeleteConfirm)
    }

    @Test
    fun selectSong_null_switchesToLogTimeOnlyAndClosesDropdown() {
        val form = EditLogForm()
        form.open(log(songId = "s1"))

        form.selectSong(null)

        assertNull(form.state.value?.songId)
        assertFalse(form.state.value!!.songDropdownExpanded)
    }

    @Test
    fun selectSong_realSong_reassignsSongId() {
        val form = EditLogForm()
        form.open(log(songId = null))

        form.selectSong("s2")

        assertEquals("s2", form.state.value?.songId)
    }

    @Test
    fun setRating_setMastery_setNotes_roundTripThroughToLog() {
        val form = EditLogForm()
        form.open(log())

        form.setRating(SessionRating.EASY)
        form.setMastery(MasteryLevel.PERFORMANCE_READY)
        form.setNotes("updated notes")

        val edited = form.toLog()!!
        assertEquals(SessionRating.EASY, edited.rating)
        assertEquals(MasteryLevel.PERFORMANCE_READY, edited.masteryLevelAfter)
        assertEquals("updated notes", edited.notes)
    }

    @Test
    fun toLog_preservesIdAndMasteryLevelBeforeFromOriginal() {
        val form = EditLogForm()
        form.open(log(id = "l99"))

        val edited = form.toLog()!!
        assertEquals("l99", edited.id)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, edited.masteryLevelBefore)
    }

    @Test
    fun requestDelete_thenCancelDelete_survivesAsIndependentToggle() {
        val form = EditLogForm()
        form.open(log())

        form.requestDelete()
        assertTrue(form.state.value!!.showDeleteConfirm)

        form.cancelDelete()
        assertFalse(form.state.value!!.showDeleteConfirm)
        // Cancelling the delete confirmation must not also close the edit dialog.
        assertEquals("l1", form.state.value?.log?.id)
    }

    @Test
    fun dismiss_closesForm() {
        val form = EditLogForm()
        form.open(log())

        form.dismiss()

        assertNull(form.state.value)
        assertNull(form.toLog())
    }
}
