package com.glissanki.ui.common

import androidx.annotation.StringRes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Lightweight one-shot event channel for surfacing user-facing messages via Snackbar.
 *
 * ViewModels hold one instance and expose [events]; screens collect it in a
 * [LaunchedEffect], resolve the string resource, and forward it to the root [SnackbarHostState].
 * Carries a [StringRes] id rather than a resolved [String] since [ViewModel]s have no [Context]
 * to call `getString` with.
 *
 * Usage in a ViewModel:
 * ```
 * private val snackbar = SnackbarEvents()
 * val events: Flow<Int> get() = snackbar.events
 *
 * fun doSomething() {
 *     viewModelScope.launch {
 *         try {
 *             repository.doWork()
 *         } catch (e: Exception) {
 *             snackbar.tryEmit(R.string.err_action_failed)
 *         }
 *     }
 * }
 * ```
 * Usage in a Composable:
 * ```
 * LaunchedEffect(vm) {
 *     vm.events.collect { snackbarHostState.showSnackbar(context.getString(it)) }
 * }
 * ```
 */
class SnackbarEvents {
    private val _channel = Channel<Int>(Channel.BUFFERED)

    /** Stream of one-shot snackbar message resource ids. */
    val events: Flow<Int> = _channel.receiveAsFlow()

    /** Emits [messageResId] without suspending. Safe to call from any coroutine. */
    fun tryEmit(@StringRes messageResId: Int) {
        _channel.trySend(messageResId)
    }
}

/** One-shot Snackbar with an actionable button (e.g. "Undo"). See [ActionableSnackbarEvents]. */
data class ActionSnackbar(
    @StringRes val messageResId: Int,
    @StringRes val actionResId: Int,
    /**
     * Format args substituted into [messageResId] (M38 tempo-milestone nudge — e.g. a song/section
     * title dropped into "...for %1$s..."). Empty for events with a fully static message (e.g. the
     * M34 "running short today" snackbar). Resolve via
     * `context.getString(event.messageResId, *event.messageArgs.toTypedArray())`.
     */
    val messageArgs: List<Any> = emptyList(),
    /**
     * Opaque id tying this specific event to the entity its undo action should act on (M41 review
     * fix — e.g. the deferred task id for [com.glissanki.ui.screens.today.TodayViewModel.deferSession]'s
     * undo snackbar). Defaulted to null so existing emitters that don't need per-event undo
     * targeting are unaffected. Collectors that do should pass it through to their VM's undo
     * function instead of relying on a single shared "last acted-on id" var, which breaks when two
     * of the same event type are emitted before either is acted on.
     */
    val payload: String? = null,
)

/**
 * Like [SnackbarEvents], but for messages that offer an undo-style action button (M34,
 * "Running short today"). Kept as a separate channel rather than overloading [SnackbarEvents]
 * since every existing [SnackbarEvents] consumer expects a plain `Int` and ignores
 * [androidx.compose.material3.SnackbarResult].
 *
 * Usage in a Composable:
 * ```
 * LaunchedEffect(vm) {
 *     vm.actionEvents.collect { event ->
 *         val result = snackbarHostState.showSnackbar(
 *             message = context.getString(event.messageResId),
 *             actionLabel = context.getString(event.actionResId),
 *             duration = SnackbarDuration.Long,
 *         )
 *         if (result == SnackbarResult.ActionPerformed) vm.onSnackbarActionPerformed()
 *     }
 * }
 * ```
 */
class ActionableSnackbarEvents {
    private val _channel = Channel<ActionSnackbar>(Channel.BUFFERED)

    /** Stream of one-shot actionable snackbar events. */
    val events: Flow<ActionSnackbar> = _channel.receiveAsFlow()

    /** Emits [event] without suspending. Safe to call from any coroutine. */
    fun tryEmit(event: ActionSnackbar) {
        _channel.trySend(event)
    }
}
