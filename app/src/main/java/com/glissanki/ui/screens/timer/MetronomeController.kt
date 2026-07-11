package com.glissanki.ui.screens.timer

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
 * Click duration in ms, fed into [synthesizeWoodClick]. Short enough to never overlap the next
 * beat even at the fastest supported tempo ([METRONOME_MAX_BPM] = 250 BPM → 240 ms per beat), long
 * enough for the decay tail to be clearly audible.
 */
private const val CLICK_DURATION_MS = 45

/** Normal (non-downbeat) click voicing — lower-pitched, slightly quieter than the accent. */
private const val NORMAL_CLICK_HZ = 1050.0
private const val NORMAL_CLICK_AMPLITUDE = 0.7

/** Accent (beat 1) click voicing — higher-pitched AND louder than the normal click, so the
 * downbeat is unmistakably distinguishable from the rest of the measure. */
private const val ACCENT_CLICK_HZ = 1550.0
private const val ACCENT_CLICK_AMPLITUDE = 0.95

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
 * BPM clamping, tap-tempo averaging, beat-accent cycling, and click synthesis live in
 * `MetronomeLogic.kt` as dependency-free top-level functions (mirroring [TimerStateHelper]) so they
 * get real JVM unit test coverage. Playback itself — [AudioTrack] — cannot be unit-tested (no
 * Android runtime in JVM tests); it's exercised only by [start]/[stop] here and verified manually
 * once wired into the Timer screen.
 *
 * ## Playback mechanism: synthesized PCM via static-mode [AudioTrack], not ToneGenerator
 * [android.media.ToneGenerator]'s DTMF/supervisory tones are audibly a generic phone "beep," not a
 * metronome click, and its tone catalog offers no control over timbre. Instead, [synthesizeWoodClick]
 * generates a short damped-oscillation "wood block" click as 16-bit PCM entirely in code (no
 * bundled audio asset, so no [android.content.Context] dependency either — unlike
 * [android.media.SoundPool], which needs a `Context` to open an asset file descriptor). The two
 * buffers ([normalClickPcm]/[accentClickPcm]) are written once into `MODE_STATIC` [AudioTrack]s and
 * replayed via `stop()`/`reloadStaticData()`/`play()` on every beat — cheaper than rebuilding a
 * track per click, and the standard idiom for repeatedly retriggering a short static-mode buffer.
 * The accent click is both higher-pitched and louder than the normal click so beat 1 is
 * unmistakable.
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
    private var normalTrack: AudioTrack? = null
    private var accentTrack: AudioTrack? = null

    /** Precomputed PCM click buffers — synthesized once (lazily, on first [start]) and reused for
     * the life of the process rather than resynthesized on every beat. */
    private val normalClickPcm: ShortArray by lazy {
        synthesizeWoodClick(CLICK_SAMPLE_RATE, NORMAL_CLICK_HZ, CLICK_DURATION_MS, NORMAL_CLICK_AMPLITUDE)
    }
    private val accentClickPcm: ShortArray by lazy {
        synthesizeWoodClick(CLICK_SAMPLE_RATE, ACCENT_CLICK_HZ, CLICK_DURATION_MS, ACCENT_CLICK_AMPLITUDE)
    }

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

    /**
     * Starts the tick loop + click playback from beat 1. No-op if already playing.
     *
     * The whole body — including the double-start guard and [AudioTrack] construction — runs
     * inside `scope.launch` so every call, regardless of caller thread, mutates the tracks and
     * [_state] on [scope]'s own dispatcher ([Dispatchers.Main.immediate] by default). A caller
     * already on that dispatcher (the Timer-screen UI toggles) still executes synchronously —
     * `Main.immediate` runs a launched coroutine inline when already on Main — so behavior there
     * is unchanged; a caller on another dispatcher (review fix: [stop] called from
     * `GlissankiApplication`'s `applicationScope`, Dispatchers.Default) is now safely confined
     * instead of racing [playClick]'s own stop()/reloadStaticData()/play() sequence.
     */
    fun start() {
        scope.launch {
            if (_state.value.isPlaying) return@launch
            normalTrack = buildClickTrack(normalClickPcm)
            accentTrack = buildClickTrack(accentClickPcm)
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
    }

    /**
     * Stops the tick loop, releases both [AudioTrack]s, and resets [MetronomeState.currentBeat]
     * back to 1 (so the next [start] always begins on the downbeat). No-op if already stopped.
     *
     * Body runs inside `scope.launch` — see [start]'s kdoc for why (thread-confinement review
     * fix): this is a fire-and-forget call, callers don't await it, but the [AudioTrack.release]
     * calls must land on [scope]'s dispatcher rather than whatever thread the caller is on.
     */
    fun stop() {
        scope.launch {
            if (!_state.value.isPlaying) return@launch
            tickJob?.cancel()
            tickJob = null
            normalTrack?.release()
            normalTrack = null
            accentTrack?.release()
            accentTrack = null
            _state.update { it.copy(isPlaying = false, currentBeat = 1) }
        }
    }

    /** Builds a `MODE_STATIC` [AudioTrack] preloaded with [pcm], ready to be retriggered by
     * [playClick] on every beat. */
    private fun buildClickTrack(pcm: ShortArray): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(CLICK_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        return track
    }

    /**
     * Retriggers the accented or normal click track from the start of its buffer. Wrapped in
     * [runCatching] to guard against [IllegalStateException] from a `stop()`/`release()` race
     * (e.g. [stop] running concurrently with a tick already in flight).
     */
    private fun playClick(accented: Boolean) {
        val track = if (accented) accentTrack else normalTrack
        runCatching {
            track?.stop()
            track?.reloadStaticData()
            track?.play()
        }
    }
}
