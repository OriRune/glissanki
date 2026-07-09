package com.glissanki.domain.scheduler

import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongSchedulingState
import java.time.LocalDate

/**
 * Immutable snapshot of everything the scheduler needs.
 *
 * Assembled by a use case from the four repositories and passed in. The scheduler never
 * touches repositories or Flows directly — this keeps it pure and JVM-unit-testable without
 * any Android dependencies.
 *
 * Invariants the caller must honour:
 * - [activeSongs] contains only [com.glissanki.domain.model.SongStatus.ACTIVE] songs.
 * - [practiceLogs] and [existingTasks] may reference songs not present in [activeSongs]
 *   (e.g. retired songs); the scheduler joins by songId defensively.
 *
 * [schedulingStates] (M33) is keyed by songId; only consulted by
 * [com.glissanki.domain.scheduler.AdaptivePracticeScheduler]. Defaults to empty so existing
 * [BasicPracticeScheduler] callers/tests are unaffected.
 *
 * [performanceDates] (M36a) is keyed by songId — each song's nearest upcoming dated-setlist
 * performance date, per [com.glissanki.domain.scheduler.PerformanceRamp.nearestUpcomingBySong].
 * Consulted by both engines; defaults to empty so existing callers/tests are unaffected.
 *
 * [sectionsBySong] (M37b) is keyed by songId — each song's active (non-retired) sections, per
 * [com.glissanki.data.repository.SectionRepository.getActiveSectionsBySong]. Consulted by both
 * engines via [SectionTargeting]; defaults to empty so existing callers/tests are unaffected and
 * a song with no sections behaves byte-for-byte as before M37b.
 */
data class SchedulerInput(
    val activeSongs: List<Song>,
    val practiceLogs: List<PracticeLog>,
    val existingTasks: List<ScheduledTask>,
    val settings: Settings,
    val today: LocalDate,
    val schedulingStates: Map<String, SongSchedulingState> = emptyMap(),
    val performanceDates: Map<String, LocalDate> = emptyMap(),
    val sectionsBySong: Map<String, List<Section>> = emptyMap(),
)

/**
 * One song's time allocation inside a (possibly grouped) session draft.
 *
 * [sectionId] (M37b) is non-null when this allocation names one of the song's sections rather
 * than the whole piece — see [SectionTargeting.selectSectionAllocations]. A section-split slot
 * yields multiple [SessionSongAllocation]s sharing the same [songId], one per named section.
 */
data class SessionSongAllocation(
    val songId: String,
    val allocatedMinutes: Int,
    val displayOrder: Int,
    val sectionId: String? = null,
)

/**
 * A proposed practice session for a given date. Not yet persisted — the caller converts accepted
 * drafts into [com.glissanki.domain.model.ScheduledTask] aggregates via ScheduleRepository.
 *
 * A grouped draft with two songs still consumes exactly **one** session slot against
 * [Settings.maxSessionsPerDay] (a secondary cap; the primary cap is [Settings.dailyTimeBudgetMinutes], M34).
 *
 * @param reason Human-readable explanation for Developer Mode (e.g. "due: priority 1.84").
 *               Nullable and not load-bearing; callers must not branch on this value.
 */
data class ScheduledSessionDraft(
    val date: LocalDate,
    val songs: List<SessionSongAllocation>,
    val durationMinutes: Int,
    val isOptionalReview: Boolean,
    val isGrouped: Boolean,
    val reason: String? = null,
)

/** One day in a forward forecast horizon. */
data class ForecastDay(
    val date: LocalDate,
    val sessions: List<ScheduledSessionDraft>,
    /**
     * True when [date] falls on one of the user's configured practice weekdays.
     * This flag reflects the weekday setting only and is independent of [isVacationDay].
     * A vacation day that would normally be a practice weekday has isPracticeDay=true,
     * isVacationDay=true, and an empty [sessions] list.
     */
    val isPracticeDay: Boolean,
    val isVacationDay: Boolean,
)

/**
 * The fully decomposed priority computation for one song on one date.
 *
 * Every intermediate modifier is surfaced so Developer Mode can render the full breakdown.
 * Sort order is descending by [score]; ties broken by [targetInterval] ascending then
 * [songId] ascending, making output deterministic and reproducible in the forecast simulation.
 */
data class SongPriorityScore(
    val songId: String,
    val score: Double,
    val daysSincePractice: Int,
    val targetInterval: Int,
    val baseUrgency: Double,
    val difficultyModifier: Double,
    val needsMorePracticeModifier: Double,
    val ratingModifier: Double,
    val missedModifier: Double,
    /** Deterministic ±12% interval fuzz (M32) — see [com.glissanki.domain.scheduler.BasicPracticeScheduler]. */
    val fuzzModifier: Double,
    /**
     * The effective interval-days denominator this score's [baseUrgency] was divided by (M33).
     * [BasicPracticeScheduler] reports its fixed per-mastery-level [targetInterval] here (i.e.
     * this equals [targetInterval] for that engine); [AdaptivePracticeScheduler] reports the
     * song's real, performance-adapted [SongSchedulingState.stabilityDays].
     */
    val stabilityDays: Double,
    val missedDueCount: Int,
    /**
     * The rating this score was computed from (M30, report §6 — added so grouping eligibility
     * can check the rating directly instead of proxying through [ratingModifier]'s numeric value).
     */
    val rating: SessionRating,
    /** True when [score] >= 1.0 (eligible as a real "due" session, not optional review). */
    val isDue: Boolean,
    /**
     * The performance-date ramp multiplier (M36a — [com.glissanki.domain.scheduler.PerformanceRamp])
     * this score's [stabilityDays] was divided by before computing [baseUrgency]. 1.0 when the
     * song belongs to no dated setlist, or its nearest date is outside the ramp window.
     */
    val performanceRampMultiplier: Double = 1.0,
)

/**
 * The scheduling engine interface.
 *
 * The implementation ([com.glissanki.domain.scheduler.BasicPracticeScheduler]) is the "first
 * replaceable scheduling engine" per the roadmap — the interface boundary allows a more
 * sophisticated algorithm to be swapped in without touching callers.
 *
 * All methods are [suspend] so a future implementation may perform I/O without breaking
 * the contract; the current implementation is purely synchronous.
 */
interface PracticeScheduler {

    /**
     * Returns the session drafts to schedule for [SchedulerInput.today].
     *
     * Due songs (score >= 1.0) are selected first, packed greedily into
     * [Settings.dailyTimeBudgetMinutes] (M34; [Settings.maxSessionsPerDay] remains a secondary
     * cap). Remaining capacity is filled with optional-review drafts from not-yet-due songs.
     * Returns an empty list for non-practice days and vacation days.
     */
    suspend fun generateTodaySchedule(input: SchedulerInput): List<ScheduledSessionDraft>

    /**
     * Projects a [days]-day forecast starting from [startDate].
     *
     * The simulation seeds each song's last-practice date from real logs, then advances it
     * each time the song is scheduled — reproducing the spaced-repetition cadence without
     * any real future logs. [missedDueCount] and session ratings are frozen at their real
     * values for the whole horizon (the forecast assumes the user follows the plan).
     *
     * When [startDate] == [SchedulerInput.today], day-0 output equals [generateTodaySchedule].
     */
    suspend fun generateForecast(
        input: SchedulerInput,
        startDate: LocalDate,
        days: Int = 28,
    ): List<ForecastDay>

    /**
     * Computes and returns a priority score for every active song in [input] as of [date].
     *
     * Results are sorted descending by [SongPriorityScore.score]; ties broken by
     * ([targetInterval] asc, [songId] asc) for a deterministic, reproducible total order.
     */
    suspend fun calculatePriorityScores(
        input: SchedulerInput,
        date: LocalDate,
    ): List<SongPriorityScore>
}
