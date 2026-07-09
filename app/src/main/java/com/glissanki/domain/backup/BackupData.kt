package com.glissanki.domain.backup

import kotlinx.serialization.Serializable

/**
 * Root container for a Glissanki backup file.
 *
 * Versioned at [version]; the current writer version is [CURRENT_VERSION].
 * [BackupRepository.parse] accepts any version from 1 through [CURRENT_VERSION]
 * (older versions deserialize via the field defaults below) and rejects anything newer.
 *
 * All timestamps are ISO-8601 strings (from [java.time.Instant.toString]).
 * Enum values are serialized as their [Enum.name] strings for readability and
 * forward-compatibility.
 */
@Serializable
data class GlissankiBackup(
    val version: Int,
    val exportedAt: String,
    val settings: BackupSettings,
    val songs: List<BackupSong>,
    val practiceLogs: List<BackupPracticeLog>,
    val masteryHistory: List<BackupMasteryHistoryEntry>,
    val scheduledTasks: List<BackupScheduledTask>,
    /**
     * Per-song adaptive-scheduling state (M33). Defaulted to empty so v1/v2 backups (which lack
     * this field) still deserialize — [BackupRepository.importBackup] backfills each imported
     * song's state by replaying its imported log history when this list is empty.
     */
    val schedulingStates: List<BackupSongSchedulingState> = emptyList(),
    /**
     * Named, ordered song collections (M35d) — see [com.glissanki.domain.model.Setlist].
     * Defaulted so pre-M35d backups (which lack this field) still deserialize.
     */
    val setlists: List<BackupSetlist> = emptyList(),
    /**
     * Named sub-parts of a song (M37a) — see [com.glissanki.domain.model.Section]. Defaulted so
     * pre-M37a (v8) backups, which lack this field, still deserialize.
     */
    val sections: List<BackupSection> = emptyList(),
) {
    companion object {
        /** Current backup format version written by [BackupRepository.exportBackup]. */
        const val CURRENT_VERSION = 12
    }
}

@Serializable
data class BackupSettings(
    val practiceDays: List<String>,
    val sessionLengthMinutes: Int,
    val maxSessionsPerDay: Int,
    val notificationsEnabled: Boolean,
    val notificationHour: Int,
    val notificationMinute: Int,
    val themeMode: String,
    val paletteId: String,
    /** Retained for backup format compatibility; no longer applied on import. Defaults to false. */
    val dynamicColor: Boolean = false,
    val vacationModeEnabled: Boolean,
    val vacationStartDate: String?,
    val vacationEndDate: String?,
    val developerModeEnabled: Boolean,
    val debugLoggingEnabled: Boolean = false,
    /** Defaulted so v1 backups (which lack this field) still deserialize. */
    val repertoireSortMode: String = "ALPHABETICAL",
    /** Defaulted so older backups (which lack this field) still deserialize. */
    val masteryIndicatorStyle: String = "GRADUATED_OPACITY",
    /** Defaulted so v1 backups (which lack this field) still deserialize. */
    val optionalReviewsEnabled: Boolean = true,
    /** Defaulted so v1 backups (which lack this field) still deserialize. */
    val userInstruments: List<String> = emptyList(),
    /** Defaulted so v1/v2 backups (which lack this field) still deserialize (M33). */
    val schedulerEngine: String = "ADAPTIVE",
    /** Defaulted so v1/v2/v3 backups (which lack this field) still deserialize (M34). */
    val dailyTimeBudgetMinutes: Int = 25,
)

@Serializable
data class BackupSong(
    val id: String,
    val title: String,
    val composerArtist: String,
    /** Defaulted to "" so v1 backups (which lack this field) still deserialize. */
    val arranger: String = "",
    val instrument: String,
    val difficulty: Int,
    val masteryLevel: String,
    val needsMoreFrequentPractice: Boolean,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val retiredAt: String?,
    /** Defaulted so pre-M21 backups (which lack this field) still deserialize. */
    val dateAdded: String = "1970-01-01",
    /** Defaulted so v1 backups (which lack this field) still deserialize. */
    val scheduleDoubleSessions: Boolean = false,
    /** Defaulted so pre-M34 backups (which lack this field) still deserialize. */
    val estimatedDurationMinutes: Int? = null,
    /** Defaulted so pre-M35b backups (which lack this field) still deserialize. */
    val notes: String = "",
    /** Defaulted so pre-M35b backups (which lack this field) still deserialize. */
    val referenceLinks: List<BackupReferenceLink> = emptyList(),
    /**
     * Free-form tags (M35c) — see [com.glissanki.domain.model.Song.tags]. Plain strings, not a
     * DTO, since a tag has no independent identity in the junction table either. Defaulted so
     * pre-M35c backups (which lack this field) still deserialize.
     */
    val tags: List<String> = emptyList(),
    /** Defaulted so pre-M38 backups (which lack this field) still deserialize. */
    val targetTempoBpm: Int? = null,
)

/** A single reference link on a song (M35b) — see [com.glissanki.domain.model.ReferenceLink]. */
@Serializable
data class BackupReferenceLink(
    val label: String = "",
    val url: String,
)

@Serializable
data class BackupPracticeLog(
    val id: String,
    /** Null for a song-less "log time only" session; always non-null in v1 backups. */
    val songId: String?,
    val startedAt: String,
    val completedAt: String,
    val practiceDate: String,
    val durationMinutes: Int,
    val rating: String,
    val notes: String,
    val masteryLevelBefore: String,
    val masteryLevelAfter: String,
    val wasScheduled: Boolean,
    val scheduledTaskId: String?,
    val createdAt: String,
    val updatedAt: String,
    /**
     * The [BackupSection] this log targeted (M37), or null for a whole-song log. Defaulted so
     * pre-M37a (v8) backups, which lack this field, still deserialize.
     */
    val sectionId: String? = null,
    /** Defaulted so pre-M38 backups (which lack this field) still deserialize. */
    val achievedTempoBpm: Int? = null,
    /**
     * Whether an audio recording was captured for this session (M40 Step 7) — see
     * [com.glissanki.domain.model.PracticeLog.hasRecording]. Defaulted so pre-M40-Step-7 backups
     * (which lack this field) still deserialize. The audio bytes themselves are never embedded in
     * the backup JSON by default (see [BackupRepository]'s M40 Step 7 kdoc); a restored/merged
     * backup whose referenced recording file isn't actually present on this device just shows "no
     * recording" (playback-safety, point 5 of the locked decision), it does not error.
     */
    val hasRecording: Boolean = false,
)

@Serializable
data class BackupMasteryHistoryEntry(
    val id: String,
    val songId: String,
    val changedAt: String,
    val oldLevel: String,
    val newLevel: String,
    val source: String,
    val practiceLogId: String?,
)

@Serializable
data class BackupScheduledTask(
    val id: String,
    val scheduledDate: String,
    val status: String,
    val isOptionalReview: Boolean,
    val isGrouped: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val songs: List<BackupScheduledTaskSong>,
)

@Serializable
data class BackupScheduledTaskSong(
    val taskId: String,
    val songId: String,
    val allocatedMinutes: Int,
    val displayOrder: Int,
    /**
     * The [BackupSection] this slot named (M37b), or null for a whole-song slot. Defaulted so
     * pre-M37b (v9) backups, which lack this field, still deserialize.
     */
    val sectionId: String? = null,
)

/** Per-song adaptive-scheduling state (M33) — see [com.glissanki.domain.model.SongSchedulingState]. */
@Serializable
data class BackupSongSchedulingState(
    val songId: String,
    val stabilityDays: Double,
    val hardRatingStreak: Int,
    val easyRatingStreak: Int,
    val lastUpdatedDate: String?,
)

/** A named, ordered song collection (M35d) — see [com.glissanki.domain.model.Setlist]. */
@Serializable
data class BackupSetlist(
    val id: String,
    val name: String,
    val createdAt: String,
    val updatedAt: String,
    val songs: List<BackupSetlistSong>,
    /**
     * Target performance date (M36a) — an ISO [java.time.LocalDate] string, or `null`. Defaulted
     * so pre-M36a (v7) backups, which lack this field, still deserialize.
     */
    val performanceDate: String? = null,
)

@Serializable
data class BackupSetlistSong(
    val setlistId: String,
    val songId: String,
    val displayOrder: Int,
)

/** A named sub-part of a song (M37a) — see [com.glissanki.domain.model.Section]. */
@Serializable
data class BackupSection(
    val id: String,
    val songId: String,
    val name: String,
    val masteryLevel: String,
    val displayOrder: Int,
    val retiredAt: String?,
    val createdAt: String,
    val updatedAt: String,
    /** Defaulted so pre-M38 backups (which lack this field) still deserialize. */
    val targetTempoBpm: Int? = null,
)
