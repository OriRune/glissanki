package com.glissanki.data.timer

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.glissanki.domain.timer.SavedTimerState
import com.glissanki.domain.timer.TimerStatePersistence
import kotlinx.coroutines.flow.first

/** Preference DataStore backing the timer state snapshot. One file per process. */
val Context.timerStateDataStore: DataStore<Preferences> by preferencesDataStore(name = "timer_state")

private object Keys {
    val PHASE_NAME = stringPreferencesKey("phase_name")
    val END_AT_MILLIS = longPreferencesKey("end_at_millis")
    val REMAINING_SECONDS = intPreferencesKey("remaining_seconds")
    val TASK_ID = stringPreferencesKey("task_id")
    val SELECTED_SONG_ID = stringPreferencesKey("selected_song_id")
    val SELECTED_DURATION_MINUTES = intPreferencesKey("selected_duration_minutes")
    /** M41 step 8 — additive; absent in pre-M41 snapshots, defaulted in [load]. */
    val TASK_SONG_IDS = stringPreferencesKey("task_song_ids")
    val MAIN_DURATION_MINUTES = intPreferencesKey("main_duration_minutes")
}

/** Sentinel used for nullable String fields (DataStore Preferences has no nullable String key). */
private const val NONE = "__none__"

/**
 * Persists the active timer state to a Preferences DataStore so that process death
 * (rare with a foreground service, but possible under extreme memory pressure) does not
 * silently discard an in-progress session.
 *
 * [TimerController] calls [save] on each significant state transition and [clear] in
 * [resetToIdle]. On next launch [TimerController.init] calls [load]; if a snapshot is
 * found it restores the state (recomputing remaining for RUNNING/PREP from [endAtMillis],
 * or immediately completing if the target time has already passed).
 */
class DataStoreTimerStatePersistence(context: Context) : TimerStatePersistence {

    private val dataStore = context.timerStateDataStore

    override suspend fun save(snapshot: SavedTimerState) {
        dataStore.edit { prefs ->
            prefs[Keys.PHASE_NAME] = snapshot.phaseName
            prefs[Keys.END_AT_MILLIS] = snapshot.endAtMillis
            prefs[Keys.REMAINING_SECONDS] = snapshot.remainingSeconds
            prefs[Keys.TASK_ID] = snapshot.taskId ?: NONE
            prefs[Keys.SELECTED_SONG_ID] = snapshot.selectedSongId ?: NONE
            prefs[Keys.SELECTED_DURATION_MINUTES] = snapshot.selectedDurationMinutes
            prefs[Keys.TASK_SONG_IDS] = snapshot.taskSongIds.joinToString(",")
            prefs[Keys.MAIN_DURATION_MINUTES] = snapshot.mainDurationMinutes
        }
    }

    override suspend fun load(): SavedTimerState? {
        val prefs = dataStore.data.first()
        val phaseName = prefs[Keys.PHASE_NAME] ?: return null
        return SavedTimerState(
            phaseName = phaseName,
            endAtMillis = prefs[Keys.END_AT_MILLIS] ?: 0L,
            remainingSeconds = prefs[Keys.REMAINING_SECONDS] ?: 0,
            taskId = prefs[Keys.TASK_ID]?.takeIf { it != NONE },
            selectedSongId = prefs[Keys.SELECTED_SONG_ID]?.takeIf { it != NONE },
            selectedDurationMinutes = prefs[Keys.SELECTED_DURATION_MINUTES] ?: 25,
            // M41 step 8 — absent in pre-M41 snapshots; empty string (never persisted, but also
            // the "missing key" default) means "no song ids" same as an empty list would.
            taskSongIds = prefs[Keys.TASK_SONG_IDS]?.takeIf { it.isNotEmpty() }?.split(",") ?: emptyList(),
            mainDurationMinutes = prefs[Keys.MAIN_DURATION_MINUTES] ?: 0,
        )
    }

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }
}
