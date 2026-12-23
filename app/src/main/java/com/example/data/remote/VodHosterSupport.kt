package com.example.data.remote

import java.util.Locale
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class BrowserTaskRequest(
    val url: String,
    val taskType: String = "webview",
    val headers: Map<String, String> = emptyMap(),
    val userAgent: String? = null,
    val interactive: Boolean = false,
    val timeoutMs: Long = 15_000L,
    val title: String = "",
    val subtitle: String = ""
)

data class BrowserTaskOutcome(
    val completed: Boolean,
    val finalUrl: String = "",
    val capturedTarget: ResolvedPlayTarget? = null,
    val cookies: String? = null,
    val error: String? = null
)

/**
 * Abstraction for resolving heavily obfuscated or JS/Cloudflare-gated hoster embed URLs
 * and executing mHub Powers browser/captcha tasks using a real browser engine.
 */
interface HosterBrowserSniffer {
    suspend fun sniffStream(
        embedUrl: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 11_000L
    ): ResolvedPlayTarget?

    suspend fun executeBrowserTask(request: BrowserTaskRequest): BrowserTaskOutcome {
        val target = sniffStream(
            embedUrl = request.url,
            headers = request.headers,
            timeoutMs = request.timeoutMs
        )
        return if (target != null) {
            BrowserTaskOutcome(
                completed = true,
                finalUrl = target.url,
                capturedTarget = target,
                cookies = target.headers["Cookie"]
            )
        } else {
            BrowserTaskOutcome(
                completed = false,
                finalUrl = request.url,
                error = "no_stream_captured"
            )
        }
    }
}

/**
 * Lightweight, bounded, thread-safe in-memory RFC CookieJar so multi-step hoster extractions
 * (e.g., dood.* /e/... -> /pass_md5/..., FileMoon, Cloudflare session cookies) retain cookies
 * across redirects and XHR requests, and can export cookies to ExoPlayer / VLC / DownloadManager.
 */
class InMemorySessionCookieJar : CookieJar {
    private val lock = Any()
    private val store = LinkedHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            pruneExpiredLocked(now)
            val key = url.host.lowercase(Locale.US)
            val bucket = store.getOrPut(key) { mutableListOf() }
            for (incoming in cookies) {
                bucket.removeAll { existing ->
                    existing.name == incoming.name &&
                        existing.domain.equals(incoming.domain, ignoreCase = true) &&
                        existing.path == incoming.path
                }
                if (incoming.expiresAt > now) {
                    bucket.add(incoming)
                }
            }
            if (bucket.size > MAX_COOKIES_PER_HOST) {
                val excess = bucket.size - MAX_COOKIES_PER_HOST
                repeat(excess) { bucket.removeAt(0) }
            }
            while (store.size > MAX_STORED_HOSTS) {
                val eldestKey = store.keys.firstOrNull() ?: break
                store.remove(eldestKey)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            pruneExpiredLocked(now)
            val matched = mutableListOf<Cookie>()
            for ((_, hostCookies) in store) {
                for (cookie in hostCookies) {
                    if (cookie.expiresAt > now && cookie.matches(url)) {
                        matched.add(cookie)
                    }
                }
            }
            return matched
        }
    }

    fun buildCookieHeader(urlString: String): String? {
        val httpUrl = urlString.toHttpUrlOrNull() ?: return null
        val cookies = loadForRequest(httpUrl)
        if (cookies.isEmpty()) return null
        return cookies
            .distinctBy { it.name }
            .joinToString("; ") { "${it.name}=${it.value}" }
            .takeIf { it.isNotBlank() }
    }

    fun clear() {
        synchronized(lock) {
            store.clear()
        }
    }

    private fun pruneExpiredLocked(now: Long) {
        val iter = store.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            entry.value.removeAll { it.expiresAt <= now }
            if (entry.value.isEmpty()) {
                iter.remove()
            }
        }
    }

    companion object {
        private const val MAX_STORED_HOSTS = 128
        private const val MAX_COOKIES_PER_HOST = 32

        val sharedInstance: InMemorySessionCookieJar by lazy {
            InMemorySessionCookieJar()
        }
    }
}

object VodHosterDiagnostics {

    val ACTIVE_VOE_MIRROR_HOSTS = listOf(
        "susanexpectcare.com",
        "arianathankspecial.com",
        "shannoncoldalready.com",
        "shanelocaldog.com",
        "ashleyhardat.com",
        "jamespatterncamera.com",
        "derricknationtop.com",
        "claireguessthousand.com",
        "megankiddifference.com",
        "teresapoliticallearn.com",
        "jeremyparticipantanything.com",
        "jamesbornmain.com",
        "katherineschoolphone.com",
        "johnfullwonder.com",
        "eugenemakedraw.com",
        "tracylocalschool.com",
        "stevenfamilyedge.com",
        "jessicachoosemake.com",
        "matthewhotelscience.com",
        "caseyimpactstation.com",
        "ellenpoliticalfollow.com"
    )

    private val VOE_HOST_KEYWORDS = listOf(
        "voe.", "jilliandescribe", "mikaylaarealike", "maxfinishseveral", "chuckle-tube",
        "christopheruntilpoint", "thomaswhyfriend", "christophertoauto",
        "susanexpectcare", "arianathankspecial", "shannoncoldalready", "shanelocaldog",
        "ashleyhardat", "jamespatterncamera", "derricknationtop", "claireguessthousand",
        "megankiddifference", "teresapoliticallearn", "jeremyparticipantanything",
        "jamesbornmain", "katherineschoolphone", "johnfullwonder", "eugenemakedraw",
        "tracylocalschool", "stevenfamilyedge", "jessicachoosemake", "matthewhotelscience",
        "caseyimpactstation", "ellenpoliticalfollow"
    )

    val KNOWN_HOSTER_KEYWORDS = VOE_HOST_KEYWORDS + listOf(
        "gxplayer", "vidoza", "videzz", "streamtape", "mixdrop", "filemoon", "streamwish",
        "vidmoly", "supervideo", "dropload", "dood", "ds2play", "d000d", "d0000d",
        "do7go", "myvidplay", "vidply", "vixsrc", "vixcloud", "kinoger.re",
        "kinoger.be", "kinoger.pw", "luluvdo", "vidhide", "filelions", "savefiles",
        "goodstream", "speedfiles", "uqload", "streamlare", "guccihide", "vtube"
    )

    val NOISE_DOMAIN_KEYWORDS = listOf(
        "google", "doubleclick", "facebook", "twitter", "disqus", "hcaptcha",
        "recaptcha", "analytics", "googletagmanager", "t.me", "discord",
        "adservice", "adsystem", "popads", "popcash", "propellerads", "exoclick",
        "juicyads", "trafficjunky", "histats", "yandex", "mc.yandex", "acscdn",
        "onclickalgo", "syndication", "youtube.com", "youtube-nocookie.com", "youtu.be"
    )

    private val DECOY_MEDIA_KEYWORDS = listOf(
        "bigbuckbunny", "big_buck_bunny", "test-videos.co.uk",
        "gtv-videos-bucket/sample", "w3schools.com/html/mov_bbb"
    )

    private val NON_MEDIA_ASSET_EXTENSIONS = listOf(
        ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg",
        ".ico", ".woff", ".woff2", ".ttf", ".eot", ".otf", ".vtt", ".srt", ".ass"
    )

    private val VOE_EMBED_CODE_REGEX = Regex(
        """^/(?:e/|d/)?([A-Za-z0-9_-]{6,24})/?$""",
        RegexOption.IGNORE_CASE
    )

    fun isVoeFamilyUrl(url: String, fallbackName: String = ""): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase(Locale.US).orEmpty()
        val lowerFallback = fallbackName.lowercase(Locale.US)
        return host == "voe.sx" ||
            host == "voe.la" ||
            VOE_HOST_KEYWORDS.any { host.contains(it) } ||
            lowerFallback.contains("voe")
    }

    fun extractVoeMediaCode(url: String, fallbackName: String = ""): String? {
        if (!isVoeFamilyUrl(url, fallbackName)) return null
        val parsed = url.toHttpUrlOrNull() ?: return null
        val match = VOE_EMBED_CODE_REGEX.find(parsed.encodedPath) ?: return null
        val code = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (code.isEmpty() ||
            code.equals("js", ignoreCase = true) ||
            code.equals("css", ignoreCase = true) ||
            code.equals("cache", ignoreCase = true) ||
            code.equals("engine", ignoreCase = true)
        ) {
            return null
        }
        return code
    }

    fun isDecoyMediaUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return DECOY_MEDIA_KEYWORDS.any { lower.contains(it) }
    }

    fun deriveHosterLabel(url: String, fallbackName: String = ""): String {
        val host = url.toHttpUrlOrNull()?.host?.lowercase(Locale.US).orEmpty()
        val lowerUrl = url.lowercase(Locale.US)
        val combined = "$host ${fallbackName.lowercase(Locale.US)}"
        return when {
            isVoeFamilyUrl(url, fallbackName) -> "VOE"
            host.contains("gxplayer") || combined.contains("gxplayer") -> "GXPlayer"
            host.contains("dood") || host.contains("ds2play") || host.contains("d000d") ||
                host.contains("d0000d") || host.contains("do7go") || host.contains("myvidplay") ||
                host.contains("vidply") || combined.contains("dood") -> "DoodStream"
            host.contains("vidoza") || host.contains("videzz") -> "Vidoza"
            host.contains("streamtape") || host.contains("tapeads") -> "Streamtape"
            host.contains("filemoon") -> "FileMoon"
            host.contains("supervideo") -> "SuperVideo"
            host.contains("dropload") -> "DropLoad"
            host.contains("mixdrop") -> "Mixdrop"
            host.contains("vidmoly") -> "Vidmoly"
            host.contains("streamwish") -> "StreamWish"
            host.contains("kinoger") -> "KinoGer"
            host.contains("vix") -> "VixCloud"
            host.contains("vidsrc") || host.contains("cloudnestra") -> "VidSrc"
            host.contains("luluvdo") -> "LuluVdo"
            host.contains("vidhide") || host.contains("guccihide") -> "VidHide"
            host.contains("filelions") -> "FileLions"
            host.contains("uqload") -> "Uqload"
            host.contains("streamlare") -> "Streamlare"
            isDirectMediaOrPlaylistUrl(lowerUrl) -> "Direktstream"
            else -> host.substringBeforeLast('.').ifBlank { "Server" }.replaceFirstChar { it.uppercase() }
        }
    }

    fun isKnownHosterUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return KNOWN_HOSTER_KEYWORDS.any { lower.contains(it) }
    }

    fun looksLikeHosterEmbedUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (isNoiseUrl(lower)) return false
        if (isKnownHosterUrl(lower)) return true
        val pathAndQuery = lower.substringAfter("://").substringAfter("/", "")
        return pathAndQuery.startsWith("e/") ||
            pathAndQuery.contains("/e/") ||
            pathAndQuery.contains("/embed") ||
            pathAndQuery.contains("/player") ||
            pathAndQuery.startsWith("watch?v=") ||
            pathAndQuery.contains("/watch?v=") ||
            pathAndQuery.contains("/rcp/") ||
            pathAndQuery.contains("/prorcp/") ||
            pathAndQuery.contains("/redirect") ||
            pathAndQuery.contains("/out/")
    }

    private val AD_TRACKER_ONLY_KEYWORDS = listOf(
        "doubleclick", "adservice", "adsystem", "popads", "popcash", "propellerads",
        "exoclick", "juicyads", "trafficjunky", "histats", "mc.yandex", "acscdn",
        "onclickalgo", "syndication"
    )

    fun isNoiseUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return NOISE_DOMAIN_KEYWORDS.any { lower.contains(it) }
    }

    fun isInteractiveChallengeAdNoise(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return AD_TRACKER_ONLY_KEYWORDS.any { lower.contains(it) }
    }

    fun isDirectMediaOrPlaylistUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val clean = lower.substringBefore('?').substringBefore('#')
        return clean.endsWith(".m3u8") ||
            clean.endsWith(".mp4") ||
            clean.endsWith(".mkv") ||
            clean.endsWith(".webm") ||
            clean.endsWith(".mpd") ||
            clean.endsWith(".ts") ||
            lower.contains(".m3u8") ||
            (clean.endsWith("master.txt") && clean.contains("/m3u8/")) ||
            lower.contains("vixcloud.") && clean.contains("/playlist/")
    }

    fun isSniffableMediaUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (isNoiseUrl(lower) || isDecoyMediaUrl(lower)) return false
        val clean = lower.substringBefore('?').substringBefore('#')
        if (NON_MEDIA_ASSET_EXTENSIONS.any { clean.endsWith(it) }) return false
        if (clean.endsWith(".m3u8") ||
            clean.endsWith(".mp4") ||
            clean.endsWith(".mpd") ||
            clean.endsWith(".mkv") ||
            clean.endsWith(".webm") ||
            clean.endsWith("master.txt") ||
            clean.endsWith("index.txt")
        ) {
            return true
        }
        return lower.contains(".m3u8?") ||
            lower.contains(".mp4?") ||
            lower.contains("/hls/") && !clean.endsWith(".ts") ||
            (lower.contains("vixcloud.") && clean.contains("/playlist/")) ||
            (lower.contains("dood") && lower.contains("token="))
    }

    fun isLikelyHlsUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val clean = lower.substringBefore('?').substringBefore('#')
        return clean.endsWith(".m3u8") ||
            lower.contains(".m3u8?") ||
            clean.endsWith("master.txt") ||
            clean.endsWith("index.txt") ||
            lower.contains("/hls/") ||
            (lower.contains("vixcloud.") && clean.contains("/playlist/"))
    }
}
