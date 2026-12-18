package com.example.core.drafts

import android.content.Context
import com.example.core.security.CryptoDecryptResult
import com.example.core.security.CryptoEncryptResult
import com.example.core.security.CryptoEngine
import com.example.core.security.CryptoManager
import com.example.core.security.InputSanitizer
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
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

@Serializable
private data class EncryptedDraftEnvelope(
    val schemaVersion: Int = 1,
    val drafts: Map<String, AnalysisDraft> = emptyMap()
)

sealed interface DraftSaveResult {
    data object Saved : DraftSaveResult
    data object Cleared : DraftSaveResult
    data class EncryptionUnavailable(val reason: String) : DraftSaveResult
}

sealed interface DraftLoadResult {
    data class Loaded(val drafts: Map<AnalysisType, AnalysisDraft>) : DraftLoadResult
    data class Failure(val reason: String) : DraftLoadResult
}

/**
 * Local-only encrypted draft persistence for unfinished analyses.
 *
 * Design invariants:
 * - Deliberate device-only exception: unfinished drafts are NEVER synced to Firestore.
 * - Isolated strictly per authenticated UID and per [AnalysisType].
 * - Encrypted at rest with Android Keystore AES-256-GCM ([CryptoManager] default) and fails closed
 *   (never falls back to plaintext or Base64 encoding if encryption fails).
 */
class AnalysisDraftStore(
    private val context: Context,
    private val cryptoEngine: CryptoEngine = CryptoManager()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val fileMutex = Mutex()
    private val draftDir: File by lazy {
        File(context.filesDir, "lr_encrypted_drafts").apply { mkdirs() }
    }

    private fun accountDraftFile(uid: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uid.trim().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(draftDir, "drafts_v1_$digest.enc")
    }

    suspend fun loadDrafts(uid: String): DraftLoadResult = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext DraftLoadResult.Loaded(emptyMap())
        fileMutex.withLock {
            loadDraftsLocked(uid)
        }
    }

    suspend fun upsertDraft(uid: String, draft: AnalysisDraft): DraftSaveResult = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext DraftSaveResult.Cleared
        val normalized = draft.copy(
            primaryInput = InputSanitizer.sanitizeInput(draft.primaryInput, InputSanitizer.MAX_TEXT_LENGTH),
            secondaryInput = InputSanitizer.sanitizeInput(draft.secondaryInput, InputSanitizer.MAX_TEXT_LENGTH),
            headersInput = InputSanitizer.sanitizeInput(draft.headersInput, 4000),
            reviewedOcrText = InputSanitizer.sanitizeInput(draft.reviewedOcrText, InputSanitizer.MAX_TEXT_LENGTH),
            updatedAt = if (draft.updatedAt <= 0L) System.currentTimeMillis() else draft.updatedAt
        )
        fileMutex.withLock {
            val current = when (val loaded = loadDraftsLocked(uid)) {
                is DraftLoadResult.Loaded -> loaded.drafts.toMutableMap()
                is DraftLoadResult.Failure -> mutableMapOf()
            }
            if (!normalized.hasContent()) {
                current.remove(normalized.analysisType)
            } else {
                current[normalized.analysisType] = normalized
            }
            writeDraftMapLocked(uid, current)
        }
    }

    suspend fun deleteDraft(uid: String, type: AnalysisType): DraftSaveResult = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext DraftSaveResult.Cleared
        fileMutex.withLock {
            val current = when (val loaded = loadDraftsLocked(uid)) {
                is DraftLoadResult.Loaded -> loaded.drafts.toMutableMap()
                is DraftLoadResult.Failure -> mutableMapOf()
            }
            current.remove(type)
            writeDraftMapLocked(uid, current)
        }
    }

    suspend fun clearAccountDrafts(uid: String): Boolean = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext true
        fileMutex.withLock {
            val target = accountDraftFile(uid)
            val temp = File(target.parentFile, "${target.name}.tmp")
            val tempDeleted = !temp.exists() || temp.delete()
            val targetDeleted = !target.exists() || target.delete()
            tempDeleted && targetDeleted
        }
    }

    suspend fun purgeAllDraftFiles(): Boolean = withContext(Dispatchers.IO) {
        fileMutex.withLock {
            if (!draftDir.exists()) return@withLock true
            draftDir.listFiles()?.all { file -> !file.exists() || file.delete() } ?: true
        }
    }

    private fun loadDraftsLocked(uid: String): DraftLoadResult {
        val target = accountDraftFile(uid)
        if (!target.exists() || target.length() == 0L) {
            return DraftLoadResult.Loaded(emptyMap())
        }
        val storedCipher = try {
            target.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return DraftLoadResult.Failure("Could not read encrypted local drafts file.")
        }
        if (storedCipher.isBlank()) {
            return DraftLoadResult.Loaded(emptyMap())
        }

        val plainJson = when (val dec = cryptoEngine.decrypt(storedCipher)) {
            is CryptoDecryptResult.Success -> dec.plainText
            is CryptoDecryptResult.KeyUnavailable -> {
                return DraftLoadResult.Failure("Encrypted draft key unavailable: ${dec.reason}")
            }
            is CryptoDecryptResult.Corrupted -> {
                return DraftLoadResult.Failure("Saved draft failed integrity check: ${dec.reason}")
            }
            is CryptoDecryptResult.LegacyUnencrypted -> {
                return DraftLoadResult.Failure("Unencrypted draft format rejected by fail-closed policy.")
            }
        }

        return try {
            val envelope = json.decodeFromString<EncryptedDraftEnvelope>(plainJson)
            val mapped = buildMap {
                envelope.drafts.forEach { (key, draft) ->
                    val type = AnalysisType.entries.firstOrNull { it.name == key } ?: draft.analysisType
                    if (draft.hasContent()) {
                        put(type, draft.copy(analysisType = type))
                    }
                }
            }
            DraftLoadResult.Loaded(mapped)
        } catch (_: Exception) {
            DraftLoadResult.Failure("Saved draft payload could not be parsed.")
        }
    }

    private fun writeDraftMapLocked(
        uid: String,
        drafts: Map<AnalysisType, AnalysisDraft>
    ): DraftSaveResult {
        val target = accountDraftFile(uid)
        if (drafts.isEmpty()) {
            if (target.exists()) target.delete()
            return DraftSaveResult.Cleared
        }

        val envelope = EncryptedDraftEnvelope(
            schemaVersion = 1,
            drafts = drafts.mapKeys { it.key.name }
        )
        val rawJson = json.encodeToString(envelope)
        val cipherText = when (val enc = cryptoEngine.encrypt(rawJson)) {
            is CryptoEncryptResult.Success -> enc.cipherText
            is CryptoEncryptResult.Failure -> {
                // Fail closed: never write plaintext or insecure Base64 fallback.
                return DraftSaveResult.EncryptionUnavailable(enc.reason)
            }
        }

        return try {
            draftDir.mkdirs()
            val temp = File(draftDir, "${target.name}.tmp")
            temp.writeText(cipherText, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.writeText(cipherText, Charsets.UTF_8)
                temp.delete()
            }
            DraftSaveResult.Saved
        } catch (_: Exception) {
            DraftSaveResult.EncryptionUnavailable("Could not write encrypted draft to app-private storage.")
        }
    }
}
