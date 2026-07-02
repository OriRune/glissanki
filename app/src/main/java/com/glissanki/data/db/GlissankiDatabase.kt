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
    version = 3,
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

        @Volatile
        private var instance: GlissankiDatabase? = null

        fun getInstance(context: Context): GlissankiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GlissankiDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
            }
    }
}
