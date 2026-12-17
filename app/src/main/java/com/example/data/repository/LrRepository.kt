package com.example.data.repository

import android.content.Context
import com.example.core.security.CryptoDecryptResult
import com.example.core.security.CryptoEncryptResult
import com.example.core.security.CryptoEngine
import com.example.core.security.InputSanitizer
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.data.local.AnalysisRecordEntity
import com.example.data.local.ConsentRecordEntity
import com.example.data.local.LrDatabase
import com.example.data.local.SafetyChecklistStateEntity
import com.example.data.local.TrustedContactEntity
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ConsentRecord
import com.example.domain.model.ProcessingMode
import com.example.domain.model.SyncStatus
import com.example.domain.model.TrustedContact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

sealed interface ContactSaveOutcome {
    data object Saved : ContactSaveOutcome
    data class Failed(val reason: String) : ContactSaveOutcome
}

data class LegacyMigrationOutcome(
    val migratedCount: Int,
    val failedCount: Int
)

sealed interface AnalysisSaveOutcome {
    data object Saved : AnalysisSaveOutcome
    data class SavedWithArtifactsOmitted(val reason: String) : AnalysisSaveOutcome
}

data class LegacyRecordSummary(
    val analysisCount: Int,
    val contactCount: Int,
    val checklistCount: Int,
    val consentCount: Int
) {
    val totalCount: Int get() = analysisCount + contactCount + checklistCount + consentCount
    val hasLegacyData: Boolean get() = totalCount > 0
}

class LrRepository(
    private val database: LrDatabase,
    private val cryptoEngine: CryptoEngine,
    private val cloudSyncGateway: CloudSyncGateway = DisabledCloudSyncGateway
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val analysisDao = database.analysisRecordDao()
    private val contactDao = database.trustedContactDao()
    private val checklistDao = database.safetyChecklistDao()
    private val consentDao = database.consentRecordDao()
    private val cacheDao = database.threatIntelligenceCacheDao()

    val allAnalysisRecords: Flow<List<AnalysisResult>> =
        analysisDao.observeAll().map { list -> list.mapNotNull { it.toDomainOrNull() } }

    fun observeRecentActivity(limit: Int = 5): Flow<List<AnalysisResult>> =
        analysisDao.observeRecent(limit).map { list -> list.mapNotNull { it.toDomainOrNull() } }

    val trustedContacts: Flow<List<TrustedContact>> =
        contactDao.observeAll().map { list ->
            list.map { entity -> entity.toDomain() }
        }

    val checklistStates: Flow<Map<String, Boolean>> =
        checklistDao.observeAll().map { items ->
            items.associate { "${it.checklistId}:${it.itemId}" to it.isChecked }
        }

    val consentRecords: Flow<List<ConsentRecord>> =
        consentDao.observeAll().map { list ->
            list.map {
                ConsentRecord(
                    id = it.id,
                    consentType = it.consentType,
                    granted = it.granted,
                    timestamp = it.timestamp,
                    policyVersion = it.policyVersion
                )
            }
        }

    fun isCloudSyncReady(): Boolean = cloudSyncGateway.isCloudSyncConfigured()

    suspend fun getLegacyRecordSummary(): LegacyRecordSummary {
        val analyses = analysisDao.observeAll().first().size
        val contacts = contactDao.observeAll().first().size
        val checklists = checklistDao.observeAll().first().size
        val consents = consentDao.observeAll().first().size
        return LegacyRecordSummary(
            analysisCount = analyses,
            contactCount = contacts,
            checklistCount = checklists,
            consentCount = consents
        )
    }

    suspend fun getAllLegacyAnalyses(): List<AnalysisResult> =
        analysisDao.observeAll().first().mapNotNull { it.toDomainOrNull() }

    suspend fun getAllLegacyContacts(): List<TrustedContact> =
        contactDao.observeAll().first().map { it.toDomain() }

    suspend fun getAllLegacyChecklists(): List<SafetyChecklistStateEntity> =
        checklistDao.observeAll().first()

    suspend fun getAllLegacyConsents(): List<ConsentRecordEntity> =
        consentDao.observeAll().first()

    /**
     * Enforces mandatory persistence sanitization across every stored text field
     * and protects extracted artifacts & technical details at rest when Keystore is available.
     */
    fun sanitizeResultForPersistence(result: AnalysisResult): AnalysisResult {
        fun clean(text: String, maxLen: Int = 800): String {
            val normalized = InputSanitizer.sanitizeInput(text, maxLen)
            return SensitiveDataRedactor.redactForPolicy(
                normalized,
                SanitizationPolicy.LOCAL_PERSISTENCE
            ).sanitizedText
        }

        return result.copy(
            sanitizedTitle = clean(result.sanitizedTitle, 80).ifBlank { "Analysis item" },
            summary = clean(result.summary, 500),
            whyItMatters = clean(result.whyItMatters, 400),
            observedIndicators = result.observedIndicators.map { clean(it, 300) }.distinct(),
            inferredIndicators = result.inferredIndicators.map { clean(it, 300) }.distinct(),
            recommendedActions = result.recommendedActions.map { clean(it, 300) }.distinct(),
            verificationSteps = result.verificationSteps.map { clean(it, 300) }.distinct(),
            limitations = result.limitations.map { clean(it, 300) }.distinct(),
            extractedArtifacts = result.extractedArtifacts.map { clean(it, 260) }.distinct(),
            technicalDetails = clean(result.technicalDetails, 1200)
        )
    }

    suspend fun saveAnalysisResult(result: AnalysisResult): AnalysisSaveOutcome {
        val sanitized = sanitizeResultForPersistence(result)
        val (entity, omissionReason) = sanitized.toEntityFailClosed()
        analysisDao.insert(entity)
        return if (omissionReason == null) {
            AnalysisSaveOutcome.Saved
        } else {
            AnalysisSaveOutcome.SavedWithArtifactsOmitted(omissionReason)
        }
    }

    suspend fun getAnalysisById(id: String): AnalysisResult? {
        return analysisDao.getById(id)?.toDomainOrNull()
    }

    suspend fun updateSavedFlag(id: String, isSaved: Boolean) {
        analysisDao.setSaved(id, isSaved)
    }

    suspend fun deleteAnalysisById(id: String) {
        analysisDao.deleteById(id)
    }

    suspend fun deleteAnalysesByIds(ids: List<String>) {
        if (ids.isNotEmpty()) {
            analysisDao.deleteByIds(ids)
        }
    }

    suspend fun pruneExpiredRecords(retentionDays: Int) {
        if (retentionDays <= 0) return
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        analysisDao.deleteOlderThan(cutoff)
        cacheDao.purgeExpired(System.currentTimeMillis())
    }

    suspend fun clearAnalysisHistory() {
        analysisDao.clearAll()
    }

    suspend fun saveTrustedContact(contact: TrustedContact): ContactSaveOutcome {
        val cleanName = InputSanitizer.sanitizeInput(contact.name, 80)
        val cleanPhone = InputSanitizer.sanitizeInput(contact.phoneOrHandle, 64)
        val cleanRelation = InputSanitizer.sanitizeInput(contact.relationship, 40)

        if (cleanName.isBlank()) {
            return ContactSaveOutcome.Failed("Contact name is required.")
        }

        val encName = when (val res = cryptoEngine.encrypt(cleanName)) {
            is CryptoEncryptResult.Success -> res.cipherText
            is CryptoEncryptResult.Failure -> return ContactSaveOutcome.Failed(res.reason)
        }
        val encPhone = when (val res = cryptoEngine.encrypt(cleanPhone)) {
            is CryptoEncryptResult.Success -> res.cipherText
            is CryptoEncryptResult.Failure -> return ContactSaveOutcome.Failed(res.reason)
        }

        contactDao.upsert(
            TrustedContactEntity(
                id = contact.id,
                encryptedName = encName,
                encryptedPhoneOrHandle = encPhone,
                relationship = cleanRelation,
                addedAt = if (contact.addedAt == 0L) System.currentTimeMillis() else contact.addedAt
            )
        )
        return ContactSaveOutcome.Saved
    }

    /**
     * Upgrades legacy `jvm:v1:` contacts to AES-256-GCM when hardware Keystore encryption succeeds.
     */
    suspend fun migrateLegacyTrustedContacts(): LegacyMigrationOutcome {
        val existing = contactDao.observeAll().first()
        var migrated = 0
        var failed = 0
        for (entity in existing) {
            val nameDec = cryptoEngine.decrypt(entity.encryptedName)
            val phoneDec = cryptoEngine.decrypt(entity.encryptedPhoneOrHandle)
            val hasLegacy = nameDec is CryptoDecryptResult.LegacyUnencrypted ||
                phoneDec is CryptoDecryptResult.LegacyUnencrypted
            if (!hasLegacy) continue

            val plainName = when (nameDec) {
                is CryptoDecryptResult.LegacyUnencrypted -> nameDec.plainText
                is CryptoDecryptResult.Success -> nameDec.plainText
                else -> {
                    failed++
                    continue
                }
            }
            val plainPhone = when (phoneDec) {
                is CryptoDecryptResult.LegacyUnencrypted -> phoneDec.plainText
                is CryptoDecryptResult.Success -> phoneDec.plainText
                else -> {
                    failed++
                    continue
                }
            }

            val reEncName = cryptoEngine.encrypt(plainName)
            val reEncPhone = cryptoEngine.encrypt(plainPhone)
            if (reEncName is CryptoEncryptResult.Success && reEncPhone is CryptoEncryptResult.Success) {
                contactDao.upsert(
                    entity.copy(
                        encryptedName = reEncName.cipherText,
                        encryptedPhoneOrHandle = reEncPhone.cipherText
                    )
                )
                migrated++
            } else {
                failed++
            }
        }
        return LegacyMigrationOutcome(migratedCount = migrated, failedCount = failed)
    }

    suspend fun deleteTrustedContact(id: Long) {
        contactDao.deleteById(id)
    }

    suspend fun setChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        checklistDao.upsert(
            SafetyChecklistStateEntity(
                checklistId = checklistId,
                itemId = itemId,
                isChecked = checked,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordConsent(consentType: String, granted: Boolean, policyVersion: String = "1.0") {
        consentDao.insert(
            ConsentRecordEntity(
                consentType = consentType,
                granted = granted,
                timestamp = System.currentTimeMillis(),
                policyVersion = policyVersion
            )
        )
    }

    suspend fun deleteAllLocalData(context: Context? = null) {
        analysisDao.clearAll()
        contactDao.clearAll()
        checklistDao.clearAll()
        consentDao.clearAll()
        cacheDao.clearAll()
        context?.let { purgeTemporaryFiles(it) }
    }

    fun purgeTemporaryFiles(context: Context) {
        val cacheDirs = listOf("apk_inspect", "ocr_tmp", "share_tmp")
        cacheDirs.forEach { dirName ->
            val dir = File(context.cacheDir, dirName)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    private fun TrustedContactEntity.toDomain(): TrustedContact {
        val nameDec = cryptoEngine.decrypt(encryptedName)
        val phoneDec = cryptoEngine.decrypt(encryptedPhoneOrHandle)

        val isLegacy = nameDec is CryptoDecryptResult.LegacyUnencrypted ||
            phoneDec is CryptoDecryptResult.LegacyUnencrypted

        val errorMsg = when {
            nameDec is CryptoDecryptResult.KeyUnavailable -> nameDec.reason
            phoneDec is CryptoDecryptResult.KeyUnavailable -> phoneDec.reason
            nameDec is CryptoDecryptResult.Corrupted -> nameDec.reason
            phoneDec is CryptoDecryptResult.Corrupted -> phoneDec.reason
            else -> null
        }

        val resolvedName = when (nameDec) {
            is CryptoDecryptResult.Success -> nameDec.plainText.ifBlank { "Trusted contact" }
            is CryptoDecryptResult.LegacyUnencrypted -> nameDec.plainText.ifBlank { "Trusted contact" }
            else -> "Protected contact (re-entry needed)"
        }

        val resolvedPhone = when (phoneDec) {
            is CryptoDecryptResult.Success -> phoneDec.plainText
            is CryptoDecryptResult.LegacyUnencrypted -> phoneDec.plainText
            else -> ""
        }

        return TrustedContact(
            id = id,
            name = resolvedName,
            phoneOrHandle = resolvedPhone,
            relationship = relationship,
            addedAt = addedAt,
            isLegacyUnencrypted = isLegacy,
            decryptionError = errorMsg
        )
    }

    private fun protectAtRest(plainText: String): CryptoEncryptResult {
        if (plainText.isBlank()) return CryptoEncryptResult.Success("")
        return cryptoEngine.encrypt(plainText)
    }

    private fun unprotectFromRest(stored: String): String {
        if (stored.isBlank()) return ""
        if (!stored.startsWith("enc:v1:") && !stored.startsWith("jvm:v1:")) {
            // Only unencrypted legacy rows that predate enc:v1: may still have JSON array brackets;
            // newly saved rows never store unencrypted non-empty secrets.
            return ""
        }
        return when (val dec = cryptoEngine.decrypt(stored)) {
            is CryptoDecryptResult.Success -> dec.plainText
            is CryptoDecryptResult.LegacyUnencrypted -> dec.plainText
            is CryptoDecryptResult.KeyUnavailable -> ""
            is CryptoDecryptResult.Corrupted -> ""
        }
    }

    private fun AnalysisResult.toEntityFailClosed(): Pair<AnalysisRecordEntity, String?> {
        val rawArtifactsJson = if (extractedArtifacts.isEmpty()) "" else json.encodeToString(extractedArtifacts)
        val rawTechDetails = technicalDetails

        val encArtifactsRes = protectAtRest(rawArtifactsJson)
        val encTechRes = protectAtRest(rawTechDetails)

        var omissionReason: String? = null
        val storedArtifacts = when (encArtifactsRes) {
            is CryptoEncryptResult.Success -> encArtifactsRes.cipherText
            is CryptoEncryptResult.Failure -> {
                omissionReason = encArtifactsRes.reason
                ""
            }
        }
        val storedTech = when (encTechRes) {
            is CryptoEncryptResult.Success -> encTechRes.cipherText
            is CryptoEncryptResult.Failure -> {
                if (omissionReason == null) omissionReason = encTechRes.reason
                ""
            }
        }

        val updatedLimitations = if (omissionReason != null) {
            (limitations + "Hardware encryption unavailable ($omissionReason); protected technical details and extracted artifacts were omitted from storage.").distinct()
        } else {
            limitations
        }

        val entity = AnalysisRecordEntity(
            analysisId = analysisId,
            contentType = contentType.name,
            sanitizedTitle = sanitizedTitle,
            assessment = assessment.name,
            threatCategoriesJson = json.encodeToString(threatCategories),
            summary = summary,
            whyItMatters = whyItMatters,
            observedIndicatorsJson = json.encodeToString(observedIndicators),
            inferredIndicatorsJson = json.encodeToString(inferredIndicators),
            recommendedActionsJson = json.encodeToString(recommendedActions),
            verificationStepsJson = json.encodeToString(verificationSteps),
            limitationsJson = json.encodeToString(updatedLimitations),
            evidenceSourcesJson = json.encodeToString(evidenceSources),
            extractedArtifactsJson = storedArtifacts,
            technicalDetails = storedTech,
            processingMode = processingMode.name,
            analysisTimestamp = analysisTimestamp,
            isSaved = isSaved,
            syncStatus = syncStatus.name,
            updatedAt = updatedAt
        )
        return entity to omissionReason
    }

    private fun AnalysisRecordEntity.toDomainOrNull(): AnalysisResult? {
        return try {
            val decArtifactsJson = unprotectFromRest(extractedArtifactsJson)
            val parsedArtifacts: List<String> = if (decArtifactsJson.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString(decArtifactsJson)
            }
            val decTechDetails = unprotectFromRest(technicalDetails)

            AnalysisResult(
                analysisId = analysisId,
                contentType = AnalysisType.valueOf(contentType),
                sanitizedTitle = sanitizedTitle,
                assessment = AssessmentLevel.valueOf(assessment),
                threatCategories = json.decodeFromString(threatCategoriesJson),
                summary = summary,
                whyItMatters = whyItMatters,
                observedIndicators = json.decodeFromString(observedIndicatorsJson),
                inferredIndicators = json.decodeFromString(inferredIndicatorsJson),
                recommendedActions = json.decodeFromString(recommendedActionsJson),
                verificationSteps = json.decodeFromString(verificationStepsJson),
                limitations = json.decodeFromString(limitationsJson),
                evidenceSources = json.decodeFromString(evidenceSourcesJson),
                extractedArtifacts = parsedArtifacts,
                technicalDetails = decTechDetails,
                processingMode = ProcessingMode.valueOf(processingMode),
                analysisTimestamp = analysisTimestamp,
                isSaved = isSaved,
                syncStatus = SyncStatus.entries.firstOrNull { it.name == syncStatus } ?: SyncStatus.LOCAL_ONLY,
                updatedAt = if (updatedAt == 0L) analysisTimestamp else updatedAt
            )
        } catch (_: Exception) {
            null
        }
    }
}
