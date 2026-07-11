package com.glissanki.ui.screens.timer

import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure, dependency-free metronome math for [MetronomeController].
 *
 * Extracted the same way [TimerStateHelper]'s `computeRemainingSeconds`/`formatCountdown` are —
 * package-internal top-level functions with no Android/coroutine dependency, so they get full JVM
 * unit test coverage even though the audio playback they feed into cannot be unit-tested.
 */

/**
 * Metronome tempo range. 30 BPM is roughly the slowest tempo a hardware/software metronome
 * typically offers (below this, "largo" practice is better served by the plain practice timer,
 * not a click track); 250 BPM comfortably covers the fastest tempo a solo instrumental line is
 * practiced at (beyond it, a single click per beat becomes audibly indistinguishable from a
 * continuous tone on phone speakers).
 */
internal const val METRONOME_MIN_BPM = 30
internal const val METRONOME_MAX_BPM = 250

/** Clamps [bpm] into the supported metronome range ([METRONOME_MIN_BPM]..[METRONOME_MAX_BPM]). */
internal fun clampBpm(bpm: Int): Int = bpm.coerceIn(METRONOME_MIN_BPM, METRONOME_MAX_BPM)

/**
 * Number of most-recent tap timestamps averaged for tap-tempo. 4 taps smooths out human timing
 * jitter noticeably better than 2 while still converging quickly (a musician tapping a new tempo
 * feels a result within ~2 beats of settling into a steady pulse).
 */
internal const val TAP_TEMPO_WINDOW_SIZE = 4

/**
 * Maximum gap between two consecutive taps before the sequence is treated as a fresh start rather
 * than a continuation. 2 seconds is well below the interval implied by even the slowest supported
 * tempo (60_000 / 30 = 2_000 ms exactly), so any legitimate tap at the slowest metronome speed
 * still counts as a continuation, while a genuine pause (user stopped, thought, then started
 * tapping a new tempo) resets cleanly instead of corrupting the average with a stale first tap.
 */
internal const val TAP_TEMPO_STALE_GAP_MS = 2_000L

/**
 * Appends [tapMillis] to [existingTaps], resetting the history first if the gap since the last
 * tap exceeds [TAP_TEMPO_STALE_GAP_MS], and trims to the most recent [TAP_TEMPO_WINDOW_SIZE]
 * entries. Callers feed the result into [bpmFromTaps].
 */
internal fun recordTap(existingTaps: List<Long>, tapMillis: Long): List<Long> {
    val lastTap = existingTaps.lastOrNull()
    val continuing = lastTap != null && (tapMillis - lastTap) <= TAP_TEMPO_STALE_GAP_MS
    val base = if (continuing) existingTaps else emptyList()
    val updated = base + tapMillis
    return if (updated.size > TAP_TEMPO_WINDOW_SIZE) {
        updated.takeLast(TAP_TEMPO_WINDOW_SIZE)
    } else {
        updated
    }
}

/**
 * Computes a clamped BPM from the average interval between consecutive [taps], or `null` if fewer
 * than 2 taps are available (a single tap carries no interval information yet).
 */
internal fun bpmFromTaps(taps: List<Long>): Int? {
    if (taps.size < 2) return null
    val intervals = taps.zipWithNext { a, b -> b - a }
    val averageIntervalMs = intervals.average()
    if (averageIntervalMs <= 0.0) return null
    val rawBpm = (60_000.0 / averageIntervalMs).roundToInt()
    return clampBpm(rawBpm)
}

/**
 * Advances the 1-indexed beat-in-measure counter, wrapping back to 1 once [current] would exceed
 * [beatsPerMeasure]. Used to cycle the downbeat accent (beat 1) across arbitrary time signatures.
 */
internal fun nextBeat(current: Int, beatsPerMeasure: Int): Int {
    val next = current + 1
    return if (next > beatsPerMeasure) 1 else next
}

/**
 * Resolves the metronome's default BPM when a practice session starts (M38 Step 7).
 *
 * Mirrors the section-wins-over-song precedence [com.glissanki.ui.components.CompletionForm.open]
 * already applies to a section-targeted slot's mastery seed: [section]'s own
 * [Section.targetTempoBpm] is the more specific target and wins if set, falling back to [song]'s
 * [Song.targetTempoBpm], falling back to `null` — which callers must treat as "no target set,
 * leave the metronome's current BPM untouched" rather than resetting it to some arbitrary
 * hardcoded value. A user manually dialing in their own tempo (via the stepper or tap-tempo) for
 * a song/section with no target must never have that choice silently overwritten.
 */
internal fun resolveDefaultBpm(song: Song?, section: Section?): Int? =
    section?.targetTempoBpm ?: song?.targetTempoBpm

// ─────────────────────────────────────────────────────────────────────────
// Click synthesis (M41 step 6)
// ─────────────────────────────────────────────────────────────────────────

/** Sample rate for synthesized click PCM. 44.1 kHz is the standard Android/CD-quality rate and
 * needs no resampling to match [android.media.AudioTrack]'s default output rate. */
internal const val CLICK_SAMPLE_RATE = 44_100

/** Linear attack ramp length in ms — long enough to eliminate the audible "pop" a hard onset
 * (sample 0 jumping straight to full amplitude) would produce, short enough to still read as a
 * crisp, percussive click rather than a swell. */
private const val CLICK_ATTACK_MS = 2

/** Exponential decay time constant in ms — how quickly the click's energy dies away after the
 * attack. 10ms gives a short, dry "tock" rather than a ringing tone. */
private const val CLICK_DECAY_TIME_CONSTANT_MS = 10.0

/** The inharmonic partial's frequency ratio to the fundamental. A real struck-wood block resonates
 * at ratios that are NOT small integer multiples of the fundamental (unlike a plucked/bowed string,
 * whose overtones are near-perfect harmonics) — mixing in this non-integer 2.4x partial is what
 * makes [synthesizeWoodClick]'s output read as "wood block" rather than a pure-tone "beep". */
private const val WOOD_PARTIAL_RATIO = 2.4

/** Weight of the inharmonic partial relative to the fundamental — audible as color without
 * overpowering the fundamental's pitch. */
private const val WOOD_PARTIAL_WEIGHT = 0.5

/**
 * Synthesizes a short, percussive "wood block" click as 16-bit mono PCM: a damped oscillation
 * combining [fundamentalHz] with an inharmonic partial at [WOOD_PARTIAL_RATIO] times the
 * fundamental, shaped by an envelope that ramps linearly up over [CLICK_ATTACK_MS] (killing the
 * onset pop a hard start would cause) then decays exponentially with a
 * [CLICK_DECAY_TIME_CONSTANT_MS] time constant.
 *
 * @param sampleRate PCM sample rate, e.g. [CLICK_SAMPLE_RATE].
 * @param fundamentalHz base pitch of the click.
 * @param durationMs total buffer length in ms. Callers keep this well under a beat period at the
 * fastest supported tempo ([METRONOME_MAX_BPM] = 250 BPM → 240ms/beat) so clicks never overlap.
 * @param amplitude true peak output level as a fraction of [Short.MAX_VALUE] (0.0..1.0) — the
 * fundamental+partial sum is normalized by `1 + `[WOOD_PARTIAL_WEIGHT] before this is applied
 * (review fix), so `amplitude` is an accurate ceiling rather than driving the pre-scale ~1.5x
 * peak (fundamental at 1.0 + the 0.5-weighted partial) past [Short.MAX_VALUE] into the clamp
 * below, which previously clipped (audible distortion) at the accent click's 0.95 amplitude.
 */
internal fun synthesizeWoodClick(
    sampleRate: Int,
    fundamentalHz: Double,
    durationMs: Int,
    amplitude: Double,
): ShortArray {
    val totalSamples = sampleRate * durationMs / 1000
    val attackSamples = (sampleRate * CLICK_ATTACK_MS / 1000).coerceAtLeast(1)
    val decayTauSamples = sampleRate * CLICK_DECAY_TIME_CONSTANT_MS / 1000.0
    val peakSum = 1.0 + WOOD_PARTIAL_WEIGHT
    return ShortArray(totalSamples) { n ->
        val envelope = if (n < attackSamples) {
            n.toDouble() / attackSamples
        } else {
            exp(-(n - attackSamples) / decayTauSamples)
        }
        val fundamental = sin(2.0 * PI * fundamentalHz * n / sampleRate)
        val partial = WOOD_PARTIAL_WEIGHT * sin(2.0 * PI * WOOD_PARTIAL_RATIO * fundamentalHz * n / sampleRate)
        val raw = envelope * (fundamental + partial) / peakSum * amplitude * Short.MAX_VALUE
        raw.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}
