package com.glissanki.domain.repository

import com.glissanki.domain.model.Settings
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * Role interface exposing exactly what [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
 * needs (M30, report §6) — sized to that caller, not the full surface of
 * [com.glissanki.data.settings.SettingsRepository].
 */
interface SettingsRepository {
    val settings: Flow<Settings>

    /**
     * Non-null while a same-day "Running short today" budget shrink (M34) is active. The use
     * case compares [RunningShortBudget.date] against its own injected `today()` rather than the
     * repository comparing against a wall-clock date, so the decision stays test-seamed.
     */
    val runningShortBudget: Flow<RunningShortBudget?>
}

/** A same-day override of [Settings.dailyTimeBudgetMinutes], set via "Running short today" (M34). */
data class RunningShortBudget(val date: LocalDate, val minutes: Int)
