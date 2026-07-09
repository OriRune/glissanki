package com.glissanki.domain.scheduler

import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongSchedulingState
import com.glissanki.domain.usecase.isVacationDay
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * FSRS-lite adaptive scheduling engine (M33 — algorithm report Phase 3).
 *
 * Structurally mirrors [BasicPracticeScheduler] (same M32 quality-of-life mechanisms: interval
 * fuzz, post-vacation ramp-back, score-proportional grouped splits, forecast rating/missed decay,
 * the 14-day active-maintenance ceiling) but replaces the fixed per-mastery-level target interval
 * with each song's real, performance-adapted [com.glissanki.domain.model.SongSchedulingState.stabilityDays]
 * as the urgency denominator — an interval that grows on well-rated sessions and shrinks on HARD
 * ratings, instead of only ever depending on the user-set mastery level. Mastery level remains the
 * user's anchor: it seeds a song's initial stability and caps NORMAL-rating growth (see
 * [StabilityUpdate]), but the level itself is never auto-changed by this engine.
 *
 * Kept as a fully independent implementation of [PracticeScheduler] (deliberate duplication, not
 * shared-base inheritance) — the interface exists specifically so Developer Mode can A/B this
 * engine against [BasicPracticeScheduler] on the same repertoire; independent implementations are
 * easier to reason about and evolve separately than two engines coupled through a shared base.
 *
 * **Due-ness vs. ordering (report §2.2, M33 task 4):** unlike [BasicPracticeScheduler] (where
 * `isDue` is gated by the fully-modified [SongPriorityScore.score]), this engine separates the
 * two: [SongPriorityScore.isDue] depends only on raw `daysSinceLastPractice / stabilityDays` plus
 * the never-practiced and 14-day-ceiling forced-due flags — never on difficulty/rating/missed/fuzz.
 * The full multiplicative [SongPriorityScore.score] is used purely for ordering/grouping-threshold
 * once a song is already due. This retires the "due-ness conflates priority" class of bug (§1.1)
 * for this engine permanently, since a song's due/not-due boundary can no longer shift based on a
 * transient rating or missed-session modifier.
 *
 * **Performance-date ramp (M36a):** a song belonging to a dated setlist has [StabilityUpdate]'s
 * denominator further divided by [PerformanceRamp.multiplier] as the date nears, so it comes due
 * more often (feeding [baseUrgency]/[isDue] directly, not just the ordering [score]) in the run-up
 * to the performance, then relaxes back to its raw stability-driven cadence afterward.
 */
class AdaptivePracticeScheduler(
    /** Test-only seam (mirrors [BasicPracticeScheduler]) to disable/replace the interval fuzz. */
    private val fuzzModifierOverride: ((songId: String, date: LocalDate) -> Double)? = null,
) : PracticeScheduler {

    companion object {
        private const val DIFFICULTY_MODIFIER_STEP = 0.10
        private const val DIFFICULTY_PIVOT = 3
        private const val NEEDS_FREQUENT_PRACTICE_MODIFIER = 1.35
        private const val HARD_RATING_MODIFIER = 1.25
        private const val NORMAL_RATING_MODIFIER = 1.0
        private const val EASY_RATING_MODIFIER = 0.85
        private const val MISSED_PENALTY_STEP = 0.15
        private const val MISSED_PENALTY_CAP = 1.60
        private const val DUE_THRESHOLD = 1.0

        private const val FUZZ_RANGE = 0.12
        private const val FUZZ_BUCKETS = 25

        private const val RAMP_BACK_WINDOW_DAYS = 14L
        private const val MAX_ACTIVE_INTERVAL_DAYS = 14

        private const val GROUPING_MIN_MASTERY_LEVEL = 6
        private const val GROUPING_MAX_SCORE = 1.25

        private const val GROUPED_MIN_MINUTES_PER_SONG = 10
        private const val GROUPED_FLOOR_TOTAL_MINUTES = 20
        private const val GROUPED_MAX_SHARE = 0.6
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public interface
    // ─────────────────────────────────────────────────────────────────────────

    override suspend fun generateTodaySchedule(input: SchedulerInput): List<ScheduledSessionDraft> {
        val scores = calculatePriorityScores(input, input.today)
        val songById = input.activeSongs.associateBy { it.id }
        return buildSessionsForDate(
            scores, songById, input.settings, input.today, input.existingTasks, input.practiceLogs,
            input.sectionsBySong,
        )
    }

    override suspend fun generateForecast(
        input: SchedulerInput,
        startDate: LocalDate,
        days: Int,
    ): List<ForecastDay> {
        val songById = input.activeSongs.associateBy { it.id }

        val simLastPracticed = mutableMapOf<String, LocalDate?>()
        for (song in input.activeSongs) {
            simLastPracticed[song.id] = lastPracticedDate(song.id, input.practiceLogs)
        }

        // Seeded from real values, then decayed/reset in-sim the moment a song is practiced
        // (M32 forecast-fidelity fix, carried over — see BasicPracticeScheduler for rationale).
        val simMissedCounts = input.activeSongs.associate { song ->
            song.id to missedDueCountFor(
                song.id, input.existingTasks,
                since = lastPracticedDate(song.id, input.practiceLogs),
            )
        }.toMutableMap()

        val simRatings = input.activeSongs.associate { song ->
            song.id to mostRecentRating(song.id, input.practiceLogs)
        }.toMutableMap()

        val result = mutableListOf<ForecastDay>()
        var cursor = startDate

        repeat(days) {
            val vacation = isVacationDay(cursor, input.settings)
            val isPracticeWeekday = cursor.dayOfWeek in input.settings.practiceDays

            if (!isPracticeWeekday || vacation) {
                result += ForecastDay(
                    date = cursor,
                    sessions = emptyList(),
                    isPracticeDay = isPracticeWeekday,
                    isVacationDay = vacation,
                )
                cursor = cursor.plusDays(1)
                return@repeat
            }

            val scores = input.activeSongs.map { song ->
                scoreFor(
                    song = song,
                    date = cursor,
                    lastPracticed = simLastPracticed[song.id],
                    missedDueCount = simMissedCounts[song.id] ?: 0,
                    rating = simRatings[song.id] ?: SessionRating.NORMAL,
                    schedulingState = input.schedulingStates[song.id],
                    performanceDate = input.performanceDates[song.id],
                )
            }.sortedWith(scoreComparator)

            val sessions = buildSessionsForDate(
                scores, songById, input.settings, cursor, input.existingTasks, input.practiceLogs,
                input.sectionsBySong,
            )

            for (session in sessions.filterNot { it.isOptionalReview }) {
                for (alloc in session.songs) {
                    simLastPracticed[alloc.songId] = cursor
                    simRatings[alloc.songId] = SessionRating.NORMAL
                    simMissedCounts[alloc.songId] = 0
                }
            }

            result += ForecastDay(
                date = cursor,
                sessions = sessions,
                isPracticeDay = true,
                isVacationDay = false,
            )
            cursor = cursor.plusDays(1)
        }

        return result
    }

    override suspend fun calculatePriorityScores(
        input: SchedulerInput,
        date: LocalDate,
    ): List<SongPriorityScore> {
        return input.activeSongs.map { song ->
            val last = lastPracticedDate(song.id, input.practiceLogs)
            scoreFor(
                song = song,
                date = date,
                lastPracticed = last,
                missedDueCount = missedDueCountFor(song.id, input.existingTasks, since = last),
                rating = mostRecentRating(song.id, input.practiceLogs),
                schedulingState = input.schedulingStates[song.id],
                performanceDate = input.performanceDates[song.id],
            )
        }.sortedWith(scoreComparator)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Core scoring
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Computes a [SongPriorityScore] for [song] on [date], using [schedulingState]'s
     * `stabilityDays` (or [StabilityUpdate.initialStability] when the song has no state yet — a
     * brand-new song, or one added before the M33 migration backfilled it) as the urgency
     * denominator in place of [BasicPracticeScheduler]'s fixed per-level target interval.
     *
     * [performanceDate] (M36a) — the song's nearest upcoming dated-setlist performance, if any —
     * shrinks that denominator via [PerformanceRamp.multiplier] as the date approaches, so the
     * song genuinely comes due more often (not just reordered; see [isDue] below) the closer it
     * gets, then relaxes back to the raw stability-driven baseline once the date has passed.
     */
    private fun scoreFor(
        song: Song,
        date: LocalDate,
        lastPracticed: LocalDate?,
        missedDueCount: Int,
        rating: SessionRating,
        schedulingState: SongSchedulingState?,
        performanceDate: LocalDate? = null,
    ): SongPriorityScore {
        val rawStabilityDays = schedulingState?.stabilityDays
            ?: StabilityUpdate.initialStability(song.masteryLevel)
        val rampMultiplier = PerformanceRamp.multiplier(performanceDate?.let { ChronoUnit.DAYS.between(date, it) })
        val stabilityDays = rawStabilityDays / rampMultiplier
        val daysSince = if (lastPracticed == null) {
            val daysSinceAdded = ChronoUnit.DAYS.between(song.dateAdded, date).toInt().coerceAtLeast(0)
            rawStabilityDays.roundToInt() + daysSinceAdded
        } else {
            ChronoUnit.DAYS.between(lastPracticed, date).toInt().coerceAtLeast(0)
        }
        val baseUrgency = daysSince.toDouble() / stabilityDays
        val diffMod = 1.0 + ((song.difficulty.coerceIn(1, 5) - DIFFICULTY_PIVOT) * DIFFICULTY_MODIFIER_STEP)
        val needsMod = if (song.needsMoreFrequentPractice) NEEDS_FREQUENT_PRACTICE_MODIFIER else 1.0
        val ratingMod = when (rating) {
            SessionRating.HARD -> HARD_RATING_MODIFIER
            SessionRating.NORMAL -> NORMAL_RATING_MODIFIER
            SessionRating.EASY -> EASY_RATING_MODIFIER
        }
        val missedMod = minOf(MISSED_PENALTY_CAP, 1.0 + (missedDueCount * MISSED_PENALTY_STEP))
        val fuzzMod = fuzzModifier(song.id, date)
        val score = baseUrgency * diffMod * needsMod * ratingMod * missedMod * fuzzMod
        val maxIntervalExceeded = lastPracticed != null && daysSince >= MAX_ACTIVE_INTERVAL_DAYS

        // Due-ness vs. ordering (report §2.2, M33 task 4): isDue depends only on raw base
        // urgency plus the never-practiced/14-day-ceiling forced-due flags — never on the
        // difficulty/rating/missed/fuzz modifiers baked into `score`, which orders the list once
        // a song is already due (or breaks grouping/optional-review ties) but never decides
        // due-ness itself. The M36a ramp is folded into `baseUrgency`'s denominator (not treated
        // as a `score`-only modifier) specifically so it *can* shift due-ness.
        val isDue = lastPracticed == null || baseUrgency >= DUE_THRESHOLD || maxIntervalExceeded

        return SongPriorityScore(
            songId = song.id,
            score = score,
            daysSincePractice = daysSince,
            targetInterval = stabilityDays.roundToInt(),
            baseUrgency = baseUrgency,
            difficultyModifier = diffMod,
            needsMorePracticeModifier = needsMod,
            ratingModifier = ratingMod,
            missedModifier = missedMod,
            fuzzModifier = fuzzMod,
            stabilityDays = stabilityDays,
            missedDueCount = missedDueCount,
            rating = rating,
            isDue = isDue,
            performanceRampMultiplier = rampMultiplier,
        )
    }

    private fun fuzzModifier(songId: String, date: LocalDate): Double {
        fuzzModifierOverride?.let { return it(songId, date) }
        val hash = (songId + date.toString()).hashCode()
        val bucket = ((hash % FUZZ_BUCKETS) + FUZZ_BUCKETS) % FUZZ_BUCKETS
        val step = (2 * FUZZ_RANGE) / (FUZZ_BUCKETS - 1)
        return (1.0 - FUZZ_RANGE) + bucket * step
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Session layout — identical to BasicPracticeScheduler (see there for detailed rationale)
    // ─────────────────────────────────────────────────────────────────────────

    private fun buildSessionsForDate(
        scores: List<SongPriorityScore>,
        songById: Map<String, Song>,
        settings: Settings,
        date: LocalDate,
        existingTasks: List<ScheduledTask>,
        practiceLogs: List<PracticeLog>,
        sectionsBySong: Map<String, List<Section>>,
    ): List<ScheduledSessionDraft> {
        if (date.dayOfWeek !in settings.practiceDays) return emptyList()
        if (isVacationDay(date, settings)) return emptyList()

        val tasksForDate = existingTasks.filter { it.scheduledDate == date }
        val completedForDate = tasksForDate.count { it.status == ScheduledTaskStatus.COMPLETED }
        val excludeSongIds = tasksForDate
            .filter { it.status != ScheduledTaskStatus.SCHEDULED }
            .flatMap { task -> task.songs.map { it.songId } }
            .toSet() +
            practiceLogs.filter { it.practiceDate == date }.mapNotNull { it.songId }.toSet()

        val due = scores.filter { it.isDue && it.songId !in excludeSongIds }
        val notDue = scores.filterNot { it.isDue }.filter { it.songId !in excludeSongIds }

        val result = mutableListOf<ScheduledSessionDraft>()
        var slotsRemaining = (settings.maxSessionsPerDay - completedForDate).coerceAtLeast(0)
        // ── Daily time budget (M34) — see BasicPracticeScheduler for rationale (allow slight
        // overshoot; maxSessionsPerDay remains a secondary cap).
        val minutesCompleted = tasksForDate
            .filter { it.status == ScheduledTaskStatus.COMPLETED }
            .sumOf { task -> task.songs.sumOf { it.allocatedMinutes } }
        var minutesRemaining = (settings.dailyTimeBudgetMinutes - minutesCompleted).coerceAtLeast(0)

        val orderedDue = if (isRampBackWindow(date, settings)) {
            val (backlog, caughtUp) = due.partition { isVacationBacklog(it, date, settings) }
            backlog.sortedWith(compareBy<SongPriorityScore> { it.targetInterval }.thenBy { it.songId }) + caughtUp
        } else {
            due
        }
        val dueQueue = ArrayDeque(orderedDue)
        while (dueQueue.isNotEmpty() && slotsRemaining > 0 && minutesRemaining > 0) {
            val s = dueQueue.removeFirst()
            val song = songById[s.songId] ?: continue
            val draft = maybeGroup(
                primary = s, primarySong = song, queue = dueQueue, songById = songById,
                date = date, settings = settings, isOptionalReview = false,
                sectionsBySong = sectionsBySong,
            )
            result += draft
            slotsRemaining--
            minutesRemaining -= draft.durationMinutes
            if (song.scheduleDoubleSessions && slotsRemaining > 0 && minutesRemaining > 0) {
                val extra = makeSoloDraft(
                    date, s, song, settings, isOptionalReview = false,
                    sections = sectionsBySong[song.id].orEmpty(),
                )
                result += extra
                slotsRemaining--
                minutesRemaining -= extra.durationMinutes
            }
        }

        if (settings.optionalReviewsEnabled) {
            val optQueue = ArrayDeque(notDue)
            while (optQueue.isNotEmpty() && slotsRemaining > 0 && minutesRemaining > 0) {
                val s = optQueue.removeFirst()
                val song = songById[s.songId] ?: continue
                val draft = maybeGroup(
                    primary = s, primarySong = song, queue = optQueue, songById = songById,
                    date = date, settings = settings, isOptionalReview = true,
                    sectionsBySong = sectionsBySong,
                )
                result += draft
                slotsRemaining--
                minutesRemaining -= draft.durationMinutes
            }
        }

        return result
    }

    private fun isRampBackWindow(date: LocalDate, settings: Settings): Boolean {
        val end = settings.vacationEndDate ?: return false
        val daysSinceEnd = ChronoUnit.DAYS.between(end, date)
        return daysSinceEnd in 1..RAMP_BACK_WINDOW_DAYS
    }

    private fun isVacationBacklog(score: SongPriorityScore, date: LocalDate, settings: Settings): Boolean {
        val start = settings.vacationStartDate ?: return false
        val impliedLastPracticed = date.minusDays(score.daysSincePractice.toLong())
        return !impliedLastPracticed.isAfter(start)
    }

    private fun maybeGroup(
        primary: SongPriorityScore,
        primarySong: Song,
        queue: ArrayDeque<SongPriorityScore>,
        songById: Map<String, Song>,
        date: LocalDate,
        settings: Settings,
        isOptionalReview: Boolean,
        sectionsBySong: Map<String, List<Section>>,
    ): ScheduledSessionDraft {
        if (isGroupable(primary, primarySong)) {
            val partnerIdx = queue.indexOfFirst { candidate ->
                val candidateSong = songById[candidate.songId]
                candidateSong != null && isGroupable(candidate, candidateSong)
            }
            if (partnerIdx >= 0) {
                val partner = queue.removeAt(partnerIdx)
                return makeGroupedDraft(date, primary, partner, settings, isOptionalReview)
            }
        }
        return makeSoloDraft(
            date, primary, primarySong, settings, isOptionalReview,
            sections = sectionsBySong[primarySong.id].orEmpty(),
        )
    }

    private fun isGroupable(score: SongPriorityScore, song: Song): Boolean =
        song.masteryLevel.level >= GROUPING_MIN_MASTERY_LEVEL &&
            !song.needsMoreFrequentPractice &&
            !song.scheduleDoubleSessions &&
            score.rating != SessionRating.HARD &&
            score.score < GROUPING_MAX_SCORE

    /**
     * [sections] (M37b) — [song]'s active sections, if any. See
     * [BasicPracticeScheduler.makeSoloDraft]'s KDoc for the full rationale; this is the
     * identical section-splitting behavior for the adaptive engine.
     */
    private fun makeSoloDraft(
        date: LocalDate,
        score: SongPriorityScore,
        song: Song,
        settings: Settings,
        isOptionalReview: Boolean,
        sections: List<Section> = emptyList(),
    ): ScheduledSessionDraft {
        val len = song.estimatedDurationMinutes ?: settings.sessionLengthMinutes
        val sectionAllocations = SectionTargeting.selectSectionAllocations(song, sections, len)
        val allocations = sectionAllocations.ifEmpty {
            listOf(SessionSongAllocation(songId = score.songId, allocatedMinutes = len, displayOrder = 0))
        }
        return ScheduledSessionDraft(
            date = date,
            songs = allocations,
            durationMinutes = len,
            isOptionalReview = isOptionalReview,
            isGrouped = false,
            reason = if (isOptionalReview) {
                "optional review (priority=${score.score.fmt()})"
            } else {
                "due (priority=${score.score.fmt()}, daysSince=${score.daysSincePractice}/stability=${score.stabilityDays.fmt()})"
            },
        )
    }

    private fun makeGroupedDraft(
        date: LocalDate,
        primary: SongPriorityScore,
        partner: SongPriorityScore,
        settings: Settings,
        isOptionalReview: Boolean,
    ): ScheduledSessionDraft {
        val len = settings.sessionLengthMinutes
        val (firstMin, secondMin, duration) = if (len < GROUPED_FLOOR_TOTAL_MINUTES) {
            Triple(GROUPED_MIN_MINUTES_PER_SONG, GROUPED_MIN_MINUTES_PER_SONG, GROUPED_FLOOR_TOTAL_MINUTES)
        } else {
            val totalScore = primary.score + partner.score
            val rawShare = if (totalScore > 0.0) primary.score / totalScore else 0.5
            val cappedShare = rawShare.coerceIn(1.0 - GROUPED_MAX_SHARE, GROUPED_MAX_SHARE)
            val primaryMinutes = (len * cappedShare).roundToInt()
                .coerceIn(GROUPED_MIN_MINUTES_PER_SONG, len - GROUPED_MIN_MINUTES_PER_SONG)
            Triple(primaryMinutes, len - primaryMinutes, len)
        }
        return ScheduledSessionDraft(
            date = date,
            songs = listOf(
                SessionSongAllocation(songId = primary.songId, allocatedMinutes = firstMin, displayOrder = 0),
                SessionSongAllocation(songId = partner.songId, allocatedMinutes = secondMin, displayOrder = 1),
            ),
            durationMinutes = duration,
            isOptionalReview = isOptionalReview,
            isGrouped = true,
            reason = "grouped (priority=${primary.score.fmt()}+${partner.score.fmt()})",
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers — per-song data from real history
    // ─────────────────────────────────────────────────────────────────────────

    private fun lastPracticedDate(songId: String, logs: List<PracticeLog>): LocalDate? =
        logs.filter { it.songId == songId }.map { it.practiceDate }.maxOrNull()

    private fun mostRecentRating(songId: String, logs: List<PracticeLog>): SessionRating {
        val songLogs = logs.filter { it.songId == songId }
        val lastDate = songLogs.map { it.practiceDate }.maxOrNull() ?: return SessionRating.NORMAL
        return songLogs.filter { it.practiceDate == lastDate }.maxByOrNull { it.completedAt }?.rating
            ?: SessionRating.NORMAL
    }

    private fun missedDueCountFor(songId: String, tasks: List<ScheduledTask>, since: LocalDate?): Int =
        tasks.count { task ->
            !task.isOptionalReview &&
                task.status in setOf(ScheduledTaskStatus.MISSED, ScheduledTaskStatus.DEFERRED) &&
                (since == null || task.scheduledDate.isAfter(since)) &&
                task.songs.any { it.songId == songId }
        }

    private val scoreComparator: Comparator<SongPriorityScore> =
        compareByDescending<SongPriorityScore> { it.score }
            .thenBy { it.targetInterval }
            .thenBy { it.songId }

    private fun Double.fmt(): String = "%.2f".format(this)
}
