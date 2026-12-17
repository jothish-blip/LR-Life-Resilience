package com.example.data.repository

import android.content.Context
import com.example.core.security.CryptoManager
import com.example.data.local.LrDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.CloudUserRepository
import java.io.File

sealed interface LegacyMigrationExecutionResult {
    data object NothingToMigrate : LegacyMigrationExecutionResult
    data class QuarantinedUnowned(val localItems: Int, val message: String) : LegacyMigrationExecutionResult
    data class DeletedWithoutUpload(val deletedItems: Int) : LegacyMigrationExecutionResult
    data class MigrationFailedPreservingLocal(val reason: String) : LegacyMigrationExecutionResult
}

/**
 * Isolated helper that inspects pre-cloud local Room / legacy DataStore files when an install
 * has leftover local files prior to authenticated UID isolation.
 *
 * Security invariants (LR-SEC-009):
 * - Legacy pre-cloud Room tables have no verified Firebase owner UID on disk.
 * - Therefore, legacy unowned local records are kept quarantined on device and are NEVER
 *   uploaded into a signed-in user's Firebase account.
 * - Users may explicitly delete legacy unowned data permanently from this device.
 */
class LegacyRoomMigrationManager(
    private val appContext: Context,
    @Suppress("UNUSED_PARAMETER") private val cloudRepo: CloudUserRepository
) {
    companion object {
        private const val LEGACY_DB_NAME = "lr_safety_database.db"
        private const val LEGACY_DATASTORE_FILE = "lr_preferences.preferences_pb"
    }

    fun hasLegacyDatabaseFile(): Boolean =
        appContext.getDatabasePath(LEGACY_DB_NAME).exists()

    suspend fun inspectLegacySummary(): LegacyRecordSummary {
        if (!hasLegacyDatabaseFile()) {
            return LegacyRecordSummary(0, 0, 0, 0)
        }
        val db = LrDatabase.getInstance(appContext)
        val repo = LrRepository(db, CryptoManager())
        return repo.getLegacyRecordSummary()
    }

    suspend fun migrateWithConsent(@Suppress("UNUSED_PARAMETER") uid: String): LegacyMigrationExecutionResult {
        if (!hasLegacyDatabaseFile()) return LegacyMigrationExecutionResult.NothingToMigrate
        val summary = inspectLegacySummary()
        if (!summary.hasLegacyData) {
            val db = LrDatabase.getInstance(appContext)
            purgeLegacyLocalStores(LrRepository(db, CryptoManager()))
            return LegacyMigrationExecutionResult.NothingToMigrate
        }
        // LR-SEC-009: Unowned local records lack cryptographic/UID ownership metadata and
        // must never be uploaded to an authenticated user's cloud account.
        return LegacyMigrationExecutionResult.QuarantinedUnowned(
            localItems = summary.totalCount,
            message = "Unowned legacy local records remain isolated on device and cannot be uploaded into a cloud account. You can delete them permanently without uploading."
        )
    }

    suspend fun deleteLegacyWithoutUpload(): LegacyMigrationExecutionResult {
        if (!hasLegacyDatabaseFile()) {
            clearLegacyPreferencesFile()
            return LegacyMigrationExecutionResult.NothingToMigrate
        }
        val db = LrDatabase.getInstance(appContext)
        val repo = LrRepository(db, CryptoManager())
        val total = repo.getLegacyRecordSummary().totalCount
        purgeLegacyLocalStores(repo)
        return LegacyMigrationExecutionResult.DeletedWithoutUpload(total)
    }

    private suspend fun purgeLegacyLocalStores(repo: LrRepository) {
        runCatching { repo.deleteAllLocalData(appContext) }
        runCatching { LrDatabase.closeAndResetInstance() }
        runCatching { appContext.deleteDatabase(LEGACY_DB_NAME) }
        runCatching {
            File(appContext.getDatabasePath(LEGACY_DB_NAME).absolutePath + "-wal").delete()
            File(appContext.getDatabasePath(LEGACY_DB_NAME).absolutePath + "-shm").delete()
        }
        clearLegacyPreferencesFile()
    }

    private suspend fun clearLegacyPreferencesFile() {
        runCatching { UserPreferencesRepository(appContext).resetAllPreferences() }
        runCatching { File(appContext.filesDir, "datastore/$LEGACY_DATASTORE_FILE").delete() }
    }
}
