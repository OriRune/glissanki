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
        fun fromLevel(level: Int): MasteryLevel =
            entries.first { it.level == level }
    }
}
