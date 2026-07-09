package com.glissanki.domain.repository

import com.glissanki.domain.model.SongSchedulingState

/**
 * Role interface (M33, mirrors the M30 pattern in [PracticeLogRepository]) exposing exactly what
 * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] needs to assemble a
 * [com.glissanki.domain.scheduler.SchedulerInput] for [com.glissanki.domain.scheduler.AdaptivePracticeScheduler].
 */
interface SongSchedulingStateRepository {
    /** Every song's current scheduling state, keyed by songId. */
    suspend fun getAll(): Map<String, SongSchedulingState>
}
