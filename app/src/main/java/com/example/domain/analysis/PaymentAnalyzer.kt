package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.net.URI
import java.net.URLDecoder
import java.util.UUID

object PaymentAnalyzer {

    private val upiIdRegex = Regex("\\b([A-Za-z0-9._-]{2,64})@([a-zA-Z]{2,20})\\b")

    private fun parseQueryParams(query: String?): Map<String, String> {
        if (query.isNullOrBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                key to value
            }
        }.toMap()
    }

    fun analyze(rawInput: String, contextDescription: String = "", isOffline: Boolean): AnalysisResult {
        val cleaned = InputSanitizer.sanitizeInput(rawInput)
        val context = InputSanitizer.sanitizeInput(contextDescription)
        val combined = "$cleaned\n$context".trim()
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (combined.isBlank()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.PAYMENT_UPI,
                sanitizedTitle = "Payment check",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "Enter a UPI ID, payment link, or describe the payment request to check it.",
                whyItMatters = "Many UPI scams trick victims into approving a payment while believing they are receiving money.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf(
                    "Remember: You NEVER enter your UPI PIN or scan a QR code to receive money.",
                    "Paste the UPI ID, link, or collect-request text to inspect it."
                ),
                verificationSteps = listOf("Confirm the payee name and amount inside your official UPI app before authorizing."),
                limitations = listOf("No payment details supplied."),
                evidenceSources = listOf("LR local UPI safety engine"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val observed = mutableListOf<String>()
        val inferred = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var riskScore = 0

        // Parse upi://pay URI if present
        if (cleaned.lowercase().contains("upi://pay")) {
            try {
                val upiUri = URI(cleaned.trim())
                val params = parseQueryParams(upiUri.rawQuery)
                val pa = params["pa"].orEmpty()
                val pn = params["pn"].orEmpty()
                val am = params["am"].orEmpty()
                val tn = params["tn"].orEmpty()
                val mode = params["mode"].orEmpty()

                if (pa.isNotBlank()) observed.add("Payee UPI ID: ${SensitiveDataRedactor.redact(pa).sanitizedText}")
                if (pn.isNotBlank()) observed.add("Payee display name: $pn")
                if (am.isNotBlank()) {
                    observed.add("Pre-filled payment amount: ₹$am (this sends money FROM your account).")
                    riskScore += 1
                }
                if (tn.isNotBlank()) {
                    observed.add("Transaction note: $tn")
                    if (tn.lowercase().let { it.contains("refund") || it.contains("cashback") || it.contains("prize") || it.contains("receive") }) {
                        observed.add("Payment note claims 'refund', 'cashback', or 'receive', even though UPI pay links only debit money.")
                        categories.add("Fake refund / QR receive trick")
                        riskScore += 4
                    }
                }
                if (mode.isNotBlank()) observed.add("UPI URI mode parameter: $mode")
            } catch (_: Exception) {
                observed.add("Malformed UPI payment URI detected.")
                riskScore += 2
            }
        }

        val upiMatches = upiIdRegex.findAll(combined).map { it.value }.toList()
        if (upiMatches.isNotEmpty()) {
            observed.add("Detected ${upiMatches.size} UPI handle(s).")
        }

        val lower = combined.lowercase()
        if (lower.contains("refund") || lower.contains("cashback") || lower.contains("olx") || lower.contains("quikr") || lower.contains("army")) {
            if (lower.contains("pin") || lower.contains("scan") || lower.contains("accept") || lower.contains("collect") || lower.contains("approve")) {
                observed.add("Combines receiving money (refund/sale/prize) with scanning a QR code, approving a collect request, or entering a UPI PIN.")
                categories.add("Receive-money PIN / QR scam")
                riskScore += 4
            } else {
                inferred.add("Marketplace buyers or fake support agents often ask sellers to scan a QR code 'to receive payment'—which actually debits your account.")
                categories.add("Marketplace / Refund fraud risk")
                riskScore += 2
            }
        }

        if (lower.contains("advance") || lower.contains("booking fee") || lower.contains("registration") || lower.contains("processing fee") || lower.contains("deposit")) {
            observed.add("Mentions advance fee, registration fee, or processing deposit before receiving a benefit or job.")
            categories.add("Advance-payment scam")
            riskScore += 3
        }

        if (lower.contains("collect") || lower.contains("request money")) {
            observed.add("Involves a UPI collect request. Approving a collect request always sends money out of your bank account.")
            categories.add("UPI collect-request manipulation")
            riskScore += 2
        }

        if (lower.contains("screenshot") && (lower.contains("paid") || lower.contains("confirmed"))) {
            observed.add("Mentions a payment confirmation screenshot—scammers use fake UPI receipt generators.")
            categories.add("Fake payment confirmation")
            riskScore += 2
        }

        val assessment = when {
            riskScore >= 4 -> AssessmentLevel.HIGH_RISK
            riskScore >= 2 -> AssessmentLevel.POTENTIAL_RISK
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.PAYMENT_UPI,
            sanitizedTitle = SensitiveDataRedactor.makeSanitizedTitle(cleaned.ifBlank { context }),
            assessment = assessment,
            threatCategories = categories.distinct(),
            summary = when (assessment) {
                AssessmentLevel.HIGH_RISK -> "High risk of UPI payment fraud. STOP—do not enter your UPI PIN or approve this request."
                AssessmentLevel.POTENTIAL_RISK -> "Caution needed. Verify who is receiving this money before tapping Pay or entering a PIN."
                else -> "No clear fraud phrasing matched, but always double-check the recipient name and amount in your UPI app."
            },
            whyItMatters = "In UPI, entering your PIN or scanning a QR code ONLY authorizes money leaving your account—never receiving money.",
            observedIndicators = if (observed.isEmpty()) listOf("UPI identifier syntax checked locally.") else observed.distinct(),
            inferredIndicators = inferred.distinct(),
            recommendedActions = listOf(
                "CRITICAL RULE: You NEVER enter your UPI PIN, scan a QR code, or approve a collect request to RECEIVE money.",
                "If someone insists you enter your PIN to get a refund, prize, or sale payment, decline immediately—it is a scam.",
                "If money was already debited fraudulently, call 1930 and alert your bank immediately."
            ),
            verificationSteps = listOf(
                "Check your actual bank balance or official UPI transaction history—never trust a screenshot sent by a stranger.",
                "Verify the registered beneficiary name shown inside your UPI app before confirming."
            ),
            limitations = listOf(
                "LR never requests your UPI PIN, card PIN, or OTP and never initiates payments.",
                "LR cannot inspect live bank account status or intercept transactions inside third-party UPI apps."
            ),
            evidenceSources = listOf("LR India UPI & digital payment safety rules"),
            extractedArtifacts = upiMatches.map { "UPI: ${SensitiveDataRedactor.redact(it).sanitizedText}" },
            technicalDetails = "UPI URI present: ${cleaned.lowercase().contains("upi://pay")}\nRisk score: $riskScore",
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
