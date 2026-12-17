package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "analysis_records")
data class AnalysisRecordEntity(
    @PrimaryKey val analysisId: String,
    val contentType: String,
    val sanitizedTitle: String,
    val assessment: String,
    val threatCategoriesJson: String,
    val summary: String,
    val whyItMatters: String,
    val observedIndicatorsJson: String,
    val inferredIndicatorsJson: String,
    val recommendedActionsJson: String,
    val verificationStepsJson: String,
    val limitationsJson: String,
    val evidenceSourcesJson: String,
    val extractedArtifactsJson: String,
    val technicalDetails: String,
    val processingMode: String,
    val analysisTimestamp: Long,
    val isSaved: Boolean,
    val syncStatus: String = "LOCAL_ONLY",
    val updatedAt: Long = analysisTimestamp
)

@Entity(tableName = "trusted_contacts")
data class TrustedContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val encryptedName: String,
    val encryptedPhoneOrHandle: String,
    val relationship: String,
    val addedAt: Long
)

@Entity(tableName = "safety_checklists", primaryKeys = ["checklistId", "itemId"])
data class SafetyChecklistStateEntity(
    val checklistId: String,
    val itemId: String,
    val isChecked: Boolean,
    val updatedAt: Long
)

@Entity(tableName = "consent_records")
data class ConsentRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val consentType: String,
    val granted: Boolean,
    val timestamp: Long,
    val policyVersion: String
)

@Entity(tableName = "threat_intelligence_cache")
data class ThreatIntelligenceCacheEntity(
    @PrimaryKey val indicatorHash: String,
    val indicatorType: String,
    val statusLabel: String,
    val sourceName: String,
    val cachedAt: Long,
    val expiresAt: Long
)
