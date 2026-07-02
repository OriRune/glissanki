package com.glissanki.domain.timer

/**
 * Schedules an AlarmManager-backed backstop for the practice-timer completion
 * notification (M22).
 *
 * [com.glissanki.ui.screens.timer.TimerController] schedules an alarm for the target end
 * instant whenever it enters RUNNING, and cancels it on every legitimate exit from RUNNING
 * (pause, cancel, normal completion). If the alarm still fires, nothing in-process was able
 * to cancel it — almost always because the app process was killed mid-session — and the
 * real implementation posts the completion notification directly, independent of
 * [com.glissanki.ui.screens.timer.TimerController] state.
 *
 * Injected so the controller stays Android-context-free and JVM-testable, mirroring
 * [TimerStatePersistence]. The default no-op is used in unit tests; the real
 * `AlarmManagerTimerCompletionAlarmScheduler` is wired in `AppContainer`.
 */
interface TimerCompletionAlarmScheduler {
    /** Schedules (or reschedules) a completion alarm for [endAtMillis] (epoch ms). */
    fun schedule(endAtMillis: Long)

    /** Cancels any pending completion alarm. Safe to call when none is scheduled. */
    fun cancel()
}

/** No-op implementation used in unit tests and as the controller's default. */
object NoOpTimerCompletionAlarmScheduler : TimerCompletionAlarmScheduler {
    override fun schedule(endAtMillis: Long) = Unit
    override fun cancel() = Unit
}
