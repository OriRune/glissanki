package com.glissanki.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY

/**
 * ViewModel for the onboarding wizard.
 *
 * Draft state (the user's in-progress selections) is owned by [OnboardingScreen] as
 * local Compose state so navigation between wizard steps doesn't touch the repo.
 * This ViewModel only persists data when the user finishes or skips.
 *
 * [complete] writes all four setting groups and then sets [onboardingComplete = true].
 * [skip]     writes only [onboardingComplete = true]; defaults from [Settings.DEFAULT]
 *            remain in DataStore since they were never overwritten.
 *
 * Both methods launch on [viewModelScope] — they complete asynchronously, but the
 * [Settings] Flow re-emits after each write, causing [com.glissanki.GlissankiApp]
 * to reactively transition to the main app shell.
 */
class OnboardingViewModel(private val repo: SettingsRepository) : ViewModel() {

    /**
     * Persist all onboarding selections and mark onboarding complete.
     * [onboardingComplete] is written **last** so the UI only transitions after
     * all settings are durably saved.
     */
    fun complete(
        practiceDays: Set<DayOfWeek>,
        sessionLengthMinutes: Int,
        maxSessionsPerDay: Int,
        notificationsEnabled: Boolean,
        notificationHour: Int,
        notificationMinute: Int,
        userInstruments: List<String> = emptyList(),
    ) {
        viewModelScope.launch {
            repo.setPracticeDays(practiceDays)
            repo.setSessionLength(sessionLengthMinutes)
            repo.setMaxSessions(maxSessionsPerDay)
            repo.setNotificationsEnabled(notificationsEnabled)
            repo.setNotificationTime(notificationHour, notificationMinute)
            repo.setUserInstruments(userInstruments)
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
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                OnboardingViewModel(app.container.settingsRepository)
            }
        }
    }
}
