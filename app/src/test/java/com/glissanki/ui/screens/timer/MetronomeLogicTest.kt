package com.glissanki.ui.screens.timer

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * JVM unit tests for the pure metronome math in `MetronomeLogic.kt` — [clampBpm],
 * [recordTap]/[bpmFromTaps] (tap-tempo), and [nextBeat] (beat-accent cycling).
 *
 * Playback ([MetronomeController]'s [android.media.ToneGenerator] use) is NOT covered here — it
 * cannot be unit-tested without an Android runtime; it's verified manually once wired into the
 * Timer screen.
 */
class MetronomeLogicTest {

    // ─────────────────────────────────────────────────────────────────────────
    // clampBpm
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun clampBpm_belowMinimum_clampsToMin() {
        assertEquals(METRONOME_MIN_BPM, clampBpm(10))
    }

    @Test
    fun clampBpm_atMinimum_unchanged() {
        assertEquals(METRONOME_MIN_BPM, clampBpm(METRONOME_MIN_BPM))
    }

    @Test
    fun clampBpm_midRange_unchanged() {
        assertEquals(120, clampBpm(120))
    }

    @Test
    fun clampBpm_atMaximum_unchanged() {
        assertEquals(METRONOME_MAX_BPM, clampBpm(METRONOME_MAX_BPM))
    }

    @Test
    fun clampBpm_aboveMaximum_clampsToMax() {
        assertEquals(METRONOME_MAX_BPM, clampBpm(400))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tap-tempo: recordTap + bpmFromTaps
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun bpmFromTaps_singleTap_returnsNull() {
        val taps = recordTap(emptyList(), 0L)
        assertNull(bpmFromTaps(taps))
    }

    @Test
    fun bpmFromTaps_twoTaps_producesBpm() {
        var taps = recordTap(emptyList(), 0L)
        taps = recordTap(taps, 500L)
        val bpm = bpmFromTaps(taps)
        assertEquals(120, bpm)
    }

    @Test
    fun bpmFromTaps_evenlySpaced500ms_producesApprox120Bpm() {
        var taps = emptyList<Long>()
        var t = 0L
        repeat(6) {
            taps = recordTap(taps, t)
            t += 500L
        }
        val bpm = bpmFromTaps(taps)
        assertEquals(120, bpm)
    }

    @Test
    fun bpmFromTaps_evenlySpaced300ms_producesApprox200Bpm() {
        // 60_000 / 300 = 200 BPM exactly.
        var taps = emptyList<Long>()
        var t = 0L
        repeat(5) {
            taps = recordTap(taps, t)
            t += 300L
        }
        val bpm = bpmFromTaps(taps)
        assertEquals(200, bpm)
    }

    @Test
    fun recordTap_windowExceeded_keepsOnlyMostRecentEntries() {
        var taps = emptyList<Long>()
        var t = 0L
        repeat(TAP_TEMPO_WINDOW_SIZE + 3) {
            taps = recordTap(taps, t)
            t += 500L
        }
        assertEquals(TAP_TEMPO_WINDOW_SIZE, taps.size)
    }

    @Test
    fun recordTap_staleGap_resetsSequenceInsteadOfCorruptingAverage() {
        // First sequence: two taps 500ms apart (would average to 120 BPM if kept).
        var taps = recordTap(emptyList(), 0L)
        taps = recordTap(taps, 500L)

        // A new tap arrives well past the staleness threshold — should discard the old
        // sequence rather than average against it.
        val staleGapTap = 500L + TAP_TEMPO_STALE_GAP_MS + 1L
        taps = recordTap(taps, staleGapTap)

        // Only the stale-gap tap remains — a single tap, so no BPM yet.
        assertEquals(1, taps.size)
        assertNull(bpmFromTaps(taps))

        // Continuing the new sequence at a clearly different tempo (250ms apart, ~240 BPM)
        // proves the old 500ms-interval sequence was fully discarded, not blended in.
        taps = recordTap(taps, staleGapTap + 250L)
        val bpm = bpmFromTaps(taps)
        assertEquals(240, bpm)
    }

    @Test
    fun recordTap_gapExactlyAtThreshold_stillCountsAsContinuation() {
        var taps = recordTap(emptyList(), 0L)
        taps = recordTap(taps, TAP_TEMPO_STALE_GAP_MS)
        assertEquals(2, taps.size)
        assertTrue(bpmFromTaps(taps) != null)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // nextBeat
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun nextBeat_beatsPerMeasure2_wrapsAfterBeat2() {
        assertEquals(2, nextBeat(1, beatsPerMeasure = 2))
        assertEquals(1, nextBeat(2, beatsPerMeasure = 2))
    }

    @Test
    fun nextBeat_beatsPerMeasure3_wrapsAfterBeat3() {
        assertEquals(2, nextBeat(1, beatsPerMeasure = 3))
        assertEquals(3, nextBeat(2, beatsPerMeasure = 3))
        assertEquals(1, nextBeat(3, beatsPerMeasure = 3))
    }

    @Test
    fun nextBeat_beatsPerMeasure4_wrapsAfterBeat4() {
        assertEquals(2, nextBeat(1, beatsPerMeasure = 4))
        assertEquals(3, nextBeat(2, beatsPerMeasure = 4))
        assertEquals(4, nextBeat(3, beatsPerMeasure = 4))
        assertEquals(1, nextBeat(4, beatsPerMeasure = 4))
    }

    @Test
    fun nextBeat_beatsPerMeasure6_wrapsAfterBeat6() {
        assertEquals(6, nextBeat(5, beatsPerMeasure = 6))
        assertEquals(1, nextBeat(6, beatsPerMeasure = 6))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // resolveDefaultBpm (M38 Step 7)
    // ─────────────────────────────────────────────────────────────────────────

    private val fixedNow = Instant.EPOCH

    private fun testSong(targetTempoBpm: Int? = null) = Song(
        id = "song-1",
        title = "Test Song",
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
        masteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        retiredAt = null,
        targetTempoBpm = targetTempoBpm,
    )

    private fun testSection(targetTempoBpm: Int? = null) = Section(
        id = "section-1",
        songId = "song-1",
        name = "Development",
        masteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        displayOrder = 0,
        isRetired = false,
        createdAt = fixedNow,
        updatedAt = fixedNow,
        targetTempoBpm = targetTempoBpm,
    )

    @Test
    fun resolveDefaultBpm_sectionAndSongBothTarget_sectionWins() {
        val song = testSong(targetTempoBpm = 90)
        val section = testSection(targetTempoBpm = 140)
        assertEquals(140, resolveDefaultBpm(song, section))
    }

    @Test
    fun resolveDefaultBpm_sectionTargetOnly_usesSectionTarget() {
        val song = testSong(targetTempoBpm = null)
        val section = testSection(targetTempoBpm = 140)
        assertEquals(140, resolveDefaultBpm(song, section))
    }

    @Test
    fun resolveDefaultBpm_noSectionSongHasTarget_fallsBackToSongTarget() {
        val song = testSong(targetTempoBpm = 90)
        assertEquals(90, resolveDefaultBpm(song, section = null))
    }

    @Test
    fun resolveDefaultBpm_sectionPresentButNoTarget_fallsBackToSongTarget() {
        val song = testSong(targetTempoBpm = 90)
        val section = testSection(targetTempoBpm = null)
        assertEquals(90, resolveDefaultBpm(song, section))
    }

    @Test
    fun resolveDefaultBpm_neitherSongNorSectionHasTarget_returnsNull() {
        val song = testSong(targetTempoBpm = null)
        val section = testSection(targetTempoBpm = null)
        assertNull(resolveDefaultBpm(song, section))
    }

    @Test
    fun resolveDefaultBpm_noSongNoSection_returnsNull() {
        assertNull(resolveDefaultBpm(song = null, section = null))
    }
}
