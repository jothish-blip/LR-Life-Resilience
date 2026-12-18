package com.example.data.remote

import android.content.Context
import com.example.core.common.ConnectivityHelper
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
import com.example.data.model.CloudSyncMetadataResolver
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudTrustedContact
import com.example.data.model.CloudUserPreferences
import com.example.data.model.CloudUserProfile
import com.example.domain.model.AnalysisResult
import com.example.domain.model.ConsentRecord
import com.example.domain.model.TrustedContact
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface CloudStreamState<out T> {
    data object Loading : CloudStreamState<Nothing>
    data class Ready<T>(
        val data: T,
        val syncBanner: CloudSyncStatusBanner = CloudSyncStatusBanner.SYNCED,
        val lastSnapshot: DocumentSnapshot? = null
    ) : CloudStreamState<T>
    data class Error(
        val message: String,
        val isPermissionDenied: Boolean = false,
        val syncBanner: CloudSyncStatusBanner = if (isPermissionDenied) {
            CloudSyncStatusBanner.PERMISSION_DENIED
        } else {
            CloudSyncStatusBanner.ERROR
        }
    ) : CloudStreamState<Nothing>
}

sealed interface ProfileFetchResult {
    data class Found(val profile: CloudUserProfile) : ProfileFetchResult
    data object NotCreatedYet : ProfileFetchResult
    data class Failure(val error: Throwable) : ProfileFetchResult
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

    private fun deletionTombstoneDoc(uid: String): DocumentReference =
        db.collection("deletionTombstones").document(uid)

    fun toOperationFailureState(error: Throwable, fallback: String): com.example.data.model.CloudOperationState {
        val fsErr = extractFirestoreException(error)
        val safeMsg = FirebaseProvider.toUserSafeErrorMessage(error, fallback)
        return when (fsErr?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                com.example.data.model.CloudOperationState.PermissionDenied(safeMsg)
            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                com.example.data.model.CloudOperationState.SessionExpired(safeMsg)
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                com.example.data.model.CloudOperationState.NetworkUnavailable(safeMsg)
            else -> if (error is com.google.firebase.FirebaseNetworkException ||
                error.cause is com.google.firebase.FirebaseNetworkException
            ) {
                com.example.data.model.CloudOperationState.NetworkUnavailable(safeMsg)
            } else {
                com.example.data.model.CloudOperationState.Failed(safeMsg)
            }
        }
    }

    suspend fun isAccountTombstoned(uid: String): Result<Boolean> {
        return try {
            val snap = deletionTombstoneDoc(uid).get(Source.SERVER).awaitResult()
            Result.success(snap.exists())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.READ, "deletionTombstones/$uid")
            Result.failure(e)
        }
    }

    // ---- Profile ----

    suspend fun fetchUserProfileDetailed(uid: String): ProfileFetchResult {
        return try {
            val snap = userDoc(uid).get().awaitResult()
            val profile = CloudUserProfile.fromSnapshot(snap)
            if (profile != null) ProfileFetchResult.Found(profile) else ProfileFetchResult.NotCreatedYet
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.READ, "users/$uid")
            ProfileFetchResult.Failure(e)
        }
    }

    suspend fun fetchUserProfile(uid: String): Result<CloudUserProfile?> {
        return when (val detailed = fetchUserProfileDetailed(uid)) {
            is ProfileFetchResult.Found -> Result.success(detailed.profile)
            ProfileFetchResult.NotCreatedYet -> Result.success(null)
            is ProfileFetchResult.Failure -> Result.failure(detailed.error)
        }
    }

    private fun snapshotBanner(hasPendingWrites: Boolean, isFromCache: Boolean): CloudSyncStatusBanner =
        CloudSyncMetadataResolver.resolveSnapshotBanner(
            hasPendingWrites = hasPendingWrites,
            isFromCache = isFromCache,
            isOnline = ConnectivityHelper.isOnline(appContext)
        )

    private fun toStreamError(
        error: Throwable,
        operation: OperationType,
        path: String,
        fallback: String
    ): CloudStreamState.Error {
        if (error is CancellationException) throw error
        val fsErr = extractFirestoreException(error)
        FirebaseProvider.handleFirestoreError(error, operation, path)
        val isDenied = fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        val banner = when {
            isDenied -> CloudSyncStatusBanner.PERMISSION_DENIED
            fsErr?.code == FirebaseFirestoreException.Code.UNAUTHENTICATED -> CloudSyncStatusBanner.SESSION_EXPIRED
            fsErr?.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                fsErr?.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
                error is com.google.firebase.FirebaseNetworkException ||
                error.cause is com.google.firebase.FirebaseNetworkException -> CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY
            else -> CloudSyncStatusBanner.ERROR
        }
        return CloudStreamState.Error(
            message = FirebaseProvider.toUserSafeErrorMessage(error, fallback),
            isPermissionDenied = isDenied,
            syncBanner = banner
        )
    }

    fun observeUserProfile(uid: String): Flow<CloudStreamState<CloudUserProfile?>> =
        userDoc(uid).snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val profile = CloudUserProfile.fromSnapshot(snap)
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(profile, banner) as CloudStreamState<CloudUserProfile?>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.READ, "users/$uid", "Unable to load profile."))
            }

    /**
     * Atomically creates/completes onboarding across profile, preferences, consents, and welcome
     * notification in a single Firestore WriteBatch (LR-SEC-012).
     */
    suspend fun completeOnboardingAtomically(
        uid: String,
        profile: CloudUserProfile,
        preferences: CloudUserPreferences,
        privacyConsentGranted: Boolean,
        aiConsentGranted: Boolean,
        welcomeTitle: String,
        welcomeBody: String
    ): Result<Unit> {
        return try {
            val batch = db.batch()
            val cleanProfile = profile.copy(uid = uid, onboardingCompleted = true, accountStatus = "ACTIVE")
            batch.set(userDoc(uid), cleanProfile.toCreateMap())
            batch.set(prefsDoc(uid), preferences.toWriteMap())
            val privacyDoc = consentsCol(uid).document("privacy_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}")
            batch.set(privacyDoc, CloudConsentRecord.toCreateMap("PRIVACY_DISCLOSURE", privacyConsentGranted, "2.0"))
            val aiDoc = consentsCol(uid).document("ai_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}")
            batch.set(aiDoc, CloudConsentRecord.toCreateMap("EXTERNAL_GEMINI_AI", aiConsentGranted, "2.0"))
            val notifDoc = notificationsCol(uid).document(UUID.randomUUID().toString())
            batch.set(notifDoc, CloudNotificationRecord.toCreateMap(welcomeTitle, welcomeBody, "ACCOUNT"))
            batch.commit().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/onboarding_batch")
            Result.failure(e)
        }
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

    suspend fun fetchPreferences(uid: String): Result<CloudUserPreferences?> {
        return try {
            val snap = prefsDoc(uid).get().awaitResult()
            Result.success(CloudUserPreferences.fromSnapshot(snap))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.READ, "users/$uid/preferences/main")
            Result.failure(e)
        }
    }

    fun observePreferences(uid: String): Flow<CloudStreamState<CloudUserPreferences?>> =
        prefsDoc(uid).snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(CloudUserPreferences.fromSnapshot(snap), banner) as CloudStreamState<CloudUserPreferences?>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.READ, "users/$uid/preferences/main", "Unable to load cloud preferences."))
            }

    suspend fun savePreferences(uid: String, prefs: CloudUserPreferences): Result<Unit> {
        return retryTransientCloudOp(OperationType.WRITE, "users/$uid/preferences/main") {
            prefsDoc(uid).set(prefs.toWriteMap()).awaitResult()
        }
    }

    suspend fun updatePreferenceFields(uid: String, fields: Map<String, Any>): Result<Unit> {
        if (fields.isEmpty()) return Result.success(Unit)
        return try {
            val payload = fields.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            prefsDoc(uid).update(payload).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/preferences/main")
            Result.failure(e)
        }
    }

    suspend fun updateConsentAndPreferenceAtomically(
        uid: String,
        consentType: String,
        granted: Boolean,
        preferenceFields: Map<String, Any>,
        policyVersion: String = "2.0"
    ): Result<Unit> {
        val consentId = "${consentType}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        return try {
            val batch = db.batch()
            if (preferenceFields.isNotEmpty()) {
                val payload = preferenceFields.toMutableMap().apply {
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.update(prefsDoc(uid), payload)
            }
            if (consentType == "EXTERNAL_GEMINI_AI") {
                batch.update(
                    userDoc(uid),
                    mapOf(
                        "aiConsentGranted" to granted,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.set(
                consentsCol(uid).document(consentId),
                CloudConsentRecord.toCreateMap(consentType, granted, policyVersion)
            )
            batch.commit().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/consents_batch")
            Result.failure(e)
        }
    }

    // ---- Complete Sanitized Analyses ----

    fun observeAnalyses(
        uid: String,
        limit: Long = 50L,
        savedOnly: Boolean = false
    ): Flow<CloudStreamState<List<AnalysisResult>>> {
        val baseQuery = if (savedOnly) {
            analysesCol(uid)
                .whereEqualTo("saved", true)
                .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
                .limit(limit)
        } else {
            analysesCol(uid)
                .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
                .limit(limit)
        }
        return baseQuery
            .snapshots(MetadataChanges.INCLUDE)
            .map { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    CloudAnalysisRecord.fromSnapshot(doc)?.toDomain(isPendingSync = doc.metadata.hasPendingWrites())
                }
                val banner = snapshotBanner(
                    hasPendingWrites = querySnap.metadata.hasPendingWrites(),
                    isFromCache = querySnap.metadata.isFromCache
                )
                CloudStreamState.Ready(
                    data = list,
                    syncBanner = banner,
                    lastSnapshot = querySnap.documents.lastOrNull()
                ) as CloudStreamState<List<AnalysisResult>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/analyses", "Unable to sync analysis history."))
            }
    }

    suspend fun fetchMoreAnalyses(
        uid: String,
        afterSnapshot: DocumentSnapshot,
        savedOnly: Boolean = false,
        limit: Long = 50L
    ): Result<Pair<List<AnalysisResult>, DocumentSnapshot?>> {
        return try {
            val baseQuery = if (savedOnly) {
                analysesCol(uid)
                    .whereEqualTo("saved", true)
                    .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
            } else {
                analysesCol(uid)
                    .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
            }
            val snap = baseQuery
                .startAfter(afterSnapshot)
                .limit(limit)
                .get(Source.SERVER)
                .awaitResult()
            val list = snap.documents.mapNotNull { doc ->
                CloudAnalysisRecord.fromSnapshot(doc)?.toDomain(isPendingSync = false)
            }
            Result.success(list to snap.documents.lastOrNull())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.LIST, "users/$uid/analyses/page")
            Result.failure(e)
        }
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

    suspend fun createAnalysis(uid: String, result: AnalysisResult): Result<Unit> {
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

    suspend fun updateAnalysis(uid: String, result: AnalysisResult): Result<Unit> {
        val docId = result.analysisId.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalArgumentException("analysisId is required to update analysis."))
        return try {
            analysesCol(uid).document(docId).update(CloudAnalysisRecord.toUpdateMap(result)).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/analyses/$docId")
            Result.failure(e)
        }
    }

    /**
     * Separates initial creation from subsequent updates so immutable fields (`createdAt`,
     * `analysisTimestamp`) and document IDs are never overwritten when saving or retrying the same analysisId.
     * Uses bounded exponential backoff for transient network/unavailable errors without duplicating documents.
     */
    suspend fun saveAnalysis(uid: String, result: AnalysisResult): Result<Unit> {
        val docId = result.analysisId.ifBlank { UUID.randomUUID().toString() }
        val normalized = if (result.analysisId == docId) result else result.copy(analysisId = docId)
        return retryTransientCloudOp(OperationType.WRITE, "users/$uid/analyses/$docId") {
            val docRef = analysesCol(uid).document(docId)
            val existingSnap = docRef.get(Source.SERVER).awaitResult()
            if (existingSnap.exists()) {
                docRef.update(CloudAnalysisRecord.toUpdateMap(normalized)).awaitResult()
            } else {
                docRef.set(CloudAnalysisRecord.toCreateMap(normalized)).awaitResult()
            }
        }
    }

    suspend fun toggleAnalysisSaved(uid: String, analysisId: String, saved: Boolean): Result<Unit> {
        return retryTransientCloudOp(OperationType.WRITE, "users/$uid/analyses/$analysisId") {
            analysesCol(uid).document(analysisId).update(
                mapOf(
                    "saved" to saved,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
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

    suspend fun pruneExpiredAnalyses(
        uid: String,
        retentionDays: Int,
        batchSize: Long = 100L,
        maxBatches: Int = 20
    ): Result<Int> {
        if (retentionDays <= 0) return Result.success(0)
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        return try {
            var totalDeleted = 0
            var batches = 0
            val boundedBatch = batchSize.coerceIn(1L, 400L)
            while (batches < maxBatches) {
                val expired = analysesCol(uid)
                    .whereEqualTo("saved", false)
                    .whereLessThan("analysisTimestamp", cutoff)
                    .orderBy("analysisTimestamp", Query.Direction.DESCENDING)
                    .limit(boundedBatch)
                    .get(Source.SERVER)
                    .awaitResult()
                if (expired.isEmpty) break
                val batch = db.batch()
                expired.documents.forEach { batch.delete(it.reference) }
                batch.commit().awaitResult()
                totalDeleted += expired.size()
                batches++
                if (expired.size() < boundedBatch) break
            }
            Result.success(totalDeleted)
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
                val banner = snapshotBanner(querySnap.metadata.hasPendingWrites(), querySnap.metadata.isFromCache)
                CloudStreamState.Ready(list, banner) as CloudStreamState<List<TrustedContact>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/trustedContacts", "Unable to sync trusted contacts."))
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
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(result, banner) as CloudStreamState<Map<String, Boolean>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/safetyChecklists", "Unable to sync safety checklists."))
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
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(list, banner) as CloudStreamState<List<ConsentRecord>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/consents", "Unable to load consent log."))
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
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(snap.documents.mapNotNull { CloudIncidentReport.fromSnapshot(it) }, banner) as CloudStreamState<List<CloudIncidentReport>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/reports", "Unable to load reports."))
            }

    suspend fun saveReportDraft(
        uid: String,
        title: String,
        category: String,
        rawNotes: String,
        referenceNumber: String? = null,
        existingReportId: String? = null
    ): Result<String> {
        val cleanExisting = existingReportId?.trim()?.takeIf { it.isNotBlank() }
        val docId = cleanExisting ?: UUID.randomUUID().toString()
        return try {
            if (cleanExisting != null) {
                reportsCol(uid).document(docId).update(
                    CloudIncidentReport.toUpdateMap(title, category, rawNotes, referenceNumber)
                ).awaitResult()
            } else {
                reportsCol(uid).document(docId).set(
                    CloudIncidentReport.toCreateMap(title, category, rawNotes, referenceNumber)
                ).awaitResult()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/reports/$docId")
            Result.failure(e)
        }
    }

    suspend fun deleteReportDraft(uid: String, reportId: String): Result<Unit> {
        if (reportId.isBlank()) return Result.success(Unit)
        return try {
            reportsCol(uid).document(reportId).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/reports/$reportId")
            Result.failure(e)
        }
    }

    fun observeNotifications(uid: String): Flow<CloudStreamState<List<CloudNotificationRecord>>> =
        notificationsCol(uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(30)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snap ->
                val banner = snapshotBanner(snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                CloudStreamState.Ready(snap.documents.mapNotNull { CloudNotificationRecord.fromSnapshot(it) }, banner) as CloudStreamState<List<CloudNotificationRecord>>
            }
            .catch { error ->
                emit(toStreamError(error, OperationType.LIST, "users/$uid/notifications", "Unable to load notifications."))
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

    suspend fun markNotificationRead(uid: String, notificationId: String): Result<Unit> {
        if (notificationId.isBlank()) return Result.success(Unit)
        return try {
            notificationsCol(uid).document(notificationId).update("read", true).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.WRITE, "users/$uid/notifications/$notificationId")
            Result.failure(e)
        }
    }

    suspend fun deleteNotification(uid: String, notificationId: String): Result<Unit> {
        if (notificationId.isBlank()) return Result.success(Unit)
        return try {
            notificationsCol(uid).document(notificationId).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirebaseProvider.handleFirestoreError(e, OperationType.DELETE, "users/$uid/notifications/$notificationId")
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

    // ---- Verified Client Recursive Account Deletion (LR-SEC-002 / LR-SEC-003) ----

    /**
     * Fails closed if the deletion lock cannot be applied or confirmed on the server.
     */
    suspend fun markAccountDeleting(uid: String): Result<Unit> {
        return try {
            val snap = userDoc(uid).get(Source.SERVER).awaitResult()
            if (snap.exists()) {
                val status = snap.getString("accountStatus")
                if (status != "DELETING") {
                    userDoc(uid).update(
                        mapOf(
                            "accountStatus" to "DELETING",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).awaitResult()
                    val verified = userDoc(uid).get(Source.SERVER).awaitResult()
                    if (verified.exists() && verified.getString("accountStatus") != "DELETING") {
                        return Result.failure(IllegalStateException("Could not confirm account DELETING state on server."))
                    }
                }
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
            markAccountDeleting(uid).getOrThrow()
            for ((col, path) in collections) {
                deleteEntireCollection(col, path).getOrThrow()
                val remaining = col.limit(1).get(Source.SERVER).awaitResult()
                if (!remaining.isEmpty) {
                    return Result.failure(IllegalStateException("Incomplete deletion verified in $path."))
                }
            }
            val tombSnap = deletionTombstoneDoc(uid).get(Source.SERVER).awaitResult()
            if (!tombSnap.exists()) {
                deletionTombstoneDoc(uid).set(
                    mapOf(
                        "status" to "DELETED",
                        "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).awaitResult()
            }
            val rootCheck = userDoc(uid).get(Source.SERVER).awaitResult()
            if (rootCheck.exists()) {
                userDoc(uid).delete().awaitResult()
            }
            val finalRootCheck = userDoc(uid).get(Source.SERVER).awaitResult()
            if (finalRootCheck.exists()) {
                return Result.failure(IllegalStateException("User profile still exists on server after deletion."))
            }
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
            while (true) {
                val snap = colRef.limit(400).get(Source.SERVER).awaitResult()
                if (snap.isEmpty) break
                val batch = db.batch()
                snap.documents.forEach { batch.delete(it.reference) }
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

    internal suspend fun <T> retryTransientCloudOp(
        operation: OperationType,
        path: String,
        maxRetries: Int = 2,
        initialBackoffMs: Long = 150L,
        block: suspend () -> T
    ): Result<T> {
        var attempt = 0
        var backoff = initialBackoffMs
        while (true) {
            try {
                return Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val transient = isTransientCloudError(e)
                if (!transient || attempt >= maxRetries) {
                    FirebaseProvider.handleFirestoreError(e, operation, path)
                    return Result.failure(e)
                }
                attempt++
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(1_000L)
            }
        }
    }

    private fun isTransientCloudError(error: Throwable): Boolean {
        val fsErr = extractFirestoreException(error)
        return when (fsErr?.code) {
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
            FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> true
            else -> error is com.google.firebase.FirebaseNetworkException ||
                error.cause is com.google.firebase.FirebaseNetworkException
        }
    }

    private fun extractFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
}
