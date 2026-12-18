package com.example.core.security

enum class SanitizationPolicy {
    LOCAL_PROCESSING,
    LOCAL_PERSISTENCE,
    EXTERNAL_AI,
    SHARING_AND_EXPORT,
    LOGGING_AND_DIAGNOSTICS,
    FUTURE_CLOUD_SYNC
}

data class RedactionResult(
    val sanitizedText: String,
    val detectedTypes: List<String>,
    val hadSensitiveData: Boolean,
    val containedMandatorySecret: Boolean = false
)

/**
 * Policy-aware sensitive-data detector and redactor.
 *
 * Security invariants:
 * - High-sensitivity secrets (OTPs, passwords, PINs, CVVs, Aadhaar, PAN, card numbers,
 *   bank accounts, auth tokens, API keys, recovery codes, sensitive URL parameters)
 *   are ALWAYS redacted across persistence, export, external AI, logging, and sync policies
 *   regardless of user preference toggles.
 * - Redaction is treated as a best-effort safeguard rather than a mathematical guarantee.
 */
object SensitiveDataRedactor {

    // Mandatory secrets / authentication / tokens / URL params
    private val jwtRegex = Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]*)?\\b")
    private val pemPrivateKeyRegex = Regex("(?is)-----BEGIN\\s+(?:RSA\\s+|EC\\s+|OPENSSH\\s+|DSA\\s+)?PRIVATE KEY-----.*?-----END\\s+(?:RSA\\s+|EC\\s+|OPENSSH\\s+|DSA\\s+)?PRIVATE KEY-----")
    private val secretAssignmentRegex = Regex("(?i)\\b(api[_-]?key|client[_-]?secret|secret[_-]?key|private[_-]?key|access[_-]?token|refresh[_-]?token|webhook[_-]?secret)\\s*[:=]\\s*['\"]?([A-Za-z0-9._~+/=-]{8,})['\"]?")
    private val bearerRegex = Regex("(?i)\\b(bearer|authorization|x-api-key|session[-_]?id|auth[-_]?token)\\s*[:=]?\\s*([A-Za-z0-9._~+/-]{10,}=*)")
    private val knownApiKeyRegex = Regex("\\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,}|xox[bpas]-[A-Za-z0-9-]{12,}|AKIA[0-9A-Z]{16})\\b")
    private val recoveryCodeRegex = Regex("(?i)\\b(recovery|backup)\\s*(code|key|phrase)?\\s*[:=-]?\\s*([A-Z0-9]{4,6}(?:[-\\s][A-Z0-9]{4,6}){1,3})")
    private val otpPinLabelFirstRegex = Regex(
        "(?iu)(otp|pin|mpin|tpin|upi\\s*pin|atm\\s*pin|cvv|cvc|password|passwd|pwd|passcode|secret|verification\\s*code|security\\s*code|ओटीपी|पिन|पासवर्ड|ఓటీపీ|పిన్|పాస్[\\u200C\\u200D]?వర్డ్)\\s*(?:is|code|:|=|-|హై|है)?\\s*([0-9]{4,8}|[^\\s]{4,24})"
    )
    private val otpNumberBeforeLabelRegex = Regex(
        "(?iu)\\b([0-9]{4,8})\\b(?=\\s+(?:is\\s+)?(?:your|the|my)?\\s*(?:otp|pin|mpin|upi\\s*pin|verification\\s*code|security\\s*code|ओटीपी|ఓటీపీ))"
    )
    private val sensitiveUrlParamRegex = Regex(
        "(?i)([?&](?:token|auth|session|sid|jsessionid|key|apikey|api_key|otp|pin|mpin|password|pass|pwd|secret|code|signature|sig|cvv|aadhaar|pan|access_token|refresh_token)=)([^&#\\s]+)"
    )

    // Financial & government identifiers
    private val aadhaarRegex = Regex("\\b[2-9]\\d{3}[\\s.-]?\\d{4}[\\s.-]?\\d{4}\\b")
    private val cardRegex = Regex("\\b(?:\\d[\\s-]?){13,19}\\b")
    private val panRegex = Regex("(?i)\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val ifscRegex = Regex("\\b[A-Z]{4}0[A-Z0-9]{6}\\b")
    private val bankAccountRegex = Regex("(?i)\\b(a/c|acct|account|bank\\s*no|acc\\s*no)\\s*(no\\.?|number)?\\s*[:#-]?\\s*\\d{9,18}\\b")

    // Contact & handle identifiers
    private val emailRegex = Regex("\\b([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b")
    private val upiRegex = Regex("\\b([A-Za-z0-9._-]{2,})@([a-zA-Z]{2,24})\\b")
    private val indianPhoneRegex = Regex("(?:\\+91[\\s.-]?|0)?\\b[6-9](?:[\\s.-]?\\d){9}\\b")
    private val intlPhoneRegex = Regex("\\+(?!91\\b)[1-9]\\d{0,2}[\\s.-]?(?:\\d[\\s.-]?){6,12}\\b")

    fun redactForPolicy(
        input: String,
        policy: SanitizationPolicy,
        maskContactIdentifiers: Boolean = true
    ): RedactionResult {
        if (input.isBlank()) {
            return RedactionResult(input, emptyList(), hadSensitiveData = false, containedMandatorySecret = false)
        }
        if (policy == SanitizationPolicy.LOGGING_AND_DIAGNOSTICS) {
            val probe = redactInternal(input, maskContacts = true)
            val labelSummary = if (probe.detectedTypes.isEmpty()) "none" else probe.detectedTypes.joinToString(", ")
            return RedactionResult(
                sanitizedText = "[REDACTED_LOG length=${input.length} sensitive_types=$labelSummary]",
                detectedTypes = probe.detectedTypes,
                hadSensitiveData = probe.hadSensitiveData,
                containedMandatorySecret = probe.containedMandatorySecret
            )
        }

        val enforceContactMasking = when (policy) {
            SanitizationPolicy.LOCAL_PROCESSING -> false
            SanitizationPolicy.LOCAL_PERSISTENCE -> true
            SanitizationPolicy.EXTERNAL_AI -> true
            SanitizationPolicy.FUTURE_CLOUD_SYNC -> true
            SanitizationPolicy.SHARING_AND_EXPORT -> maskContactIdentifiers
            SanitizationPolicy.LOGGING_AND_DIAGNOSTICS -> true
        }
        return redactInternal(input, maskContacts = enforceContactMasking)
    }

    fun redact(input: String, maskContactIdentifiers: Boolean = true): RedactionResult {
        val policy = if (maskContactIdentifiers) {
            SanitizationPolicy.LOCAL_PERSISTENCE
        } else {
            SanitizationPolicy.SHARING_AND_EXPORT
        }
        return redactForPolicy(input, policy, maskContactIdentifiers)
    }

    private fun redactInternal(input: String, maskContacts: Boolean): RedactionResult {
        val detected = linkedSetOf<String>()
        var mandatorySecret = false
        // Normalize Unicode, strip invisible/bidi spoofing, and fold Indic numerals before matching
        var text = InputSanitizer.normalizeUnicodeDigits(
            InputSanitizer.sanitizeInput(input, maxLength = InputSanitizer.MAX_TEXT_LENGTH)
        )

        if (pemPrivateKeyRegex.containsMatchIn(text)) {
            detected.add("Private cryptographic key")
            mandatorySecret = true
            text = pemPrivateKeyRegex.replace(text, "[REDACTED_PRIVATE_KEY]")
        }

        if (sensitiveUrlParamRegex.containsMatchIn(text)) {
            detected.add("Sensitive URL parameter")
            mandatorySecret = true
            text = sensitiveUrlParamRegex.replace(text) { match ->
                "${match.groupValues[1]}[REDACTED]"
            }
        }

        if (knownApiKeyRegex.containsMatchIn(text)) {
            detected.add("API key / secret token")
            mandatorySecret = true
            text = knownApiKeyRegex.replace(text, "[REDACTED_KEY]")
        }

        if (secretAssignmentRegex.containsMatchIn(text)) {
            detected.add("API key / secret credential")
            mandatorySecret = true
            text = secretAssignmentRegex.replace(text) { match ->
                "${match.groupValues[1]}=[REDACTED_SECRET]"
            }
        }

        if (jwtRegex.containsMatchIn(text)) {
            detected.add("Authentication token (JWT)")
            mandatorySecret = true
            text = jwtRegex.replace(text, "[REDACTED_TOKEN]")
        }

        if (bearerRegex.containsMatchIn(text)) {
            detected.add("Authorization / session token")
            mandatorySecret = true
            text = bearerRegex.replace(text) { match ->
                "${match.groupValues[1]}: [REDACTED_TOKEN]"
            }
        }

        if (recoveryCodeRegex.containsMatchIn(text)) {
            detected.add("Recovery / backup code")
            mandatorySecret = true
            text = recoveryCodeRegex.replace(text) { match ->
                "${match.groupValues[1]}: [REDACTED]"
            }
        }

        if (otpPinLabelFirstRegex.containsMatchIn(text)) {
            detected.add("OTP / PIN / Password / CVV")
            mandatorySecret = true
            text = otpPinLabelFirstRegex.replace(text) { match ->
                val label = match.groupValues[1]
                "$label: [REDACTED]"
            }
        }

        if (otpNumberBeforeLabelRegex.containsMatchIn(text)) {
            detected.add("OTP / PIN / Password / CVV")
            mandatorySecret = true
            text = otpNumberBeforeLabelRegex.replace(text, "[REDACTED_CODE]")
        }

        if (aadhaarRegex.containsMatchIn(text)) {
            detected.add("Aadhaar-like 12-digit number")
            mandatorySecret = true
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
            if (foundCard) {
                detected.add("Payment card number")
                mandatorySecret = true
            }
        }

        if (bankAccountRegex.containsMatchIn(text)) {
            detected.add("Bank account number")
            mandatorySecret = true
            text = bankAccountRegex.replace(text) { match ->
                val digits = match.value.filter { it.isDigit() }
                "Account XXXXXX${digits.takeLast(4)}"
            }
        }

        if (ifscRegex.containsMatchIn(text)) {
            detected.add("IFSC bank code")
            text = ifscRegex.replace(text) { match ->
                "${match.value.take(4)}0XXXXXX"
            }
        }

        if (panRegex.containsMatchIn(text)) {
            detected.add("PAN identifier")
            mandatorySecret = true
            text = panRegex.replace(text) { match ->
                "${match.value.take(2)}XXXXXX${match.value.takeLast(2)}"
            }
        }

        if (maskContacts) {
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
            if (indianPhoneRegex.containsMatchIn(text)) {
                detected.add("Phone number")
                text = indianPhoneRegex.replace(text) { match ->
                    val digits = match.value.filter { it.isDigit() }
                    "XXXXXX${digits.takeLast(4)}"
                }
            }
            if (intlPhoneRegex.containsMatchIn(text)) {
                detected.add("International phone number")
                text = intlPhoneRegex.replace(text) { match ->
                    val digits = match.value.filter { it.isDigit() }
                    "+XX-XXXXXX${digits.takeLast(4)}"
                }
            }
        }

        return RedactionResult(
            sanitizedText = text,
            detectedTypes = detected.toList(),
            hadSensitiveData = detected.isNotEmpty(),
            containedMandatorySecret = mandatorySecret
        )
    }

    fun inspectSensitiveDataTypes(input: String): List<String> {
        return redactForPolicy(input, SanitizationPolicy.EXTERNAL_AI).detectedTypes
    }

    fun containsOnlyRedactedPlaceholders(sanitizedText: String): Boolean {
        val stripped = sanitizedText
            .replace(Regex("\\[REDACTED[^\\]]*\\]"), "")
            .replace(Regex("[Xx]{4,}\\d{0,4}"), "")
            .replace(Regex("[A-Za-z0-9._-]*\\*\\*\\*@[A-Za-z0-9.-]+"), "")
            .replace(Regex("[:\\s,\\-./]+"), "")
        return stripped.length < 4
    }

    fun makeSanitizedTitle(rawInput: String, maxLen: Int = 56): String {
        val redacted = redactForPolicy(rawInput, SanitizationPolicy.LOCAL_PERSISTENCE).sanitizedText
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (redacted.isEmpty()) return "Analysis item"
        return if (redacted.length <= maxLen) redacted else redacted.take(maxLen - 1) + "…"
    }
}
