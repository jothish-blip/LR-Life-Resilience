package com.example.core.drafts

import android.content.Context
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Volatile in-memory draft model for unfinished analysis inputs during the active authenticated session.
 * Drafts are NEVER persisted to device storage or synced to Firestore.
 */
data class AnalysisDraft(
    val analysisType: AnalysisType,
    val primaryInput: String = "",
    val secondaryInput: String = "",
    val headersInput: String = "",
    val reviewedOcrText: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun hasContent(): Boolean =
        primaryInput.isNotBlank() ||
            secondaryInput.isNotBlank() ||
            headersInput.isNotBlank() ||
            reviewedOcrText.isNotBlank()

    fun redactedPreview(maxLen: Int = 72): String {
        val raw = listOf(primaryInput, reviewedOcrText, secondaryInput)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        return SensitiveDataRedactor.makeSanitizedTitle(raw, maxLen = maxLen)
    }

    fun sanitizedSummaryForLog(): String {
        val len = primaryInput.length + secondaryInput.length + headersInput.length + reviewedOcrText.length
        return SensitiveDataRedactor.redactForPolicy(
            input = "type=${analysisType.name} len=$len",
            policy = SanitizationPolicy.LOGGING_AND_DIAGNOSTICS
        ).sanitizedText
    }
}

/**
 * Legacy persistent draft cleanup helper.
 * Persistent local draft storage (`lr_encrypted_drafts` / `drafts_v1_*.enc`) has been eliminated;
 * this utility silently deletes any leftover legacy draft files on app startup without reading or uploading them.
 */
class AnalysisDraftStore(
    private val context: Context
) {
    private val legacyDraftDir: File
        get() = File(context.filesDir, "lr_encrypted_drafts")

    suspend fun purgeLegacyDraftFiles(): Boolean = withContext(Dispatchers.IO) {
        val dirRemoved = if (legacyDraftDir.exists()) {
            legacyDraftDir.deleteRecursively()
        } else {
            true
        }
        val rootStraysRemoved = context.filesDir
            .listFiles { file -> file.name.startsWith("drafts_v1_") }
            ?.all { !it.exists() || it.delete() }
            ?: true
        dirRemoved && rootStraysRemoved
    }
}
