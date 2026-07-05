package com.glissanki.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_FOLDER_URI
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_FREQUENCY
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_KEEP_LAST_N
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_LAST_STATUS_REASON
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_LAST_STATUS_SUCCEEDED
import com.glissanki.data.settings.PreferenceKeys.AUTO_BACKUP_LAST_STATUS_TIMESTAMP
import com.glissanki.data.settings.PreferenceKeys.DAILY_TIME_BUDGET_MINUTES
import com.glissanki.data.settings.PreferenceKeys.DEBUG_LOGGING_ENABLED
import com.glissanki.data.settings.PreferenceKeys.DEVELOPER_MODE_ENABLED
import com.glissanki.data.settings.PreferenceKeys.INCLUDE_RECORDINGS_IN_BACKUP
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
import com.glissanki.data.settings.PreferenceKeys.REST_TOKEN_FORGIVEN_DATES
import com.glissanki.data.settings.PreferenceKeys.RUNNING_SHORT_BUDGET_MINUTES
import com.glissanki.data.settings.PreferenceKeys.RUNNING_SHORT_DATE
import com.glissanki.data.settings.PreferenceKeys.SCHEDULER_ENGINE
import com.glissanki.data.settings.PreferenceKeys.SESSION_LENGTH_MINUTES
import com.glissanki.data.settings.PreferenceKeys.THEME_MODE
import com.glissanki.data.settings.PreferenceKeys.USER_INSTRUMENTS
import com.glissanki.data.settings.PreferenceKeys.VACATION_END_DATE
import com.glissanki.data.settings.PreferenceKeys.VACATION_MODE_ENABLED
import com.glissanki.data.settings.PreferenceKeys.VACATION_START_DATE
import com.glissanki.domain.model.AutoBackupFrequency
import com.glissanki.domain.model.AutoBackupStatus
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.SchedulerEngine
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.repository.RunningShortBudget
import com.glissanki.domain.repository.SettingsRepository as DomainSettingsRepository
import com.glissanki.domain.usecase.RestTokenLogic
import com.glissanki.ui.theme.DEFAULT_PALETTE_ID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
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
            vacationStartDate      = parseOptionalDate(prefs[VACATION_START_DATE]),
            vacationEndDate        = parseOptionalDate(prefs[VACATION_END_DATE]),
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
            restTokenForgivenDates = parseForgivenDates(prefs[REST_TOKEN_FORGIVEN_DATES]),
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
     * Persisted tree URI (as a `String`) for the user-chosen auto-backup destination folder (M40
     * step 3 — plumbing only; the actual auto-backup writer is step 4). Null until the user picks a
     * folder via `ACTION_OPEN_DOCUMENT_TREE`. Device-local like [postEventResolvedSetlistIds] /
     * [ONBOARDING_COMPLETE]: deliberately excluded from backup import/export
     * ([applyImportedSettings]) — a SAF tree-URI permission grant is tied to this specific app
     * install and is not portable via JSON, so a restored device must have the user re-pick a
     * folder rather than inherit a URI string that would not actually be accessible.
     */
    val autoBackupFolderUri: Flow<String?> = dataStore.data.map { prefs -> prefs[AUTO_BACKUP_FOLDER_URI] }

    /**
     * Persists the user's chosen auto-backup destination folder tree URI (M40 step 3). The caller
     * is responsible for having already called `ContentResolver.takePersistableUriPermission` on
     * this URI before persisting it here — an un-persisted grant is lost on reboot. Pass null to
     * clear the setting (e.g. if the user wants to unset the folder).
     */
    suspend fun setAutoBackupFolderUri(uri: String?) {
        dataStore.edit { prefs ->
            if (uri != null) prefs[AUTO_BACKUP_FOLDER_URI] = uri
            else prefs.remove(AUTO_BACKUP_FOLDER_URI)
        }
    }

    /**
     * How often [com.glissanki.work.AutoBackupWorker] runs, once [autoBackupFolderUri] is set
     * (M40 step 4). Device-local like [autoBackupFolderUri] — deliberately excluded from
     * backup import/export for the same reason: it configures a device-specific SAF folder grant
     * that isn't itself portable, so there is nothing meaningful to restore this alongside.
     */
    val autoBackupFrequency: Flow<AutoBackupFrequency> = dataStore.data.map { prefs ->
        AutoBackupFrequency.fromName(prefs[AUTO_BACKUP_FREQUENCY])
    }

    suspend fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
        dataStore.edit { prefs -> prefs[AUTO_BACKUP_FREQUENCY] = frequency.name }
    }

    /**
     * Whether [com.glissanki.data.repository.BackupRepository.exportBackup] base64-embeds each
     * referenced `.m4a` recording file into the backup JSON (M40 Step 7, locked decision point
     * 7). Defaults to **false**, mirroring [autoBackupFolderUri]'s device-local convention —
     * deliberately excluded from the backup JSON itself ([applyImportedSettings] never touches
     * this key) since it configures how THIS device exports, not data to restore.
     *
     * NOTE: as of this milestone, only the toggle's persisted setting/UI exists — the actual
     * base64 payload-embedding behavior in [com.glissanki.data.repository.BackupRepository] is
     * deferred (explicitly flagged, per the locked decision's own escape hatch). Turning this on
     * currently has no effect on what [com.glissanki.data.repository.BackupRepository.exportBackup]
     * writes; only [com.glissanki.domain.model.PracticeLog.hasRecording] ever travels with a
     * backup today.
     */
    val includeRecordingsInBackup: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[INCLUDE_RECORDINGS_IN_BACKUP] ?: false
    }

    suspend fun setIncludeRecordingsInBackup(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[INCLUDE_RECORDINGS_IN_BACKUP] = enabled }
    }

    /** How many of the most recent auto-backup files [com.glissanki.work.AutoBackupWorker] keeps. */
    val autoBackupKeepLastN: Flow<Int> = dataStore.data.map { prefs ->
        prefs[AUTO_BACKUP_KEEP_LAST_N] ?: DEFAULT_AUTO_BACKUP_KEEP_LAST_N
    }

    suspend fun setAutoBackupKeepLastN(count: Int) {
        dataStore.edit { prefs -> prefs[AUTO_BACKUP_KEEP_LAST_N] = count }
    }

    /** See [incrementSessionLength] — same atomic read-modify-write pattern, for the keep-N stepper. */
    suspend fun incrementAutoBackupKeepLastN(delta: Int, min: Int, max: Int) {
        dataStore.edit { prefs ->
            val current = prefs[AUTO_BACKUP_KEEP_LAST_N] ?: DEFAULT_AUTO_BACKUP_KEEP_LAST_N
            prefs[AUTO_BACKUP_KEEP_LAST_N] = (current + delta).coerceIn(min, max)
        }
    }

    /**
     * Outcome of the most recent [com.glissanki.work.AutoBackupWorker] run, or null if it has
     * never run (no folder chosen yet, or the app was just installed). Surfaced directly in the
     * Settings "Auto-backup" subsection — see [AutoBackupStatus]'s kdoc for why this isn't a
     * transient notification instead.
     */
    val lastAutoBackupStatus: Flow<AutoBackupStatus?> = dataStore.data.map { prefs ->
        val succeeded = prefs[AUTO_BACKUP_LAST_STATUS_SUCCEEDED]
        val timestamp = prefs[AUTO_BACKUP_LAST_STATUS_TIMESTAMP]
            ?.let { runCatching { Instant.parse(it) }.getOrNull() }
        if (succeeded == null || timestamp == null) null
        else AutoBackupStatus(succeeded = succeeded, timestamp = timestamp, reason = prefs[AUTO_BACKUP_LAST_STATUS_REASON])
    }

    /**
     * Records the outcome of an [com.glissanki.work.AutoBackupWorker] run. Called by the worker
     * itself on both success and failure — never left unset so a failure is silent.
     */
    suspend fun setLastAutoBackupStatus(succeeded: Boolean, timestamp: Instant, reason: String? = null) {
        dataStore.edit { prefs ->
            prefs[AUTO_BACKUP_LAST_STATUS_SUCCEEDED] = succeeded
            prefs[AUTO_BACKUP_LAST_STATUS_TIMESTAMP] = timestamp.toString()
            if (reason != null) prefs[AUTO_BACKUP_LAST_STATUS_REASON] = reason
            else prefs.remove(AUTO_BACKUP_LAST_STATUS_REASON)
        }
    }

    /**
     * Permanently records [date] as a forgiven gap (M39 step 2, redesigned — see
     * [com.glissanki.domain.usecase.RestTokenLogic]'s kdoc for the full rationale): a rest token
     * was spent to forgive this specific missed scheduled day, and
     * [com.glissanki.domain.usecase.StreakCalculator.currentStreak] must treat it as neutral on
     * every future walk, forever — not just "this week". Appends to the existing set read from
     * the SAME [DataStore.edit] transaction (same atomic-read-modify-write pattern as
     * [addPostEventResolvedSetlistId]/[incrementSessionLength]), so concurrent callers (e.g. both
     * [com.glissanki.ui.screens.today.TodayViewModel] and
     * [com.glissanki.ui.screens.stats.StatsViewModel] independently detecting the same gap) merge
     * correctly instead of one clobbering the other's read. Idempotent: adding the same date twice
     * is a no-op in effect (it's a Set). Not scheduling-related — no [onDataChanged] call, same as
     * [setRepertoireSortMode]/[setMasteryIndicatorStyle].
     */
    suspend fun addRestTokenForgivenDate(date: LocalDate) {
        dataStore.edit { prefs ->
            val existing = parseForgivenDates(prefs[REST_TOKEN_FORGIVEN_DATES])
            prefs[REST_TOKEN_FORGIVEN_DATES] = (existing + date).joinToString(",") { it.toString() }
        }
    }

    /**
     * Detects whether a gap currently needs forgiving (via
     * [RestTokenLogic.findGapNeedingForgiveness]) and, if one is found and a token can still be
     * granted for its week (via [RestTokenLogic.canGrantTokenForWeek]), persists it via
     * [addRestTokenForgivenDate]. Returns the granted date, or null if nothing was eligible.
     *
     * Single shared home for the "detect + grant" sequence previously duplicated across
     * [com.glissanki.ui.screens.today.TodayViewModel]'s `streak` and
     * [com.glissanki.ui.screens.stats.StatsViewModel]'s `uiState` — both simply call this now.
     * Living here (rather than on [RestTokenLogic] itself) keeps [RestTokenLogic] a pure,
     * repository-free object (see its kdoc); this method is the one place that bridges that pure
     * detection logic to the actual persistence side effect.
     */
    suspend fun grantRestTokenIfEligible(
        practicedDates: Set<LocalDate>,
        practiceDays: Set<DayOfWeek>,
        today: LocalDate,
        vacationEnabled: Boolean,
        vacationStart: LocalDate?,
        vacationEnd: LocalDate?,
        existingForgivenDates: Set<LocalDate>,
    ): LocalDate? {
        val gap = RestTokenLogic.findGapNeedingForgiveness(
            practicedDates = practicedDates,
            practiceDays = practiceDays,
            today = today,
            vacationEnabled = vacationEnabled,
            vacationStart = vacationStart,
            vacationEnd = vacationEnd,
            existingForgivenDates = existingForgivenDates,
        ) ?: return null
        if (!RestTokenLogic.canGrantTokenForWeek(existingForgivenDates, RestTokenLogic.weekStartOf(gap))) return null
        addRestTokenForgivenDate(gap)
        return gap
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
     * Parses a stored ISO-date preference to [LocalDate] (M30, report §6 — was a raw
     * `String?` re-parsed by every consumer). An unparseable stored value degrades to `null`
     * rather than crashing, consistent with M29's fail-safe-parsing theme. Originally written for
     * the vacation date fields; the parsing logic is generic ISO-date-or-null, nothing
     * vacation-specific about it.
     */
    private fun parseOptionalDate(raw: String?): LocalDate? =
        raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /**
     * Parses [REST_TOKEN_FORGIVEN_DATES]'s comma-joined ISO-date-string encoding (M39 step 2,
     * redesigned) — mirrors [PRACTICE_DAYS]'s plain comma-split convention rather than
     * [USER_INSTRUMENTS]'s [INSTRUMENT_DELIMITER] one, since an ISO date string can never itself
     * contain a comma (unlike a free-typed instrument name). An individual date entry that fails
     * to parse (corrupt/unexpected stored value) is silently dropped rather than failing the whole
     * read, same fail-safe-parsing theme as [parseOptionalDate].
     */
    private fun parseForgivenDates(raw: String?): Set<LocalDate> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(",")
            .mapNotNull { entry -> runCatching { LocalDate.parse(entry.trim()) }.getOrNull() }
            .toSet()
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
     * has already completed onboarding. [REST_TOKEN_FORGIVEN_DATES] is likewise deliberately
     * left untouched (device-local, like [POST_EVENT_RESOLVED_SETLIST_IDS]) — a restored device
     * gets a fresh rest-token forgiveness history rather than inheriting the backup device's.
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

    companion object {
        /** Default keep-last-N count for auto-backup pruning (M40 step 4) until the user changes it. */
        const val DEFAULT_AUTO_BACKUP_KEEP_LAST_N = 5
    }
}
