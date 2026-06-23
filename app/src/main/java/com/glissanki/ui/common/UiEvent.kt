package com.glissanki.ui.common

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Lightweight one-shot event channel for surfacing user-facing messages via Snackbar.
 *
 * ViewModels hold one instance and expose [events]; screens collect it in a
 * [LaunchedEffect] and forward each message to the root [SnackbarHostState].
 *
 * Usage in a ViewModel:
 * ```
 * private val snackbar = SnackbarEvents()
 * val events: Flow<String> get() = snackbar.events
 *
 * fun doSomething() {
 *     viewModelScope.launch {
 *         try {
 *             repository.doWork()
 *         } catch (e: Exception) {
 *             snackbar.tryEmit("Couldn't complete action")
 *         }
 *     }
 * }
 * ```
 * Usage in a Composable:
 * ```
 * LaunchedEffect(vm) {
 *     vm.events.collect { snackbarHostState.showSnackbar(it) }
 * }
 * ```
 */
class SnackbarEvents {
    private val _channel = Channel<String>(Channel.BUFFERED)

    /** Stream of one-shot snackbar messages. */
    val events: Flow<String> = _channel.receiveAsFlow()

    /** Emits [message] without suspending. Safe to call from any coroutine. */
    fun tryEmit(message: String) {
        _channel.trySend(message)
    }
}
