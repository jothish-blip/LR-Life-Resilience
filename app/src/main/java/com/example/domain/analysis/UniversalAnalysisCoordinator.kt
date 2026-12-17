package com.example.domain.analysis

import android.content.Context
import com.example.core.common.ConnectivityHelper
import com.example.core.localization.AppLanguage
import com.example.core.security.SensitiveDataRedactor
import com.example.data.local.UserPreferences
import com.example.data.repository.LrRepository
import com.example.domain.model.AnalysisInputRequest
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode

data class CoordinatedAnalysisOutcome(
    val result: AnalysisResult,
    val aiErrorBanner: String? = null,
    val redactedFieldsNotice: List<String> = emptyList()
)

class UniversalAnalysisCoordinator(
    private val context: Context,
    private val repository: LrRepository,
    private val geminiEngine: GeminiSafetyEngine
) {

    suspend fun runAnalysis(
        request: AnalysisInputRequest,
        prefs: UserPreferences
    ): CoordinatedAnalysisOutcome {
        val isOffline = !ConnectivityHelper.isOnline(context)
        val detectedType = request.contentType ?: ContentTypeDetector.detect(request.primaryInput)

        val baseResult: AnalysisResult = when (detectedType) {
            AnalysisType.URL -> UrlAnalyzer.analyze(
                rawUrl = request.primaryInput,
                isOffline = isOffline,
                externalReputationConfigured = false
            )
            AnalysisType.CALL_NUMBER -> CallAnalyzer.analyze(
                phoneNumberInput = request.primaryInput,
                callContextOrTranscript = request.secondaryInput,
                isOffline = isOffline
            )
            AnalysisType.APPLICATION_APK -> {
                val meta = request.packageNameOrApkInfo
                if (meta != null) {
                    ApkAnalyzer.analyzeMetadata(meta, isOffline)
                } else {
                    val pkg = request.primaryInput.trim()
                    val inspected = if (pkg.contains(".")) {
                        ApkAnalyzer.inspectInstalledPackage(context, pkg)
                    } else null
                    if (inspected != null) {
                        ApkAnalyzer.analyzeMetadata(inspected, isOffline)
                    } else {
                        AnalysisResult(
                            analysisId = java.util.UUID.randomUUID().toString(),
                            contentType = AnalysisType.APPLICATION_APK,
                            sanitizedTitle = pkg.ifBlank { "App inspection" },
                            assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                            threatCategories = emptyList(),
                            summary = "Select an APK file or visible installed app to inspect its permissions and metadata.",
                            whyItMatters = "Package inspection checks requested permissions like SMS, Accessibility, and Overlay.",
                            observedIndicators = emptyList(),
                            inferredIndicators = emptyList(),
                            recommendedActions = listOf("Use 'Select APK file' or choose an installed app from the list."),
                            verificationSteps = listOf("Verify app publisher details on Google Play Store."),
                            limitations = listOf("Package '$pkg' was not visible or no APK file was selected."),
                            evidenceSources = listOf("LR APK inspector"),
                            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                            analysisTimestamp = System.currentTimeMillis()
                        )
                    }
                }
            }
            AnalysisType.QR_CODE -> QrAnalyzer.analyzePayload(
                rawPayload = request.primaryInput,
                isOffline = isOffline
            )
            AnalysisType.PAYMENT_UPI -> PaymentAnalyzer.analyze(
                rawInput = request.primaryInput,
                contextDescription = request.secondaryInput,
                isOffline = isOffline
            )
            AnalysisType.EMAIL -> EmailAnalyzer.analyze(
                sender = request.primaryInput,
                subject = request.secondaryInput,
                body = request.extractedOcrText.ifBlank { request.primaryInput },
                headers = request.headersInput,
                isOffline = isOffline
            )
            AnalysisType.SCREENSHOT -> {
                val text = request.extractedOcrText.ifBlank { request.primaryInput }
                val msg = MessageAnalyzer.analyze(text, isOffline)
                msg.copy(
                    contentType = AnalysisType.SCREENSHOT,
                    evidenceSources = listOf("On-device ML Kit OCR + LR local heuristic engine")
                )
            }
            AnalysisType.IDENTITY_LOGIN -> IdentityAnalyzer.analyzeLoginNotification(
                rawAlert = request.primaryInput,
                isOffline = isOffline
            )
            AnalysisType.MESSAGE -> MessageAnalyzer.analyze(
                rawMessage = request.primaryInput,
                isOffline = isOffline
            )
        }

        // Redact sensitive identifiers before any external AI call or storage
        val rawCombined = listOf(
            request.primaryInput,
            request.secondaryInput,
            request.extractedOcrText
        ).filter { it.isNotBlank() }.joinToString("\n")
        val redaction = SensitiveDataRedactor.redact(
            input = rawCombined,
            maskContactIdentifiers = prefs.redactSensitiveInfo || request.redactSensitiveData
        )

        val canUseAi = !prefs.localOnlyProcessing &&
            prefs.aiAssistedAnalysis &&
            prefs.externalAiConsentGranted &&
            !isOffline &&
            detectedType != AnalysisType.APPLICATION_APK &&
            baseResult.assessment != AssessmentLevel.INSUFFICIENT_INFORMATION &&
            redaction.sanitizedText.isNotBlank()

        var aiBanner: String? = null
        val finalResult = if (canUseAi) {
            when (
                val outcome = geminiEngine.enrichAnalysis(
                    baseResult = baseResult,
                    sanitizedInputForAi = redaction.sanitizedText,
                    language = AppLanguage.fromCode(request.languageCode)
                )
            ) {
                is AiEnrichmentOutcome.Enriched -> outcome.result
                is AiEnrichmentOutcome.Fallback -> {
                    aiBanner = outcome.errorReason
                    outcome.result
                }
            }
        } else {
            baseResult
        }

        // Save privacy-preserving summary record only if analysis history is enabled
        if (prefs.saveAnalysisHistory) {
            repository.saveAnalysisResult(finalResult)
        }

        return CoordinatedAnalysisOutcome(
            result = finalResult,
            aiErrorBanner = aiBanner,
            redactedFieldsNotice = redaction.detectedTypes
        )
    }
}
