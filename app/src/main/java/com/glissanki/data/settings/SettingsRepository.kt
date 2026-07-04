package com.glissanki.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.glissanki.data.settings.PreferenceKeys.DAILY_TIME_BUDGET_MINUTES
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
import com.glissanki.data.settings.PreferenceKeys.POST_EVENT_RESOLVED_SETLIST_IDS
import com.glissanki.data.settings.PreferenceKeys.PRACTICE_DAYS
import com.glissanki.data.settings.PreferenceKeys.REPERTOIRE_SORT_MODE
import com.glissanki.data.settings.PreferenceKeys.RUNNING_SHORT_BUDGET_MINUTES
import com.glissanki.data.settings.PreferenceKeys.RUNNING_SHORT_DATE
import com.glissanki.data.settings.PreferenceKeys.SCHEDULER_ENGINE
import com.glissanki.data.settings.PreferenceKeys.SESSION_LENGTH_MINUTES
import com.glissanki.data.settings.PreferenceKeys.THEME_MODE
import com.glissanki.data.settings.PreferenceKeys.USER_INSTRUMENTS
import com.glissanki.data.settings.PreferenceKeys.VACATION_END_DATE
import com.glissanki.data.settings.PreferenceKeys.VACATION_MODE_ENABLED
import com.glissanki.data.settings.PreferenceKeys.VACATION_START_DATE
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.SchedulerEngine
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.repository.RunningShortBudget
import com.glissanki.domain.repository.SettingsRepository as DomainSettingsRepository
import com.glissanki.ui.theme.DEFAULT_PALETTE_ID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Delimiter for [PreferenceKeys.USER_INSTRUMENTS] (M29, report §3.3). The ASCII Unit Separator
 * control character cannot appear in a user-typed instrument name, unlike a comma. See
 * [SettingsRepository.parseInstruments].
 */
private const val INSTRUMENT_DELIMITER = ""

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
) : DomainSettingsRepository {

    /**
     * Observes all settings as a single snapshot. Missing keys resolve to the
     * defaults declared in [Settings.DEFAULT].
     */
    override val settings: Flow<Settings> = dataStore.data.map { prefs ->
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
            vacationStartDate      = parseVacationDate(prefs[VACATION_START_DATE]),
            vacationEndDate        = parseVacationDate(prefs[VACATION_END_DATE]),
            onboardingComplete     = prefs[ONBOARDING_COMPLETE]      ?: defaults.onboardingComplete,
            developerModeEnabled   = prefs[DEVELOPER_MODE_ENABLED]   ?: defaults.developerModeEnabled,
            debugLoggingEnabled    = prefs[DEBUG_LOGGING_ENABLED]    ?: defaults.debugLoggingEnabled,
            repertoireSortMode     = RepertoireSortMode.fromName(prefs[REPERTOIRE_SORT_MODE]),
            masteryIndicatorStyle  = MasteryIndicatorStyle.fromName(prefs[MASTERY_INDICATOR_STYLE]),
            optionalReviewsEnabled = prefs[OPTIONAL_REVIEWS_ENABLED] ?: defaults.optionalReviewsEnabled,
            userInstruments        = parseInstruments(prefs[USER_INSTRUMENTS]) ?: defaults.userInstruments,
            schedulerEngine        = SchedulerEngine.fromName(prefs[SCHEDULER_ENGINE]),
            dailyTimeBudgetMinutes = prefs[DAILY_TIME_BUDGET_MINUTES]
                ?: ((prefs[MAX_SESSIONS_PER_DAY] ?: defaults.maxSessionsPerDay) *
                    (prefs[SESSION_LENGTH_MINUTES] ?: defaults.sessionLengthMinutes)),
        )
    }

    /**
     * Non-null while a same-day "Running short today" shrink (M34) is active. Read directly by
     * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase], which compares
     * [RunningShortBudget.date] against its own injected `today()`.
     */
    override val runningShortBudget: Flow<RunningShortBudget?> = dataStore.data.map { prefs ->
        val date = prefs[RUNNING_SHORT_DATE]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val minutes = prefs[RUNNING_SHORT_BUDGET_MINUTES]
        if (date != null && minutes != null) RunningShortBudget(date, minutes) else null
    }

    /**
     * Setlist ids whose post-event prompt (M36b — "your recital passed") has been resolved via
     * "Keep in rotation". Device-local, like [ONBOARDING_COMPLETE]: deliberately excluded from
     * backup restore (see [applyImportedSettings]), so a restored device re-prompts once.
     */
    val postEventResolvedSetlistIds: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[POST_EVENT_RESOLVED_SETLIST_IDS] ?: emptySet()
    }

    /** Marks [setlistId]'s post-event prompt resolved so it stops re-prompting. Not scheduling-related. */
    suspend fun addPostEventResolvedSetlistId(setlistId: String) {
        dataStore.edit { prefs ->
            prefs[POST_EVENT_RESOLVED_SETLIST_IDS] = (prefs[POST_EVENT_RESOLVED_SETLIST_IDS] ?: emptySet()) + setlistId
        }
    }

    /**
     * Parses the stored [USER_INSTRUMENTS] value. Values written by [setUserInstruments] since
     * M29 use [INSTRUMENT_DELIMITER] (report §3.3 — a comma-joined instrument name containing a
     * literal comma used to round-trip as two entries); a value still on disk from before this
     * change contains no [INSTRUMENT_DELIMITER], so it falls back to the legacy comma-split. The
     * next write re-persists it in the new format.
     */
    private fun parseInstruments(raw: String?): List<String>? {
        if (raw == null) return null
        val delimiter = if (raw.contains(INSTRUMENT_DELIMITER)) INSTRUMENT_DELIMITER else ","
        return raw.split(delimiter).map { it.trim() }.filter { it.isNotBlank() }
    }

    /**
     * Parses a stored vacation-date preference to [LocalDate] (M30, report §6 — was a raw
     * `String?` re-parsed by every consumer). An unparseable stored value degrades to `null`
     * ("no vacation set") rather than crashing, consistent with M29's fail-safe-parsing theme.
     */
    private fun parseVacationDate(raw: String?): LocalDate? =
        raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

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

    /**
     * Applies [delta] to the value currently in the DataStore, not a caller-supplied snapshot.
     * [DataStore.edit] serializes concurrent transform blocks against the same file, so two
     * rapid stepper taps each read the *other's* already-written value instead of racing on a
     * stale read (report §4.2: fast double-taps used to net +delta once instead of twice).
     */
    suspend fun incrementSessionLength(delta: Int, min: Int, max: Int) {
        dataStore.edit { prefs ->
            val current = prefs[SESSION_LENGTH_MINUTES] ?: Settings.DEFAULT.sessionLengthMinutes
            prefs[SESSION_LENGTH_MINUTES] = (current + delta).coerceIn(min, max)
        }
        onDataChanged()
    }

    /** See [incrementSessionLength] — same atomic-read-modify-write pattern. */
    suspend fun incrementMaxSessions(delta: Int, min: Int, max: Int) {
        dataStore.edit { prefs ->
            val current = prefs[MAX_SESSIONS_PER_DAY] ?: Settings.DEFAULT.maxSessionsPerDay
            prefs[MAX_SESSIONS_PER_DAY] = (current + delta).coerceIn(min, max)
        }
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

    /** Persists vacation date range. Pass null for either date to clear it. */
    suspend fun setVacationDates(startDate: LocalDate?, endDate: LocalDate?) {
        dataStore.edit { prefs ->
            if (startDate != null) prefs[VACATION_START_DATE] = startDate.toString()
            else prefs.remove(VACATION_START_DATE)

            if (endDate != null) prefs[VACATION_END_DATE] = endDate.toString()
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
     * Switches the live scheduling engine (M33, Developer Mode A/B toggle). Calls
     * [onDataChanged] so today's schedule is immediately recalculated under the newly selected
     * engine rather than waiting for the next unrelated write.
     */
    suspend fun setSchedulerEngine(engine: SchedulerEngine) {
        dataStore.edit { prefs -> prefs[SCHEDULER_ENGINE] = engine.name }
        onDataChanged()
    }

    /**
     * Enables or disables auto-filling empty practice slots with not-due songs.
     * Calls [onDataChanged] so today's schedule immediately reflects the toggle.
     */
    suspend fun setOptionalReviewsEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[OPTIONAL_REVIEWS_ENABLED] = enabled }
        onDataChanged()
    }

    suspend fun setDailyTimeBudget(minutes: Int) {
        dataStore.edit { prefs -> prefs[DAILY_TIME_BUDGET_MINUTES] = minutes }
        onDataChanged()
    }

    /** See [incrementSessionLength] — same atomic-read-modify-write pattern. */
    suspend fun incrementDailyTimeBudget(delta: Int, min: Int, max: Int) {
        dataStore.edit { prefs ->
            val current = prefs[DAILY_TIME_BUDGET_MINUTES] ?: Settings.DEFAULT.dailyTimeBudgetMinutes
            prefs[DAILY_TIME_BUDGET_MINUTES] = (current + delta).coerceIn(min, max)
        }
        onDataChanged()
    }

    /**
     * Records a same-day budget shrink ("Running short today", M34). Triggers
     * [onDataChanged] so today's schedule immediately drops lowest-priority items.
     */
    suspend fun setRunningShortBudget(date: LocalDate, minutes: Int) {
        dataStore.edit { prefs ->
            prefs[RUNNING_SHORT_DATE] = date.toString()
            prefs[RUNNING_SHORT_BUDGET_MINUTES] = minutes
        }
        onDataChanged()
    }

    /** Clears the "Running short today" shrink (undo), restoring the full daily budget. */
    suspend fun clearRunningShortBudget() {
        dataStore.edit { prefs ->
            prefs.remove(RUNNING_SHORT_DATE)
            prefs.remove(RUNNING_SHORT_BUDGET_MINUTES)
        }
        onDataChanged()
    }

    /**
     * Persists the user's instrument list from onboarding or settings.
     * Stored delimited by [INSTRUMENT_DELIMITER] (M29 — a comma-joined instrument name
     * containing a literal comma used to round-trip as two instruments; see [parseInstruments]).
     * Not scheduling-related; no recalculation needed.
     */
    suspend fun setUserInstruments(instruments: List<String>) {
        dataStore.edit { prefs ->
            prefs[USER_INSTRUMENTS] = instruments.joinToString(INSTRUMENT_DELIMITER)
        }
    }

    /**
     * Restores every backup-covered setting in a single [DataStore.edit] write and
     * deliberately does NOT call [onDataChanged].
     *
     * Used by backup import ([com.glissanki.data.repository.BackupRepository.importBackup]),
     * which triggers exactly one recalculation itself after this returns — going through the
     * individual `setX` methods instead would fire a recalculation per notifying setter.
     * [ONBOARDING_COMPLETE] is intentionally left untouched: a device that can perform an import
     * has already completed onboarding.
     */
    suspend fun applyImportedSettings(
        practiceDays: Set<DayOfWeek>,
        sessionLengthMinutes: Int,
        maxSessionsPerDay: Int,
        notificationsEnabled: Boolean,
        notificationHour: Int,
        notificationMinute: Int,
        themeMode: ThemeMode,
        paletteId: String,
        vacationModeEnabled: Boolean,
        vacationStartDate: LocalDate?,
        vacationEndDate: LocalDate?,
        developerModeEnabled: Boolean,
        debugLoggingEnabled: Boolean,
        repertoireSortMode: RepertoireSortMode,
        masteryIndicatorStyle: MasteryIndicatorStyle,
        optionalReviewsEnabled: Boolean,
        userInstruments: List<String>,
        schedulerEngine: SchedulerEngine = SchedulerEngine.ADAPTIVE,
        dailyTimeBudgetMinutes: Int = maxSessionsPerDay * sessionLengthMinutes,
    ) {
        dataStore.edit { prefs ->
            prefs[PRACTICE_DAYS] = practiceDays.joinToString(",") { it.name }
            prefs[SESSION_LENGTH_MINUTES] = sessionLengthMinutes
            prefs[MAX_SESSIONS_PER_DAY] = maxSessionsPerDay
            prefs[NOTIFICATIONS_ENABLED] = notificationsEnabled
            prefs[NOTIFICATION_TIME_HOUR] = notificationHour
            prefs[NOTIFICATION_TIME_MINUTE] = notificationMinute
            prefs[THEME_MODE] = themeMode.name
            prefs[PALETTE_ID] = paletteId
            prefs[VACATION_MODE_ENABLED] = vacationModeEnabled
            if (vacationStartDate != null) prefs[VACATION_START_DATE] = vacationStartDate.toString()
            else prefs.remove(VACATION_START_DATE)
            if (vacationEndDate != null) prefs[VACATION_END_DATE] = vacationEndDate.toString()
            else prefs.remove(VACATION_END_DATE)
            prefs[DEVELOPER_MODE_ENABLED] = developerModeEnabled
            prefs[DEBUG_LOGGING_ENABLED] = debugLoggingEnabled
            prefs[REPERTOIRE_SORT_MODE] = repertoireSortMode.name
            prefs[MASTERY_INDICATOR_STYLE] = masteryIndicatorStyle.name
            prefs[OPTIONAL_REVIEWS_ENABLED] = optionalReviewsEnabled
            prefs[USER_INSTRUMENTS] = userInstruments.joinToString(INSTRUMENT_DELIMITER)
            prefs[SCHEDULER_ENGINE] = schedulerEngine.name
            prefs[DAILY_TIME_BUDGET_MINUTES] = dailyTimeBudgetMinutes
        }
        // Deliberately no onDataChanged() call — the caller (BackupRepository.importBackup)
        // triggers exactly one recalculation itself after all data + settings are restored.
    }
}
