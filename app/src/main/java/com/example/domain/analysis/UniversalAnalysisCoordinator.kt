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
import com.example.domain.model.AnalysisStageTimings
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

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
    private val urlContentInspector: UrlContentInspector? = null,
    private val isAppCheckReady: suspend () -> Boolean = { AppCheckHelper.ensureValidAppCheckToken().isSuccess },
    private val isNetworkOnline: () -> Boolean = { ConnectivityHelper.isOnline(context) },
    private val canDispatchExternalAi: () -> Boolean = { true },
    private val onSaveResult: (suspend (AnalysisResult) -> Unit)? = null
) {

    suspend fun runAnalysis(
        request: AnalysisInputRequest,
        prefs: UserPreferences,
        sessionUid: String = "",
        sessionGeneration: Long = 0L,
        onPreliminaryResult: ((AnalysisResult) -> Unit)? = null
    ): CoordinatedAnalysisOutcome {
        val totalStart = System.currentTimeMillis()
        val isOffline = !isNetworkOnline()
        val detectedType = request.contentType ?: ContentTypeDetector.detect(request.primaryInput)

        val validationDone = System.currentTimeMillis()
        val validationMs = (validationDone - totalStart).coerceAtLeast(0L)

        // Stage 1: Fast deterministic local analysis (< 1s)
        val detStart = System.currentTimeMillis()
        var baseResult: AnalysisResult = withContext(Dispatchers.Default) {
            runDeterministicAnalysis(request, detectedType, isOffline)
        }
        val detMs = (System.currentTimeMillis() - detStart).coerceAtLeast(0L)

        // Detect exposed API keys / credentials in OCR or pasted text and mask strictly before AI / persistence
        val rawCombined = listOf(
            request.primaryInput,
            request.secondaryInput,
            request.extractedOcrText,
            request.headersInput
        ).filter { it.isNotBlank() }.joinToString("\n")

        val (aiRedaction, persistenceRedaction) = withContext(Dispatchers.Default) {
            val aiR = SensitiveDataRedactor.redactForPolicy(
                input = rawCombined,
                policy = SanitizationPolicy.EXTERNAL_AI,
                maskContactIdentifiers = true
            )
            val perR = SensitiveDataRedactor.redactForPolicy(
                input = rawCombined,
                policy = SanitizationPolicy.LOCAL_PERSISTENCE,
                maskContactIdentifiers = true
            )
            aiR to perR
        }

        if (detectedType == AnalysisType.SCREENSHOT && persistenceRedaction.containedMandatorySecret) {
            val secretLabels = persistenceRedaction.detectedTypes.joinToString(", ")
            baseResult = baseResult.copy(
                assessment = if (baseResult.assessment == AssessmentLevel.NO_OBVIOUS_RISK) {
                    AssessmentLevel.POTENTIAL_RISK
                } else {
                    baseResult.assessment
                },
                threatCategories = (baseResult.threatCategories + "Exposed secret or sensitive credential in image").distinct(),
                observedIndicators = (listOf(
                    "Detected exposed credential/secret pattern(s) in screenshot text ($secretLabels); masked automatically and never echoed or sent to external AI."
                ) + baseResult.observedIndicators).distinct(),
                recommendedActions = (listOf(
                    "Rotate or revoke any exposed API key, token, or password shown in this screenshot before sharing it anywhere."
                ) + baseResult.recommendedActions).distinct()
            )
        }

        // Populate honest unverified assumptions bucket
        baseResult = baseResult.copy(
            unverifiedAssumptions = buildUnverifiedAssumptions(baseResult, isOffline),
            completionStatus = if (!prefs.localOnlyProcessing && !request.localOnlyMode &&
                !request.forceLocalOnly && prefs.aiAssistedAnalysis && prefs.externalAiConsentGranted && !isOffline
            ) "LOCAL_PRELIMINARY" else "COMPLETE"
        )

        // Emit immediate preliminary local assessment so the UI stays responsive even before remote steps finish
        onPreliminaryResult?.invoke(baseResult)

        // Stage 2: Parallel optional bounded remote URL check + Contextual AI enrichment (when permitted)
        var urlInspectionMs = 0L
        var aiMs = 0L
        var aiBanner: String? = null

        val shouldInspectLiveUrl = UrlContentInspector.LIVE_URL_INSPECTION_ENABLED &&
            detectedType == AnalysisType.URL &&
            urlContentInspector != null &&
            !isOffline &&
            !prefs.localOnlyProcessing &&
            !request.localOnlyMode &&
            !request.forceLocalOnly &&
            baseResult.assessment != AssessmentLevel.INSUFFICIENT_INFORMATION

        val aiRequested = !prefs.localOnlyProcessing &&
            !request.localOnlyMode &&
            !request.forceLocalOnly &&
            prefs.aiAssistedAnalysis &&
            prefs.externalAiConsentGranted &&
            !isOffline &&
            detectedType != AnalysisType.APPLICATION_APK &&
            baseResult.assessment != AssessmentLevel.INSUFFICIENT_INFORMATION

        var enrichedBase = baseResult
        if (shouldInspectLiveUrl && urlContentInspector != null) {
            val urlStart = System.currentTimeMillis()
            val urlInspection = urlContentInspector.inspect(request.primaryInput)
            urlInspectionMs = (System.currentTimeMillis() - urlStart).coerceAtLeast(0L)
            enrichedBase = mergeUrlInspection(enrichedBase, urlInspection)
        }

        val finalResult = if (aiRequested) {
            when {
                !canDispatchExternalAi() -> {
                    aiBanner = "AI consent was revoked or account session changed; showing local deterministic checks."
                    enrichedBase.copy(
                        completionStatus = "LOCAL_ONLY",
                        limitations = (enrichedBase.limitations +
                            "Contextual AI skipped because external AI consent or active session verification changed.").distinct()
                    )
                }
                !isAppCheckReady() -> {
                    aiBanner = "Cloud AI attestation is unavailable in this build; showing local deterministic checks."
                    enrichedBase.copy(
                        completionStatus = "LOCAL_ONLY",
                        limitations = (enrichedBase.limitations +
                            "Contextual AI skipped because app attestation was not ready.").distinct()
                    )
                }
                aiRedaction.sanitizedText.isBlank() ||
                    SensitiveDataRedactor.containsOnlyRedactedPlaceholders(aiRedaction.sanitizedText) -> {
                    aiBanner = "Submission contained only sensitive secrets or personal identifiers; analyzed strictly on device."
                    enrichedBase.copy(
                        completionStatus = "LOCAL_ONLY",
                        limitations = (enrichedBase.limitations +
                            "External AI submission blocked because only sensitive credentials or personal identifiers were present.").distinct()
                    )
                }
                else -> {
                    val aiStart = System.currentTimeMillis()
                    val aiOutcome = geminiEngine.enrichAnalysis(
                        baseResult = enrichedBase,
                        sanitizedInputForAi = aiRedaction.sanitizedText,
                        language = AppLanguage.fromCode(request.languageCode),
                        sessionUid = sessionUid,
                        sessionGeneration = sessionGeneration
                    )
                    aiMs = (System.currentTimeMillis() - aiStart).coerceAtLeast(0L)
                    when (aiOutcome) {
                        is AiEnrichmentOutcome.Enriched -> aiOutcome.result
                        is AiEnrichmentOutcome.Fallback -> {
                            aiBanner = aiOutcome.errorReason
                            aiOutcome.result
                        }
                    }
                }
            }
        } else {
            enrichedBase.copy(completionStatus = "COMPLETE")
        }

        val totalMs = (System.currentTimeMillis() - totalStart).coerceAtLeast(0L)
        val timings = AnalysisStageTimings(
            validationMs = validationMs,
            deterministicMs = detMs,
            urlInspectionMs = urlInspectionMs,
            ocrMs = 0L,
            aiMs = aiMs,
            totalMs = totalMs
        )
        AnalysisLatencyRecorder.record(timings)

        val resultWithMetrics = finalResult.copy(
            stageTimings = timings,
            technicalDetails = buildString {
                if (finalResult.technicalDetails.isNotBlank()) {
                    appendLine(finalResult.technicalDetails.trim())
                }
                append("Timings(ms): local=$detMs, url=$urlInspectionMs, ai=$aiMs, total=$totalMs")
            }
        )

        val persistedResult = sanitizeResultForCloudOrPersistence(resultWithMetrics)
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

    private fun runDeterministicAnalysis(
        request: AnalysisInputRequest,
        detectedType: AnalysisType,
        isOffline: Boolean
    ): AnalysisResult = when (detectedType) {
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

    private fun mergeUrlInspection(base: AnalysisResult, inspection: UrlInspectionResult): AnalysisResult {
        if (!inspection.inspected && inspection.observedCues.isEmpty()) {
            val note = inspection.limitationNote ?: return base
            return base.copy(limitations = (base.limitations + note).distinct())
        }
        val extraObserved = inspection.observedCues
        val hasCredentialOrApkCue = extraObserved.any {
            it.contains("password", ignoreCase = true) ||
                it.contains("sensitive banking/OTP", ignoreCase = true) ||
                it.contains(".apk", ignoreCase = true)
        }
        val updatedAssessment = if (hasCredentialOrApkCue && base.assessment == AssessmentLevel.NO_OBVIOUS_RISK) {
            AssessmentLevel.POTENTIAL_RISK
        } else {
            base.assessment
        }
        val updatedLimits = if (inspection.inspected) {
            (base.limitations.filterNot {
                it.contains("never automatically visits", ignoreCase = true)
            } + "Bounded HTTP metadata check read HTML cues passively without executing scripts or submitting forms.").distinct()
        } else {
            (base.limitations + listOfNotNull(inspection.limitationNote)).distinct()
        }
        return base.copy(
            assessment = updatedAssessment,
            observedIndicators = (base.observedIndicators + extraObserved).distinct(),
            evidenceSources = if (inspection.inspected) {
                (base.evidenceSources + "SSRF-safe HTTP metadata cue check (no JS/execution)").distinct()
            } else base.evidenceSources,
            limitations = updatedLimits
        )
    }

    private fun buildUnverifiedAssumptions(result: AnalysisResult, isOffline: Boolean): List<String> = buildList {
        when (result.contentType) {
            AnalysisType.EMAIL -> add("Sender authenticity and domain DNS records (SPF/DKIM/DMARC) are not cryptographically verified on-device.")
            AnalysisType.CALL_NUMBER -> add("Caller identity, SIM ownership, and live telecom spam ratings cannot be verified without external carrier data.")
            AnalysisType.URL -> add("Domain registration age, WHOIS owner, and live blocklist status are unverified unless checked externally.")
            AnalysisType.PAYMENT_UPI -> add("Registered bank beneficiary name inside your UPI app cannot be queried before you initiate a check there.")
            AnalysisType.MESSAGE -> add("Whether a sender genuinely belongs to an organization cannot be proven from message text alone.")
            AnalysisType.SCREENSHOT -> add("Visual elements, edited timestamps, or text cropped outside OCR selection cannot be evaluated.")
            AnalysisType.IDENTITY_LOGIN -> add("Third-party account login sessions and recent IP activity cannot be inspected outside that service.")
            AnalysisType.QR_CODE -> add("Dynamic destination content behind redirect URLs or merchant names can change outside QR encoding.")
            AnalysisType.APPLICATION_APK -> add("Static permission analysis cannot observe encrypted runtime behavior.")
        }
        if (isOffline) {
            add("Device is offline; cloud intelligence and live network checks could not run.")
        }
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
            aiAssistedInsights = result.aiAssistedInsights.map { clean(it, 240) }.distinct(),
            unverifiedAssumptions = result.unverifiedAssumptions.map { clean(it, 240) }.distinct(),
            recommendedActions = result.recommendedActions.map { clean(it, 240) }.distinct(),
            verificationSteps = result.verificationSteps.map { clean(it, 240) }.distinct(),
            limitations = result.limitations.map { clean(it, 240) }.distinct(),
            extractedArtifacts = result.extractedArtifacts.map { clean(it, 240) }.distinct(),
            technicalDetails = clean(result.technicalDetails, 1600)
        )
    }
}
