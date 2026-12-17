package com.example.core.security

data class RedactionResult(
    val sanitizedText: String,
    val detectedTypes: List<String>,
    val hadSensitiveData: Boolean
)

/**
 * Detects and masks sensitive personal or financial identifiers before storing summaries
 * or sending user-authorized content to external AI analysis.
 */
object SensitiveDataRedactor {

    private val aadhaarRegex = Regex("\\b[2-9]\\d{3}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b")
    private val cardRegex = Regex("\\b(?:\\d[\\s-]?){13,19}\\b")
    private val panRegex = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val otpPinRegex = Regex("(?i)\\b(otp|pin|mpin|upi pin|cvv|cvc|password|passcode)\\s*(is|:|=|-)?\\s*([0-9]{4,8}|[^\\s]{4,16})")
    private val phoneRegex = Regex("(?:\\+91[\\s-]?)?\\b[6-9]\\d{9}\\b")
    private val emailRegex = Regex("\\b([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b")
    private val upiRegex = Regex("\\b([A-Za-z0-9._-]{2,})@([a-zA-Z]{2,20})\\b")
    private val bankAccountRegex = Regex("(?i)\\b(a/c|acct|account)\\s*(no\\.?|number)?\\s*[:#-]?\\s*\\d{9,18}\\b")

    fun redact(input: String, maskContactIdentifiers: Boolean = true): RedactionResult {
        if (input.isBlank()) {
            return RedactionResult(input, emptyList(), false)
        }
        val detected = linkedSetOf<String>()
        var text = input

        if (otpPinRegex.containsMatchIn(text)) {
            detected.add("OTP / PIN / Password")
            text = otpPinRegex.replace(text) { match ->
                val label = match.groupValues[1]
                "$label: [REDACTED]"
            }
        }

        if (aadhaarRegex.containsMatchIn(text)) {
            detected.add("Aadhaar-like 12-digit number")
            text = aadhaarRegex.replace(text) { match ->
                val digits = match.value.filter { it.isDigit() }
                "XXXX XXXX ${digits.takeLast(4)}"
            }
        }

        if (cardRegex.containsMatchIn(text)) {
            var foundCard = false
            text = cardRegex.replace(text) { match ->
                val digits = match.value.filter { it.isDigit() }
                if (digits.length in 13..19) {
                    foundCard = true
                    "XXXX-XXXX-XXXX-${digits.takeLast(4)}"
                } else {
                    match.value
                }
            }
            if (foundCard) detected.add("Payment card number")
        }

        if (bankAccountRegex.containsMatchIn(text)) {
            detected.add("Bank account number")
            text = bankAccountRegex.replace(text) { match ->
                val digits = match.value.filter { it.isDigit() }
                "Account XXXXXX${digits.takeLast(4)}"
            }
        }

        if (panRegex.containsMatchIn(text)) {
            detected.add("PAN identifier")
            text = panRegex.replace(text) { match ->
                "${match.value.take(2)}XXXXXX${match.value.takeLast(2)}"
            }
        }

        if (maskContactIdentifiers) {
            if (emailRegex.containsMatchIn(text)) {
                detected.add("Email address")
                text = emailRegex.replace(text) { match ->
                    val first = match.groupValues[1]
                    val domain = match.groupValues[2]
                    "$first***@$domain"
                }
            }
            if (upiRegex.containsMatchIn(text)) {
                detected.add("UPI ID")
                text = upiRegex.replace(text) { match ->
                    val user = match.groupValues[1]
                    val handle = match.groupValues[2]
                    "${user.take(2)}***@$handle"
                }
            }
            if (phoneRegex.containsMatchIn(text)) {
                detected.add("Phone number")
                text = phoneRegex.replace(text) { match ->
                    val digits = match.value.filter { it.isDigit() }
                    "XXXXXX${digits.takeLast(4)}"
                }
            }
        }

        return RedactionResult(
            sanitizedText = text,
            detectedTypes = detected.toList(),
            hadSensitiveData = detected.isNotEmpty()
        )
    }

    fun inspectSensitiveDataTypes(input: String): List<String> {
        return redact(input, maskContactIdentifiers = true).detectedTypes
    }

    fun makeSanitizedTitle(rawInput: String, maxLen: Int = 56): String {
        val redacted = redact(rawInput, maskContactIdentifiers = true).sanitizedText
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (redacted.isEmpty()) return "Analysis item"
        return if (redacted.length <= maxLen) redacted else redacted.take(maxLen - 1) + "…"
    }
}
