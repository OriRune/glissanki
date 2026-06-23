package com.glissanki.ui.navigation

/**
 * Navigation route constants and helpers.
 *
 * Top-level destinations correspond to the six bottom-bar tabs.
 * Secondary routes (song add/edit, song detail, session completion, etc.) are declared
 * below with helper functions for route construction and argument keys.
 */
object Destinations {

    // ── Bottom-bar tabs ───────────────────────────────────────────────────────

    const val TODAY = "today"
    const val REPERTOIRE = "repertoire"
    const val SCHEDULING = "scheduling"
    const val STATS = "stats"
    const val TIMER = "timer"
    const val SETTINGS = "settings"

    /**
     * Routes that correspond to bottom-bar tabs.
     * The bottom bar is visible only when the current route is in this set.
     */
    val topLevelRoutes: Set<String> = setOf(TODAY, REPERTOIRE, SCHEDULING, STATS, TIMER, SETTINGS)

    // ── Song detail ───────────────────────────────────────────────────────────

    /** Navigation argument key for the song id on the detail screen. */
    const val SONG_DETAIL_ARG = "songId"

    /** Route template — required path param (detail always has an id). */
    const val SONG_DETAIL_ROUTE = "song_detail/{songId}"

    /** Constructs a concrete navigation URI for [SONG_DETAIL_ROUTE]. */
    fun songDetailRoute(songId: String): String = "song_detail/$songId"

    // ── Developer tools ───────────────────────────────────────────────────────

    const val DEVELOPER_TOOLS = "developer_tools"

    // ── Song add / edit ───────────────────────────────────────────────────────

    /** Navigation argument key for the song id on the add/edit screen. */
    const val SONG_EDIT_ARG = "songId"

    /**
     * Route template registered in the NavHost.
     *
     * The `songId` query parameter is optional (nullable, default null) so the same
     * destination handles both Add (no id) and Edit (id present).
     */
    const val SONG_EDIT_ROUTE = "song_edit?songId={songId}"

    /**
     * Constructs a concrete navigation URI for [SONG_EDIT_ROUTE].
     *
     * - [songId] = null → Add mode (query parameter omitted; NavHost default applies).
     * - [songId] = non-null → Edit mode (`song_edit?songId=<id>`).
     */
    fun songEditRoute(songId: String? = null): String =
        if (songId == null) "song_edit" else "song_edit?songId=$songId"
}
