package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AnalysisRecordEntity::class,
        TrustedContactEntity::class,
        SafetyChecklistStateEntity::class,
        ConsentRecordEntity::class,
        ThreatIntelligenceCacheEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class LrDatabase : RoomDatabase() {
    abstract fun analysisRecordDao(): AnalysisRecordDao
    abstract fun trustedContactDao(): TrustedContactDao
    abstract fun safetyChecklistDao(): SafetyChecklistDao
    abstract fun consentRecordDao(): ConsentRecordDao
    abstract fun threatIntelligenceCacheDao(): ThreatIntelligenceCacheDao

    companion object {
        @Volatile
        private var INSTANCE: LrDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE analysis_records ADD COLUMN syncStatus TEXT NOT NULL DEFAULT 'LOCAL_ONLY'"
                )
                db.execSQL(
                    "ALTER TABLE analysis_records ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): LrDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LrDatabase::class.java,
                    "lr_safety_database.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun closeAndResetInstance() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
            }
        }
    }
}
