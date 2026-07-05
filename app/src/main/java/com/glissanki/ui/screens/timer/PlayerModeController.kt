package com.glissanki.ui.screens.timer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.time.LocalDate

/** Number of no-op suspension points given to [TimerController.stageTask]'s internal async
 * lookup before [PlayerModeController] checks whether it actually resolved a task. See
 * [PlayerModeController.stageAndStart] kdoc for why this exists and why it's safe. */
private const val STAGE_SETTLE_YIELDS = 20

/**
 * App-scoped singleton (M39 step 6a) that drives [TimerController] through a whole day's queue
 * of scheduled tasks — "Start today's practice": stage + start the first task, then auto-advance
 * to the next one every time a session's completion cycle finishes, until the queue is exhausted.
 *
 * Deliberately a separate class, NOT a [TimerController] extension/subclass — [TimerController]
 * is already large and carefully hardened around M22's foreground-service timing; queue-walking
 * logic layered directly on top of it would risk destabilizing that state machine. Instead this
 * controller only ever calls [TimerController]'s existing public API ([TimerController.stageTask],
 * [TimerController.start], [TimerController.phase], [TimerController.task]) — it has no access to
 * (and makes no assumptions about) [TimerController]'s private internals.
 *
 * No UI is wired to this yet (that's M39 step 6b) — this substep is queue capture + auto-advance
 * only.
 *
 * ## Auto-advance mechanism
 * A single long-lived collector (started in [init], for the lifetime of this controller — not
 * re-created per [start] call) watches [TimerController.phase] and remembers the previously seen
 * value. Whenever player mode is active and phase transitions from some non-IDLE phase to IDLE
 * (a [TimerController.resetToIdle] cycle just ran), it inspects what that non-IDLE phase *was*
 * to decide what happened:
 * - previous == [TimerPhase.COMPLETED] → the countdown legitimately reached zero and the
 *   completion dialog was resolved (normally [TimerController.completeScheduled]) — advance to
 *   the next queued task.
 * - previous == PREP/RUNNING/PAUSED → the countdown never reached zero; the only way to reach
 *   IDLE from there is [TimerController.cancel]. A user who explicitly cancels almost certainly
 *   wants to stop, not have the next song auto-start, so player mode ends here instead of
 *   advancing (the safer, less-surprising default — see the milestone brief for this reasoning).
 *   This is not a perfect signal ([TimerController.cancel] called while already COMPLETED, e.g.
 *   via [TimerController.dismissCompletion], looks identical to a real completion — the phase
 *   history alone can't tell them apart, and [TimerController]'s public API exposes nothing
 *   further to disambiguate) but it correctly covers the common real case: backing out of an
 *   in-progress countdown.
 *
 * ## Re-entrancy
 * Calling [start] while [PlayerModeState.isActive] is already true is a **no-op** (not a fresh
 * restart) — [TimerController.stageTask]/[TimerController.start] both no-op unless
 * [TimerController.phase] is IDLE, so a "restart" while a queued session is already mid-flight
 * would silently fail to actually stage/start anything on the [TimerController] side while still
 * overwriting this controller's own queue/index bookkeeping, leaving the two out of sync. Refusing
 * the second [start] call instead keeps them consistent; a caller that really wants to restart
 * should [stop] (and, if a [TimerController] session is actually running, cancel it) first.
 */
class PlayerModeController(
    private val timerController: TimerController,
    /** Coroutine scope for the phase-watching collector and staging work. Defaults to an
     * app-lifetime scope, matching [TimerController.scope]/[MetronomeController]'s own default.
     * Overridable for tests (inject the same `backgroundScope` used for the [TimerController]
     * under test, so both controllers' pending work drains together under `runCurrent()`). */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {

    /**
     * @param isActive whether a player-mode walk is currently in progress.
     * @param queue the ordered task ids captured at [start] — fixed for the lifetime of one walk.
     * @param currentIndex 0-based position of the task currently staged/running in [queue].
     */
    data class PlayerModeState(
        val isActive: Boolean,
        val queue: List<String>,
        val currentIndex: Int,
    )

    private val _state = MutableStateFlow(PlayerModeState(isActive = false, queue = emptyList(), currentIndex = 0))
    val state: StateFlow<PlayerModeState> = _state.asStateFlow()

    /** The date [start] was called with — every [TimerController.stageTask] call for this walk
     * (including auto-advances) reuses it, matching [TimerController.stageTask]'s own contract of
     * taking an explicit caller-supplied date rather than re-reading a live `now()`. Not part of
     * [PlayerModeState] since the locked public state shape doesn't include it and no caller of
     * [state] needs it. */
    private var activeDate: LocalDate? = null

    /** Last [TimerPhase] seen by the collector below — seeded from the current value so the
     * very first collected emission (which StateFlow delivers immediately on subscribe, and which
     * may already be IDLE) is never mistaken for a fresh non-IDLE -> IDLE transition. */
    private var previousPhase: TimerPhase = timerController.phase.value

    init {
        scope.launch {
            timerController.phase.collect { current ->
                val previous = previousPhase
                previousPhase = current
                val snapshot = _state.value
                if (snapshot.isActive && previous != TimerPhase.IDLE && current == TimerPhase.IDLE) {
                    if (previous == TimerPhase.COMPLETED) {
                        advance(snapshot)
                    } else {
                        // Cancelled before the countdown reached zero — end player mode rather
                        // than barreling into the next song. See class kdoc.
                        _state.value = snapshot.copy(isActive = false)
                    }
                }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Captures [taskIds] (already ordered by the caller) as today's player-mode queue and starts
     * the first one. No-op if a walk is already active — see class kdoc "Re-entrancy".
     */
    fun start(taskIds: List<String>, date: LocalDate) {
        if (_state.value.isActive) return
        activeDate = date
        _state.value = PlayerModeState(isActive = true, queue = taskIds, currentIndex = 0)
        stageAndStart(taskIds, index = 0, date = date)
    }

    /**
     * Ends player mode early (e.g. the user backs out of the queue UI). Deliberately does NOT
     * touch [TimerController] — if a session is currently running the caller is responsible for
     * calling [TimerController.cancel] itself; this only stops *this* controller from reacting to
     * whatever [TimerController.phase] does next.
     */
    fun stop() {
        activeDate = null
        _state.value = PlayerModeState(isActive = false, queue = emptyList(), currentIndex = 0)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Internal — staging with skip-invalid-task handling
    // ─────────────────────────────────────────────────────────────────────────

    /** Advances from a just-finished [snapshot] to the next queued task, or ends player mode if
     * the queue is exhausted. Only called from the phase-watching collector on a genuine
     * COMPLETED -> IDLE transition. */
    private fun advance(snapshot: PlayerModeState) {
        val date = activeDate
        val nextIndex = snapshot.currentIndex + 1
        if (date == null || nextIndex >= snapshot.queue.size) {
            _state.value = snapshot.copy(isActive = false)
            return
        }
        stageAndStart(snapshot.queue, index = nextIndex, date = date)
    }

    /**
     * Stages [queue]`[index]` and starts it, skipping forward through the queue if a task id
     * doesn't resolve to a real [com.glissanki.domain.model.ScheduledTask] (e.g. deleted/deferred
     * between queue capture and now) — bounded by [queue]'s length, so a fully-invalid queue ends
     * player mode instead of looping forever.
     *
     * [TimerController.stageTask] resolves the task asynchronously on its own scope (fire-and-
     * forget from the caller's perspective) and [TimerController.start] doesn't itself verify that
     * a task actually got staged — it happily starts a standalone-duration session if
     * [TimerController.task] is still null. [TimerController]'s own kdoc for [TimerController.stageTask]
     * assumes real user think-time between staging and pressing Start, which player mode's
     * back-to-back calls don't have. [STAGE_SETTLE_YIELDS] rounds of [yield] give that async
     * lookup a chance to finish before this checks [TimerController.task] against the id it staged
     * — in tests (and any fake/synchronous repository) a `runCurrent()` drains all of this
     * regardless of the exact count; in production a fast local Room lookup should settle well
     * within it.
     */
    private fun stageAndStart(queue: List<String>, index: Int, date: LocalDate) {
        if (index >= queue.size) {
            _state.update { it.copy(isActive = false) }
            return
        }
        _state.update { it.copy(currentIndex = index) }
        val taskId = queue[index]
        timerController.stageTask(taskId, date)
        scope.launch {
            repeat(STAGE_SETTLE_YIELDS) { yield() }
            if (!_state.value.isActive) return@launch // stop() (or a race) happened meanwhile
            if (timerController.task.value?.id == taskId) {
                timerController.start()
            } else {
                stageAndStart(queue, index + 1, date)
            }
        }
    }
}
