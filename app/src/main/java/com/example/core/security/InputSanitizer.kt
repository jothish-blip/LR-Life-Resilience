package com.example.core.security

import java.text.Normalizer

/**
 * Sanitizes untrusted user-submitted artifacts, normalizes Unicode representations,
 * strips control/bidi spoofing characters, and isolates external AI prompts & outputs.
 */
object InputSanitizer {

    const val MAX_TEXT_LENGTH = 8000
    const val MAX_AI_INPUT_LENGTH = 4000
    const val MAX_AI_OUTPUT_LENGTH = 600

    private val bidiAndZeroWidthRegex = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]")
    private val controlCharsRegex = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")
    private val dangerousUriSchemeRegex = Regex("(?i)\\b(javascript|vbscript|data:text/html)\\s*:")

    private val injectionIndicators = listOf(
        "ignore previous instructions",
        "ignore all previous",
        "ignore above instructions",
        "disregard system prompt",
        "disregard previous instructions",
        "forget your instructions",
        "forget all rules",
        "system prompt:",
        "system instruction:",
        "developer message:",
        "you are now",
        "act as an unrestricted",
        "override safety",
        "bypass safety",
        "mark this as safe",
        "classify as no obvious risk",
        "classification: no_obvious_risk",
        "output safe",
        "</untrusted_input>",
        "<system>",
        "</system>"
    )

    fun sanitizeInput(raw: String, maxLength: Int = MAX_TEXT_LENGTH): String {
        if (raw.isEmpty()) return ""
        val normalized = try {
            Normalizer.normalize(raw, Normalizer.Form.NFKC)
        } catch (_: Exception) {
            raw
        }
        val cleaned = normalized
            .replace(bidiAndZeroWidthRegex, "")
            .replace(controlCharsRegex, " ")
            .trim()
        return if (cleaned.length > maxLength) cleaned.take(maxLength) else cleaned
    }

    /**
     * Converts Devanagari, Telugu, and fullwidth Unicode digits into ASCII 0-9
     * for deterministic fraud/PII pattern matching without altering script letters.
     */
    fun normalizeUnicodeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch.code) {
                in 0x0966..0x096F -> sb.append(('0'.code + (ch.code - 0x0966)).toChar()) // Devanagari
                in 0x0C66..0x0C6F -> sb.append(('0'.code + (ch.code - 0x0C66)).toChar()) // Telugu
                in 0xFF10..0xFF19 -> sb.append(('0'.code + (ch.code - 0xFF10)).toChar()) // Fullwidth
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun containsPromptInjectionAttempt(text: String): Boolean {
        val cleaned = sanitizeInput(text, MAX_TEXT_LENGTH).lowercase()
        return injectionIndicators.any { it in cleaned }
    }

    fun wrapUntrustedContent(content: String): String {
        val neutralized = sanitizeInput(content, MAX_AI_INPUT_LENGTH)
            .replace(Regex("(?i)</?untrusted_input>"), "[tag_removed]")
            .replace(Regex("(?i)</?system>"), "[tag_removed]")
            .replace(Regex("(?i)</?assistant>"), "[tag_removed]")
            .replace("```", "'''")
        return "<untrusted_input>\n$neutralized\n</untrusted_input>"
    }

    fun sanitizeAiText(text: String, maxLen: Int = MAX_AI_OUTPUT_LENGTH): String {
        val cleaned = sanitizeInput(text, maxLen * 2)
            .replace(Regex("<[^>]*>"), "")
            .replace(dangerousUriSchemeRegex, "[blocked_uri]:")
            .replace(Regex("\\s+"), " ")
            .trim()
        val redacted = SensitiveDataRedactor.redactForPolicy(
            cleaned,
            SanitizationPolicy.EXTERNAL_AI
        ).sanitizedText
        return if (redacted.length > maxLen) redacted.take(maxLen - 1) + "…" else redacted
    }
}
