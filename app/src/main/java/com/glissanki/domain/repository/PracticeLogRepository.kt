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
    /**
     * @param id Caller-supplied id for the new log, or null to generate one (the default,
     *   matching every caller predating M40 Step 7). A non-null [id] lets a caller pre-generate
     *   the id *before* the log exists (e.g. [com.glissanki.ui.components.CompletionForm.Slot]
     *   generates one at dialog-open time so a recording captured during completion can be
     *   written straight to its final `recordings/<id>.m4a` path with no rename step needed).
     * @param hasRecording Whether an audio recording was captured for this session (M40 Step 7).
     *   See [com.glissanki.domain.model.PracticeLog.hasRecording].
     */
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
        id: String? = null,
        hasRecording: Boolean = false,
    ): String

    suspend fun getAllLogs(): List<PracticeLog>

    /**
     * Most recent [limit] WHOLE-SONG logs for [songId], newest first — excludes section-targeted
     * logs. Added for [com.glissanki.domain.usecase.CompletePracticeSessionUseCase]'s M38
     * tempo-milestone streak check, which needs a "last N" read rather than [getAllLogs]'s full
     * dump.
     */
    suspend fun getRecentLogsForSong(songId: String, limit: Int): List<PracticeLog>

    /** Most recent [limit] logs targeting section [sectionId], newest first (M38). */
    suspend fun getRecentLogsForSection(sectionId: String, limit: Int): List<PracticeLog>
}
