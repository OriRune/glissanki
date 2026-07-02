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
 */
@RunWith(AndroidJUnit4::class)
class GlissankiDatabaseMigrationTest {

    private val testDb = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        GlissankiDatabase::class.java,
    )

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
}
