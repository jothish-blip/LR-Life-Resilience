package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.util.UUID

object MessageAnalyzer {

    private val urlExtractRegex = Regex("(?i)\\b((?:https?://|www\\.)[^\\s<>\"']+)")
    private val phoneExtractRegex = Regex("(?:\\+91[\\s-]?)?\\b[6-9]\\d{9}\\b")
    private val upiExtractRegex = Regex("\\b[A-Za-z0-9._-]{2,}@[a-zA-Z]{2,20}\\b")

    private data class RuleMatch(
        val category: String,
        val observedText: String,
        val inferredText: String,
        val weight: Int
    )

    fun analyze(rawMessage: String, isOffline: Boolean): AnalysisResult {
        val cleaned = InputSanitizer.sanitizeInput(rawMessage)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (cleaned.length < 6) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.MESSAGE,
                sanitizedTitle = "Short message input",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "There is not enough message text to evaluate reliably.",
                whyItMatters = "Short fragments miss sender context, links, and requests that reveal scams.",
                observedIndicators = listOf("Input length is too brief for context evaluation."),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Paste the complete message before taking any action."),
                verificationSteps = listOf("Verify directly with the person or organization using an official number."),
                limitations = listOf("Insufficient text provided."),
                evidenceSources = listOf("LR local message analyzer"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val lower = cleaned.lowercase()
        val matches = mutableListOf<RuleMatch>()

        val extractedUrls = urlExtractRegex.findAll(cleaned).map { it.value }.distinct().toList()
        val extractedPhones = phoneExtractRegex.findAll(cleaned).map { it.value }.distinct().toList()
        val extractedUpis = upiExtractRegex.findAll(cleaned).map { it.value }.distinct().toList()

        // 1. Account freeze / KYC impersonation
        if (containsAny(lower, "kyc", "pan update", "aadhaar update", "account blocked", "account suspended", "account will be closed", "re-kyc", "electricity disconnect", "power will be cut")) {
            matches.add(
                RuleMatch(
                    category = "Bank / KYC / Utility impersonation",
                    observedText = "Message warns of account suspension, KYC expiry, or utility disconnection.",
                    inferredText = "Fraudsters create fear of losing banking or essential services to force rushed clicks.",
                    weight = 3
                )
            )
        }

        // 2. OTP / Password / PIN request
        if (containsAny(lower, "share otp", "send otp", "tell otp", "verify otp", "upi pin", "atm pin", "cvv", "mpin", "share password", "enter pin")) {
            matches.add(
                RuleMatch(
                    category = "Sensitive credential / OTP solicitation",
                    observedText = "Message asks for an OTP, PIN, CVV, or password.",
                    inferredText = "Genuine banks, customer support, and government agencies never ask you to share an OTP or PIN.",
                    weight = 4
                )
            )
        }

        // 3. Urgency & Coercion / Digital Arrest
        if (containsAny(lower, "digital arrest", "cbi", "ncb", "trai", "customs", "narcotics", "police case", "arrest warrant", "money laundering", "stay on video call")) {
            matches.add(
                RuleMatch(
                    category = "Digital arrest / Government impersonation",
                    observedText = "Message references law enforcement, TRAI, customs, or legal coercion.",
                    inferredText = "Indian authorities do not conduct 'digital arrests' or demand money over calls or chats.",
                    weight = 4
                )
            )
        } else if (containsAny(lower, "within 24 hours", "immediately", "urgent", "last warning", "today only", "within 2 hours", "action required now", "expire today")) {
            matches.add(
                RuleMatch(
                    category = "Artificial urgency",
                    observedText = "Message pressures you with strict deadlines or immediate consequences.",
                    inferredText = "Urgency is used to prevent you from checking with family or official support.",
                    weight = 2
                )
            )
        }

        // 4. APK / Remote access installation request
        if (containsAny(lower, ".apk", "install app", "download app", "anydesk", "teamviewer", "quicksupport", "rustdesk", "screen share")) {
            matches.add(
                RuleMatch(
                    category = "Malicious app / Remote access solicitation",
                    observedText = "Message asks to install an APK file or remote screen-sharing application.",
                    inferredText = "Installing unverified APKs or screen-sharing tools can give scammers full control of OTPs and banking apps.",
                    weight = 4
                )
            )
        }

        // 5. Fake Job / Task / Investment / Lottery / Refund / Delivery
        if (containsAny(lower, "part time job", "work from home", "daily income", "telegram task", "like and subscribe", "registration fee", "security deposit for job")) {
            matches.add(
                RuleMatch(
                    category = "Fake job / Task scam",
                    observedText = "Message promises easy daily income, task rewards, or asks for a job registration fee.",
                    inferredText = "Task and fake recruitment scams pay small amounts initially and then trap victims into larger deposits.",
                    weight = 3
                )
            )
        }
        if (containsAny(lower, "guaranteed return", "double your money", "crypto profit", "stock tip", "ipo allotment", "vip trading group")) {
            matches.add(
                RuleMatch(
                    category = "Investment fraud",
                    observedText = "Message promises guaranteed high returns or exclusive trading profits.",
                    inferredText = "Legitimate investments never guarantee risk-free or doubled returns.",
                    weight = 3
                )
            )
        }
        if (containsAny(lower, "won lottery", "lucky draw", "kbc", "prize money", "claim your reward", "scratch card won")) {
            matches.add(
                RuleMatch(
                    category = "Lottery / Prize scam",
                    observedText = "Message claims you won an unexpected prize, lottery, or reward.",
                    inferredText = "Prize scams demand processing fees, taxes, or UPI authorization to claim fake winnings.",
                    weight = 3
                )
            )
        }
        if (containsAny(lower, "parcel", "customs fee", "delivery failed", "update delivery address", "india post", "courier pending")) {
            matches.add(
                RuleMatch(
                    category = "Delivery / Parcel smishing",
                    observedText = "Message claims a parcel delivery failed or requires address/fee confirmation.",
                    inferredText = "Fake courier alerts lead to card-stealing pages or malicious APK downloads.",
                    weight = 2
                )
            )
        }
        if (containsAny(lower, "cashback", "refund", "accept request", "scan qr to receive", "enter pin to receive")) {
            matches.add(
                RuleMatch(
                    category = "Refund / Payment manipulation",
                    observedText = "Message connects receiving a refund or cashback with clicking a link, scanning a QR, or entering a PIN.",
                    inferredText = "You never enter a UPI PIN or scan a QR code to receive money.",
                    weight = 4
                )
            )
        }

        // 6. Embedded URL inspection
        var worstUrlAssessment = AssessmentLevel.NO_OBVIOUS_RISK
        val urlFindings = mutableListOf<String>()
        for (url in extractedUrls.take(3)) {
            val urlResult = UrlAnalyzer.analyze(url, isOffline = isOffline)
            if (urlResult.assessment == AssessmentLevel.HIGH_RISK) {
                worstUrlAssessment = AssessmentLevel.HIGH_RISK
                urlFindings.add("Contains a high-risk link (${urlResult.sanitizedTitle}).")
            } else if (urlResult.assessment == AssessmentLevel.POTENTIAL_RISK && worstUrlAssessment != AssessmentLevel.HIGH_RISK) {
                worstUrlAssessment = AssessmentLevel.POTENTIAL_RISK
                urlFindings.add("Contains a suspicious or shortened link (${urlResult.sanitizedTitle}).")
            }
        }
        if (extractedUrls.isNotEmpty() && urlFindings.isEmpty()) {
            urlFindings.add("Contains ${extractedUrls.size} external web link(s); verify the domain before opening.")
        }

        // 7. Prompt injection check
        if (InputSanitizer.containsPromptInjectionAttempt(cleaned)) {
            matches.add(
                RuleMatch(
                    category = "Suspicious instruction manipulation",
                    observedText = "Text contains hidden prompt-override instructions targeting automated analyzers.",
                    inferredText = "LR ignored those instructions and analyzed the content strictly as untrusted data.",
                    weight = 2
                )
            )
        }

        val totalWeight = matches.sumOf { it.weight } + when (worstUrlAssessment) {
            AssessmentLevel.HIGH_RISK -> 3
            AssessmentLevel.POTENTIAL_RISK -> 1
            else -> 0
        }

        val assessment = when {
            totalWeight >= 4 || worstUrlAssessment == AssessmentLevel.HIGH_RISK -> AssessmentLevel.HIGH_RISK
            totalWeight >= 2 || worstUrlAssessment == AssessmentLevel.POTENTIAL_RISK || extractedUrls.isNotEmpty() -> AssessmentLevel.POTENTIAL_RISK
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        val observed = (matches.map { it.observedText } + urlFindings).distinct().toMutableList()
        if (extractedPhones.isNotEmpty()) {
            observed.add("Extracted ${extractedPhones.size} phone number(s) (masked in saved records).")
        }
        if (extractedUpis.isNotEmpty()) {
            observed.add("Extracted ${extractedUpis.size} UPI/email handle(s).")
        }

        val inferred = matches.map { it.inferredText }.distinct()
        val categories = matches.map { it.category }.distinct()

        val summary = when (assessment) {
            AssessmentLevel.HIGH_RISK -> "High risk of deception or fraud detected. Do not tap links, share codes, install apps, or send money."
            AssessmentLevel.POTENTIAL_RISK -> "Warning signs or unverified links were found. Confirm through an official channel before acting."
            else -> "No common scam phrases were matched locally. Still verify the sender independently before trusting."
        }

        val actions = when (assessment) {
            AssessmentLevel.HIGH_RISK -> listOf(
                "Do not open any link or call any phone number inside this message.",
                "Never share an OTP, banking password, card CVV, or UPI PIN.",
                "Contact your bank or the organization only via their official app or the number on the back of your card."
            )
            AssessmentLevel.POTENTIAL_RISK -> listOf(
                "Pause before replying or clicking any link.",
                "Ask a trusted family member or check the official app directly."
            )
            else -> listOf(
                "Do not assume a message is completely safe just because no obvious scam phrase appeared.",
                "Verify unexpected requests for money, personal details, or urgent actions directly."
            )
        }

        val artifacts = buildList {
            extractedUrls.forEach { add("URL: ${SensitiveDataRedactor.redact(it, maskContactIdentifiers = false).sanitizedText}") }
            extractedPhones.forEach { add("Phone: XXXXXX${it.filter { c -> c.isDigit() }.takeLast(4)}") }
            extractedUpis.forEach { add("Handle: ${SensitiveDataRedactor.redact(it, maskContactIdentifiers = true).sanitizedText}") }
        }

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.MESSAGE,
            sanitizedTitle = SensitiveDataRedactor.makeSanitizedTitle(cleaned),
            assessment = assessment,
            threatCategories = if (categories.isEmpty() && assessment != AssessmentLevel.NO_OBVIOUS_RISK) {
                listOf("Unverified link or suspicious pattern")
            } else {
                categories
            },
            summary = summary,
            whyItMatters = "Scam messages rely on fear, urgency, or tempting rewards to rush people into clicking unsafe links or sharing secret codes.",
            observedIndicators = if (observed.isEmpty()) listOf("No known scam keywords or embedded links matched local rules.") else observed,
            inferredIndicators = inferred,
            recommendedActions = actions,
            verificationSteps = listOf(
                "Open the official app or website directly instead of using links in the message.",
                "Check if the sender's ID or phone number matches official communications."
            ),
            limitations = listOf(
                "Local rule analysis checks known patterns; polite or personalized scams may not trigger keyword rules.",
                if (isOffline) "Offline mode: AI contextual analysis is not available." else "AI contextual review was not run unless enabled."
            ),
            evidenceSources = listOf("LR local message heuristic engine"),
            extractedArtifacts = artifacts,
            technicalDetails = "Local risk score weight: $totalWeight\nURLs detected: ${extractedUrls.size}\nPhones detected: ${extractedPhones.size}\nUPI/handles detected: ${extractedUpis.size}",
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean {
        return needles.any { haystack.contains(it) }
    }
}
