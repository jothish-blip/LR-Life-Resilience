package com.example.data.repository

import com.example.core.security.CryptoManager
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
import com.example.domain.model.TrustedContact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LrRepository(
    private val database: LrDatabase,
    private val cryptoManager: CryptoManager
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
            list.map { entity ->
                TrustedContact(
                    id = entity.id,
                    name = cryptoManager.decrypt(entity.encryptedName).ifBlank { "Trusted contact" },
                    phoneOrHandle = cryptoManager.decrypt(entity.encryptedPhoneOrHandle),
                    relationship = entity.relationship,
                    addedAt = entity.addedAt
                )
            }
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

    suspend fun saveAnalysisResult(result: AnalysisResult) {
        analysisDao.insert(result.toEntity())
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
    }

    suspend fun clearAnalysisHistory() {
        analysisDao.clearAll()
    }

    suspend fun saveTrustedContact(contact: TrustedContact) {
        val entity = TrustedContactEntity(
            id = contact.id,
            encryptedName = cryptoManager.encrypt(contact.name.trim()),
            encryptedPhoneOrHandle = cryptoManager.encrypt(contact.phoneOrHandle.trim()),
            relationship = contact.relationship.trim(),
            addedAt = if (contact.addedAt == 0L) System.currentTimeMillis() else contact.addedAt
        )
        contactDao.upsert(entity)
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

    suspend fun deleteAllLocalData() {
        analysisDao.clearAll()
        contactDao.clearAll()
        checklistDao.clearAll()
        consentDao.clearAll()
        cacheDao.clearAll()
    }

    private fun AnalysisResult.toEntity(): AnalysisRecordEntity {
        return AnalysisRecordEntity(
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
            limitationsJson = json.encodeToString(limitations),
            evidenceSourcesJson = json.encodeToString(evidenceSources),
            extractedArtifactsJson = json.encodeToString(extractedArtifacts),
            technicalDetails = technicalDetails,
            processingMode = processingMode.name,
            analysisTimestamp = analysisTimestamp,
            isSaved = isSaved
        )
    }

    private fun AnalysisRecordEntity.toDomainOrNull(): AnalysisResult? {
        return try {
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
                extractedArtifacts = json.decodeFromString(extractedArtifactsJson),
                technicalDetails = technicalDetails,
                processingMode = ProcessingMode.valueOf(processingMode),
                analysisTimestamp = analysisTimestamp,
                isSaved = isSaved
            )
        } catch (_: Exception) {
            null
        }
    }
}
