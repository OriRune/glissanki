package com.glissanki.domain.usecase

import com.glissanki.domain.model.MasteryChangeSource
import com.glissanki.domain.model.MasteryHistoryEntry
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [StatsAggregator].
 *
 * All tests use Monday 2026-06-22 as the reference "today" so that Monday-anchor
 * logic for weekly buckets is deterministic.
 */
class StatsAggregatorTest {

    companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 6, 22) // Monday
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun log(
        id: String = "log-$nextId",
        songId: String? = "song-1",
        practiceDate: LocalDate = TODAY,
        durationMinutes: Int = 25,
        completedAt: Instant = Instant.EPOCH,
        achievedTempoBpm: Int? = null,
    ) = PracticeLog(
        id = id,
        songId = songId,
        startedAt = Instant.EPOCH,
        completedAt = completedAt,
        practiceDate = practiceDate,
        durationMinutes = durationMinutes,
        rating = SessionRating.NORMAL,
        notes = "",
        masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
        masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        achievedTempoBpm = achievedTempoBpm,
    )

    private fun song(
        id: String,
        title: String,
        instrument: String = "Piano",
        status: SongStatus = SongStatus.ACTIVE,
        masteryLevel: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
    ) = Song(
        id = id,
        title = title,
        composerArtist = "",
        instrument = instrument,
        difficulty = 3,
        masteryLevel = masteryLevel,
        needsMoreFrequentPractice = false,
        status = status,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private fun historyEntry(
        id: String = "h-$nextId",
        songId: String,
        newLevel: MasteryLevel,
        changedAt: Instant = Instant.EPOCH,
    ) = MasteryHistoryEntry(
        id = id,
        songId = songId,
        changedAt = changedAt,
        oldLevel = MasteryLevel.NEW_UNFAMILIAR,
        newLevel = newLevel,
        source = MasteryChangeSource.PRACTICE_COMPLETION,
        practiceLogId = null,
    )

    private var nextIdCounter = 0
    private val nextId: Int get() = ++nextIdCounter

    // ─────────────────────────────────────────────────────────────────────────
    // weeklyBuckets
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `weeklyBuckets returns 12 buckets for empty log list`() {
        val buckets = StatsAggregator.weeklyBuckets(emptyList(), TODAY)
        assertEquals(12, buckets.size)
    }

    @Test
    fun `weeklyBuckets all-zero for empty logs`() {
        val buckets = StatsAggregator.weeklyBuckets(emptyList(), TODAY)
        assertTrue(buckets.all { it.totalMinutes == 0 && it.sessionCount == 0 })
    }

    @Test
    fun `weeklyBuckets last bucket starts on Monday containing today`() {
        val buckets = StatsAggregator.weeklyBuckets(emptyList(), TODAY)
        // TODAY = Monday 2026-06-22 — already a Monday, so last bucket start = TODAY.
        assertEquals(TODAY, buckets.last().weekStart)
    }

    @Test
    fun `weeklyBuckets first bucket starts 11 weeks before last`() {
        val buckets = StatsAggregator.weeklyBuckets(emptyList(), TODAY)
        assertEquals(buckets.last().weekStart.minusWeeks(11), buckets.first().weekStart)
    }

    @Test
    fun `weeklyBuckets log in current week goes into last bucket`() {
        val l = log(practiceDate = TODAY, durationMinutes = 30)
        val buckets = StatsAggregator.weeklyBuckets(listOf(l), TODAY)
        assertEquals(30, buckets.last().totalMinutes)
        assertEquals(1, buckets.last().sessionCount)
    }

    @Test
    fun `weeklyBuckets log older than 12 weeks is excluded`() {
        val oldDate = TODAY.minusWeeks(13)
        val l = log(practiceDate = oldDate, durationMinutes = 60)
        val buckets = StatsAggregator.weeklyBuckets(listOf(l), TODAY)
        assertTrue(buckets.all { it.totalMinutes == 0 })
    }

    @Test
    fun `weeklyBuckets two logs in same week aggregate correctly`() {
        // TODAY = Monday. Tuesday (TODAY+1) is in the same Monday-anchored week.
        val l1 = log(id = "a", practiceDate = TODAY, durationMinutes = 25)
        val l2 = log(id = "b", practiceDate = TODAY.plusDays(1), durationMinutes = 30) // Tuesday, same week
        val buckets = StatsAggregator.weeklyBuckets(listOf(l1, l2), TODAY)
        assertEquals(55, buckets.last().totalMinutes)
        assertEquals(2, buckets.last().sessionCount)
    }

    @Test
    fun `weeklyBuckets logs in separate weeks land in correct buckets`() {
        val thisWeek = log(id = "a", practiceDate = TODAY, durationMinutes = 20)
        val lastWeek = log(id = "b", practiceDate = TODAY.minusWeeks(1), durationMinutes = 40)
        val buckets = StatsAggregator.weeklyBuckets(listOf(thisWeek, lastWeek), TODAY)
        assertEquals(20, buckets.last().totalMinutes)
        assertEquals(40, buckets[buckets.size - 2].totalMinutes)
    }

    @Test
    fun `weeklyBuckets Monday anchor — log on Sunday before today lands in prior week`() {
        // TODAY = Monday 2026-06-22. Sunday before = 2026-06-21 (last week).
        val sunday = TODAY.minusDays(1)
        val l = log(practiceDate = sunday, durationMinutes = 25)
        val buckets = StatsAggregator.weeklyBuckets(listOf(l), TODAY)
        // Sunday belongs to the week starting 2026-06-15 (previous Monday).
        assertEquals(25, buckets[buckets.size - 2].totalMinutes)
        assertEquals(0, buckets.last().totalMinutes)
    }

    @Test
    fun `weeklyBuckets song-less log-time-only session still counts toward the week's total`() {
        val l = log(songId = null, practiceDate = TODAY, durationMinutes = 40)
        val buckets = StatsAggregator.weeklyBuckets(listOf(l), TODAY)
        assertEquals(40, buckets.last().totalMinutes)
        assertEquals(1, buckets.last().sessionCount)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // dailyPracticeMinutes
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `dailyPracticeMinutes returns 90 all-zero buckets for empty log list`() {
        val buckets = StatsAggregator.dailyPracticeMinutes(emptyList(), TODAY)
        assertEquals(90, buckets.size)
        assertTrue(buckets.all { it.minutes == 0 })
    }

    @Test
    fun `dailyPracticeMinutes date range is oldest to newest inclusive of today`() {
        val buckets = StatsAggregator.dailyPracticeMinutes(emptyList(), TODAY, days = 90)
        assertEquals(TODAY.minusDays(89), buckets.first().date)
        assertEquals(TODAY, buckets.last().date)
    }

    @Test
    fun `dailyPracticeMinutes single day with logs sums correctly and other days stay zero`() {
        val l = log(practiceDate = TODAY, durationMinutes = 45)
        val buckets = StatsAggregator.dailyPracticeMinutes(listOf(l), TODAY)
        assertEquals(45, buckets.last().minutes)
        assertTrue(buckets.dropLast(1).all { it.minutes == 0 })
    }

    @Test
    fun `dailyPracticeMinutes multiple logs on the same day sum correctly`() {
        val l1 = log(id = "a", practiceDate = TODAY, durationMinutes = 20)
        val l2 = log(id = "b", practiceDate = TODAY, durationMinutes = 25)
        val buckets = StatsAggregator.dailyPracticeMinutes(listOf(l1, l2), TODAY)
        assertEquals(45, buckets.last().minutes)
    }

    @Test
    fun `dailyPracticeMinutes gap days between practiced days show zero`() {
        val recent = log(id = "a", practiceDate = TODAY, durationMinutes = 10)
        val threeDaysAgo = log(id = "b", practiceDate = TODAY.minusDays(3), durationMinutes = 30)
        val buckets = StatsAggregator.dailyPracticeMinutes(listOf(recent, threeDaysAgo), TODAY)
        assertEquals(10, buckets.last().minutes)
        assertEquals(30, buckets[buckets.size - 1 - 3].minutes)
        // The gap days (offsets 1 and 2 back from today) are zero.
        assertEquals(0, buckets[buckets.size - 2].minutes)
        assertEquals(0, buckets[buckets.size - 3].minutes)
    }

    @Test
    fun `dailyPracticeMinutes log older than the window is excluded`() {
        val oldDate = TODAY.minusDays(90) // exactly 90 days back — outside a 90-day inclusive window
        val l = log(practiceDate = oldDate, durationMinutes = 60)
        val buckets = StatsAggregator.dailyPracticeMinutes(listOf(l), TODAY)
        assertTrue(buckets.all { it.minutes == 0 })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // bySong
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `bySong empty logs returns empty list`() {
        assertTrue(StatsAggregator.bySong(emptyList(), emptyMap()).isEmpty())
    }

    @Test
    fun `bySong aggregates minutes and sessions per song`() {
        val s1 = song("s1", "Song A")
        val logs = listOf(
            log(id = "a", songId = "s1", durationMinutes = 25),
            log(id = "b", songId = "s1", durationMinutes = 30),
        )
        val result = StatsAggregator.bySong(logs, mapOf("s1" to s1))
        assertEquals(1, result.size)
        assertEquals(55, result[0].totalMinutes)
        assertEquals(2, result[0].sessionCount)
        assertEquals("Song A", result[0].title)
    }

    @Test
    fun `bySong sorted descending by minutes`() {
        val songs = mapOf(
            "s1" to song("s1", "A"),
            "s2" to song("s2", "B"),
        )
        val logs = listOf(
            log(id = "a", songId = "s1", durationMinutes = 10),
            log(id = "b", songId = "s2", durationMinutes = 50),
        )
        val result = StatsAggregator.bySong(logs, songs)
        assertEquals("s2", result[0].songId)
        assertEquals("s1", result[1].songId)
    }

    @Test
    fun `bySong uses Unknown song for missing song id`() {
        val logs = listOf(log(id = "a", songId = "missing", durationMinutes = 10))
        val result = StatsAggregator.bySong(logs, emptyMap())
        assertEquals("Unknown song", result[0].title)
    }

    @Test
    fun `bySong excludes song-less log-time-only sessions`() {
        val s1 = song("s1", "Song A")
        val logs = listOf(
            log(id = "a", songId = "s1", durationMinutes = 25),
            log(id = "b", songId = null, durationMinutes = 60),
        )
        val result = StatsAggregator.bySong(logs, mapOf("s1" to s1))
        assertEquals(1, result.size)
        assertEquals(25, result[0].totalMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // byInstrument
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `byInstrument empty logs returns empty list`() {
        assertTrue(StatsAggregator.byInstrument(emptyList(), emptyMap()).isEmpty())
    }

    @Test
    fun `byInstrument groups logs by song instrument`() {
        val songs = mapOf(
            "s1" to song("s1", "A", instrument = "Piano"),
            "s2" to song("s2", "B", instrument = "Guitar"),
        )
        val logs = listOf(
            log(id = "a", songId = "s1", durationMinutes = 30),
            log(id = "b", songId = "s2", durationMinutes = 20),
        )
        val result = StatsAggregator.byInstrument(logs, songs)
        assertEquals(2, result.size)
        assertEquals("Piano", result[0].instrument)   // 30 min > 20 min
        assertEquals(30, result[0].totalMinutes)
    }

    @Test
    fun `byInstrument missing song uses Unknown`() {
        val logs = listOf(log(id = "a", songId = "gone", durationMinutes = 10))
        val result = StatsAggregator.byInstrument(logs, emptyMap())
        assertEquals(1, result.size)
        assertEquals("Unknown", result[0].instrument)
    }

    @Test
    fun `byInstrument blank instrument uses Unknown`() {
        val songs = mapOf("s1" to song("s1", "A", instrument = "  "))
        val logs = listOf(log(id = "a", songId = "s1", durationMinutes = 15))
        val result = StatsAggregator.byInstrument(logs, songs)
        assertEquals("Unknown", result[0].instrument)
    }

    @Test
    fun `byInstrument excludes song-less log-time-only sessions`() {
        val songs = mapOf("s1" to song("s1", "A", instrument = "Piano"))
        val logs = listOf(
            log(id = "a", songId = "s1", durationMinutes = 20),
            log(id = "b", songId = null, durationMinutes = 60),
        )
        val result = StatsAggregator.byInstrument(logs, songs)
        assertEquals(1, result.size)
        assertEquals("Piano", result[0].instrument)
        assertEquals(20, result[0].totalMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // masterySparklines
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `masterySparklines empty history returns empty list`() {
        assertTrue(StatsAggregator.masterySparklines(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun `masterySparklines single entry produces one-point sparkline`() {
        val s = song("s1", "C", masteryLevel = MasteryLevel.LEARNING_SECTIONS)
        val h = historyEntry(songId = "s1", newLevel = MasteryLevel.LEARNING_SECTIONS)
        val result = StatsAggregator.masterySparklines(listOf(h), listOf(s))
        assertEquals(1, result.size)
        assertEquals(listOf(MasteryLevel.LEARNING_SECTIONS.level), result[0].points)
    }

    @Test
    fun `masterySparklines appends current level when different from last history`() {
        val s = song("s1", "D", masteryLevel = MasteryLevel.FROM_MEMORY)
        // History only goes up to SLOW_WITH_REFERENCE; current is FROM_MEMORY.
        val h = historyEntry(
            songId = "s1",
            newLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            changedAt = Instant.ofEpochSecond(1000),
        )
        val result = StatsAggregator.masterySparklines(listOf(h), listOf(s))
        assertEquals(
            listOf(MasteryLevel.SLOW_WITH_REFERENCE.level, MasteryLevel.FROM_MEMORY.level),
            result[0].points,
        )
    }

    @Test
    fun `masterySparklines does not duplicate current level when it matches last history`() {
        val s = song("s1", "E", masteryLevel = MasteryLevel.FROM_MEMORY)
        val h = historyEntry(songId = "s1", newLevel = MasteryLevel.FROM_MEMORY)
        val result = StatsAggregator.masterySparklines(listOf(h), listOf(s))
        assertEquals(listOf(MasteryLevel.FROM_MEMORY.level), result[0].points)
    }

    @Test
    fun `masterySparklines multiple songs sorted by title`() {
        val sZ = song("sz", "Zzz", masteryLevel = MasteryLevel.NEW_UNFAMILIAR)
        val sA = song("sa", "Aaa", masteryLevel = MasteryLevel.NEW_UNFAMILIAR)
        val hz = historyEntry(songId = "sz", newLevel = MasteryLevel.NEW_UNFAMILIAR)
        val ha = historyEntry(songId = "sa", newLevel = MasteryLevel.NEW_UNFAMILIAR)
        val result = StatsAggregator.masterySparklines(listOf(hz, ha), listOf(sZ, sA))
        assertEquals("Aaa", result[0].title)
        assertEquals("Zzz", result[1].title)
    }

    @Test
    fun `masterySparklines orders history points oldest first`() {
        val s = song("s1", "F", masteryLevel = MasteryLevel.FROM_MEMORY)
        val h1 = historyEntry(songId = "s1", newLevel = MasteryLevel.LEARNING_SECTIONS,
            changedAt = Instant.ofEpochSecond(1000)) // older
        val h2 = historyEntry(songId = "s1", newLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            changedAt = Instant.ofEpochSecond(2000)) // newer
        val result = StatsAggregator.masterySparklines(listOf(h2, h1), listOf(s)) // pass in reverse order
        assertEquals(
            listOf(
                MasteryLevel.LEARNING_SECTIONS.level,
                MasteryLevel.SLOW_WITH_REFERENCE.level,
                MasteryLevel.FROM_MEMORY.level,  // appended current
            ),
            result[0].points,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // tempoSparkline
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `tempoSparkline empty logs returns empty list`() {
        assertTrue(StatsAggregator.tempoSparkline(emptyList()).isEmpty())
    }

    @Test
    fun `tempoSparkline all-null-tempo logs returns empty list`() {
        val logs = listOf(
            log(id = "a", completedAt = Instant.ofEpochSecond(1000), achievedTempoBpm = null),
            log(id = "b", completedAt = Instant.ofEpochSecond(2000), achievedTempoBpm = null),
        )
        assertTrue(StatsAggregator.tempoSparkline(logs).isEmpty())
    }

    @Test
    fun `tempoSparkline single log with tempo produces one-point list`() {
        val logs = listOf(
            log(id = "a", completedAt = Instant.ofEpochSecond(1000), achievedTempoBpm = 90),
        )
        assertEquals(listOf(90), StatsAggregator.tempoSparkline(logs))
    }

    @Test
    fun `tempoSparkline skips nulls and preserves oldest-to-newest order`() {
        val logs = listOf(
            log(id = "c", completedAt = Instant.ofEpochSecond(3000), achievedTempoBpm = 120), // newest
            log(id = "a", completedAt = Instant.ofEpochSecond(1000), achievedTempoBpm = 80),   // oldest
            log(id = "b", completedAt = Instant.ofEpochSecond(2000), achievedTempoBpm = null),  // skipped
        )
        assertEquals(listOf(80, 120), StatsAggregator.tempoSparkline(logs))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // tempoMilestoneReached (M38 tempo-milestone nudge)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `exact 3 consecutive hits at L3 fires`() {
        val logs = List(3) { log(achievedTempoBpm = 100) }
        assertTrue(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `only 2 logs total does not fire`() {
        val logs = List(2) { log(achievedTempoBpm = 100) }
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `3rd (oldest of the 3) is a miss does not fire`() {
        val logs = listOf(
            log(id = "newest", achievedTempoBpm = 100),
            log(id = "middle", achievedTempoBpm = 95),
            log(id = "oldest-of-3", achievedTempoBpm = 80), // below target — misses
        )
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `dip in the middle of an otherwise-longer streak resets it`() {
        // 5 logs newest-first: hit, hit, MISS, hit, hit. Naively checking "3 hits somewhere in the
        // last N" would wrongly fire (there are 4 hits total); the correct "last 3 IN A ROW"
        // check must fail because index 2 (part of the most recent 3) is a miss.
        val logs = listOf(
            log(id = "1", achievedTempoBpm = 100), // newest
            log(id = "2", achievedTempoBpm = 95),
            log(id = "3", achievedTempoBpm = null), // dip — missing tempo data
            log(id = "4", achievedTempoBpm = 100),
            log(id = "5", achievedTempoBpm = 100),  // oldest
        )
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `4th-most-recent log missing the target still fires (streak just formed)`() {
        val logs = listOf(
            log(id = "1", achievedTempoBpm = 100),
            log(id = "2", achievedTempoBpm = 100),
            log(id = "3", achievedTempoBpm = 100),
            log(id = "4", achievedTempoBpm = null), // 4th-most-recent doesn't also hit — genuinely new streak
        )
        assertTrue(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `4th-most-recent log also hitting target means streak already existed, does not re-fire`() {
        // 5 logs newest-first, ALL hitting target: the last 3 alone would satisfy a naive check,
        // but the streak was already 3+ long before this session (the 4th-most-recent log also
        // hit), so this completion is a continuation of an existing streak, not the transition
        // into one — must not re-fire (otherwise the snackbar would nag after every subsequent
        // session for as long as the streak continues).
        val logs = List(5) { log(achievedTempoBpm = 100) }
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `exactly 4 logs with the 4th also hitting does not re-fire`() {
        // Same "already existed" case as above but with the minimum number of logs (4) needed to
        // observe it, rather than 5 — the 4th-most-recent is examined even when it's the oldest
        // log passed in at all.
        val logs = List(4) { log(achievedTempoBpm = 100) }
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `wrong mastery level does not fire even with 3 tempo hits`() {
        val logs = List(3) { log(achievedTempoBpm = 100) }
        for (level in MasteryLevel.entries) {
            if (level == MasteryLevel.SLOW_WITH_REFERENCE) continue
            assertFalse(
                "Expected no fire at mastery level $level",
                StatsAggregator.tempoMilestoneReached(
                    recentLogsNewestFirst = logs,
                    targetTempoBpm = 90,
                    currentMasteryLevel = level,
                )
            )
        }
    }

    @Test
    fun `null targetTempoBpm never fires`() {
        val logs = List(3) { log(achievedTempoBpm = 100) }
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = null,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `achieved tempo exactly at target counts as a hit`() {
        val logs = List(3) { log(achievedTempoBpm = 90) }
        assertTrue(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = logs,
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }

    @Test
    fun `empty logs never fires`() {
        assertFalse(
            StatsAggregator.tempoMilestoneReached(
                recentLogsNewestFirst = emptyList(),
                targetTempoBpm = 90,
                currentMasteryLevel = MasteryLevel.SLOW_WITH_REFERENCE,
            )
        )
    }
}
