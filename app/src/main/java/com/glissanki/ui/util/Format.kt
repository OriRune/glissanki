package com.glissanki.ui.util

import com.glissanki.domain.model.SessionRating

/**
 * Shared formatting utilities for display strings.
 *
 * These functions were previously duplicated across TodayScreen, SongDetailScreen,
 * and EditLogDialog. Centralising them ensures consistent output and avoids
 * drift between screens.
 */

/**
 * Formats a minute count as a human-readable duration string.
 *
 * Examples:
 * - `formatMinutes(25)` → `"25 min"`
 * - `formatMinutes(90)` → `"1 h 30 min"`
 * - `formatMinutes(60)` → `"1 h"`
 * - `formatMinutes(0)`  → `"0 min"`
 */
fun formatMinutes(minutes: Int): String {
    if (minutes < 60) return "$minutes min"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0) "$h h" else "$h h $m min"
}

/**
 * Returns a short display label for a [SessionRating].
 *
 * Intentionally short (1–2 words) so it fits in log rows and dialogs.
 */
fun SessionRating.label(): String = when (this) {
    SessionRating.HARD   -> "Hard"
    SessionRating.NORMAL -> "Normal"
    SessionRating.EASY   -> "Easy"
}
