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
 * mastery + NMFP side-effects, without touching [scheduleRepository].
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
     */
    suspend fun completeScheduled(task: ScheduledTask, completions: List<SongCompletionInput>) {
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
            )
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
    }

    /**
     * Logs an unscheduled practice session for [songId] on [date].
     *
     * [songId] is null for a song-less "log time only" session (§4.3 item 7) — no song to
     * attach the mastery/NMFP side-effects to, so those are skipped entirely.
     *
     * [date] may be today or any past day. Applies the same mastery + NMFP side-effects as
     * [completeScheduled]: mastery history is written by [createPracticeLog] when the level
     * changes; NMFP is updated via [SongRepository.updateSong] only when changed.
     */
    suspend fun logUnscheduled(
        songId: String?,
        durationMinutes: Int,
        rating: SessionRating,
        notes: String,
        date: LocalDate,
        masteryLevelAfter: MasteryLevel,
        needsMoreFrequentPractice: Boolean,
    ) {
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
            )
            return
        }
        val song = songRepository.getSong(songId) ?: return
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
        )
        // Update NMFP only when changed; re-fetch so song.masteryLevel == masteryLevelAfter.
        if (needsMoreFrequentPractice != song.needsMoreFrequentPractice) {
            val fresh = songRepository.getSong(songId) ?: return
            songRepository.updateSong(
                fresh.copy(needsMoreFrequentPractice = needsMoreFrequentPractice)
            )
        }
    }
}
