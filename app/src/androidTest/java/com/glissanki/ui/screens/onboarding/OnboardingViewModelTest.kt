package com.glissanki.ui.screens.onboarding

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.DayOfWeek

/**
 * Instrumented tests for [OnboardingViewModel] (M27 — State Preservation Sweep).
 *
 * Uses a real temp-file `DataStore`-backed [SettingsRepository] (same harness as
 * [com.glissanki.data.repository.DeveloperRepositoryTest]). [OnboardingViewModel.complete] uses
 * `viewModelScope`, so [Dispatchers.setMain] swaps in a [StandardTestDispatcher]. Its completion is
 * awaited via a genuine suspend (`settingsRepo.settings.first { it.onboardingComplete }`) rather
 * than `advanceUntilIdle()` — DataStore's writes hop to a real background thread, and
 * `advanceUntilIdle()` only drains whatever is already queued at the moment it's called, so it
 * can't be relied on to wait for that real (non-virtual) I/O to land.
 *
 * Process-death survival is proven by constructing a **second, independent** VM instance from
 * the **same** [SavedStateHandle] the first instance wrote to — exactly what happens when Android
 * recreates a killed process from the retained saved-instance-state Bundle.
 *
 * Every VM built via [newVm] is registered in [viewModelStore] and cleared in [tearDown] — a real
 * `ViewModel`'s `viewModelScope` otherwise keeps running past the end of the test.
 */
@RunWith(AndroidJUnit4::class)
class OnboardingViewModelTest {

    private lateinit var settingsRepo: SettingsRepository
    private var vmCounter = 0
    private val mainDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val testScope = TestScope(UnconfinedTestDispatcher())
        val dsFile = File(context.cacheDir, "onboarding_vm_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }
        settingsRepo = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    private fun newVm(handle: SavedStateHandle = SavedStateHandle()): OnboardingViewModel =
        OnboardingViewModel(settingsRepo, handle).also { viewModelStore.put("vm-${vmCounter++}", it) }

    // ─────────────────────────────────────────────────────────────────────────
    // Setters / toggles
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun setters_updateDraftFlows() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.setSessionLength(45)
        vm.setMaxSessions(3)
        vm.setNotificationsEnabled(true)
        vm.setNotificationTime(20, 30)

        assertEquals(45, vm.sessionLength.value)
        assertEquals(3, vm.maxSessions.value)
        assertTrue(vm.notificationsEnabled.value)
        assertEquals(20, vm.notifHour.value)
        assertEquals(30, vm.notifMinute.value)
    }

    @Test
    fun togglePracticeDay_addsAndRemoves() = runTest(mainDispatcher) {
        val vm = newVm()
        // All 7 days are selected by default.
        assertTrue(DayOfWeek.MONDAY.value in vm.practiceDays.value)

        vm.togglePracticeDay(DayOfWeek.MONDAY)
        assertFalse(DayOfWeek.MONDAY.value in vm.practiceDays.value)

        // A second, immediately-following toggle must see the FIRST toggle's result (not a stale
        // pre-toggle snapshot) — practiceDays is a direct SavedStateHandle-backed flow, not a
        // separately-collected derived flow, so no dispatch is needed between writes.
        vm.togglePracticeDay(DayOfWeek.TUESDAY)
        assertFalse(DayOfWeek.MONDAY.value in vm.practiceDays.value)
        assertFalse(DayOfWeek.TUESDAY.value in vm.practiceDays.value)

        vm.togglePracticeDay(DayOfWeek.MONDAY)
        assertTrue(DayOfWeek.MONDAY.value in vm.practiceDays.value)
        assertFalse(DayOfWeek.TUESDAY.value in vm.practiceDays.value)
    }

    @Test
    fun instrumentToggles_addAndRemove() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.toggleInstrument("Piano")
        assertTrue("Piano" in vm.selectedInstruments.value)

        vm.addCustomInstrument("  Kazoo  ")
        assertTrue("Kazoo" in vm.selectedInstruments.value)

        vm.addCustomInstrument("") // blank input is ignored
        assertEquals(2, vm.selectedInstruments.value.size)

        vm.removeInstrument("Piano")
        assertFalse("Piano" in vm.selectedInstruments.value)
        assertTrue("Kazoo" in vm.selectedInstruments.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Step navigation
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun stepNavigation_clampsAtBounds() = runTest(mainDispatcher) {
        val vm = newVm()
        assertEquals(0, vm.step.value)

        vm.prevStep()
        assertEquals(0, vm.step.value) // clamped, can't go below 0

        repeat(OnboardingViewModel.TOTAL_STEPS + 3) { vm.nextStep() }
        assertEquals(OnboardingViewModel.TOTAL_STEPS, vm.step.value) // clamped at max

        vm.prevStep()
        assertEquals(OnboardingViewModel.TOTAL_STEPS - 1, vm.step.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Process-death survival
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun draftsSurviveAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(handle)
        vm1.nextStep()
        vm1.nextStep()
        vm1.setSessionLength(50)
        vm1.setMaxSessions(4)
        vm1.setNotificationsEnabled(true)
        vm1.setNotificationTime(7, 15)
        vm1.togglePracticeDay(DayOfWeek.SATURDAY)
        vm1.togglePracticeDay(DayOfWeek.SUNDAY)
        vm1.toggleInstrument("Violin")
        vm1.addCustomInstrument("Theremin")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(handle)

        assertEquals(2, vm2.step.value)
        assertEquals(50, vm2.sessionLength.value)
        assertEquals(4, vm2.maxSessions.value)
        assertTrue(vm2.notificationsEnabled.value)
        assertEquals(7, vm2.notifHour.value)
        assertEquals(15, vm2.notifMinute.value)
        assertFalse(DayOfWeek.SATURDAY.value in vm2.practiceDays.value)
        assertFalse(DayOfWeek.SUNDAY.value in vm2.practiceDays.value)
        assertTrue("Violin" in vm2.selectedInstruments.value)
        assertTrue("Theremin" in vm2.selectedInstruments.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // complete()
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun complete_persistsCurrentDraftValuesToSettingsRepository() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.setSessionLength(60)
        vm.setMaxSessions(2)
        vm.setNotificationsEnabled(true)
        vm.setNotificationTime(9, 45)
        vm.togglePracticeDay(DayOfWeek.MONDAY)
        vm.toggleInstrument("Cello")

        vm.complete()
        // complete() writes onboardingComplete LAST (after all other settings), so waiting for it
        // via a genuine suspend guarantees every prior write has also landed — advanceUntilIdle()
        // alone doesn't wait for DataStore's real (non-virtual) background file I/O to finish.
        val settings = settingsRepo.settings.first { it.onboardingComplete }
        assertEquals(60, settings.sessionLengthMinutes)
        assertEquals(2, settings.maxSessionsPerDay)
        assertTrue(settings.notificationsEnabled)
        assertEquals(9, settings.notificationHour)
        assertEquals(45, settings.notificationMinute)
        assertFalse(DayOfWeek.MONDAY in settings.practiceDays)
        assertTrue("Cello" in settings.userInstruments)
        assertTrue(settings.onboardingComplete)
    }
}
