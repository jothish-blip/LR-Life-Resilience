package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.util.UUID

object QrAnalyzer {

    fun analyzePayload(rawPayload: String, isOffline: Boolean): AnalysisResult {
        val cleaned = InputSanitizer.sanitizeInput(rawPayload, 4096)
        val redactedPayload = SensitiveDataRedactor.redactForPolicy(
            input = cleaned,
            policy = SanitizationPolicy.LOCAL_PERSISTENCE
        ).sanitizedText
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (cleaned.isBlank()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.QR_CODE,
                sanitizedTitle = "Unreadable QR code",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "No QR payload could be decoded from this input.",
                whyItMatters = "Blurry, cropped, or damaged QR codes cannot be safely verified.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Try scanning again in good lighting or select a clearer image."),
                verificationSteps = listOf("Confirm what the QR code is supposed to open before scanning."),
                limitations = listOf("Empty or unreadable QR payload."),
                evidenceSources = listOf("LR on-device QR decoder"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val lower = cleaned.lowercase()
        return when {
            lower.startsWith("upi://") -> {
                val paymentResult = PaymentAnalyzer.analyze(cleaned, "Decoded from QR code", isOffline)
                paymentResult.copy(
                    contentType = AnalysisType.QR_CODE,
                    observedIndicators = listOf("QR payload type: UPI payment request (sending money ONLY, never receiving).") + paymentResult.observedIndicators,
                    extractedArtifacts = (listOf("Decoded payload: $redactedPayload") + paymentResult.extractedArtifacts).distinct()
                )
            }
            lower.startsWith("http://") || lower.startsWith("https://") -> {
                val urlResult = UrlAnalyzer.analyze(cleaned, isOffline)
                urlResult.copy(
                    contentType = AnalysisType.QR_CODE,
                    observedIndicators = listOf("QR payload type: Website link.") + urlResult.observedIndicators,
                    recommendedActions = listOf("LR decoded this link safely without opening it.") + urlResult.recommendedActions,
                    extractedArtifacts = (listOf("Decoded URL: $redactedPayload") + urlResult.extractedArtifacts).distinct()
                )
            }
            lower.startsWith("wifi:") -> {
                val rawSsid = Regex("(?i)S:([^;]+)").find(cleaned)?.groupValues?.getOrNull(1) ?: "Unknown"
                val rawAuth = Regex("(?i)T:([^;]+)").find(cleaned)?.groupValues?.getOrNull(1) ?: "Unknown"
                val ssid = InputSanitizer.sanitizeInput(rawSsid, 64).ifBlank { "Unknown" }
                val auth = InputSanitizer.sanitizeInput(rawAuth, 32).ifBlank { "Unknown" }
                AnalysisResult(
                    analysisId = id,
                    contentType = AnalysisType.QR_CODE,
                    sanitizedTitle = "Wi-Fi QR: $ssid",
                    assessment = AssessmentLevel.POTENTIAL_RISK,
                    threatCategories = listOf("Wi-Fi network configuration"),
                    summary = "This QR code configures a Wi-Fi connection (Network: $ssid, Security: $auth).",
                    whyItMatters = "Joining unknown public or rogue Wi-Fi networks can expose unencrypted traffic or intercept local requests.",
                    observedIndicators = listOf(
                        "QR payload type: Wi-Fi network setup.",
                        "Network name (SSID): $ssid",
                        "Security type: $auth"
                    ),
                    inferredIndicators = if (auth.equals("nopass", ignoreCase = true)) {
                        listOf("Network has no password encryption.")
                    } else emptyList(),
                    recommendedActions = listOf(
                        "LR did NOT connect your phone to this Wi-Fi network.",
                        "Connect only if you physically verified this network belongs to a trusted venue."
                    ),
                    verificationSteps = listOf("Confirm the exact Wi-Fi name with the venue staff."),
                    limitations = listOf("LR inspects QR text locally without connecting to wireless networks."),
                    evidenceSources = listOf("LR local QR payload parser"),
                    extractedArtifacts = listOf("SSID: $ssid", "Auth: $auth"),
                    processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                    analysisTimestamp = now
                )
            }
            lower.startsWith("begin:vcard") -> {
                AnalysisResult(
                    analysisId = id,
                    contentType = AnalysisType.QR_CODE,
                    sanitizedTitle = "Contact card QR (vCard)",
                    assessment = AssessmentLevel.NO_OBVIOUS_RISK,
                    threatCategories = emptyList(),
                    summary = "This QR code contains a digital contact card (vCard).",
                    whyItMatters = "Contact cards are normally harmless, though you should still verify unknown phone numbers.",
                    observedIndicators = listOf("QR payload type: Contact information (vCard)."),
                    inferredIndicators = emptyList(),
                    recommendedActions = listOf("Review the name and phone number before saving it to your contacts."),
                    verificationSteps = listOf("Confirm the contact details directly with the person."),
                    limitations = listOf("LR does not automatically add contacts."),
                    evidenceSources = listOf("LR local QR payload parser"),
                    extractedArtifacts = listOf(redactedPayload.take(200)),
                    processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                    analysisTimestamp = now
                )
            }
            lower.startsWith("tel:") || lower.startsWith("smsto:") || lower.contains("://") -> {
                val scheme = cleaned.substringBefore("://", cleaned.substringBefore(":")).take(32)
                AnalysisResult(
                    analysisId = id,
                    contentType = AnalysisType.QR_CODE,
                    sanitizedTitle = "App action / deep link QR ($scheme)",
                    assessment = AssessmentLevel.POTENTIAL_RISK,
                    threatCategories = listOf("Application deep link / action URI"),
                    summary = "This QR code triggers an external action or app deep link ($scheme).",
                    whyItMatters = "App deep links and tel/SMS URIs can launch unexpected actions or pre-fill messages if opened blindly.",
                    observedIndicators = listOf("QR payload type: Action / deep link ($scheme)."),
                    inferredIndicators = emptyList(),
                    recommendedActions = listOf(
                        "LR did NOT launch any app or call.",
                        "Inspect the decoded payload carefully before acting."
                    ),
                    verificationSteps = listOf("Confirm the target app and action are expected."),
                    limitations = listOf("Third-party app deep-link destinations cannot be verified offline."),
                    evidenceSources = listOf("LR local QR payload parser"),
                    extractedArtifacts = listOf("Payload: $redactedPayload"),
                    processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                    analysisTimestamp = now
                )
            }
            else -> {
                val msgEval = MessageAnalyzer.analyze(cleaned, isOffline)
                msgEval.copy(
                    contentType = AnalysisType.QR_CODE,
                    observedIndicators = listOf("QR payload type: Plain text.") + msgEval.observedIndicators,
                    extractedArtifacts = listOf("Decoded text: ${redactedPayload.take(240)}")
                )
            }
        }
    }
}
