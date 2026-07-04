package com.glissanki.domain.scheduler

import java.time.LocalDate

/**
 * Pure ease-in ramp curve for performance-bound songs (M36a — spec §Milestone 36 task 2).
 *
 * A setlist may carry a [com.glissanki.domain.model.Setlist.performanceDate]; as that date
 * approaches, every member song's effective scheduling interval should shrink (frequency
 * increases), peaking on the date itself, then relax back to the M33 stability-driven baseline
 * the day after. [AdaptivePracticeScheduler] and [BasicPracticeScheduler] both divide their urgency
 * denominator by [multiplier] — since `isDue` is computed from that same denominator (the M33
 * due-ness-vs-ordering split), this genuinely pulls songs' due dates forward rather than only
 * reordering them.
 *
 * Design constraints (matching [StabilityUpdate]): pure domain logic, no Android/Room/Compose
 * imports, no wall-clock calls, fully deterministic — a function of `daysUntil` alone.
 */
object PerformanceRamp {
    // ── Ease-in ramp (M36, spec §Milestone 36 task 2) ──────────────────────
    const val RAMP_WINDOW_DAYS = 28L // ramp begins 4 weeks out
    const val PEAK_MULTIPLIER = 2.5 // effective frequency multiplier on the date itself

    /**
     * Frequency multiplier (>= 1.0) for a song whose nearest upcoming performance is [daysUntil]
     * days away.
     *
     * Returns 1.0 (no ramp) when [daysUntil] is `null` (no attached date), negative (the date has
     * already passed — relax back to the M33 stability-driven baseline), or beyond
     * [RAMP_WINDOW_DAYS]. Otherwise a quadratic ease-in: gentle at the window's start, steepest in
     * the final week, peaking at [PEAK_MULTIPLIER] on the date.
     */
    fun multiplier(daysUntil: Long?): Double {
        if (daysUntil == null || daysUntil < 0 || daysUntil > RAMP_WINDOW_DAYS) return 1.0
        val t = (RAMP_WINDOW_DAYS - daysUntil).toDouble() / RAMP_WINDOW_DAYS // 0 at window start -> 1 on the date
        return 1.0 + (PEAK_MULTIPLIER - 1.0) * t * t
    }

    /**
     * Reduces raw (songId, performanceDate) rows — one per setlist membership carrying a date, so
     * a song in multiple dated setlists appears more than once — to each song's single *nearest
     * upcoming* date as of [today]. Dates strictly before [today] are ignored (a past performance
     * no longer drives the ramp — see [multiplier]'s negative-`daysUntil` case, which this helper
     * makes largely unreachable in practice since callers typically filter to future dates here
     * first).
     *
     * Shared by both [SchedulerInput] assembly sites
     * ([com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] and
     * [com.glissanki.ui.screens.scheduling.SchedulingViewModel]) so they agree on which date wins
     * when a song belongs to more than one dated setlist.
     */
    fun nearestUpcomingBySong(rows: List<Pair<String, LocalDate>>, today: LocalDate): Map<String, LocalDate> =
        rows.filter { (_, date) -> !date.isBefore(today) }
            .groupBy({ (songId, _) -> songId }, { (_, date) -> date })
            .mapValues { (_, dates) -> dates.min() }
}
