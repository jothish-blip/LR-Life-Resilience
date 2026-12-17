package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import java.net.URI
import java.util.UUID

object UrlAnalyzer {

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd",
        "buff.ly", "cutt.ly", "rb.gy", "shorturl.at", "tiny.cc", "rebrand.ly"
    )

    private val knownBrands = listOf(
        "sbi" to listOf("onlinesbi.sbi", "sbi.co.in", "bank.sbi"),
        "hdfc" to listOf("hdfcbank.com"),
        "icici" to listOf("icicibank.com"),
        "axis" to listOf("axisbank.com"),
        "kotak" to listOf("kotak.com"),
        "paytm" to listOf("paytm.com"),
        "phonepe" to listOf("phonepe.com"),
        "google" to listOf("google.com", "google.co.in"),
        "amazon" to listOf("amazon.in", "amazon.com"),
        "flipkart" to listOf("flipkart.com"),
        "uidai" to listOf("uidai.gov.in"),
        "aadhaar" to listOf("uidai.gov.in"),
        "incometax" to listOf("incometax.gov.in"),
        "epfo" to listOf("epfindia.gov.in"),
        "indiapost" to listOf("indiapost.gov.in"),
        "irctc" to listOf("irctc.co.in"),
        "whatsapp" to listOf("whatsapp.com")
    )

    private val riskyDownloadExtensions = listOf(
        ".apk", ".exe", ".bat", ".cmd", ".scr", ".msi", ".vbs", ".ps1", ".jar", ".dex"
    )

    private val suspiciousTlds = setOf(
        "xyz", "top", "buzz", "click", "tk", "ml", "ga", "cf", "gq", "icu", "cam", "work", "support"
    )

    fun analyze(
        rawUrl: String,
        isOffline: Boolean,
        externalReputationConfigured: Boolean = false
    ): AnalysisResult {
        val cleaned = InputSanitizer.sanitizeInput(rawUrl, maxLength = 2048).trim()
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        if (cleaned.isEmpty()) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.URL,
                sanitizedTitle = "Empty URL",
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = emptyList(),
                summary = "No website address was provided to inspect.",
                whyItMatters = "A valid link is needed to check the domain name and warning signs.",
                observedIndicators = emptyList(),
                inferredIndicators = emptyList(),
                recommendedActions = listOf("Paste or type the full link you want LR to inspect."),
                verificationSteps = listOf("Check the official website directly from a trusted bookmark or search."),
                limitations = listOf("No URL input provided."),
                evidenceSources = listOf("LR local URL syntax parser"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val normalized = if (!cleaned.contains("://")) "https://$cleaned" else cleaned
        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            null
        }

        val rawHost = uri?.host ?: uri?.rawAuthority?.substringAfterLast("@")?.substringBefore(":")
        val host = rawHost?.lowercase()?.trimEnd('.')
        val scheme = uri?.scheme?.lowercase()
        val userInfo = uri?.rawUserInfo
        val path = uri?.rawPath.orEmpty().lowercase()
        val query = uri?.rawQuery.orEmpty().lowercase()

        if (uri == null || host.isNullOrBlank() || (!host.contains(".") && host != "localhost")) {
            return AnalysisResult(
                analysisId = id,
                contentType = AnalysisType.URL,
                sanitizedTitle = SensitiveDataRedactor.makeSanitizedTitle(cleaned),
                assessment = AssessmentLevel.INSUFFICIENT_INFORMATION,
                threatCategories = listOf("Invalid or incomplete link"),
                summary = "This text does not form a valid web address with a domain name.",
                whyItMatters = "Malformed links can hide redirects or fail to point to a real organization.",
                observedIndicators = listOf("Could not extract a valid domain name from input."),
                inferredIndicators = emptyList(),
                recommendedActions = listOf(
                    "Do not open or forward this link.",
                    "Ask the sender what official website they are referring to and visit it independently."
                ),
                verificationSteps = listOf("Compare the address carefully against the organization's official website."),
                limitations = listOf("Malformed URL syntax prevented full domain inspection."),
                evidenceSources = listOf("LR local URL syntax validator"),
                processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
                analysisTimestamp = now
            )
        }

        val observed = mutableListOf<String>()
        val inferred = mutableListOf<String>()
        val categories = mutableListOf<String>()
        var highRiskCount = 0
        var mediumRiskCount = 0

        observed.add("Extracted domain: $host")
        if (scheme == "http") {
            observed.add("Uses unencrypted HTTP instead of HTTPS.")
            mediumRiskCount++
        } else if (scheme == "https") {
            observed.add("Uses HTTPS encryption (note: scammers also use HTTPS on fake websites).")
        } else if (scheme != null && scheme !in setOf("http", "https")) {
            observed.add("Uses non-standard URL scheme ($scheme).")
            mediumRiskCount++
        }

        // Localhost / private network host check
        val isLocalOrInternal = host == "localhost" ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.startsWith("127.") ||
            host.startsWith("10.") ||
            host.startsWith("192.168.") ||
            host.startsWith("169.254.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
        if (isLocalOrInternal) {
            observed.add("Points to a local or private internal network address ($host).")
            categories.add("Local / internal network link")
            highRiskCount++
        }

        // Raw IP address check
        val isIpv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host)
        val isIpv6 = host.contains(":") || normalized.contains("[")
        if (isIpv4 || isIpv6) {
            observed.add("Uses a raw IP address ($host) instead of a registered organization domain.")
            categories.add("Suspicious IP-based link")
            highRiskCount++
        }

        // Embedded credentials
        if (!userInfo.isNullOrBlank()) {
            observed.add("Contains embedded credentials or '@' userinfo before the domain, a classic deception trick.")
            categories.add("Deceptive URL structure")
            highRiskCount++
        }

        // Punycode / Non-ASCII homoglyph check strictly on hostname labels (never trigger on localized path/query)
        val hasNonAsciiHost = host.any { it.code > 127 }
        if (host.startsWith("xn--") || host.contains(".xn--") || hasNonAsciiHost) {
            observed.add("Domain host contains internationalized (Punycode or lookalike Unicode) characters that can mimic familiar brand names.")
            categories.add("Lookalike domain (IDN homograph)")
            highRiskCount++
        }

        // Risky file download extension
        val matchedExt = riskyDownloadExtensions.firstOrNull { path.endsWith(it) }
        if (matchedExt != null) {
            observed.add("Points directly to a downloadable executable or installer file ($matchedExt).")
            categories.add("Suspicious file download")
            highRiskCount++
        }

        // URL shortener
        if (shorteners.contains(host)) {
            observed.add("Uses a link shortener ($host), which hides the true destination website.")
            inferred.add("Shortened links can redirect to phishing pages or malicious downloads.")
            categories.add("Hidden destination (shortened link)")
            mediumRiskCount++
        }

        // Excessive subdomains or hyphens
        val labels = host.split(".")
        val tld = labels.lastOrNull().orEmpty()
        if (labels.size >= 4) {
            observed.add("Contains unusually deep subdomains (${labels.size} levels): $host.")
            mediumRiskCount++
        }
        if (host.count { it == '-' } >= 2) {
            observed.add("Domain contains multiple hyphens, which is common in lookalike scam domains.")
            mediumRiskCount++
        }
        if (suspiciousTlds.contains(tld)) {
            observed.add("Uses a top-level domain (.$tld) frequently seen in temporary phishing campaigns.")
            mediumRiskCount++
        }

        // Brand impersonation check
        for ((brand, officialDomains) in knownBrands) {
            if (host.contains(brand)) {
                val isOfficial = officialDomains.any { official ->
                    host == official || host.endsWith(".$official")
                }
                if (!isOfficial) {
                    observed.add("Domain mentions '$brand' but does not match official domain(s): ${officialDomains.joinToString(", ")}.")
                    inferred.add("Possible brand impersonation targeting $brand users.")
                    categories.add("Brand impersonation")
                    highRiskCount++
                }
            }
        }

        // Obfuscated encoding or suspicious query params
        val percentCount = Regex("%[0-9a-fA-F]{2}").findAll(normalized).count()
        if (percentCount >= 4) {
            observed.add("Contains heavy URL encoding ($percentCount encoded sequences) that can obscure parameters.")
            mediumRiskCount++
        }
        if (query.contains("redirect=") || query.contains("url=http") || query.contains("next=http")) {
            observed.add("Contains an open-redirect style parameter pointing to another URL.")
            mediumRiskCount++
        }
        if (listOf("kyc", "verify", "update-pan", "reward", "claim", "refund", "login-bank").any {
                host.contains(it) || path.contains(it)
            }
        ) {
            inferred.add("Link path or domain uses urgent account/KYC/reward wording common in phishing.")
            mediumRiskCount++
        }

        val assessment = when {
            highRiskCount > 0 || mediumRiskCount >= 3 -> AssessmentLevel.HIGH_RISK
            mediumRiskCount >= 1 -> AssessmentLevel.POTENTIAL_RISK
            else -> AssessmentLevel.NO_OBVIOUS_RISK
        }

        val summary = when (assessment) {
            AssessmentLevel.HIGH_RISK -> "This link shows strong technical or impersonation warning signs. Do not open it."
            AssessmentLevel.POTENTIAL_RISK -> "This link has unusual patterns or hides its real destination. Verify before opening."
            else -> "No obvious structural warning signs were detected in this link, though a live website could still be unsafe."
        }

        val actions = when (assessment) {
            AssessmentLevel.HIGH_RISK -> listOf(
                "Do not tap or open this link in your browser.",
                "Do not download any APK or file from this address.",
                "If this claims to be from your bank or a service, open their official app or type their known website manually."
            )
            AssessmentLevel.POTENTIAL_RISK -> listOf(
                "Avoid opening this link until you confirm who sent it and why.",
                "Visit the official website independently instead of tapping the link."
            )
            else -> listOf(
                "Even if the address looks normal, check the sender before entering any personal or payment details.",
                "Never enter an OTP, password, or UPI PIN on a page reached from an unexpected message."
            )
        }

        val limitations = mutableListOf(
            "LR never automatically visits or loads untrusted websites.",
            "HTTPS indicates encrypted transit only; it does not prove a website is genuine."
        )
        if (!externalReputationConfigured) {
            limitations.add("External threat-intelligence reputation lookup is not configured; domain age and live blocklist status could not be checked.")
        } else if (isOffline) {
            limitations.add("Device is offline; live reputation checks were skipped.")
        }

        val sanitizedUri = SensitiveDataRedactor.redactForPolicy(
            input = normalized,
            policy = SanitizationPolicy.LOCAL_PERSISTENCE
        ).sanitizedText

        return AnalysisResult(
            analysisId = id,
            contentType = AnalysisType.URL,
            sanitizedTitle = host,
            assessment = assessment,
            threatCategories = if (categories.isEmpty() && assessment != AssessmentLevel.NO_OBVIOUS_RISK) {
                listOf("Suspicious link patterns")
            } else {
                categories.distinct()
            },
            summary = summary,
            whyItMatters = "Attackers use lookalike domains, link shorteners, and fake login pages to steal passwords, OTPs, and banking access.",
            observedIndicators = observed,
            inferredIndicators = inferred,
            recommendedActions = actions,
            verificationSteps = listOf(
                "Check the exact domain immediately before the first '/' (here: $host).",
                "Compare it letter-by-letter with the official website listed on your bank card or official app."
            ),
            limitations = limitations,
            evidenceSources = listOf("LR deterministic URL & lookalike inspector"),
            extractedArtifacts = listOf("Domain: $host", "Scheme: ${scheme ?: "unknown"}"),
            technicalDetails = "Normalized URI: $sanitizedUri\nHost labels: ${labels.joinToString(" . ")}\nPath: ${SensitiveDataRedactor.redactForPolicy(path.ifBlank { "/" }, SanitizationPolicy.LOCAL_PERSISTENCE).sanitizedText}",
            processingMode = if (isOffline) ProcessingMode.LOCAL_OFFLINE else ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = now
        )
    }
}
