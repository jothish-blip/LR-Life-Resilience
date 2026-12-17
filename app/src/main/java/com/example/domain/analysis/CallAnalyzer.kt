package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.util.UUID

object CallAnalyzer {

    fun analyze(
        phoneNumberInput: String,
        callContextOrTranscript: String,
        isOffline: Boolean
    ): AnalysisResult {
        val numberClean = InputSanitizer.sanitizeInput(phoneNumberInput, 40)
        val contextClean = InputSanitizer.sanitizeInput(callContextOrTranscript)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        val digitsOnly = numberClean.filter { it.isDigit() }
        if (digitsOnly.length < 3 && contextClean.isBlank()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.CALL_NUMBER,
                sanitizedTitle = "Call analysis",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "Enter a phone number or describe what the caller said to analyze the call.",
                whyItMatters = "Caller IDs can be spoofed, so what the caller asks for is often the clearest clue.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Describe what the caller asked you to do (for example, share an OTP or stay on video call)."),
                verificationSteps = listOf("Hang up and dial your bank or agency using an independently verified official number."),
                limitations = listOf("No phone number or call description provided."),
                evidenceSources = listOf("LR local call analyzer"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val observed = mutableListOf<String>()
        val inferred = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var riskScore = 0

        if (digitsOnly.isNotEmpty()) {
            when {
                numberClean.startsWith("+") && !numberClean.startsWith("+91") -> {
                    val code = numberClean.take(4)
                    observed.add("International prefix ($code) detected. Scammers frequently use VoIP or foreign numbers while claiming to be Indian officials or banks.")
                    categories.add("International / VoIP caller impersonation risk")
                    riskScore += 2
                }
                digitsOnly.length == 10 && digitsOnly.first() in listOf('6', '7', '8', '9') -> {
                    observed.add("Matches standard 10-digit Indian mobile number format (ending ${digitsOnly.takeLast(4)}).")
                    inferred.add("Real bank customer care or government agencies rarely call from ordinary personal 10-digit mobile numbers for urgent compliance.")
                }
                digitsOnly.length == 12 && digitsOnly.startsWith("91") -> {
                    observed.add("Matches +91 Indian mobile format (ending ${digitsOnly.takeLast(4)}).")
                }
                digitsOnly.startsWith("1800") -> {
                    observed.add("Matches toll-free 1800 format. Note that incoming calls showing 1800 numbers can still be spoofed; toll-free numbers are meant for you to dial out.")
                    riskScore += 1
                }
                digitsOnly.startsWith("140") || digitsOnly.startsWith("160") -> {
                    observed.add("Matches Indian telemarketing / institutional service header series (${digitsOnly.take(3)}).")
                }
                else -> {
                    observed.add("Unusual number length (${digitsOnly.length} digits) or formatting.")
                    riskScore += 1
                }
            }
        }

        if (contextClean.isNotBlank()) {
            val msgEval = MessageAnalyzer.analyze(contextClean, isOffline)
            observed.addAll(msgEval.observedIndicators.filterNot { it.contains("no known scam keywords", ignoreCase = true) })
            inferred.addAll(msgEval.inferredIndicators)
            categories.addAll(msgEval.threatCategories)

            val lower = contextClean.lowercase()
            if (lower.contains("police") || lower.contains("cbi") || lower.contains("trai") ||
                lower.contains("digital arrest") || lower.contains("video call") || lower.contains("fedex") || lower.contains("customs")
            ) {
                if (!categories.contains("Digital arrest / Government impersonation")) {
                    categories.add("Digital arrest / Government impersonation")
                }
                riskScore += 4
            }
            if (lower.contains("anydesk") || lower.contains("teamviewer") || lower.contains("quicksupport") || lower.contains("screen")) {
                categories.add("Remote access app fraud")
                riskScore += 4
            }
            if (msgEval.assessment == AssessmentLevel.HIGH_RISK) riskScore += 4
            else if (msgEval.assessment == AssessmentLevel.POTENTIAL_RISK) riskScore += 2
        }

        val assessment = when {
            riskScore >= 4 -> AssessmentLevel.HIGH_RISK
            riskScore >= 2 -> AssessmentLevel.POTENTIAL_RISK
            contextClean.isBlank() -> AssessmentLevel.INSUFFICIENT_INFORMATION
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        val maskedTitle = if (digitsOnly.length >= 4) {
            "Call ••••••${digitsOnly.takeLast(4)}"
        } else {
            SensitiveDataRedactor.makeSanitizedTitle(contextClean)
        }

        val summary = when (assessment) {
            AssessmentLevel.HIGH_RISK -> "High risk of phone scam or impersonation. Hang up immediately and do not follow instructions."
            AssessmentLevel.POTENTIAL_RISK -> "Potential scam indicators detected in the number format or caller request."
            AssessmentLevel.INSUFFICIENT_INFORMATION -> "Number format checked, but LR does not invent caller ownership or spam scores. Add what the caller said for a deeper check."
            else -> "No clear scam script matched what you described, though caller IDs can be spoofed."
        }

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.CALL_NUMBER,
            sanitizedTitle = maskedTitle,
            assessment = assessment,
            threatCategories = categories.distinct(),
            summary = summary,
            whyItMatters = "Caller ID numbers can be faked. Scammers pretend to be banks, TRAI, police, or courier agents to steal OTPs or force money transfers.",
            observedIndicators = if (observed.isEmpty()) listOf("Format inspected; no caller context supplied.") else observed.distinct(),
            inferredIndicators = inferred.distinct(),
            recommendedActions = listOf(
                "Hang up immediately if anyone asks for an OTP, PIN, remote-access app, or threatens arrest.",
                "Never stay on a forced video call ('digital arrest')—Indian police do not arrest people over video calls.",
                "Block the number on your phone and report suspected fraud calls on Sanchar Saathi (Chakshu)."
            ),
            verificationSteps = listOf(
                "Dial the official number printed on your bank card or official government website.",
                "Ask a trusted family member before taking any urgent financial step."
            ),
            limitations = listOf(
                "LR does not invent caller names, SIM owner details, or unverified spam reports.",
                "LR does not record phone calls."
            ),
            evidenceSources = listOf("LR local call format & transcript analyzer"),
            extractedArtifacts = if (digitsOnly.isNotEmpty()) listOf("Masked number: XXXXXX${digitsOnly.takeLast(4)}") else emptyList(),
            technicalDetails = "Digits length: ${digitsOnly.length}\nContext supplied: ${contextClean.isNotBlank()}",
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
