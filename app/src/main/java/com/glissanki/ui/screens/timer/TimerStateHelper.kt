package com.glissanki.ui.screens.timer

/**
 * Computes the remaining seconds for a countdown timer given the target end timestamp and the
 * current wall-clock time.
 *
 * Uses ceiling division so that 1 ms remaining is still displayed as 1 second (standard countdown
 * UX). Returns 0 when the timer has expired.
 *
 * Extracted as a package-internal function so it can be tested in JVM unit tests without an
 * Android runtime — [TimerViewModel] delegates to this for all remaining-time computations.
 */
internal fun computeRemainingSeconds(endAtEpochMillis: Long, nowMillis: Long): Int =
    maxOf(0, ((endAtEpochMillis - nowMillis + 999) / 1000).toInt())

/**
 * Formats an elapsed/remaining seconds value as "m:ss" or "mm:ss", e.g. "5:03" or "25:00".
 *
 * Public so it can be used by the timer foreground service notification builder.
 */
fun formatCountdown(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return "$m:${s.toString().padStart(2, '0')}"
}
