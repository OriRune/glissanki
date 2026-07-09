package com.glissanki.domain.scheduler

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.usecase.isVacationDay
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * First implementation of [PracticeScheduler].
 *
 * Implements the spaced-repetition priority algorithm (v1.1) as specified in the Scheduling
 * Algorithm Improvement Report §"Proposed v1.1 Algorithm":
 *
 * ```
 * baseUrgency             = daysSinceLastPractice / targetInterval
 * difficultyModifier      = 1 + ((difficulty.coerceIn(1,5) - 3) × 0.10)
 * needsMorePracticeModifier = if needsMoreFrequentPractice then 1.35 else 1.0
 * ratingModifier          = HARD 1.25 | NORMAL 1.0 | EASY 0.85
 * missedModifier          = min(1.60, 1 + (missedDueCountSinceLastPractice × 0.15))
 * score = baseUrgency × difficultyModifier × needsMorePracticeModifier × ratingModifier × missedModifier
 * isDue = score >= 1.0
 * ```
 *
 * Key improvements over v1.0:
 * - Difficulty is coerced to 1–5, matching the UI stepper range.
 * - isDue is determined by the final [score] (>= 1.0), not just baseUrgency. This means
 *   difficult, flagged, or recently-hard songs can become due before their base interval expires.
 * - missedModifier is capped at 1.60 to prevent repeated misses from distorting the schedule.
 * - missedDueCount only counts MISSED/DEFERRED tasks scheduled AFTER the song's last practice
 *   date, so completing a song resets its accumulated miss penalty.
 * - Grouping eligibility requires stability: level 6/7 songs are only paired when they are not
 *   flagged, not recently rated HARD, and not urgently overdue (score < 1.25).
 *
 * Design constraints:
 * - Pure domain logic: no Android, Room, or Compose imports.
 * - No wall-clock calls — all temporal inputs enter via [SchedulerInput.today] or the
 *   [startDate] argument; the forecast simulation uses a local mutable cursor.
 * - Deterministic output: score ties are broken by (targetInterval asc, songId asc).
 */
class BasicPracticeScheduler(
    /**
     * Test-only seam (M32) to disable or replace the deterministic interval fuzz below.
     * Production code always leaves this `null`, which selects [defaultFuzzModifier]. Mirrors
     * the injectable-provider pattern already used by [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
     * for `now`/`today` — lets most tests assert exact modifier arithmetic unaffected by fuzz,
     * while dedicated fuzz/spread tests exercise the real hash-based function.
     */
    private val fuzzModifierOverride: ((songId: String, date: LocalDate) -> Double)? = null,
) : PracticeScheduler {

    companion object {
        // ── Scoring modifiers (M30, report §6 — previously inline literals) ────
        private const val DIFFICULTY_MODIFIER_STEP = 0.10
        private const val DIFFICULTY_PIVOT = 3
        private const val NEEDS_FREQUENT_PRACTICE_MODIFIER = 1.35
        private const val HARD_RATING_MODIFIER = 1.25
        private const val NORMAL_RATING_MODIFIER = 1.0
        private const val EASY_RATING_MODIFIER = 0.85
        private const val MISSED_PENALTY_STEP = 0.15
        private const val MISSED_PENALTY_CAP = 1.60
        private const val DUE_THRESHOLD = 1.0

        // ── Interval fuzz (M32, report §2.2/§8.1) — deterministic ±12%, hashed from
        // songId+date so same-day cohorts (e.g. songs added together) don't all cross the due
        // threshold in lockstep. FUZZ_BUCKETS discretizes the range into 1%-wide steps.
        private const val FUZZ_RANGE = 0.12
        private const val FUZZ_BUCKETS = 25

        // ── Post-vacation ramp-back (M32) — for this many days after vacation ends, due songs
        // are ordered by ascending targetInterval (least stable/lowest mastery first) instead of
        // by raw score, so the daily slot cap spreads the catch-up with the most stable
        // (highest-mastery) songs waiting longest, rather than an arbitrary score-order mix.
        private const val RAMP_BACK_WINDOW_DAYS = 14L

        // ── Active-maintenance interval ceiling (M32, algorithm report Phase 2 item 4) — even a
        // heavily EASY-rated song must resurface at least this often once it's this overdue.
        private const val MAX_ACTIVE_INTERVAL_DAYS = 14

        // ── Grouping (§ isGroupable) — GROUPING_MAX_SCORE is numerically equal to
        // HARD_RATING_MODIFIER today but is a conceptually independent tuning knob (an urgency
        // ceiling, not a rating check) — kept as its own constant so changing one doesn't
        // silently change the other's behavior.
        private const val GROUPING_MIN_MASTERY_LEVEL = 6
        private const val GROUPING_MAX_SCORE = 1.25

        // ── Grouped-session minute split (M32: score-proportional, was an even rounding split) —
        // GROUPED_MAX_SHARE caps how much of the session the higher-priority song can claim.
        private const val GROUPED_MIN_MINUTES_PER_SONG = 10
        private const val GROUPED_FLOOR_TOTAL_MINUTES = 20
        private const val GROUPED_MAX_SHARE = 0.6

        /**
         * Baseline target practice interval (in days) for each mastery level.
         *
         * Moved here from [PracticeScheduler] (M30, report §6 — the interval table is a scoring
         * constant like the others above, not part of the scheduler's interface/DTO contract).
         * Source: Technical Architecture Specification §"Baseline Target Intervals" single-integer
         * table (the formula divides by this value, so single integers are used even though the
         * user-facing ranges from the Development Spec are slightly wider).
         */
        private fun targetIntervalForLevel(level: Int): Int = when (level) {
            1 -> 1
            2 -> 1
            3 -> 2
            4 -> 3
            5 -> 5
            6 -> 8
            7 -> 12
            else -> 1 // defensive; MasteryLevel is constrained to 1..7
        }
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

        // ── 1. Seed simulated last-practice date from real log history ─────────
        val simLastPracticed = mutableMapOf<String, LocalDate?>()
        for (song in input.activeSongs) {
            simLastPracticed[song.id] = lastPracticedDate(song.id, input.practiceLogs)
        }

        // ── 2. Seed missedDueCount/rating from real values, then let them decay in-sim ───
        // Rationale: the forecast models the ideal future where the user follows the plan.
        // We seed from the real last-practiced date so that pre-practice misses are already
        // excluded (consistent with calculatePriorityScores). Unlike the original v1 forecast,
        // these are NOT frozen for the whole horizon (M32, report §2.2: freezing them overstated
        // future load — a song rated HARD today kept ×1.25 for all 28 simulated days even after
        // being "practiced" many times in the simulation). Instead each is decayed/reset the
        // moment the sim actually practices the song (see the advance step below); until then
        // they hold their real starting value, preserving the original catch-up boost.
        val simMissedCounts = input.activeSongs.associate { song ->
            song.id to missedDueCountFor(
                song.id, input.existingTasks,
                since = lastPracticedDate(song.id, input.practiceLogs),
            )
        }.toMutableMap()

        val simRatings = input.activeSongs.associate { song ->
            song.id to mostRecentRating(song.id, input.practiceLogs)
        }.toMutableMap()

        // ── 3. Walk the horizon day by day ────────────────────────────────────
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

            // Score every active song using simulated state
            val scores = input.activeSongs.map { song ->
                scoreFromSimState(
                    song = song,
                    date = cursor,
                    lastPracticed = simLastPracticed[song.id],
                    missedDueCount = simMissedCounts[song.id] ?: 0,
                    rating = simRatings[song.id] ?: SessionRating.NORMAL,
                    performanceDate = input.performanceDates[song.id],
                )
            }.sortedWith(scoreComparator)

            val sessions = buildSessionsForDate(
                scores, songById, input.settings, cursor, input.existingTasks, input.practiceLogs,
                input.sectionsBySong,
            )

            // Advance simulated state for DUE sessions only.
            // Optional-review sessions are NOT counted here because the forecast models
            // the "minimum necessary" cadence — when each song will next be required.
            // If we advanced on optional reviews too, a song with a free slot would be
            // practiced every day as a review, making it never due again, and the forecast
            // would become meaningless as a schedule predictor.
            // In real life, completing an optional review does update the practice date;
            // but the forecast reflects the required schedule, not optional extras.
            // A non-optional practice also decays the simulated rating back to NORMAL and
            // resets the simulated missed count to 0 (M32) — the same reset a real completed
            // session would apply via missedDueCountFor's "since last practice" filter and a
            // fresh rating.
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
            scoreFromSimState(
                song = song,
                date = date,
                lastPracticed = last,
                missedDueCount = missedDueCountFor(song.id, input.existingTasks, since = last),
                rating = mostRecentRating(song.id, input.practiceLogs),
                performanceDate = input.performanceDates[song.id],
            )
        }.sortedWith(scoreComparator)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Core scoring
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Computes a [SongPriorityScore] for [song] on [date] given simulated (or real) state.
     *
     * New songs with no [lastPracticed] date receive [daysSinceLastPractice] = [targetInterval]
     * on their add day, growing by one for each calendar day since [Song.dateAdded] — so an
     * unpracticed song's urgency keeps climbing instead of freezing at exactly 1.0 forever
     * (report §1.1: previously a difficulty-1/2 new song's score never reached the 1.0 due
     * threshold and could be starved indefinitely by overdue practiced songs). [isDue] is also
     * forced true for never-practiced songs regardless of score, so difficulty no longer gates
     * a brand-new song out of "Today" — this is the "new-song protection" fix.
     *
     * [performanceDate] (M36a) — the song's nearest upcoming dated-setlist performance, if any —
     * shrinks [targetIntervalForLevel]'s fixed value via [PerformanceRamp.multiplier] as the date
     * nears, so the song comes due more often in the run-up (this engine gates [isDue] on the
     * fully-modified `score`, so the ramp reaches it via `baseUrgency` same as every other
     * modifier), then relaxes back to the raw per-level interval afterward.
     */
    private fun scoreFromSimState(
        song: Song,
        date: LocalDate,
        lastPracticed: LocalDate?,
        missedDueCount: Int,
        rating: SessionRating,
        performanceDate: LocalDate? = null,
    ): SongPriorityScore {
        val rawTargetInterval = targetIntervalForLevel(song.masteryLevel.level)
        val rampMultiplier = PerformanceRamp.multiplier(performanceDate?.let { ChronoUnit.DAYS.between(date, it) })
        val effectiveInterval = rawTargetInterval / rampMultiplier
        val daysSince = if (lastPracticed == null) {
            val daysSinceAdded = ChronoUnit.DAYS.between(song.dateAdded, date).toInt().coerceAtLeast(0)
            rawTargetInterval + daysSinceAdded
        } else {
            // Clamp: a future-dated log (clock rollback, edited/imported log, or a backward
            // forecast start date) must not yield a negative baseUrgency (report §2.1 item 4).
            ChronoUnit.DAYS.between(lastPracticed, date).toInt().coerceAtLeast(0)
        }
        val baseUrgency = daysSince.toDouble() / effectiveInterval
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
        // M32 (algorithm report Phase 2 item 4): even a heavily EASY-rated active song must
        // resurface at least every MAX_ACTIVE_INTERVAL_DAYS, regardless of how low its discounted
        // score is — mirrors the never-practiced "forced due" bypass just below it.
        val maxIntervalExceeded = lastPracticed != null && daysSince >= MAX_ACTIVE_INTERVAL_DAYS
        return SongPriorityScore(
            songId = song.id,
            score = score,
            daysSincePractice = daysSince,
            targetInterval = effectiveInterval.roundToInt(),
            baseUrgency = baseUrgency,
            difficultyModifier = diffMod,
            needsMorePracticeModifier = needsMod,
            ratingModifier = ratingMod,
            missedModifier = missedMod,
            fuzzModifier = fuzzMod,
            stabilityDays = effectiveInterval,
            missedDueCount = missedDueCount,
            rating = rating,
            isDue = lastPracticed == null || score >= DUE_THRESHOLD || maxIntervalExceeded,
            performanceRampMultiplier = rampMultiplier,
        )
    }

    /**
     * Deterministic ±[FUZZ_RANGE] interval fuzz (M32), hashed from [songId] + [date] into
     * [FUZZ_BUCKETS] discrete 1%-wide steps. Same input always yields the same output (no
     * wall-clock/randomness), but different songs on the same day land in different buckets,
     * de-synchronizing same-day cohorts (e.g. songs all added together) instead of letting them
     * cross the due threshold in lockstep. See [fuzzModifierOverride] for the test seam.
     */
    private fun fuzzModifier(songId: String, date: LocalDate): Double {
        fuzzModifierOverride?.let { return it(songId, date) }
        val hash = (songId + date.toString()).hashCode()
        val bucket = ((hash % FUZZ_BUCKETS) + FUZZ_BUCKETS) % FUZZ_BUCKETS
        val step = (2 * FUZZ_RANGE) / (FUZZ_BUCKETS - 1)
        return (1.0 - FUZZ_RANGE) + bucket * step
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Session layout
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds the session drafts for a single practice day.
     *
     * Selection order:
     * 1. Due songs (score >= 1.0), highest priority first, packed greedily into
     *    [Settings.dailyTimeBudgetMinutes] (M34) — a song is admitted whenever any budget
     *    remains, even if its own duration pushes the running total slightly over. Also capped at
     *    [Settings.maxSessionsPerDay] slots (secondary cap), minus any sessions already
     *    [ScheduledTaskStatus.COMPLETED] for [date] (report §2.1 item 2 — completing a session
     *    must not let a same-day recalculation exceed the configured daily limit).
     * 2. Remaining budget/slots filled with not-due songs as optional reviews.
     *
     * Both queues exclude any song that already has a non-[ScheduledTaskStatus.SCHEDULED] task
     * for [date] (DEFERRED/COMPLETED/CANCELLED — prevents re-inserting a fresh SCHEDULED draft
     * alongside a surviving DEFERRED row, and stops a just-completed song from being immediately
     * re-offered as an optional review the same day) or a [PracticeLog] dated [date] (the
     * same-day optional-review floor for unscheduled practice).
     *
     * Grouping: Level-6/7 songs are paired greedily. A grouped pair consumes one slot.
     * Songs that don't fit roll forward silently (v1 overload behaviour).
     *
     * Returns an empty list on non-practice weekdays or during vacation windows.
     */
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
        // ── Daily time budget (M34) — maxSessionsPerDay remains a secondary cap. Checked
        // BEFORE admitting the next draft (allow slight overshoot): a song is admitted whenever
        // any budget remains, even if its own duration pushes the running total past the budget.
        val minutesCompleted = tasksForDate
            .filter { it.status == ScheduledTaskStatus.COMPLETED }
            .sumOf { task -> task.songs.sumOf { it.allocatedMinutes } }
        var minutesRemaining = (settings.dailyTimeBudgetMinutes - minutesCompleted).coerceAtLeast(0)

        // ── Due sessions ──────────────────────────────────────────────────────
        // Post-vacation ramp-back (M32): for RAMP_BACK_WINDOW_DAYS after a vacation ends, songs
        // still carrying genuine vacation backlog (not practiced since the vacation started) are
        // moved to the front of the due queue, ordered by ascending targetInterval (least
        // stable/lowest mastery first) instead of raw score — so the per-day slot cap releases
        // the backlog with the most stable (highest-mastery) songs waiting longest, instead of a
        // wall of every song reappearing on the same day. A song exits the backlog the moment it
        // is actually practiced during the ramp window (its implied last-practice date moves
        // past vacationStartDate), so a short-interval song cycling back to "due" again during
        // the window competes on normal score terms rather than perpetually cutting the line
        // ahead of still-waiting higher-mastery songs. Outside the ramp window (the overwhelming
        // majority of days, including every existing non-vacation test) this is a no-op: `due`
        // is used exactly as scored/sorted.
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
                primary = s,
                primarySong = song,
                queue = dueQueue,
                songById = songById,
                date = date,
                settings = settings,
                isOptionalReview = false,
                sectionsBySong = sectionsBySong,
            )
            result += draft
            slotsRemaining--
            minutesRemaining -= draft.durationMinutes
            // Double sessions: emit a second solo slot for flagged songs when space allows.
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

        // ── Optional reviews ──────────────────────────────────────────────────
        // Skipped entirely when the user has disabled optional reviews in Settings.
        if (settings.optionalReviewsEnabled) {
            val optQueue = ArrayDeque(notDue)
            while (optQueue.isNotEmpty() && slotsRemaining > 0 && minutesRemaining > 0) {
                val s = optQueue.removeFirst()
                val song = songById[s.songId] ?: continue
                val draft = maybeGroup(
                    primary = s,
                    primarySong = song,
                    queue = optQueue,
                    songById = songById,
                    date = date,
                    settings = settings,
                    isOptionalReview = true,
                    sectionsBySong = sectionsBySong,
                )
                result += draft
                slotsRemaining--
                minutesRemaining -= draft.durationMinutes
            }
        }

        return result
    }

    /**
     * Emits either a solo draft or a grouped draft for [primary].
     *
     * If [primary] is groupable (Level 6/7, stable, not flagged, not recently HARD, score < 1.25),
     * the method looks ahead in [queue] for the first other groupable song and pairs them into a
     * single grouped draft (consuming both from the queue). Otherwise emits a solo draft.
     *
     * A song must be stable to group: urgent, unstable, or flagged maintenance songs receive
     * their own full session rather than being paired. This prevents a struggling piece from
     * being short-changed by sharing time with a more stable one.
     */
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

    /**
     * Returns true when a song is eligible for pairing into a grouped two-song session.
     *
     * Grouping requires stability: the song must be at a high mastery level AND currently
     * not signalling instability via rating, the needs-more-frequent-practice flag, or a
     * high urgency score.
     *
     * Checks [SongPriorityScore.rating] directly (M30, report §6 — was
     * `score.ratingModifier < 1.25`, a fragile proxy for "not HARD" that silently breaks if
     * [HARD_RATING_MODIFIER] ever changes).
     */
    /**
     * True when [date] falls within [RAMP_BACK_WINDOW_DAYS] after [Settings.vacationEndDate]
     * (M32). Returns false when no vacation window is configured, or [date] is on/before the
     * end date (that day is still gated as a vacation day by [isVacationDay] if applicable, or
     * is the first normal day back and doesn't yet need ramp ordering applied retroactively).
     */
    private fun isRampBackWindow(date: LocalDate, settings: Settings): Boolean {
        val end = settings.vacationEndDate ?: return false
        val daysSinceEnd = ChronoUnit.DAYS.between(end, date)
        return daysSinceEnd in 1..RAMP_BACK_WINDOW_DAYS
    }

    /**
     * True when [score]'s song has not been practiced since [Settings.vacationStartDate] — i.e.
     * its due-ness is genuine vacation backlog rather than a normal post-return recurrence. The
     * implied last-practice date is derived from [SongPriorityScore.daysSincePractice] (itself
     * `date - lastPracticed`), since the raw date isn't otherwise threaded through this layer.
     */
    private fun isVacationBacklog(score: SongPriorityScore, date: LocalDate, settings: Settings): Boolean {
        val start = settings.vacationStartDate ?: return false
        val impliedLastPracticed = date.minusDays(score.daysSincePractice.toLong())
        return !impliedLastPracticed.isAfter(start)
    }

    private fun isGroupable(score: SongPriorityScore, song: Song): Boolean =
        song.masteryLevel.level >= GROUPING_MIN_MASTERY_LEVEL &&
            !song.needsMoreFrequentPractice &&
            !song.scheduleDoubleSessions &&   // double-session songs always get their own slot
            score.rating != SessionRating.HARD &&
            score.score < GROUPING_MAX_SCORE

    /**
     * [sections] (M37b) — [song]'s active sections, if any. During acquisition (mastery level
     * <= [SectionTargeting.ACQUISITION_MAX_LEVEL]) with a non-empty [sections], the slot's minutes
     * are split across the song's weakest section(s) instead of naming the whole piece — see
     * [SectionTargeting.selectSectionAllocations]. Otherwise this is exactly the pre-M37b
     * single-allocation draft, unchanged.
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
                "due (priority=${score.score.fmt()}, daysSince=${score.daysSincePractice}/interval=${score.targetInterval})"
            },
        )
    }

    /**
     * Makes a grouped two-song draft.
     *
     * Minute allocation (M32: score-proportional, was an even rounding split — report §2.2):
     * - If `sessionLengthMinutes < 20`, the hard 10-minute-per-song floor overrides the
     *   configured length entirely: both songs get 10 min; `durationMinutes = 20`.
     * - Otherwise, [primary] receives a share of `len` proportional to its score against
     *   [partner]'s (`primary.score / (primary.score + partner.score)`), capped to
     *   [GROUPED_MAX_SHARE] (60%) each way and clamped so neither song drops below the 10-minute
     *   floor. Equal scores yield an even split, matching the previous behavior exactly for that
     *   case.
     */
    private fun makeGroupedDraft(
        date: LocalDate,
        primary: SongPriorityScore,
        partner: SongPriorityScore,
        settings: Settings,
        isOptionalReview: Boolean,
    ): ScheduledSessionDraft {
        val len = settings.sessionLengthMinutes
        val (firstMin, secondMin, duration) = if (len < GROUPED_FLOOR_TOTAL_MINUTES) {
            // floor overrides configured length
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

    /**
     * Returns the most recent distinct [LocalDate] on which [songId] was practiced, or null for
     * a song with no logs. Same-day sessions collapse to a single practiced date automatically
     * (we take the max over distinct LocalDate values rather than counting raw log entries).
     */
    private fun lastPracticedDate(songId: String, logs: List<PracticeLog>): LocalDate? =
        logs.filter { it.songId == songId }
            .map { it.practiceDate }
            .maxOrNull()

    /**
     * Returns the [SessionRating] of the most recent session for [songId] on its most recent
     * practiced day (i.e. the latest [PracticeLog.completedAt] among logs on the last practiced
     * date). Returns [SessionRating.NORMAL] for a song with no logs.
     *
     * Spec: "Most recent same-day rating is used for scheduling."
     */
    private fun mostRecentRating(songId: String, logs: List<PracticeLog>): SessionRating {
        val songLogs = logs.filter { it.songId == songId }
        val lastDate = songLogs.map { it.practiceDate }.maxOrNull() ?: return SessionRating.NORMAL
        return songLogs
            .filter { it.practiceDate == lastDate }
            .maxByOrNull { it.completedAt }
            ?.rating
            ?: SessionRating.NORMAL
    }

    /**
     * Counts the number of times [songId] appears in a MISSED or DEFERRED non-optional task,
     * filtering to tasks scheduled strictly AFTER [since] (the song's last practiced date).
     *
     * When [since] is null (song has never been practiced), all matching tasks count.
     * When [since] is non-null, misses that predate or coincide with the last practice date
     * are excluded — completing a session resets the accumulated missed penalty.
     *
     * Spec: "Optional reviews have no missed penalty." The defensive `!isOptionalReview` guard
     * ensures that even if a caller marks an optional-review task MISSED/DEFERRED (which should
     * not happen per the caller contract), it does not inflate the penalty count.
     */
    private fun missedDueCountFor(
        songId: String,
        tasks: List<ScheduledTask>,
        since: LocalDate?,
    ): Int =
        tasks.count { task ->
            !task.isOptionalReview &&
                task.status in setOf(ScheduledTaskStatus.MISSED, ScheduledTaskStatus.DEFERRED) &&
                (since == null || task.scheduledDate.isAfter(since)) &&
                task.songs.any { it.songId == songId }
        }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers — settings
    // ─────────────────────────────────────────────────────────────────────────

    // ─────────────────────────────────────────────────────────────────────────
    // Comparator
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Total, deterministic ordering: score descending → targetInterval ascending → songId ascending.
     * Required for stable forecast simulation and reproducible test assertions.
     */
    private val scoreComparator: Comparator<SongPriorityScore> =
        compareByDescending<SongPriorityScore> { it.score }
            .thenBy { it.targetInterval }
            .thenBy { it.songId }

    // ─────────────────────────────────────────────────────────────────────────
    // Formatting
    // ─────────────────────────────────────────────────────────────────────────

    private fun Double.fmt(): String = "%.2f".format(this)
}
