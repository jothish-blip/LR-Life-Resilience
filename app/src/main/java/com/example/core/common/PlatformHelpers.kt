package com.example.core.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.core.net.toUri
import com.example.core.localization.AppLanguage
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ConnectivityHelper {
    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }
}

object ShareHelper {
    /**
     * User-initiated clipboard read ONLY. Never called automatically in the background.
     */
    fun readClipboardOnUserAction(context: Context): String? {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {
            // Safe no-op if clipboard service restricted
        }
    }

    fun shareSanitizedText(context: Context, title: String, content: String) {
        val safeTitle = SensitiveDataRedactor.redactForPolicy(
            input = title,
            policy = SanitizationPolicy.SHARING_AND_EXPORT,
            maskContactIdentifiers = true
        ).sanitizedText
        val safeContent = SensitiveDataRedactor.redactForPolicy(
            input = content,
            policy = SanitizationPolicy.SHARING_AND_EXPORT,
            maskContactIdentifiers = true
        ).sanitizedText
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, safeTitle)
            putExtra(Intent.EXTRA_TEXT, safeContent)
        }
        val chooser = Intent.createChooser(intent, safeTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun formatSanitizedResultForShare(
        result: AnalysisResult,
        maskContactIdentifiers: Boolean = true
    ): String {
        fun cleanForShare(raw: String): String = SensitiveDataRedactor.redactForPolicy(
            input = raw,
            policy = SanitizationPolicy.SHARING_AND_EXPORT,
            maskContactIdentifiers = maskContactIdentifiers
        ).sanitizedText

        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
            .format(Date(result.analysisTimestamp))
        return buildString {
            appendLine("LR — Life & Resilience Safety Summary")
            appendLine("Date: $dateStr")
            appendLine("Item: ${cleanForShare(result.sanitizedTitle)}")
            appendLine("Type: ${result.contentType.name.replace('_', ' ')}")
            appendLine("Assessment: ${result.assessment.name.replace('_', ' ')}")
            if (result.threatCategories.isNotEmpty()) {
                appendLine("Potential Threat: ${result.threatCategories.joinToString(", ") { cleanForShare(it) }}")
            }
            appendLine()
            appendLine("Summary: ${cleanForShare(result.summary)}")
            if (result.observedIndicators.isNotEmpty()) {
                appendLine()
                appendLine("Observed Indicators:")
                result.observedIndicators.forEach { appendLine("- ${cleanForShare(it)}") }
            }
            if (result.recommendedActions.isNotEmpty()) {
                appendLine()
                appendLine("Recommended Actions:")
                result.recommendedActions.forEachIndexed { idx, action ->
                    appendLine("${idx + 1}. ${cleanForShare(action)}")
                }
            }
            appendLine()
            appendLine(
                if (maskContactIdentifiers) {
                    "Note: Sensitive secrets and personal contact identifiers are masked. Check before you trust."
                } else {
                    "Note: Passwords, OTPs, PINs, tokens, and ID secrets are always masked. Check before you trust."
                }
            )
        }
    }

    fun openOfficialUrl(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // No browser installed
        }
    }

    fun dialHelpline(context: Context, number: String) {
        try {
            val intent = Intent(Intent.ACTION_DIAL, "tel:$number".toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Dialer unavailable
        }
    }

    fun openAppSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Settings unavailable
        }
    }
}

class LrTtsHelper(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = (status == TextToSpeech.SUCCESS)
            }
        } catch (_: Exception) {
            ready = false
        }
    }

    fun speak(text: String, language: AppLanguage) {
        val engine = tts ?: return
        if (!ready) return
        val locale = when (language) {
            AppLanguage.ENGLISH -> Locale("en", "IN")
            AppLanguage.HINDI -> Locale("hi", "IN")
            AppLanguage.TELUGU -> Locale("te", "IN")
        }
        try {
            engine.language = locale
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lr_guidance")
        } catch (_: Exception) {
            // Ignore TTS failure
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
    }
}
