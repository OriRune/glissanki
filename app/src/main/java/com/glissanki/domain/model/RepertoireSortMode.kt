package com.glissanki.domain.model

/**
 * Controls how the active-songs list is organised on the Repertoire screen.
 *
 * The chosen mode is persisted to DataStore so it survives app restarts.
 */
enum class RepertoireSortMode(val label: String) {
    ALPHABETICAL("Alphabetical"),
    BY_MASTERY("By mastery level"),
    BY_COMPOSER("By composer"),
    BY_DIFFICULTY("By difficulty");

    companion object {
        /**
         * Safe parse — returns [ALPHABETICAL] for any unrecognised name so that
         * old DataStore / backup values never crash the app.
         */
        fun fromName(name: String?): RepertoireSortMode =
            entries.firstOrNull { it.name == name } ?: ALPHABETICAL
    }
}
