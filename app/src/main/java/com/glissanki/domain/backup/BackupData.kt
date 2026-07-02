package com.glissanki.domain.backup

import kotlinx.serialization.Serializable

/**
 * Root container for a Glissanki backup file.
 *
 * Versioned at [version] = 1. Future versions must increment this value;
 * [BackupRepository.parse] rejects any backup whose version is not recognised.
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
)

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
)
