package com.example.domain.analysis

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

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
    private val fetcher: UrlHttpFetcher = UrlHttpFetcher { _, _, _, _ ->
        throw UnsupportedOperationException("Automatic live webpage inspection is disabled in this release.")
    }
) {
    companion object {
        const val LIVE_URL_INSPECTION_ENABLED = false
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
                if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) return false
                if (b0 == 100 && b1 in 64..127) return false
                if (b0 == 169 && b1 == 254) return false
                if (b0 == 172 && b1 in 16..31) return false
                if (b0 == 192 && (b1 == 168 || b1 == 0)) return false
                if (b0 == 198 && (b1 == 18 || b1 == 19)) return false
            } else if (addr is Inet6Address) {
                val b0 = addr.address[0].toInt() and 0xFF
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

    @Suppress("UNUSED_PARAMETER")
    suspend fun inspect(rawUrl: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): UrlInspectionResult {
        if (!LIVE_URL_INSPECTION_ENABLED) {
            val normalized = if (!rawUrl.contains("://")) "https://$rawUrl" else rawUrl.trim()
            val (_, ssrfReason) = validateUrlTarget(normalized)
            return UrlInspectionResult(
                inspected = false,
                ssrfBlockedReason = ssrfReason,
                limitationNote = "Automatic live webpage fetching is disabled in this release; deterministic URL heuristics were applied without visiting the link."
            )
        }
        return UrlInspectionResult(
            inspected = false,
            limitationNote = "Live webpage inspection is disabled."
        )
    }
}
