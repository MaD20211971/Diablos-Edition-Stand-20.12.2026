package com.example.data.remote

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.runtime.Immutable
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

@Immutable
data class MhubDeviceInfo(
    val platform: String = "android",
    val formFactor: String = "mobile",
    val isTv: Boolean = false,
    val sdkInt: Int = Build.VERSION.SDK_INT
) {
    companion object {
        fun fromContext(context: Context): MhubDeviceInfo {
            val config = context.resources.configuration
            val uiModeType = config.uiMode and Configuration.UI_MODE_TYPE_MASK
            val isTv = uiModeType == Configuration.UI_MODE_TYPE_TELEVISION
            val formFactor = when {
                isTv -> "tv"
                config.smallestScreenWidthDp >= 600 -> "tablet"
                else -> "mobile"
            }
            return MhubDeviceInfo(
                platform = "android",
                formFactor = formFactor,
                isTv = isTv,
                sdkInt = Build.VERSION.SDK_INT
            )
        }
    }
}

sealed class UrlValidationResult {
    data class Allowed(val httpUrl: HttpUrl) : UrlValidationResult()
    data class Denied(val code: String, val reason: String) : UrlValidationResult()
}

/**
 * Centralized SSRF, origin, scheme, and header security policy for mHub bridges,
 * `client-fetch` delegation, WebView sandboxing, and the local stream proxy.
 */
object MhubNetworkGuard {

    private const val MAX_HEADER_COUNT = 16
    private const val MAX_HEADER_VALUE_LENGTH = 4096
    private const val MAX_HEADER_NAME_LENGTH = 128

    private val ALLOWED_FETCH_METHODS = setOf("GET", "HEAD", "POST")

    private val FORBIDDEN_HEADER_NAMES = setOf(
        "host",
        "connection",
        "keep-alive",
        "content-length",
        "transfer-encoding",
        "te",
        "trailer",
        "upgrade",
        "accept-encoding",
        "cookie",
        "set-cookie",
        "proxy-authenticate",
        "proxy-authorization",
        "proxy-connection",
        "forwarded",
        "x-forwarded-for",
        "x-forwarded-host",
        "x-forwarded-proto",
        "x-real-ip",
        "via"
    )

    private val ALLOWED_FETCH_HEADERS = setOf(
        "accept",
        "accept-language",
        "authorization",
        "cache-control",
        "content-type",
        "if-modified-since",
        "if-none-match",
        "origin",
        "pragma",
        "range",
        "referer",
        "user-agent",
        "x-requested-with"
    )

    private val ALLOWED_STREAM_HEADERS = setOf(
        "accept",
        "accept-language",
        "authorization",
        "cookie",
        "origin",
        "range",
        "referer",
        "user-agent"
    )

    private val BLOCKED_HOST_SUFFIXES = listOf(
        ".localhost",
        ".local",
        ".internal",
        ".arpa",
        ".home.arpa",
        ".lan"
    )

    /**
     * OkHttp [Dns] wrapper that refuses private, loopback, link-local, CGNAT, and multicast IPs
     * to prevent DNS rebinding / SSRF on real network connections.
     */
    val safePublicDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isBlockedHostName(hostname)) {
                throw UnknownHostException("Blocked local or internal host: $hostname")
            }
            val resolved = Dns.SYSTEM.lookup(hostname)
            val safe = resolved.filter { !isBlockedInetAddress(it) }
            if (safe.isEmpty()) {
                throw UnknownHostException("Blocked non-public address resolution for: $hostname")
            }
            return safe.sortedByDescending { it is Inet4Address }
        }
    }

    /**
     * OkHttp interceptor that blocks HTTP redirects targeting private/loopback hosts or non-HTTP(S) schemes.
     */
    fun createSafeRedirectInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (isBlockedHostName(req.url.host) || isBlockedIpLiteral(req.url.host)) {
            throw java.io.IOException("Blocked redirect or request to private/local host: ${req.url.host}")
        }
        chain.proceed(req)
    }

    fun extractOrigin(rawUrl: String?): String? {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return null
        val scheme = parsed.scheme.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return null
        val defaultPort = HttpUrl.defaultPort(scheme)
        val portSuffix = if (parsed.port != defaultPort) ":${parsed.port}" else ""
        return "$scheme://${parsed.host.lowercase(Locale.US)}$portSuffix"
    }

    fun isSameOrigin(urlA: String?, urlB: String?): Boolean {
        val originA = extractOrigin(urlA) ?: return false
        val originB = extractOrigin(urlB) ?: return false
        return originA == originB
    }

    fun validateBridgeFetchUrl(
        rawUrl: String,
        allowedOrigins: Set<String>,
        activePageUrl: String? = null
    ): UrlValidationResult {
        val parsed = rawUrl.trim().toHttpUrlOrNull()
            ?: return UrlValidationResult.Denied("invalid_url", "Malformed URL")
        val scheme = parsed.scheme.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return UrlValidationResult.Denied("invalid_scheme", "Only HTTP(S) URLs are permitted")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return UrlValidationResult.Denied("userinfo_forbidden", "Embedded URL credentials are not permitted")
        }
        if (isBlockedHostName(parsed.host) || isBlockedIpLiteral(parsed.host)) {
            return UrlValidationResult.Denied("local_network_blocked", "Access to local or private networks is denied")
        }

        val targetOrigin = extractOrigin(parsed.toString())
            ?: return UrlValidationResult.Denied("invalid_origin", "Unable to resolve target origin")
        val pageOrigin = extractOrigin(activePageUrl)

        val normalizedAllowed = allowedOrigins.mapNotNull { extractOrigin(it) }.toSet()
        val isExplicitlyAllowed = targetOrigin in normalizedAllowed ||
            (pageOrigin != null && targetOrigin == pageOrigin)

        if (!isExplicitlyAllowed) {
            return UrlValidationResult.Denied(
                "origin_not_allowed",
                "Origin $targetOrigin is not authorized for window.mhub.fetch"
            )
        }

        if (scheme != "https" && targetOrigin != pageOrigin) {
            return UrlValidationResult.Denied(
                "https_required",
                "Cross-origin window.mhub.fetch requires HTTPS"
            )
        }

        return UrlValidationResult.Allowed(parsed)
    }

    fun validatePublicHttpUrl(
        rawUrl: String,
        requireHttps: Boolean = false
    ): UrlValidationResult {
        val parsed = rawUrl.trim().toHttpUrlOrNull()
            ?: return UrlValidationResult.Denied("invalid_url", "Malformed URL")
        val scheme = parsed.scheme.lowercase(Locale.US)
        if (requireHttps && scheme != "https") {
            return UrlValidationResult.Denied("https_required", "Only HTTPS URLs are permitted")
        }
        if (scheme != "http" && scheme != "https") {
            return UrlValidationResult.Denied("invalid_scheme", "Only HTTP(S) URLs are permitted")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return UrlValidationResult.Denied("userinfo_forbidden", "Embedded URL credentials are not permitted")
        }
        if (isBlockedHostName(parsed.host) || isBlockedIpLiteral(parsed.host)) {
            return UrlValidationResult.Denied("local_network_blocked", "Access to local or private networks is denied")
        }
        return UrlValidationResult.Allowed(parsed)
    }

    fun isBlockedLocalOrPrivateUrl(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return true
        val scheme = parsed.scheme.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return true
        return isBlockedHostName(parsed.host) || isBlockedIpLiteral(parsed.host)
    }

    /**
     * Validates proxy `/chunk/{token}?u=...` targets:
     * - Public registered streams may never pivot into loopback/private/LAN targets.
     * - Loopback-registered streams (e.g. local unit test servers) are pinned to the exact same host:port.
     */
    fun isAllowedProxyChunkTarget(registeredStreamUrl: String, chunkUrl: String): Boolean {
        val registeredParsed = registeredStreamUrl.trim().toHttpUrlOrNull() ?: return false
        val chunkParsed = chunkUrl.trim().toHttpUrlOrNull() ?: return false
        val chunkScheme = chunkParsed.scheme.lowercase(Locale.US)
        if (chunkScheme != "http" && chunkScheme != "https") return false

        val registeredIsLocal = isBlockedHostName(registeredParsed.host) || isBlockedIpLiteral(registeredParsed.host)
        if (registeredIsLocal) {
            return registeredParsed.host.equals(chunkParsed.host, ignoreCase = true) &&
                registeredParsed.port == chunkParsed.port
        }
        return !isBlockedHostName(chunkParsed.host) && !isBlockedIpLiteral(chunkParsed.host)
    }

    fun isAllowedFetchMethod(method: String): Boolean {
        return method.trim().uppercase(Locale.US) in ALLOWED_FETCH_METHODS
    }

    fun sanitizeFetchHeaders(rawHeaders: Map<String, String>): Map<String, String> {
        return sanitizeHeadersInternal(rawHeaders, isStreamContext = false)
    }

    fun sanitizeStreamHeaders(rawHeaders: Map<String, String>): Map<String, String> {
        return sanitizeHeadersInternal(rawHeaders, isStreamContext = true)
    }

    private fun sanitizeHeadersInternal(
        rawHeaders: Map<String, String>,
        isStreamContext: Boolean
    ): Map<String, String> {
        if (rawHeaders.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((rawKey, rawVal) in rawHeaders) {
            if (out.size >= MAX_HEADER_COUNT) break
            val key = rawKey.replace("\r", "").replace("\n", "").trim()
            val value = rawVal.replace("\r", "").replace("\n", "").trim()
            if (key.isEmpty() || key.length > MAX_HEADER_NAME_LENGTH || value.isEmpty()) continue
            val lower = key.lowercase(Locale.US)
            val isStreamCookie = isStreamContext && lower == "cookie"
            if (!isStreamCookie && lower in FORBIDDEN_HEADER_NAMES) continue
            if (lower.startsWith("sec-") || lower.startsWith("proxy-") || lower.startsWith("x-forwarded-")) {
                continue
            }
            val permitted = if (isStreamContext) {
                lower in ALLOWED_STREAM_HEADERS
            } else {
                lower in ALLOWED_FETCH_HEADERS || lower.startsWith("x-")
            }
            if (!permitted) continue
            out[key] = value.take(MAX_HEADER_VALUE_LENGTH)
        }
        return out
    }

    internal fun isBlockedHostName(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase(Locale.US).trimEnd('.')
        if (host.isEmpty()) return true
        if (host == "localhost" || host == "ip6-localhost" || host == "ip6-loopback") return true
        if (host == "metadata.google.internal" || host == "169.254.169.254") return true
        return BLOCKED_HOST_SUFFIXES.any { host.endsWith(it) }
    }

    internal fun isBlockedIpLiteral(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']')
        if (host.isEmpty()) return true
        val looksLikeIp = host.all { it in '0'..'9' || it == '.' } || host.contains(':')
        if (!looksLikeIp) return false
        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
        return isBlockedInetAddress(addr)
    }

    internal fun isBlockedInetAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (bytes.size == 4) {
            return isBlockedIpv4Bytes(bytes)
        }
        if (addr is Inet6Address && bytes.size == 16) {
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            val isV4Mapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
                bytes[10] == 0xFF.toByte() &&
                bytes[11] == 0xFF.toByte()
            if (isV4Mapped) {
                val v4 = byteArrayOf(bytes[12], bytes[13], bytes[14], bytes[15])
                return isBlockedIpv4Bytes(v4)
            }
            // Unique Local Address fc00::/7
            val firstByte = bytes[0].toInt() and 0xFF
            if ((firstByte and 0xFE) == 0xFC) return true
            // Link-local fe80::/10
            val secondByte = bytes[1].toInt() and 0xFF
            if (firstByte == 0xFE && (secondByte and 0xC0) == 0x80) return true
        }
        return false
    }

    private fun isBlockedIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when {
            b0 == 0 -> true // 0.0.0.0/8 ("this network")
            b0 == 10 -> true // 10.0.0.0/8 (RFC1918)
            b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 (CGNAT)
            b0 == 127 -> true // 127.0.0.0/8 (Loopback)
            b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 (Link-local / Cloud Metadata)
            b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12 (RFC1918)
            b0 == 192 && b1 == 168 -> true // 192.168.0.0/16 (RFC1918)
            b0 == 192 && b1 == 0 && (bytes[2].toInt() and 0xFF) == 0 -> true // 192.0.0.0/24
            b0 == 198 && (b1 == 18 || b1 == 19) -> true // 198.18.0.0/15 (Benchmarking)
            b0 >= 224 -> true // Multicast & Reserved
            else -> false
        }
    }
}
