package com.glissanki.domain.scheduler

import com.glissanki.domain.model.SchedulerEngine
import java.time.LocalDate

/**
 * Forwards every call to either [adaptive] or [basic] based on the [SchedulerInput.settings]
 * snapshot each caller already passes in (M33, Developer Mode A/B) — no separate settings read
 * needed since every [PracticeScheduler] method already receives a fully-populated
 * [SchedulerInput.settings.schedulerEngine].
 *
 * Exists so [com.glissanki.di.AppContainer]'s val-based DI can keep a single `practiceScheduler`
 * property while still letting Developer Mode switch engines live — every consumer holds this one
 * delegating instance, so the switch takes effect on their very next call without re-resolving a
 * different injected instance.
 */
class DelegatingPracticeScheduler(
    private val adaptive: PracticeScheduler,
    private val basic: PracticeScheduler,
) : PracticeScheduler {

    private fun engineFor(input: SchedulerInput): PracticeScheduler = when (input.settings.schedulerEngine) {
        SchedulerEngine.ADAPTIVE -> adaptive
        SchedulerEngine.BASIC -> basic
    }

    override suspend fun generateTodaySchedule(input: SchedulerInput): List<ScheduledSessionDraft> =
        engineFor(input).generateTodaySchedule(input)

    override suspend fun generateForecast(
        input: SchedulerInput,
        startDate: LocalDate,
        days: Int,
    ): List<ForecastDay> = engineFor(input).generateForecast(input, startDate, days)

    override suspend fun calculatePriorityScores(
        input: SchedulerInput,
        date: LocalDate,
    ): List<SongPriorityScore> = engineFor(input).calculatePriorityScores(input, date)
}
