package com.glissanki.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Room migration tests, run against the exported schemas in `app/schemas/`
 * (report §6 — "zero migration tests despite exported schemas").
 *
 * [MIGRATION_3_4] is the M21 migration that adds
 * [com.glissanki.domain.model.Song.dateAdded] to the songs table.
 *
 * [MIGRATION_4_5] is the M23 migration that makes
 * [com.glissanki.domain.model.PracticeLog.songId] nullable (report §4.3 item 7).
 *
 * [MIGRATION_6_7] is the M33 migration that adds the `song_scheduling_state` table and
 * backfills it by replaying each song's existing log history.
 *
 * [MIGRATION_7_8] is the M34 migration that adds the nullable
 * [com.glissanki.domain.model.Song.estimatedDurationMinutes] column (Daily Time Budget).
 *
 * [MIGRATION_8_9] is the M35b migration that adds [com.glissanki.domain.model.Song.notes] and
 * [com.glissanki.domain.model.Song.referenceLinks] (defaulting to `''` and `'[]'`).
 *
 * [MIGRATION_9_10] is the M35c migration that adds the `song_tags` junction table
 * (see [com.glissanki.data.db.entities.SongTagEntity]).
 *
 * [MIGRATION_10_11] is the M35d migration that adds the `setlists` + `setlist_songs` tables
 * (see [com.glissanki.data.db.entities.SetlistEntity]).
 *
 * [MIGRATION_11_12] is the M36a migration that adds the nullable `setlists.performance_date`
 * column (see [com.glissanki.data.db.entities.SetlistEntity.performanceDate]).
 *
 * [MIGRATION_12_13] is the M37a migration that adds the `sections` table and the nullable
 * `practice_logs.section_id` column (see [com.glissanki.data.db.entities.SectionEntity]).
 *
 * [MIGRATION_13_14] is the M37b migration that adds the nullable
 * `scheduled_task_songs.section_id` column (see
 * [com.glissanki.data.db.entities.ScheduledTaskSongEntity.sectionId]).
 *
 * [MIGRATION_14_15] is the M38 migration that adds nullable tempo-tracking columns:
 * `songs.target_tempo_bpm`, `sections.target_tempo_bpm`, and `practice_logs.achieved_tempo_bpm`.
 *
 * [MIGRATION_15_16] is the M40 Step 7 migration that adds the `practice_logs.has_recording`
 * column (defaulting to false/0 — see [com.glissanki.domain.model.PracticeLog.hasRecording]).
 */
@RunWith(AndroidJUnit4::class)
class GlissankiDatabaseMigrationTest {

    private val testDb = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        GlissankiDatabase::class.java,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_1_2 — adds songs.arranger (M20)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV1Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, instrument, difficulty,
            mastery_level, needs_more_frequent_practice,
            status, created_at, updated_at, retired_at
        ) VALUES (
            '$id', 'Test Song', 'Composer', 'Piano', 3,
            1, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL
        )
    """.trimIndent()

    @Test
    fun migrate1To2_addsArrangerColumnWithEmptyDefault() {
        helper.createDatabase(testDb, 1).apply {
            execSQL(seedV1Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 2, true, GlissankiDatabase.MIGRATION_1_2)

        db.query("SELECT arranger, title FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(cursor.getColumnIndexOrThrow("arranger")))
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_2_3 — adds songs.schedule_double_sessions (M22)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV2Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice,
            status, created_at, updated_at, retired_at
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL
        )
    """.trimIndent()

    @Test
    fun migrate2To3_addsScheduleDoubleSessionsColumnDefaultingFalse() {
        helper.createDatabase(testDb, 2).apply {
            execSQL(seedV2Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 3, true, GlissankiDatabase.MIGRATION_2_3)

        db.query("SELECT schedule_double_sessions FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("schedule_double_sessions")))
        }
    }

    private fun seedV3Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL
        )
    """.trimIndent()

    @Test
    fun migrate3To4_addsAndBackfillsDateAdded() {
        // 2026-01-15T00:00:00Z — an arbitrary fixed created_at to backfill from.
        val createdAtMillis = 1_768_435_200_000L

        helper.createDatabase(testDb, 3).apply {
            execSQL(seedV3Song("s1", createdAtMillis))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 4, true, GlissankiDatabase.MIGRATION_3_4)

        db.query("SELECT date_added FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            val dateAdded = cursor.getString(cursor.getColumnIndexOrThrow("date_added"))
            // Backfilled from created_at (localtime), not left at the ALTER TABLE placeholder.
            assertNotEquals("1970-01-01", dateAdded)
            assertTrue(
                "Expected an ISO-8601 date, got '$dateAdded'",
                Regex("""\d{4}-\d{2}-\d{2}""").matches(dateAdded),
            )
        }
    }

    @Test
    fun migrate3To4_preservesExistingSongRows() {
        helper.createDatabase(testDb, 3).apply {
            execSQL(seedV3Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 4, true, GlissankiDatabase.MIGRATION_3_4)

        db.query(
            "SELECT title, composer_artist, difficulty, status FROM songs WHERE id = 's1'"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
            assertEquals("Composer", cursor.getString(cursor.getColumnIndexOrThrow("composer_artist")))
            assertEquals(3, cursor.getInt(cursor.getColumnIndexOrThrow("difficulty")))
            assertEquals("ACTIVE", cursor.getString(cursor.getColumnIndexOrThrow("status")))
        }
    }

    @Test
    fun migrate3To4_multipleRows_allBackfilled() {
        helper.createDatabase(testDb, 3).apply {
            execSQL(seedV3Song("s1", 1_000L))
            execSQL(seedV3Song("s2", 2_000L))
            execSQL(seedV3Song("s3", 3_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 4, true, GlissankiDatabase.MIGRATION_3_4)

        db.query("SELECT id, date_added FROM songs ORDER BY id").use { cursor ->
            var count = 0
            while (cursor.moveToNext()) {
                count++
                val dateAdded = cursor.getString(cursor.getColumnIndexOrThrow("date_added"))
                assertNotEquals("1970-01-01", dateAdded)
            }
            assertEquals(3, count)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_4_5 — nullable practice_logs.song_id (M23, report §4.3 item 7)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV4Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01'
        )
    """.trimIndent()

    private fun seedV4PracticeLog(id: String, songId: String, completedAtMillis: Long) = """
        INSERT INTO practice_logs (
            id, song_id, started_at, completed_at, practice_date, duration_minutes,
            rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
            scheduled_task_id, created_at, updated_at
        ) VALUES (
            '$id', '$songId', ${completedAtMillis - 1_500_000}, $completedAtMillis, '2026-01-15', 25,
            'NORMAL', '', 1, 1, 0,
            NULL, $completedAtMillis, $completedAtMillis
        )
    """.trimIndent()

    @Test
    fun migrate4To5_preservesExistingPracticeLogRows() {
        helper.createDatabase(testDb, 4).apply {
            execSQL(seedV4Song("s1", 1_000L))
            execSQL(seedV4PracticeLog("l1", "s1", 2_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 5, true, GlissankiDatabase.MIGRATION_4_5)

        db.query("SELECT song_id, duration_minutes, rating FROM practice_logs WHERE id = 'l1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("s1", cursor.getString(cursor.getColumnIndexOrThrow("song_id")))
            assertEquals(25, cursor.getInt(cursor.getColumnIndexOrThrow("duration_minutes")))
            assertEquals("NORMAL", cursor.getString(cursor.getColumnIndexOrThrow("rating")))
        }
    }

    @Test
    fun migrate4To5_songIdColumnAcceptsNull() {
        helper.createDatabase(testDb, 4).apply {
            execSQL(seedV4Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 5, true, GlissankiDatabase.MIGRATION_4_5)

        // Would throw (NOT NULL constraint failed) if the migration hadn't relaxed song_id.
        db.execSQL(
            """
            INSERT INTO practice_logs (
                id, song_id, started_at, completed_at, practice_date, duration_minutes,
                rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                scheduled_task_id, created_at, updated_at
            ) VALUES (
                'l-null', NULL, 1000, 2000, '2026-01-15', 30,
                'NORMAL', '', 1, 1, 0,
                NULL, 2000, 2000
            )
            """.trimIndent()
        )

        db.query("SELECT song_id FROM practice_logs WHERE id = 'l-null'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("song_id")))
        }
    }

    @Test
    fun migrate4To5_multipleRows_allPreserved() {
        helper.createDatabase(testDb, 4).apply {
            execSQL(seedV4Song("s1", 1_000L))
            execSQL(seedV4Song("s2", 2_000L))
            execSQL(seedV4PracticeLog("l1", "s1", 3_000L))
            execSQL(seedV4PracticeLog("l2", "s2", 4_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 5, true, GlissankiDatabase.MIGRATION_4_5)

        db.query("SELECT id FROM practice_logs ORDER BY id").use { cursor ->
            var count = 0
            while (cursor.moveToNext()) count++
            assertEquals(2, count)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_5_6 — indices on scheduled_task_songs.song_id / mastery_history.practice_log_id (M29, report §3.3)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV5Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01'
        )
    """.trimIndent()

    private fun seedV5Task(id: String) = """
        INSERT INTO scheduled_tasks (
            id, scheduled_date, status, is_optional_review, is_grouped, created_at, updated_at
        ) VALUES ('$id', '2026-06-21', 'SCHEDULED', 0, 0, 1000, 1000)
    """.trimIndent()

    private fun seedV5TaskSong(taskId: String, songId: String) = """
        INSERT INTO scheduled_task_songs (task_id, song_id, allocated_minutes, display_order)
        VALUES ('$taskId', '$songId', 20, 0)
    """.trimIndent()

    private fun seedV5MasteryHistory(id: String, songId: String, practiceLogId: String?) = """
        INSERT INTO mastery_history (id, song_id, changed_at, old_level, new_level, source, practice_log_id)
        VALUES ('$id', '$songId', 1000, 1, 2, 'PRACTICE_COMPLETION', ${if (practiceLogId != null) "'$practiceLogId'" else "NULL"})
    """.trimIndent()

    @Test
    fun migrate5To6_createsBothNewIndices() {
        helper.createDatabase(testDb, 5).apply {
            execSQL(seedV5Song("s1", 1_000L))
            execSQL(seedV5Task("t1"))
            execSQL(seedV5TaskSong("t1", "s1"))
            execSQL(seedV5MasteryHistory("h1", "s1", null))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 6, true, GlissankiDatabase.MIGRATION_5_6)

        db.query("PRAGMA index_list(`scheduled_task_songs`)").use { cursor ->
            val names = generateSequence { if (cursor.moveToNext()) cursor.getString(cursor.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue("Expected a song_id index, got $names", names.any { it.contains("song_id") })
        }
        db.query("PRAGMA index_list(`mastery_history`)").use { cursor ->
            val names = generateSequence { if (cursor.moveToNext()) cursor.getString(cursor.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue("Expected a practice_log_id index, got $names", names.any { it.contains("practice_log_id") })
        }
    }

    @Test
    fun migrate5To6_preservesRows() {
        helper.createDatabase(testDb, 5).apply {
            execSQL(seedV5Song("s1", 1_000L))
            execSQL(seedV5Task("t1"))
            execSQL(seedV5TaskSong("t1", "s1"))
            execSQL(seedV5MasteryHistory("h1", "s1", null))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 6, true, GlissankiDatabase.MIGRATION_5_6)

        db.query("SELECT COUNT(*) FROM scheduled_task_songs WHERE task_id = 't1' AND song_id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM mastery_history WHERE id = 'h1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_6_7 — song_scheduling_state table + backfill via replay (M33)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV6Song(id: String, createdAtMillis: Long, masteryLevel: Int = 1) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            $masteryLevel, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01'
        )
    """.trimIndent()

    private fun seedV6PracticeLog(id: String, songId: String, practiceDate: String, rating: String, completedAtMillis: Long) = """
        INSERT INTO practice_logs (
            id, song_id, started_at, completed_at, practice_date, duration_minutes,
            rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
            scheduled_task_id, created_at, updated_at
        ) VALUES (
            '$id', '$songId', ${completedAtMillis - 1_500_000}, $completedAtMillis, '$practiceDate', 25,
            '$rating', '', 1, 1, 0,
            NULL, $completedAtMillis, $completedAtMillis
        )
    """.trimIndent()

    @Test
    fun migrate6To7_createsSongSchedulingStateTableSeededFromMasteryLevel() {
        helper.createDatabase(testDb, 6).apply {
            execSQL(seedV6Song("s1", 1_000L, masteryLevel = 5)) // L5 -> initial stability 5.0
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 7, true, GlissankiDatabase.MIGRATION_6_7)

        db.query(
            "SELECT stability_days, hard_rating_streak, easy_rating_streak, last_updated_date " +
                "FROM song_scheduling_state WHERE song_id = 's1'"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(5.0, cursor.getDouble(cursor.getColumnIndexOrThrow("stability_days")), 0.0001)
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("hard_rating_streak")))
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("easy_rating_streak")))
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("last_updated_date")))
        }
    }

    @Test
    fun migrate6To7_backfillsStabilityByReplayingLogHistory() {
        helper.createDatabase(testDb, 6).apply {
            execSQL(seedV6Song("s1", 1_000L, masteryLevel = 5)) // L5 -> initial stability 5.0
            execSQL(seedV6PracticeLog("l1", "s1", "2026-01-05", "EASY", 2_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 7, true, GlissankiDatabase.MIGRATION_6_7)

        db.query(
            "SELECT stability_days, easy_rating_streak, last_updated_date " +
                "FROM song_scheduling_state WHERE song_id = 's1'"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            // 5.0 * 1.15 = 5.75 (one EASY session; difficulty 3 applies no growth penalty)
            assertEquals(5.75, cursor.getDouble(cursor.getColumnIndexOrThrow("stability_days")), 0.0001)
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("easy_rating_streak")))
            assertEquals("2026-01-05", cursor.getString(cursor.getColumnIndexOrThrow("last_updated_date")))
        }
    }

    @Test
    fun migrate6To7_multipleSongs_allBackfilled() {
        helper.createDatabase(testDb, 6).apply {
            execSQL(seedV6Song("s1", 1_000L))
            execSQL(seedV6Song("s2", 2_000L))
            execSQL(seedV6Song("s3", 3_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 7, true, GlissankiDatabase.MIGRATION_6_7)

        db.query("SELECT COUNT(*) FROM song_scheduling_state").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(3, cursor.getInt(0))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_7_8 — nullable songs.estimated_duration_minutes (M34)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV7Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01'
        )
    """.trimIndent()

    @Test
    fun migrate7To8_addsEstimatedDurationColumnDefaultingNull() {
        helper.createDatabase(testDb, 7).apply {
            execSQL(seedV7Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 8, true, GlissankiDatabase.MIGRATION_7_8)

        db.query("SELECT estimated_duration_minutes FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("estimated_duration_minutes")))
        }
    }

    @Test
    fun migrate7To8_preservesExistingSongRows() {
        helper.createDatabase(testDb, 7).apply {
            execSQL(seedV7Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 8, true, GlissankiDatabase.MIGRATION_7_8)

        db.query("SELECT title, composer_artist FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
            assertEquals("Composer", cursor.getString(cursor.getColumnIndexOrThrow("composer_artist")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_8_9 — songs.notes + songs.reference_links (M35b)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV8Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added, estimated_duration_minutes
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01', NULL
        )
    """.trimIndent()

    @Test
    fun migrate8To9_addsNotesAndReferenceLinksColumnsWithDefaults() {
        helper.createDatabase(testDb, 8).apply {
            execSQL(seedV8Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 9, true, GlissankiDatabase.MIGRATION_8_9)

        db.query("SELECT notes, reference_links FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(cursor.getColumnIndexOrThrow("notes")))
            assertEquals("[]", cursor.getString(cursor.getColumnIndexOrThrow("reference_links")))
        }
    }

    @Test
    fun migrate8To9_preservesExistingSongRows() {
        helper.createDatabase(testDb, 8).apply {
            execSQL(seedV8Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 9, true, GlissankiDatabase.MIGRATION_8_9)

        db.query("SELECT title, composer_artist FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
            assertEquals("Composer", cursor.getString(cursor.getColumnIndexOrThrow("composer_artist")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_9_10 — song_tags junction table (M35c)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV9Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added, estimated_duration_minutes,
            notes, reference_links
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01', NULL,
            '', '[]'
        )
    """.trimIndent()

    @Test
    fun migrate9To10_createsSongTagsTableWithTagIndex() {
        helper.createDatabase(testDb, 9).apply {
            execSQL(seedV9Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 10, true, GlissankiDatabase.MIGRATION_9_10)

        // Table exists and accepts a row.
        db.execSQL("INSERT INTO song_tags (song_id, tag) VALUES ('s1', 'recital')")
        db.query("SELECT tag FROM song_tags WHERE song_id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("recital", cursor.getString(cursor.getColumnIndexOrThrow("tag")))
        }

        db.query("PRAGMA index_list(`song_tags`)").use { cursor ->
            val names = generateSequence { if (cursor.moveToNext()) cursor.getString(cursor.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue("Expected a tag index, got $names", names.any { it.contains("tag") })
        }
    }

    @Test
    fun migrate9To10_preservesExistingSongRows() {
        helper.createDatabase(testDb, 9).apply {
            execSQL(seedV9Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 10, true, GlissankiDatabase.MIGRATION_9_10)

        db.query("SELECT title, composer_artist FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
            assertEquals("Composer", cursor.getString(cursor.getColumnIndexOrThrow("composer_artist")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_10_11 — setlists + setlist_songs tables (M35d)
    // ─────────────────────────────────────────────────────────────────────────

    private fun seedV10Song(id: String, createdAtMillis: Long) = """
        INSERT INTO songs (
            id, title, composer_artist, arranger, instrument, difficulty,
            mastery_level, needs_more_frequent_practice, schedule_double_sessions,
            status, created_at, updated_at, retired_at, date_added, estimated_duration_minutes,
            notes, reference_links
        ) VALUES (
            '$id', 'Test Song', 'Composer', '', 'Piano', 3,
            1, 0, 0,
            'ACTIVE', $createdAtMillis, $createdAtMillis, NULL, '2026-01-01', NULL,
            '', '[]'
        )
    """.trimIndent()

    @Test
    fun migrate10To11_createsSetlistTablesWithSongIdIndex() {
        helper.createDatabase(testDb, 10).apply {
            execSQL(seedV10Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 11, true, GlissankiDatabase.MIGRATION_10_11)

        db.execSQL(
            "INSERT INTO setlists (id, name, created_at, updated_at) VALUES ('sl1', 'Recital', 1000, 1000)"
        )
        db.execSQL(
            "INSERT INTO setlist_songs (setlist_id, song_id, display_order) VALUES ('sl1', 's1', 0)"
        )
        db.query("SELECT display_order FROM setlist_songs WHERE setlist_id = 'sl1' AND song_id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("display_order")))
        }

        db.query("PRAGMA index_list(`setlist_songs`)").use { cursor ->
            val names = generateSequence { if (cursor.moveToNext()) cursor.getString(cursor.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue("Expected a song_id index, got $names", names.any { it.contains("song_id") })
        }
    }

    @Test
    fun migrate10To11_preservesExistingSongRows() {
        helper.createDatabase(testDb, 10).apply {
            execSQL(seedV10Song("s1", 1_000L))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 11, true, GlissankiDatabase.MIGRATION_10_11)

        db.query("SELECT title, composer_artist FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Test Song", cursor.getString(cursor.getColumnIndexOrThrow("title")))
            assertEquals("Composer", cursor.getString(cursor.getColumnIndexOrThrow("composer_artist")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_11_12 — setlists.performance_date column (M36a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrate11To12_addsNullablePerformanceDateColumn() {
        helper.createDatabase(testDb, 11).apply {
            execSQL(seedV10Song("s1", 1_000L))
            execSQL(
                "INSERT INTO setlists (id, name, created_at, updated_at) VALUES ('sl1', 'Recital', 1000, 1000)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 12, true, GlissankiDatabase.MIGRATION_11_12)

        // Existing row preserved, new column defaults to NULL.
        db.query("SELECT name, performance_date FROM setlists WHERE id = 'sl1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Recital", cursor.getString(cursor.getColumnIndexOrThrow("name")))
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("performance_date")))
        }

        // New rows can set it.
        db.execSQL(
            "INSERT INTO setlists (id, name, created_at, updated_at, performance_date) " +
                "VALUES ('sl2', 'Spring Concert', 2000, 2000, '2026-08-15')"
        )
        db.query("SELECT performance_date FROM setlists WHERE id = 'sl2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("2026-08-15", cursor.getString(cursor.getColumnIndexOrThrow("performance_date")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_12_13 — sections table + practice_logs.section_id column (M37a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrate12To13_createsSectionsTableAndSectionIdColumn() {
        helper.createDatabase(testDb, 12).apply {
            execSQL(seedV10Song("s1", 1_000L))
            execSQL(
                """
                INSERT INTO practice_logs (
                    id, song_id, started_at, completed_at, practice_date, duration_minutes,
                    rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                    scheduled_task_id, created_at, updated_at
                ) VALUES (
                    'log1', 's1', 1000, 2000, '2026-01-15', 25,
                    'NORMAL', '', 1, 1, 0,
                    NULL, 2000, 2000
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 13, true, GlissankiDatabase.MIGRATION_12_13)

        // Existing practice_log row preserved, new section_id column defaults to NULL.
        db.query("SELECT id, section_id FROM practice_logs WHERE id = 'log1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("section_id")))
        }

        // sections table exists, empty, and accepts a new row referencing the song.
        db.query("SELECT COUNT(*) FROM sections").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.execSQL(
            "INSERT INTO sections (id, song_id, name, mastery_level, display_order, created_at, updated_at) " +
                "VALUES ('sec1', 's1', 'Development', 2, 0, 1000, 1000)"
        )
        db.query("SELECT name, mastery_level FROM sections WHERE id = 'sec1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Development", cursor.getString(cursor.getColumnIndexOrThrow("name")))
            assertEquals(2, cursor.getInt(cursor.getColumnIndexOrThrow("mastery_level")))
        }

        db.query("PRAGMA index_list(`sections`)").use { cursor ->
            val names = generateSequence { if (cursor.moveToNext()) cursor.getString(cursor.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue("Expected a song_id index, got $names", names.any { it.contains("song_id") })
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_13_14 — scheduled_task_songs.section_id column (M37b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrate13To14_addsNullableSectionIdColumn() {
        helper.createDatabase(testDb, 13).apply {
            execSQL(seedV10Song("s1", 1_000L))
            execSQL(seedV5Task("t1"))
            execSQL(seedV5TaskSong("t1", "s1"))
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 14, true, GlissankiDatabase.MIGRATION_13_14)

        // Existing scheduled_task_songs row preserved, new column defaults to NULL.
        db.query("SELECT task_id, section_id FROM scheduled_task_songs WHERE task_id = 't1' AND song_id = 's1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("section_id")))
            }

        // A new row can set it.
        db.execSQL(
            "INSERT INTO sections (id, song_id, name, mastery_level, display_order, created_at, updated_at) " +
                "VALUES ('sec1', 's1', 'Development', 2, 0, 1000, 1000)"
        )
        db.execSQL(
            "INSERT INTO scheduled_task_songs (task_id, song_id, allocated_minutes, display_order, section_id) " +
                "VALUES ('t1', 's1', 10, 1, 'sec1')"
        )
        db.query("SELECT section_id FROM scheduled_task_songs WHERE task_id = 't1' AND display_order = 1")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("sec1", cursor.getString(cursor.getColumnIndexOrThrow("section_id")))
            }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_14_15 — tempo-tracking columns (M38)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrate14To15_addsNullableTempoColumns() {
        helper.createDatabase(testDb, 14).apply {
            execSQL(seedV10Song("s1", 1_000L))
            execSQL(
                "INSERT INTO sections (id, song_id, name, mastery_level, display_order, created_at, updated_at) " +
                    "VALUES ('sec1', 's1', 'Development', 2, 0, 1000, 1000)"
            )
            execSQL(
                """
                INSERT INTO practice_logs (
                    id, song_id, started_at, completed_at, practice_date, duration_minutes,
                    rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                    scheduled_task_id, created_at, updated_at
                ) VALUES (
                    'log1', 's1', 1000, 2000, '2026-01-15', 25,
                    'NORMAL', '', 1, 1, 0,
                    NULL, 2000, 2000
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 15, true, GlissankiDatabase.MIGRATION_14_15)

        // Existing rows preserved, new columns default to NULL.
        db.query("SELECT target_tempo_bpm FROM songs WHERE id = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("target_tempo_bpm")))
        }
        db.query("SELECT target_tempo_bpm FROM sections WHERE id = 'sec1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("target_tempo_bpm")))
        }
        db.query("SELECT achieved_tempo_bpm FROM practice_logs WHERE id = 'log1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(cursor.getColumnIndexOrThrow("achieved_tempo_bpm")))
        }

        // New rows can set non-null values for all three.
        db.execSQL(
            """
            INSERT INTO songs (
                id, title, composer_artist, arranger, instrument, difficulty,
                mastery_level, needs_more_frequent_practice, schedule_double_sessions,
                status, created_at, updated_at, retired_at, date_added, estimated_duration_minutes,
                notes, reference_links, target_tempo_bpm
            ) VALUES (
                's2', 'Test Song 2', 'Composer', '', 'Piano', 3,
                1, 0, 0,
                'ACTIVE', 1000, 1000, NULL, '2026-01-01', NULL,
                '', '[]', 120
            )
            """.trimIndent()
        )
        db.query("SELECT target_tempo_bpm FROM songs WHERE id = 's2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(120, cursor.getInt(cursor.getColumnIndexOrThrow("target_tempo_bpm")))
        }

        db.execSQL(
            "INSERT INTO sections (id, song_id, name, mastery_level, display_order, created_at, updated_at, target_tempo_bpm) " +
                "VALUES ('sec2', 's1', 'Coda', 3, 1, 1000, 1000, 96)"
        )
        db.query("SELECT target_tempo_bpm FROM sections WHERE id = 'sec2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(96, cursor.getInt(cursor.getColumnIndexOrThrow("target_tempo_bpm")))
        }

        db.execSQL(
            """
            INSERT INTO practice_logs (
                id, song_id, started_at, completed_at, practice_date, duration_minutes,
                rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                scheduled_task_id, created_at, updated_at, achieved_tempo_bpm
            ) VALUES (
                'log2', 's1', 3000, 4000, '2026-01-16', 25,
                'NORMAL', '', 1, 1, 0,
                NULL, 4000, 4000, 132
            )
            """.trimIndent()
        )
        db.query("SELECT achieved_tempo_bpm FROM practice_logs WHERE id = 'log2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(132, cursor.getInt(cursor.getColumnIndexOrThrow("achieved_tempo_bpm")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MIGRATION_15_16 — practice_logs.has_recording column (M40 Step 7)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrate15To16_addsHasRecordingColumnDefaultingFalse() {
        helper.createDatabase(testDb, 15).apply {
            execSQL(seedV10Song("s1", 1_000L))
            execSQL(
                """
                INSERT INTO practice_logs (
                    id, song_id, started_at, completed_at, practice_date, duration_minutes,
                    rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                    scheduled_task_id, created_at, updated_at
                ) VALUES (
                    'log1', 's1', 1000, 2000, '2026-01-15', 25,
                    'NORMAL', '', 1, 1, 0,
                    NULL, 2000, 2000
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 16, true, GlissankiDatabase.MIGRATION_15_16)

        // Existing row preserved, new column defaults to false/0.
        db.query("SELECT id, has_recording FROM practice_logs WHERE id = 'log1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("has_recording")))
        }

        // A new row can set it to true.
        db.execSQL(
            """
            INSERT INTO practice_logs (
                id, song_id, started_at, completed_at, practice_date, duration_minutes,
                rating, notes, mastery_level_before, mastery_level_after, was_scheduled,
                scheduled_task_id, created_at, updated_at, has_recording
            ) VALUES (
                'log2', 's1', 3000, 4000, '2026-01-16', 25,
                'NORMAL', '', 1, 1, 0,
                NULL, 4000, 4000, 1
            )
            """.trimIndent()
        )
        db.query("SELECT has_recording FROM practice_logs WHERE id = 'log2'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("has_recording")))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Full chain — 1 through latest (M29 acceptance: "all migration tests pass 1→latest")
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun migrateFullChain_1ToLatest_succeeds() {
        helper.createDatabase(testDb, 1).apply {
            execSQL(seedV1Song("s1", 1_000L))
            close()
        }

        helper.runMigrationsAndValidate(
            testDb,
            16,
            true,
            GlissankiDatabase.MIGRATION_1_2,
            GlissankiDatabase.MIGRATION_2_3,
            GlissankiDatabase.MIGRATION_3_4,
            GlissankiDatabase.MIGRATION_4_5,
            GlissankiDatabase.MIGRATION_5_6,
            GlissankiDatabase.MIGRATION_6_7,
            GlissankiDatabase.MIGRATION_7_8,
            GlissankiDatabase.MIGRATION_8_9,
            GlissankiDatabase.MIGRATION_9_10,
            GlissankiDatabase.MIGRATION_10_11,
            GlissankiDatabase.MIGRATION_11_12,
            GlissankiDatabase.MIGRATION_12_13,
            GlissankiDatabase.MIGRATION_13_14,
            GlissankiDatabase.MIGRATION_14_15,
            GlissankiDatabase.MIGRATION_15_16,
        )
    }
}
