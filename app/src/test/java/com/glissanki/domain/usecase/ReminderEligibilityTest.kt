package com.glissanki.domain.usecase

import com.glissanki.domain.model.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * JVM unit tests for [ReminderEligibility] top-level functions [isVacationDay] and [shouldRemind].
 *
 * All dates use Monday 2026-06-22 as the reference "today". Practice days default to all seven
 * weekdays unless overridden. Vacation dates are [LocalDate]s (M30, report §6 — parsing now
 * happens once at the [com.glissanki.data.settings.SettingsRepository] read boundary, not here).
 */
class ReminderEligibilityTest {

    companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 6, 22)   // practice day in all-days config
        val SATURDAY: LocalDate = LocalDate.of(2026, 6, 27) // weekend

        private fun settings(
            notificationsEnabled: Boolean = true,
            practiceDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
            vacationModeEnabled: Boolean = false,
            vacationStartDate: LocalDate? = null,
            vacationEndDate: LocalDate? = null,
        ) = Settings.DEFAULT.copy(
            notificationsEnabled = notificationsEnabled,
            practiceDays = practiceDays,
            vacationModeEnabled = vacationModeEnabled,
            vacationStartDate = vacationStartDate,
            vacationEndDate = vacationEndDate,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // isVacationDay
    // ─────────────────────────────────────────────────────────────────────────

    @Test fun `isVacationDay false when vacation mode disabled`() {
        val s = settings(
            vacationModeEnabled = false,
            vacationStartDate = LocalDate.of(2026, 6, 20),
            vacationEndDate = LocalDate.of(2026, 6, 25),
        )
        assertFalse(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay false when dates null`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = null, vacationEndDate = null)
        assertFalse(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay false when start null`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = null, vacationEndDate = LocalDate.of(2026, 6, 25))
        assertFalse(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay false when end null`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 20), vacationEndDate = null)
        assertFalse(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay false when date is before window`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 23), vacationEndDate = LocalDate.of(2026, 6, 27))
        assertFalse(isVacationDay(MONDAY, s)) // MONDAY = 2026-06-22, before start 06-23
    }

    @Test fun `isVacationDay false when date is after window`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 18), vacationEndDate = LocalDate.of(2026, 6, 21))
        assertFalse(isVacationDay(MONDAY, s)) // MONDAY = 2026-06-22, after end 06-21
    }

    @Test fun `isVacationDay true when date is on start boundary`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 22), vacationEndDate = LocalDate.of(2026, 6, 25))
        assertTrue(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay true when date is on end boundary`() {
        val endDate = LocalDate.of(2026, 6, 27)
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 25), vacationEndDate = LocalDate.of(2026, 6, 27))
        assertTrue(isVacationDay(endDate, s))
    }

    @Test fun `isVacationDay true when date is inside window`() {
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 20), vacationEndDate = LocalDate.of(2026, 6, 25))
        assertTrue(isVacationDay(MONDAY, s))
    }

    @Test fun `isVacationDay reversed window is normalized instead of failing open`() {
        // M21 regression (report §2.1 item 5): start/end swapped must still register as
        // vacation for the inclusive span, not silently match no day at all.
        val s = settings(vacationModeEnabled = true, vacationStartDate = LocalDate.of(2026, 6, 25), vacationEndDate = LocalDate.of(2026, 6, 20))
        assertTrue(isVacationDay(MONDAY, s)) // MONDAY = 2026-06-22, inside the normalized 06-20..06-25 span
    }

    // ─────────────────────────────────────────────────────────────────────────
    // shouldRemind
    // ─────────────────────────────────────────────────────────────────────────

    @Test fun `shouldRemind false when notifications disabled`() {
        val s = settings(notificationsEnabled = false)
        assertFalse(shouldRemind(MONDAY, s))
    }

    @Test fun `shouldRemind false when date is not a practice weekday`() {
        val weekdaysOnly = setOf(
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
        )
        val s = settings(notificationsEnabled = true, practiceDays = weekdaysOnly)
        assertFalse(shouldRemind(SATURDAY, s)) // Saturday is not in weekdaysOnly
    }

    @Test fun `shouldRemind false when in vacation window`() {
        val s = settings(
            notificationsEnabled = true,
            vacationModeEnabled = true,
            vacationStartDate = LocalDate.of(2026, 6, 20),
            vacationEndDate = LocalDate.of(2026, 6, 25),
        )
        assertFalse(shouldRemind(MONDAY, s))
    }

    @Test fun `shouldRemind true on a regular practice day`() {
        val s = settings(notificationsEnabled = true)
        assertTrue(shouldRemind(MONDAY, s))
    }

    @Test fun `shouldRemind true on Saturday when Saturday is a practice day`() {
        val s = settings(notificationsEnabled = true, practiceDays = DayOfWeek.entries.toSet())
        assertTrue(shouldRemind(SATURDAY, s))
    }

    @Test fun `shouldRemind false on practice day that falls in vacation`() {
        // All days are practice days but Monday is in vacation.
        val s = settings(
            notificationsEnabled = true,
            practiceDays = DayOfWeek.entries.toSet(),
            vacationModeEnabled = true,
            vacationStartDate = LocalDate.of(2026, 6, 22),
            vacationEndDate = LocalDate.of(2026, 6, 28),
        )
        assertFalse(shouldRemind(MONDAY, s))
    }

    @Test fun `shouldRemind true when vacation mode disabled even with dates set`() {
        val s = settings(
            notificationsEnabled = true,
            vacationModeEnabled = false,
            vacationStartDate = LocalDate.of(2026, 6, 20),
            vacationEndDate = LocalDate.of(2026, 6, 25),
        )
        // Vacation mode is off — dates are ignored.
        assertTrue(shouldRemind(MONDAY, s))
    }
}
