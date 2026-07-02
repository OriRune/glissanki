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
 * Rejects unparseable ISO-8601 strings and a reversed window (start after end) at input time,
 * rather than letting a malformed or reversed window silently fail open — previously
 * [com.glissanki.domain.scheduler.BasicPracticeScheduler.isVacationDay] and
 * [ReminderEligibility.isVacationDay] would treat a reversed window as "never vacation" with no
 * warning to the user. Those functions now also normalize a reversed window defensively, but
 * this stops one from being saved in the first place.
 *
 * A null [startDate] or [endDate] is always valid — clearing one or both sides of the window
 * (or a picker flow that has set only one side so far) is not an error; [isVacationDay]
 * variants already treat "either date missing" as "not on vacation."
 */
fun validateVacationWindow(startDate: String?, endDate: String?): VacationWindowValidation {
    val start = if (startDate != null) {
        runCatching { LocalDate.parse(startDate) }.getOrNull()
            ?: return VacationWindowValidation.Invalid("Start date is not a valid date.")
    } else {
        null
    }

    val end = if (endDate != null) {
        runCatching { LocalDate.parse(endDate) }.getOrNull()
            ?: return VacationWindowValidation.Invalid("End date is not a valid date.")
    } else {
        null
    }

    if (start != null && end != null && start.isAfter(end)) {
        return VacationWindowValidation.Invalid("Start date must be on or before the end date.")
    }

    return VacationWindowValidation.Valid
}
