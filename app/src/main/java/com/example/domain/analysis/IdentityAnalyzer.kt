package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.util.UUID

data class IdentityChecklistTemplate(
    val checklistId: String,
    val title: String,
    val summary: String,
    val items: List<Pair<String, String>> // itemId to description
)

object IdentityAnalyzer {

    val checklists: List<IdentityChecklistTemplate> = listOf(
        IdentityChecklistTemplate(
            checklistId = "whatsapp_safety",
            title = "WhatsApp account safety",
            summary = "Protect against account takeover and linked-device spying.",
            items = listOf(
                "wa_2fa" to "Turn on Two-Step Verification PIN in WhatsApp Settings > Account.",
                "wa_linked" to "Check Settings > Linked Devices and log out any unfamiliar browser or phone.",
                "wa_otp" to "Never share your 6-digit WhatsApp registration code with anyone, even friends."
            )
        ),
        IdentityChecklistTemplate(
            checklistId = "google_email_safety",
            title = "Google & email account safety",
            summary = "Secure your primary email and Android account.",
            items = listOf(
                "gg_mfa" to "Enable 2-Step Verification or Passkeys in your Google Account.",
                "gg_recovery" to "Verify your recovery phone number and backup email are yours.",
                "gg_devices" to "Review signed-in devices and remove any unknown sessions."
            )
        ),
        IdentityChecklistTemplate(
            checklistId = "sim_aadhaar_safety",
            title = "SIM swap & Aadhaar safety",
            summary = "Guard against unauthorized SIM transfer and identity misuse.",
            items = listOf(
                "sim_signal" to "If your phone suddenly loses mobile signal for hours ('No Service'), contact your telecom operator immediately.",
                "aadhaar_lock" to "Lock your Aadhaar biometrics via the official mAadhaar app or uidai.gov.in when not needed.",
                "aadhaar_mask" to "Share Masked Aadhaar instead of full Aadhaar copies wherever permitted."
            )
        ),
        IdentityChecklistTemplate(
            checklistId = "password_passkey",
            title = "Password & passkey hygiene",
            summary = "Prevent one leaked password from compromising multiple accounts.",
            items = listOf(
                "pw_unique" to "Use unique passwords for banking, email, and social accounts.",
                "pw_passkey" to "Enable Passkeys where supported so logins are tied to your device biometrics."
            )
        )
    )

    fun analyzeLoginNotification(rawAlert: String, isOffline: Boolean): AnalysisResult {
        val cleaned = InputSanitizer.sanitizeInput(rawAlert)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (cleaned.isBlank()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.IDENTITY_LOGIN,
                sanitizedTitle = "Account alert check",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "Paste the login alert, password-reset message, or suspicious account email to analyze it.",
                whyItMatters = "Attackers send both fake login alerts (phishing) and trigger real OTP/reset alerts during takeover attempts.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Paste the notification text without typing any passwords or OTPs."),
                verificationSteps = listOf("Open the official app's Security Settings directly instead of tapping links in the alert."),
                limitations = listOf("No alert text provided."),
                evidenceSources = listOf("LR local identity alert analyzer"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val lower = cleaned.lowercase()
        val observed = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var riskScore = 0

        if (lower.contains("new sign-in") || lower.contains("new device") || lower.contains("unrecognized") || lower.contains("logged in")) {
            observed.add("Alert describes a new sign-in or unrecognized device activity.")
            categories.add("Possible unauthorized account access")
            riskScore += 3
        }
        if (lower.contains("sim") && (lower.contains("upgrade") || lower.contains("esim") || lower.contains("swap") || lower.contains("port"))) {
            observed.add("References a SIM swap, eSIM conversion, or number porting request.")
            categories.add("SIM swap takeover risk")
            riskScore += 4
        }
        if (lower.contains("aadhaar") && (lower.contains("update") || lower.contains("suspended") || lower.contains("otp"))) {
            observed.add("References Aadhaar verification or urgent suspension.")
            categories.add("Identity / Aadhaar misuse risk")
            riskScore += 3
        }

        val msgEval = MessageAnalyzer.analyze(cleaned, isOffline)
        observed.addAll(msgEval.observedIndicators.filterNot { it.contains("no known scam keywords", ignoreCase = true) })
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
            contentType = AnalysisType.IDENTITY_LOGIN,
            sanitizedTitle = SensitiveDataRedactor.makeSanitizedTitle(cleaned),
            assessment = assessment,
            threatCategories = categories.distinct(),
            summary = when (assessment) {
                AssessmentLevel.HIGH_RISK -> "Urgent account security warning. Check your account directly through its official app—never via a link in this alert."
                AssessmentLevel.POTENTIAL_RISK -> "Account activity warning signs found. Verify recent devices in your official account settings."
                else -> "No clear impersonation phrases matched, but verify unexpected login notices directly in the official app."
            },
            whyItMatters = "Ignoring a real login alert can leave an attacker signed in; clicking a fake login alert hands over your password.",
            observedIndicators = observed.distinct(),
            inferredIndicators = listOf("LR never collects passwords, authentication codes, or recovery secrets and cannot inspect external account sessions directly."),
            recommendedActions = listOf(
                "Open the official app or website directly (not via any link in the message) and check 'Active devices' or 'Security activity'.",
                "If you did not trigger this login, immediately change your password, revoke unknown sessions, and turn on 2-Step Verification."
            ),
            verificationSteps = listOf(
                "Verify active sessions in Google Account > Security > Your devices, or WhatsApp > Linked Devices.",
                "If your SIM suddenly loses signal, call your telecom provider from another phone right away."
            ),
            limitations = listOf("LR cannot access third-party account sessions or security settings directly."),
            evidenceSources = listOf("LR local identity & account safety analyzer"),
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
