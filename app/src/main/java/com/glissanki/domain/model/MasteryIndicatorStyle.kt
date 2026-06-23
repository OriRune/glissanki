package com.glissanki.domain.model

/**
 * Controls how mastery-level indicators are rendered across the app
 * (Today rows, Repertoire rows, Song Detail).
 *
 * Selected in Developer Tools so the user can compare styles before committing
 * to one for the final build. Persisted to DataStore; default is [GRADUATED_OPACITY].
 */
enum class MasteryIndicatorStyle(val label: String) {
    GRADUATED_OPACITY("Graduated dot (opacity)"),
    EMOJI_MOON("Emoji — moon phases"),
    EMOJI_PLANT("Emoji — plant growth"),
    EMOJI_HEAT("Emoji — heat ramp"),
    CUSTOM_SHAPES("Custom shapes");

    companion object {
        fun fromName(name: String?): MasteryIndicatorStyle =
            entries.firstOrNull { it.name == name } ?: GRADUATED_OPACITY
    }
}
