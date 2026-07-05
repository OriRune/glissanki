package com.glissanki.data.repository

import androidx.room.withTransaction
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.db.dao.SectionDao
import com.glissanki.data.db.dao.SetlistDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.dao.SongSchedulingStateDao
import com.glissanki.data.db.dao.SongTagDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SectionEntity
import com.glissanki.data.db.entities.SetlistEntity
import com.glissanki.data.db.entities.SetlistSongEntity
import com.glissanki.data.db.entities.SongEntity
import com.glissanki.data.db.entities.SongSchedulingStateEntity
import com.glissanki.data.db.entities.SongTagEntity
import com.glissanki.data.mappers.toDomain
import com.glissanki.data.mappers.toEntity
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.backup.BackupMasteryHistoryEntry
import com.glissanki.domain.backup.BackupPracticeLog
import com.glissanki.domain.backup.BackupReferenceLink
import com.glissanki.domain.backup.BackupScheduledTask
import com.glissanki.domain.backup.BackupScheduledTaskSong
import com.glissanki.domain.backup.BackupSection
import com.glissanki.domain.backup.BackupSetlist
import com.glissanki.domain.backup.BackupSetlistSong
import com.glissanki.domain.backup.BackupSettings
import com.glissanki.domain.backup.BackupSong
import com.glissanki.domain.backup.BackupSongSchedulingState
import com.glissanki.domain.backup.GlissankiBackup
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.ReferenceLink
import com.glissanki.domain.model.RepertoireSortMode
import com.glissanki.domain.model.SchedulerEngine
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.domain.scheduler.StabilityUpdate
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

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
    /** M33 — null in tests predating the adaptive engine; scheduling states are skipped. */
    private val songSchedulingStateDao: SongSchedulingStateDao? = null,
    /** M35c — null in tests predating tags; tags are skipped (exported/imported as empty). */
    private val songTagDao: SongTagDao? = null,
    /** M35d — null in tests predating setlists; setlists are skipped (exported/imported as empty). */
    private val setlistDao: SetlistDao? = null,
    /** M37a — null in tests predating sections; sections are skipped (exported/imported as empty). */
    private val sectionDao: SectionDao? = null,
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
        // Settings live in DataStore, not Room, so they're read outside the transaction below.
        val settings = settingsRepository.settings.first()

        val snapshot = database.withTransaction {
            val songs = songDao.getAll()
            val logs = practiceLogDao.getAll()
            val history = masteryHistoryDao.getAll()
            val taskEntities = scheduledTaskDao.getAll()
            val taskSongsByTaskId = scheduledTaskDao.getAllTaskSongs().groupBy { it.taskId }
            val tasks = taskEntities.map { task ->
                BackupScheduledTask(
                    id = task.id,
                    scheduledDate = task.scheduledDate,
                    status = task.status,
                    isOptionalReview = task.isOptionalReview,
                    isGrouped = task.isGrouped,
                    createdAt = Instant.ofEpochMilli(task.createdAt).toString(),
                    updatedAt = Instant.ofEpochMilli(task.updatedAt).toString(),
                    songs = taskSongsByTaskId[task.id].orEmpty().map { sr ->
                        BackupScheduledTaskSong(
                            taskId = sr.taskId,
                            songId = sr.songId,
                            allocatedMinutes = sr.allocatedMinutes,
                            displayOrder = sr.displayOrder,
                            sectionId = sr.sectionId,
                        )
                    },
                )
            }
            val schedulingStates = songSchedulingStateDao?.getAll().orEmpty()
            // M35c: tags aren't a `songs` column (see SongTagEntity's KDoc), so they're read
            // from the junction table and nested onto each BackupSong below, mirroring how
            // taskSongsByTaskId is nested onto BackupScheduledTask above.
            val tagsBySongId = songTagDao?.getAll().orEmpty().groupBy { it.songId }
            // M35d: setlists mirror the scheduled-task shape — an identity row plus its nested
            // junction rows, grouped the same way as taskSongsByTaskId above.
            val setlistEntities = setlistDao?.getAll().orEmpty()
            val setlistSongsBySetlistId = setlistDao?.getAllSetlistSongs().orEmpty().groupBy { it.setlistId }
            val setlists = setlistEntities.map { setlist ->
                BackupSetlist(
                    id = setlist.id,
                    name = setlist.name,
                    createdAt = Instant.ofEpochMilli(setlist.createdAt).toString(),
                    updatedAt = Instant.ofEpochMilli(setlist.updatedAt).toString(),
                    songs = setlistSongsBySetlistId[setlist.id].orEmpty().map { sr ->
                        BackupSetlistSong(
                            setlistId = sr.setlistId,
                            songId = sr.songId,
                            displayOrder = sr.displayOrder,
                        )
                    },
                    // M36a — an ISO LocalDate string already (see SetlistEntity.performanceDate); no
                    // conversion needed, unlike createdAt/updatedAt above which are epoch-millis Instants.
                    performanceDate = setlist.performanceDate,
                )
            }
            // M37a: sections are a flat top-level list keyed by songId, mirroring setlists' shape
            // rather than being nested onto BackupSong (a section has its own identity but no
            // reverse many-to-many like setlists do).
            val sections = sectionDao?.getAll().orEmpty().map { it.toBackup() }
            ExportSnapshot(songs, logs, history, tasks, schedulingStates, tagsBySongId, setlists, sections)
        }
        val (songs, logs, history, tasks, schedulingStates, tagsBySongId, setlists, sections) = snapshot

        return GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = Instant.now().toString(),
            settings = settings.toBackup(),
            songs = songs.map { it.toBackup(tags = tagsBySongId[it.id].orEmpty().map { row -> row.tag }) },
            practiceLogs = logs.map { it.toBackup() },
            masteryHistory = history.map { it.toBackup() },
            scheduledTasks = tasks,
            schedulingStates = schedulingStates.map { it.toBackup() },
            setlists = setlists,
            sections = sections,
        )
    }

    fun serialize(backup: GlissankiBackup): String = json.encodeToString(backup)

    // ─────────────────────────────────────────────────────────────────────────
    // Import
    // ─────────────────────────────────────────────────────────────────────────

    fun parse(jsonString: String): Result<GlissankiBackup> = runCatching {
        val backup = json.decodeFromString<GlissankiBackup>(jsonString)
        check(backup.version in 1..GlissankiBackup.CURRENT_VERSION) {
            "Unsupported backup version: ${backup.version} " +
                "(this app reads up to version ${GlissankiBackup.CURRENT_VERSION})"
        }
        validateTimestamps(backup)
        backup
    }

    /**
     * Verifies every ISO-8601 instant in [backup] parses, so [importBackup]'s destructive
     * transaction is only ever entered with fully-valid data — a malformed timestamp must
     * fail here, before anything is wiped, not partway through the import.
     */
    private fun validateTimestamps(backup: GlissankiBackup) {
        fun requireInstant(value: String, description: String) {
            runCatching { Instant.parse(value) }
                .getOrElse { throw IllegalArgumentException("Invalid timestamp in $description: \"$value\"") }
        }

        backup.songs.forEach { s ->
            requireInstant(s.createdAt, "song ${s.id} createdAt")
            requireInstant(s.updatedAt, "song ${s.id} updatedAt")
            s.retiredAt?.let { requireInstant(it, "song ${s.id} retiredAt") }
        }
        backup.practiceLogs.forEach { l ->
            requireInstant(l.startedAt, "practice log ${l.id} startedAt")
            requireInstant(l.completedAt, "practice log ${l.id} completedAt")
            requireInstant(l.createdAt, "practice log ${l.id} createdAt")
            requireInstant(l.updatedAt, "practice log ${l.id} updatedAt")
        }
        backup.masteryHistory.forEach { h ->
            requireInstant(h.changedAt, "mastery history ${h.id} changedAt")
        }
        backup.scheduledTasks.forEach { t ->
            requireInstant(t.createdAt, "scheduled task ${t.id} createdAt")
            requireInstant(t.updatedAt, "scheduled task ${t.id} updatedAt")
        }
        backup.setlists.forEach { s ->
            requireInstant(s.createdAt, "setlist ${s.id} createdAt")
            requireInstant(s.updatedAt, "setlist ${s.id} updatedAt")
            // M36a: performanceDate is a plain LocalDate, not an Instant — validated separately.
            s.performanceDate?.let { date ->
                runCatching { LocalDate.parse(date) }
                    .getOrElse { throw IllegalArgumentException("Invalid performanceDate in setlist ${s.id}: \"$date\"") }
            }
        }
        backup.sections.forEach { sec ->
            requireInstant(sec.createdAt, "section ${sec.id} createdAt")
            requireInstant(sec.updatedAt, "section ${sec.id} updatedAt")
            sec.retiredAt?.let { requireInstant(it, "section ${sec.id} retiredAt") }
        }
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
            songTagDao?.deleteAll()
            setlistDao?.deleteAllSetlistSongs()
            setlistDao?.deleteAll()
            sectionDao?.deleteAll()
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
            songTagDao?.deleteAll()
            setlistDao?.deleteAllSetlistSongs()
            setlistDao?.deleteAll()
            sectionDao?.deleteAll()
            songDao.deleteAll()
            songSchedulingStateDao?.deleteAll()

            // Insert
            backup.songs.forEach { bs ->
                songDao.insert(bs.toEntity())
                // M35c: tags live in the junction table, not on SongEntity, so they're inserted
                // as a second step per song (parent row before its tags, per the comment above).
                songTagDao?.let { dao ->
                    normalizeTags(bs.tags).forEach { tag -> dao.insert(SongTagEntity(songId = bs.id, tag = tag)) }
                }
            }
            // M37a: sections reference songs, so they're inserted after backup.songs above and
            // before backup.practiceLogs below (a log may carry a sectionId).
            sectionDao?.let { dao -> backup.sections.forEach { bsec -> dao.insert(bsec.toEntity()) } }
            backup.practiceLogs.forEach { bl -> practiceLogDao.insert(bl.toEntity()) }
            backup.masteryHistory.forEach { bh -> masteryHistoryDao.insert(bh.toEntity()) }
            backup.scheduledTasks.forEach { bt ->
                scheduledTaskDao.insertTask(bt.toTaskEntity())
                bt.songs.forEach { bs -> scheduledTaskDao.insertTaskSong(bs.toEntity()) }
            }
            // M35d: setlists reference songs, so they're inserted after backup.songs above
            // (parent setlist row before its own junction rows, same ordering as scheduled tasks).
            setlistDao?.let { dao ->
                backup.setlists.forEach { bs ->
                    dao.insertSetlist(bs.toEntity())
                    bs.songs.forEach { row -> dao.insertSetlistSong(row.toEntity()) }
                }
            }

            // M33: restore serialized states from a v3 backup directly; a v1/v2 backup (or a v3
            // one missing a specific song's state) has none, so backfill by replaying each
            // song's just-imported log history — same approach as MIGRATION_6_7's backfill.
            songSchedulingStateDao?.let { dao ->
                if (backup.schedulingStates.isNotEmpty()) {
                    backup.schedulingStates.forEach { bs -> dao.upsert(bs.toEntity()) }
                } else {
                    replaySchedulingStates(backup).forEach { entity -> dao.upsert(entity) }
                }
            }
        }

        restoreSettings(backup.settings)
        onRecalculate()
    }

    /**
     * Additive-union merge (M40 Step 6; see the locked decision in `docs/M39_M40_Phases.md`).
     *
     * Unlike [importBackup], nothing on-device is ever deleted or overwritten: for every
     * entity table, an incoming row whose id already exists on-device is skipped entirely (no
     * per-field "newest wins" reconciliation — ids are stable, so a collision means "this exact
     * record," not a conflicting edit to reconcile); an incoming row with a new id is inserted
     * as-is. Insertion follows the same FK-safe table order [importBackup] uses (songs/sections
     * before logs/scheduled-task-songs that reference them) so that by the time a referencing
     * row is inserted, the song/task/setlist it points at is already present on-device — either
     * because it was already there, or because it was just inserted a step earlier in this same
     * merge.
     *
     * A join-table row with no independent identity of its own (`scheduled_task_songs`,
     * `setlist_songs`, a song's tags) rides along with its owning parent row: if the parent's id
     * collides, the whole parent+children unit is skipped; if the parent's id is new, the whole
     * unit is inserted. [Settings][BackupSettings] are deliberately left untouched — merge mode's
     * use case is "add data from an old/other-device backup without losing current progress," and
     * the user's current-device settings are part of that progress, not a per-id table to union.
     */
    suspend fun mergeBackup(backup: GlissankiBackup) {
        database.withTransaction {
            val existingSongIds = songDao.getAll().map { it.id }.toSet()
            backup.songs.filter { it.id !in existingSongIds }.forEach { bs ->
                songDao.insert(bs.toEntity())
                // Tags have no top-level backup entity of their own — they ride along with their
                // song, same as importBackup's per-song tag insertion.
                songTagDao?.let { dao ->
                    normalizeTags(bs.tags).forEach { tag -> dao.insert(SongTagEntity(songId = bs.id, tag = tag)) }
                }
            }

            // Sections reference songs, so they're merged after songs above — same FK-safe
            // ordering importBackup uses.
            sectionDao?.let { dao ->
                val existingSectionIds = dao.getAll().map { it.id }.toSet()
                backup.sections.filter { it.id !in existingSectionIds }
                    .forEach { bsec -> dao.insert(bsec.toEntity()) }
            }

            val existingLogIds = practiceLogDao.getAll().map { it.id }.toSet()
            backup.practiceLogs.filter { it.id !in existingLogIds }
                .forEach { bl -> practiceLogDao.insert(bl.toEntity()) }

            val existingHistoryIds = masteryHistoryDao.getAll().map { it.id }.toSet()
            backup.masteryHistory.filter { it.id !in existingHistoryIds }
                .forEach { bh -> masteryHistoryDao.insert(bh.toEntity()) }

            // A scheduled task has no independent existence apart from its own song rows, so a
            // task-id collision skips the task AND its nested songs together; a new task id
            // brings its nested songs along with it.
            val existingTaskIds = scheduledTaskDao.getAll().map { it.id }.toSet()
            backup.scheduledTasks.filter { it.id !in existingTaskIds }.forEach { bt ->
                scheduledTaskDao.insertTask(bt.toTaskEntity())
                bt.songs.forEach { bs -> scheduledTaskDao.insertTaskSong(bs.toEntity()) }
            }

            // Setlists reference songs, so they're merged after songs above, same ordering as
            // scheduled tasks — a setlist-id collision skips the setlist and its nested songs.
            setlistDao?.let { dao ->
                val existingSetlistIds = dao.getAll().map { it.id }.toSet()
                backup.setlists.filter { it.id !in existingSetlistIds }.forEach { bs ->
                    dao.insertSetlist(bs.toEntity())
                    bs.songs.forEach { row -> dao.insertSetlistSong(row.toEntity()) }
                }
            }

            // Scheduling state is keyed by songId (one row per song). An on-device state for that
            // songId, if any, is left untouched; no replay backfill is attempted here (unlike
            // importBackup's v1/v2 fallback) — that's a destructive-import-only concern for
            // backups with no schedulingStates at all, outside this locked merge decision's scope.
            songSchedulingStateDao?.let { dao ->
                val existingStateSongIds = dao.getAll().map { it.songId }.toSet()
                backup.schedulingStates.filter { it.songId !in existingStateSongIds }
                    .forEach { bs -> dao.upsert(bs.toEntity()) }
            }
        }
        onRecalculate()
    }

    /**
     * Deterministically rebuilds every imported song's [com.glissanki.domain.model.SongSchedulingState]
     * by replaying its just-imported log history (M33) — used when [GlissankiBackup.schedulingStates]
     * is empty (a v1/v2 backup import).
     */
    private fun replaySchedulingStates(backup: GlissankiBackup): List<SongSchedulingStateEntity> {
        val songs = backup.songs.map { it.toEntity().toDomain() }
        val logs = backup.practiceLogs.mapNotNull { it.toEntity().toDomain() }
        return songs.map { song -> StabilityUpdate.replay(song, logs).toEntity() }
    }

    private suspend fun restoreSettings(s: BackupSettings) {
        val practiceDays = s.practiceDays
            .mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }
            .toSet()
            .ifEmpty { Settings.DEFAULT.practiceDays }
        settingsRepository.applyImportedSettings(
            practiceDays = practiceDays,
            sessionLengthMinutes = s.sessionLengthMinutes,
            maxSessionsPerDay = s.maxSessionsPerDay,
            notificationsEnabled = s.notificationsEnabled,
            notificationHour = s.notificationHour,
            notificationMinute = s.notificationMinute,
            themeMode = ThemeMode.fromName(s.themeMode),
            paletteId = s.paletteId,
            vacationModeEnabled = s.vacationModeEnabled,
            vacationStartDate = s.vacationStartDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            vacationEndDate = s.vacationEndDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            developerModeEnabled = s.developerModeEnabled,
            debugLoggingEnabled = s.debugLoggingEnabled,
            repertoireSortMode = RepertoireSortMode.fromName(s.repertoireSortMode),
            masteryIndicatorStyle = MasteryIndicatorStyle.fromName(s.masteryIndicatorStyle),
            optionalReviewsEnabled = s.optionalReviewsEnabled,
            userInstruments = s.userInstruments,
            schedulerEngine = SchedulerEngine.fromName(s.schedulerEngine),
            dailyTimeBudgetMinutes = s.dailyTimeBudgetMinutes,
        )
    }
}

/** A single consistent read of every Room table [BackupRepository.exportBackup] serialises. */
private data class ExportSnapshot(
    val songs: List<SongEntity>,
    val logs: List<PracticeLogEntity>,
    val history: List<MasteryHistoryEntity>,
    val tasks: List<BackupScheduledTask>,
    val schedulingStates: List<SongSchedulingStateEntity>,
    val tagsBySongId: Map<String, List<SongTagEntity>>,
    val setlists: List<BackupSetlist>,
    val sections: List<BackupSection>,
)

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
    vacationModeEnabled = vacationModeEnabled,
    vacationStartDate = vacationStartDate?.toString(),
    vacationEndDate = vacationEndDate?.toString(),
    developerModeEnabled = developerModeEnabled,
    debugLoggingEnabled = debugLoggingEnabled,
    repertoireSortMode = repertoireSortMode.name,
    masteryIndicatorStyle = masteryIndicatorStyle.name,
    optionalReviewsEnabled = optionalReviewsEnabled,
    userInstruments = userInstruments,
    schedulerEngine = schedulerEngine.name,
    dailyTimeBudgetMinutes = dailyTimeBudgetMinutes,
)

/**
 * @param tags M35c — not a `songs` column, so (unlike every other field here) this can't be read
 *   directly off the entity; the caller reads it from the `song_tags` junction table separately.
 */
private fun SongEntity.toBackup(tags: List<String> = emptyList()) = BackupSong(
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
    dateAdded = dateAdded,
    scheduleDoubleSessions = scheduleDoubleSessions,
    estimatedDurationMinutes = estimatedDurationMinutes,
    notes = notes,
    referenceLinks = referenceLinks.map { BackupReferenceLink(label = it.label, url = it.url) },
    tags = tags,
    targetTempoBpm = targetTempoBpm,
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
    sectionId = sectionId,
    achievedTempoBpm = achievedTempoBpm,
    hasRecording = hasRecording,
)

private fun SectionEntity.toBackup() = BackupSection(
    id = id,
    songId = songId,
    name = name,
    masteryLevel = runCatching { MasteryLevel.fromLevel(masteryLevel).name }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.name),
    displayOrder = displayOrder,
    retiredAt = retiredAt?.let { Instant.ofEpochMilli(it).toString() },
    createdAt = Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = Instant.ofEpochMilli(updatedAt).toString(),
    targetTempoBpm = targetTempoBpm,
)

private fun SongSchedulingStateEntity.toBackup() = BackupSongSchedulingState(
    songId = songId,
    stabilityDays = stabilityDays,
    hardRatingStreak = hardRatingStreak,
    easyRatingStreak = easyRatingStreak,
    lastUpdatedDate = lastUpdatedDate,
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
    dateAdded = dateAdded,
    scheduleDoubleSessions = scheduleDoubleSessions,
    estimatedDurationMinutes = estimatedDurationMinutes,
    notes = notes,
    referenceLinks = referenceLinks.map { ReferenceLink(label = it.label, url = it.url) },
    targetTempoBpm = targetTempoBpm,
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
    sectionId = sectionId,
    achievedTempoBpm = achievedTempoBpm,
    hasRecording = hasRecording,
)

private fun BackupSection.toEntity() = SectionEntity(
    id = id,
    songId = songId,
    name = name,
    masteryLevel = runCatching { MasteryLevel.valueOf(masteryLevel).level }
        .getOrDefault(MasteryLevel.NEW_UNFAMILIAR.level),
    displayOrder = displayOrder,
    retiredAt = retiredAt?.let { Instant.parse(it).toEpochMilli() },
    createdAt = Instant.parse(createdAt).toEpochMilli(),
    updatedAt = Instant.parse(updatedAt).toEpochMilli(),
    targetTempoBpm = targetTempoBpm,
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
    sectionId = sectionId,
)

private fun BackupSongSchedulingState.toEntity() = SongSchedulingStateEntity(
    songId = songId,
    stabilityDays = stabilityDays,
    hardRatingStreak = hardRatingStreak,
    easyRatingStreak = easyRatingStreak,
    lastUpdatedDate = lastUpdatedDate,
)

private fun BackupSetlist.toEntity() = SetlistEntity(
    id = id,
    name = name,
    createdAt = Instant.parse(createdAt).toEpochMilli(),
    updatedAt = Instant.parse(updatedAt).toEpochMilli(),
    performanceDate = performanceDate,
)

private fun BackupSetlistSong.toEntity() = SetlistSongEntity(
    setlistId = setlistId,
    songId = songId,
    displayOrder = displayOrder,
)
