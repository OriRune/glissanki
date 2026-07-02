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
}
