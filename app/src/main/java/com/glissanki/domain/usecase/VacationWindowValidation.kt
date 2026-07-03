package com.glissanki.domain.usecase

import java.time.LocalDate

/**
 * Result of [validateVacationWindow].
 */
sealed interface VacationWindowValidation {
    data object Valid : VacationWindowValidation
    data class Invalid(val reason: String) : VacationWindowValidation
}

/**
 * Validates a vacation date window **before** it's persisted (report §2.1 item 5).
 *
 * Rejects a reversed window (start after end) at input time, rather than letting one silently
 * fail open — [com.glissanki.domain.scheduler.BasicPracticeScheduler.isVacationDay] and
 * [ReminderEligibility.isVacationDay] also normalize a reversed window defensively, but this
 * stops one from being saved in the first place.
 *
 * A null [startDate] or [endDate] is always valid — clearing one or both sides of the window
 * (or a picker flow that has set only one side so far) is not an error; [isVacationDay]
 * variants already treat "either date missing" as "not on vacation."
 *
 * (M30, report §6: dates are now parsed once at the [com.glissanki.data.settings.
 * SettingsRepository] read boundary, so this validator only needs the reversed-window check —
 * it no longer parses ISO strings itself.)
 */
fun validateVacationWindow(startDate: LocalDate?, endDate: LocalDate?): VacationWindowValidation {
    if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
        return VacationWindowValidation.Invalid("Start date must be on or before the end date.")
    }
    return VacationWindowValidation.Valid
}
