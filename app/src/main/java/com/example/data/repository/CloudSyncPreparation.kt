package com.example.data.repository

import com.example.domain.model.AnalysisResult
import com.example.domain.model.TrustedContact

/**
 * Phase 02 architecture preparation contracts.
 *
 * Phase 01 intentionally keeps all data on-device and does NOT implement Firebase Auth
 * or Cloud Firestore synchronization. Future phases will bind authenticated cloud sync
 * behind these sanitized repository interfaces.
 */
data class SanitizedCloudRecordPayload(
    val analysisId: String,
    val contentType: String,
    val sanitizedTitle: String,
    val assessment: String,
    val threatCategories: List<String>,
    val summary: String,
    val analysisTimestamp: Long,
    val updatedAt: Long
)

interface CloudSyncGateway {
    fun isCloudSyncConfigured(): Boolean = false
    suspend fun pushSanitizedAnalysisRecord(userId: String, payload: SanitizedCloudRecordPayload): Result<Unit>
    suspend fun pullSanitizedAnalysisRecords(userId: String): Result<List<SanitizedCloudRecordPayload>>
    suspend fun pushTrustedContacts(userId: String, contacts: List<TrustedContact>): Result<Unit>
    suspend fun deleteAllRemoteUserData(userId: String): Result<Unit>
}

object DisabledCloudSyncGateway : CloudSyncGateway {
    override suspend fun pushSanitizedAnalysisRecord(userId: String, payload: SanitizedCloudRecordPayload): Result<Unit> =
        Result.failure(UnsupportedOperationException("Cloud synchronization is not enabled in local-only mode."))

    override suspend fun pullSanitizedAnalysisRecords(userId: String): Result<List<SanitizedCloudRecordPayload>> =
        Result.failure(UnsupportedOperationException("Cloud pull is unavailable when cloud synchronization is disabled."))

    override suspend fun pushTrustedContacts(userId: String, contacts: List<TrustedContact>): Result<Unit> =
        Result.failure(UnsupportedOperationException("Cloud synchronization is not enabled in local-only mode."))

    override suspend fun deleteAllRemoteUserData(userId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Remote cloud deletion is unavailable when cloud synchronization is disabled."))
}

fun AnalysisResult.toSanitizedCloudPayload(): SanitizedCloudRecordPayload {
    fun sanitize(raw: String): String = com.example.core.security.SensitiveDataRedactor.redactForPolicy(
        input = raw,
        policy = com.example.core.security.SanitizationPolicy.FUTURE_CLOUD_SYNC,
        maskContactIdentifiers = true
    ).sanitizedText

    return SanitizedCloudRecordPayload(
        analysisId = analysisId,
        contentType = contentType.name,
        sanitizedTitle = sanitize(sanitizedTitle),
        assessment = assessment.name,
        threatCategories = threatCategories.map { sanitize(it) },
        summary = sanitize(summary),
        analysisTimestamp = analysisTimestamp,
        updatedAt = updatedAt
    )
}
