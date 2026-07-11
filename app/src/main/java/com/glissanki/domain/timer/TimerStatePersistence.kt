package com.glissanki.domain.timer

/**
 * Persistence contract for the practice timer's active state.
 *
 * The implementation is injected into [TimerController] so that the controller
 * remains Android-context-free and JVM-testable. The default no-op is used in
 * unit tests; the real [DataStoreTimerStatePersistence] is wired in [AppContainer].
 *
 * [phaseName] is the [TimerPhase.name] string to avoid a cross-layer type
 * dependency (the interface lives in domain; TimerPhase lives in ui.screens.timer).
 */
interface TimerStatePersistence {
    /**
     * Persists the timer state snapshot. Called on every significant state transition
     * (start → PREP, PREP → RUNNING, pause, resume).
     */
    suspend fun save(snapshot: SavedTimerState)

    /**
     * Returns the last saved snapshot, or null if no snapshot exists (first launch,
     * or after a clean [clear]).
     */
    suspend fun load(): SavedTimerState?

    /**
     * Clears the persisted snapshot. Called when the timer resets to IDLE (cancel /
     * completion / dismissal).
     */
    suspend fun clear()
}

/**
 * Snapshot of timer state for persistence and cross-process restoration.
 *
 * @param phaseName       [TimerPhase.name] — restored via [TimerPhase.valueOf].
 * @param endAtMillis     Absolute epoch-ms at which the countdown reaches zero.
 *                        Valid for RUNNING and PREP states.
 * @param remainingSeconds Countdown value frozen at pause time.
 *                        Valid for PAUSED state; used directly as remaining on restore.
 * @param taskId          Id of the staged [ScheduledTask], or null for standalone mode.
 * @param selectedSongId  Pre-selected song in standalone mode, or null.
 * @param selectedDurationMinutes Duration chosen by the user for standalone mode.
 * @param taskSongIds     Song ids of the staged task's slots (M41 step 8) — a re-resolution key
 *                        for a COMPLETED snapshot whose [taskId] no longer resolves (the daily
 *                        schedule recalculation re-mints task ids on every completion). Empty for
 *                        standalone mode or snapshots saved before M41 step 8.
 * @param mainDurationMinutes Length of the main countdown in minutes (M41 step 8) — for a task
 *                        session this is the sum of its songs' allocated minutes; for standalone
 *                        it equals [selectedDurationMinutes]. Used as the fallback duration when a
 *                        COMPLETED session's task can't be re-resolved and it falls back to the
 *                        unscheduled-log form. 0 for snapshots saved before M41 step 8.
 */
data class SavedTimerState(
    val phaseName: String,
    val endAtMillis: Long,
    val remainingSeconds: Int,
    val taskId: String?,
    val selectedSongId: String?,
    val selectedDurationMinutes: Int,
    val taskSongIds: List<String> = emptyList(),
    val mainDurationMinutes: Int = 0,
)

/** No-op implementation used in unit tests and as the controller's default. */
object NoOpTimerStatePersistence : TimerStatePersistence {
    override suspend fun save(snapshot: SavedTimerState) = Unit
    override suspend fun load(): SavedTimerState? = null
    override suspend fun clear() = Unit
}
