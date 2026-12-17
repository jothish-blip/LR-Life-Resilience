package com.example.data.repository

import android.content.Context
import com.example.core.security.CryptoManager
import com.example.data.local.LrDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.CloudUserRepository
import java.io.File

sealed interface LegacyMigrationExecutionResult {
    data object NothingToMigrate : LegacyMigrationExecutionResult
    data class MigratedAndWiped(val uploadedItems: Int) : LegacyMigrationExecutionResult
    data class DeletedWithoutUpload(val deletedItems: Int) : LegacyMigrationExecutionResult
    data class MigrationFailedPreservingLocal(val reason: String) : LegacyMigrationExecutionResult
}

/**
 * Isolated one-time helper that inspects pre-cloud local Room / legacy DataStore files ONLY when an
 * existing install upgraded to LR-C02.
 *
 * Security invariants:
 * - Never auto-associates or uploads local records on sign-in without explicit authenticated consent.
 * - Never opens or recreates `lr_safety_database.db` unless the file already exists on disk.
 * - Deletes the local Room DB and legacy `lr_preferences` DataStore ONLY after Firestore upload succeeds
 *   (or when the user explicitly declines migration and chooses deletion).
 */
class LegacyRoomMigrationManager(
    private val appContext: Context,
    private val cloudRepo: CloudUserRepository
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

    suspend fun migrateWithConsent(uid: String): LegacyMigrationExecutionResult {
        if (!hasLegacyDatabaseFile()) return LegacyMigrationExecutionResult.NothingToMigrate
        val db = LrDatabase.getInstance(appContext)
        val repo = LrRepository(db, CryptoManager())
        val summary = repo.getLegacyRecordSummary()
        if (!summary.hasLegacyData) {
            purgeLegacyLocalStores(repo)
            return LegacyMigrationExecutionResult.NothingToMigrate
        }

        val analyses = repo.getAllLegacyAnalyses()
        val contacts = repo.getAllLegacyContacts()
        val checklists = repo.getAllLegacyChecklists()
        val consents = repo.getAllLegacyConsents()

        val uploadRes = cloudRepo.uploadMigratedLegacyRecords(
            uid = uid,
            analyses = analyses,
            contacts = contacts,
            checklists = checklists,
            consents = consents
        )
        return uploadRes.fold(
            onSuccess = { count ->
                purgeLegacyLocalStores(repo)
                LegacyMigrationExecutionResult.MigratedAndWiped(count)
            },
            onFailure = { err ->
                LegacyMigrationExecutionResult.MigrationFailedPreservingLocal(
                    err.localizedMessage ?: "Cloud upload failed; your legacy local data was preserved safely."
                )
            }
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
        runCatching { LrDatabase.getInstance(appContext).close() }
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
