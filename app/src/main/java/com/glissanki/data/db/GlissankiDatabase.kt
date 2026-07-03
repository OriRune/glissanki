package com.glissanki.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.glissanki.data.db.dao.MasteryHistoryDao
import com.glissanki.data.db.dao.PracticeLogDao
import com.glissanki.data.db.dao.ScheduledTaskDao
import com.glissanki.data.db.dao.SongDao
import com.glissanki.data.db.entities.MasteryHistoryEntity
import com.glissanki.data.db.entities.PracticeLogEntity
import com.glissanki.data.db.entities.ScheduledTaskEntity
import com.glissanki.data.db.entities.ScheduledTaskSongEntity
import com.glissanki.data.db.entities.SongEntity

@Database(
    entities = [
        SongEntity::class,
        PracticeLogEntity::class,
        MasteryHistoryEntity::class,
        ScheduledTaskEntity::class,
        ScheduledTaskSongEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class GlissankiDatabase : RoomDatabase() {

    abstract fun songDao(): SongDao
    abstract fun practiceLogDao(): PracticeLogDao
    abstract fun masteryHistoryDao(): MasteryHistoryDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao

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

        @Volatile
        private var instance: GlissankiDatabase? = null

        fun getInstance(context: Context): GlissankiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GlissankiDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build().also { instance = it }
            }
    }
}
