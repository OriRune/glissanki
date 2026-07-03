package com.glissanki.domain.usecase

import com.glissanki.util.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Funnels every schedule-recalculation trigger through a single debounced, [Mutex]-guarded job.
 *
 * Repository writes call [request] (fire-and-forget, non-suspending) instead of invoking
 * [RecalculateTodayScheduleUseCase] directly. A burst of triggers — e.g. completing a multi-song
 * scheduled session, or the several settings writes onboarding performs — collapses into exactly
 * one recalculation instead of one per write.
 *
 * The request channel is [Channel.CONFLATED] (not a [kotlinx.coroutines.flow.SharedFlow]) so a
 * request sent before the collector starts is still buffered rather than dropped, and a burst of
 * requests coalesces to the latest one. A request arriving while a recalculation is already
 * running is not lost: it queues and triggers exactly one follow-up run once the current one
 * finishes and the debounce window elapses again.
 */
class ScheduleRecalculator(
    scope: CoroutineScope,
    private val recalculate: suspend () -> Unit,
    private val debounceMillis: Long = 250,
) {
    private val requests = Channel<String>(Channel.CONFLATED)
    private val mutex = Mutex()

    init {
        scope.launch {
            for (reason in requests) {
                DebugLog.d("Recalc", "trigger=$reason -> debouncing")
                delay(debounceMillis)
                // Coalesce any further requests that piled up during the debounce window.
                while (requests.tryReceive().isSuccess) { /* no-op: collapse the burst */ }
                mutex.withLock {
                    DebugLog.d("Recalc", "running recalculation")
                    recalculate()
                }
            }
        }
    }

    /** Requests a recalculation. [reason] is a short tag for debug logging (e.g. "song", "log"). */
    fun request(reason: String) {
        requests.trySend(reason)
    }
}
