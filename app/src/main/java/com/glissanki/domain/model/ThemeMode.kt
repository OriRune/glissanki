package com.glissanki.domain.model

/**
 * User-selectable app theme mode.
 *
 * SYSTEM follows the device's dark/light setting; LIGHT and DARK force
 * the respective appearance regardless of the system setting.
 *
 * Stored in DataStore as the enum name string (e.g. "SYSTEM").
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        /**
         * Parse a DataStore-persisted name, defaulting to [SYSTEM] for any
         * null or unrecognised value. Mirrors the [MasteryLevel.fromLevel] pattern.
         */
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}
