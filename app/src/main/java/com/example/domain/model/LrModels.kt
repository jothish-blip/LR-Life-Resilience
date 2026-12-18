package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AnalysisType {
    MESSAGE,
    URL,
    CALL_NUMBER,
    APPLICATION_APK,
    QR_CODE,
    PAYMENT_UPI,
    EMAIL,
    SCREENSHOT,
    IDENTITY_LOGIN
}

@Serializable
enum class AssessmentLevel {
    HIGH_RISK,
    POTENTIAL_RISK,
    NO_OBVIOUS_RISK,
    INSUFFICIENT_INFORMATION,
    ANALYSIS_UNAVAILABLE
}

@Serializable
enum class ProcessingMode {
    LOCAL_ONLY,
    LOCAL_OFFLINE,
    HYBRID_LOCAL_AND_AI,
    LOCAL_FALLBACK_AI_ERROR
}

@Serializable
enum class SyncStatus {
    LOCAL_ONLY,
    PENDING_SYNC,
    SYNCED,
    RETRY_REQUIRED
}

@Serializable
data class AnalysisStageTimings(
    val validationMs: Long = 0L,
    val deterministicMs: Long = 0L,
    val urlInspectionMs: Long = 0L,
    val ocrMs: Long = 0L,
    val aiMs: Long = 0L,
    val totalMs: Long = 0L
)

@Serializable
data class AnalysisResult(
    val analysisId: String,
    val contentType: AnalysisType,
    val sanitizedTitle: String,
    val assessment: AssessmentLevel,
    val threatCategories: List<String>,
    val summary: String,
    val whyItMatters: String,
    val observedIndicators: List<String>,
    val inferredIndicators: List<String>,
    val recommendedActions: List<String>,
    val verificationSteps: List<String>,
    val limitations: List<String>,
    val evidenceSources: List<String>,
    val extractedArtifacts: List<String> = emptyList(),
    val technicalDetails: String = "",
    val processingMode: ProcessingMode,
    val analysisTimestamp: Long,
    val isSaved: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.LOCAL_ONLY,
    val updatedAt: Long = analysisTimestamp,
    val aiAssistedInsights: List<String> = emptyList(),
    val unverifiedAssumptions: List<String> = emptyList(),
    val completionStatus: String = "COMPLETE",
    val stageTimings: AnalysisStageTimings? = null
)

@Serializable
data class TrustedContact(
    val id: Long = 0,
    val name: String,
    val phoneOrHandle: String,
    val relationship: String,
    val addedAt: Long,
    val isLegacyUnencrypted: Boolean = false,
    val decryptionError: String? = null,
    val cloudDocId: String? = null
)

@Serializable
data class SafetyChecklistItem(
    val checklistId: String,
    val itemId: String,
    val title: String,
    val description: String,
    val isChecked: Boolean
)

@Serializable
data class ConsentRecord(
    val id: Long = 0,
    val consentType: String,
    val granted: Boolean,
    val timestamp: Long,
    val policyVersion: String
)

data class AnalysisInputRequest(
    val contentType: AnalysisType?,
    val primaryInput: String,
    val secondaryInput: String = "",
    val headersInput: String = "",
    val extractedOcrText: String = "",
    val packageNameOrApkInfo: ApkInspectionMetadata? = null,
    val aiConsentGranted: Boolean = false,
    val localOnlyMode: Boolean = false,
    val forceLocalOnly: Boolean = false,
    val redactSensitiveData: Boolean = true,
    val languageCode: String = "en"
)

@Serializable
data class ApkInspectionMetadata(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val sha256: String,
    val installerSource: String,
    val isDebuggable: Boolean,
    val exportedComponentsCount: Int,
    val requestedPermissions: List<String>,
    val grantedPermissions: List<String>,
    val highRiskPermissions: List<String>,
    val signingInfoSummary: String,
    val sourceType: String // "APK_FILE" or "INSTALLED_APP"
)
