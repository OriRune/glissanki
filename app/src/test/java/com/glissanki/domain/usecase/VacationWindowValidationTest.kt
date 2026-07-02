package com.glissanki.domain.usecase

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [validateVacationWindow] (report §2.1 item 5 — vacation window input
 * validation, M21).
 */
class VacationWindowValidationTest {

    @Test fun `both dates null is valid`() {
        assertTrue(validateVacationWindow(null, null) is VacationWindowValidation.Valid)
    }

    @Test fun `only start set is valid`() {
        // Partial input mid-picker-flow (end not chosen yet) must not be flagged an error.
        assertTrue(validateVacationWindow("2026-07-01", null) is VacationWindowValidation.Valid)
    }

    @Test fun `only end set is valid`() {
        assertTrue(validateVacationWindow(null, "2026-07-01") is VacationWindowValidation.Valid)
    }

    @Test fun `start before end is valid`() {
        assertTrue(validateVacationWindow("2026-07-01", "2026-07-10") is VacationWindowValidation.Valid)
    }

    @Test fun `start equal to end is valid`() {
        assertTrue(validateVacationWindow("2026-07-01", "2026-07-01") is VacationWindowValidation.Valid)
    }

    @Test fun `start after end is invalid`() {
        val result = validateVacationWindow("2026-07-10", "2026-07-01")
        assertTrue(result is VacationWindowValidation.Invalid)
    }

    @Test fun `malformed start date is invalid`() {
        val result = validateVacationWindow("not-a-date", "2026-07-10")
        assertTrue(result is VacationWindowValidation.Invalid)
    }

    @Test fun `malformed end date is invalid`() {
        val result = validateVacationWindow("2026-07-01", "not-a-date")
        assertTrue(result is VacationWindowValidation.Invalid)
    }
}
