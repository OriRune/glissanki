package com.glissanki.domain.model

enum class MasteryLevel(val level: Int, val label: String) {
    NEW_UNFAMILIAR(1, "New / unfamiliar"),
    LEARNING_SECTIONS(2, "Learning sections"),
    SLOW_WITH_REFERENCE(3, "Can play through slowly with reference"),
    AT_TEMPO_WITH_REFERENCE(4, "Can play through at target tempo with reference"),
    FROM_MEMORY(5, "Can play from memory"),
    PERFORMANCE_READY(6, "Performance-ready / fluent"),
    MAINTENANCE_ONLY(7, "Maintenance only");

    companion object {
        /** Defaults to [NEW_UNFAMILIAR] for an out-of-range [level] (M29, report §3.3) — a
         * corrupt row or hand-edited backup must degrade gracefully, not crash. */
        fun fromLevel(level: Int): MasteryLevel =
            entries.firstOrNull { it.level == level } ?: NEW_UNFAMILIAR
    }
}
