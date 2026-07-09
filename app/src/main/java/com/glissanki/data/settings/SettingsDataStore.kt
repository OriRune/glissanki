package com.glissanki.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

/**
 * Extension property that creates (or returns) the singleton Preferences DataStore
 * for this Context. Only one instance per process is created.
 *
 * Usage: `context.settingsDataStore` — accessed in [AppContainer] to build
 * [SettingsRepository].
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Typed DataStore preference keys.
 *
 * Key names use snake_case to match the spec
 * (Glissanki_Technical_Architecture_Specification_v1.md §6).
 */
internal object PreferenceKeys {
    val ONBOARDING_COMPLETE      = booleanPreferencesKey("onboarding_complete")
    val PRACTICE_DAYS            = stringPreferencesKey("practice_days")
    val SESSION_LENGTH_MINUTES   = intPreferencesKey("session_length_minutes")
    val MAX_SESSIONS_PER_DAY     = intPreferencesKey("max_sessions_per_day")
    val NOTIFICATIONS_ENABLED    = booleanPreferencesKey("notifications_enabled")
    val NOTIFICATION_TIME_HOUR   = intPreferencesKey("notification_time_hour")
    val NOTIFICATION_TIME_MINUTE = intPreferencesKey("notification_time_minute")
    val THEME_MODE               = stringPreferencesKey("theme_mode")
    val VACATION_MODE_ENABLED    = booleanPreferencesKey("vacation_mode_enabled")
    val VACATION_START_DATE      = stringPreferencesKey("vacation_start_date")
    val VACATION_END_DATE        = stringPreferencesKey("vacation_end_date")
    val DEVELOPER_MODE_ENABLED   = booleanPreferencesKey("developer_mode_enabled")
    val DEBUG_LOGGING_ENABLED    = booleanPreferencesKey("debug_logging_enabled")
    val PALETTE_ID               = stringPreferencesKey("palette_id")
    val REPERTOIRE_SORT_MODE     = stringPreferencesKey("repertoire_sort_mode")
    val MASTERY_INDICATOR_STYLE  = stringPreferencesKey("mastery_indicator_style")
    val OPTIONAL_REVIEWS_ENABLED = booleanPreferencesKey("optional_reviews_enabled")
    val USER_INSTRUMENTS         = stringPreferencesKey("user_instruments")
    val SCHEDULER_ENGINE         = stringPreferencesKey("scheduler_engine")
    val DAILY_TIME_BUDGET_MINUTES = intPreferencesKey("daily_time_budget_minutes")
    val RUNNING_SHORT_DATE        = stringPreferencesKey("running_short_date")
    val RUNNING_SHORT_BUDGET_MINUTES = intPreferencesKey("running_short_budget_minutes")
    val POST_EVENT_RESOLVED_SETLIST_IDS = stringSetPreferencesKey("post_event_resolved_setlist_ids")
    val REST_TOKEN_FORGIVEN_DATES = stringPreferencesKey("rest_token_forgiven_dates")
    val AUTO_BACKUP_FOLDER_URI    = stringPreferencesKey("auto_backup_folder_uri")

    // Auto-backup scheduling + last-run status (M40 step 4).
    val AUTO_BACKUP_FREQUENCY               = stringPreferencesKey("auto_backup_frequency")
    val AUTO_BACKUP_KEEP_LAST_N              = intPreferencesKey("auto_backup_keep_last_n")
    val AUTO_BACKUP_LAST_STATUS_SUCCEEDED    = booleanPreferencesKey("auto_backup_last_status_succeeded")
    val AUTO_BACKUP_LAST_STATUS_TIMESTAMP    = stringPreferencesKey("auto_backup_last_status_timestamp")
    val AUTO_BACKUP_LAST_STATUS_REASON       = stringPreferencesKey("auto_backup_last_status_reason")

    /** Device-local toggle (M40 Step 7) — whether audio recordings are base64-embedded in the
     * backup JSON. See [SettingsRepository.includeRecordingsInBackup]'s KDoc. */
    val INCLUDE_RECORDINGS_IN_BACKUP = booleanPreferencesKey("include_recordings_in_backup")
}
