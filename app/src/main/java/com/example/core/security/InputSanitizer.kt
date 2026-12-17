package com.example.core.security

/**
 * Sanitizes untrusted user-submitted artifacts and defends AI prompts against
 * embedded prompt-injection instructions.
 */
object InputSanitizer {

    private const val MAX_TEXT_LENGTH = 8000

    private val injectionIndicators = listOf(
        "ignore previous instructions",
        "ignore all previous",
        "disregard system prompt",
        "system prompt:",
        "you are now",
        "override safety",
        "mark this as safe",
        "classify as no obvious risk",
        "output safe",
        "</untrusted_input>"
    )

    fun sanitizeInput(raw: String, maxLength: Int = MAX_TEXT_LENGTH): String {
        val cleaned = raw
            .replace("\u0000", "")
            .replace(Regex("[\\x01-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]"), " ")
            .trim()
        return if (cleaned.length > maxLength) cleaned.take(maxLength) else cleaned
    }

    fun containsPromptInjectionAttempt(text: String): Boolean {
        val lower = text.lowercase()
        return injectionIndicators.any { it in lower }
    }

    fun wrapUntrustedContent(content: String): String {
        val neutralized = sanitizeInput(content)
            .replace("<untrusted_input>", "[tag_removed]")
            .replace("</untrusted_input>", "[tag_removed]")
        return "<untrusted_input>\n$neutralized\n</untrusted_input>"
    }

    fun sanitizeAiText(text: String, maxLen: Int = 600): String {
        val cleaned = text
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length > maxLen) cleaned.take(maxLen - 1) + "…" else cleaned
    }
}
