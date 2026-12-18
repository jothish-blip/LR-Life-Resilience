package com.example.data.model

import androidx.annotation.Keep
import com.example.core.localization.AppLanguage
import com.example.core.security.InputSanitizer
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.data.local.UserPreferences
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ConsentRecord
import com.example.domain.model.ProcessingMode
import com.example.domain.model.SyncStatus
import com.example.domain.model.TrustedContact
import com.example.ui.theme.ThemeMode
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val CURRENT_CLOUD_SCHEMA_VERSION = 1

enum class CloudSyncStatusBanner {
    SYNCED,
    SYNCING,
    OFFLINE_MEMORY_ONLY,
    PERMISSION_DENIED,
    RETRY_REQUIRED,
    SESSION_EXPIRED,
    CONFLICT_RECOVERED,
    ERROR;

    fun toUserFacingLabel(): String = when (this) {
        SYNCED -> "Synced"
        SYNCING -> "Syncing"
        OFFLINE_MEMORY_ONLY -> "Offline"
        PERMISSION_DENIED -> "Permission check"
        RETRY_REQUIRED -> "Retry sync"
        SESSION_EXPIRED -> "Session expired"
        CONFLICT_RECOVERED -> "Sync recovered"
        ERROR -> "Sync issue"
    }
}

object CloudSyncMetadataResolver {
    fun resolveSnapshotBanner(
        hasPendingWrites: Boolean,
        isFromCache: Boolean,
        isOnline: Boolean
    ): CloudSyncStatusBanner = when {
        hasPendingWrites && isOnline -> CloudSyncStatusBanner.SYNCING
        hasPendingWrites || isFromCache || !isOnline -> CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY
        else -> CloudSyncStatusBanner.SYNCED
    }

    fun combineBanners(banners: Collection<CloudSyncStatusBanner>): CloudSyncStatusBanner {
        if (banners.isEmpty()) return CloudSyncStatusBanner.SYNCED
        val priority = listOf(
            CloudSyncStatusBanner.PERMISSION_DENIED,
            CloudSyncStatusBanner.SESSION_EXPIRED,
            CloudSyncStatusBanner.RETRY_REQUIRED,
            CloudSyncStatusBanner.ERROR,
            CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
            CloudSyncStatusBanner.SYNCING,
            CloudSyncStatusBanner.CONFLICT_RECOVERED,
            CloudSyncStatusBanner.SYNCED
        )
        return priority.firstOrNull { it in banners } ?: CloudSyncStatusBanner.SYNCED
    }
}

sealed interface CloudOperationState {
    data object Idle : CloudOperationState
    data class Saving(val operationLabel: String) : CloudOperationState
    data class Succeeded(val message: String? = null) : CloudOperationState
    data class PermissionDenied(val reason: String) : CloudOperationState
    data class SessionExpired(val reason: String) : CloudOperationState
    data class NetworkUnavailable(val reason: String) : CloudOperationState
    data class Failed(val reason: String) : CloudOperationState
}

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    val uid: String = "",
    val firstName: String = "",
    val lastName: String = "",
    val age: Int = 18,
    val ageEligible: Boolean = true,
    val country: String = "India",
    val stateOrRegion: String = "",
    val cityOrTown: String? = null,
    val preferredLanguage: String = AppLanguage.ENGLISH.code,
    val profession: String = "",
    val discoverySource: String? = null,
    val photoStoragePath: String? = null,
    val photoDownloadUrl: String? = null,
    val linkedProviders: List<String> = emptyList(),
    val onboardingCompleted: Boolean = false,
    val privacyAcknowledged: Boolean = false,
    val aiConsentGranted: Boolean = false,
    val accountStatus: String = "ACTIVE",
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val fullName: String
        get() = listOf(firstName.trim(), lastName.trim()).filter { it.isNotBlank() }.joinToString(" ")

    val initials: String
        get() {
            val f = firstName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
            val l = lastName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
            return (f + l).ifBlank { "LR" }
        }

    fun toCreateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("uid", uid)
        put("firstName", firstName.trim().take(80))
        put("lastName", lastName.trim().take(80))
        put("age", age)
        put("ageEligible", age >= 18 && ageEligible)
        put("country", country.trim().take(80))
        put("stateOrRegion", stateOrRegion.trim().take(80))
        put("cityOrTown", cityOrTown?.trim()?.take(80)?.takeIf { it.isNotBlank() })
        put("preferredLanguage", AppLanguage.fromCode(preferredLanguage).code)
        put("profession", profession.trim().take(80))
        put("discoverySource", discoverySource?.trim()?.take(80)?.takeIf { it.isNotBlank() })
        put("photoStoragePath", photoStoragePath?.trim()?.take(256)?.takeIf { it.isNotBlank() })
        put("photoDownloadUrl", photoDownloadUrl?.trim()?.take(512)?.takeIf { it.isNotBlank() })
        put("linkedProviders", linkedProviders.distinct().take(5))
        put("onboardingCompleted", onboardingCompleted)
        put("privacyAcknowledged", privacyAcknowledged)
        put("aiConsentGranted", aiConsentGranted)
        put("accountStatus", if (accountStatus == "DELETING") "DELETING" else "ACTIVE")
        put("schemaVersion", CURRENT_CLOUD_SCHEMA_VERSION)
        put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    companion object {
        fun toProfileDetailsUpdateMap(
            firstName: String,
            lastName: String,
            age: Int,
            country: String,
            stateOrRegion: String,
            cityOrTown: String?,
            profession: String,
            discoverySource: String?,
            preferredLanguage: AppLanguage
        ): Map<String, Any> {
            val cleanCity = cityOrTown?.trim()?.take(80)?.takeIf { it.isNotBlank() }
            val cleanDiscovery = discoverySource?.trim()?.take(80)?.takeIf { it.isNotBlank() }
            return mapOf(
                "firstName" to InputSanitizer.sanitizeInput(firstName, 80),
                "lastName" to InputSanitizer.sanitizeInput(lastName, 80),
                "age" to age,
                "ageEligible" to (age >= 18),
                "country" to InputSanitizer.sanitizeInput(country, 80).ifBlank { "India" },
                "stateOrRegion" to InputSanitizer.sanitizeInput(stateOrRegion, 80),
                "cityOrTown" to (cleanCity ?: FieldValue.delete()),
                "profession" to InputSanitizer.sanitizeInput(profession, 80),
                "discoverySource" to (cleanDiscovery ?: FieldValue.delete()),
                "preferredLanguage" to preferredLanguage.code,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

        fun toClearAvatarUpdateMap(): Map<String, Any> = mapOf(
            "photoStoragePath" to FieldValue.delete(),
            "photoDownloadUrl" to FieldValue.delete(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun fromSnapshot(doc: DocumentSnapshot): CloudUserProfile? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            @Suppress("UNCHECKED_CAST")
            val providers = (data["linkedProviders"] as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val eligible = (data["ageEligible"] as? Boolean) ?: false
            val parsedAge = (data["age"] as? Number)?.toInt() ?: if (eligible) 18 else 0
            return CloudUserProfile(
                uid = (data["uid"] as? String).orEmpty().ifBlank { doc.id },
                firstName = (data["firstName"] as? String).orEmpty(),
                lastName = (data["lastName"] as? String).orEmpty(),
                age = parsedAge,
                ageEligible = eligible && parsedAge >= 18,
                country = (data["country"] as? String).orEmpty().ifBlank { "India" },
                stateOrRegion = (data["stateOrRegion"] as? String).orEmpty(),
                cityOrTown = data["cityOrTown"] as? String,
                preferredLanguage = (data["preferredLanguage"] as? String) ?: AppLanguage.ENGLISH.code,
                profession = (data["profession"] as? String).orEmpty(),
                discoverySource = data["discoverySource"] as? String,
                photoStoragePath = data["photoStoragePath"] as? String,
                photoDownloadUrl = data["photoDownloadUrl"] as? String,
                linkedProviders = providers,
                onboardingCompleted = (data["onboardingCompleted"] as? Boolean) ?: false,
                privacyAcknowledged = (data["privacyAcknowledged"] as? Boolean) ?: false,
                aiConsentGranted = (data["aiConsentGranted"] as? Boolean) ?: false,
                accountStatus = (data["accountStatus"] as? String) ?: "ACTIVE",
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                createdAt = data["createdAt"] as? Timestamp,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudUserPreferences(
    val themeMode: String = ThemeMode.SYSTEM.name,
    val language: String = AppLanguage.ENGLISH.code,
    val localOnlyProcessing: Boolean = false,
    val aiAssistedAnalysis: Boolean = false,
    val externalAiConsentGranted: Boolean = false,
    val saveAnalysisHistory: Boolean = true,
    val redactSensitiveInfo: Boolean = true,
    val dataRetentionDays: Int = 30,
    val notificationsEnabled: Boolean = false,
    val safetyRemindersEnabled: Boolean = false,
    val analysisNotificationsEnabled: Boolean = false,
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toUserPreferences(onboardingCompleted: Boolean = true): UserPreferences = UserPreferences(
        onboardingCompleted = onboardingCompleted,
        themeMode = ThemeMode.entries.firstOrNull { it.name == themeMode } ?: ThemeMode.SYSTEM,
        language = AppLanguage.fromCode(language),
        localOnlyProcessing = localOnlyProcessing,
        aiAssistedAnalysis = aiAssistedAnalysis,
        externalAiConsentGranted = externalAiConsentGranted,
        externalReputationChecks = false,
        saveAnalysisHistory = saveAnalysisHistory,
        redactSensitiveInfo = redactSensitiveInfo,
        dataRetentionDays = dataRetentionDays.coerceIn(1, 365),
        notificationsEnabled = notificationsEnabled,
        safetyRemindersEnabled = safetyRemindersEnabled,
        analysisNotificationsEnabled = analysisNotificationsEnabled
    )

    fun toWriteMap(): Map<String, Any> = mapOf(
        "themeMode" to (ThemeMode.entries.firstOrNull { it.name == themeMode }?.name ?: ThemeMode.SYSTEM.name),
        "language" to AppLanguage.fromCode(language).code,
        "localOnlyProcessing" to localOnlyProcessing,
        "aiAssistedAnalysis" to aiAssistedAnalysis,
        "externalAiConsentGranted" to externalAiConsentGranted,
        "saveAnalysisHistory" to saveAnalysisHistory,
        "redactSensitiveInfo" to redactSensitiveInfo,
        "dataRetentionDays" to dataRetentionDays.coerceIn(1, 365),
        "notificationsEnabled" to notificationsEnabled,
        "safetyRemindersEnabled" to safetyRemindersEnabled,
        "analysisNotificationsEnabled" to analysisNotificationsEnabled,
        "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    companion object {
        fun fromUserPreferences(prefs: UserPreferences): CloudUserPreferences = CloudUserPreferences(
            themeMode = prefs.themeMode.name,
            language = prefs.language.code,
            localOnlyProcessing = prefs.localOnlyProcessing,
            aiAssistedAnalysis = prefs.aiAssistedAnalysis,
            externalAiConsentGranted = prefs.externalAiConsentGranted,
            saveAnalysisHistory = prefs.saveAnalysisHistory,
            redactSensitiveInfo = prefs.redactSensitiveInfo,
            dataRetentionDays = if (prefs.dataRetentionDays <= 0) 365 else prefs.dataRetentionDays.coerceIn(1, 365),
            notificationsEnabled = prefs.notificationsEnabled,
            safetyRemindersEnabled = prefs.safetyRemindersEnabled,
            analysisNotificationsEnabled = prefs.analysisNotificationsEnabled
        )

        fun fromSnapshot(doc: DocumentSnapshot): CloudUserPreferences? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            return CloudUserPreferences(
                themeMode = (data["themeMode"] as? String) ?: ThemeMode.SYSTEM.name,
                language = (data["language"] as? String) ?: AppLanguage.ENGLISH.code,
                localOnlyProcessing = (data["localOnlyProcessing"] as? Boolean) ?: false,
                aiAssistedAnalysis = (data["aiAssistedAnalysis"] as? Boolean) ?: false,
                externalAiConsentGranted = (data["externalAiConsentGranted"] as? Boolean) ?: false,
                saveAnalysisHistory = (data["saveAnalysisHistory"] as? Boolean) ?: true,
                redactSensitiveInfo = (data["redactSensitiveInfo"] as? Boolean) ?: true,
                dataRetentionDays = ((data["dataRetentionDays"] as? Number)?.toInt() ?: 30).coerceIn(1, 365),
                notificationsEnabled = (data["notificationsEnabled"] as? Boolean) ?: false,
                safetyRemindersEnabled = (data["safetyRemindersEnabled"] as? Boolean) ?: false,
                analysisNotificationsEnabled = (data["analysisNotificationsEnabled"] as? Boolean) ?: false,
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudAnalysisRecord(
    @DocumentId val id: String = "",
    val contentType: String = AnalysisType.MESSAGE.name,
    val sanitizedTitle: String = "",
    val assessment: String = AssessmentLevel.INSUFFICIENT_INFORMATION.name,
    val threatCategories: List<String> = emptyList(),
    val summary: String = "",
    val whyItMatters: String = "",
    val observedIndicators: List<String> = emptyList(),
    val inferredIndicators: List<String> = emptyList(),
    val recommendedActions: List<String> = emptyList(),
    val verificationSteps: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val evidenceSources: List<String> = emptyList(),
    val extractedArtifacts: List<String> = emptyList(),
    val technicalDetails: String = "",
    val processingMode: String = ProcessingMode.LOCAL_ONLY.name,
    val analysisTimestamp: Long = 0L,
    val saved: Boolean = false,
    val syncStatus: String = SyncStatus.SYNCED.name,
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(isPendingSync: Boolean = false): AnalysisResult {
        val resolvedType = AnalysisType.entries.firstOrNull { it.name == contentType } ?: AnalysisType.MESSAGE
        val resolvedAssessment = AssessmentLevel.entries.firstOrNull { it.name == assessment }
            ?: AssessmentLevel.INSUFFICIENT_INFORMATION
        val resolvedMode = ProcessingMode.entries.firstOrNull { it.name == processingMode }
            ?: ProcessingMode.LOCAL_ONLY
        val resolvedSync = if (isPendingSync) {
            SyncStatus.PENDING_SYNC
        } else {
            SyncStatus.entries.firstOrNull { it.name == syncStatus } ?: SyncStatus.SYNCED
        }
        val resolvedAiInsights = if (resolvedMode == ProcessingMode.HYBRID_LOCAL_AND_AI ||
            evidenceSources.any { it.contains("AI", ignoreCase = true) }
        ) {
            inferredIndicators.takeIf { it.isNotEmpty() } ?: listOf(summary.take(240)).filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        return AnalysisResult(
            analysisId = id,
            contentType = resolvedType,
            sanitizedTitle = sanitizedTitle.ifBlank { "Analysis item" },
            assessment = resolvedAssessment,
            threatCategories = threatCategories,
            summary = summary,
            whyItMatters = whyItMatters,
            observedIndicators = observedIndicators,
            inferredIndicators = inferredIndicators,
            aiAssistedInsights = resolvedAiInsights,
            unverifiedAssumptions = limitations,
            recommendedActions = recommendedActions,
            verificationSteps = verificationSteps,
            limitations = limitations,
            evidenceSources = evidenceSources,
            extractedArtifacts = extractedArtifacts,
            technicalDetails = technicalDetails,
            processingMode = resolvedMode,
            analysisTimestamp = analysisTimestamp,
            isSaved = saved,
            syncStatus = resolvedSync,
            updatedAt = updatedAt?.toDate()?.time ?: analysisTimestamp
        )
    }

    companion object {
        private fun sanitizeText(raw: String, maxLen: Int): String {
            val normalized = InputSanitizer.sanitizeInput(raw, maxLen)
            return SensitiveDataRedactor.redactForPolicy(
                input = normalized,
                policy = SanitizationPolicy.FUTURE_CLOUD_SYNC,
                maskContactIdentifiers = true
            ).sanitizedText.take(maxLen)
        }

        private fun sanitizeList(items: List<String>, maxItems: Int, maxItemLen: Int): List<String> =
            items.map { sanitizeText(it, maxItemLen) }.filter { it.isNotBlank() }.distinct().take(maxItems)

        fun toCreateMap(result: AnalysisResult): Map<String, Any> {
            return mapOf(
                "contentType" to result.contentType.name.take(40),
                "sanitizedTitle" to sanitizeText(result.sanitizedTitle, 120).ifBlank { "Analysis item" },
                "assessment" to result.assessment.name.take(40),
                "threatCategories" to sanitizeList(result.threatCategories, 12, 120),
                "summary" to sanitizeText(result.summary, 800),
                "whyItMatters" to sanitizeText(result.whyItMatters, 600),
                "observedIndicators" to sanitizeList(result.observedIndicators, 25, 240),
                "inferredIndicators" to sanitizeList(result.inferredIndicators, 25, 240),
                "recommendedActions" to sanitizeList(result.recommendedActions, 25, 240),
                "verificationSteps" to sanitizeList(result.verificationSteps, 25, 240),
                "limitations" to sanitizeList(result.limitations, 25, 240),
                "evidenceSources" to sanitizeList(result.evidenceSources, 20, 160),
                "extractedArtifacts" to sanitizeList(result.extractedArtifacts, 25, 240),
                "technicalDetails" to sanitizeText(result.technicalDetails, 1600),
                "processingMode" to result.processingMode.name.take(40),
                "analysisTimestamp" to result.analysisTimestamp.coerceAtLeast(0L),
                "saved" to result.isSaved,
                "syncStatus" to SyncStatus.SYNCED.name,
                "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

        fun toUpdateMap(result: AnalysisResult): Map<String, Any> {
            return mapOf(
                "contentType" to result.contentType.name.take(40),
                "sanitizedTitle" to sanitizeText(result.sanitizedTitle, 120).ifBlank { "Analysis item" },
                "assessment" to result.assessment.name.take(40),
                "threatCategories" to sanitizeList(result.threatCategories, 12, 120),
                "summary" to sanitizeText(result.summary, 800),
                "whyItMatters" to sanitizeText(result.whyItMatters, 600),
                "observedIndicators" to sanitizeList(result.observedIndicators, 25, 240),
                "inferredIndicators" to sanitizeList(result.inferredIndicators, 25, 240),
                "recommendedActions" to sanitizeList(result.recommendedActions, 25, 240),
                "verificationSteps" to sanitizeList(result.verificationSteps, 25, 240),
                "limitations" to sanitizeList(result.limitations, 25, 240),
                "evidenceSources" to sanitizeList(result.evidenceSources, 20, 160),
                "extractedArtifacts" to sanitizeList(result.extractedArtifacts, 25, 240),
                "technicalDetails" to sanitizeText(result.technicalDetails, 1600),
                "processingMode" to result.processingMode.name.take(40),
                "saved" to result.isSaved,
                "syncStatus" to SyncStatus.SYNCED.name,
                "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

        fun fromSnapshot(doc: DocumentSnapshot): CloudAnalysisRecord? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            @Suppress("UNCHECKED_CAST")
            fun listOfStrings(key: String): List<String> =
                (data[key] as? List<*>)?.mapNotNull { it as? String }.orEmpty()

            return CloudAnalysisRecord(
                id = doc.id,
                contentType = (data["contentType"] as? String) ?: AnalysisType.MESSAGE.name,
                sanitizedTitle = (data["sanitizedTitle"] as? String).orEmpty(),
                assessment = (data["assessment"] as? String) ?: AssessmentLevel.INSUFFICIENT_INFORMATION.name,
                threatCategories = listOfStrings("threatCategories"),
                summary = (data["summary"] as? String).orEmpty(),
                whyItMatters = (data["whyItMatters"] as? String).orEmpty(),
                observedIndicators = listOfStrings("observedIndicators"),
                inferredIndicators = listOfStrings("inferredIndicators"),
                recommendedActions = listOfStrings("recommendedActions"),
                verificationSteps = listOfStrings("verificationSteps"),
                limitations = listOfStrings("limitations"),
                evidenceSources = listOfStrings("evidenceSources"),
                extractedArtifacts = listOfStrings("extractedArtifacts"),
                technicalDetails = (data["technicalDetails"] as? String).orEmpty(),
                processingMode = (data["processingMode"] as? String) ?: ProcessingMode.LOCAL_ONLY.name,
                analysisTimestamp = (data["analysisTimestamp"] as? Number)?.toLong() ?: 0L,
                saved = (data["saved"] as? Boolean) ?: false,
                syncStatus = (data["syncStatus"] as? String) ?: SyncStatus.SYNCED.name,
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                createdAt = data["createdAt"] as? Timestamp,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudTrustedContact(
    @DocumentId val id: String = "",
    val name: String = "",
    val phoneOrHandle: String = "",
    val relationship: String = "Family",
    val addedAt: Long = 0L,
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): TrustedContact = TrustedContact(
        id = id.hashCode().toLong(),
        cloudDocId = id,
        name = name,
        phoneOrHandle = phoneOrHandle,
        relationship = relationship,
        addedAt = addedAt
    )

    companion object {
        fun toCreateMap(contact: TrustedContact): Map<String, Any> = mapOf(
            "name" to InputSanitizer.sanitizeInput(contact.name, 80).ifBlank { "Trusted contact" },
            "phoneOrHandle" to InputSanitizer.sanitizeInput(contact.phoneOrHandle, 64),
            "relationship" to InputSanitizer.sanitizeInput(contact.relationship, 40).ifBlank { "Family" },
            "addedAt" to (if (contact.addedAt <= 0L) System.currentTimeMillis() else contact.addedAt),
            "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun toUpdateMap(contact: TrustedContact): Map<String, Any> = mapOf(
            "name" to InputSanitizer.sanitizeInput(contact.name, 80).ifBlank { "Trusted contact" },
            "phoneOrHandle" to InputSanitizer.sanitizeInput(contact.phoneOrHandle, 64),
            "relationship" to InputSanitizer.sanitizeInput(contact.relationship, 40).ifBlank { "Family" },
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun fromSnapshot(doc: DocumentSnapshot): CloudTrustedContact? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            return CloudTrustedContact(
                id = doc.id,
                name = (data["name"] as? String).orEmpty(),
                phoneOrHandle = (data["phoneOrHandle"] as? String).orEmpty(),
                relationship = (data["relationship"] as? String) ?: "Family",
                addedAt = (data["addedAt"] as? Number)?.toLong() ?: 0L,
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                createdAt = data["createdAt"] as? Timestamp,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudConsentRecord(
    @DocumentId val id: String = "",
    val consentType: String = "",
    val granted: Boolean = false,
    val policyVersion: String = "2.0",
    val recordedAt: Long = 0L,
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): ConsentRecord = ConsentRecord(
        id = id.hashCode().toLong(),
        consentType = consentType,
        granted = granted,
        timestamp = recordedAt,
        policyVersion = policyVersion
    )

    companion object {
        fun toCreateMap(consentType: String, granted: Boolean, policyVersion: String = "2.0"): Map<String, Any> = mapOf(
            "consentType" to consentType.take(64),
            "granted" to granted,
            "policyVersion" to policyVersion.take(20),
            "recordedAt" to System.currentTimeMillis(),
            "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun fromSnapshot(doc: DocumentSnapshot): CloudConsentRecord? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            return CloudConsentRecord(
                id = doc.id,
                consentType = (data["consentType"] as? String).orEmpty(),
                granted = (data["granted"] as? Boolean) ?: false,
                policyVersion = (data["policyVersion"] as? String) ?: "2.0",
                recordedAt = (data["recordedAt"] as? Number)?.toLong() ?: 0L,
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudIncidentReport(
    @DocumentId val id: String = "",
    val title: String = "",
    val category: String = "",
    val sanitizedSummary: String = "",
    val referenceNumber: String? = null,
    val status: String = "DRAFT",
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        fun toCreateMap(
            title: String,
            category: String,
            rawNotes: String,
            referenceNumber: String?,
            status: String = "DRAFT"
        ): Map<String, Any> {
            val safeSummary = SensitiveDataRedactor.redactForPolicy(
                InputSanitizer.sanitizeInput(rawNotes, 1200),
                SanitizationPolicy.FUTURE_CLOUD_SYNC,
                maskContactIdentifiers = true
            ).sanitizedText.take(1200)
            return buildMap<String, Any?> {
                put("title", InputSanitizer.sanitizeInput(title, 120).ifBlank { "Cyber Incident Draft" })
                put("category", InputSanitizer.sanitizeInput(category, 60).ifBlank { "General" })
                put("sanitizedSummary", safeSummary)
                put("referenceNumber", referenceNumber?.trim()?.take(64)?.takeIf { it.isNotBlank() })
                put("status", if (status == "SUBMITTED") "SUBMITTED" else "DRAFT")
                put("schemaVersion", CURRENT_CLOUD_SCHEMA_VERSION)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }.filterValues { it != null }.mapValues { it.value!! }
        }

        fun toUpdateMap(
            title: String,
            category: String,
            rawNotes: String,
            referenceNumber: String?,
            status: String = "DRAFT"
        ): Map<String, Any> {
            val safeSummary = SensitiveDataRedactor.redactForPolicy(
                InputSanitizer.sanitizeInput(rawNotes, 1200),
                SanitizationPolicy.FUTURE_CLOUD_SYNC,
                maskContactIdentifiers = true
            ).sanitizedText.take(1200)
            val cleanRef = referenceNumber?.trim()?.take(64)?.takeIf { it.isNotBlank() }
            return mapOf(
                "title" to InputSanitizer.sanitizeInput(title, 120).ifBlank { "Cyber Incident Draft" },
                "category" to InputSanitizer.sanitizeInput(category, 60).ifBlank { "General" },
                "sanitizedSummary" to safeSummary,
                "referenceNumber" to (cleanRef ?: FieldValue.delete()),
                "status" to if (status == "SUBMITTED") "SUBMITTED" else "DRAFT",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

        fun fromSnapshot(doc: DocumentSnapshot): CloudIncidentReport? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            return CloudIncidentReport(
                id = doc.id,
                title = (data["title"] as? String).orEmpty(),
                category = (data["category"] as? String).orEmpty(),
                sanitizedSummary = (data["sanitizedSummary"] as? String).orEmpty(),
                referenceNumber = data["referenceNumber"] as? String,
                status = (data["status"] as? String) ?: "DRAFT",
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                createdAt = data["createdAt"] as? Timestamp,
                updatedAt = data["updatedAt"] as? Timestamp
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudNotificationRecord(
    @DocumentId val id: String = "",
    val title: String = "",
    val body: String = "",
    val category: String = "SYSTEM",
    val read: Boolean = false,
    val schemaVersion: Int = CURRENT_CLOUD_SCHEMA_VERSION,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    companion object {
        fun toCreateMap(title: String, body: String, category: String = "SECURITY"): Map<String, Any> = mapOf(
            "title" to title.take(120),
            "body" to body.take(500),
            "category" to category.take(40),
            "read" to false,
            "schemaVersion" to CURRENT_CLOUD_SCHEMA_VERSION,
            "createdAt" to FieldValue.serverTimestamp()
        )

        fun fromSnapshot(doc: DocumentSnapshot): CloudNotificationRecord? {
            if (!doc.exists()) return null
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
            return CloudNotificationRecord(
                id = doc.id,
                title = (data["title"] as? String).orEmpty(),
                body = (data["body"] as? String).orEmpty(),
                category = (data["category"] as? String) ?: "SYSTEM",
                read = (data["read"] as? Boolean) ?: false,
                schemaVersion = (data["schemaVersion"] as? Number)?.toInt() ?: CURRENT_CLOUD_SCHEMA_VERSION,
                createdAt = data["createdAt"] as? Timestamp
            )
        }
    }
}
