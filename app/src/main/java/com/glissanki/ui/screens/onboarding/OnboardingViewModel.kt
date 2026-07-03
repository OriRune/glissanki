package com.glissanki.ui.screens.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Settings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.DayOfWeek

/**
 * ViewModel for the onboarding wizard.
 *
 * Draft state (the user's in-progress selections, and the current step index) is owned
 * **here**, backed by [savedStateHandle] (report §4.1, M27), so it survives both configuration
 * changes and process death — [OnboardingScreen] holds no local draft state of its own.
 * Nothing is persisted to [SettingsRepository] until the user finishes ([complete]) or skips
 * ([skip]).
 *
 * [complete] writes all four setting groups and then sets [onboardingComplete = true].
 * [skip]     writes only [onboardingComplete = true]; defaults from [Settings.DEFAULT]
 *            remain in DataStore since they were never overwritten.
 *
 * Both methods launch on [viewModelScope] — they complete asynchronously, but the
 * [Settings] Flow re-emits after each write, causing [com.glissanki.GlissankiApp]
 * to reactively transition to the main app shell.
 */
class OnboardingViewModel(
    private val repo: SettingsRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    // ── Wizard step ─────────────────────────────────────────────────────────────

    val step: StateFlow<Int> = savedStateHandle.getStateFlow(KEY_STEP, 0)

    fun nextStep() {
        savedStateHandle[KEY_STEP] = (step.value + 1).coerceAtMost(TOTAL_STEPS)
    }

    fun prevStep() {
        savedStateHandle[KEY_STEP] = (step.value - 1).coerceAtLeast(0)
    }

    // ── Draft state (SavedStateHandle-backed — survives rotation and process death) ────────────

    val sessionLength: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_SESSION_LENGTH, Settings.DEFAULT.sessionLengthMinutes)
    val maxSessions: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_MAX_SESSIONS, Settings.DEFAULT.maxSessionsPerDay)
    val notificationsEnabled: StateFlow<Boolean> =
        savedStateHandle.getStateFlow(KEY_NOTIFS_ENABLED, Settings.DEFAULT.notificationsEnabled)
    val notifHour: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_NOTIF_HOUR, Settings.DEFAULT.notificationHour)
    val notifMinute: StateFlow<Int> =
        savedStateHandle.getStateFlow(KEY_NOTIF_MINUTE, Settings.DEFAULT.notificationMinute)

    private val defaultDays = DayOfWeek.entries.map { it.value }.toIntArray()

    /**
     * The practice-days draft, stored as an `IntArray` of [DayOfWeek.getValue] ordinals (a
     * `SavedStateHandle`-native type) rather than `Set<DayOfWeek>` directly. Converting at the
     * point of use keeps this a direct, synchronously-updated handle-backed flow — unlike a
     * `.map { }.stateIn(...)` derived flow, which runs its own collector coroutine and could
     * observe a stale value for one dispatch cycle immediately after a write.
     */
    val practiceDays: StateFlow<IntArray> = savedStateHandle.getStateFlow(KEY_DAYS, defaultDays)

    val selectedInstruments: StateFlow<List<String>> =
        savedStateHandle.getStateFlow(KEY_INSTRUMENTS, arrayListOf())

    fun setSessionLength(value: Int) { savedStateHandle[KEY_SESSION_LENGTH] = value }
    fun setMaxSessions(value: Int) { savedStateHandle[KEY_MAX_SESSIONS] = value }
    fun setNotificationsEnabled(value: Boolean) { savedStateHandle[KEY_NOTIFS_ENABLED] = value }

    fun setNotificationTime(hour: Int, minute: Int) {
        savedStateHandle[KEY_NOTIF_HOUR] = hour
        savedStateHandle[KEY_NOTIF_MINUTE] = minute
    }

    fun togglePracticeDay(day: DayOfWeek) {
        val current = practiceDays.value.map { DayOfWeek.of(it) }.toSet()
        val updated = if (day in current) current - day else current + day
        savedStateHandle[KEY_DAYS] = updated.map { it.value }.toIntArray()
    }

    fun toggleInstrument(instrument: String) {
        val current = selectedInstruments.value
        val updated = if (instrument in current) current - instrument else current + instrument
        savedStateHandle[KEY_INSTRUMENTS] = ArrayList(updated)
    }

    fun addCustomInstrument(instrument: String) {
        val trimmed = instrument.trim()
        if (trimmed.isNotBlank() && trimmed !in selectedInstruments.value) {
            savedStateHandle[KEY_INSTRUMENTS] = ArrayList(selectedInstruments.value + trimmed)
        }
    }

    fun removeInstrument(instrument: String) {
        savedStateHandle[KEY_INSTRUMENTS] = ArrayList(selectedInstruments.value - instrument)
    }

    /**
     * Persist all onboarding selections and mark onboarding complete.
     * [onboardingComplete] is written **last** so the UI only transitions after
     * all settings are durably saved.
     */
    fun complete() {
        viewModelScope.launch {
            repo.setPracticeDays(practiceDays.value.map { DayOfWeek.of(it) }.toSet())
            repo.setSessionLength(sessionLength.value)
            repo.setMaxSessions(maxSessions.value)
            repo.setNotificationsEnabled(notificationsEnabled.value)
            repo.setNotificationTime(notifHour.value, notifMinute.value)
            repo.setUserInstruments(selectedInstruments.value)
            repo.setOnboardingComplete(true) // triggers UI transition
        }
    }

    /**
     * Skip onboarding entirely — mark complete without writing any settings so
     * [Settings.DEFAULT] values apply automatically.
     */
    fun skip() {
        viewModelScope.launch {
            repo.setOnboardingComplete(true)
        }
    }

    companion object {
        /** Wizard has steps 0..TOTAL_STEPS (the last is the summary/"Finish" step). */
        const val TOTAL_STEPS = 6

        private const val KEY_STEP = "step"
        private const val KEY_SESSION_LENGTH = "draft_sessionLength"
        private const val KEY_MAX_SESSIONS = "draft_maxSessions"
        private const val KEY_NOTIFS_ENABLED = "draft_notificationsEnabled"
        private const val KEY_NOTIF_HOUR = "draft_notifHour"
        private const val KEY_NOTIF_MINUTE = "draft_notifMinute"
        private const val KEY_DAYS = "draft_practiceDays"
        private const val KEY_INSTRUMENTS = "draft_selectedInstruments"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                OnboardingViewModel(app.container.settingsRepository, createSavedStateHandle())
            }
        }
    }
}
