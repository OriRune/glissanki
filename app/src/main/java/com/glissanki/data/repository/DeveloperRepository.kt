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
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.SchedulerInput
import com.glissanki.domain.scheduler.SongPriorityScore
import com.glissanki.util.DebugLog
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Data-tool operations for Developer Mode.
 *
 * All generated rows carry the ID prefix [GENERATED_PREFIX] so [clearGeneratedTestData]
 * can remove them without touching real user data. No schema migration is required —
 * the prefix is a pure naming convention enforced in code.
 *
 * **Known limitation (M29, report §3.3):** a backup export taken while generated sample rows
 * are present includes them under their `sample-` IDs; if a user later edits one of those rows
 * into real data and then re-imports that backup, "Clear generated test data" will delete it
 * (it has no way to distinguish an edited-real row from a still-generated one — both carry the
 * prefix). This is dev-tools-only and considered an accepted limitation rather than fixed with a
 * dedicated marker column this milestone.
 */
class DeveloperRepository(
    private val database: GlissankiDatabase,
    private val songDao: SongDao,
    private val practiceLogDao: PracticeLogDao,
    private val masteryHistoryDao: MasteryHistoryDao,
    private val scheduledTaskDao: ScheduledTaskDao,
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val scheduleRepository: ScheduleRepository,
    private val settingsRepository: SettingsRepository,
    private val scheduler: PracticeScheduler,
    /** M33 — null in tests predating the adaptive engine; empty map falls back safely. */
    private val songSchedulingStateRepository: SongSchedulingStateRepository? = null,
    private val onRecalculate: suspend () -> Unit = {},
    private val today: () -> LocalDate = LocalDate::now,
    private val nowMillis: () -> Long = { Instant.now().toEpochMilli() },
) {

    companion object {
        const val GENERATED_PREFIX = "sample-"

        /** Sub-prefix for [simulateMissedDays]'s rows — lets it clear only its own rows on repeat calls. */
        private const val MISSED_DAYS_PREFIX = "sample-missed-"
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Schedule
    // ─────────────────────────────────────────────────────────────────────────

    suspend fun recalculateSchedule() {
        DebugLog.d("DeveloperRepository", "recalculateSchedule()")
        onRecalculate()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Sample data
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Idempotent: clears existing generated data first, then inserts 8 sample songs
     * with backdated practice logs and mastery history entries so the scheduler has
     * realistic cadence data to work with.
     */
    suspend fun generateSampleRepertoire() {
        clearGeneratedTestData()

        val now = nowMillis()
        val todayDate = today()

        // M29 (report §3.3): systemDefault(), not UTC, so these timestamps agree with the plain
        // local `practice_date` string below — pinning to UTC made generated logs straddle
        // calendar days for users east of UTC.
        fun daysAgoMillis(days: Long): Long =
            todayDate.minusDays(days).atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant().toEpochMilli()

        data class SampleSong(
            val id: String,
            val title: String,
            val composer: String,
            val instrument: String,
            val difficulty: Int,
            val mastery: Int,
            val needsMoreFrequent: Boolean = false,
            val logDaysAgo: Long? = null,
            val rating: String = "NORMAL",
        )

        val songs = listOf(
            SampleSong("sample-song-1", "Moonlight Sonata (Dev)", "Beethoven", "Piano",     4, 4, true,  7,  "NORMAL"),
            SampleSong("sample-song-2", "Für Elise (Dev)",        "Beethoven", "Piano",     2, 6, false, 2,  "GOOD"),
            SampleSong("sample-song-3", "Malagueña (Dev)",        "Lecuona",   "Guitar",    5, 2, true,  18, "POOR"),
            SampleSong("sample-song-4", "Classical Gas (Dev)",    "Williams",  "Guitar",    3, 5, false, 1,  "GOOD"),
            SampleSong("sample-song-5", "Canon in D (Dev)",       "Pachelbel", "Violin",    3, 7, false, 35, "NORMAL"),
            SampleSong("sample-song-6", "Ave Maria (Dev)",        "Schubert",  "Violin",    4, 1, false, 5,  "NORMAL"),
            SampleSong("sample-song-7", "Cello Suite Prelude (Dev)", "Bach",   "Cello",     5, 3, false, null),
            SampleSong("sample-song-8", "Syrinx (Dev)",           "Debussy",   "Flute",     4, 1, false, null),
        )

        database.withTransaction {
            for (s in songs) {
                songDao.insert(
                    SongEntity(
                        id = s.id,
                        title = s.title,
                        composerArtist = s.composer,
                        instrument = s.instrument,
                        difficulty = s.difficulty,
                        masteryLevel = s.mastery,
                        needsMoreFrequentPractice = s.needsMoreFrequent,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now,
                        retiredAt = null,
                    )
                )

                if (s.logDaysAgo != null) {
                    val practiceMillis = daysAgoMillis(s.logDaysAgo)
                    val practiceDate = todayDate.minusDays(s.logDaysAgo)
                        .format(DateTimeFormatter.ISO_LOCAL_DATE)
                    val logId = "sample-log-${s.id.removePrefix("sample-song-")}"
                    val histId = "sample-hist-${s.id.removePrefix("sample-song-")}"
                    val oldMastery = maxOf(1, s.mastery - 1)

                    practiceLogDao.insert(
                        PracticeLogEntity(
                            id = logId,
                            songId = s.id,
                            startedAt = practiceMillis,
                            completedAt = practiceMillis + 1_800_000L,
                            practiceDate = practiceDate,
                            durationMinutes = 30,
                            rating = s.rating,
                            notes = "",
                            masteryLevelBefore = oldMastery,
                            masteryLevelAfter = s.mastery,
                            wasScheduled = false,
                            scheduledTaskId = null,
                            createdAt = now,
                            updatedAt = now,
                        )
                    )
                    masteryHistoryDao.insert(
                        MasteryHistoryEntity(
                            id = histId,
                            songId = s.id,
                            changedAt = practiceMillis,
                            oldLevel = oldMastery,
                            newLevel = s.mastery,
                            source = "PRACTICE_COMPLETION",
                            practiceLogId = logId,
                        )
                    )
                }
            }
        }

        DebugLog.d("DeveloperRepository", "generateSampleRepertoire: inserted ${songs.size} songs")
        onRecalculate()
    }

    /**
     * Deletes all rows whose IDs start with [GENERATED_PREFIX] in FK-safe order.
     * Real user data is never touched.
     */
    suspend fun clearGeneratedTestData() {
        database.withTransaction {
            scheduledTaskDao.deleteTaskSongsByTaskIdPrefix(GENERATED_PREFIX)
            scheduledTaskDao.deleteTasksByIdPrefix(GENERATED_PREFIX)
            scheduledTaskDao.deleteTaskSongsBySongIdPrefix(GENERATED_PREFIX)
            practiceLogDao.deleteBySongIdPrefix(GENERATED_PREFIX)
            masteryHistoryDao.deleteBySongIdPrefix(GENERATED_PREFIX)
            songDao.deleteByIdPrefix(GENERATED_PREFIX)
        }
        DebugLog.d("DeveloperRepository", "clearGeneratedTestData()")
        onRecalculate()
    }

    /**
     * Inserts [n] MISSED scheduled tasks dated for the last [n] configured practice days.
     * Each task references one active song (round-robin). IDs carry [GENERATED_PREFIX] so
     * [clearGeneratedTestData] removes them.
     *
     * Idempotent (M29, report §3.3): repeat calls first delete any previously-generated
     * `sample-missed-` rows, so tapping this twice replaces rather than throws
     * `SQLiteConstraintException` on the deterministic date-derived IDs.
     */
    suspend fun simulateMissedDays(n: Int) {
        val settings = settingsRepository.settings.first()
        val activeSongs = songRepository.getActiveSongs()
        if (activeSongs.isEmpty() || n <= 0) return

        val todayDate = today()
        val now = nowMillis()
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE

        val practiceDates = generateSequence(todayDate.minusDays(1)) { it.minusDays(1) }
            .filter { it.dayOfWeek in settings.practiceDays }
            .take(n)
            .toList()

        database.withTransaction {
            scheduledTaskDao.deleteTaskSongsByTaskIdPrefix(MISSED_DAYS_PREFIX)
            scheduledTaskDao.deleteTasksByIdPrefix(MISSED_DAYS_PREFIX)
            practiceDates.forEachIndexed { index, date ->
                val song = activeSongs[index % activeSongs.size]
                val taskId = "$MISSED_DAYS_PREFIX${date.format(fmt)}"
                scheduledTaskDao.insertTask(
                    ScheduledTaskEntity(
                        id = taskId,
                        scheduledDate = date.format(fmt),
                        status = "MISSED",
                        isOptionalReview = false,
                        isGrouped = false,
                        createdAt = now,
                        updatedAt = now,
                    )
                )
                scheduledTaskDao.insertTaskSong(
                    ScheduledTaskSongEntity(
                        taskId = taskId,
                        songId = song.id,
                        allocatedMinutes = settings.sessionLengthMinutes,
                        displayOrder = 0,
                    )
                )
            }
        }
        DebugLog.d("DeveloperRepository", "simulateMissedDays($n): inserted ${practiceDates.size} MISSED tasks")
        onRecalculate()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Simulation
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Toggles vacation mode. When activating, sets a 7-day window starting today.
     * When deactivating, clears the vacation dates.
     */
    suspend fun toggleVacation() {
        val current = settingsRepository.settings.first()
        if (current.vacationModeEnabled) {
            settingsRepository.setVacationMode(false)
            settingsRepository.setVacationDates(null, null)
        } else {
            val start = today()
            val end = start.plusDays(6)
            settingsRepository.setVacationDates(start, end)
            settingsRepository.setVacationMode(true)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Inspection
    // ─────────────────────────────────────────────────────────────────────────

    /** Current row counts for every table. */
    suspend fun databaseCounts(): DbCounts {
        val allSongs = songDao.getAll()
        return DbCounts(
            activeSongs = allSongs.count { it.status == "ACTIVE" },
            retiredSongs = allSongs.count { it.status == "RETIRED" },
            practiceLogs = practiceLogDao.totalCount(),
            masteryHistory = masteryHistoryDao.count(),
            scheduledTasks = scheduledTaskDao.count(),
            taskSongs = scheduledTaskDao.countTaskSongs(),
        )
    }

    /**
     * Computes today's priority score for every active song.
     * Returns an empty list when there are no active songs.
     */
    suspend fun priorityScores(): List<SongPriorityScore> {
        val input = SchedulerInput(
            activeSongs = songRepository.getActiveSongs(),
            practiceLogs = practiceLogRepository.getAllLogs(),
            existingTasks = scheduleRepository.getAllTasks(),
            settings = settingsRepository.settings.first(),
            today = today(),
            schedulingStates = songSchedulingStateRepository?.getAll() ?: emptyMap(),
        )
        return scheduler.calculatePriorityScores(input, today())
    }

    /**
     * Builds a human-readable debug snapshot: DB counts, key settings, and today's
     * priority-score table. Used for both Logcat output and `.txt` file export.
     */
    suspend fun buildDebugSnapshot(): String {
        val counts = databaseCounts()
        val settings = settingsRepository.settings.first()
        val scores = priorityScores()
        val todayStr = today().format(DateTimeFormatter.ISO_LOCAL_DATE)

        val sb = StringBuilder()
        sb.appendLine("=== Glissanki Debug Snapshot ===")
        sb.appendLine("Date: $todayStr")
        sb.appendLine()
        sb.appendLine("--- Database Counts ---")
        sb.appendLine("Songs:           ${counts.activeSongs} active, ${counts.retiredSongs} retired")
        sb.appendLine("Practice logs:   ${counts.practiceLogs}")
        sb.appendLine("Mastery history: ${counts.masteryHistory}")
        sb.appendLine("Scheduled tasks: ${counts.scheduledTasks} (${counts.taskSongs} task-songs)")
        sb.appendLine()
        sb.appendLine("--- Settings ---")
        sb.appendLine("Practice days:   ${settings.practiceDays.map { it.name.take(3) }.sorted().joinToString()}")
        sb.appendLine("Session length:  ${settings.sessionLengthMinutes} min")
        sb.appendLine("Max sessions:    ${settings.maxSessionsPerDay}")
        sb.appendLine("Vacation mode:   ${settings.vacationModeEnabled}" +
            if (settings.vacationModeEnabled) " (${settings.vacationStartDate} → ${settings.vacationEndDate})" else "")
        sb.appendLine()
        sb.appendLine("--- Priority Scores (today: $todayStr) ---")
        if (scores.isEmpty()) {
            sb.appendLine("(no active songs)")
        } else {
            sb.appendLine("%-30s %6s %5s %3s/%3s  base  diff  nmfp  rate  miss missN  due".format(
                "Song ID", "Score", "Days", "Int", "Tgt"))
            scores.forEach { s ->
                sb.appendLine("%-30s %6.3f %5d %3d/%3d  %.2f  %.2f  %.2f  %.2f  %.2f  %4d  %s".format(
                    s.songId.take(30), s.score, s.daysSincePractice,
                    s.daysSincePractice, s.targetInterval,
                    s.baseUrgency, s.difficultyModifier, s.needsMorePracticeModifier,
                    s.ratingModifier, s.missedModifier, s.missedDueCount,
                    if (s.isDue) "DUE" else "opt"))
            }
        }
        return sb.toString()
    }
}

/** Row counts for every database table, used in the Developer Tools UI and debug snapshots. */
data class DbCounts(
    val activeSongs: Int,
    val retiredSongs: Int,
    val practiceLogs: Int,
    val masteryHistory: Int,
    val scheduledTasks: Int,
    val taskSongs: Int,
)
