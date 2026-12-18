package com.example.domain.analysis

import android.content.Context
import com.example.core.common.ConnectivityHelper
import com.example.core.localization.AppLanguage
import com.example.core.security.AppCheckHelper
import com.example.core.security.SanitizationPolicy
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
    val redactedFieldsNotice: List<String> = emptyList(),
    val containedMandatorySecret: Boolean = false
)

class UniversalAnalysisCoordinator(
    private val context: Context,
    private val repository: LrRepository? = null,
    private val geminiEngine: GeminiSafetyEngine,
    private val isAppCheckReady: suspend () -> Boolean = { AppCheckHelper.ensureValidAppCheckToken().isSuccess },
    private val isNetworkOnline: () -> Boolean = { ConnectivityHelper.isOnline(context) },
    private val canDispatchExternalAi: () -> Boolean = { true },
    private val onSaveResult: (suspend (AnalysisResult) -> Unit)? = null
) {

    suspend fun runAnalysis(
        request: AnalysisInputRequest,
        prefs: UserPreferences
    ): CoordinatedAnalysisOutcome {
        val isOffline = !isNetworkOnline()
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
            AnalysisType.EMAIL -> {
                val bodyText = if (request.contentType == AnalysisType.EMAIL) {
                    request.extractedOcrText
                } else {
                    request.extractedOcrText.ifBlank { request.primaryInput }
                }
                EmailAnalyzer.analyze(
                    sender = if (request.contentType == AnalysisType.EMAIL) request.primaryInput else "",
                    subject = request.secondaryInput,
                    body = bodyText,
                    headers = request.headersInput,
                    isOffline = isOffline
                )
            }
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

        val rawCombined = listOf(
            request.primaryInput,
            request.secondaryInput,
            request.extractedOcrText,
            request.headersInput
        ).filter { it.isNotBlank() }.joinToString("\n")

        // Mandatory policy-based redaction before external AI or diagnostics.
        val aiRedaction = SensitiveDataRedactor.redactForPolicy(
            input = rawCombined,
            policy = SanitizationPolicy.EXTERNAL_AI,
            maskContactIdentifiers = true
        )

        val persistenceRedaction = SensitiveDataRedactor.redactForPolicy(
            input = rawCombined,
            policy = SanitizationPolicy.LOCAL_PERSISTENCE,
            maskContactIdentifiers = true
        )

        val aiRequested = !prefs.localOnlyProcessing &&
            !request.localOnlyMode &&
            !request.forceLocalOnly &&
            prefs.aiAssistedAnalysis &&
            prefs.externalAiConsentGranted &&
            !isOffline &&
            detectedType != AnalysisType.APPLICATION_APK &&
            baseResult.assessment != AssessmentLevel.INSUFFICIENT_INFORMATION

        var aiBanner: String? = null
        val finalResult = if (aiRequested) {
            when {
                !canDispatchExternalAi() -> {
                    aiBanner = "AI consent was revoked or account session changed; showing local deterministic checks."
                    baseResult.copy(
                        limitations = (baseResult.limitations +
                            "Cloud AI skipped because external AI consent or active session verification changed.").distinct()
                    )
                }
                !isAppCheckReady() -> {
                    aiBanner = "Cloud AI attestation is unavailable in this build; showing local deterministic checks."
                    baseResult.copy(
                        limitations = (baseResult.limitations +
                            "Cloud AI skipped because Firebase App Check attestation was not ready.").distinct()
                    )
                }
                aiRedaction.sanitizedText.isBlank() ||
                    SensitiveDataRedactor.containsOnlyRedactedPlaceholders(aiRedaction.sanitizedText) -> {
                    aiBanner = "Submission contained only sensitive secrets or personal identifiers; analyzed strictly on device."
                    baseResult.copy(
                        limitations = (baseResult.limitations +
                            "External AI submission blocked because only sensitive credentials or personal identifiers were present.").distinct()
                    )
                }
                else -> {
                    when (
                        val outcome = geminiEngine.enrichAnalysis(
                            baseResult = baseResult,
                            sanitizedInputForAi = aiRedaction.sanitizedText,
                            language = AppLanguage.fromCode(request.languageCode)
                        )
                    ) {
                        is AiEnrichmentOutcome.Enriched -> outcome.result
                        is AiEnrichmentOutcome.Fallback -> {
                            aiBanner = outcome.errorReason
                            outcome.result
                        }
                    }
                }
            }
        } else {
            baseResult
        }

        val persistedResult = sanitizeResultForCloudOrPersistence(finalResult)
        if (prefs.saveAnalysisHistory) {
            if (onSaveResult != null) {
                onSaveResult.invoke(persistedResult)
            } else {
                repository?.saveAnalysisResult(persistedResult)
            }
        }

        return CoordinatedAnalysisOutcome(
            result = persistedResult,
            aiErrorBanner = aiBanner,
            redactedFieldsNotice = persistenceRedaction.detectedTypes,
            containedMandatorySecret = aiRedaction.containedMandatorySecret
        )
    }

    private fun sanitizeResultForCloudOrPersistence(result: AnalysisResult): AnalysisResult {
        if (repository != null) return repository.sanitizeResultForPersistence(result)
        fun clean(text: String, maxLen: Int = 800): String {
            val normalized = com.example.core.security.InputSanitizer.sanitizeInput(text, maxLen)
            return SensitiveDataRedactor.redactForPolicy(
                normalized,
                SanitizationPolicy.FUTURE_CLOUD_SYNC,
                maskContactIdentifiers = true
            ).sanitizedText
        }
        return result.copy(
            sanitizedTitle = clean(result.sanitizedTitle, 120).ifBlank { "Analysis item" },
            summary = clean(result.summary, 800),
            whyItMatters = clean(result.whyItMatters, 600),
            observedIndicators = result.observedIndicators.map { clean(it, 240) }.distinct(),
            inferredIndicators = result.inferredIndicators.map { clean(it, 240) }.distinct(),
            recommendedActions = result.recommendedActions.map { clean(it, 240) }.distinct(),
            verificationSteps = result.verificationSteps.map { clean(it, 240) }.distinct(),
            limitations = result.limitations.map { clean(it, 240) }.distinct(),
            extractedArtifacts = result.extractedArtifacts.map { clean(it, 240) }.distinct(),
            technicalDetails = clean(result.technicalDetails, 1600)
        )
    }
}
