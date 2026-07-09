package com.glissanki.domain.usecase

import com.glissanki.data.repository.SectionRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.SongCompletionInput
import com.glissanki.domain.repository.PracticeLogRepository
import com.glissanki.domain.repository.ScheduleRepository
import com.glissanki.domain.repository.SongRepository
import java.time.Instant
import java.time.LocalDate

/**
 * Identifies one entity (song or section) whose 3-consecutive-tempo-hit streak crossed the M38
 * "tempo-milestone nudge" threshold during a single [CompletePracticeSessionUseCase.completeScheduled]
 * call — see [StatsAggregator.tempoMilestoneReached] for the detection logic. Exactly one of
 * [songId]/[sectionId] identifies the target: [sectionId] non-null means the section itself
 * crossed the threshold (the song's own mastery is untouched); [sectionId] null means the
 * whole-song slot crossed it.
 *
 * This is a SUGGESTION signal only — [completeScheduled] never applies the mastery bump itself.
 * The caller (a ViewModel/controller) decides whether/how to surface it and only applies it if
 * the user explicitly taps an action (see [com.glissanki.ui.common.applyTempoMilestoneCrossing]).
 */
data class TempoMilestoneCrossing(
    val songId: String,
    val sectionId: String? = null,
)

/**
 * Encapsulates the shared completion logic for both scheduled and unscheduled practice sessions.
 *
 * Extracted from [com.glissanki.ui.screens.today.TodayViewModel] so that [TimerViewModel] and
 * future callers can delegate without duplicating correctness-sensitive mastery/NMFP/markCompleted
 * behaviour.
 *
 * ## Scheduled completion ([completeScheduled])
 * For each song slot in [task]:
 * 1. Creates a [com.glissanki.domain.model.PracticeLog] via [PracticeLogRepository.createPracticeLog]
 *    (source = PRACTICE_COMPLETION; duration = [com.glissanki.domain.model.ScheduledTaskSong.allocatedMinutes]).
 * 2. Updates NMFP via [SongRepository.updateSong] only when changed (re-fetches song first to
 *    avoid a spurious MANUAL_SONG_DETAIL_CHANGE mastery history entry).
 * 3. Marks the task COMPLETED via [ScheduleRepository.markCompleted].
 *
 * ## Unscheduled logging ([logUnscheduled])
 * Creates a single log for the given song with the provided duration and applies the same
 * mastery + NMFP + achieved-tempo/tempo-milestone-nudge side-effects as [completeScheduled]'s
 * whole-song branch, without touching [scheduleRepository].
 */
class CompletePracticeSessionUseCase(
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val scheduleRepository: ScheduleRepository,
    /** M37c — null in tests/callers that predate sections; a section-targeted slot then falls
     * back to the song's own mastery for `masteryLevelBefore`, mirroring [RecalculateTodayScheduleUseCase]'s
     * nullable [SectionRepository] precedent. */
    private val sectionRepository: SectionRepository? = null,
    /**
     * Injectable clock/date, mirroring [RecalculateTodayScheduleUseCase] — makes midnight
     * rollover deterministic and testable (report §2.1 item 3) instead of hard-coding
     * [Instant.now]/[LocalDate.now] directly in the completion logic.
     */
    private val now: () -> Instant = Instant::now,
    private val today: () -> LocalDate = LocalDate::now,
) {

    /**
     * Completes [task] by writing one [com.glissanki.domain.model.PracticeLog] per song slot
     * and marking the task COMPLETED.
     *
     * Ordering is important to avoid a duplicate mastery-history entry:
     * 1. [PracticeLogRepository.createPracticeLog] writes the log, mastery history, and updates
     *    the song's stored mastery level.
     * 2. Re-fetch the song so its `masteryLevel` is already the new value before [SongRepository.updateSong].
     * 3. [SongRepository.updateSong] with `needsMoreFrequentPractice` changed — only when it differs.
     *
     * @return the songs/sections (if any) whose 3-consecutive-tempo-hit streak just crossed the
     *   M38 tempo-milestone threshold (see [TempoMilestoneCrossing]) — empty when none did. This
     *   is a pure signal for the caller to optionally surface as a suggestion; nothing here
     *   applies the mastery bump itself.
     */
    suspend fun completeScheduled(
        task: ScheduledTask,
        completions: List<SongCompletionInput>,
    ): List<TempoMilestoneCrossing> {
        val now = now()
        val practiceDate = today()
        // Only fetched when at least one slot targets a section (M37c) — the common whole-song
        // case never touches sectionRepository.
        val sectionsBySong: Map<String, List<Section>> =
            if (task.songs.any { it.sectionId != null }) {
                sectionRepository?.getActiveSectionsBySong() ?: emptyMap()
            } else {
                emptyMap()
            }
        val crossings = mutableListOf<TempoMilestoneCrossing>()
        for (slot in task.songs) {
            val song = songRepository.getSong(slot.songId) ?: continue
            val input = completions.firstOrNull {
                it.songId == slot.songId && it.sectionId == slot.sectionId
            } ?: continue
            // A section-targeted slot's "before" mastery is the SECTION's current level, not the
            // song's — falls back to the song's mastery if the section can't be resolved (e.g.
            // retired between scheduling and completion), same as CompletionForm.open's seeding.
            val masteryLevelBefore = slot.sectionId
                ?.let { id -> sectionsBySong[slot.songId]?.firstOrNull { it.id == id }?.masteryLevel }
                ?: song.masteryLevel
            practiceLogRepository.createPracticeLog(
                songId = slot.songId,
                startedAt = now.minusSeconds(slot.allocatedMinutes * 60L),
                completedAt = now,
                practiceDate = practiceDate,
                durationMinutes = slot.allocatedMinutes,
                rating = input.rating,
                notes = input.notes,
                masteryLevelBefore = masteryLevelBefore,
                masteryLevelAfter = input.masteryLevelAfter,
                wasScheduled = true,
                scheduledTaskId = task.id,
                sectionId = slot.sectionId,
                achievedTempoBpm = input.achievedTempoBpm,
                id = input.id,
                hasRecording = input.hasRecording,
            )
            // M38 tempo-milestone nudge: only relevant for slots that just recorded a tempo. The
            // just-created log above is already the newest row, so the "last 4" read below
            // includes this session as the newest of the 4. The 4th (oldest) entry is fetched
            // solely so tempoMilestoneReached can tell "streak just formed" (fires) apart from
            // "streak already existed before this session" (doesn't re-fire) — see its KDoc.
            // Placed before the NMFP block (which has its own early `continue` on a missing song)
            // so a deleted-mid-flight song can't accidentally skip this check.
            if (input.achievedTempoBpm != null) {
                val sectionId = slot.sectionId
                if (sectionId != null) {
                    val section = sectionsBySong[slot.songId]?.firstOrNull { it.id == sectionId }
                    if (section != null) {
                        val recentLogs = practiceLogRepository.getRecentLogsForSection(sectionId, limit = 4)
                        if (StatsAggregator.tempoMilestoneReached(recentLogs, section.targetTempoBpm, input.masteryLevelAfter)) {
                            crossings += TempoMilestoneCrossing(songId = slot.songId, sectionId = sectionId)
                        }
                    }
                } else {
                    val recentLogs = practiceLogRepository.getRecentLogsForSong(slot.songId, limit = 4)
                    if (StatsAggregator.tempoMilestoneReached(recentLogs, song.targetTempoBpm, input.masteryLevelAfter)) {
                        crossings += TempoMilestoneCrossing(songId = slot.songId, sectionId = null)
                    }
                }
            }
            // Update NMFP only when changed; re-fetch so song.masteryLevel == input.masteryLevelAfter.
            if (input.needsMoreFrequentPractice != song.needsMoreFrequentPractice) {
                val fresh = songRepository.getSong(slot.songId) ?: continue
                songRepository.updateSong(
                    fresh.copy(needsMoreFrequentPractice = input.needsMoreFrequentPractice)
                )
            }
        }
        scheduleRepository.markCompleted(task.id)
        // createPracticeLog calls onDataChanged → recalculateTodaySchedule automatically.
        return crossings
    }

    /**
     * Logs an unscheduled practice session for [songId] on [date].
     *
     * [songId] is null for a song-less "log time only" session (§4.3 item 7) — no song to
     * attach the mastery/NMFP/achieved-tempo side-effects to, so those are skipped entirely.
     *
     * [date] may be today or any past day. Applies the same mastery + NMFP side-effects as
     * [completeScheduled]: mastery history is written by [createPracticeLog] when the level
     * changes; NMFP is updated via [SongRepository.updateSong] only when changed.
     *
     * @return the song (if any) whose 3-consecutive-tempo-hit streak just crossed the M38
     *   tempo-milestone threshold (see [TempoMilestoneCrossing]) — empty when it didn't. Mirrors
     *   [completeScheduled]'s whole-song branch exactly; an unscheduled log never targets a
     *   section (there is no section picker in [com.glissanki.ui.components.UnscheduledLogForm]),
     *   so [TempoMilestoneCrossing.sectionId] is always null here. This is a pure signal for the
     *   caller to optionally surface as a suggestion; nothing here applies the mastery bump itself.
     */
    suspend fun logUnscheduled(
        songId: String?,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        date: LocalDate,
        masteryLevelAfter: MasteryLevel,
        needsMoreFrequentPractice: Boolean,
        achievedTempoBpm: Int? = null,
    ): List<TempoMilestoneCrossing> {
        val now = now()
        if (songId == null) {
            practiceLogRepository.createPracticeLog(
                songId = null,
                startedAt = now.minusSeconds(durationMinutes * 60L),
                completedAt = now,
                practiceDate = date,
                durationMinutes = durationMinutes,
                rating = rating,
                notes = notes,
                masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
                masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                wasScheduled = false,
                scheduledTaskId = null,
                achievedTempoBpm = achievedTempoBpm,
            )
            return emptyList()
        }
        val song = songRepository.getSong(songId) ?: return emptyList()
        practiceLogRepository.createPracticeLog(
            songId = songId,
            startedAt = now.minusSeconds(durationMinutes * 60L),
            completedAt = now,
            practiceDate = date,
            durationMinutes = durationMinutes,
            rating = rating,
            notes = notes,
            masteryLevelBefore = song.masteryLevel,
            masteryLevelAfter = masteryLevelAfter,
            wasScheduled = false,
            scheduledTaskId = null,
            achievedTempoBpm = achievedTempoBpm,
        )
        // M38 tempo-milestone nudge — same whole-song check as completeScheduled's sectionId ==
        // null branch (see its comment for why the just-created log is already included as the
        // newest of the "last 4" read below).
        val crossings = mutableListOf<TempoMilestoneCrossing>()
        if (achievedTempoBpm != null) {
            val recentLogs = practiceLogRepository.getRecentLogsForSong(songId, limit = 4)
            if (StatsAggregator.tempoMilestoneReached(recentLogs, song.targetTempoBpm, masteryLevelAfter)) {
                crossings += TempoMilestoneCrossing(songId = songId, sectionId = null)
            }
        }
        // Update NMFP only when changed; re-fetch so song.masteryLevel == masteryLevelAfter.
        if (needsMoreFrequentPractice != song.needsMoreFrequentPractice) {
            val fresh = songRepository.getSong(songId) ?: return crossings
            songRepository.updateSong(
                fresh.copy(needsMoreFrequentPractice = needsMoreFrequentPractice)
            )
        }
        return crossings
    }
}
