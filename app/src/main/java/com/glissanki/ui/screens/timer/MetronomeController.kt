package com.glissanki.ui.screens.timer

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Default tempo/time-signature a fresh [MetronomeController] starts with. */
private const val DEFAULT_BPM = 100
private const val DEFAULT_BEATS_PER_MEASURE = 4

/** Defensive bound on [MetronomeController.setBeatsPerMeasure] — no real time signature needs
 * more beats per measure than this; guards [nextBeat] against a runaway/garbage input. */
private const val MAX_BEATS_PER_MEASURE = 12

/**
 * Click duration in ms. Short enough to never overlap the next beat even at the fastest supported
 * tempo ([METRONOME_MAX_BPM] = 250 BPM → 240 ms per beat), long enough to be clearly audible.
 */
private const val CLICK_DURATION_MS = 50

/**
 * Snapshot of metronome state for UI consumption.
 *
 * @param bpm current tempo, always within [METRONOME_MIN_BPM]..[METRONOME_MAX_BPM].
 * @param beatsPerMeasure time-signature numerator (beat count only — the denominator only matters
 * for note-value display, which this milestone doesn't need).
 * @param isPlaying whether the tick loop is currently running.
 * @param currentBeat 1-indexed beat within the measure, for UI highlighting; resets to 1 on
 * [MetronomeController.stop] and wraps back to 1 after [beatsPerMeasure].
 */
data class MetronomeState(
    val bpm: Int = DEFAULT_BPM,
    val beatsPerMeasure: Int = DEFAULT_BEATS_PER_MEASURE,
    val isPlaying: Boolean = false,
    val currentBeat: Int = 1,
)

/**
 * Timer-screen-only metronome: owns tempo/time-signature state, tap-tempo, and click playback.
 *
 * Sibling to [TimerController] rather than folded into it (that class is already ~500 lines and
 * carefully hardened around foreground-service timing per M22) — a separate class avoids
 * destabilizing that one. Scope is intentionally narrower than [TimerController]'s: this is active
 * strictly while a practice session's Timer screen is on-screen with the metronome toggled on. It
 * has no persistence and no independent foreground-service lifetime of its own — it simply needs
 * to keep running while the app process is alive, riding on [com.glissanki.service.PracticeTimerService]'s
 * existing screen-off-surviving lifetime once wired into the Timer screen (a later step). If the
 * app process dies, the metronome silently stops with everything else and the user re-enables it
 * on return, same as any other transient Timer-screen UI toggle — no snapshot/restore needed.
 *
 * ## Pure logic vs. playback
 * BPM clamping, tap-tempo averaging, and beat-accent cycling live in `MetronomeLogic.kt` as
 * dependency-free top-level functions (mirroring [TimerStateHelper]) so they get real JVM unit
 * test coverage. Playback itself — [ToneGenerator] — cannot be unit-tested (no Android runtime in
 * JVM tests); it's exercised only by [start]/[stop] here and verified manually once wired into the
 * Timer screen.
 *
 * ## Playback mechanism: [ToneGenerator], not SoundPool
 * [ToneGenerator] is the standard Android API purpose-built for exactly this — short beep/tone
 * playback with no bundled audio asset and no [android.content.Context] dependency at all (unlike
 * [android.media.SoundPool], which needs a `Context` to open an asset file descriptor and would
 * additionally require hand-writing raw PCM click data since this project has no audio asset to
 * load). `TONE_PROP_BEEP2` accents beat 1 (a two-tone, more prominent pattern) and `TONE_PROP_BEEP`
 * plays every other beat (a single plainer tone) — this is standard Android's own vocabulary for
 * "differentiated UI beep, primary vs. secondary," which maps directly onto "downbeat vs. other
 * beats" without needing to synthesize custom frequencies.
 *
 * ## Tick loop
 * Uses a `CoroutineScope` + `delay()` loop, matching [TimerController]'s own ticker idiom (NOT a
 * `Handler`/`Timer`), recomputing the inter-beat delay as `60_000L / bpm` on every iteration so a
 * live BPM change (including a mid-playback tap-tempo update) takes effect from the very next beat
 * rather than only after a restart.
 */
class MetronomeController(
    /** Coroutine scope for the tick loop. Defaults to an app-lifetime scope, matching
     * [TimerController.scope]'s own default. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {

    private val _state = MutableStateFlow(MetronomeState())
    val state: StateFlow<MetronomeState> = _state.asStateFlow()

    private var tickJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    /** Rolling tap-tempo history (epoch millis). Not part of [state] — it's write-only input, not
     * something the UI displays. */
    private var tapTimestamps: List<Long> = emptyList()

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — configuration
    // ─────────────────────────────────────────────────────────────────────────

    /** Sets the tempo, clamped to [METRONOME_MIN_BPM]..[METRONOME_MAX_BPM]. */
    fun setBpm(bpm: Int) {
        _state.update { it.copy(bpm = clampBpm(bpm)) }
    }

    /** Sets the time-signature beat count, clamped to 1..[MAX_BEATS_PER_MEASURE]. Re-clamps
     * [MetronomeState.currentBeat] down if it would now exceed the new count. */
    fun setBeatsPerMeasure(count: Int) {
        val clamped = count.coerceIn(1, MAX_BEATS_PER_MEASURE)
        _state.update {
            it.copy(
                beatsPerMeasure = clamped,
                currentBeat = if (it.currentBeat > clamped) 1 else it.currentBeat,
            )
        }
    }

    /**
     * Records a tap-tempo timestamp (now) and updates [MetronomeState.bpm] once at least 2 taps
     * are available. A gap of more than [TAP_TEMPO_STALE_GAP_MS] since the previous tap starts a
     * fresh sequence instead of averaging against a stale first tap.
     */
    fun tap() {
        tapTimestamps = recordTap(tapTimestamps, System.currentTimeMillis())
        val bpm = bpmFromTaps(tapTimestamps) ?: return
        _state.update { it.copy(bpm = bpm) }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API — playback
    // ─────────────────────────────────────────────────────────────────────────

    /** Starts the tick loop + click playback from beat 1. No-op if already playing. */
    fun start() {
        if (_state.value.isPlaying) return
        toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME)
        _state.update { it.copy(isPlaying = true, currentBeat = 1) }
        tickJob = scope.launch {
            while (isActive) {
                val snapshot = _state.value
                playClick(accented = snapshot.currentBeat == 1)
                delay(60_000L / snapshot.bpm)
                _state.update { it.copy(currentBeat = nextBeat(it.currentBeat, it.beatsPerMeasure)) }
            }
        }
    }

    /** Stops the tick loop, releases the [ToneGenerator], and resets [MetronomeState.currentBeat]
     * back to 1 (so the next [start] always begins on the downbeat). No-op if already stopped. */
    fun stop() {
        if (!_state.value.isPlaying) return
        tickJob?.cancel()
        tickJob = null
        toneGenerator?.release()
        toneGenerator = null
        _state.update { it.copy(isPlaying = false, currentBeat = 1) }
    }

    private fun playClick(accented: Boolean) {
        val tone = if (accented) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
        toneGenerator?.startTone(tone, CLICK_DURATION_MS)
    }
}
