package com.glissanki.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.glissanki.data.settings.PreferenceKeys.USER_INSTRUMENTS
import com.glissanki.data.settings.PreferenceKeys.VACATION_START_DATE
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.repository.RunningShortBudget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * JVM unit tests for [SettingsRepository].
 *
 * DataStore Preferences can be instantiated on the JVM using a temp file
 * via [PreferenceDataStoreFactory.create], so no Android instrumentation is needed.
 * A fresh [TemporaryFolder] is created for each test to ensure isolation.
 */
class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var repo: SettingsRepository
    private lateinit var dataStore: DataStore<Preferences>

    @Before
    fun setUp() {
        dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { tempFolder.newFile("test_settings.preferences_pb") },
        )
        repo = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        // TemporaryFolder @Rule cleans up automatically; nothing extra needed.
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Defaults
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `empty store emits default Settings`() = testScope.runTest {
        val settings = repo.settings.first()
        assertEquals(Settings.DEFAULT, settings)
    }

    @Test
    fun `default practice days are all seven days`() = testScope.runTest {
        val days = repo.settings.first().practiceDays
        assertEquals(DayOfWeek.entries.toSet(), days)
    }

    @Test
    fun `default session length is 25 minutes`() = testScope.runTest {
        assertEquals(25, repo.settings.first().sessionLengthMinutes)
    }

    @Test
    fun `default max sessions per day is 1`() = testScope.runTest {
        assertEquals(1, repo.settings.first().maxSessionsPerDay)
    }

    @Test
    fun `default daily time budget derives from maxSessionsPerDay times sessionLengthMinutes`() = testScope.runTest {
        assertEquals(25, repo.settings.first().dailyTimeBudgetMinutes)
    }

    @Test
    fun `default daily time budget stays behavior-neutral after only maxSessions changes`() = testScope.runTest {
        repo.setMaxSessions(3)
        assertEquals(75, repo.settings.first().dailyTimeBudgetMinutes)
    }

    @Test
    fun `running short budget is null by default`() = testScope.runTest {
        assertNull(repo.runningShortBudget.first())
    }

    @Test
    fun `default theme mode is SYSTEM`() = testScope.runTest {
        assertEquals(ThemeMode.SYSTEM, repo.settings.first().themeMode)
    }

    @Test
    fun `default notifications are disabled`() = testScope.runTest {
        assertEquals(false, repo.settings.first().notificationsEnabled)
    }

    @Test
    fun `default vacation start and end dates are null`() = testScope.runTest {
        val settings = repo.settings.first()
        assertNull(settings.vacationStartDate)
        assertNull(settings.vacationEndDate)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Round-trip: each setter persists and is readable back via the Flow
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `setPracticeDays round-trips correctly`() = testScope.runTest {
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        repo.setPracticeDays(days)
        assertEquals(days, repo.settings.first().practiceDays)
    }

    @Test
    fun `setSessionLength round-trips correctly`() = testScope.runTest {
        repo.setSessionLength(45)
        assertEquals(45, repo.settings.first().sessionLengthMinutes)
    }

    @Test
    fun `setMaxSessions round-trips correctly`() = testScope.runTest {
        repo.setMaxSessions(3)
        assertEquals(3, repo.settings.first().maxSessionsPerDay)
    }

    @Test
    fun `setDailyTimeBudget round-trips correctly`() = testScope.runTest {
        repo.setDailyTimeBudget(45)
        assertEquals(45, repo.settings.first().dailyTimeBudgetMinutes)
    }

    @Test
    fun `incrementDailyTimeBudget applies delta to the persisted value`() = testScope.runTest {
        repo.setDailyTimeBudget(30)
        repo.incrementDailyTimeBudget(5, min = 5, max = 600)
        assertEquals(35, repo.settings.first().dailyTimeBudgetMinutes)
    }

    @Test
    fun `incrementDailyTimeBudget clamps to min and max`() = testScope.runTest {
        repo.setDailyTimeBudget(5)
        repo.incrementDailyTimeBudget(-100, min = 5, max = 600)
        assertEquals(5, repo.settings.first().dailyTimeBudgetMinutes)
    }

    @Test
    fun `setRunningShortBudget round-trips date and minutes`() = testScope.runTest {
        val date = LocalDate.of(2026, 7, 3)
        repo.setRunningShortBudget(date, 20)
        val override = repo.runningShortBudget.first()
        assertEquals(RunningShortBudget(date, 20), override)
    }

    @Test
    fun `clearRunningShortBudget removes the override`() = testScope.runTest {
        repo.setRunningShortBudget(LocalDate.of(2026, 7, 3), 20)
        repo.clearRunningShortBudget()
        assertNull(repo.runningShortBudget.first())
    }

    @Test
    fun `setNotificationsEnabled true round-trips`() = testScope.runTest {
        repo.setNotificationsEnabled(true)
        assertTrue(repo.settings.first().notificationsEnabled)
    }

    @Test
    fun `setNotificationTime round-trips hour and minute`() = testScope.runTest {
        repo.setNotificationTime(hour = 8, minute = 30)
        val settings = repo.settings.first()
        assertEquals(8, settings.notificationHour)
        assertEquals(30, settings.notificationMinute)
    }

    @Test
    fun `setThemeMode DARK round-trips`() = testScope.runTest {
        repo.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, repo.settings.first().themeMode)
    }

    @Test
    fun `setThemeMode LIGHT round-trips`() = testScope.runTest {
        repo.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, repo.settings.first().themeMode)
    }

    @Test
    fun `setVacationMode true round-trips`() = testScope.runTest {
        repo.setVacationMode(true)
        assertTrue(repo.settings.first().vacationModeEnabled)
    }

    @Test
    fun `setDeveloperModeEnabled true round-trips`() = testScope.runTest {
        repo.setDeveloperModeEnabled(true)
        assertTrue(repo.settings.first().developerModeEnabled)
    }

    @Test
    fun `setOnboardingComplete true round-trips`() = testScope.runTest {
        repo.setOnboardingComplete(true)
        assertTrue(repo.settings.first().onboardingComplete)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Vacation dates — set and clear
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `setVacationDates persists ISO date strings`() = testScope.runTest {
        repo.setVacationDates(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 14))
        val settings = repo.settings.first()
        assertEquals(LocalDate.of(2026, 7, 1), settings.vacationStartDate)
        assertEquals(LocalDate.of(2026, 7, 14), settings.vacationEndDate)
    }

    @Test
    fun `corrupt stored vacation date parses to null instead of crashing`() = testScope.runTest {
        // M30, report §6: vacationStartDate is now LocalDate? parsed once at this read boundary —
        // a corrupt stored value must degrade to null, not throw.
        dataStore.edit { it[VACATION_START_DATE] = "not-a-date" }
        assertNull(repo.settings.first().vacationStartDate)
    }

    @Test
    fun `setVacationDates with null clears dates`() = testScope.runTest {
        repo.setVacationDates(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 14))
        repo.setVacationDates(null, null)
        val settings = repo.settings.first()
        assertNull(settings.vacationStartDate)
        assertNull(settings.vacationEndDate)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Practice days comma-list parsing edge cases
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `single practice day round-trips correctly`() = testScope.runTest {
        repo.setPracticeDays(setOf(DayOfWeek.SUNDAY))
        assertEquals(setOf(DayOfWeek.SUNDAY), repo.settings.first().practiceDays)
    }

    @Test
    fun `all seven days round-trip correctly`() = testScope.runTest {
        repo.setPracticeDays(DayOfWeek.entries.toSet())
        assertEquals(DayOfWeek.entries.toSet(), repo.settings.first().practiceDays)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // User instruments delimiter (M29, report §3.3)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `instrument name containing a comma round-trips as one entry`() = testScope.runTest {
        repo.setUserInstruments(listOf("Violin, Baroque", "Piano"))
        assertEquals(listOf("Violin, Baroque", "Piano"), repo.settings.first().userInstruments)
    }

    @Test
    fun `legacy comma-joined value still parses via fallback`() = testScope.runTest {
        // Simulates a value written before M29's delimiter change — no setter uses commas
        // anymore, so this writes the legacy format directly via the raw preference key to
        // prove the read-path fallback still works.
        dataStore.edit { it[USER_INSTRUMENTS] = "Violin,Piano,Guitar" }
        assertEquals(listOf("Violin", "Piano", "Guitar"), repo.settings.first().userInstruments)
    }

    @Test
    fun `clearing all instruments round-trips to an empty list`() = testScope.runTest {
        repo.setUserInstruments(listOf("Violin"))
        repo.setUserInstruments(emptyList())
        assertEquals(emptyList<String>(), repo.settings.first().userInstruments)
    }

    @Test
    fun `setting multiple values maintains each independently`() = testScope.runTest {
        repo.setSessionLength(60)
        repo.setThemeMode(ThemeMode.DARK)
        repo.setNotificationsEnabled(true)
        val settings = repo.settings.first()
        assertEquals(60, settings.sessionLengthMinutes)
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertTrue(settings.notificationsEnabled)
        // Unset values remain at their defaults
        assertEquals(Settings.DEFAULT.maxSessionsPerDay, settings.maxSessionsPerDay)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Post-event resolved setlist ids (M36b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `postEventResolvedSetlistIds is empty by default`() = testScope.runTest {
        assertEquals(emptySet<String>(), repo.postEventResolvedSetlistIds.first())
    }

    @Test
    fun `addPostEventResolvedSetlistId accumulates ids`() = testScope.runTest {
        repo.addPostEventResolvedSetlistId("setlist-1")
        repo.addPostEventResolvedSetlistId("setlist-2")
        assertEquals(setOf("setlist-1", "setlist-2"), repo.postEventResolvedSetlistIds.first())
    }

    @Test
    fun `addPostEventResolvedSetlistId is idempotent for a repeated id`() = testScope.runTest {
        repo.addPostEventResolvedSetlistId("setlist-1")
        repo.addPostEventResolvedSetlistId("setlist-1")
        assertEquals(setOf("setlist-1"), repo.postEventResolvedSetlistIds.first())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Rest token forgiven dates (M39 step 2, redesigned — a durable set of forgiven gap dates
    // rather than a decaying weekly boolean; see RestTokenLogic's kdoc for the full rationale)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `restTokenForgivenDates is empty by default`() = testScope.runTest {
        assertEquals(emptySet<LocalDate>(), repo.settings.first().restTokenForgivenDates)
    }

    @Test
    fun `addRestTokenForgivenDate round-trips a single date`() = testScope.runTest {
        val date = LocalDate.of(2026, 6, 22)
        repo.addRestTokenForgivenDate(date)
        assertEquals(setOf(date), repo.settings.first().restTokenForgivenDates)
    }

    @Test
    fun `addRestTokenForgivenDate accumulates across multiple weeks rather than replacing`() = testScope.runTest {
        val first = LocalDate.of(2026, 6, 15)
        val second = LocalDate.of(2026, 6, 22)
        repo.addRestTokenForgivenDate(first)
        repo.addRestTokenForgivenDate(second)
        assertEquals(setOf(first, second), repo.settings.first().restTokenForgivenDates)
    }

    @Test
    fun `addRestTokenForgivenDate is idempotent for a repeated date`() = testScope.runTest {
        val date = LocalDate.of(2026, 6, 22)
        repo.addRestTokenForgivenDate(date)
        repo.addRestTokenForgivenDate(date)
        assertEquals(setOf(date), repo.settings.first().restTokenForgivenDates)
    }

    @Test
    fun `empty forgiven-dates set round-trips to empty after clearing has never happened`() = testScope.runTest {
        // No forgiven dates ever added — confirms the encode/decode path doesn't choke on an
        // absent preference key (distinguishing "never written" from "written as empty string").
        assertEquals(emptySet<LocalDate>(), repo.settings.first().restTokenForgivenDates)
    }
}
