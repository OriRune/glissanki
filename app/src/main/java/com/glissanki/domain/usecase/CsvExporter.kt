package com.glissanki.domain.usecase

import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Song

/**
 * Pure CSV-export object (M40 step 2) — no repositories, no Android context, mirrors
 * [StatsAggregator]'s "pure aggregation over already-loaded data" convention so it stays
 * trivially unit-testable on the JVM.
 *
 * Produces a spreadsheet-friendly CSV (comma-separated, CRLF line endings, double-quote
 * escaping per RFC 4180) of the practice log, one row per [PracticeLog], joined
 * against [Song] for display fields (title/instrument) that don't live on the log itself.
 */
object CsvExporter {

    /** Column headers, in emission order — kept in one place so the header row and each
     * data row can't drift out of sync. */
    private val HEADERS = listOf(
        "Song Title",
        "Instrument",
        "Practice Date",
        "Duration (min)",
        "Rating",
        "Mastery Level After",
        "Achieved Tempo (BPM)",
        "Notes",
    )

    /**
     * Renders [logs] as a CSV string, joined against [songs] for title/instrument.
     *
     * Rows are ordered by [PracticeLog.practiceDate] then [PracticeLog.completedAt], both
     * ascending, so the export reads chronologically oldest-first in a spreadsheet.
     *
     * A log whose [PracticeLog.songId] is null (a song-less "log time only" session, per
     * [PracticeLog]'s own KDoc) is emitted with title "Log time only". A log whose songId is
     * set but not found in [songs] (e.g. the song was later deleted) is emitted with title
     * "Unknown song" — mirrors [StatsAggregator.bySong]'s identical fallback wording. Both
     * cases leave "Instrument" blank since there's no song to attribute it to.
     *
     * The header row is always emitted, even when [logs] is empty — an "export produced an
     * empty file" result would be indistinguishable from a failed export, whereas a
     * header-only CSV is clearly a valid, empty export.
     */
    fun export(songs: List<Song>, logs: List<PracticeLog>): String {
        val songsById = songs.associateBy { it.id }
        val sortedLogs = logs.sortedWith(compareBy({ it.practiceDate }, { it.completedAt }))

        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",") { escapeCsvField(it) }).append("\r\n")

        for (log in sortedLogs) {
            val song = log.songId?.let { songsById[it] }
            val title = when {
                log.songId == null -> "Log time only"
                song == null -> "Unknown song"
                else -> song.title
            }
            val instrument = song?.instrument ?: ""
            val fields = listOf(
                title,
                instrument,
                log.practiceDate.toString(),
                log.durationMinutes.toString(),
                log.rating.name,
                log.masteryLevelAfter.label,
                log.achievedTempoBpm?.toString() ?: "",
                log.notes,
            )
            sb.append(fields.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        }

        return sb.toString()
    }

    /**
     * RFC 4180 field escaping: a field containing a comma, double quote, or newline (`\n`/`\r`)
     * is wrapped in double quotes, with any internal double quote doubled up. Fields needing no
     * escaping are returned as-is.
     */
    private fun escapeCsvField(field: String): String {
        val needsQuoting = field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return field
        return "\"" + field.replace("\"", "\"\"") + "\""
    }
}
