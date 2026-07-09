package com.glissanki.ui.util

/**
 * Shared formatting utilities for display strings.
 *
 * M30 (report §6): this used to duplicate the (unused) spaced `"2 h 15 min"` format while every
 * screen kept its own private compact `"2h 15m"` copy. This is now the one implementation, using
 * the compact format that was already what users actually see everywhere.
 *
 * Examples:
 * - `formatMinutes(25)` → `"25m"`
 * - `formatMinutes(90)` → `"1h 30m"`
 * - `formatMinutes(60)` → `"1h"`
 * - `formatMinutes(0)`  → `"0m"`
 */
fun formatMinutes(total: Int): String {
    if (total == 0) return "0m"
    val h = total / 60
    val m = total % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}
