package com.glissanki.domain.usecase

import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * JVM unit tests for [CsvExporter].
 */
class CsvExporterTest {

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun song(
        id: String,
        title: String,
        instrument: String = "Piano",
    ) = Song(
        id = id,
        title = title,
        composerArtist = "",
        instrument = instrument,
        difficulty = 3,
        masteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private fun log(
        id: String = "log-$nextId",
        songId: String? = "song-1",
        practiceDate: LocalDate = LocalDate.of(2026, 6, 1),
        completedAt: Instant = Instant.EPOCH,
        durationMinutes: Int = 25,
        rating: SessionRating = SessionRating.NORMAL,
        notes: String = "",
        masteryLevelAfter: MasteryLevel = MasteryLevel.NEW_UNFAMILIAR,
        achievedTempoBpm: Int? = null,
    ) = PracticeLog(
        id = id,
        songId = songId,
        startedAt = Instant.EPOCH,
        completedAt = completedAt,
        practiceDate = practiceDate,
        durationMinutes = durationMinutes,
        rating = rating,
        notes = notes,
        masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
        masteryLevelAfter = masteryLevelAfter,
        wasScheduled = false,
        scheduledTaskId = null,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        achievedTempoBpm = achievedTempoBpm,
    )

    private var nextIdCounter = 0
    private val nextId: Int get() = ++nextIdCounter

    /** Splits a CSV blob into its CRLF-terminated lines (dropping the trailing empty split). */
    private fun lines(csv: String): List<String> = csv.split("\r\n").dropLast(1)

    // ─────────────────────────────────────────────────────────────────────────
    // Empty data
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `empty songs and logs produce header row only`() {
        val csv = CsvExporter.export(songs = emptyList(), logs = emptyList())

        val rows = lines(csv)
        assertEquals(1, rows.size)
        assertEquals(
            "Song Title,Instrument,Practice Date,Duration (min),Rating,Mastery Level After,Achieved Tempo (BPM),Notes",
            rows[0],
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Typical data
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `typical data emits one row per log joined against its song`() {
        val songs = listOf(
            song(id = "song-1", title = "Clair de Lune", instrument = "Piano"),
            song(id = "song-2", title = "Prelude in C", instrument = "Piano"),
        )
        val logs = listOf(
            log(
                songId = "song-1",
                practiceDate = LocalDate.of(2026, 6, 2),
                durationMinutes = 30,
                rating = SessionRating.EASY,
                masteryLevelAfter = MasteryLevel.LEARNING_SECTIONS,
                achievedTempoBpm = 92,
                notes = "Went well",
            ),
            log(
                songId = "song-2",
                practiceDate = LocalDate.of(2026, 6, 1),
                durationMinutes = 15,
                rating = SessionRating.HARD,
                masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                achievedTempoBpm = null,
                notes = "",
            ),
        )

        val rows = lines(CsvExporter.export(songs, logs))

        assertEquals(3, rows.size) // header + 2 data rows

        // Sorted by practiceDate ascending: song-2's 2026-06-01 log comes before song-1's 2026-06-02 log.
        assertEquals(
            "Prelude in C,Piano,2026-06-01,15,HARD,New / unfamiliar,,",
            rows[1],
        )
        assertEquals(
            "Clair de Lune,Piano,2026-06-02,30,EASY,Learning sections,92,Went well",
            rows[2],
        )
    }

    @Test
    fun `songless log is labelled Log time only with no instrument`() {
        val logs = listOf(log(songId = null, durationMinutes = 10))

        val rows = lines(CsvExporter.export(songs = emptyList(), logs = logs))

        assertEquals(2, rows.size)
        assertTrue(rows[1].startsWith("Log time only,,"))
    }

    @Test
    fun `log referencing a missing song is labelled Unknown song`() {
        val logs = listOf(log(songId = "deleted-song", durationMinutes = 10))

        val rows = lines(CsvExporter.export(songs = emptyList(), logs = logs))

        assertEquals(2, rows.size)
        assertTrue(rows[1].startsWith("Unknown song,,"))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Special-character escaping (RFC 4180)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `field containing a comma is quoted`() {
        val songs = listOf(song(id = "song-1", title = "Waltz, Op. 64 No. 2"))
        val logs = listOf(log(songId = "song-1"))

        val rows = lines(CsvExporter.export(songs, logs))

        assertTrue(rows[1].startsWith("\"Waltz, Op. 64 No. 2\","))
    }

    @Test
    fun `field containing a double quote is quoted and the quote is doubled`() {
        val songs = listOf(song(id = "song-1", title = "The \"Moonlight\" Sonata"))
        val logs = listOf(log(songId = "song-1"))

        val rows = lines(CsvExporter.export(songs, logs))

        assertTrue(rows[1].startsWith("\"The \"\"Moonlight\"\" Sonata\","))
    }

    @Test
    fun `field containing a newline is quoted and the newline preserved inside the quotes`() {
        val songs = listOf(song(id = "song-1", title = "Etude"))
        val logs = listOf(log(songId = "song-1", notes = "Line one\nLine two"))

        val csv = CsvExporter.export(songs, logs)

        // The embedded newline must NOT be treated as a row separator by our own naive
        // CRLF-based `lines()` splitter, so split on the real row terminator directly.
        val dataRow = csv.substringAfter("\r\n")
        assertEquals("Etude,Piano,2026-06-01,25,NORMAL,New / unfamiliar,,\"Line one\nLine two\"\r\n", dataRow)
    }

    @Test
    fun `field containing a lone carriage return is quoted`() {
        val songs = listOf(song(id = "song-1", title = "Etude"))
        val logs = listOf(log(songId = "song-1", notes = "Weird\rnotes"))

        val csv = CsvExporter.export(songs, logs)
        val dataRow = csv.substringAfter("\r\n")

        assertEquals("Etude,Piano,2026-06-01,25,NORMAL,New / unfamiliar,,\"Weird\rnotes\"\r\n", dataRow)
    }

    @Test
    fun `field needing no escaping is emitted unquoted`() {
        val songs = listOf(song(id = "song-1", title = "Simple Title"))
        val logs = listOf(log(songId = "song-1", notes = "plain notes"))

        val rows = lines(CsvExporter.export(songs, logs))

        assertEquals("Simple Title,Piano,2026-06-01,25,NORMAL,New / unfamiliar,,plain notes", rows[1])
    }
}
