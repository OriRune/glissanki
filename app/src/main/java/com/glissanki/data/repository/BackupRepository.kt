package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.backup.BackupMasteryHistoryEntry
import com.glissanki.domain.backup.BackupPracticeLog
import com.glissanki.domain.backup.BackupScheduledTask
import com.glissanki.domain.backup.BackupScheduledTaskSong
import com.glissanki.domain.backup.BackupSettings
import com.glissanki.domain.backup.BackupSong
import com.glissanki.domain.backup.GlissankiBackup
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Instant

/**
 * Handles JSON export and import of all app data.
 *
 * Export reads all DAOs directly (no side effects) and serialises to a [GlissankiBackup] JSON
 * string. Import wraps all Room writes in a single [withTransaction] so that a failure leaves
 * the database either fully restored or fully intact. Settings are written after the transaction
 * via the DataStore-backed [SettingsRepository]. A full schedule recalculation is triggered
 * once after all data is in place.
 *
 * [onboardingComplete] is NOT included in the backup because a device that can perform an
 * import has already completed onboarding.
 */
class BackupRepository(
    private val database: GlissankiDatabase,
    private val songDao: SongDao,
    private val practiceLogDao: PracticeLogDao,
    private val masteryHistoryDao: MasteryHistoryDao,
    private val scheduledTaskDao: ScheduledTaskDao,
    private val settingsRepository: SettingsRepository,
    private val onRecalculate: suspend () -> Unit = {},
) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Export
    // ─────────────────────────────────────────────────────────────────────────

    suspend fun exportBackup(): GlissankiBackup {
        val settings = settingsRepository.settings.first()
        val songs = songDao.getAll()
        val logs = practiceLogDao.getAll()
        val history = masteryHistoryDao.getAll()
        val taskEntities = scheduledTaskDao.getAll()
        val tasks = taskEntities.map { task ->
            val songRows = scheduledTaskDao.getSongsForTask(task.id)
            BackupScheduledTask(
                id = task.id,
                scheduledDate = task.scheduledDate,
                status = task.status,
                isOptionalReview = task.isOptionalReview,
                isGrouped = task.isGrouped,
                createdAt = Instant.ofEpochMilli(task.createdAt).toString(),
                updatedAt = Instant.ofEpochMilli(task.updatedAt).toString(),
                songs = songRows.map { sr ->
                    BackupScheduledTaskSong(
                        taskId = sr.taskId,
                        songId = sr.songId,
                        allocatedMinutes = sr.allocatedMinutes,
                        displayOrder = sr.displayOrder,
                    )
                },
            )
        }
        return GlissankiBackup(
            version = 1,
            exportedAt = Instant.now().toString(),
            settings = settings.toBackup(),
            songs = songs.map { it.toBackup() },
            practiceLogs = logs.map { it.toBackup() },
            masteryHistory = history.map { it.toBackup() },
            scheduledTasks = tasks,
        )
    }

    fun serialize(backup: GlissankiBackup): String = json.encodeToString(backup)

    // ─────────────────────────────────────────────────────────────────────────
    // Import
    // ─────────────────────────────────────────────────────────────────────────

    fun parse(jsonString: String): Result<GlissankiBackup> = runCatching {
        val backup = json.decodeFromString<GlissankiBackup>(jsonString)
        check(backup.version == 1) { "Unsupported backup version: ${backup.version}" }
        backup
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Destructive data tools
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Clears today's pending scheduled tasks and regenerates them from the
     * current repertoire and settings.
     *
     * This is a lightweight "nudge" — completed/missed/deferred task history is
     * preserved. The [RecalculateTodayScheduleUseCase] invoked by [onRecalculate]
     * already handles the selective deletion and regeneration.
     */
    suspend fun resetSchedule() {
        onRecalculate()
    }

    /**
     * Deletes all practice logs and mastery-history entries.
     *
     * Songs (including their current mastery level) and scheduled tasks are
     * left intact. A schedule recalculation is triggered afterward because the
     * scheduler factors in prior practice frequency.
     */
    suspend fun deletePracticeHistory() {
        database.withTransaction {
            practiceLogDao.deleteAll()
            masteryHistoryDao.deleteAll()
        }
        onRecalculate()
    }

    /**
     * Wipes all songs, practice logs, mastery history, and scheduled tasks from
     * the database in FK-safe order.
     *
     * Settings and onboarding state are intentionally **not** reset — the device
     * remains onboarded and all preferences are preserved.
     */
    suspend fun deleteAllData() {
        database.withTransaction {
            scheduledTaskDao.deleteAllTaskSongs()
            scheduledTaskDao.deleteAll()
            masteryHistoryDao.deleteAll()
            practiceLogDao.deleteAll()
            songDao.deleteAll()
        }
        onRecalculate()
    }

    suspend fun importBackup(backup: GlissankiBackup) {
        database.withTransaction {
            // Clear in FK-safe order (join table before parent tables)
            scheduledTaskDao.deleteAllTaskSongs()
            scheduledTaskDao.deleteAll()
            masteryHistoryDao.deleteAll()
            practiceLogDao.deleteAll()
            songDao.deleteAll()

            // Insert
            backup.songs.forEach { bs -> songDao.insert(bs.toEntity()) }
            backup.practiceLogs.forEach { bl -> practiceLogDao.insert(bl.toEntity()) }
            backup.masteryHistory.forEach { bh -> masteryHistoryDao.insert(bh.toEntity()) }
            backup.scheduledTasks.forEach { bt ->
                scheduledTaskDao.insertTask(bt.toTaskEntity())
                bt.songs.forEach { bs -> scheduledTaskDao.insertTaskSong(bs.toEntity()) }
            }
        }

        restoreSettings(backup.settings)
        onRecalculate()
    }

    private suspend fun restoreSettings(s: BackupSettings) {
        val practiceDays = s.practiceDays
            .mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }
            .toSet()
            .ifEmpty { Settings.DEFAULT.practiceDays }
        settingsRepository.setPracticeDays(practiceDays)
        settingsRepository.setSessionLength(s.sessionLengthMinutes)
        settingsRepository.setMaxSessions(s.maxSessionsPerDay)
        settingsRepository.setNotificationsEnabled(s.notificationsEnabled)
        settingsRepository.setNotificationTime(s.notificationHour, s.notificationMinute)
        settingsRepository.setThemeMode(ThemeMode.fromName(s.themeMode))
        settingsRepository.setPaletteId(s.paletteId)
        settingsRepository.setDynamicColor(s.dynamicColor)
        settingsRepository.setVacationMode(s.vacationModeEnabled)
        settingsRepository.setVacationDates(s.vacationStartDate, s.vacationEndDate)
        settingsRepository.setDeveloperModeEnabled(s.developerModeEnabled)
        settingsRepository.setDebugLoggingEnabled(s.debugLoggingEnabled)
        settingsRepository.setRepertoireSortMode(RepertoireSortMode.fromName(s.repertoireSortMode))
        settingsRepository.setMasteryIndicatorStyle(MasteryIndicatorStyle.fromName(s.masteryIndicatorStyle))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Entity → Backup
// ─────────────────────────────────────────────────────────────────────────────

private fun Settings.toBackup() = BackupSettings(
    practiceDays = practiceDays.map { it.name },
    sessionLengthMinutes = sessionLengthMinutes,
    maxSessionsPerDay = maxSessionsPerDay,
    notificationsEnabled = notificationsEnabled,
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    themeMode = themeMode.name,
    paletteId = paletteId,
    dynamicColor = dynamicColor,
    vacationModeEnabled = vacationModeEnabled,
    vacationStartDate = vacationStartDate,
    vacationEndDate = vacationEndDate,
    developerModeEnabled = developerModeEnabled,
    debugLoggingEnabled = debugLoggingEnabled,
    repertoireSortMode = repertoireSortMode.name,
    masteryIndicatorStyle = masteryIndicatorStyle.name,
)

private fun SongEntity.toBackup() = BackupSong(
    id = id,
    title = title,
    composerArtist = composerArtist,
    arranger = arranger,
    instrument = instrument,
    difficulty = difficulty,
    masteryLevel = runCatching { MasteryLevel.fromLevel(masteryLevel).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    needsMoreFrequentPractice = needsMoreFrequentPractice,
    status = status,
    createdAt = Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = Instant.ofEpochMilli(updatedAt).toString(),
    retiredAt = retiredAt?.let { Instant.ofEpochMilli(it).toString() },
)

private fun PracticeLogEntity.toBackup() = BackupPracticeLog(
    id = id,
    songId = songId,
    startedAt = Instant.ofEpochMilli(startedAt).toString(),
    completedAt = Instant.ofEpochMilli(completedAt).toString(),
    practiceDate = practiceDate,
    durationMinutes = durationMinutes,
    rating = rating,
    notes = notes,
    masteryLevelBefore = runCatching { MasteryLevel.fromLevel(masteryLevelBefore).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    masteryLevelAfter = runCatching { MasteryLevel.fromLevel(masteryLevelAfter).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    wasScheduled = wasScheduled,
    scheduledTaskId = scheduledTaskId,
    createdAt = Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = Instant.ofEpochMilli(updatedAt).toString(),
)

private fun MasteryHistoryEntity.toBackup() = BackupMasteryHistoryEntry(
    id = id,
    songId = songId,
    changedAt = Instant.ofEpochMilli(changedAt).toString(),
    oldLevel = runCatching { MasteryLevel.fromLevel(oldLevel).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    newLevel = runCatching { MasteryLevel.fromLevel(newLevel).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    source = source,
    practiceLogId = practiceLogId,
)

// ─────────────────────────────────────────────────────────────────────────────
// Backup → Entity
// ─────────────────────────────────────────────────────────────────────────────

private fun BackupSong.toEntity() = SongEntity(
    id = id,
    title = title,
    composerArtist = composerArtist,
    arranger = arranger,
    instrument = instrument,
    difficulty = difficulty,
    masteryLevel = runCatching { MasteryLevel.valueOf(masteryLevel).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    needsMoreFrequentPractice = needsMoreFrequentPractice,
    status = status,
    createdAt = Instant.parse(createdAt).toEpochMilli(),
    updatedAt = Instant.parse(updatedAt).toEpochMilli(),
    retiredAt = retiredAt?.let { Instant.parse(it).toEpochMilli() },
)

private fun BackupPracticeLog.toEntity() = PracticeLogEntity(
    id = id,
    songId = songId,
    startedAt = Instant.parse(startedAt).toEpochMilli(),
    completedAt = Instant.parse(completedAt).toEpochMilli(),
    practiceDate = practiceDate,
    durationMinutes = durationMinutes,
    rating = rating,
    notes = notes,
    masteryLevelBefore = runCatching { MasteryLevel.valueOf(masteryLevelBefore).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    masteryLevelAfter = runCatching { MasteryLevel.valueOf(masteryLevelAfter).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    wasScheduled = wasScheduled,
    scheduledTaskId = scheduledTaskId,
    createdAt = Instant.parse(createdAt).toEpochMilli(),
    updatedAt = Instant.parse(updatedAt).toEpochMilli(),
)

private fun BackupMasteryHistoryEntry.toEntity() = MasteryHistoryEntity(
    id = id,
    songId = songId,
    changedAt = Instant.parse(changedAt).toEpochMilli(),
    oldLevel = runCatching { MasteryLevel.valueOf(oldLevel).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    newLevel = runCatching { MasteryLevel.valueOf(newLevel).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    source = source,
    practiceLogId = practiceLogId,
)

private fun BackupScheduledTask.toTaskEntity() = ScheduledTaskEntity(
    id = id,
    scheduledDate = scheduledDate,
    status = status,
    isOptionalReview = isOptionalReview,
    isGrouped = isGrouped,
    createdAt = Instant.parse(createdAt).toEpochMilli(),
    updatedAt = Instant.parse(updatedAt).toEpochMilli(),
)

private fun BackupScheduledTaskSong.toEntity() = ScheduledTaskSongEntity(
    taskId = taskId,
    songId = songId,
    allocatedMinutes = allocatedMinutes,
    displayOrder = displayOrder,
)
