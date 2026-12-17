package com.example.domain.analysis

import com.example.domain.model.AnalysisType

object ContentTypeDetector {

    private val urlRegex = Regex("(?i)^(https?://|www\\.)[^\\s]+$")
    private val upiUriRegex = Regex("(?i)^upi://pay\\?.*")
    private val upiIdRegex = Regex("^[A-Za-z0-9._-]{2,64}@[a-zA-Z]{2,20}$")
    private val phoneRegex = Regex("^(\\+?\\d[\\d\\s-]{6,16}\\d)$")

    fun detect(raw: String): AnalysisType {
        val text = raw.trim()
        if (text.isEmpty()) return AnalysisType.MESSAGE
        val lower = text.lowercase()

        if (upiUriRegex.matches(text) || upiIdRegex.matches(text)) {
            return AnalysisType.PAYMENT_UPI
        }
        if (text.startsWith("WIFI:", ignoreCase = true) ||
            text.startsWith("BEGIN:VCARD", ignoreCase = true)
        ) {
            return AnalysisType.QR_CODE
        }
        if (urlRegex.matches(text)) {
            return AnalysisType.URL
        }
        if (phoneRegex.matches(text)) {
            return AnalysisType.CALL_NUMBER
        }
        if ((lower.contains("from:") && lower.contains("subject:")) ||
            lower.contains("authentication-results:") ||
            lower.contains("received-spf:") ||
            lower.contains("dkim-signature:")
        ) {
            return AnalysisType.EMAIL
        }
        if (lower.contains("new sign-in") ||
            lower.contains("unrecognized login") ||
            lower.contains("password reset") ||
            lower.contains("two-step verification") ||
            lower.contains("sim swap") ||
            lower.contains("logged in from")
        ) {
            return AnalysisType.IDENTITY_LOGIN
        }
        if (lower.contains("upi://") ||
            (lower.contains("upi") && (lower.contains("collect") || lower.contains("pin") || lower.contains("refund")))
        ) {
            return AnalysisType.PAYMENT_UPI
        }
        return AnalysisType.MESSAGE
    }
}
