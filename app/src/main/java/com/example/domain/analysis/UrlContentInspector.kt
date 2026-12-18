package com.example.domain.analysis

import com.example.core.security.InputSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL

data class HttpFetchResponse(
    val statusCode: Int,
    val contentType: String?,
    val locationHeader: String?,
    val bodySnippet: String
)

fun interface UrlHttpFetcher {
    suspend fun fetch(url: String, connectTimeoutMs: Int, readTimeoutMs: Int, maxBytes: Int): HttpFetchResponse
}

data class UrlInspectionResult(
    val inspected: Boolean,
    val finalUrl: String? = null,
    val httpStatus: Int? = null,
    val pageTitle: String? = null,
    val observedCues: List<String> = emptyList(),
    val limitationNote: String? = null,
    val ssrfBlockedReason: String? = null
)

/**
 * Bounded, SSRF-safe optional website metadata & cue inspector.
 *
 * Security invariants:
 * - Strictly HTTP/HTTPS only.
 * - Rejects loopback, RFC1918 private, link-local / cloud metadata (169.254.169.254),
 *   CGNAT, multicast, and internal hostnames BEFORE connecting AND on every redirect hop.
 * - Disables automatic redirects (`instanceFollowRedirects = false`) and caps redirect depth at 3.
 * - Caps response body reads at 128 KB and rejects binary / script payloads cleanly.
 * - Never fabricates website inspection when skipped, offline, or blocked.
 */
class UrlContentInspector(
    private val hostResolver: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    private val fetcher: UrlHttpFetcher = DefaultUrlHttpFetcher
) {
    companion object {
        const val MAX_REDIRECTS = 3
        const val MAX_BODY_BYTES = 128 * 1024
        const val DEFAULT_TIMEOUT_MS = 2_500L

        private val reservedDocDomains = setOf(
            "example.com", "example.org", "example.net", "localhost"
        )
        private val reservedDocSuffixes = setOf(
            ".example.com", ".example.org", ".example.net", ".example", ".invalid", ".test", ".localhost"
        )

        fun isReservedOrTestHost(host: String): Boolean {
            val clean = host.lowercase().trimEnd('.')
            return clean in reservedDocDomains || reservedDocSuffixes.any { clean.endsWith(it) }
        }

        fun isSafePublicIpAddress(addr: InetAddress): Boolean {
            if (addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
            ) {
                return false
            }
            if (addr is Inet4Address) {
                val b = addr.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8, 169.254.0.0/16,
                // 172.16.0.0/12, 192.0.0.0/24, 192.168.0.0/16, 198.18.0.0/15, 224.0.0.0+
                if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) return false
                if (b0 == 100 && b1 in 64..127) return false
                if (b0 == 169 && b1 == 254) return false
                if (b0 == 172 && b1 in 16..31) return false
                if (b0 == 192 && (b1 == 168 || b1 == 0)) return false
                if (b0 == 198 && (b1 == 18 || b1 == 19)) return false
            } else if (addr is Inet6Address) {
                val b0 = addr.address[0].toInt() and 0xFF
                // ULA fc00::/7 or link-local fe80::/10
                if ((b0 and 0xFE) == 0xFC) return false
                if (b0 == 0xFE && (addr.address[1].toInt() and 0xC0) == 0x80) return false
            }
            return true
        }
    }

    fun validateUrlTarget(rawUrl: String): Pair<URI?, String?> {
        val uri = try {
            URI(rawUrl.trim())
        } catch (_: Exception) {
            return null to "Malformed URL syntax."
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return null to "Only HTTP/HTTPS schemes can be inspected safely."
        }
        val host = uri.host?.lowercase()?.trimEnd('.')
        if (host.isNullOrBlank()) {
            return null to "Missing target host."
        }
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) {
            return null to "Blocked internal/local hostname ($host) under SSRF protection."
        }
        if (!uri.rawUserInfo.isNullOrBlank()) {
            return null to "Blocked URL containing embedded userinfo credentials."
        }
        return try {
            val resolved = hostResolver(host)
            if (resolved.isEmpty()) {
                null to "Domain did not resolve to any public address."
            } else if (resolved.any { !isSafePublicIpAddress(it) }) {
                null to "Blocked non-public/loopback/metadata IP target under SSRF policy."
            } else {
                uri to null
            }
        } catch (_: Exception) {
            null to "Domain could not be resolved cleanly."
        }
    }

    suspend fun inspect(rawUrl: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): UrlInspectionResult {
        val normalized = if (!rawUrl.contains("://")) "https://$rawUrl" else rawUrl.trim()
        val initialHost = runCatching { URI(normalized).host?.lowercase() }.getOrNull().orEmpty()
        if (initialHost.isBlank() || isReservedOrTestHost(initialHost)) {
            return UrlInspectionResult(
                inspected = false,
                limitationNote = "Live webpage inspection skipped for reserved/non-routable host."
            )
        }

        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(timeoutMs) {
                var currentUrl = normalized
                var redirects = 0
                val cues = mutableListOf<String>()

                while (redirects <= MAX_REDIRECTS) {
                    val (validUri, blockReason) = validateUrlTarget(currentUrl)
                    if (validUri == null) {
                        return@withTimeoutOrNull UrlInspectionResult(
                            inspected = false,
                            finalUrl = currentUrl,
                            observedCues = cues,
                            ssrfBlockedReason = blockReason,
                            limitationNote = blockReason ?: "Remote webpage inspection blocked by safety policy."
                        )
                    }

                    val resp = try {
                        fetcher.fetch(
                            url = validUri.toASCIIString(),
                            connectTimeoutMs = 1_500,
                            readTimeoutMs = 2_000,
                            maxBytes = MAX_BODY_BYTES
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        return@withTimeoutOrNull UrlInspectionResult(
                            inspected = false,
                            finalUrl = validUri.host,
                            observedCues = cues,
                            limitationNote = "Live webpage could not be reached (${e.javaClass.simpleName})."
                        )
                    }

                    if (resp.statusCode in 300..399 && !resp.locationHeader.isNullOrBlank()) {
                        redirects++
                        val resolvedNext = runCatching {
                            validUri.resolve(resp.locationHeader).toASCIIString()
                        }.getOrNull()
                        if (resolvedNext.isNullOrBlank()) {
                            return@withTimeoutOrNull UrlInspectionResult(
                                inspected = false,
                                httpStatus = resp.statusCode,
                                observedCues = cues,
                                limitationNote = "Invalid redirect target encountered during safe inspection."
                            )
                        }
                        val nextHost = runCatching { URI(resolvedNext).host }.getOrNull().orEmpty()
                        if (nextHost.isNotBlank() && !nextHost.equals(validUri.host, ignoreCase = true)) {
                            cues.add("Redirects to external domain: $nextHost")
                        }
                        currentUrl = resolvedNext
                        continue
                    }

                    if (resp.statusCode !in 200..299) {
                        return@withTimeoutOrNull UrlInspectionResult(
                            inspected = false,
                            finalUrl = validUri.host,
                            httpStatus = resp.statusCode,
                            observedCues = cues,
                            limitationNote = "Server returned HTTP ${resp.statusCode}; webpage content was not analyzed."
                        )
                    }

                    val ct = resp.contentType.orEmpty().lowercase()
                    if (ct.isNotBlank() && !ct.contains("text/html") && !ct.contains("text/plain") && !ct.contains("xhtml")) {
                        if (ct.contains("android.package-archive")) {
                            cues.add("Server responded with an Android APK installer content type.")
                        }
                        return@withTimeoutOrNull UrlInspectionResult(
                            inspected = false,
                            finalUrl = validUri.host,
                            httpStatus = resp.statusCode,
                            observedCues = cues,
                            limitationNote = "Non-HTML response ($ct) was not downloaded or executed."
                        )
                    }

                    val html = resp.bodySnippet
                    val title = extractHtmlTitle(html)
                    if (!title.isNullOrBlank()) {
                        cues.add("Page title observed: \"$title\"")
                    }
                    val lowerHtml = html.lowercase()
                    if (lowerHtml.contains("<input") && (lowerHtml.contains("type=\"password\"") || lowerHtml.contains("type='password'"))) {
                        cues.add("Page contains a password input field.")
                    }
                    if (lowerHtml.contains("<form") && listOf("otp", "mpin", "upi pin", "cvv", "aadhaar", "pan card").any { lowerHtml.contains(it) }) {
                        cues.add("Page HTML asks for sensitive banking/OTP/identity inputs (KYC/credential cue).")
                    }
                    if (lowerHtml.contains(".apk\"") || lowerHtml.contains(".apk'")) {
                        cues.add("Page links to a downloadable .apk package.")
                    }

                    return@withTimeoutOrNull UrlInspectionResult(
                        inspected = true,
                        finalUrl = validUri.host,
                        httpStatus = resp.statusCode,
                        pageTitle = title,
                        observedCues = cues.distinct()
                    )
                }

                UrlInspectionResult(
                    inspected = false,
                    observedCues = cues,
                    limitationNote = "Stopped after $MAX_REDIRECTS redirects under safety limits."
                )
            } ?: UrlInspectionResult(
                inspected = false,
                limitationNote = "Safe live webpage inspection timed out within ${(timeoutMs / 1000.0)}s budget."
            )
        }
    }

    private fun extractHtmlTitle(html: String): String? {
        val match = Regex("(?is)<title[^>]*>(.*?)</title>").find(html) ?: return null
        val raw = match.groupValues.getOrNull(1).orEmpty()
        return InputSanitizer.sanitizeInput(raw.replace(Regex("\\s+"), " "), 120).takeIf { it.isNotBlank() }
    }
}

private object DefaultUrlHttpFetcher : UrlHttpFetcher {
    override suspend fun fetch(
        url: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxBytes: Int
    ): HttpFetchResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("User-Agent", "LR-Safety-Inspector/1.0")
            setRequestProperty("Accept", "text/html,text/plain;q=0.9")
        }
        return try {
            val status = conn.responseCode
            val contentType = conn.contentType
            val location = conn.getHeaderField("Location")
            val body = if (status in 200..299) {
                val stream = conn.inputStream
                val buf = ByteArray(maxBytes)
                var total = 0
                while (total < maxBytes) {
                    val read = stream.read(buf, total, maxBytes - total)
                    if (read <= 0) break
                    total += read
                }
                String(buf, 0, total, Charsets.UTF_8)
            } else {
                ""
            }
            HttpFetchResponse(
                statusCode = status,
                contentType = contentType,
                locationHeader = location,
                bodySnippet = body
            )
        } finally {
            conn.disconnect()
        }
    }
}
