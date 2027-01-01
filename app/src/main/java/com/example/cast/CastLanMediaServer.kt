package com.example.cast

import android.content.Context
import android.net.Uri
import com.example.data.remote.InMemorySessionCookieJar
import com.example.data.remote.LocalStreamProxyServer
import com.example.data.remote.MhubNetworkGuard
import com.example.data.remote.StreamValidator
import com.example.domain.model.PlayableStream
import com.example.domain.network.isLocalOfflineMedia
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/**
 * Unified LAN-accessible HTTP media proxy, HLS-to-MPEG-TS DLNA bridge,
 * and Smart-TV HTML5/HLS Web Cast receiver server shared across all 3 app modules.
 */
object CastLanMediaServer {

    private data class RegisteredCastEntry(
        val token: String,
        val sourceUrl: String,
        val headers: Map<String, String>,
        val isLive: Boolean,
        val isLocalOffline: Boolean,
        val isAudioOnly: Boolean,
        val mimeType: String,
        val title: String,
        val subtitle: String,
        val posterUrl: String
    )

    internal data class HlsKeySpec(
        val method: String,
        val keyUri: String?,
        val explicitIv: ByteArray?
    )

    internal data class HlsSegment(
        val url: String,
        val mediaSequence: Long,
        val keySpec: HlsKeySpec?
    )

    internal data class ParsedHlsMediaPlaylist(
        val segments: List<HlsSegment>,
        val targetDurationSec: Int,
        val isEndList: Boolean
    )

    private const val MAX_ENTRIES = 32
    private val HEAD_FALLBACK_CODES = setOf(400, 403, 404, 405, 406, 500, 501, 503)
    private val RANGE_RETRY_CODES = setOf(400, 403, 405, 412, 416, 501)
    private val HLS_ATTR_URI_REGEX = Regex("""URI="([^"]+)"""")
    private val HLS_ATTR_BANDWIDTH_REGEX = Regex("""BANDWIDTH=(\d+)""")
    private val HLS_ATTR_IV_REGEX = Regex("""IV=0[xX]([0-9a-fA-F]+)""")
    private val HLS_ATTR_METHOD_REGEX = Regex("""METHOD=([A-Z0-9-]+)""")

    private val lock = Any()
    private val entries = object : LinkedHashMap<String, RegisteredCastEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RegisteredCastEntry>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentWebEndpoint: CastMediaEndpoint? = null

    @Volatile
    private var webIsPlaying: Boolean = true

    @Volatile
    private var webVolume: Float = 0.85f

    @Volatile
    private var webMuted: Boolean = false

    private val webRevision = AtomicInteger(0)

    private val publicUpstreamClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .dns(MhubNetworkGuard.safePublicDns)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
        .build()

    private val loopbackUpstreamClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val executor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "KoolTvCastLanProxy").apply { isDaemon = true }
    }

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun registerCastStream(
        stream: PlayableStream,
        context: Context? = null,
        targetHost: String? = null,
        posterUrl: String = "",
        isAudioOnly: Boolean = false
    ): CastMediaEndpoint {
        if (context != null) {
            appContext = context.applicationContext
        }
        val port = ensureStarted()
        val lanIp = resolveLanIpv4Address(targetHost) ?: "127.0.0.1"
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        val isLocal = stream.isLocalOfflineMedia()
        val headers = stripIcyMetadataHeaders(
            MhubNetworkGuard.sanitizeStreamHeaders(stream.headers)
        ).toMutableMap()
        if (!isLocal && headers.keys.none { it.equals("user-agent", ignoreCase = true) }) {
            headers["User-Agent"] = if (stream.isLive) "MediaHubMX/2" else StreamValidator.BROWSER_USER_AGENT
        }
        val detectedAudio = isAudioOnly ||
            stream.isRadio ||
            inferIsAudioStream(stream.streamUrl, stream.mimeType, stream.radioCodecHint)
        val isHlsRadio = detectedAudio && (
            stream.streamUrl.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true) ||
                stream.mimeType.orEmpty().contains("mpegurl", ignoreCase = true) ||
                stream.radioCodecHint.orEmpty().contains("hls", ignoreCase = true)
            )
        val mimeType = inferCastMimeType(
            streamUrl = stream.streamUrl,
            isLive = stream.isLive,
            declaredMime = stream.mimeType,
            isAudioOnly = detectedAudio,
            codecHint = stream.radioCodecHint
        )
        val ext = inferEndpointExtension(stream.streamUrl, stream.isLive, mimeType, detectedAudio && !isHlsRadio)

        synchronized(lock) {
            entries[token] = RegisteredCastEntry(
                token = token,
                sourceUrl = stream.streamUrl,
                headers = headers.toMap(),
                isLive = stream.isLive,
                isLocalOffline = isLocal,
                isAudioOnly = detectedAudio,
                mimeType = mimeType,
                title = stream.title.ifBlank { "Diablos Edition" },
                subtitle = stream.subtitle,
                posterUrl = posterUrl
            )
        }

        val isHlsCapableBridge = !isLocal && (!detectedAudio || isHlsRadio) && (
            mimeType.contains("mpegurl", ignoreCase = true) ||
                stream.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                (stream.isLive && !detectedAudio)
            )
        val tsBridgeUrl = if (isHlsCapableBridge) {
            "http://$lanIp:$port/cast/ts/$token.ts"
        } else {
            null
        }
        val directCandidate = if (!isLocal && stream.streamUrl.startsWith("http", ignoreCase = true) &&
            !MhubNetworkGuard.isBlockedLocalOrPrivateUrl(stream.streamUrl)
        ) {
            stream.streamUrl
        } else {
            null
        }

        val localArtUrl = if (detectedAudio) {
            "http://$lanIp:$port/cast/art/$token.jpg"
        } else {
            null
        }

        val endpoint = CastMediaEndpoint(
            token = token,
            lanIp = lanIp,
            port = port,
            streamUrl = "http://$lanIp:$port/cast/stream/$token$ext",
            webReceiverUrl = "http://$lanIp:$port/",
            mimeType = mimeType,
            title = stream.title.ifBlank { "Diablos Edition" },
            subtitle = stream.subtitle,
            isLive = stream.isLive,
            posterUrl = posterUrl,
            tsBridgeStreamUrl = tsBridgeUrl,
            directStreamUrl = directCandidate,
            isAudioOnly = detectedAudio,
            startPositionMs = stream.startPositionMs,
            localArtUrl = localArtUrl
        )
        currentWebEndpoint = endpoint
        webIsPlaying = true
        webRevision.incrementAndGet()
        return endpoint
    }

    fun updateActiveStreamMetadata(title: String, subtitle: String) {
        val current = currentWebEndpoint ?: return
        val nextTitle = title.ifBlank { current.title }
        val nextSubtitle = subtitle.ifBlank { current.subtitle }
        if (nextTitle == current.title && nextSubtitle == current.subtitle) return
        synchronized(lock) {
            entries[current.token]?.let { existing ->
                entries[current.token] = existing.copy(
                    title = nextTitle,
                    subtitle = nextSubtitle
                )
            }
        }
        CastArtworkRenderer.evictToken(current.token)
        currentWebEndpoint = current.copy(
            title = nextTitle,
            subtitle = nextSubtitle
        )
        webRevision.incrementAndGet()
    }

    fun setWebPlaybackPlaying(playing: Boolean) {
        webIsPlaying = playing
        webRevision.incrementAndGet()
    }

    fun setWebPlaybackVolume(volume: Float, muted: Boolean = webMuted) {
        webVolume = volume.coerceIn(0f, 1f)
        webMuted = muted
        webRevision.incrementAndGet()
    }

    fun clearActiveWebStream() {
        currentWebEndpoint = null
        webIsPlaying = false
        webRevision.incrementAndGet()
    }

    fun currentPortOrNull(): Int? = synchronized(lock) {
        val sock = serverSocket
        if (sock != null && !sock.isClosed) sock.localPort else null
    }

    fun shutdown() {
        synchronized(lock) {
            runCatching { serverSocket?.close() }
            serverSocket = null
            acceptThread = null
            entries.clear()
        }
        clearActiveWebStream()
    }

    /**
     * Resolves the best local IPv4 address. When [targetHost] is supplied (e.g. a Samsung TV at
     * 192.168.178.42), prefers the interface residing on the exact same /24 or /16 subnet so
     * multi-homed phones (Wi-Fi + VPN/Hotspot/Ethernet) always hand the TV a reachable LAN IP.
     */
    fun resolveLanIpv4Address(targetHost: String? = null): String? {
        return runCatching {
            val allLanIps = listActiveLanIpv4Candidates()
            if (allLanIps.isEmpty()) return@runCatching null

            val targetOctets = targetHost?.trim()?.split('.')
                ?.takeIf { it.size == 4 && it.all { part -> part.toIntOrNull() in 0..255 } }
            if (targetOctets != null) {
                val prefix24 = "${targetOctets[0]}.${targetOctets[1]}.${targetOctets[2]}."
                allLanIps.firstOrNull { it.second.startsWith(prefix24) }?.second?.let { return@runCatching it }
                val prefix16 = "${targetOctets[0]}.${targetOctets[1]}."
                allLanIps.firstOrNull { it.second.startsWith(prefix16) }?.second?.let { return@runCatching it }
            }
            allLanIps.minByOrNull { it.first }?.second
        }.getOrNull()
    }

    internal fun listActiveLanIpv4Candidates(): List<Pair<Int, String>> {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        val candidates = mutableListOf<Pair<Int, String>>()
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.lowercase(Locale.US)
            if (name.startsWith("tun") || name.startsWith("tap") || name.startsWith("docker") ||
                name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("p2p") ||
                name.startsWith("dummy")
            ) {
                continue
            }
            val priority = when {
                name.startsWith("wlan") || name.startsWith("wifi") -> 0
                name.startsWith("eth") || name.startsWith("en") -> 1
                name.startsWith("ap") || name.startsWith("swlan") -> 2
                else -> 3
            }
            val addrs = iface.inetAddresses?.toList().orEmpty()
            for (addr in addrs) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    val ip = addr.hostAddress.orEmpty()
                    if (ip.isNotBlank()) {
                        candidates += priority to ip
                    }
                }
            }
        }
        return candidates
    }

    internal fun stripIcyMetadataHeaders(headers: Map<String, String>): Map<String, String> {
        // Smart TVs / DLNA renderers do NOT parse interleaved Shoutcast ICY metadata frames;
        // sending Icy-MetaData: 1 upstream injects non-audio bytes every icy-metaint bytes and
        // causes instant decoder crashes ("unerwarteter Fehler") on Samsung/LG/Sony/Philips TVs.
        return headers.filterKeys { key ->
            !key.equals("Icy-MetaData", ignoreCase = true)
        }
    }

    internal fun inferIsAudioStream(
        streamUrl: String,
        declaredMime: String?,
        codecHint: String? = null
    ): Boolean {
        val clean = streamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val lower = declaredMime.orEmpty().lowercase(Locale.US)
        val hint = codecHint.orEmpty().lowercase(Locale.US)
        return lower.startsWith("audio/") ||
            hint.contains("mp3") ||
            hint.contains("aac") ||
            hint.contains("ogg") ||
            hint.contains("vorbis") ||
            hint.contains("flac") ||
            hint.contains("opus") ||
            hint.contains("wav") ||
            clean.endsWith(".mp3") ||
            clean.endsWith(".aac") ||
            clean.endsWith(".ogg") ||
            clean.endsWith(".flac") ||
            clean.endsWith(".m4a") ||
            clean.endsWith(".wav")
    }

    internal fun inferCastMimeType(
        streamUrl: String,
        isLive: Boolean,
        declaredMime: String?,
        isAudioOnly: Boolean = false,
        codecHint: String? = null
    ): String {
        val clean = streamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val fullLower = streamUrl.lowercase(Locale.US)
        val lower = declaredMime.orEmpty().lowercase(Locale.US)
        val hint = codecHint.orEmpty().lowercase(Locale.US)
        val isHls = clean.endsWith(".m3u8") ||
            lower.contains("mpegurl") ||
            lower.contains("m3u8") ||
            hint.contains("hls") ||
            (clean.endsWith("master.txt") && clean.contains("/m3u8/"))
        if (isHls) {
            return "application/vnd.apple.mpegurl"
        }
        if (isAudioOnly || lower.startsWith("audio/")) {
            return when {
                clean.endsWith(".aac") || lower.contains("aac") || hint.contains("aac") ||
                    fullLower.contains("/aac") || fullLower.contains("format=aac") -> "audio/aac"
                clean.endsWith(".ogg") || lower.contains("ogg") || hint.contains("ogg") ||
                    hint.contains("vorbis") || hint.contains("opus") || fullLower.contains("/ogg") -> "audio/ogg"
                clean.endsWith(".flac") || lower.contains("flac") || hint.contains("flac") ||
                    fullLower.contains("/flac") -> "audio/flac"
                clean.endsWith(".m4a") || lower.contains("mp4") || hint.contains("m4a") -> "audio/mp4"
                else -> "audio/mpeg"
            }
        }
        return when {
            clean.endsWith(".mpd") || lower.contains("dash") -> "application/dash+xml"
            clean.endsWith(".ts") || lower.contains("mp2t") || lower.contains("mpegts") -> "video/mp2t"
            clean.endsWith(".mp4") || lower.contains("mp4") -> "video/mp4"
            clean.endsWith(".mkv") || lower.contains("matroska") -> "video/x-matroska"
            clean.endsWith(".webm") || lower.contains("webm") -> "video/webm"
            isLive -> "application/vnd.apple.mpegurl"
            else -> "video/mp4"
        }
    }

    internal fun normalizeAudioMimeType(rawContentType: String?, fallbackMime: String): String {
        val base = rawContentType.orEmpty()
            .substringBefore(';')
            .trim()
            .lowercase(Locale.US)
        val fallbackClean = fallbackMime.substringBefore(';').trim().lowercase(Locale.US)
            .takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        return when (base) {
            "", "application/octet-stream", "binary/octet-stream", "text/plain", "text/html" -> fallbackClean
            "audio/mp3", "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg3", "audio/x-mpeg", "audio/mpg", "audio/x-mpg" -> "audio/mpeg"
            "audio/x-aac", "audio/aacp", "audio/x-hx-aac-adts", "audio/mp4a-latm" -> "audio/aac"
            "audio/x-ogg", "application/ogg", "audio/vorbis" -> "audio/ogg"
            "audio/x-flac" -> "audio/flac"
            "audio/x-m4a" -> "audio/mp4"
            else -> if (base.startsWith("audio/")) base else fallbackClean
        }
    }

    private fun inferEndpointExtension(
        streamUrl: String,
        isLive: Boolean,
        mimeType: String,
        isAudioOnly: Boolean
    ): String {
        if (isAudioOnly) {
            return when {
                mimeType.contains("aac") -> ".aac"
                mimeType.contains("ogg") -> ".ogg"
                mimeType.contains("flac") -> ".flac"
                mimeType.contains("mp4") -> ".m4a"
                else -> ".mp3"
            }
        }
        return LocalStreamProxyServer.inferStreamExtension(streamUrl, isLive, mimeType)
    }

    internal fun buildDlnaContentFeaturesHeader(mimeType: String, isLive: Boolean): String {
        val op = if (isLive) "00" else "01"
        val lower = mimeType.lowercase(Locale.US)
        val pnPrefix = when {
            lower.contains("mp2t") || lower.contains("mpegts") -> "DLNA.ORG_PN=MPEG_TS_HD_EU_ISO;"
            lower.contains("mp4") && !lower.startsWith("audio/") -> "DLNA.ORG_PN=AVC_MP4_HP_HD_AAC;"
            lower.contains("audio/mpeg") && !isLive -> "DLNA.ORG_PN=MP3;"
            lower.contains("audio/aac") && !isLive -> "DLNA.ORG_PN=AAC_ISO_320;"
            else -> ""
        }
        // 01700000... = Streaming transfer mode + background/interactive/DLNA v1.5 flags
        val flags = "01700000000000000000000000000000"
        return "${pnPrefix}DLNA.ORG_OP=$op;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=$flags"
    }

    internal fun buildDlnaImageContentFeaturesHeader(isPng: Boolean = false): String {
        val profile = if (isPng) "PNG_LRG" else "JPEG_MED"
        return "DLNA.ORG_PN=$profile;DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=00D00000000000000000000000000000"
    }

    internal fun buildWebStatusJson(hostHeader: String?, port: Int): String {
        val endpoint = currentWebEndpoint
        val baseHost = sanitizeHostHeader(hostHeader) ?: "${endpoint?.lanIp ?: "127.0.0.1"}:$port"
        val json = JSONObject()
        json.put("revision", webRevision.get())
        json.put("playing", webIsPlaying)
        json.put("volume", webVolume.toDouble())
        json.put("muted", webMuted)
        if (endpoint != null) {
            val streamPath = endpoint.streamUrl.substringAfter(":${endpoint.port}", "")
            val resolvedStreamUrl = if (streamPath.startsWith("/")) {
                "http://$baseHost$streamPath"
            } else {
                endpoint.streamUrl
            }
            val rawArt = endpoint.localArtUrl?.takeIf { it.isNotBlank() } ?: endpoint.posterUrl
            val artPath = if (!endpoint.localArtUrl.isNullOrBlank()) {
                endpoint.localArtUrl.substringAfter(":${endpoint.port}", "")
            } else {
                ""
            }
            val resolvedArtUrl = if (artPath.startsWith("/")) {
                "http://$baseHost$artPath"
            } else {
                rawArt
            }
            json.put("active", true)
            json.put("title", endpoint.title)
            json.put("subtitle", endpoint.subtitle)
            json.put("isLive", endpoint.isLive)
            json.put("isAudioOnly", endpoint.isAudioOnly)
            json.put("mimeType", endpoint.mimeType)
            json.put("streamUrl", resolvedStreamUrl)
            json.put("posterUrl", endpoint.posterUrl)
            json.put("artUrl", resolvedArtUrl)
            json.put("badgeUrl", "http://$baseHost/cast/badge.png")
        } else {
            json.put("active", false)
            json.put("title", "Diablos Edition")
            json.put("subtitle", "")
            json.put("isLive", false)
            json.put("isAudioOnly", false)
            json.put("mimeType", "")
            json.put("streamUrl", "")
            json.put("posterUrl", "")
            json.put("artUrl", "")
            json.put("badgeUrl", "http://$baseHost/cast/badge.png")
        }
        return json.toString()
    }

    internal fun buildWebReceiverHtml(): String {
        return """<!DOCTYPE html>
<html lang="de">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1.0" />
<title>Diablos Edition – Web Cast</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { background: #050505; color: #FFFFFF; font-family: system-ui, -apple-system, sans-serif; display: flex; flex-direction: column; min-height: 100vh; }
  header { display: flex; align-items: center; justify-content: space-between; padding: 14px 22px; background: #0E0E0E; border-bottom: 2px solid #D41122; }
  .brand { font-weight: 800; font-size: 20px; color: #FFD000; letter-spacing: 0.4px; }
  .badge { font-size: 12px; padding: 4px 10px; border-radius: 6px; background: #D41122; color: #FFFFFF; font-weight: 800; display: none; }
  main { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 16px; gap: 14px; }
  video { width: 100%; max-width: 1280px; max-height: 76vh; background: #000; border-radius: 14px; border: 1.5px solid #3E3832; outline: none; }
  #radioStage {
    display: none; position: relative; width: 100%; max-width: 1280px; aspect-ratio: 16 / 9; max-height: 72vh;
    background: radial-gradient(circle at 28% 50%, rgba(212,17,34,0.34), rgba(10,10,12,0.98) 60%);
    border-radius: 16px; border: 2px solid #3E3832; overflow: hidden; align-items: center; justify-content: center;
    padding: 28px;
  }
  #radioArt {
    width: 100%; height: 100%; object-fit: contain; border-radius: 10px; position: relative; z-index: 1;
  }
  #radioBadge {
    position: absolute; width: 76px; height: 76px; object-fit: contain; z-index: 3; pointer-events: none;
    filter: drop-shadow(0 0 18px rgba(229,9,47,0.85));
    top: 18px; right: 20px;
    animation: floatBadger 9s ease-in-out infinite alternate;
  }
  #radioStage.paused #radioBadge, #radioStage.paused .eq-bar { animation-play-state: paused; }
  @keyframes floatBadger {
    0% { transform: translate(0, 0) scale(1); }
    50% { transform: translate(-28px, 18px) scale(1.06); }
    100% { transform: translate(-6px, 34px) scale(0.98); }
  }
  .eq-wrap {
    position: absolute; left: 28px; right: 28px; bottom: 18px; height: 42px; display: flex; align-items: flex-end;
    justify-content: center; gap: 7px; z-index: 2; pointer-events: none;
  }
  .eq-bar {
    width: 8px; border-radius: 4px; background: linear-gradient(to top, #D41122, #FFD000);
    animation: eqPulse 0.9s ease-in-out infinite alternate;
  }
  .eq-bar:nth-child(2n) { animation-duration: 0.65s; }
  .eq-bar:nth-child(3n) { animation-duration: 1.1s; }
  .eq-bar:nth-child(4n) { animation-delay: 0.2s; }
  .eq-bar:nth-child(5n) { animation-delay: 0.35s; }
  @keyframes eqPulse {
    from { height: 8px; opacity: 0.65; }
    to { height: 38px; opacity: 1; }
  }
  .meta { width: 100%; max-width: 1280px; display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
  #title { font-size: 22px; font-weight: 800; color: #FFFFFF; }
  #subtitle { font-size: 14px; color: #E2E2E2; margin-top: 2px; }
  .actions { display: flex; gap: 10px; flex-wrap: wrap; }
  button { background: #FFD000; color: #000000; border: 2px solid transparent; border-radius: 10px; padding: 11px 18px; font-weight: 800; cursor: pointer; font-size: 15px; }
  button.secondary { background: #1E1E1E; color: #FFFFFF; border-color: #3E3832; }
  button:focus { outline: none; border-color: #FF3B30; box-shadow: 0 0 0 3px rgba(255,59,48,0.45); }
  #hint { font-size: 12px; color: #B5B0A8; width: 100%; max-width: 1280px; }
</style>
<script>
(function loadHlsFallback() {
  var cdns = [
    'https://cdn.jsdelivr.net/npm/hls.js@1.5.17/dist/hls.min.js',
    'https://unpkg.com/hls.js@1.5.17/dist/hls.min.js',
    'https://cdnjs.cloudflare.com/ajax/libs/hls.js/1.5.17/hls.min.js'
  ];
  var idx = 0;
  function tryNext() {
    if (window.Hls || idx >= cdns.length) return;
    var s = document.createElement('script');
    s.src = cdns[idx++];
    s.async = true;
    s.onerror = tryNext;
    document.head.appendChild(s);
  }
  tryNext();
})();
</script>
</head>
<body>
  <header>
    <div class="brand">Diablos Edition • Web Cast</div>
    <span id="liveBadge" class="badge">LIVE</span>
  </header>
  <main>
    <div id="radioStage" aria-label="Radio Bild und Visualizer">
      <img id="radioArt" alt="Radio Senderbild" />
      <img id="radioBadge" src="/cast/badge.png" alt="Badgers Logo" onerror="this.style.display='none';" />
      <div class="eq-wrap" aria-hidden="true">
        <div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div>
        <div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div>
        <div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div>
        <div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div><div class="eq-bar"></div>
      </div>
    </div>
    <video id="player" controls autoplay playsinline></video>
    <div class="meta">
      <div>
        <div id="title">Warte auf Stream…</div>
        <div id="subtitle">Verbunden mit Diablos Edition</div>
      </div>
      <div class="actions">
        <button id="playBtn" class="secondary" type="button">Play / Pause</button>
        <button id="muteBtn" class="secondary" type="button">Ton</button>
        <button id="fsBtn" type="button">Vollbild</button>
      </div>
    </div>
    <div id="hint">TV-Fernbedienung / Tastatur: OK / Leertaste = Play/Pause • F = Vollbild • M = Stumm • Pfeil Hoch/Runter = Lautstärke</div>
  </main>
<script>
(function() {
  var video = document.getElementById('player');
  var radioStage = document.getElementById('radioStage');
  var radioArt = document.getElementById('radioArt');
  var radioBadge = document.getElementById('radioBadge');
  var titleEl = document.getElementById('title');
  var subtitleEl = document.getElementById('subtitle');
  var liveBadge = document.getElementById('liveBadge');
  var fsBtn = document.getElementById('fsBtn');
  var playBtn = document.getElementById('playBtn');
  var muteBtn = document.getElementById('muteBtn');
  var hlsInstance = null;
  var currentUrl = '';
  var currentArt = '';
  var isRadioMode = false;
  var lastRev = -1;

  function toggleFullscreen() {
    var target = isRadioMode ? radioStage : video;
    if (document.fullscreenElement) {
      if (document.exitFullscreen) document.exitFullscreen();
    } else if (target.requestFullscreen) {
      target.requestFullscreen();
    } else if (target.webkitEnterFullscreen) {
      target.webkitEnterFullscreen();
    } else if (target.webkitRequestFullscreen) {
      target.webkitRequestFullscreen();
    }
  }

  fsBtn.addEventListener('click', toggleFullscreen);
  playBtn.addEventListener('click', function() {
    if (video.paused) video.play().catch(function(){});
    else video.pause();
  });
  muteBtn.addEventListener('click', function() {
    video.muted = !video.muted;
    muteBtn.textContent = video.muted ? 'Stumm' : 'Ton';
  });

  document.addEventListener('keydown', function(e) {
    if (e.key === ' ' || e.key === 'MediaPlayPause') {
      e.preventDefault();
      if (video.paused) video.play().catch(function(){});
      else video.pause();
    } else if (e.key === 'f' || e.key === 'F') {
      toggleFullscreen();
    } else if (e.key === 'm' || e.key === 'M') {
      video.muted = !video.muted;
      muteBtn.textContent = video.muted ? 'Stumm' : 'Ton';
    } else if (e.key === 'ArrowUp') {
      video.volume = Math.min(1, video.volume + 0.1);
    } else if (e.key === 'ArrowDown') {
      video.volume = Math.max(0, video.volume - 0.1);
    }
  });

  function loadStream(url, mime) {
    if (hlsInstance) { hlsInstance.destroy(); hlsInstance = null; }
    currentUrl = url;
    if (!url) { video.removeAttribute('src'); video.load(); return; }
    var isHls = url.toLowerCase().indexOf('.m3u8') !== -1 || (mime && mime.toLowerCase().indexOf('mpegurl') !== -1);
    var nativeHls = video.canPlayType && video.canPlayType('application/vnd.apple.mpegurl') !== '';
    if (isHls && window.Hls && window.Hls.isSupported()) {
      hlsInstance = new window.Hls({ enableWorker: true, lowLatencyMode: false, backBufferLength: 30 });
      hlsInstance.loadSource(url);
      hlsInstance.attachMedia(video);
      hlsInstance.on(window.Hls.Events.MANIFEST_PARSED, function() {
        video.play().catch(function(){});
      });
      hlsInstance.on(window.Hls.Events.ERROR, function(evt, data) {
        if (data && data.fatal) {
          if (data.type === window.Hls.ErrorTypes.NETWORK_ERROR) hlsInstance.startLoad();
          else if (data.type === window.Hls.ErrorTypes.MEDIA_ERROR) hlsInstance.recoverMediaError();
          else if (nativeHls) { video.src = url; video.play().catch(function(){}); }
        }
      });
    } else {
      video.src = url;
      video.play().catch(function(){});
    }
  }

  function applyVisualMode(data) {
    isRadioMode = !!(data.active && data.isAudioOnly);
    if (isRadioMode) {
      radioStage.style.display = 'flex';
      video.style.display = 'none';
      if (data.playing) radioStage.classList.remove('paused');
      else radioStage.classList.add('paused');
      var nextArt = data.artUrl || data.posterUrl || '';
      if (data.badgeUrl) radioBadge.src = data.badgeUrl;
      if (nextArt) {
        var busted = nextArt + (nextArt.indexOf('?') === -1 ? '?r=' : '&r=') + data.revision;
        if (busted !== currentArt) {
          currentArt = busted;
          radioArt.src = busted;
        }
      }
    } else {
      radioStage.style.display = 'none';
      video.style.display = 'block';
    }
  }

  function pollStatus() {
    fetch('/api/cast/status', { cache: 'no-store' })
      .then(function(r) { return r.json(); })
      .then(function(data) {
        if (data.revision === lastRev) return;
        lastRev = data.revision;
        titleEl.textContent = data.title || 'Diablos Edition';
        subtitleEl.textContent = data.subtitle || (data.active ? 'Wiedergabe aktiv' : 'Warte auf Stream…');
        liveBadge.style.display = data.isLive ? 'inline-block' : 'none';
        applyVisualMode(data);
        if (typeof data.volume === 'number') {
          try { video.volume = Math.max(0, Math.min(1, data.volume)); } catch(e) {}
        }
        if (typeof data.muted === 'boolean') {
          video.muted = data.muted;
          muteBtn.textContent = video.muted ? 'Stumm' : 'Ton';
        }
        if (data.active && data.streamUrl !== currentUrl) {
          loadStream(data.streamUrl, data.mimeType);
        } else if (!data.active && currentUrl) {
          loadStream('', '');
        }
        if (data.active) {
          if (data.playing) video.play().catch(function(){});
          else video.pause();
        }
      })
      .catch(function(){});
  }

  pollStatus();
  setInterval(pollStatus, 1800);
})();
</script>
</body>
</html>"""
    }

    private fun ensureStarted(): Int {
        synchronized(lock) {
            val existing = serverSocket
            if (existing != null && !existing.isClosed) {
                return existing.localPort
            }
            val socket = ServerSocket(0, 64, InetAddress.getByName("0.0.0.0")).apply {
                reuseAddress = true
            }
            serverSocket = socket
            val port = socket.localPort

            val thread = Thread({
                while (!socket.isClosed) {
                    try {
                        val clientSocket = socket.accept()
                        executor.execute { handleClient(clientSocket, port) }
                    } catch (_: IOException) {
                        break
                    }
                }
            }, "KoolTvCastLanAccept").apply {
                isDaemon = true
                start()
            }
            acceptThread = thread
            return port
        }
    }

    private fun handleClient(socket: Socket, port: Int) {
        socket.use { clientSock ->
            runCatching {
                clientSock.soTimeout = 120_000
                clientSock.tcpNoDelay = true
                val input = BufferedInputStream(clientSock.getInputStream(), 16 * 1024)
                val output = BufferedOutputStream(clientSock.getOutputStream(), 32 * 1024)

                val requestHead = readHttpHeaders(input) ?: return
                val lines = requestHead.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty().split(" ")
                if (requestLine.size < 2) {
                    writeSimpleError(output, 400, "Bad Request")
                    return
                }

                val method = requestLine[0].uppercase(Locale.US)
                val rawTarget = requestLine[1]
                val requestHeaders = mutableMapOf<String, String>()
                for (i in 1 until lines.size) {
                    val line = lines[i]
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        requestHeaders[line.substring(0, colon).trim().lowercase(Locale.US)] =
                            line.substring(colon + 1).trim()
                    }
                }

                if (method == "OPTIONS") {
                    val cors = buildString {
                        append("HTTP/1.1 204 No Content\r\n")
                        append("Access-Control-Allow-Origin: *\r\n")
                        append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
                        append("Access-Control-Allow-Headers: *\r\n")
                        append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges, Content-Type\r\n")
                        append("Content-Length: 0\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(cors.toByteArray(StandardCharsets.US_ASCII))
                    output.flush()
                    return
                }

                if (method != "GET" && method != "HEAD") {
                    writeSimpleError(output, 405, "Method Not Allowed")
                    return
                }

                val path = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")

                when {
                    path == "/" || path == "/web" || path == "/index.html" -> {
                        val htmlBytes = buildWebReceiverHtml().toByteArray(StandardCharsets.UTF_8)
                        writeStaticResponse(output, "text/html; charset=utf-8", htmlBytes, method == "HEAD")
                        return
                    }
                    path == "/api/cast/status" -> {
                        val jsonBytes = buildWebStatusJson(requestHeaders["host"], port)
                            .toByteArray(StandardCharsets.UTF_8)
                        writeStaticResponse(output, "application/json; charset=utf-8", jsonBytes, method == "HEAD")
                        return
                    }
                    path == "/cast/badge.png" -> {
                        val badgeBytes = CastArtworkRenderer.loadBadgePngBytes(appContext)
                        if (badgeBytes == null) {
                            writeSimpleError(output, 404, "Badge Not Found")
                            return
                        }
                        writeDlnaImageResponse(output, "image/png", badgeBytes, isPng = true, headOnly = method == "HEAD")
                        return
                    }
                    path.startsWith("/cast/art/") -> {
                        val token = path.removePrefix("/cast/art/").substringBefore('.')
                        val entry = synchronized(lock) { entries[token] }
                        val jpegBytes = if (entry != null) {
                            CastArtworkRenderer.renderRadioArtworkJpeg(
                                context = appContext,
                                token = entry.token,
                                title = entry.title,
                                subtitle = entry.subtitle,
                                posterUrl = entry.posterUrl
                            )
                        } else {
                            null
                        }
                        if (jpegBytes != null) {
                            writeDlnaImageResponse(output, "image/jpeg", jpegBytes, isPng = false, headOnly = method == "HEAD")
                        } else {
                            val fallbackPng = CastArtworkRenderer.loadBadgePngBytes(appContext)
                            if (fallbackPng != null) {
                                writeDlnaImageResponse(output, "image/png", fallbackPng, isPng = true, headOnly = method == "HEAD")
                            } else {
                                writeSimpleError(output, 404, "Artwork Not Found")
                            }
                        }
                        return
                    }
                    path.startsWith("/cast/ts/") -> {
                        val token = path.removePrefix("/cast/ts/").substringBefore('.')
                        val entry = synchronized(lock) { entries[token] }
                        if (entry == null) {
                            writeSimpleError(output, 404, "Stream Not Found")
                            return
                        }
                        serveLiveHlsToMpegTsBridge(entry, method, output)
                    }
                    path.startsWith("/cast/stream/") -> {
                        val token = path.removePrefix("/cast/stream/").substringBefore('.')
                        val entry = synchronized(lock) { entries[token] }
                        if (entry == null) {
                            writeSimpleError(output, 404, "Stream Not Found")
                            return
                        }
                        if (entry.isLocalOffline) {
                            serveLocalOfflineMedia(entry, method, requestHeaders["range"], output)
                        } else {
                            serveRemoteProxy(
                                entry = entry,
                                upstreamUrl = entry.sourceUrl,
                                method = method,
                                rangeHeader = requestHeaders["range"],
                                hostHeader = requestHeaders["host"],
                                port = port,
                                output = output
                            )
                        }
                    }
                    path.startsWith("/cast/chunk/") -> {
                        val token = path.removePrefix("/cast/chunk/").substringBefore('?')
                        val entry = synchronized(lock) { entries[token] }
                        if (entry == null) {
                            writeSimpleError(output, 404, "Expired Stream")
                            return
                        }
                        val encodedTarget = extractQueryParam(query, "u")
                        if (encodedTarget.isNullOrBlank()) {
                            writeSimpleError(output, 400, "Missing Target URL")
                            return
                        }
                        val chunkUrl = URLDecoder.decode(encodedTarget, StandardCharsets.UTF_8.name())
                        if (!MhubNetworkGuard.isAllowedProxyChunkTarget(entry.sourceUrl, chunkUrl)) {
                            writeSimpleError(output, 403, "Forbidden Target")
                            return
                        }
                        serveRemoteProxy(
                            entry = entry,
                            upstreamUrl = chunkUrl,
                            method = method,
                            rangeHeader = requestHeaders["range"],
                            hostHeader = requestHeaders["host"],
                            port = port,
                            output = output
                        )
                    }
                    else -> writeSimpleError(output, 404, "Not Found")
                }
            }
        }
    }

    /**
     * Lossless HLS-to-MPEG-TS Live Bridge for DLNA Smart TVs (Samsung Tizen, Sony Bravia,
     * Philips, Panasonic, Hisense, Xbox) that reject `.m3u8` via AVTransport but play
     * continuous `video/mp2t` flawlessly.
     */
    private fun serveLiveHlsToMpegTsBridge(
        entry: RegisteredCastEntry,
        method: String,
        output: BufferedOutputStream
    ) {
        val features = buildDlnaContentFeaturesHeader("video/mp2t", isLive = true)
        val tsHeaders = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: video/mp2t\r\n")
            append("Accept-Ranges: none\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: $features\r\n")
            append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
            append("Cache-Control: no-cache, no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(tsHeaders.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
        if (method == "HEAD") return

        val activeClient = if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(entry.sourceUrl)) {
            loopbackUpstreamClient
        } else {
            publicUpstreamClient
        }

        // First probe upstream: if it is NOT an HLS playlist (e.g., direct MPEG-TS), pipe directly!
        var mediaPlaylistUrl: String? = null
        val initialResp = runCatching {
            activeClient.newCall(buildUpstreamRequest(entry.sourceUrl, "GET", entry.headers, null)).execute()
        }.getOrNull() ?: return

        initialResp.use { resp ->
            if (!resp.isSuccessful) return
            val body = resp.body ?: return
            val effectiveUrl = resp.request.url.toString()
            val ct = resp.header("Content-Type").orEmpty()
            if (!isPlaylistResponse(effectiveUrl, ct, body)) {
                body.byteStream().use { raw ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = raw.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        output.flush()
                    }
                }
                return
            }
            val playlistText = body.string()
            mediaPlaylistUrl = resolveBestHlsMediaPlaylistUrl(
                client = activeClient,
                playlistText = playlistText,
                baseUrl = effectiveUrl,
                entryHeaders = entry.headers
            ) ?: effectiveUrl
        }

        val targetPlaylistUrl = mediaPlaylistUrl ?: return
        val seenSegmentUrls = object : LinkedHashSet<String>(160) {
            fun addBounded(url: String): Boolean {
                if (!super.add(url)) return false
                if (size > 160) {
                    val it = iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
                return true
            }
        }
        val keyCache = HashMap<String, ByteArray>(4)
        var consecutiveErrors = 0
        var firstPoll = true

        while (consecutiveErrors < 6 && synchronized(lock) { entries.containsKey(entry.token) }) {
            val parsed = fetchAndParseHlsMediaPlaylist(activeClient, targetPlaylistUrl, entry.headers)
            if (parsed == null || parsed.segments.isEmpty()) {
                consecutiveErrors++
                try {
                    Thread.sleep(1_000L)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }
            consecutiveErrors = 0

            val segmentsToEmit = if (firstPoll && !parsed.isEndList && parsed.segments.size > 3) {
                // Start near live edge (last 3 segments) for low-latency TV zapping
                parsed.segments.takeLast(3)
            } else {
                parsed.segments
            }
            firstPoll = false

            var streamedAny = false
            for (seg in segmentsToEmit) {
                if (!seenSegmentUrls.addBounded(seg.url)) continue
                val ok = pipeHlsSegmentToOutput(
                    client = activeClient,
                    segment = seg,
                    entryHeaders = entry.headers,
                    keyCache = keyCache,
                    output = output
                )
                if (!ok) return // TV disconnected or write failed
                streamedAny = true
            }

            if (parsed.isEndList) break
            val waitMs = if (streamedAny) {
                ((parsed.targetDurationSec * 1000L) / 2L).coerceIn(900L, 3_000L)
            } else {
                1_100L
            }
            try {
                Thread.sleep(waitMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun resolveBestHlsMediaPlaylistUrl(
        client: OkHttpClient,
        playlistText: String,
        baseUrl: String,
        entryHeaders: Map<String, String>
    ): String? {
        if (!playlistText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            return baseUrl
        }
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val lines = playlistText.lineSequence().map { it.trim() }.toList()
        var bestUrl: String? = null
        var bestScore = -1L
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val bw = HLS_ATTR_BANDWIDTH_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 1_000_000L
                val isHevc = line.contains("hvc1", ignoreCase = true) || line.contains("hev1", ignoreCase = true)
                // Slightly prefer H.264/AVC over HEVC for broad DLNA TV compatibility unless no AVC variant exists
                val compatScore = if (isHevc) bw / 4L else bw
                var nextIdx = i + 1
                while (nextIdx < lines.size && (lines[nextIdx].isEmpty() || lines[nextIdx].startsWith("#"))) {
                    nextIdx++
                }
                if (nextIdx < lines.size) {
                    val candidate = resolveUri(baseUri, lines[nextIdx])
                    if (compatScore > bestScore) {
                        bestScore = compatScore
                        bestUrl = candidate
                    }
                }
                i = nextIdx
            }
            i++
        }
        val chosen = bestUrl ?: return baseUrl
        // Handle rare nested master playlists (1 extra hop)
        return runCatching {
            client.newCall(buildUpstreamRequest(chosen, "GET", entryHeaders, null)).execute().use { resp ->
                if (!resp.isSuccessful) return@use chosen
                val subText = resp.body?.string().orEmpty()
                if (subText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    resolveBestHlsMediaPlaylistUrl(client, subText, resp.request.url.toString(), entryHeaders) ?: chosen
                } else {
                    resp.request.url.toString()
                }
            }
        }.getOrDefault(chosen)
    }

    private fun fetchAndParseHlsMediaPlaylist(
        client: OkHttpClient,
        playlistUrl: String,
        entryHeaders: Map<String, String>
    ): ParsedHlsMediaPlaylist? {
        return runCatching {
            client.newCall(buildUpstreamRequest(playlistUrl, "GET", entryHeaders, null)).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                if (text.isBlank()) return@use null
                parseHlsMediaPlaylist(text, resp.request.url.toString())
            }
        }.getOrNull()
    }

    internal fun parseHlsMediaPlaylist(playlistText: String, baseUrl: String): ParsedHlsMediaPlaylist {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        var targetDuration = 4
        var mediaSequence = 0L
        var isEndList = false
        var activeKey: HlsKeySpec? = null
        val segments = ArrayList<HlsSegment>(16)

        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                    targetDuration = line.substringAfter(':').trim().toDoubleOrNull()?.toInt()?.coerceIn(1, 15) ?: 4
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-ENDLIST", ignoreCase = true) -> {
                    isEndList = true
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val method = HLS_ATTR_METHOD_REGEX.find(line)?.groupValues?.getOrNull(1)?.uppercase(Locale.US) ?: "NONE"
                    if (method == "NONE") {
                        activeKey = null
                    } else {
                        val keyUriRaw = HLS_ATTR_URI_REGEX.find(line)?.groupValues?.getOrNull(1)
                        val keyUri = keyUriRaw?.let { resolveUri(baseUri, it) }
                        val ivHex = HLS_ATTR_IV_REGEX.find(line)?.groupValues?.getOrNull(1)
                        val ivBytes = ivHex?.let { parseHexIv(it) }
                        activeKey = HlsKeySpec(method = method, keyUri = keyUri, explicitIv = ivBytes)
                    }
                }
                !line.startsWith("#") -> {
                    val segUrl = resolveUri(baseUri, line)
                    segments += HlsSegment(
                        url = segUrl,
                        mediaSequence = mediaSequence,
                        keySpec = activeKey
                    )
                    mediaSequence++
                }
            }
        }
        return ParsedHlsMediaPlaylist(
            segments = segments,
            targetDurationSec = targetDuration,
            isEndList = isEndList
        )
    }

    private fun pipeHlsSegmentToOutput(
        client: OkHttpClient,
        segment: HlsSegment,
        entryHeaders: Map<String, String>,
        keyCache: MutableMap<String, ByteArray>,
        output: BufferedOutputStream
    ): Boolean {
        return try {
            client.newCall(buildUpstreamRequest(segment.url, "GET", entryHeaders, null)).execute().use { resp ->
                if (!resp.isSuccessful) return true // transient segment miss: skip segment without killing TV session
                val body = resp.body ?: return true
                val keySpec = segment.keySpec
                if (keySpec != null && keySpec.method == "AES-128" && !keySpec.keyUri.isNullOrBlank()) {
                    val keyBytes = keyCache.getOrPut(keySpec.keyUri) {
                        client.newCall(buildUpstreamRequest(keySpec.keyUri, "GET", entryHeaders, null))
                            .execute()
                            .use { keyResp ->
                                if (keyResp.isSuccessful) keyResp.body?.bytes() ?: ByteArray(0) else ByteArray(0)
                            }
                    }
                    val encrypted = body.bytes()
                    val plain = if (keyBytes.size == 16 && encrypted.isNotEmpty()) {
                        val iv = keySpec.explicitIv ?: ByteBuffer.allocate(16).putLong(0L).putLong(segment.mediaSequence).array()
                        runCatching {
                            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
                            cipher.doFinal(encrypted)
                        }.getOrDefault(encrypted)
                    } else {
                        encrypted
                    }
                    output.write(plain)
                    output.flush()
                } else {
                    body.byteStream().use { segStream ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = segStream.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                        }
                        output.flush()
                    }
                }
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun parseHexIv(hex: String): ByteArray {
        val padded = hex.padStart(32, '0').takeLast(32)
        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun resolveUri(baseUri: URI?, reference: String): String {
        if (reference.startsWith("http://", ignoreCase = true) ||
            reference.startsWith("https://", ignoreCase = true)
        ) {
            return reference
        }
        if (baseUri == null) return reference
        return runCatching { baseUri.resolve(reference).toString() }.getOrDefault(reference)
    }

    private fun serveLocalOfflineMedia(
        entry: RegisteredCastEntry,
        method: String,
        rangeHeader: String?,
        output: BufferedOutputStream
    ) {
        val uri = Uri.parse(entry.sourceUrl)
        val ctx = appContext
        val streamAndLength: Pair<InputStream, Long>? = when (uri.scheme?.lowercase(Locale.US)) {
            "file" -> {
                val file = uri.path?.let { File(it) }
                if (file != null && file.exists() && file.canRead()) {
                    FileInputStream(file) to file.length()
                } else {
                    null
                }
            }
            null -> {
                val file = File(entry.sourceUrl)
                if (file.exists() && file.canRead()) FileInputStream(file) to file.length() else null
            }
            "content" -> {
                if (ctx != null) {
                    val afd = runCatching { ctx.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
                    if (afd != null) {
                        val len = afd.length.takeIf { it >= 0L } ?: -1L
                        afd.createInputStream() to len
                    } else {
                        val inputStream = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull()
                        if (inputStream != null) inputStream to -1L else null
                    }
                } else {
                    null
                }
            }
            else -> null
        }

        if (streamAndLength == null) {
            writeSimpleError(output, 404, "Offline File Not Accessible")
            return
        }

        val (inputStream, totalLength) = streamAndLength
        inputStream.use { rawStream ->
            var start = 0L
            var end = if (totalLength > 0L) totalLength - 1L else -1L
            var isPartial = false
            if (!rangeHeader.isNullOrBlank() && totalLength > 0L && rangeHeader.startsWith("bytes=")) {
                val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                val parts = rangeSpec.split('-')
                val parsedStart = parts.getOrNull(0)?.toLongOrNull()
                val parsedEnd = parts.getOrNull(1)?.toLongOrNull()
                if (parsedStart != null && parsedStart in 0 until totalLength) {
                    start = parsedStart
                    end = parsedEnd?.coerceIn(start, totalLength - 1L) ?: (totalLength - 1L)
                    isPartial = true
                }
            }

            val contentLength = if (totalLength > 0L) (end - start + 1L) else -1L
            val features = buildDlnaContentFeaturesHeader(entry.mimeType, isLive = false)
            val headers = buildString {
                if (isPartial) {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $start-$end/$totalLength\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                }
                append("Content-Type: ${entry.mimeType}\r\n")
                if (contentLength >= 0L) {
                    append("Content-Length: $contentLength\r\n")
                }
                append("Accept-Ranges: bytes\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: *\r\n")
                append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges, Content-Type\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: $features\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()

            if (method == "HEAD") return

            if (start > 0L) {
                var remainingSkip = start
                while (remainingSkip > 0L) {
                    val skipped = rawStream.skip(remainingSkip)
                    if (skipped <= 0L) break
                    remainingSkip -= skipped
                }
            }

            val buffer = ByteArray(16 * 1024)
            var remaining = if (contentLength >= 0L) contentLength else Long.MAX_VALUE
            while (remaining > 0L) {
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = rawStream.read(buffer, 0, toRead)
                if (read <= 0) break
                output.write(buffer, 0, read)
                if (contentLength >= 0L) remaining -= read
            }
            output.flush()
        }
    }

    private fun serveRemoteProxy(
        entry: RegisteredCastEntry,
        upstreamUrl: String,
        method: String,
        rangeHeader: String?,
        hostHeader: String?,
        port: Int,
        output: BufferedOutputStream
    ) {
        val activeClient = if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(entry.sourceUrl)) {
            loopbackUpstreamClient
        } else {
            publicUpstreamClient
        }
        val lowerPath = upstreamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val looksLikeHls = lowerPath.endsWith(".m3u8") ||
            entry.mimeType.contains("mpegurl", ignoreCase = true)
        val isLiveAudio = entry.isAudioOnly && entry.isLive && !looksLikeHls
        val allowRange = !entry.isLive && !looksLikeHls

        // Answer TV HEAD probes for live radio immediately without consuming a second Icecast slot
        if (isLiveAudio && method == "HEAD") {
            val cleanAudioMime = normalizeAudioMimeType(null, entry.mimeType)
            val features = buildDlnaContentFeaturesHeader(cleanAudioMime, isLive = true)
            val headText = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $cleanAudioMime\r\n")
                append("Accept-Ranges: none\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: *\r\n")
                append("Access-Control-Expose-Headers: Content-Type\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: $features\r\n")
                append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
                append("Cache-Control: no-cache, no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headText.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }

        val response = try {
            executeUpstreamWithFallbacks(
                client = activeClient,
                upstreamUrl = upstreamUrl,
                clientMethod = method,
                entryHeaders = entry.headers,
                clientRangeHeader = if (allowRange) rangeHeader else null
            )
        } catch (protoErr: java.net.ProtocolException) {
            if (isLiveAudio &&
                upstreamUrl.startsWith("http://", ignoreCase = true) &&
                protoErr.message.orEmpty().contains("ICY", ignoreCase = true)
            ) {
                serveRawShoutcastHttpStream(entry, upstreamUrl, output)
                return
            }
            throw protoErr
        }

        response.use { resp ->
            val statusCode = resp.code
            val statusMsg = resp.message.ifBlank { if (statusCode == 206) "Partial Content" else "OK" }
                .replace("\r", "").replace("\n", "")
            val contentType = resp.header("Content-Type").orEmpty()
                .replace("\r", "").replace("\n", "")
            val effectiveUrl = resp.request.url.toString()
            val body = resp.body

            if (!isLiveAudio && isPlaylistResponse(effectiveUrl, contentType, body) && statusCode in 200..299 && body != null) {
                val rawPlaylist = if (method == "HEAD") {
                    if (resp.request.method == "GET") body.string() else ""
                } else {
                    body.string()
                }
                val proxyHost = sanitizeHostHeader(hostHeader) ?: "${resolveLanIpv4Address() ?: "127.0.0.1"}:$port"
                val rewritten = if (rawPlaylist.isNotEmpty()) {
                    LocalStreamProxyServer.rewritePlaylistContent(
                        playlist = rawPlaylist,
                        baseUrl = effectiveUrl,
                        token = entry.token,
                        proxyBaseUrl = "http://$proxyHost/cast"
                    )
                } else {
                    ""
                }
                val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                val features = buildDlnaContentFeaturesHeader("application/vnd.apple.mpegurl", isLive = entry.isLive)
                val headerText = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: application/vnd.apple.mpegurl; charset=utf-8\r\n")
                    if (method != "HEAD" || bytes.isNotEmpty()) {
                        append("Content-Length: ${bytes.size}\r\n")
                    }
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Access-Control-Allow-Headers: *\r\n")
                    append("Access-Control-Expose-Headers: Content-Length, Content-Type\r\n")
                    append("transferMode.dlna.org: Streaming\r\n")
                    append("contentFeatures.dlna.org: $features\r\n")
                    if (entry.isLive) append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
                    append("Cache-Control: no-cache, no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(headerText.toByteArray(StandardCharsets.US_ASCII))
                if (method != "HEAD" && bytes.isNotEmpty()) {
                    output.write(bytes)
                }
                output.flush()
                return
            }

            val rawContentLength = resp.header("Content-Length")?.replace("\r", "")?.replace("\n", "")
            val contentLengthHeader = if (isLiveAudio && (rawContentLength == null || rawContentLength == "0")) {
                null
            } else {
                rawContentLength
            }
            val resolvedMime = if (entry.isAudioOnly) {
                normalizeAudioMimeType(contentType, entry.mimeType)
            } else {
                contentType.ifBlank { entry.mimeType }
            }
            val features = buildDlnaContentFeaturesHeader(resolvedMime, isLive = entry.isLive)
            val headerText = buildString {
                append("HTTP/1.1 $statusCode $statusMsg\r\n")
                append("Content-Type: $resolvedMime\r\n")
                if (allowRange) {
                    val acceptRanges = resp.header("Accept-Ranges")?.replace("\r", "")?.replace("\n", "")
                        ?: if (contentLengthHeader != null) "bytes" else null
                    acceptRanges?.let { append("Accept-Ranges: $it\r\n") }
                    resp.header("Content-Range")?.replace("\r", "")?.replace("\n", "")
                        ?.let { append("Content-Range: $it\r\n") }
                } else {
                    append("Accept-Ranges: none\r\n")
                }
                contentLengthHeader?.let { append("Content-Length: $it\r\n") }
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: *\r\n")
                append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges, Content-Type\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: $features\r\n")
                if (entry.isLive) append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headerText.toByteArray(StandardCharsets.US_ASCII))
            output.flush()

            if (method != "HEAD" && body != null) {
                val isUnboundedLive = entry.isLive || contentLengthHeader == null
                body.byteStream().use { upstream ->
                    val buffer = ByteArray(if (isLiveAudio) 8 * 1024 else 16 * 1024)
                    while (true) {
                        val read = upstream.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        if (isUnboundedLive) output.flush()
                    }
                    output.flush()
                }
            }
        }
    }

    /**
     * Fallback for legacy Shoutcast v1 HTTP radio servers returning "ICY 200 OK",
     * which OkHttp strictly rejects with ProtocolException.
     */
    private fun serveRawShoutcastHttpStream(
        entry: RegisteredCastEntry,
        upstreamUrl: String,
        output: BufferedOutputStream
    ) {
        val uri = runCatching { URI(upstreamUrl) }.getOrNull() ?: return
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return
        if (!upstreamUrl.startsWith("http://", ignoreCase = true)) return
        if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(upstreamUrl)) return
        val port = if (uri.port > 0) uri.port else 80
        val rawPath = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            if (!uri.rawQuery.isNullOrEmpty()) {
                append('?')
                append(uri.rawQuery)
            }
        }
        val ua = entry.headers.entries.firstOrNull { it.key.equals("user-agent", ignoreCase = true) }?.value
            ?: "KoolTVMeGa5/5.0"

        Socket().use { sock ->
            sock.connect(java.net.InetSocketAddress(host, port), 10_000)
            sock.soTimeout = 30_000
            val out = sock.getOutputStream()
            val req = "GET $rawPath HTTP/1.0\r\nHost: $host:$port\r\nUser-Agent: $ua\r\nIcy-MetaData: 0\r\nConnection: close\r\n\r\n"
            out.write(req.toByteArray(StandardCharsets.US_ASCII))
            out.flush()

            val inp = BufferedInputStream(sock.getInputStream(), 16 * 1024)
            val headText = readHttpHeaders(inp) ?: return
            val lines = headText.split("\r\n")
            val contentTypeLine = lines.firstOrNull { it.startsWith("content-type:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
            val cleanMime = normalizeAudioMimeType(contentTypeLine, entry.mimeType)
            val features = buildDlnaContentFeaturesHeader(cleanMime, isLive = true)
            val respHeader = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $cleanMime\r\n")
                append("Accept-Ranges: none\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: *\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: $features\r\n")
                append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
                append("Cache-Control: no-cache, no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(respHeader.toByteArray(StandardCharsets.US_ASCII))
            output.flush()

            val buf = ByteArray(8 * 1024)
            while (true) {
                val read = inp.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                output.flush()
            }
        }
    }

    private fun executeUpstreamWithFallbacks(
        client: OkHttpClient,
        upstreamUrl: String,
        clientMethod: String,
        entryHeaders: Map<String, String>,
        clientRangeHeader: String?
    ): Response {
        var useMethod = clientMethod
        var activeRange = clientRangeHeader

        if (useMethod == "HEAD") {
            val req = buildUpstreamRequest(upstreamUrl, "HEAD", entryHeaders, activeRange)
            val outcome = runCatching { client.newCall(req).execute() }
            if (outcome.isSuccess) {
                val resp = outcome.getOrThrow()
                if (resp.code !in HEAD_FALLBACK_CODES) return resp
                resp.close()
            }
            useMethod = "GET"
        }

        if (!activeRange.isNullOrBlank()) {
            val req = buildUpstreamRequest(upstreamUrl, useMethod, entryHeaders, activeRange)
            val outcome = runCatching { client.newCall(req).execute() }
            if (outcome.isSuccess) {
                val resp = outcome.getOrThrow()
                if (resp.code !in RANGE_RETRY_CODES) return resp
                resp.close()
            }
            activeRange = null
        }

        return client.newCall(buildUpstreamRequest(upstreamUrl, useMethod, entryHeaders, activeRange)).execute()
    }

    private fun buildUpstreamRequest(
        upstreamUrl: String,
        method: String,
        entryHeaders: Map<String, String>,
        rangeHeader: String?
    ): Request {
        val builder = Request.Builder().url(upstreamUrl)
        if (method == "HEAD") builder.head() else builder.get()
        entryHeaders.forEach { (k, v) ->
            if (k.isNotBlank() &&
                v.isNotBlank() &&
                !k.equals("Host", ignoreCase = true) &&
                !k.equals("Icy-MetaData", ignoreCase = true)
            ) {
                builder.header(k, v)
            }
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private fun isPlaylistResponse(
        upstreamUrl: String,
        contentType: String,
        body: okhttp3.ResponseBody?
    ): Boolean {
        val lowerType = contentType.lowercase(Locale.US)
        val cleanUrl = upstreamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        if (lowerType.contains("mpegurl") ||
            lowerType.contains("m3u8") ||
            cleanUrl.endsWith(".m3u8") ||
            (cleanUrl.endsWith("master.txt") && cleanUrl.contains("/m3u8/"))
        ) {
            return true
        }
        if (body == null) return false
        val len = body.contentLength()
        if (len > 4L * 1024L * 1024L) return false
        return runCatching {
            val peek = body.source().peek()
            peek.request(32L)
            val available = minOf(32L, peek.buffer.size)
            if (available <= 0L) return@runCatching false
            peek.readUtf8(available).trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")
        }.getOrDefault(false)
    }

    private fun writeStaticResponse(
        output: BufferedOutputStream,
        contentType: String,
        bytes: ByteArray,
        headOnly: Boolean
    ) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly && bytes.isNotEmpty()) {
            output.write(bytes)
        }
        output.flush()
    }

    private fun writeDlnaImageResponse(
        output: BufferedOutputStream,
        contentType: String,
        bytes: ByteArray,
        isPng: Boolean,
        headOnly: Boolean
    ) {
        val features = buildDlnaImageContentFeaturesHeader(isPng = isPng)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("transferMode.dlna.org: Interactive\r\n")
            append("contentFeatures.dlna.org: $features\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Cache-Control: public, max-age=30\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly && bytes.isNotEmpty()) {
            output.write(bytes)
        }
        output.flush()
    }

    private fun sanitizeHostHeader(hostHeader: String?): String? {
        val trimmed = hostHeader?.trim()?.replace("\r", "")?.replace("\n", "").orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 64) return null
        val allowed = trimmed.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == ':' || it == '-' }
        return if (allowed) trimmed else null
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var p1 = 0
        var p2 = 0
        var p3 = 0
        while (baos.size() < 16_384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
            p3 = p2
            p2 = p1
            p1 = b
        }
        return baos.toString(StandardCharsets.US_ASCII.name())
    }

    private fun extractQueryParam(query: String, name: String): String? {
        if (query.isBlank()) return null
        return query.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
    }

    private fun writeSimpleError(output: BufferedOutputStream, code: Int, reason: String) {
        val header = "HTTP/1.1 $code $reason\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }
}
