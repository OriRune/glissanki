package com.glissanki.domain.repository

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import java.time.Instant
import java.time.LocalDate

/**
 * Role interface exposing exactly the [PracticeLog] operations [com.glissanki.domain.usecase.
 * CompletePracticeSessionUseCase] and [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
 * need (M30, report §6) — sized to those callers, not the full surface of
 * [com.glissanki.data.repository.PracticeLogRepository].
 */
interface PracticeLogRepository {
    suspend fun createPracticeLog(
        songId: String?,
        startedAt: Instant,
        completedAt: Instant,
        practiceDate: LocalDate,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        masteryLevelBefore: MasteryLevel,
        masteryLevelAfter: MasteryLevel,
        wasScheduled: Boolean,
        scheduledTaskId: String? = null,
        sectionId: String? = null,
        achievedTempoBpm: Int? = null,
    ): String

    suspend fun getAllLogs(): List<PracticeLog>
}
