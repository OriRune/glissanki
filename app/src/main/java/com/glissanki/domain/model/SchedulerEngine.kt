package com.glissanki.domain.model

/**
 * Selects which [com.glissanki.domain.scheduler.PracticeScheduler] implementation is live (M33).
 *
 * Selected in Developer Tools so the user can A/B the new adaptive engine against the original
 * fixed-interval one on their own repertoire. Persisted to DataStore; default is [ADAPTIVE].
 */
enum class SchedulerEngine(val label: String) {
    ADAPTIVE("Adaptive (stability-based)"),
    BASIC("Basic (fixed interval)");

    companion object {
        fun fromName(name: String?): SchedulerEngine =
            entries.firstOrNull { it.name == name } ?: ADAPTIVE
    }
}
