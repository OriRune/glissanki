package com.glissanki.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.glissanki.data.settings.PreferenceKeys.DEBUG_LOGGING_ENABLED
import com.glissanki.data.settings.PreferenceKeys.DEVELOPER_MODE_ENABLED
import com.glissanki.data.settings.PreferenceKeys.MASTERY_INDICATOR_STYLE
import com.glissanki.data.settings.PreferenceKeys.MAX_SESSIONS_PER_DAY
import com.glissanki.data.settings.PreferenceKeys.NOTIFICATIONS_ENABLED
import com.glissanki.data.settings.PreferenceKeys.NOTIFICATION_TIME_HOUR
import com.glissanki.data.settings.PreferenceKeys.NOTIFICATION_TIME_MINUTE
import com.glissanki.data.settings.PreferenceKeys.ONBOARDING_COMPLETE
import com.glissanki.data.settings.PreferenceKeys.OPTIONAL_REVIEWS_ENABLED
import com.glissanki.data.settings.PreferenceKeys.PALETTE_ID
import com.glissanki.data.settings.PreferenceKeys.PRACTICE_DAYS
import com.glissanki.data.settings.PreferenceKeys.REPERTOIRE_SORT_MODE
import com.glissanki.data.settings.PreferenceKeys.SESSION_LENGTH_MINUTES
import com.glissanki.data.settings.PreferenceKeys.THEME_MODE
import com.glissanki.data.settings.PreferenceKeys.USER_INSTRUMENTS
import com.glissanki.data.settings.PreferenceKeys.VACATION_END_DATE
import com.glissanki.data.settings.PreferenceKeys.VACATION_MODE_ENABLED
import com.glissanki.data.settings.PreferenceKeys.VACATION_START_DATE
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.ui.theme.DEFAULT_PALETTE_ID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek

/**
 * Provides access to persisted app settings backed by DataStore Preferences.
 *
 * The [settings] Flow applies defaults for every key that is missing from the
 * store, so subscribers always receive a fully-populated [Settings] object even
 * on first launch before anything has been saved.
 *
 * Constructed with a [DataStore<Preferences>] so it is testable: tests can
 * inject a PreferenceDataStoreFactory.create(...) instance without touching disk
 * or Android context.
 *
 * Architecture note (spec §SettingsRepository): this class is responsible for
 * triggering schedule recalculation when relevant settings change. The scheduler
 * does not exist yet; see TODO(M5+) markers below.
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    /**
     * Called after any settings write that affects scheduling (practice days, session length,
     * max sessions, vacation mode/dates). Defaults to a no-op so existing tests compile unchanged.
     */
    private val onDataChanged: suspend () -> Unit = {},
) {

    /**
     * Observes all settings as a single snapshot. Missing keys resolve to the
     * defaults declared in [Settings.DEFAULT].
     */
    val settings: Flow<Settings> = dataStore.data.map { prefs ->
        val defaults = Settings.DEFAULT

        val practiceDaysRaw = prefs[PRACTICE_DAYS]
        val practiceDays = if (practiceDaysRaw.isNullOrBlank()) {
            defaults.practiceDays
        } else {
            practiceDaysRaw
                .split(",")
                .mapNotNull { name -> runCatching { DayOfWeek.valueOf(name.trim()) }.getOrNull() }
                .toSet()
                .ifEmpty { defaults.practiceDays }
        }

        Settings(
            practiceDays           = practiceDays,
            sessionLengthMinutes   = prefs[SESSION_LENGTH_MINUTES]   ?: defaults.sessionLengthMinutes,
            maxSessionsPerDay      = prefs[MAX_SESSIONS_PER_DAY]     ?: defaults.maxSessionsPerDay,
            notificationsEnabled   = prefs[NOTIFICATIONS_ENABLED]    ?: defaults.notificationsEnabled,
            notificationHour       = prefs[NOTIFICATION_TIME_HOUR]   ?: defaults.notificationHour,
            notificationMinute     = prefs[NOTIFICATION_TIME_MINUTE] ?: defaults.notificationMinute,
            themeMode              = ThemeMode.fromName(prefs[THEME_MODE]),
            paletteId              = prefs[PALETTE_ID]               ?: DEFAULT_PALETTE_ID,
            vacationModeEnabled    = prefs[VACATION_MODE_ENABLED]    ?: defaults.vacationModeEnabled,
            vacationStartDate      = prefs[VACATION_START_DATE],
            vacationEndDate        = prefs[VACATION_END_DATE],
            onboardingComplete     = prefs[ONBOARDING_COMPLETE]      ?: defaults.onboardingComplete,
            developerModeEnabled   = prefs[DEVELOPER_MODE_ENABLED]   ?: defaults.developerModeEnabled,
            debugLoggingEnabled    = prefs[DEBUG_LOGGING_ENABLED]    ?: defaults.debugLoggingEnabled,
            repertoireSortMode     = RepertoireSortMode.fromName(prefs[REPERTOIRE_SORT_MODE]),
            masteryIndicatorStyle  = MasteryIndicatorStyle.fromName(prefs[MASTERY_INDICATOR_STYLE]),
            optionalReviewsEnabled = prefs[OPTIONAL_REVIEWS_ENABLED] ?: defaults.optionalReviewsEnabled,
            userInstruments        = prefs[USER_INSTRUMENTS]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?: defaults.userInstruments,
        )
    }

    // -------------------------------------------------------------------------
    // Setters
    // -------------------------------------------------------------------------

    suspend fun setPracticeDays(days: Set<DayOfWeek>) {
        dataStore.edit { prefs ->
            prefs[PRACTICE_DAYS] = days.joinToString(",") { it.name }
        }
        onDataChanged()
    }

    suspend fun setSessionLength(minutes: Int) {
        dataStore.edit { prefs -> prefs[SESSION_LENGTH_MINUTES] = minutes }
        onDataChanged()
    }

    suspend fun setMaxSessions(maxPerDay: Int) {
        dataStore.edit { prefs -> prefs[MAX_SESSIONS_PER_DAY] = maxPerDay }
        onDataChanged()
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setNotificationTime(hour: Int, minute: Int) {
        dataStore.edit { prefs ->
            prefs[NOTIFICATION_TIME_HOUR]   = hour
            prefs[NOTIFICATION_TIME_MINUTE] = minute
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[THEME_MODE] = mode.name }
    }

    suspend fun setVacationMode(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[VACATION_MODE_ENABLED] = enabled }
        onDataChanged()
    }

    /**
     * Persists vacation date range. Pass null for either date to clear it.
     * Dates must be ISO 8601 strings ("yyyy-MM-dd") when non-null.
     */
    suspend fun setVacationDates(startDate: String?, endDate: String?) {
        dataStore.edit { prefs ->
            if (startDate != null) prefs[VACATION_START_DATE] = startDate
            else prefs.remove(VACATION_START_DATE)

            if (endDate != null) prefs[VACATION_END_DATE] = endDate
            else prefs.remove(VACATION_END_DATE)
        }
        onDataChanged()
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        dataStore.edit { prefs -> prefs[ONBOARDING_COMPLETE] = complete }
    }

    suspend fun setDeveloperModeEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[DEVELOPER_MODE_ENABLED] = enabled }
    }

    suspend fun setDebugLoggingEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[DEBUG_LOGGING_ENABLED] = enabled }
    }

    suspend fun setPaletteId(id: String) {
        dataStore.edit { prefs -> prefs[PALETTE_ID] = id }
    }

    suspend fun setRepertoireSortMode(mode: RepertoireSortMode) {
        dataStore.edit { prefs -> prefs[REPERTOIRE_SORT_MODE] = mode.name }
        // No onDataChanged() — sort mode does not affect scheduling.
    }

    suspend fun setMasteryIndicatorStyle(style: MasteryIndicatorStyle) {
        dataStore.edit { prefs -> prefs[MASTERY_INDICATOR_STYLE] = style.name }
        // No onDataChanged() — display-only setting.
    }

    /**
     * Enables or disables auto-filling empty practice slots with not-due songs.
     * Calls [onDataChanged] so today's schedule immediately reflects the toggle.
     */
    suspend fun setOptionalReviewsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[OPTIONAL_REVIEWS_ENABLED] = enabled }
        onDataChanged()
    }

    /**
     * Persists the user's instrument list from onboarding or settings.
     * Stored as a comma-delimited string. Not scheduling-related; no recalculation needed.
     */
    suspend fun setUserInstruments(instruments: List<String>) {
        dataStore.edit { prefs ->
            prefs[USER_INSTRUMENTS] = instruments.joinToString(",")
        }
    }
}
