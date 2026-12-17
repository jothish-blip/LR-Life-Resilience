package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.util.UUID

object EmailAnalyzer {

    private val emailRegex = Regex("\\b[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b")
    private val freeMailDomains = setOf("gmail.com", "yahoo.com", "outlook.com", "hotmail.com", "proton.me", "rediffmail.com")

    fun analyze(
        sender: String,
        subject: String,
        body: String,
        headers: String,
        isOffline: Boolean
    ): AnalysisResult {
        val cleanSender = InputSanitizer.sanitizeInput(sender, 300)
        val cleanSubject = InputSanitizer.sanitizeInput(subject, 300)
        val cleanBody = InputSanitizer.sanitizeInput(body)
        val cleanHeaders = InputSanitizer.sanitizeInput(headers, 4000)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (cleanSender.isBlank() && cleanSubject.isBlank() && cleanBody.isBlank()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.EMAIL,
                sanitizedTitle = "Email analysis",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "Provide the sender address, subject, or email content to run an email safety check.",
                whyItMatters = "Attackers spoof display names and send fake invoices or password-reset links via email.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Paste the email sender, subject, and message text (plus headers if available)."),
                verificationSteps = listOf("Check the full email address after '@' rather than only the display name."),
                limitations = listOf("No email details provided."),
                evidenceSources = listOf("LR local email inspector"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val observed = mutableListOf<String>()
        val inferred = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var riskScore = 0

        val senderDomain = emailRegex.find(cleanSender)?.groupValues?.getOrNull(1)?.lowercase()
        if (senderDomain != null) {
            observed.add("Sender email domain: $senderDomain")
            val lowerSender = cleanSender.lowercase()
            if (freeMailDomains.contains(senderDomain) &&
                listOf("bank", "support", "hdfc", "sbi", "icici", "hr", "amazon", "google", "gov", "tax", "invoice").any {
                    lowerSender.contains(it) || cleanSubject.lowercase().contains(it)
                }
            ) {
                observed.add("Claims corporate, banking, HR, or official identity while sending from a free public email domain ($senderDomain).")
                categories.add("Sender impersonation")
                riskScore += 3
            }
        }

        // Check Reply-To mismatch in headers or sender text
        val headerLower = cleanHeaders.lowercase()
        if (cleanHeaders.isNotBlank()) {
            val replyToDomain = Regex("(?im)^reply-to:.*@([a-z0-9.-]+\\.[a-z]{2,})").find(cleanHeaders)?.groupValues?.getOrNull(1)?.lowercase()
            if (replyToDomain != null && senderDomain != null && replyToDomain != senderDomain) {
                observed.add("Reply-To domain ($replyToDomain) differs from sender domain ($senderDomain).")
                categories.add("Reply-To mismatch / BEC risk")
                riskScore += 3
            }

            // Parse SPF / DKIM / DMARC honestly without fabricating
            val spfMatch = Regex("(?i)spf=(pass|fail|softfail|neutral|none)").find(cleanHeaders)?.groupValues?.getOrNull(1)
            val dkimMatch = Regex("(?i)dkim=(pass|fail|none)").find(cleanHeaders)?.groupValues?.getOrNull(1)
            val dmarcMatch = Regex("(?i)dmarc=(pass|fail|bestguesspass|none)").find(cleanHeaders)?.groupValues?.getOrNull(1)
            if (spfMatch != null || dkimMatch != null || dmarcMatch != null) {
                observed.add("Parsed email header authentication — SPF: ${spfMatch ?: "not present"}, DKIM: ${dkimMatch ?: "not present"}, DMARC: ${dmarcMatch ?: "not present"}.")
                if (spfMatch == "fail" || spfMatch == "softfail" || dkimMatch == "fail" || dmarcMatch == "fail") {
                    categories.add("Failed email authentication")
                    riskScore += 3
                }
            } else {
                observed.add("Headers were provided, but no standard SPF/DKIM/DMARC Authentication-Results tokens were found.")
            }
        } else {
            observed.add("Email authentication headers (SPF, DKIM, DMARC) were not supplied, so sender authentication could not be verified.")
        }

        // Dangerous attachment references
        val combinedText = "$cleanSubject\n$cleanBody".lowercase()
        if (listOf(".html", ".htm", ".zip", ".rar", ".iso", ".exe", ".apk", ".js", ".vbs", "invoice.pdf.exe").any { combinedText.contains(it) }) {
            observed.add("References a potentially dangerous attachment type (.html, .zip, .apk, .exe, or script).")
            categories.add("Suspicious attachment risk")
            riskScore += 3
        }
        if (listOf("wire transfer", "change bank details", "updated bank account", "urgent payment", "gift card", "ceo").any { combinedText.contains(it) }) {
            observed.add("Contains urgent financial instruction or payment-detail change wording.")
            categories.add("Business email compromise / Fake invoice")
            riskScore += 3
        }

        // Reuse message rules on subject + body
        val msgEval = MessageAnalyzer.analyze("$cleanSubject\n$cleanBody", isOffline)
        observed.addAll(msgEval.observedIndicators.filterNot { it.contains("no known scam keywords", ignoreCase = true) })
        inferred.addAll(msgEval.inferredIndicators)
        categories.addAll(msgEval.threatCategories)
        if (msgEval.assessment == AssessmentLevel.HIGH_RISK) riskScore += 3
        else if (msgEval.assessment == AssessmentLevel.POTENTIAL_RISK) riskScore += 1

        val assessment = when {
            riskScore >= 4 -> AssessmentLevel.HIGH_RISK
            riskScore >= 2 -> AssessmentLevel.POTENTIAL_RISK
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.EMAIL,
            sanitizedTitle = SensitiveDataRedactor.makeSanitizedTitle(cleanSubject.ifBlank { cleanSender.ifBlank { cleanBody } }),
            assessment = assessment,
            threatCategories = categories.distinct(),
            summary = when (assessment) {
                AssessmentLevel.HIGH_RISK -> "High risk of phishing, impersonation, or fraudulent financial instructions. Do not click links or open attachments."
                AssessmentLevel.POTENTIAL_RISK -> "Potential warning signs found in sender details, headers, or content."
                else -> "No clear phishing indicators detected locally, though without full headers sender authenticity cannot be proven."
            },
            whyItMatters = "Email phishing and fake invoices imitate trusted companies or coworkers to steal logins or redirect payments.",
            observedIndicators = observed.distinct(),
            inferredIndicators = inferred.distinct(),
            recommendedActions = listOf(
                "Do not download or open unexpected attachments (.html, .zip, .apk) or click sign-in links.",
                "For any invoice or bank-account change request, call the person or company on an independently verified number."
            ),
            verificationSteps = listOf(
                "Inspect the exact email address after '@' — not just the display name.",
                "If possible, view full email headers to check SPF, DKIM, and DMARC."
            ),
            limitations = listOf(
                "LR never opens attachments or loads remote tracking images.",
                if (cleanHeaders.isBlank()) "SPF/DKIM/DMARC cannot be verified without raw email headers." else "Header checks reflect supplied header text only."
            ),
            evidenceSources = listOf("LR local email & header parser"),
            extractedArtifacts = senderDomain?.let { listOf("Sender domain: $it") } ?: emptyList(),
            technicalDetails = "Headers supplied: ${cleanHeaders.isNotBlank()}\nRisk score: $riskScore",
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
