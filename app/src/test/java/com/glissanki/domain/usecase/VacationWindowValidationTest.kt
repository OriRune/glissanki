package com.glissanki.domain.usecase

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * JVM unit tests for [validateVacationWindow] (report §2.1 item 5 — vacation window input
 * validation, M21). Since M30 (report §6) the function takes [LocalDate]s directly — parsing
 * now happens once at the [com.glissanki.data.settings.SettingsRepository] read boundary, so a
 * malformed-date-string case is no longer representable here.
 */
class VacationWindowValidationTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val end = LocalDate.of(2026, 7, 10)

    @Test fun `both dates null is valid`() {
        assertTrue(validateVacationWindow(null, null) is VacationWindowValidation.Valid)
    }

    @Test fun `only start set is valid`() {
        // Partial input mid-picker-flow (end not chosen yet) must not be flagged an error.
        assertTrue(validateVacationWindow(start, null) is VacationWindowValidation.Valid)
    }

    @Test fun `only end set is valid`() {
        assertTrue(validateVacationWindow(null, end) is VacationWindowValidation.Valid)
    }

    @Test fun `start before end is valid`() {
        assertTrue(validateVacationWindow(start, end) is VacationWindowValidation.Valid)
    }

    @Test fun `start equal to end is valid`() {
        assertTrue(validateVacationWindow(start, start) is VacationWindowValidation.Valid)
    }

    @Test fun `start after end is invalid`() {
        val result = validateVacationWindow(end, start)
        assertTrue(result is VacationWindowValidation.Invalid)
    }
}
