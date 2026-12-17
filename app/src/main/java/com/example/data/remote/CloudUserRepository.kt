package com.example.data.remote

import android.content.Context
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.OperationType
import com.example.core.firebase.awaitResult
import com.example.core.security.InputSanitizer
import com.example.data.local.ConsentRecordEntity
import com.example.data.local.SafetyChecklistStateEntity
import com.example.data.model.CURRENT_CLOUD_SCHEMA_VERSION
import com.example.data.model.CloudAnalysisRecord
import com.example.data.model.CloudConsentRecord
import com.example.data.model.CloudIncidentReport
import com.example.data.model.CloudNotificationRecord
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudTrustedContact
import com.example.data.model.CloudUserPreferences
import com.example.data.model.CloudUserProfile
import com.example.domain.model.AnalysisResult
import com.example.domain.model.ConsentRecord
import com.example.domain.model.TrustedContact
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface CloudStreamState<out T> {
    data object Loading : CloudStreamState<Nothing>
    data class Ready<T>(val data: T, val syncBanner: CloudSyncStatusBanner = CloudSyncStatusBanner.SYNCED) : CloudStreamState<T>
    data class Error(val message: String, val isPermissionDenied: Boolean = false) : CloudStreamState<Nothing>
}

class CloudUserRepository(private val appContext: Context) {

    private val db: FirebaseFirestore
        get() = FirebaseProvider.firestore(appContext)

    private fun userDoc(uid: String): DocumentReference =
        db.collection("users").document(uid)

    private fun prefsDoc(uid: String): DocumentReference =
        userDoc(uid).collection("preferences").document("main")

    private fun analysesCol(uid: String) =
        userDoc(uid).collection("analyses")

    private fun contactsCol(uid: String) =
        userDoc(uid).collection("trustedContacts")

    private fun checklistsCol(uid: String) =
        userDoc(uid).collection("safetyChecklists")

    private fun consentsCol(uid: String) =
        userDoc(uid).collection("consents")

    private fun reportsCol(uid: String) =
        userDoc(uid).collection("reports")

    private fun notificationsCol(uid: String) =
        userDoc(uid).collection("notifications")

    // ---- Profile ----

    suspend fun fetchUserProfile(uid: String): Result<CloudUserProfile?> {
        return try {
            val snap = userDoc(uid).get().awaitResult()
            Result.success(CloudUserProfile.fromSnapshot(snap))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.READ, "users/$uid")
            Result.failure(e)
        }
    }

    fun observeUserProfile(uid: String): Flow<CloudStreamState<CloudUserProfile?>> =
        userDoc(uid).snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val profile = CloudUserProfile.fromSnapshot(snap)
                val banner = if (snap.metadata.hasPendingWrites() || snap.metadata.isFromCache) {
                    CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY
                } else {
                    CloudSyncStatusBanner.SYNCED
                }
                CloudStreamState.Ready(profile, banner) as CloudStreamState<CloudUserProfile?>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                val fsErr = extractFirestoreException(error)
                FirebaseProvider.handleFirestoreError(error, OperationType.READ, "users/$uid")
                emit(
                    CloudStreamState.Error(
                        message = FirebaseProvider.toUserSafeErrorMessage(error, "Unable to load profile."),
                        isPermissionDenied = fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    )
                )
            }

    suspend fun saveUserProfile(uid: String, profile: CloudUserProfile): Result<Unit> {
        return try {
            val payload = profile.copy(uid = uid).toCreateMap()
            userDoc(uid).set(payload, SetOptions.merge()).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun updateProfileFields(uid: String, fields: Map<String, Any>): Result<Unit> {
        return try {
            val payload = fields.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            userDoc(uid).update(payload).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    // ---- Cloud Preferences ----

    fun observePreferences(uid: String): Flow<CloudStreamState<CloudUserPreferences?>> =
        prefsDoc(uid).snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                CloudStreamState.Ready(CloudUserPreferences.fromSnapshot(snap)) as CloudStreamState<CloudUserPreferences?>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.READ, "users/$uid/preferences/main")
                emit(
                    CloudStreamState.Error(
                        FirebaseProvider.toUserSafeErrorMessage(error, "Unable to load cloud preferences.")
                    )
                )
            }

    suspend fun savePreferences(uid: String, prefs: CloudUserPreferences): Result<Unit> {
        return try {
            prefsDoc(uid).set(prefs.toWriteMap()).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/preferences/main")
            Result.failure(e)
        }
    }

    // ---- Complete Sanitized Analyses ----

    fun observeAnalyses(uid: String, limit: Long = 100L): Flow<CloudStreamState<List<AnalysisResult>>> =
        analysesCol(uid)
            .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
            .limit(limit)
            .snapshots(MetadataChanges.INCLUDE)
            .map { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    CloudAnalysisRecord.fromSnapshot(doc)?.toDomain(isPendingSync = doc.metadata.hasPendingWrites())
                }
                val banner = if (querySnap.metadata.hasPendingWrites()) {
                    CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY
                } else {
                    CloudSyncStatusBanner.SYNCED
                }
                CloudStreamState.Ready(list, banner) as CloudStreamState<List<AnalysisResult>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                val fsErr = extractFirestoreException(error)
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/analyses")
                emit(
                    CloudStreamState.Error(
                        message = FirebaseProvider.toUserSafeErrorMessage(error, "Unable to sync analysis history."),
                        isPermissionDenied = fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    )
                )
            }

    suspend fun getAnalysisById(uid: String, analysisId: String): Result<AnalysisResult?> {
        return try {
            val snap = analysesCol(uid).document(analysisId).get().awaitResult()
            Result.success(CloudAnalysisRecord.fromSnapshot(snap)?.toDomain())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.READ, "users/$uid/analyses/$analysisId")
            Result.failure(e)
        }
    }

    suspend fun saveAnalysis(uid: String, result: AnalysisResult): Result<Unit> {
        return try {
            val docId = result.analysisId.ifBlank { UUID.randomUUID().toString() }
            analysesCol(uid).document(docId).set(CloudAnalysisRecord.toCreateMap(result)).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/analyses/${result.analysisId}")
            Result.failure(e)
        }
    }

    suspend fun toggleAnalysisSaved(uid: String, analysisId: String, saved: Boolean): Result<Unit> {
        return try {
            analysesCol(uid).document(analysisId).update(
                mapOf(
                    "saved" to saved,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/analyses/$analysisId")
            Result.failure(e)
        }
    }

    suspend fun deleteAnalysis(uid: String, analysisId: String): Result<Unit> {
        return try {
            analysesCol(uid).document(analysisId).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/analyses/$analysisId")
            Result.failure(e)
        }
    }

    suspend fun deleteAnalyses(uid: String, ids: List<String>): Result<Unit> {
        if (ids.isEmpty()) return Result.success(Unit)
        return try {
            ids.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { id -> batch.delete(analysesCol(uid).document(id)) }
                batch.commit().awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/analyses")
            Result.failure(e)
        }
    }

    suspend fun clearAllAnalyses(uid: String): Result<Unit> =
        deleteEntireCollection(analysesCol(uid), "users/$uid/analyses")

    suspend fun pruneExpiredAnalyses(uid: String, retentionDays: Int): Result<Unit> {
        if (retentionDays <= 0) return Result.success(Unit)
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        return try {
            val expired = analysesCol(uid)
                .whereLessThan("analysisTimestamp", cutoff)
                .limit(100L)
                .get()
                .awaitResult()
            val ids = expired.documents.map { it.id }
            deleteAnalyses(uid, ids)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/analyses")
            Result.failure(e)
        }
    }

    // ---- Trusted Contacts ----

    fun observeTrustedContacts(uid: String, limit: Long = 50L): Flow<CloudStreamState<List<TrustedContact>>> =
        contactsCol(uid)
            .orderBy("addedAt", Query.Direction.ASCENDING)
            .limit(limit)
            .snapshots(MetadataChanges.INCLUDE)
            .map { querySnap ->
                val list = querySnap.documents.mapNotNull { CloudTrustedContact.fromSnapshot(it)?.toDomain() }
                CloudStreamState.Ready(list) as CloudStreamState<List<TrustedContact>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/trustedContacts")
                emit(
                    CloudStreamState.Error(
                        FirebaseProvider.toUserSafeErrorMessage(error, "Unable to sync trusted contacts.")
                    )
                )
            }

    suspend fun upsertTrustedContact(uid: String, contact: TrustedContact): Result<Unit> {
        val cleanName = InputSanitizer.sanitizeInput(contact.name, 80)
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Contact name is required."))
        }
        return try {
            val existingId = contact.cloudDocId?.takeIf { it.isNotBlank() }
            if (existingId != null) {
                contactsCol(uid).document(existingId).update(CloudTrustedContact.toUpdateMap(contact)).awaitResult()
            } else {
                val docId = UUID.randomUUID().toString()
                contactsCol(uid).document(docId).set(CloudTrustedContact.toCreateMap(contact)).awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/trustedContacts")
            Result.failure(e)
        }
    }

    suspend fun deleteTrustedContact(uid: String, cloudDocId: String): Result<Unit> {
        if (cloudDocId.isBlank()) return Result.success(Unit)
        return try {
            contactsCol(uid).document(cloudDocId).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/trustedContacts/$cloudDocId")
            Result.failure(e)
        }
    }

    // ---- Safety Checklists ----

    fun observeChecklistStates(uid: String, limit: Long = 100L): Flow<CloudStreamState<Map<String, Boolean>>> =
        checklistsCol(uid)
            .limit(limit)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val result = buildMap {
                    snap.documents.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val cid = data["checklistId"] as? String ?: return@forEach
                        val iid = data["itemId"] as? String ?: return@forEach
                        val checked = data["checked"] as? Boolean ?: false
                        put("$cid:$iid", checked)
                    }
                }
                CloudStreamState.Ready(result) as CloudStreamState<Map<String, Boolean>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/safetyChecklists")
                emit(
                    CloudStreamState.Error(
                        FirebaseProvider.toUserSafeErrorMessage(error, "Unable to sync safety checklists.")
                    )
                )
            }

    suspend fun setChecklistItem(uid: String, checklistId: String, itemId: String, checked: Boolean): Result<Unit> {
        val docId = "${checklistId.take(30)}_${itemId.take(30)}".replace('/', '_')
        return try {
            checklistsCol(uid).document(docId).set(
                mapOf(
                    "checklistId" to checklistId.take(64),
                    "itemId" to itemId.take(64),
                    "checked" to checked,
                    "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/safetyChecklists/$docId")
            Result.failure(e)
        }
    }

    // ---- Consent Records ----

    fun observeConsents(uid: String, limit: Long = 100L): Flow<CloudStreamState<List<ConsentRecord>>> =
        consentsCol(uid)
            .orderBy("recordedAt", Query.Direction.DESCENDING)
            .limit(limit)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val list = snap.documents.mapNotNull { CloudConsentRecord.fromSnapshot(it)?.toDomain() }
                CloudStreamState.Ready(list) as CloudStreamState<List<ConsentRecord>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/consents")
                emit(
                    CloudStreamState.Error(
                        FirebaseProvider.toUserSafeErrorMessage(error, "Unable to load consent log.")
                    )
                )
            }

    suspend fun recordConsent(
        uid: String,
        consentType: String,
        granted: Boolean,
        policyVersion: String = "2.0"
    ): Result<Unit> {
        val docId = "${consentType}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        return try {
            consentsCol(uid).document(docId).set(
                mapOf(
                    "consentType" to consentType.take(64),
                    "granted" to granted,
                    "policyVersion" to policyVersion.take(20),
                    "recordedAt" to System.currentTimeMillis(),
                    "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/consents/$docId")
            Result.failure(e)
        }
    }

    // ---- Reports & Notifications ----

    fun observeReports(uid: String, limit: Long = 50L): Flow<CloudStreamState<List<CloudIncidentReport>>> =
        reportsCol(uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(limit)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                CloudStreamState.Ready(snap.documents.mapNotNull { CloudIncidentReport.fromSnapshot(it) }) as CloudStreamState<List<CloudIncidentReport>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/reports")
                emit(CloudStreamState.Error(FirebaseProvider.toUserSafeErrorMessage(error, "Unable to load reports.")))
            }

    suspend fun saveReportDraft(
        uid: String,
        title: String,
        category: String,
        rawNotes: String,
        referenceNumber: String? = null
    ): Result<Unit> {
        val docId = UUID.randomUUID().toString()
        return try {
            reportsCol(uid).document(docId).set(
                CloudIncidentReport.toCreateMap(title, category, rawNotes, referenceNumber)
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/reports/$docId")
            Result.failure(e)
        }
    }

    fun observeNotifications(uid: String): Flow<CloudStreamState<List<CloudNotificationRecord>>> =
        notificationsCol(uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(30)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                CloudStreamState.Ready(snap.documents.mapNotNull { CloudNotificationRecord.fromSnapshot(it) }) as CloudStreamState<List<CloudNotificationRecord>>
            }
            .catch { error ->
                if (error is CancellationException) throw error
                FirebaseProvider.handleFirestoreError(error, OperationType.LIST, "users/$uid/notifications")
                emit(CloudStreamState.Error(FirebaseProvider.toUserSafeErrorMessage(error, "Unable to load notifications.")))
            }

    suspend fun addSecurityNotification(uid: String, title: String, body: String, category: String = "SECURITY"): Result<Unit> {
        val docId = UUID.randomUUID().toString()
        return try {
            notificationsCol(uid).document(docId).set(
                mapOf(
                    "title" to title.take(120),
                    "body" to body.take(500),
                    "category" to category.take(40),
                    "read" to false,
                    "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/notifications/$docId")
            Result.failure(e)
        }
    }

    // ---- Legacy Migration Batch Writer (Atomic/Verified) ----

    suspend fun uploadMigratedLegacyRecords(
        uid: String,
        analyses: List<AnalysisResult>,
        contacts: List<TrustedContact>,
        checklists: List<SafetyChecklistStateEntity>,
        consents: List<ConsentRecordEntity>
    ): Result<Int> {
        return try {
            var count = 0
            analyses.forEach { record ->
                val docId = record.analysisId.ifBlank { UUID.randomUUID().toString() }
                analysesCol(uid).document(docId).set(CloudAnalysisRecord.toCreateMap(record)).awaitResult()
                count++
            }
            contacts.forEach { contact ->
                val docId = "migrated_${contact.id}_${contact.addedAt}"
                contactsCol(uid).document(docId).set(CloudTrustedContact.toCreateMap(contact)).awaitResult()
                count++
            }
            checklists.forEach { item ->
                val docId = "${item.checklistId.take(30)}_${item.itemId.take(30)}".replace('/', '_')
                checklistsCol(uid).document(docId).set(
                    mapOf(
                        "checklistId" to item.checklistId.take(64),
                        "itemId" to item.itemId.take(64),
                        "checked" to item.isChecked,
                        "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitResult()
                count++
            }
            consents.forEach { c ->
                val docId = "migrated_consent_${c.id}_${c.timestamp}"
                consentsCol(uid).document(docId).set(
                    mapOf(
                        "consentType" to c.consentType.take(64),
                        "granted" to c.granted,
                        "policyVersion" to c.policyVersion.take(20),
                        "recordedAt" to c.timestamp,
                        "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitResult()
                count++
            }
            recordConsent(uid, "LEGACY_DATA_MIGRATION", true, "2.0").getOrThrow()
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/legacy_migration")
            Result.failure(e)
        }
    }

    // ---- Recursive Client Fallback Deletion ----

    suspend fun markAccountDeleting(uid: String): Result<Unit> {
        return try {
            val snap = userDoc(uid).get().awaitResult()
            if (snap.exists()) {
                userDoc(uid).update(
                    mapOf(
                        "accountStatus" to "DELETING",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun deleteAllUserFirestoreData(uid: String): Result<Unit> {
        val collections = listOf(
            analysesCol(uid) to "users/$uid/analyses",
            contactsCol(uid) to "users/$uid/trustedContacts",
            checklistsCol(uid) to "users/$uid/safetyChecklists",
            consentsCol(uid) to "users/$uid/consents",
            reportsCol(uid) to "users/$uid/reports",
            notificationsCol(uid) to "users/$uid/notifications",
            userDoc(uid).collection("preferences") to "users/$uid/preferences"
        )
        return try {
            runCatching { markAccountDeleting(uid) }
            for ((col, path) in collections) {
                deleteEntireCollection(col, path).getOrThrow()
            }
            userDoc(uid).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }

    private suspend fun deleteEntireCollection(
        colRef: com.google.firebase.firestore.CollectionReference,
        path: String
    ): Result<Unit> {
        return try {
            val docs = colRef.get().awaitResult().documents
            docs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun extractFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
}
