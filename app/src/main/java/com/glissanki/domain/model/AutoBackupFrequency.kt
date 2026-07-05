package com.glissanki.domain.model

/**
 * How often the auto-backup WorkManager job ([com.glissanki.work.AutoBackupWorker], M40 step 4)
 * runs, once the user has chosen a destination folder (see
 * [com.glissanki.data.settings.SettingsRepository.autoBackupFolderUri]). Persisted to DataStore
 * as the enum name string, mirroring [ThemeMode]/[SchedulerEngine].
 */
enum class AutoBackupFrequency {
    DAILY,
    WEEKLY;

    companion object {
        /** Parses a DataStore-persisted name, defaulting to [DAILY] for null/unrecognised values. */
        fun fromName(name: String?): AutoBackupFrequency =
            entries.firstOrNull { it.name == name } ?: DAILY
    }
}
