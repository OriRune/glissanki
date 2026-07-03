package com.glissanki.domain.repository

import com.glissanki.domain.model.Settings
import kotlinx.coroutines.flow.Flow

/**
 * Role interface exposing exactly what [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
 * needs (M30, report §6) — sized to that caller, not the full surface of
 * [com.glissanki.data.settings.SettingsRepository].
 */
interface SettingsRepository {
    val settings: Flow<Settings>
}
