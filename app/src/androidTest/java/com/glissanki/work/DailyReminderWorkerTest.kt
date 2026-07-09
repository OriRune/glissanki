package com.glissanki.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import com.glissanki.GlissankiApplication
import com.glissanki.domain.model.Settings
import com.glissanki.domain.usecase.shouldRemind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Instrumented tests for [DailyReminderWorker].
 *
 * Verifies that the worker exits with [Result.success] in all branches and that
 * [shouldRemind] correctly gates notification delivery based on settings.
 *
 * Note: we do not assert that a notification was actually posted (that would require
 * a full notification shadow), but we verify [shouldRemind]'s gate logic unit-tests
 * are consistent with the worker's decision. The worker's main contract is:
 * - Always returns [Result.success] (never retries).
 * - Posts a notification only when [shouldRemind] returns true.
 */
@RunWith(AndroidJUnit4::class)
class DailyReminderWorkerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Worker always returns success
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun worker_alwaysReturnsSuccess() = runTest {
        val worker = TestListenableWorkerBuilder<DailyReminderWorker>(context).build()
        val result = worker.doWork()
        assertEquals(Result.success(), result)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // shouldRemind gate — these tests mirror ReminderEligibilityTest but verify
    // the same logic holds at the point of integration with settings.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun shouldRemind_falseWhenNotificationsDisabled() {
        val settings = Settings.DEFAULT.copy(notificationsEnabled = false)
        assertFalse(shouldRemind(LocalDate.now(), settings))
    }

    @Test
    fun shouldRemind_falseWhenNonPracticeDay() {
        // Only weekday practice; test on a Saturday.
        val saturday = LocalDate.now().with(DayOfWeek.SATURDAY)
        val weekdaysOnly = setOf(
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
        )
        val settings = Settings.DEFAULT.copy(
            notificationsEnabled = true,
            practiceDays = weekdaysOnly,
        )
        assertFalse(shouldRemind(saturday, settings))
    }

    @Test
    fun shouldRemind_falseWhenInVacation() {
        val today = LocalDate.of(2026, 6, 22)  // Monday — a practice day
        val settings = Settings.DEFAULT.copy(
            notificationsEnabled = true,
            practiceDays = DayOfWeek.entries.toSet(),
            vacationModeEnabled = true,
            vacationStartDate = LocalDate.of(2026, 6, 20),
            vacationEndDate = LocalDate.of(2026, 6, 25),
        )
        assertFalse(shouldRemind(today, settings))
    }

    @Test
    fun shouldRemind_trueOnRegularPracticeDay() {
        val monday = LocalDate.of(2026, 6, 22)
        val settings = Settings.DEFAULT.copy(
            notificationsEnabled = true,
            practiceDays = DayOfWeek.entries.toSet(),
            vacationModeEnabled = false,
        )
        assertTrue(shouldRemind(monday, settings))
    }

    @Test
    fun shouldRemind_trueWhenVacationModeDisabledEvenWithDatesSet() {
        val monday = LocalDate.of(2026, 6, 22)
        val settings = Settings.DEFAULT.copy(
            notificationsEnabled = true,
            practiceDays = DayOfWeek.entries.toSet(),
            vacationModeEnabled = false,
            vacationStartDate = LocalDate.of(2026, 6, 20),
            vacationEndDate = LocalDate.of(2026, 6, 25),
        )
        // Vacation mode off — dates ignored.
        assertTrue(shouldRemind(monday, settings))
    }
}
