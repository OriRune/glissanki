package com.glissanki.domain.repository

import com.glissanki.domain.model.ScheduledTask
import java.time.LocalDate

/**
 * Role interface exposing exactly the [ScheduledTask] operations [com.glissanki.domain.usecase.
 * CompletePracticeSessionUseCase] and [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
 * need (M30, report §6) — sized to those callers, not the full surface of
 * [com.glissanki.data.repository.ScheduleRepository].
 */
interface ScheduleRepository {
    suspend fun markCompleted(taskId: String)
    suspend fun getAllTasks(): List<ScheduledTask>
    suspend fun replaceScheduledForDate(date: LocalDate, tasks: List<ScheduledTask>)
}
