package com.glissanki.ui.components

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * JVM unit tests for [UnscheduledLogForm].
 *
 * [selectedSongId] null ("log time only") is the report §4.3 item 7 fix — a standalone timer
 * completing with zero active songs is now a valid, loggable outcome instead of a dead end.
 */
class UnscheduledLogFormTest {

    private fun song(id: String = "s1", masteryLevel: MasteryLevel = MasteryLevel.LEARNING_SECTIONS, nmfp: Boolean = false) = Song(
        id = id,
        title = "Song $id",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = nmfp,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    @Test
    fun open_withSongs_defaultsToFirstSongAndSeedsMasteryNmfp() {
        val form = UnscheduledLogForm()
        form.open(listOf(song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY, nmfp = true), song(id = "s2")), defaultDurationMinutes = 25)

        val state = form.state.value!!
        assertEquals("s1", state.selectedSongId)
        assertEquals(MasteryLevel.FROM_MEMORY, state.mastery)
        assertTrue(state.needsMoreFrequentPractice)
        assertEquals(25, state.durationMinutes)
    }

    @Test
    fun open_withEmptySongs_defaultsToLogTimeOnly_regressionForSectionFourPointThreeItemSeven() {
        val form = UnscheduledLogForm()
        form.open(emptyList(), defaultDurationMinutes = 30)

        val state = form.state.value!!
        assertNull(state.selectedSongId)
        assertNull(state.selectedSong)
        // The dialog must be immediately usable — not blocked on having a song to pick.
        assertEquals(30, state.durationMinutes)
    }

    @Test
    fun open_withInitialSongId_preSelectsMatchingSong() {
        val form = UnscheduledLogForm()
        form.open(listOf(song(id = "s1"), song(id = "s2")), defaultDurationMinutes = 25, initialSongId = "s2")

        assertEquals("s2", form.state.value?.selectedSongId)
    }

    @Test
    fun selectSong_null_switchesToLogTimeOnlyAndClosesDropdown() {
        val form = UnscheduledLogForm()
        form.open(listOf(song(id = "s1", masteryLevel = MasteryLevel.FROM_MEMORY)), defaultDurationMinutes = 25)

        form.selectSong(null)

        val state = form.state.value!!
        assertNull(state.selectedSongId)
        assertEquals(MasteryLevel.NEW_UNFAMILIAR, state.mastery)
        assertFalse(state.needsMoreFrequentPractice)
        assertFalse(state.dropdownExpanded)
    }

    @Test
    fun selectSong_realSong_reseedsMasteryAndNmfpFromThatSong() {
        val form = UnscheduledLogForm()
        form.open(
            listOf(song(id = "s1", masteryLevel = MasteryLevel.NEW_UNFAMILIAR), song(id = "s2", masteryLevel = MasteryLevel.PERFORMANCE_READY, nmfp = true)),
            defaultDurationMinutes = 25,
        )

        form.selectSong("s2")

        val state = form.state.value!!
        assertEquals("s2", state.selectedSongId)
        assertEquals(MasteryLevel.PERFORMANCE_READY, state.mastery)
        assertTrue(state.needsMoreFrequentPractice)
    }

    @Test
    fun setDuration_setRating_setNotes_roundTrip() {
        val form = UnscheduledLogForm()
        form.open(listOf(song()), defaultDurationMinutes = 25)

        form.setDuration(45)
        form.setRating(SessionRating.EASY)
        form.setNotes("Went well")

        val state = form.state.value!!
        assertEquals(45, state.durationMinutes)
        assertEquals(SessionRating.EASY, state.rating)
        assertEquals("Went well", state.notes)
    }

    @Test
    fun dismiss_closesForm() {
        val form = UnscheduledLogForm()
        form.open(listOf(song()), defaultDurationMinutes = 25)

        form.dismiss()

        assertNull(form.state.value)
    }
}
