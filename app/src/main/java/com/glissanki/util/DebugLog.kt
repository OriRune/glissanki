package com.glissanki.util

/**
 * Gated debug logger.
 *
 * [enabled] is toggled by [com.glissanki.ui.screens.developer.DeveloperViewModel]
 * (persisted) and initialised from settings on app start.
 * Only call [d] from Android-runtime code — [android.util.Log] is not available
 * on the JVM and would break unit tests.
 */
object DebugLog {
    @Volatile
    var enabled: Boolean = false

    fun d(tag: String, msg: String) {
        if (enabled) android.util.Log.d(tag, msg)
    }
}
