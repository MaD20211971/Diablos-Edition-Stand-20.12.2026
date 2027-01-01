package com.example.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Restricted HTTP client strictly for LAN Cast device communication (DLNA, Roku, AirPlay, Kodi).
 * Never follows redirects to external/public addresses.
 */
internal object CastLanHttp {

    val client: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val req = chain.request()
            if (!isAllowedLanHost(req.url.host)) {
                throw IOException("Cast-Steuerung nur für lokale Netzwerkgeräte erlaubt: ${req.url.host}")
            }
            chain.proceed(req)
        }
        .build()

    fun isAllowedLanHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']')
        if (host.isEmpty()) return false
        if (host.equals("localhost", ignoreCase = true) || host.endsWith(".local", ignoreCase = true)) {
            return true
        }
        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
    }

    fun xmlEscape(raw: String): String = buildString(raw.length + 16) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}

/**
 * UPnP / DLNA AVTransport & RenderingControl SOAP facade delegating to [DlnaCompatibilityEngine].
 */
object DlnaCastController {

    internal fun buildDidlLiteMetadata(endpoint: CastMediaEndpoint): String {
        return DlnaCompatibilityEngine.buildDidlLiteMetadata(
            url = endpoint.streamUrl,
            title = endpoint.title,
            mimeType = endpoint.mimeType,
            isLive = endpoint.isLive,
            isAudioOnly = endpoint.isAudioOnly,
            posterUrl = endpoint.localArtUrl?.takeIf { it.isNotBlank() } ?: endpoint.posterUrl
        )
    }

    internal fun buildSoapEnvelope(
        serviceType: String,
        action: String,
        innerXml: String
    ): String = DlnaCompatibilityEngine.buildSoapEnvelope(serviceType, action, innerXml)

    fun playMedia(
        device: CastDevice,
        endpoint: CastMediaEndpoint,
        preferTsBridge: Boolean = true
    ): Result<Unit> = DlnaCompatibilityEngine.playMediaWithFallback(device, endpoint, preferTsBridge).map { Unit }

    fun play(device: CastDevice): Result<Unit> = DlnaCompatibilityEngine.play(device)

    fun pause(device: CastDevice): Result<Unit> = DlnaCompatibilityEngine.pause(device)

    fun stop(device: CastDevice): Result<Unit> = DlnaCompatibilityEngine.stop(device)

    fun seekToSeconds(device: CastDevice, positionSeconds: Long): Result<Unit> =
        DlnaCompatibilityEngine.seekToSeconds(device, positionSeconds)

    fun setVolume(device: CastDevice, volumeFraction: Float): Result<Unit> =
        DlnaCompatibilityEngine.setVolume(device, volumeFraction)

    fun setMuted(device: CastDevice, muted: Boolean): Result<Unit> =
        DlnaCompatibilityEngine.setMuted(device, muted)

    fun queryStatus(device: CastDevice): DlnaCompatibilityEngine.DlnaStatusSnapshot? =
        DlnaCompatibilityEngine.queryStatus(device)
}

/**
 * Roku External Control Protocol (ECP) controller using Play on Roku (channel 15985).
 */
object RokuCastController {

    private val EMPTY_BODY = ByteArray(0).toRequestBody(null)

    internal fun buildPlayOnRokuPath(
        endpoint: CastMediaEndpoint,
        useLaunch: Boolean
    ): String {
        val action = if (useLaunch) "launch" else "input"
        val encodedUrl = URLEncoder.encode(endpoint.streamUrl, StandardCharsets.UTF_8.name())
        val encodedName = URLEncoder.encode(endpoint.title, StandardCharsets.UTF_8.name())
        val typeFlag = if (endpoint.isAudioOnly) "a" else "v"
        val format = when {
            endpoint.isAudioOnly && endpoint.mimeType.contains("aac", ignoreCase = true) -> "aac"
            endpoint.isAudioOnly -> "mp3"
            endpoint.mimeType.contains("mpegurl", ignoreCase = true) ||
                endpoint.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) -> "hls"
            endpoint.streamUrl.substringBefore('?').endsWith(".mkv", ignoreCase = true) -> "mkv"
            endpoint.streamUrl.substringBefore('?').endsWith(".ts", ignoreCase = true) -> "ts"
            else -> "mp4"
        }
        return "/$action/15985?t=$typeFlag&u=$encodedUrl&videoName=$encodedName&videoFormat=$format"
    }

    fun playMedia(device: CastDevice, endpoint: CastMediaEndpoint): Result<Unit> = runCatching {
        val base = "http://${device.host}:${device.port}"
        val inputUrl = base + buildPlayOnRokuPath(endpoint, useLaunch = false)
        val inputOk = postNoBody(inputUrl)
        if (!inputOk) {
            val launchUrl = base + buildPlayOnRokuPath(endpoint, useLaunch = true)
            if (!postNoBody(launchUrl)) {
                throw IOException(
                    "Roku lehnte Play-on-Roku ab. Prüfe auf dem Roku unter Einstellungen → System → Erweiterte Systemeinstellungen → Steuerung durch mobile Apps (Aktiviert)."
                )
            }
        }
    }

    fun sendKeypress(device: CastDevice, key: String): Result<Unit> = runCatching {
        val url = "http://${device.host}:${device.port}/keypress/$key"
        if (!postNoBody(url)) {
            throw IOException("Roku Befehl $key fehlgeschlagen")
        }
    }

    private fun postNoBody(url: String): Boolean {
        val req = Request.Builder().url(url).post(EMPTY_BODY).build()
        return runCatching {
            CastLanHttp.client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}

/**
 * AirPlay HTTP video/audio playback controller (Apple TV / AirReceiver / AirPlay Smart TVs).
 */
object AirPlayCastController {

    private val TEXT_PARAMS = "text/parameters".toMediaType()
    private val EMPTY_BODY = ByteArray(0).toRequestBody(null)
    private val DEVICE_ID = "0x${UUID.randomUUID().toString().replace("-", "").take(12).uppercase(Locale.US)}"

    @Volatile
    private var sessionId: String = UUID.randomUUID().toString()

    internal fun buildPlayPayload(streamUrl: String, startPosition: Double = 0.0): String {
        return "Content-Location: $streamUrl\nStart-Position: ${String.format(Locale.US, "%.6f", startPosition)}\n"
    }

    fun playMedia(device: CastDevice, endpoint: CastMediaEndpoint): Result<Unit> = runCatching {
        sessionId = UUID.randomUUID().toString()
        val payload = buildPlayPayload(endpoint.streamUrl, 0.0)
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/play")
            .post(payload.toRequestBody(TEXT_PARAMS))
            .header("User-Agent", "MediaControl/1.0")
            .header("X-Apple-Device-ID", DEVICE_ID)
            .header("X-Apple-Session-ID", sessionId)
            .build()
        CastLanHttp.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 403 || resp.code == 470) {
                    throw IOException("AirPlay 2 Empfänger erfordert HomeKit-Kopplung/Code (HTTP ${resp.code}). Nutze alternativ Web-Cast oder DLNA.")
                }
                throw IOException("AirPlay Wiedergabe fehlgeschlagen (HTTP ${resp.code})")
            }
        }
    }

    fun setRate(device: CastDevice, playing: Boolean): Result<Unit> = runCatching {
        val value = if (playing) "1.000000" else "0.000000"
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/rate?value=$value")
            .post(EMPTY_BODY)
            .header("User-Agent", "MediaControl/1.0")
            .header("X-Apple-Device-ID", DEVICE_ID)
            .header("X-Apple-Session-ID", sessionId)
            .build()
        CastLanHttp.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("AirPlay Rate fehlgeschlagen (HTTP ${resp.code})")
        }
    }

    fun scrub(device: CastDevice, positionSeconds: Long): Result<Unit> = runCatching {
        val pos = positionSeconds.coerceAtLeast(0L)
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/scrub?position=$pos.000000")
            .post(EMPTY_BODY)
            .header("User-Agent", "MediaControl/1.0")
            .header("X-Apple-Device-ID", DEVICE_ID)
            .header("X-Apple-Session-ID", sessionId)
            .build()
        CastLanHttp.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("AirPlay Seek fehlgeschlagen (HTTP ${resp.code})")
        }
    }

    fun stop(device: CastDevice): Result<Unit> = runCatching {
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/stop")
            .post(EMPTY_BODY)
            .header("User-Agent", "MediaControl/1.0")
            .header("X-Apple-Device-ID", DEVICE_ID)
            .header("X-Apple-Session-ID", sessionId)
            .build()
        CastLanHttp.client.newCall(req).execute().use { /* ignore close status */ }
    }
}

/**
 * Kodi JSON-RPC 2.0 HTTP API controller with dynamic active playerid resolution (Video=1, Audio=0).
 */
object KodiCastController {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val rpcCounter = AtomicInteger(1)

    internal fun buildPlayerOpenJson(streamUrl: String): String {
        val root = JSONObject()
        root.put("jsonrpc", "2.0")
        root.put("id", rpcCounter.getAndIncrement())
        root.put("method", "Player.Open")
        val item = JSONObject().put("file", streamUrl)
        root.put("params", JSONObject().put("item", item))
        return root.toString()
    }

    fun playMedia(device: CastDevice, endpoint: CastMediaEndpoint): Result<Unit> = runCatching {
        sendRpc(device, buildPlayerOpenJson(endpoint.streamUrl))
    }

    fun togglePlayPause(device: CastDevice): Result<Unit> = runCatching {
        val playerId = resolveActivePlayerId(device)
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", "Player.PlayPause")
            .put("params", JSONObject().put("playerid", playerId))
            .toString()
        sendRpc(device, body)
    }

    fun stop(device: CastDevice): Result<Unit> = runCatching {
        val playerId = resolveActivePlayerId(device)
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", "Player.Stop")
            .put("params", JSONObject().put("playerid", playerId))
            .toString()
        sendRpc(device, body)
    }

    fun seekBySeconds(device: CastDevice, deltaSeconds: Int): Result<Unit> = runCatching {
        val playerId = resolveActivePlayerId(device)
        val step = if (deltaSeconds >= 0) "smallforward" else "smallbackward"
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", "Player.Seek")
            .put("params", JSONObject().put("playerid", playerId).put("value", step))
            .toString()
        sendRpc(device, body)
    }

    fun setVolume(device: CastDevice, volumeFraction: Float): Result<Unit> = runCatching {
        val level = (volumeFraction.coerceIn(0f, 1f) * 100f).toInt()
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", "Application.SetVolume")
            .put("params", JSONObject().put("volume", level))
            .toString()
        sendRpc(device, body)
    }

    fun setMuted(device: CastDevice, muted: Boolean): Result<Unit> = runCatching {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", "Application.SetMute")
            .put("params", JSONObject().put("mute", muted))
            .toString()
        sendRpc(device, body)
    }

    private fun resolveActivePlayerId(device: CastDevice): Int {
        return runCatching {
            val body = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", rpcCounter.getAndIncrement())
                .put("method", "Player.GetActivePlayers")
                .toString()
            val resp = sendRpc(device, body)
            val arr = JSONObject(resp).optJSONArray("result")
            if (arr != null && arr.length() > 0) {
                arr.optJSONObject(0)?.optInt("playerid", 1) ?: 1
            } else {
                1
            }
        }.getOrDefault(1)
    }

    private fun sendRpc(device: CastDevice, payload: String): String {
        val url = device.controlUrl?.takeIf { it.isNotBlank() }
            ?: "http://${device.host}:${device.port}/jsonrpc"
        val builder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        val effectiveAuth = device.authHeader
            ?: CastSavedDeviceStore.buildBasicAuthHeader(device.username, device.password)
        effectiveAuth?.takeIf { it.isNotBlank() }?.let {
            builder.header("Authorization", it)
        }
        CastLanHttp.client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                if (resp.code == 401) {
                    throw IOException("Kodi erfordert Benutzername & Passwort (HTTP 401)")
                }
                throw IOException("Kodi JSON-RPC Fehler (HTTP ${resp.code})")
            }
            return text
        }
    }
}

/**
 * Direct CastV2 TLS sender (port 8009, Default Media Receiver CC1AD845) with full
 * PING/PONG heartbeat keep-alive, background status reader, real SEEK, Mute, and STOP.
 * Works on Chromecasts, Android TV, Google TV, and Nest Hubs even without Google Play Services.
 */
object CastV2DirectController {

    private const val DEFAULT_RECEIVER_APP_ID = "CC1AD845"
    private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
    private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
    private const val SENDER_ID = "sender-0"
    private const val RECEIVER_ID = "receiver-0"

    private val reqId = AtomicInteger(1)
    private val lock = Any()
    private val writeLock = Any()
    private val sessionAlive = AtomicBoolean(false)

    private var activeSocket: SSLSocket? = null
    private var activeOut: DataOutputStream? = null
    private var activeTransportId: String? = null
    private var activeAppSessionId: String? = null
    private var activeMediaSessionId: Int? = null
    private var lastKnownPositionSec: Double = 0.0
    private var heartbeatThread: Thread? = null
    private var readerThread: Thread? = null

    fun playMedia(device: CastDevice, endpoint: CastMediaEndpoint): Result<Unit> = runCatching {
        if (!CastLanHttp.isAllowedLanHost(device.host)) {
            throw IOException("Google Cast Gerät außerhalb des lokalen Netzwerks")
        }
        disconnect()
        val sslSocket = openCastSocket(device.host, device.port.takeIf { it > 0 } ?: 8009)
        val out = DataOutputStream(sslSocket.outputStream)
        val inp = DataInputStream(sslSocket.inputStream)

        synchronized(lock) {
            activeSocket = sslSocket
            activeOut = out
            lastKnownPositionSec = (endpoint.startPositionMs / 1000.0).coerceAtLeast(0.0)
        }

        // 1. Connect to receiver
        sendMessage(out, SENDER_ID, RECEIVER_ID, NS_CONNECTION, """{"type":"CONNECT"}""")
        // 2. Launch Default Media Receiver
        val launchId = reqId.getAndIncrement()
        sendMessage(
            out,
            SENDER_ID,
            RECEIVER_ID,
            NS_RECEIVER,
            JSONObject()
                .put("type", "LAUNCH")
                .put("appId", DEFAULT_RECEIVER_APP_ID)
                .put("requestId", launchId)
                .toString()
        )

        val (transportId, appSessionId) = waitForTransportAndSession(inp, out)
            ?: throw IOException("Google Cast Receiver hat keine Transport-Session gestartet")
        synchronized(lock) {
            activeTransportId = transportId
            activeAppSessionId = appSessionId
        }

        // 3. Connect to launched receiver app & send LOAD
        sendMessage(out, SENDER_ID, transportId, NS_CONNECTION, """{"type":"CONNECT"}""")
        val metadataObj = JSONObject()
            .put("metadataType", if (endpoint.isAudioOnly) 3 else 0)
            .put("title", endpoint.title)
            .put("subtitle", endpoint.subtitle)
        val castArtUrl = endpoint.localArtUrl?.takeIf { it.isNotBlank() } ?: endpoint.posterUrl
        if (castArtUrl.startsWith("http", ignoreCase = true)) {
            metadataObj.put(
                "images",
                org.json.JSONArray().put(JSONObject().put("url", castArtUrl))
            )
        }
        val mediaObj = JSONObject()
            .put("contentId", endpoint.streamUrl)
            .put("streamType", if (endpoint.isLive) "LIVE" else "BUFFERED")
            .put("contentType", endpoint.mimeType)
            .put("metadata", metadataObj)
        val loadJson = JSONObject()
            .put("type", "LOAD")
            .put("requestId", reqId.getAndIncrement())
            .put("autoplay", true)
            .put("media", mediaObj)
        if (!endpoint.isLive && endpoint.startPositionMs > 0L) {
            loadJson.put("currentTime", endpoint.startPositionMs / 1000.0)
        }
        sendMessage(out, SENDER_ID, transportId, NS_MEDIA, loadJson.toString())

        val mediaSid = waitForMediaSessionId(inp, out)
        synchronized(lock) { activeMediaSessionId = mediaSid }

        // 4. Start background heartbeat (PING every 5 s) & PONG reader so Cast never drops at 15 s!
        sslSocket.soTimeout = 15_000
        startBackgroundKeepAlive(sslSocket, inp, out)
    }

    fun setPlaying(playing: Boolean): Result<Unit> = runCatching {
        val out = synchronized(lock) { activeOut } ?: return@runCatching
        val transportId = synchronized(lock) { activeTransportId } ?: return@runCatching
        val mediaSessionId = synchronized(lock) { activeMediaSessionId } ?: 1
        val cmd = JSONObject()
            .put("type", if (playing) "PLAY" else "PAUSE")
            .put("mediaSessionId", mediaSessionId)
            .put("requestId", reqId.getAndIncrement())
            .toString()
        sendMessage(out, SENDER_ID, transportId, NS_MEDIA, cmd)
    }

    fun seekRelative(deltaSeconds: Int): Result<Unit> = runCatching {
        val out = synchronized(lock) { activeOut } ?: return@runCatching
        val transportId = synchronized(lock) { activeTransportId } ?: return@runCatching
        val mediaSessionId = synchronized(lock) { activeMediaSessionId } ?: 1
        val target = synchronized(lock) {
            lastKnownPositionSec = (lastKnownPositionSec + deltaSeconds).coerceAtLeast(0.0)
            lastKnownPositionSec
        }
        val cmd = JSONObject()
            .put("type", "SEEK")
            .put("mediaSessionId", mediaSessionId)
            .put("currentTime", target)
            .put("requestId", reqId.getAndIncrement())
            .toString()
        sendMessage(out, SENDER_ID, transportId, NS_MEDIA, cmd)
    }

    fun setVolume(volumeFraction: Float): Result<Unit> = runCatching {
        val out = synchronized(lock) { activeOut } ?: return@runCatching
        val cmd = JSONObject()
            .put("type", "SET_VOLUME")
            .put("volume", JSONObject().put("level", volumeFraction.coerceIn(0f, 1f).toDouble()))
            .put("requestId", reqId.getAndIncrement())
            .toString()
        sendMessage(out, SENDER_ID, RECEIVER_ID, NS_RECEIVER, cmd)
    }

    fun setMuted(muted: Boolean): Result<Unit> = runCatching {
        val out = synchronized(lock) { activeOut } ?: return@runCatching
        val cmd = JSONObject()
            .put("type", "SET_VOLUME")
            .put("volume", JSONObject().put("muted", muted))
            .put("requestId", reqId.getAndIncrement())
            .toString()
        sendMessage(out, SENDER_ID, RECEIVER_ID, NS_RECEIVER, cmd)
    }

    fun disconnect() {
        sessionAlive.set(false)
        synchronized(lock) {
            val sock = activeSocket
            val out = activeOut
            val stopId = activeAppSessionId ?: activeTransportId
            if (sock != null && !sock.isClosed && out != null && stopId != null) {
                runCatching {
                    sendMessage(
                        out,
                        SENDER_ID,
                        RECEIVER_ID,
                        NS_RECEIVER,
                        JSONObject()
                            .put("type", "STOP")
                            .put("sessionId", stopId)
                            .put("requestId", reqId.getAndIncrement())
                            .toString()
                    )
                }
            }
            runCatching { heartbeatThread?.interrupt() }
            runCatching { readerThread?.interrupt() }
            runCatching { sock?.close() }
            heartbeatThread = null
            readerThread = null
            activeSocket = null
            activeOut = null
            activeTransportId = null
            activeAppSessionId = null
            activeMediaSessionId = null
        }
    }

    private fun startBackgroundKeepAlive(sock: SSLSocket, inp: DataInputStream, out: DataOutputStream) {
        sessionAlive.set(true)
        val hb = Thread({
            while (sessionAlive.get() && !sock.isClosed) {
                try {
                    Thread.sleep(5_000L)
                    if (!sessionAlive.get() || sock.isClosed) break
                    sendMessage(out, SENDER_ID, RECEIVER_ID, NS_HEARTBEAT, """{"type":"PING"}""")
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {
                    sessionAlive.set(false)
                    break
                }
            }
        }, "CastV2Heartbeat").apply {
            isDaemon = true
            start()
        }

        val reader = Thread({
            try {
                while (sessionAlive.get() && !sock.isClosed) {
                    when (val result = readCastFrameResult(inp)) {
                        is CastFrameReadResult.Timeout -> continue
                        is CastFrameReadResult.Closed -> {
                            sessionAlive.set(false)
                            break
                        }
                        is CastFrameReadResult.Frame -> {
                            val ns = result.namespace
                            val payload = result.payload
                            if (ns == NS_HEARTBEAT && payload.contains("PING")) {
                                runCatching {
                                    sendMessage(out, SENDER_ID, RECEIVER_ID, NS_HEARTBEAT, """{"type":"PONG"}""")
                                }
                            } else if (ns == NS_MEDIA) {
                                runCatching {
                                    val statusArr = JSONObject(payload).optJSONArray("status")
                                    val first = statusArr?.optJSONObject(0)
                                    if (first != null) {
                                        val sid = first.optInt("mediaSessionId", -1)
                                        val pos = first.optDouble("currentTime", -1.0)
                                        synchronized(lock) {
                                            if (sid >= 0) activeMediaSessionId = sid
                                            if (pos >= 0.0) lastKnownPositionSec = pos
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                sessionAlive.set(false)
                runCatching { if (!sock.isClosed) sock.close() }
            }
        }, "CastV2Reader").apply {
            isDaemon = true
            start()
        }

        synchronized(lock) {
            heartbeatThread = hb
            readerThread = reader
        }
    }

    private fun isPrivateLanAddress(host: String): Boolean {
        return runCatching {
            val addr = java.net.InetAddress.getByName(host)
            addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress
        }.getOrDefault(false)
    }

    private fun openCastSocket(host: String, port: Int): SSLSocket {
        val sslContext = if (isPrivateLanAddress(host)) {
            // Chromecast LAN TLS uses device self-signed certificates strictly on private RFC1918/link-local networks.
            val trustLocal = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            SSLContext.getInstance("TLS").apply { init(null, trustLocal, SecureRandom()) }
        } else {
            SSLContext.getDefault()
        }
        val socket = sslContext.socketFactory.createSocket() as SSLSocket
        socket.connect(InetSocketAddress(host, port), 5_000)
        socket.soTimeout = 5_000
        socket.startHandshake()
        return socket
    }

    private fun waitForTransportAndSession(inp: DataInputStream, out: DataOutputStream): Pair<String, String>? {
        repeat(16) {
            val (ns, payload) = readCastFrame(inp) ?: return null
            if (ns == NS_HEARTBEAT && payload.contains("PING")) {
                runCatching { sendMessage(out, SENDER_ID, RECEIVER_ID, NS_HEARTBEAT, """{"type":"PONG"}""") }
                return@repeat
            }
            val json = runCatching { JSONObject(payload) }.getOrNull() ?: return@repeat
            val apps = json.optJSONObject("status")?.optJSONArray("applications")
            if (apps != null && apps.length() > 0) {
                val app = apps.optJSONObject(0)
                val tid = app?.optString("transportId").orEmpty()
                val sid = app?.optString("sessionId").orEmpty().ifBlank { tid }
                if (tid.isNotBlank()) return tid to sid
            }
        }
        return null
    }

    private fun waitForMediaSessionId(inp: DataInputStream, out: DataOutputStream): Int? {
        repeat(12) {
            val (ns, payload) = readCastFrame(inp) ?: return null
            if (ns == NS_HEARTBEAT && payload.contains("PING")) {
                runCatching { sendMessage(out, SENDER_ID, RECEIVER_ID, NS_HEARTBEAT, """{"type":"PONG"}""") }
                return@repeat
            }
            val json = runCatching { JSONObject(payload) }.getOrNull() ?: return@repeat
            val statusArr = json.optJSONArray("status")
            if (statusArr != null && statusArr.length() > 0) {
                val sid = statusArr.optJSONObject(0)?.optInt("mediaSessionId", -1) ?: -1
                if (sid >= 0) return sid
            }
        }
        return null
    }

    internal fun encodeCastMessageProtobuf(
        sourceId: String,
        destinationId: String,
        namespace: String,
        payloadUtf8: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        writeVarintField(baos, 1, 0)
        writeStringField(baos, 2, sourceId)
        writeStringField(baos, 3, destinationId)
        writeStringField(baos, 4, namespace)
        writeVarintField(baos, 5, 0)
        writeStringField(baos, 6, payloadUtf8)
        return baos.toByteArray()
    }

    private fun sendMessage(
        out: DataOutputStream,
        sourceId: String,
        destinationId: String,
        namespace: String,
        payloadUtf8: String
    ) {
        val body = encodeCastMessageProtobuf(sourceId, destinationId, namespace, payloadUtf8)
        synchronized(writeLock) {
            out.writeInt(body.size)
            out.write(body)
            out.flush()
        }
    }

    internal sealed class CastFrameReadResult {
        data class Frame(val namespace: String, val payload: String) : CastFrameReadResult()
        object Timeout : CastFrameReadResult()
        object Closed : CastFrameReadResult()
    }

    internal fun readCastFrameResult(inp: DataInputStream): CastFrameReadResult {
        return try {
            val len = inp.readInt()
            if (len <= 0 || len > 512 * 1024) return CastFrameReadResult.Closed
            val bytes = ByteArray(len)
            inp.readFully(bytes)
            val ns = extractProtobufStringField(bytes, targetField = 4).orEmpty()
            val payload = extractProtobufStringField(bytes, targetField = 6) ?: return CastFrameReadResult.Timeout
            CastFrameReadResult.Frame(ns, payload)
        } catch (_: java.net.SocketTimeoutException) {
            CastFrameReadResult.Timeout
        } catch (_: Exception) {
            CastFrameReadResult.Closed
        }
    }

    private fun readCastFrame(inp: DataInputStream): Pair<String, String>? {
        return when (val r = readCastFrameResult(inp)) {
            is CastFrameReadResult.Frame -> r.namespace to r.payload
            else -> null
        }
    }

    private fun writeVarintField(out: ByteArrayOutputStream, fieldNum: Int, value: Int) {
        writeVarint(out, (fieldNum shl 3) or 0)
        writeVarint(out, value)
    }

    private fun writeStringField(out: ByteArrayOutputStream, fieldNum: Int, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        writeVarint(out, (fieldNum shl 3) or 2)
        writeVarint(out, bytes.size)
        out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, raw: Int) {
        var v = raw
        while ((v and 0x7F.inv()) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    private fun extractProtobufStringField(data: ByteArray, targetField: Int): String? {
        var idx = 0
        while (idx < data.size) {
            val (tag, nextIdx) = readVarint(data, idx) ?: return null
            idx = nextIdx
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            when (wireType) {
                0 -> {
                    val (_, afterVal) = readVarint(data, idx) ?: return null
                    idx = afterVal
                }
                2 -> {
                    val (strLen, start) = readVarint(data, idx) ?: return null
                    if (strLen < 0 || start + strLen > data.size) return null
                    if (fieldNum == targetField) {
                        return String(data, start, strLen, StandardCharsets.UTF_8)
                    }
                    idx = start + strLen
                }
                else -> return null
            }
        }
        return null
    }

    private fun readVarint(data: ByteArray, startIdx: Int): Pair<Int, Int>? {
        var result = 0
        var shift = 0
        var i = startIdx
        while (i < data.size && shift <= 28) {
            val b = data[i++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result to i
            shift += 7
        }
        return null
    }
}
