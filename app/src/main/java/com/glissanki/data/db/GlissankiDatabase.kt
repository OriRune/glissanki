package com.glissanki.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.scheduler.StabilityUpdate
import java.time.Instant
import java.time.LocalDate

@Database(
    entities = [
        SongEntity::class,
        PracticeLogEntity::class,
        MasteryHistoryEntity::class,
        ScheduledTaskEntity::class,
        ScheduledTaskSongEntity::class,
        SongSchedulingStateEntity::class,
        SongTagEntity::class,
        SetlistEntity::class,
        SetlistSongEntity::class,
        SectionEntity::class,
    ],
    version = 16,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class GlissankiDatabase : RoomDatabase() {

    abstract fun songDao(): SongDao
    abstract fun practiceLogDao(): PracticeLogDao
    abstract fun masteryHistoryDao(): MasteryHistoryDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun songSchedulingStateDao(): SongSchedulingStateDao
    abstract fun songTagDao(): SongTagDao
    abstract fun setlistDao(): SetlistDao
    abstract fun sectionDao(): SectionDao

    companion object {
        private const val DATABASE_NAME = "glissanki.db"

        /** Adds the [arranger] column to the songs table (empty string default). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN arranger TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds the [scheduleDoubleSessions] column to the songs table (false/0 default). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE songs ADD COLUMN schedule_double_sessions INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * Adds the [dateAdded][com.glissanki.domain.model.Song.dateAdded] column to the songs
         * table, backfilling existing rows to the local calendar date of [created_at] (rather
         * than leaving the placeholder default) so the scheduler's new-song urgency growth
         * (M21, report §1.1) has a real value to work from immediately after upgrade.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE songs ADD COLUMN date_added TEXT NOT NULL DEFAULT '1970-01-01'"
                )
                db.execSQL(
                    "UPDATE songs SET date_added = date(created_at / 1000, 'unixepoch', 'localtime')"
                )
            }
        }

        /**
         * Makes [com.glissanki.domain.model.PracticeLog.songId] nullable, so a standalone
         * timer session with no active songs in the repertoire (§4.3 item 7) can be logged as
         * time-only practice instead of discarded. SQLite can't ALTER a column's nullability,
         * so the table is recreated; the `song_id` foreign key is preserved (SQLite skips FK
         * checks on NULL) and all three indices are re-created with Room's exact names.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `practice_logs_new` (
                        `id` TEXT NOT NULL, `song_id` TEXT, `started_at` INTEGER NOT NULL,
                        `completed_at` INTEGER NOT NULL, `practice_date` TEXT NOT NULL,
                        `duration_minutes` INTEGER NOT NULL, `rating` TEXT NOT NULL,
                        `notes` TEXT NOT NULL, `mastery_level_before` INTEGER NOT NULL,
                        `mastery_level_after` INTEGER NOT NULL, `was_scheduled` INTEGER NOT NULL,
                        `scheduled_task_id` TEXT, `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO practice_logs_new SELECT * FROM practice_logs")
                db.execSQL("DROP TABLE practice_logs")
                db.execSQL("ALTER TABLE practice_logs_new RENAME TO practice_logs")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_practice_logs_song_id` ON `practice_logs` (`song_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_practice_logs_practice_date` ON `practice_logs` (`practice_date`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_practice_logs_completed_at` ON `practice_logs` (`completed_at`)"
                )
            }
        }

        /**
         * Adds the two missing join/lookup indices flagged in report §3.3:
         * [com.glissanki.data.db.entities.ScheduledTaskSongEntity.songId] (CASCADE deletes and
         * song-keyed lookups previously full-scanned the join table) and
         * [com.glissanki.data.db.entities.MasteryHistoryEntity.practiceLogId] (queried directly
         * by [com.glissanki.data.db.dao.MasteryHistoryDao.getByPracticeLogId]).
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_scheduled_task_songs_song_id` ON `scheduled_task_songs` (`song_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mastery_history_practice_log_id` ON `mastery_history` (`practice_log_id`)"
                )
            }
        }

        /**
         * Adds the `song_scheduling_state` table (M33 — [com.glissanki.domain.model.SongSchedulingState])
         * and backfills a row for every existing song by deterministically replaying its full
         * practice-log history through [StabilityUpdate.replay] — an upgrading user's adaptive
         * engine starts from where their real practice history already says they should be,
         * rather than everyone resetting to their mastery level's bare initial stability.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_scheduling_state` (
                        `song_id` TEXT NOT NULL, `stability_days` REAL NOT NULL,
                        `hard_rating_streak` INTEGER NOT NULL, `easy_rating_streak` INTEGER NOT NULL,
                        `last_updated_date` TEXT,
                        PRIMARY KEY(`song_id`),
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                backfillSchedulingState(db)
            }

            private fun backfillSchedulingState(db: SupportSQLiteDatabase) {
                val songs = mutableListOf<Song>()
                db.query("SELECT id, difficulty, mastery_level, date_added FROM songs").use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow("id")
                    val difficultyIdx = cursor.getColumnIndexOrThrow("difficulty")
                    val levelIdx = cursor.getColumnIndexOrThrow("mastery_level")
                    val dateAddedIdx = cursor.getColumnIndexOrThrow("date_added")
                    while (cursor.moveToNext()) {
                        val dateAdded = runCatching { LocalDate.parse(cursor.getString(dateAddedIdx)) }
                            .getOrDefault(LocalDate.of(1970, 1, 1))
                        songs += Song(
                            id = cursor.getString(idIdx),
                            title = "",
                            composerArtist = "",
                            instrument = "",
                            difficulty = cursor.getInt(difficultyIdx),
                            masteryLevel = MasteryLevel.fromLevel(cursor.getInt(levelIdx)),
                            needsMoreFrequentPractice = false,
                            status = SongStatus.ACTIVE,
                            createdAt = Instant.EPOCH,
                            updatedAt = Instant.EPOCH,
                            retiredAt = null,
                            dateAdded = dateAdded,
                        )
                    }
                }

                val logsBySong = mutableMapOf<String, MutableList<PracticeLog>>()
                db.query(
                    "SELECT song_id, practice_date, rating, completed_at FROM practice_logs WHERE song_id IS NOT NULL"
                ).use { cursor ->
                    val songIdIdx = cursor.getColumnIndexOrThrow("song_id")
                    val practiceDateIdx = cursor.getColumnIndexOrThrow("practice_date")
                    val ratingIdx = cursor.getColumnIndexOrThrow("rating")
                    val completedAtIdx = cursor.getColumnIndexOrThrow("completed_at")
                    while (cursor.moveToNext()) {
                        val songId = cursor.getString(songIdIdx) ?: continue
                        val practiceDate = runCatching { LocalDate.parse(cursor.getString(practiceDateIdx)) }
                            .getOrNull() ?: continue
                        val rating = runCatching { SessionRating.valueOf(cursor.getString(ratingIdx)) }
                            .getOrDefault(SessionRating.DEFAULT)
                        val completedAt = Instant.ofEpochMilli(cursor.getLong(completedAtIdx))
                        logsBySong.getOrPut(songId) { mutableListOf() } += PracticeLog(
                            id = "",
                            songId = songId,
                            startedAt = completedAt,
                            completedAt = completedAt,
                            practiceDate = practiceDate,
                            durationMinutes = 0,
                            rating = rating,
                            notes = "",
                            masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
                            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
                            wasScheduled = false,
                            scheduledTaskId = null,
                            createdAt = completedAt,
                            updatedAt = completedAt,
                        )
                    }
                }

                for (song in songs) {
                    val state = StabilityUpdate.replay(song, logsBySong[song.id].orEmpty())
                    db.execSQL(
                        """
                        INSERT OR REPLACE INTO song_scheduling_state
                        (song_id, stability_days, hard_rating_streak, easy_rating_streak, last_updated_date)
                        VALUES (?, ?, ?, ?, ?)
                        """.trimIndent(),
                        arrayOf<Any?>(
                            state.songId,
                            state.stabilityDays,
                            state.hardRatingStreak,
                            state.easyRatingStreak,
                            state.lastUpdatedDate?.toString(),
                        ),
                    )
                }
            }
        }

        /**
         * Adds the [com.glissanki.domain.model.Song.estimatedDurationMinutes] column (M34,
         * Daily Time Budget). Left NULL for existing rows — the scheduler and edit screen fall
         * back to [com.glissanki.domain.model.Settings.sessionLengthMinutes] at read time, so no
         * backfill is needed (and none is possible here: DataStore isn't reachable from a
         * migration callback).
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN estimated_duration_minutes INTEGER")
            }
        }

        /**
         * Adds the [com.glissanki.domain.model.Song.notes] and
         * [com.glissanki.domain.model.Song.referenceLinks] columns (M35b). `reference_links`
         * holds a JSON-encoded array (see [Converters]) and defaults to an empty array so
         * existing rows read back as an empty list rather than failing to decode.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE songs ADD COLUMN reference_links TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /**
         * Adds the `song_tags` junction table (M35c — [com.glissanki.domain.model.Song.tags]).
         * A tag is just a `(song_id, tag)` row with no independent identity — see
         * [SongTagEntity]'s KDoc. No backfill needed: existing songs simply start untagged.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_tags` (
                        `song_id` TEXT NOT NULL, `tag` TEXT NOT NULL,
                        PRIMARY KEY(`song_id`, `tag`),
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_song_tags_tag` ON `song_tags` (`tag`)"
                )
            }
        }

        /**
         * Adds the `setlists` + `setlist_songs` tables (M35d —
         * [com.glissanki.domain.model.Setlist]). `setlists` carries its own identity (unlike the
         * plain-string `song_tags`); `setlist_songs` is an ordered junction with a `display_order`
         * column, mirroring `scheduled_task_songs`. No backfill needed: setlists start empty.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `setlists` (
                        `id` TEXT NOT NULL, `name` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `setlist_songs` (
                        `setlist_id` TEXT NOT NULL, `song_id` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        PRIMARY KEY(`setlist_id`, `song_id`),
                        FOREIGN KEY(`setlist_id`) REFERENCES `setlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_setlist_songs_song_id` ON `setlist_songs` (`song_id`)"
                )
            }
        }

        /**
         * Adds the nullable `performance_date` column to `setlists` (M36a —
         * [com.glissanki.domain.model.Setlist.performanceDate]). Stored as an ISO
         * [java.time.LocalDate] TEXT string, mirroring `songs.date_added` — no [Converters]
         * needed. Null (the default for every existing row) means the setlist has no attached
         * date and never ramps (see [com.glissanki.domain.scheduler.PerformanceRamp]).
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE setlists ADD COLUMN performance_date TEXT")
            }
        }

        /**
         * Adds the `sections` table (M37a — [com.glissanki.domain.model.Section]) and the nullable
         * `practice_logs.section_id` column. A section carries its own identity (renameable, own
         * mastery level) but is cascade-owned by a single song, mirroring `song_tags`' ownership
         * shape rather than `setlists`' many-to-many one. `section_id` is a plain column with no FK
         * (see [PracticeLogEntity.sectionId]'s KDoc) so no table-recreate is needed here. No
         * backfill: existing songs simply start with no sections, and no scheduling behavior
         * changes until M37b reads this data.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sections` (
                        `id` TEXT NOT NULL, `song_id` TEXT NOT NULL, `name` TEXT NOT NULL,
                        `mastery_level` INTEGER NOT NULL, `display_order` INTEGER NOT NULL,
                        `retired_at` INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sections_song_id` ON `sections` (`song_id`)"
                )
                db.execSQL("ALTER TABLE practice_logs ADD COLUMN section_id TEXT")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_practice_logs_section_id` ON `practice_logs` (`section_id`)"
                )
            }
        }

        /**
         * Adds the nullable `scheduled_task_songs.section_id` column (M37b —
         * [com.glissanki.domain.model.ScheduledTaskSong.sectionId]) so a scheduled slot can record
         * which of a song's sections it named. A section-split slot emits *multiple* rows sharing
         * the same (task_id, song_id) pair — one per named section — so the table's primary key
         * must move from `(task_id, song_id)` to `(task_id, display_order)` (see
         * [com.glissanki.data.db.entities.ScheduledTaskSongEntity]'s KDoc); SQLite can't ALTER a
         * table's PRIMARY KEY, so the table is recreated (same technique as [MIGRATION_4_5]). No
         * backfill needed: every existing row already has a unique display_order within its task,
         * and simply reads back with section_id = NULL (a whole-song slot), unchanged.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_task_songs_new` (
                        `task_id` TEXT NOT NULL, `song_id` TEXT NOT NULL,
                        `allocated_minutes` INTEGER NOT NULL, `display_order` INTEGER NOT NULL,
                        `section_id` TEXT,
                        PRIMARY KEY(`task_id`, `display_order`),
                        FOREIGN KEY(`task_id`) REFERENCES `scheduled_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`song_id`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO scheduled_task_songs_new (task_id, song_id, allocated_minutes, display_order)
                    SELECT task_id, song_id, allocated_minutes, display_order FROM scheduled_task_songs
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE scheduled_task_songs")
                db.execSQL("ALTER TABLE scheduled_task_songs_new RENAME TO scheduled_task_songs")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_scheduled_task_songs_song_id` ON `scheduled_task_songs` (`song_id`)"
                )
            }
        }

        /**
         * Adds nullable tempo-tracking columns (M38): [com.glissanki.domain.model.Song.targetTempoBpm],
         * [com.glissanki.domain.model.Section.targetTempoBpm], and
         * [com.glissanki.domain.model.PracticeLog.achievedTempoBpm]. Left NULL for existing rows,
         * mirroring [MIGRATION_7_8]'s "null = unset, no backfill" pattern — there's no historical
         * tempo data to backfill from.
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN target_tempo_bpm INTEGER")
                db.execSQL("ALTER TABLE sections ADD COLUMN target_tempo_bpm INTEGER")
                db.execSQL("ALTER TABLE practice_logs ADD COLUMN achieved_tempo_bpm INTEGER")
            }
        }

        /**
         * Adds the nullable-but-defaulted `has_recording` column (M40 Step 7 —
         * [com.glissanki.domain.model.PracticeLog.hasRecording]). Defaults to false/0 for every
         * existing row — no upgrading user has a recording file on disk for a log written before
         * this feature shipped, so there is nothing to backfill, mirroring [MIGRATION_2_3]'s plain
         * boolean-column-add shape.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE practice_logs ADD COLUMN has_recording INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var instance: GlissankiDatabase? = null

        fun getInstance(context: Context): GlissankiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GlissankiDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                    MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                    MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
                )
                    .build().also { instance = it }
            }
    }
}
