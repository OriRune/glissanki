package com.glissanki.domain.usecase

import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Song
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// ─────────────────────────────────────────────────────────────────────────────
// Data classes returned by StatsAggregator
// ─────────────────────────────────────────────────────────────────────────────

/**
 * One weekly bucket for a time-series chart.
 *
 * @param weekStart The Monday that starts this week (inclusive).
 * @param totalMinutes Sum of [PracticeLog.durationMinutes] for logs in this week.
 * @param sessionCount Number of logs in this week.
 */
data class WeeklyBucket(
    val weekStart: LocalDate,
    val totalMinutes: Int,
    val sessionCount: Int,
)

/**
 * Aggregated practice time for a single song.
 *
 * @param songId Corresponds to [Song.id].
 * @param title Display title; falls back to "Unknown song" if the song is missing.
 * @param totalMinutes Sum of all practice minutes for this song across all time.
 * @param sessionCount Number of practice logs for this song.
 */
data class SongTotal(
    val songId: String,
    val title: String,
    val totalMinutes: Int,
    val sessionCount: Int,
)

/**
 * Aggregated practice time for one instrument.
 *
 * @param instrument The [Song.instrument] value (or "Unknown" when blank/missing).
 * @param totalMinutes Sum of all practice minutes for songs with this instrument.
 */
data class InstrumentTotal(
    val instrument: String,
    val totalMinutes: Int,
)

/**
 * Mastery-level progression data for one song, suitable for rendering as a sparkline.
 *
 * @param songId Corresponds to [Song.id].
 * @param title Display title of the song.
 * @param points Ordered list of mastery levels (oldest → newest) as [com.glissanki.domain.model.MasteryLevel.level]
 *   integers (1–7). Derived from [MasteryHistoryEntry.newLevel] values plus the song's
 *   current mastery level when it differs from the last history entry.
 */
data class MasterySparkline(
    val songId: String,
    val title: String,
    val points: List<Int>,
)

// ─────────────────────────────────────────────────────────────────────────────
// Aggregator
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Pure stats aggregation object — no repositories, no Android context, no time dependencies
 * beyond the injected [today] parameter. Mirrors the testability approach of
 * [StreakCalculator] and [com.glissanki.domain.scheduler.BasicPracticeScheduler].
 */
object StatsAggregator {

    /**
     * Returns [weeks] Monday-anchored weekly buckets ending with the week that contains [today].
     *
     * Empty weeks are included as zero-value entries so time-series charts always display
     * [weeks] columns. Logs before the window start are ignored.
     *
     * @param logs All practice logs to aggregate (any date range; older ones are discarded).
     * @param today The reference date; the current week ends here.
     * @param weeks Number of weeks to include (default 12 ≈ 3 months).
     */
    fun weeklyBuckets(
        logs: List<PracticeLog>,
        today: LocalDate,
        weeks: Int = 12,
    ): List<WeeklyBucket> {
        // Monday of the week containing today.
        val currentWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val windowStart = currentWeekStart.minusWeeks((weeks - 1).toLong())

        // Accumulate (minutes, count) per week index (0 = oldest week).
        val byIndex = mutableMapOf<Int, Pair<Int, Int>>()
        for (log in logs) {
            val logWeekStart = log.practiceDate
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            if (logWeekStart.isBefore(windowStart)) continue
            val index = ((logWeekStart.toEpochDay() - windowStart.toEpochDay()) / 7).toInt()
            if (index >= weeks) continue
            val (prevMin, prevCount) = byIndex[index] ?: (0 to 0)
            byIndex[index] = (prevMin + log.durationMinutes) to (prevCount + 1)
        }

        return (0 until weeks).map { i ->
            val (minutes, count) = byIndex[i] ?: (0 to 0)
            WeeklyBucket(
                weekStart = windowStart.plusWeeks(i.toLong()),
                totalMinutes = minutes,
                sessionCount = count,
            )
        }
    }

    /**
     * Returns per-song practice totals sorted by total minutes descending.
     *
     * Songs with zero practice time are excluded. Songs whose id is not in [songsById]
     * (e.g. a log for a deleted song) are labelled "Unknown song". Song-less "log time only"
     * logs ([PracticeLog.songId] null) have no song to attribute the time to and are excluded
     * (their minutes still count in [weeklyBuckets]).
     */
    fun bySong(
        logs: List<PracticeLog>,
        songsById: Map<String, Song>,
    ): List<SongTotal> =
        logs
            .filter { it.songId != null }
            .groupBy { it.songId!! }
            .map { (songId, songLogs) ->
                SongTotal(
                    songId = songId,
                    title = songsById[songId]?.title ?: "Unknown song",
                    totalMinutes = songLogs.sumOf { it.durationMinutes },
                    sessionCount = songLogs.size,
                )
            }
            .filter { it.totalMinutes > 0 }
            .sortedByDescending { it.totalMinutes }

    /**
     * Returns per-instrument practice totals sorted by total minutes descending.
     *
     * A log whose [PracticeLog.songId] is not found in [songsById], or whose
     * song has a blank instrument, is attributed to "Unknown". Song-less "log time only"
     * logs ([PracticeLog.songId] null) aren't attributable to any instrument and are excluded.
     */
    fun byInstrument(
        logs: List<PracticeLog>,
        songsById: Map<String, Song>,
    ): List<InstrumentTotal> =
        logs
            .mapNotNull { log -> log.songId?.let { it to log } }
            .groupBy(
                keySelector = { (songId, _) ->
                    val instr = songsById[songId]?.instrument?.trim()
                    if (instr.isNullOrBlank()) "Unknown" else instr
                },
                valueTransform = { (_, log) -> log },
            )
            .map { (instrument, instrLogs) ->
                InstrumentTotal(
                    instrument = instrument,
                    totalMinutes = instrLogs.sumOf { it.durationMinutes },
                )
            }
            .filter { it.totalMinutes > 0 }
            .sortedByDescending { it.totalMinutes }

    /**
     * Returns achieved-tempo points for [logs] (already filtered to one song), oldest → newest,
     * suitable for rendering with [com.glissanki.ui.components.SparklineChart] on Song Detail.
     *
     * Skips sessions with no recorded [PracticeLog.achievedTempoBpm] (M38 didn't backfill tempo
     * for pre-existing logs, and it's optional per session going forward). Ordered by
     * [PracticeLog.completedAt] ascending — the same field [com.glissanki.data.db.dao.PracticeLogDao]
     * uses (descending) to order a song's logs, so this is just that order reversed to oldest-first
     * for a left-to-right chart. Unlike [masterySparklines], there's no separate history table to
     * source from (M38 deliberately didn't add one) — this derives points directly from the raw logs.
     *
     * @param logs Practice logs for a single song (any order; sorted internally). Passing logs for
     *   multiple songs will silently interleave their tempo points — callers must pre-filter to one song.
     */
    fun tempoSparkline(logs: List<PracticeLog>): List<Int> =
        logs
            .filter { it.achievedTempoBpm != null }
            .sortedBy { it.completedAt }
            .map { it.achievedTempoBpm!! }

    /**
     * Returns mastery sparklines for songs that have ≥1 mastery history entry, sorted by title.
     *
     * Each sparkline's [MasterySparkline.points] list contains
     * [com.glissanki.domain.model.MasteryLevel.level] values (1–7) from oldest to newest
     * history entry. The song's current mastery level is appended when it differs from the
     * last history point — this captures any manual changes made after the last log entry.
     *
     * @param masteryHistory All mastery history entries for all songs (any order; sorted internally).
     * @param songs All songs (active + retired) — used to resolve titles and current mastery levels.
     */
    fun masterySparklines(
        masteryHistory: List<MasteryHistoryEntry>,
        songs: List<Song>,
    ): List<MasterySparkline> {
        val songsById = songs.associateBy { it.id }
        return masteryHistory
            .groupBy { it.songId }
            .filter { (_, entries) -> entries.isNotEmpty() }
            .map { (songId, entries) ->
                val ordered = entries.sortedBy { it.changedAt } // oldest → newest
                val points = ordered.map { it.newLevel.level }.toMutableList()
                val currentLevel = songsById[songId]?.masteryLevel?.level
                if (currentLevel != null && currentLevel != points.last()) {
                    points += currentLevel
                }
                MasterySparkline(
                    songId = songId,
                    title = songsById[songId]?.title ?: "Unknown song",
                    points = points,
                )
            }
            .sortedBy { it.title }
    }
}
