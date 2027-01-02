package com.example.player.timeshift

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.example.data.network.SharedHttpClients
import com.example.data.remote.InMemorySessionCookieJar
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import okhttp3.Response
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Lokaler Loopback-HTTP-Timeshift-Proxy (`127.0.0.1:<ephemeralPort>`).
 *
 * - **HLS-Streams (`.m3u8`)**: Pollt die Upstream-Playlist kontinuierlich im Hintergrund
 *   (auch während Pause!), lädt neue Segmente in den [TimeshiftRingBufferStore] und liefert
 *   eine wachsende DVR-Playlist ohne `#EXT-X-ENDLIST` aus. So unterstützt ExoPlayer echtes
 *   Pause/Resume, Spulen im gesamten Ringbuffer und „Zurück zu Live“.
 * - **Kontinuierliche HTTP/MPEG-TS-Streams**: Schreibt den eingehenden Datenstrom in feste
 *   Chunk-Dateien auf Disk und bedient ExoPlayer über `/stream.ts` (inkl. `?from=<byteOffset>`
 *   und HTTP-`Range` für Rücksprünge im Ringbuffer).
 * - **Nicht-proxybare Streams** (DRM, SAMPLE-AES, 401/403, HTML, Timeout): Sauberer Abbruch
 *   und Rückgabe eines Fallbacks ohne Crash.
 */
class TimeshiftStreamProxy(
    private val context: Context
) {
    private data class ParsedHlsVariant(
        val uri: String,
        val bandwidth: Long,
        val height: Int,
        val codecs: String
    )

    private data class ParsedHlsSegmentRef(
        val absoluteUrl: String,
        val durationSec: Double,
        val programDateTime: String?,
        val mapUrl: String?,
        val keyMethod: String?,
        val keyUri: String?,
        val keyIv: String?,
        val isDiscontinuity: Boolean
    )

    private class ActiveSession(
        val generation: Long,
        val token: String,
        val port: Int,
        val originalUrl: String,
        val headers: Map<String, String>,
        val defaultUserAgent: String?,
        val profile: TimeshiftProfile,
        val store: TimeshiftRingBufferStore,
        val httpClient: OkHttpClient,
        val isHls: Boolean,
        val upstreamContentType: String,
        val baseUrlForHls: HttpUrl?
    ) {
        val cancelled = AtomicBoolean(false)
        val reconnectCount = AtomicInteger(0)
        val dataWaitLock = Object()
        val activeCalls = ConcurrentHashMap.newKeySet<Call>()
        val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()
        val downloadedSegmentIds = LinkedHashMap<String, Boolean>()
        val mapAssetIdByUrl = ConcurrentHashMap<String, String>()
        val keyAssetIdByUrl = ConcurrentHashMap<String, String>()

        @Volatile
        var targetDurationSec: Int = 4

        @Volatile
        var hasIndependentSegments: Boolean = false

        @Volatile
        var usesFmp4InitMap: Boolean = false

        @Volatile
        var workerThread: Thread? = null

        @Volatile
        var initialStartSelected: Boolean = false

        @Volatile
        var initialReady: Boolean = false

        @Volatile
        var fatalError: String? = null

        @Volatile
        var streamEndedNormally: Boolean = false

        fun registerCall(call: Call) {
            if (cancelled.get()) {
                runCatching { call.cancel() }
            } else {
                activeCalls.add(call)
            }
        }

        fun unregisterCall(call: Call) {
            activeCalls.remove(call)
        }

        fun notifyDataArrived() {
            synchronized(dataWaitLock) {
                dataWaitLock.notifyAll()
            }
        }

        fun cancelAll() {
            cancelled.set(true)
            activeCalls.forEach { call -> runCatching { call.cancel() } }
            activeCalls.clear()
            activeClientSockets.forEach { sock -> runCatching { sock.close() } }
            activeClientSockets.clear()
            workerThread?.interrupt()
            notifyDataArrived()
        }
    }

    private val sessionLock = Any()
    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    private var serverPort: Int = -1

    @Volatile
    private var activeSession: ActiveSession? = null

    private val lockGuard = Any()
    private var recordingWakeLock: PowerManager.WakeLock? = null
    private var recordingWifiLock: WifiManager.WifiLock? = null

    private val clientExecutor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "TimeshiftProxyClient").apply {
            isDaemon = true
        }
    }

    private fun acquireRecordingLocks() {
        synchronized(lockGuard) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pm != null && (recordingWakeLock == null || recordingWakeLock?.isHeld == false)) {
                    recordingWakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "DiablosEdition::TimeshiftRecordingWakeLock"
                    ).apply {
                        setReferenceCounted(false)
                        acquire(6L * 60L * 60L * 1_000L) // 6h Sicherheitslimit
                    }
                }
            }
            runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wm != null && (recordingWifiLock == null || recordingWifiLock?.isHeld == false)) {
                    @Suppress("DEPRECATION")
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    recordingWifiLock = wm.createWifiLock(
                        mode,
                        "DiablosEdition::TimeshiftRecordingWifiLock"
                    ).apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            }
        }
    }

    private fun releaseRecordingLocks() {
        synchronized(lockGuard) {
            runCatching {
                recordingWakeLock?.let { if (it.isHeld) it.release() }
            }
            recordingWakeLock = null
            runCatching {
                recordingWifiLock?.let { if (it.isHeld) it.release() }
            }
            recordingWifiLock = null
        }
    }

    /**
     * Startet eine neue Timeshift-Proxy-Sitzung für [streamUrl]. Beendet zuvor sauber
     * jede ältere Sitzung und leert `cacheDir/timeshift/`.
     */
    fun startSession(
        streamUrl: String,
        headers: Map<String, String>,
        profile: TimeshiftProfile,
        mimeHint: String? = null,
        defaultUserAgent: String? = null
    ): TimeshiftPrepareResult {
        val trimmedUrl = streamUrl.trim()
        if (!isProxyableScheme(trimmedUrl)) {
            return TimeshiftPrepareResult.Fallback(
                directUrl = streamUrl,
                reason = "Protokoll nicht proxybar",
                profile = profile
            )
        }

        detachActiveSessionForCleanup()?.run()

        val port = ensureServerStarted()
        if (port <= 0) {
            return TimeshiftPrepareResult.Fallback(
                directUrl = streamUrl,
                reason = "Lokaler Timeshift-Port nicht verfügbar",
                profile = profile
            )
        }

        val generation = sessionGeneration.incrementAndGet()
        val token = UUID.randomUUID().toString().replace("-", "").take(20)
        val rootDir = TimeshiftRingBufferStore.resolveSessionDir(context, "${generation}_$token")

        val store = TimeshiftRingBufferStore(
            rootDir = rootDir,
            limitBytes = profile.ringBufferLimitBytes,
            minFreeDiskReserveBytes = profile.minFreeDiskReserveBytes,
            chunkTargetBytes = profile.chunkTargetBytes
        )
        val httpClient = buildHttpClient(profile)
        val cleanHeaders = sanitizeRequestHeaders(headers)

        return try {
            val probeOutcome = probeUpstreamType(
                client = httpClient,
                url = trimmedUrl,
                headers = cleanHeaders,
                mimeHint = mimeHint,
                defaultUserAgent = defaultUserAgent
            )
            when (probeOutcome) {
                is ProbeOutcome.Unsupported -> {
                    store.closeAndClearAll()
                    TimeshiftPrepareResult.Fallback(
                        directUrl = streamUrl,
                        reason = probeOutcome.reason,
                        profile = profile
                    )
                }
                is ProbeOutcome.Hls -> {
                    val session = ActiveSession(
                        generation = generation,
                        token = token,
                        port = port,
                        originalUrl = probeOutcome.mediaPlaylistUrl,
                        headers = cleanHeaders,
                        defaultUserAgent = defaultUserAgent,
                        profile = profile,
                        store = store,
                        httpClient = httpClient,
                        isHls = true,
                        upstreamContentType = "application/vnd.apple.mpegurl",
                        baseUrlForHls = probeOutcome.mediaPlaylistUrl.toHttpUrlOrNull()
                    )
                    synchronized(sessionLock) {
                        if (generation != sessionGeneration.get()) {
                            session.cancelAll()
                            store.closeAndClearAll()
                            return TimeshiftPrepareResult.Fallback(streamUrl, "Sitzung ersetzt", profile)
                        }
                        activeSession = session
                    }
                    acquireRecordingLocks()
                    startHlsRecorderWorker(session, probeOutcome.initialPlaylistBody)
                    val ready = awaitInitialBuffer(session, timeoutMs = 8_500L)
                    if (!ready || session.fatalError != null) {
                        val reason = session.fatalError ?: "HLS-Timeshift-Startzeitüberschreitung"
                        stopAndCleanupIfGeneration(generation)
                        TimeshiftPrepareResult.Fallback(streamUrl, reason, profile)
                    } else {
                        TimeshiftPrepareResult.Proxied(
                            localUrl = "http://127.0.0.1:$port/ts/$token/index.m3u8",
                            isHls = true,
                            mimeType = "application/vnd.apple.mpegurl",
                            profile = profile
                        )
                    }
                }
                is ProbeOutcome.ContinuousStream -> {
                    val session = ActiveSession(
                        generation = generation,
                        token = token,
                        port = port,
                        originalUrl = probeOutcome.resolvedUrl,
                        headers = cleanHeaders,
                        defaultUserAgent = defaultUserAgent,
                        profile = profile,
                        store = store,
                        httpClient = httpClient,
                        isHls = false,
                        upstreamContentType = probeOutcome.contentType,
                        baseUrlForHls = null
                    )
                    synchronized(sessionLock) {
                        if (generation != sessionGeneration.get()) {
                            runCatching { probeOutcome.openCall.cancel() }
                            runCatching { probeOutcome.openResponse.close() }
                            session.cancelAll()
                            store.closeAndClearAll()
                            return TimeshiftPrepareResult.Fallback(streamUrl, "Sitzung ersetzt", profile)
                        }
                        activeSession = session
                    }
                    acquireRecordingLocks()
                    startChunkStreamWorker(
                        session = session,
                        initialCall = probeOutcome.openCall,
                        initialResponse = probeOutcome.openResponse,
                        initialStream = probeOutcome.openInputStream,
                        initialPrefix = probeOutcome.sniffedPrefix
                    )
                    val ready = awaitInitialBuffer(session, timeoutMs = 7_500L)
                    if (!ready || session.fatalError != null) {
                        val reason = session.fatalError ?: "Stream-Timeshift-Startzeitüberschreitung"
                        stopAndCleanupIfGeneration(generation)
                        TimeshiftPrepareResult.Fallback(streamUrl, reason, profile)
                    } else {
                        TimeshiftPrepareResult.Proxied(
                            localUrl = "http://127.0.0.1:$port/ts/$token/stream.ts",
                            isHls = false,
                            mimeType = probeOutcome.contentType,
                            profile = profile
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            safeLogWarn("Timeshift-Proxy-Start fehlgeschlagen: ${t.message}")
            stopAndCleanupIfGeneration(generation)
            TimeshiftPrepareResult.Fallback(
                directUrl = streamUrl,
                reason = t.message?.take(60) ?: "Timeshift-Proxy-Fehler",
                profile = profile
            )
        }
    }

    /**
     * Erzeugt eine lokale Seek-URL für kontinuierliche `.ts`-Streams ab einem Byte-Offset.
     */
    fun buildChunkSeekUrl(byteOffset: Long): String? {
        val session = activeSession ?: return null
        val port = serverPort
        if (session.isHls || port <= 0 || session.cancelled.get()) return null
        val safeOffset = byteOffset.coerceAtLeast(session.store.getOldestAvailableByteOffset())
        return "http://127.0.0.1:$port/ts/${session.token}/stream.ts?from=$safeOffset"
    }

    fun currentStats(): RingBufferStats? = activeSession?.store?.getStats()

    fun currentReconnectCount(): Int = activeSession?.reconnectCount?.get() ?: 0

    fun isSessionActive(): Boolean = activeSession?.let { !it.cancelled.get() } == true

    fun isHlsSession(): Boolean = activeSession?.isHls == true

    fun estimateByteOffsetForSecondsAgo(secondsAgo: Long): Long? {
        val session = activeSession ?: return null
        if (session.isHls || session.cancelled.get()) return null
        return session.store.estimateByteOffsetForSecondsAgo(secondsAgo)
    }

    /**
     * Löst die aktuelle Sitzung synchron ab und liefert einen isolierten Cleanup-Task zurück,
     * der ausschließlich diese abgelöste Sitzung beendet und ihr eigenes Unterverzeichnis löscht.
     */
    fun detachActiveSessionForCleanup(): Runnable? {
        val detached: ActiveSession?
        synchronized(sessionLock) {
            sessionGeneration.incrementAndGet()
            detached = activeSession
            activeSession = null
        }
        releaseRecordingLocks()
        return detached?.let { session ->
            Runnable {
                session.cancelAll()
                session.store.closeAndClearAll()
            }
        }
    }

    /**
     * Schließt die laufende Sitzung, trennt alle Upstream-/Client-Verbindungen und löscht
     * sämtliche Dateien im Timeshift-Ordner.
     */
    fun stopAndCleanup() {
        val cleanupTask = detachActiveSessionForCleanup()
        if (cleanupTask != null) {
            cleanupTask.run()
        } else {
            TimeshiftRingBufferStore.clearDirectory(context)
        }
    }

    private fun stopAndCleanupIfGeneration(expectedGen: Long) {
        val sessionToStop: ActiveSession?
        synchronized(sessionLock) {
            if (sessionGeneration.get() != expectedGen) return
            sessionGeneration.incrementAndGet()
            sessionToStop = activeSession
            activeSession = null
        }
        releaseRecordingLocks()
        if (sessionToStop != null) {
            sessionToStop.cancelAll()
            sessionToStop.store.closeAndClearAll()
        }
    }

    private sealed class ProbeOutcome {
        data class Hls(val mediaPlaylistUrl: String, val initialPlaylistBody: String) : ProbeOutcome()
        class ContinuousStream(
            val resolvedUrl: String,
            val contentType: String,
            val openCall: Call,
            val openResponse: Response,
            val openInputStream: InputStream,
            val sniffedPrefix: ByteArray
        ) : ProbeOutcome()
        data class Unsupported(val reason: String) : ProbeOutcome()
    }

    private fun probeUpstreamType(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        mimeHint: String?,
        defaultUserAgent: String?
    ): ProbeOutcome {
        val lowerUrl = url.lowercase()
        val lowerHint = mimeHint.orEmpty().lowercase()
        val looksLikeHls = lowerUrl.contains(".m3u8") ||
            lowerHint.contains("mpegurl") ||
            lowerHint.contains("m3u8")

        val request = buildOkHttpRequest(url, headers, defaultUserAgent)
        val call = client.newCall(request)
        val response = call.execute()
        var closeResponse = true
        try {
            if (!response.isSuccessful) {
                return ProbeOutcome.Unsupported("HTTP ${response.code} beim Timeshift-Probe")
            }
            val finalUrl = response.request.url.toString()
            val body = response.body ?: return ProbeOutcome.Unsupported("Leere Antwort")
            val contentType = body.contentType()?.toString()?.lowercase().orEmpty()

            if (contentType.contains("text/html") || contentType.contains("application/json")) {
                return ProbeOutcome.Unsupported("Nicht-Stream-Antwort ($contentType)")
            }
            if (lowerUrl.contains(".mpd") || contentType.contains("dash+xml")) {
                return ProbeOutcome.Unsupported("DASH direkt wiedergegeben")
            }

            val isHlsHeaderHint = looksLikeHls ||
                contentType.contains("mpegurl") ||
                finalUrl.lowercase().contains(".m3u8")

            if (isHlsHeaderHint) {
                val manifestText = readLimitedUtf8(body.byteStream(), maxBytes = 2 * 1024 * 1024)
                if (!manifestText.contains("#EXTM3U")) {
                    return ProbeOutcome.Unsupported("Ungültiges HLS-Manifest")
                }
                if (hasUnsupportedDrm(manifestText)) {
                    return ProbeOutcome.Unsupported("DRM-geschützter Stream")
                }
                return if (manifestText.contains("#EXT-X-STREAM-INF")) {
                    resolveMasterPlaylistVariant(client, finalUrl, manifestText, headers, defaultUserAgent)
                } else {
                    ProbeOutcome.Hls(finalUrl, manifestText)
                }
            }

            // Body-Sniffing für tokenisierte URLs ohne .m3u8-Endung / text/plain / octet-stream
            val rawStream = body.byteStream()
            val sniffBuf = ByteArray(8192)
            var sniffedLen = 0
            while (sniffedLen < sniffBuf.size) {
                val r = rawStream.read(sniffBuf, sniffedLen, sniffBuf.size - sniffedLen)
                if (r <= 0) break
                sniffedLen += r
                if (sniffedLen >= 64) {
                    val trimmedPreview = sniffBuf.copyOf(sniffedLen)
                    if (isHlsManifestBytes(trimmedPreview, sniffedLen)) {
                        break
                    }
                    // MPEG-TS Sync-Byte 0x47 früh erkannt -> sofort weiterreichen ohne Warten
                    if (sniffBuf[0] == 0x47.toByte()) {
                        break
                    }
                }
            }
            if (sniffedLen <= 0) {
                return ProbeOutcome.Unsupported("Leerer Stream")
            }

            if (isHlsManifestBytes(sniffBuf, sniffedLen)) {
                val rest = readLimitedBytes(rawStream, maxBytes = 2 * 1024 * 1024 - sniffedLen)
                val fullManifest = ByteArray(sniffedLen + rest.size).also {
                    System.arraycopy(sniffBuf, 0, it, 0, sniffedLen)
                    System.arraycopy(rest, 0, it, sniffedLen, rest.size)
                }.toString(Charsets.UTF_8)
                if (hasUnsupportedDrm(fullManifest)) {
                    return ProbeOutcome.Unsupported("DRM-geschützter Stream")
                }
                return if (fullManifest.contains("#EXT-X-STREAM-INF")) {
                    resolveMasterPlaylistVariant(client, finalUrl, fullManifest, headers, defaultUserAgent)
                } else {
                    ProbeOutcome.Hls(finalUrl, fullManifest)
                }
            }

            if (contentType.contains("text/") && sniffBuf[0] != 0x47.toByte()) {
                return ProbeOutcome.Unsupported("Text-Antwort statt Stream ($contentType)")
            }

            // Kontinuierlicher HTTP-/MPEG-TS-Stream: offene Verbindung direkt an Worker übergeben (kein Double-Connect!)
            val resolvedType = when {
                contentType.contains("mp2t") || contentType.contains("mpegts") -> "video/mp2t"
                contentType.startsWith("video/") -> contentType.substringBefore(';').trim()
                else -> "video/mp2t"
            }
            closeResponse = false
            return ProbeOutcome.ContinuousStream(
                resolvedUrl = finalUrl,
                contentType = resolvedType,
                openCall = call,
                openResponse = response,
                openInputStream = rawStream,
                sniffedPrefix = sniffBuf.copyOf(sniffedLen)
            )
        } finally {
            if (closeResponse) {
                runCatching { response.close() }
            }
        }
    }

    private fun resolveMasterPlaylistVariant(
        client: OkHttpClient,
        masterUrl: String,
        masterBody: String,
        headers: Map<String, String>,
        defaultUserAgent: String?
    ): ProbeOutcome {
        val base = masterUrl.toHttpUrlOrNull()
            ?: return ProbeOutcome.Unsupported("Ungültige Master-URL")
        val lines = masterBody.lines().map { it.trim() }
        val variants = mutableListOf<ParsedHlsVariant>()
        var pendingInf: String? = null
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                pendingInf = line
            } else if (pendingInf != null && line.isNotEmpty() && !line.startsWith("#")) {
                val absUrl = base.resolve(line)?.toString()
                if (absUrl != null) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(pendingInf)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val resHeight = Regex("RESOLUTION=\\d+x(\\d+)").find(pendingInf)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val codecs = Regex("CODECS=\"([^\"]+)\"").find(pendingInf)?.groupValues?.getOrNull(1).orEmpty()
                    variants.add(ParsedHlsVariant(absUrl, bw, resHeight, codecs))
                }
                pendingInf = null
            }
        }
        if (variants.isEmpty()) {
            return ProbeOutcome.Unsupported("Keine abspielbare HLS-Variante")
        }

        // Bevorzuge robuste H.264-Variante bis 1080p für schwache Leitungen
        val preferred = variants
            .filter { it.height in 1..1080 }
            .sortedWith(
                compareByDescending<ParsedHlsVariant> { it.codecs.contains("avc1", ignoreCase = true) }
                    .thenByDescending { it.height in 540..1080 }
                    .thenBy { kotlin.math.abs(it.bandwidth - 2_800_000L) }
            )
            .firstOrNull() ?: variants.first()

        val variantReq = buildOkHttpRequest(preferred.uri, headers, defaultUserAgent)
        client.newCall(variantReq).execute().use { res ->
            if (!res.isSuccessful) {
                return ProbeOutcome.Unsupported("Varianten-Fehler HTTP ${res.code}")
            }
            val body = res.body?.byteStream()?.let { readLimitedUtf8(it, maxBytes = 2 * 1024 * 1024) }.orEmpty()
            if (!body.contains("#EXTM3U") || hasUnsupportedDrm(body)) {
                return ProbeOutcome.Unsupported("HLS-Variante nicht proxybar")
            }
            return ProbeOutcome.Hls(res.request.url.toString(), body)
        }
    }

    private fun startHlsRecorderWorker(session: ActiveSession, initialManifest: String) {
        val thread = Thread({
            var currentManifestText: String? = initialManifest
            var retryAttempt = 0
            try {
                while (!session.cancelled.get()) {
                    val bodyToProcess = currentManifestText ?: run {
                        try {
                            fetchTextWithCancellation(session, session.originalUrl)
                        } catch (e: IOException) {
                            if (session.cancelled.get()) return@Thread
                            retryAttempt++
                            session.reconnectCount.incrementAndGet()
                            if (retryAttempt > session.profile.reconnectMaxRetries) {
                                if (!session.initialReady) {
                                    session.fatalError = "HLS-Verbindung fehlgeschlagen"
                                    session.notifyDataArrived()
                                    return@Thread
                                }
                                retryAttempt = session.profile.reconnectMaxRetries
                            }
                            sleepSafely(computeBackoffDelayMs(session.profile, retryAttempt))
                            null
                        }
                    }
                    currentManifestText = null

                    if (bodyToProcess != null) {
                        if (!bodyToProcess.contains("#EXTM3U")) {
                            if (!session.initialReady) {
                                session.fatalError = "Ungültiges HLS-Format"
                                session.notifyDataArrived()
                                return@Thread
                            }
                        } else if (hasUnsupportedDrm(bodyToProcess)) {
                            session.fatalError = "DRM-Stream erkannt"
                            session.notifyDataArrived()
                            return@Thread
                        } else {
                            retryAttempt = 0
                            processHlsMediaPlaylist(session, bodyToProcess)
                            if (bodyToProcess.contains("#EXT-X-ENDLIST")) {
                                session.streamEndedNormally = true
                                session.initialReady = true
                                session.notifyDataArrived()
                                return@Thread
                            }
                        }
                    }

                    val pollMs = ((session.targetDurationSec.coerceIn(2, 8)) * 500L).coerceIn(1_000L, 3_500L)
                    sleepSafely(pollMs)
                }
            } catch (_: InterruptedException) {
                // Reguläres Beenden
            } catch (t: Throwable) {
                if (!session.cancelled.get() && !session.initialReady) {
                    session.fatalError = t.message?.take(60) ?: "HLS-Recorder-Fehler"
                    session.notifyDataArrived()
                }
                safeLogWarn("HLS-Recorder beendet: ${t.message}")
            }
        }, "TimeshiftHlsRecorder").apply {
            isDaemon = true
        }
        session.workerThread = thread
        thread.start()
    }

    private fun processHlsMediaPlaylist(session: ActiveSession, manifestText: String) {
        val baseUrl = session.baseUrlForHls ?: return
        val lines = manifestText.lines().map { it.trim() }

        var parsedTargetDur = session.targetDurationSec
        var mediaSeq = 0L
        var activeMapUrl: String? = null
        var activeKeyMethod: String? = null
        var activeKeyUri: String? = null
        var activeKeyIv: String? = null
        var pendingDur = 4.0
        var pendingProgramDateTime: String? = null
        var pendingDiscontinuity = false
        val segmentRefs = mutableListOf<ParsedHlsSegmentRef>()

        for (line in lines) {
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    parsedTargetDur = line.substringAfter(':').trim().toDoubleOrNull()?.toInt()?.coerceIn(1, 30) ?: parsedTargetDur
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: mediaSeq
                }
                line == "#EXT-X-INDEPENDENT-SEGMENTS" -> {
                    session.hasIndependentSegments = true
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uriAttr = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.getOrNull(1)
                    activeMapUrl = uriAttr?.let { baseUrl.resolve(it)?.toString() }
                    if (activeMapUrl != null) {
                        session.usesFmp4InitMap = true
                    }
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    activeKeyMethod = Regex("METHOD=([^,\\s]+)").find(line)?.groupValues?.getOrNull(1)
                    val uriAttr = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.getOrNull(1)
                    activeKeyUri = uriAttr?.let { baseUrl.resolve(it)?.toString() }
                    activeKeyIv = Regex("IV=([^,\\s]+)").find(line)?.groupValues?.getOrNull(1)
                }
                line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    pendingProgramDateTime = line.substringAfter(':').trim()
                }
                line == "#EXT-X-DISCONTINUITY" -> {
                    pendingDiscontinuity = true
                }
                line.startsWith("#EXTINF:") -> {
                    pendingDur = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull()?.coerceAtLeast(0.1) ?: 4.0
                }
                !line.startsWith("#") -> {
                    val absUrl = baseUrl.resolve(line)?.toString()
                    if (absUrl != null) {
                        segmentRefs.add(
                            ParsedHlsSegmentRef(
                                absoluteUrl = absUrl,
                                durationSec = pendingDur,
                                programDateTime = pendingProgramDateTime,
                                mapUrl = activeMapUrl,
                                keyMethod = activeKeyMethod,
                                keyUri = activeKeyUri,
                                keyIv = activeKeyIv,
                                isDiscontinuity = pendingDiscontinuity
                            )
                        )
                    }
                    pendingProgramDateTime = null
                    pendingDiscontinuity = false
                }
            }
        }

        session.targetDurationSec = parsedTargetDur

        val lastSeenIdx = synchronized(session.downloadedSegmentIds) {
            segmentRefs.indexOfLast { session.downloadedSegmentIds.containsKey(shortHash(it.absoluteUrl)) }
        }
        val (startIdx, endExclusive, discontinuityOnFirst) = selectNextHlsSegmentIndices(
            segmentCount = segmentRefs.size,
            lastSeenIndex = lastSeenIdx,
            initialStartSelected = session.initialStartSelected
        )
        if (!session.initialStartSelected && segmentRefs.isNotEmpty()) {
            session.store.setInitialHlsSequenceIfEmpty(mediaSeq + startIdx)
            session.initialStartSelected = true
        }

        for (idx in startIdx until endExclusive) {
            if (session.cancelled.get()) return
            val segRef = segmentRefs[idx]
            val segId = shortHash(segRef.absoluteUrl)
            synchronized(session.downloadedSegmentIds) {
                if (session.downloadedSegmentIds.containsKey(segId)) continue
            }

            // Optionales Init-Segment (`#EXT-X-MAP`) lokal speichern
            val mapAssetId = segRef.mapUrl?.let { mapUrl ->
                ensureAuxAssetDownloaded(
                    session = session,
                    url = mapUrl,
                    cache = session.mapAssetIdByUrl,
                    extension = "mp4",
                    contentType = "video/mp4"
                )
            }

            // Optionaler AES-128 Key lokal speichern & URI umschreiben (absolute Loopback-URL)
            val rewrittenKeyLine = if (segRef.keyMethod.equals("AES-128", ignoreCase = true) && segRef.keyUri != null) {
                val keyId = ensureAuxAssetDownloaded(
                    session = session,
                    url = segRef.keyUri,
                    cache = session.keyAssetIdByUrl,
                    extension = "key",
                    contentType = "application/octet-stream"
                )
                if (keyId == null) {
                    if (!session.initialReady) {
                        session.fatalError = "AES-Key nicht abrufbar"
                        session.notifyDataArrived()
                        return
                    }
                    continue
                }
                val ivPart = segRef.keyIv?.let { ",IV=$it" }.orEmpty()
                "#EXT-X-KEY:METHOD=AES-128,URI=\"http://127.0.0.1:${session.port}/ts/${session.token}/key/$keyId.key\"$ivPart"
            } else if (segRef.keyMethod.equals("NONE", ignoreCase = true)) {
                "#EXT-X-KEY:METHOD=NONE"
            } else {
                null
            }

            val bytes = try {
                fetchBytesWithCancellation(session, segRef.absoluteUrl)
            } catch (e: IOException) {
                if (session.cancelled.get()) return
                safeLogWarn("HLS-Segment übersprungen ($segId): ${e.message}")
                continue
            }

            val extension = inferSegmentExtension(segRef.absoluteUrl)
            val isDiscontinuity = segRef.isDiscontinuity || (discontinuityOnFirst && idx == startIdx)
            val saved = session.store.writeHlsSegment(
                id = segId,
                bytes = bytes,
                durationSec = segRef.durationSec,
                extension = extension,
                programDateTime = segRef.programDateTime,
                mapAssetId = mapAssetId,
                keyLineRewritten = rewrittenKeyLine,
                isDiscontinuity = isDiscontinuity
            )
            if (saved != null) {
                synchronized(session.downloadedSegmentIds) {
                    session.downloadedSegmentIds[segId] = true
                    while (session.downloadedSegmentIds.size > 4_000) {
                        val oldestKey = session.downloadedSegmentIds.entries.firstOrNull()?.key ?: break
                        session.downloadedSegmentIds.remove(oldestKey)
                    }
                }
                if (!session.initialReady) {
                    session.initialReady = true
                    session.notifyDataArrived()
                }
            }
        }
    }

    private fun ensureAuxAssetDownloaded(
        session: ActiveSession,
        url: String,
        cache: ConcurrentHashMap<String, String>,
        extension: String,
        contentType: String
    ): String? {
        cache[url]?.let { return it }
        val id = shortHash(url)
        val bytes = try {
            fetchBytesWithCancellation(session, url)
        } catch (e: IOException) {
            safeLogWarn("HLS-Asset Download fehlgeschlagen ($url): ${e.message}")
            return null
        }
        val asset = session.store.writeHlsAuxAsset(id, bytes, extension, contentType) ?: return null
        cache[url] = asset.id
        return asset.id
    }

    private fun startChunkStreamWorker(
        session: ActiveSession,
        initialCall: Call? = null,
        initialResponse: Response? = null,
        initialStream: InputStream? = null,
        initialPrefix: ByteArray? = null
    ) {
        val thread = Thread({
            var retryAttempt = 0
            val buffer = ByteArray(64 * 1024)
            var pendingCall = initialCall
            var pendingResponse = initialResponse
            var pendingStream = initialStream
            var pendingPrefix = initialPrefix
            try {
                while (!session.cancelled.get()) {
                    try {
                        if (pendingResponse != null && pendingStream != null) {
                            val res = pendingResponse
                            val stream = pendingStream
                            val call = pendingCall
                            val prefix = pendingPrefix
                            pendingCall = null
                            pendingResponse = null
                            pendingStream = null
                            pendingPrefix = null
                            if (call != null) session.registerCall(call)
                            try {
                                res.use {
                                    retryAttempt = 0
                                    if (prefix != null && prefix.isNotEmpty()) {
                                        session.store.appendStreamBytes(prefix, 0, prefix.size)
                                        if (!session.initialReady && session.store.getTotalStreamBytesWritten() >= 32 * 1024L) {
                                            session.initialReady = true
                                        }
                                        session.notifyDataArrived()
                                    }
                                    while (!session.cancelled.get()) {
                                        val read = stream.read(buffer)
                                        if (read == -1) break
                                        if (read > 0) {
                                            session.store.appendStreamBytes(buffer, 0, read)
                                            if (!session.initialReady && session.store.getTotalStreamBytesWritten() >= 32 * 1024L) {
                                                session.initialReady = true
                                            }
                                            session.notifyDataArrived()
                                        }
                                    }
                                }
                            } finally {
                                if (call != null) session.unregisterCall(call)
                            }
                        } else {
                            val request = buildOkHttpRequest(
                                session.originalUrl,
                                session.headers,
                                session.defaultUserAgent
                            )
                            val call = session.httpClient.newCall(request)
                            session.registerCall(call)
                            try {
                                call.execute().use { res ->
                                    if (!res.isSuccessful) {
                                        throw IOException("HTTP ${res.code}")
                                    }
                                    val stream = res.body?.byteStream() ?: throw IOException("Leerer Stream")
                                    retryAttempt = 0
                                    while (!session.cancelled.get()) {
                                        val read = stream.read(buffer)
                                        if (read == -1) break
                                        if (read > 0) {
                                            session.store.appendStreamBytes(buffer, 0, read)
                                            if (!session.initialReady && session.store.getTotalStreamBytesWritten() >= 32 * 1024L) {
                                                session.initialReady = true
                                            }
                                            session.notifyDataArrived()
                                        }
                                    }
                                }
                            } finally {
                                session.unregisterCall(call)
                            }
                        }
                    } catch (e: IOException) {
                        if (session.cancelled.get()) return@Thread
                        retryAttempt++
                        session.reconnectCount.incrementAndGet()
                        safeLogWarn("Timeshift Stream-Reconnect #$retryAttempt: ${e.message}")
                        if (retryAttempt > session.profile.reconnectMaxRetries) {
                            if (!session.initialReady) {
                                session.fatalError = "Stream-Verbindung fehlgeschlagen"
                                session.notifyDataArrived()
                                return@Thread
                            }
                            retryAttempt = session.profile.reconnectMaxRetries
                        }
                        sleepSafely(computeBackoffDelayMs(session.profile, retryAttempt))
                    }
                    if (!session.cancelled.get()) {
                        session.reconnectCount.incrementAndGet()
                        sleepSafely(450L)
                    }
                }
            } catch (_: InterruptedException) {
                // Reguläres Beenden
            } finally {
                runCatching { pendingCall?.cancel() }
                runCatching { pendingResponse?.close() }
                session.notifyDataArrived()
            }
        }, "TimeshiftChunkRecorder").apply {
            isDaemon = true
        }
        session.workerThread = thread
        thread.start()
    }

    private fun awaitInitialBuffer(session: ActiveSession, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(session.dataWaitLock) {
            while (!session.cancelled.get() && !session.initialReady && session.fatalError == null) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                try {
                    session.dataWaitLock.wait(min(remaining, 250L))
                } catch (_: InterruptedException) {
                    return false
                }
            }
        }
        return session.initialReady && !session.cancelled.get()
    }

    @Synchronized
    private fun ensureServerStarted(): Int {
        if (serverSocket != null && serverPort > 0 && serverSocket?.isClosed == false) {
            return serverPort
        }
        return try {
            val loopback = InetAddress.getByName("127.0.0.1")
            val sock = ServerSocket(0, 32, loopback)
            serverSocket = sock
            serverPort = sock.localPort
            acceptThread = Thread({ acceptLoop(sock) }, "TimeshiftProxyAccept").apply {
                isDaemon = true
                start()
            }
            serverPort
        } catch (t: Throwable) {
            safeLogWarn("Timeshift-ServerSocket Start fehlgeschlagen: ${t.message}")
            -1
        }
    }

    private fun acceptLoop(sock: ServerSocket) {
        while (!sock.isClosed) {
            val client = try {
                sock.accept()
            } catch (_: IOException) {
                break
            }
            clientExecutor.execute { handleClientSocket(client) }
        }
    }

    private fun handleClientSocket(client: Socket) {
        val session = activeSession
        if (session == null || session.cancelled.get()) {
            runCatching { client.close() }
            return
        }
        session.activeClientSockets.add(client)
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            var rangeHeader: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(':').trim()
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")
            val prefix = "/ts/${session.token}/"
            if (!path.startsWith(prefix)) {
                writeSimpleResponse(client.getOutputStream(), 403, "Forbidden", "text/plain", "Forbidden".toByteArray())
                return
            }

            val subPath = path.removePrefix(prefix)
            val isHead = method == "HEAD"

            when {
                subPath == "index.m3u8" && session.isHls -> serveHlsPlaylist(client.getOutputStream(), session, isHead)
                subPath.startsWith("seg/") && session.isHls -> {
                    val segId = subPath.removePrefix("seg/").substringBefore('.')
                    val file = session.store.getHlsSegmentFile(segId)
                    if (file == null) {
                        writeSimpleResponse(client.getOutputStream(), 404, "Not Found", "text/plain", ByteArray(0))
                    } else {
                        serveFile(client.getOutputStream(), file, inferMimeForFile(file), isHead)
                    }
                }
                (subPath.startsWith("aux/") || subPath.startsWith("key/")) && session.isHls -> {
                    val assetId = subPath.substringAfter('/').substringBefore('.')
                    val asset = session.store.getHlsAuxAsset(assetId)
                    if (asset == null) {
                        writeSimpleResponse(client.getOutputStream(), 404, "Not Found", "text/plain", ByteArray(0))
                    } else {
                        serveFile(client.getOutputStream(), asset.file, asset.contentType, isHead)
                    }
                }
                subPath == "stream.ts" && !session.isHls -> {
                    serveContinuousStream(client.getOutputStream(), session, query, rangeHeader, isHead)
                }
                else -> {
                    writeSimpleResponse(client.getOutputStream(), 404, "Not Found", "text/plain", ByteArray(0))
                }
            }
        } catch (_: Throwable) {
            // Client hat Verbindung getrennt oder Sender wurde gewechselt
        } finally {
            session.activeClientSockets.remove(client)
            runCatching { client.close() }
        }
    }

    private fun serveHlsPlaylist(rawOut: OutputStream, session: ActiveSession, isHead: Boolean) {
        val (segments, firstSeq) = session.store.getHlsSegmentsSnapshot()
        val maxDur = segments.maxOfOrNull { it.durationSec }?.let { kotlin.math.ceil(it).toInt() }
            ?: session.targetDurationSec
        val targetDur = maxOf(session.targetDurationSec, maxDur).coerceAtLeast(1)

        val sb = StringBuilder(segments.size * 96 + 160)
        sb.append("#EXTM3U\n")
        sb.append("#EXT-X-VERSION:").append(if (session.usesFmp4InitMap) 7 else 3).append('\n')
        sb.append("#EXT-X-TARGETDURATION:").append(targetDur).append('\n')
        sb.append("#EXT-X-MEDIA-SEQUENCE:").append(firstSeq).append('\n')
        if (session.hasIndependentSegments) {
            sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n")
        }

        var lastMapId: String? = null
        var lastKeyLine: String? = null
        for (seg in segments) {
            if (seg.isDiscontinuity) {
                sb.append("#EXT-X-DISCONTINUITY\n")
            }
            if (seg.mapAssetId != null && seg.mapAssetId != lastMapId) {
                sb.append("#EXT-X-MAP:URI=\"http://127.0.0.1:")
                    .append(session.port)
                    .append("/ts/")
                    .append(session.token)
                    .append("/aux/")
                    .append(seg.mapAssetId)
                    .append(".mp4\"\n")
                lastMapId = seg.mapAssetId
            }
            if (seg.keyLineRewritten != null && seg.keyLineRewritten != lastKeyLine) {
                sb.append(seg.keyLineRewritten).append('\n')
                lastKeyLine = seg.keyLineRewritten
            }
            if (!seg.programDateTime.isNullOrBlank()) {
                sb.append("#EXT-X-PROGRAM-DATE-TIME:").append(seg.programDateTime).append('\n')
            }
            val segExt = seg.file.extension.ifBlank { "ts" }
            sb.append("#EXTINF:").append(String.format(java.util.Locale.US, "%.3f", seg.durationSec)).append(",\n")
            sb.append("http://127.0.0.1:")
                .append(session.port)
                .append("/ts/")
                .append(session.token)
                .append("/seg/")
                .append(seg.id)
                .append('.')
                .append(segExt)
                .append('\n')
        }
        if (session.streamEndedNormally) {
            sb.append("#EXT-X-ENDLIST\n")
        }
        val payload = sb.toString().toByteArray(Charsets.UTF_8)
        writeSimpleResponse(
            rawOut,
            200,
            "OK",
            "application/vnd.apple.mpegurl",
            if (isHead) ByteArray(0) else payload,
            overrideContentLength = payload.size.toLong()
        )
    }

    private fun serveContinuousStream(
        rawOut: OutputStream,
        session: ActiveSession,
        query: String,
        rangeHeader: String?,
        isHead: Boolean
    ) {
        val fromQuery = query.split('&')
            .firstOrNull { it.startsWith("from=") }
            ?.substringAfter('=')
            ?.toLongOrNull()
        val fromRange = rangeHeader
            ?.takeIf { it.startsWith("bytes=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.substringBefore('-')
            ?.trim()
            ?.toLongOrNull()
        val oldest = session.store.getOldestAvailableByteOffset()
        var readOffset = (fromQuery ?: fromRange ?: oldest).coerceAtLeast(oldest)

        val out = BufferedOutputStream(rawOut, 64 * 1024)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(session.upstreamContentType).append("\r\n")
            append("Accept-Ranges: none\r\n")
            append("Cache-Control: no-store, no-cache\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.flush()
        if (isHead) return

        val buf = ByteArray(64 * 1024)
        while (!session.cancelled.get()) {
            val (count, actualOffset) = session.store.readStreamAtOffset(readOffset, buf, 0, buf.size)
            if (count > 0) {
                out.write(buf, 0, count)
                out.flush()
                readOffset = actualOffset + count
            } else {
                synchronized(session.dataWaitLock) {
                    if (!session.cancelled.get()) {
                        try {
                            session.dataWaitLock.wait(250L)
                        } catch (_: InterruptedException) {
                            return
                        }
                    }
                }
            }
        }
    }

    private fun serveFile(rawOut: OutputStream, file: File, contentType: String, isHead: Boolean) {
        val length = file.length()
        val out = BufferedOutputStream(rawOut, 64 * 1024)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(length).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        if (!isHead) {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        out.flush()
    }

    private fun writeSimpleResponse(
        rawOut: OutputStream,
        code: Int,
        status: String,
        contentType: String,
        body: ByteArray,
        overrideContentLength: Long? = null
    ) {
        val out = BufferedOutputStream(rawOut, 16 * 1024)
        val len = overrideContentLength ?: body.size.toLong()
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(len).append("\r\n")
            append("Cache-Control: no-store, no-cache\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            out.write(body)
        }
        out.flush()
    }

    private fun fetchTextWithCancellation(session: ActiveSession, url: String): String {
        val bytes = fetchBytesWithCancellation(session, url)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun fetchBytesWithCancellation(session: ActiveSession, url: String): ByteArray {
        val req = buildOkHttpRequest(url, session.headers, session.defaultUserAgent)
        val call = session.httpClient.newCall(req)
        session.registerCall(call)
        return try {
            call.execute().use { res ->
                if (!res.isSuccessful) {
                    throw IOException("HTTP ${res.code} für $url")
                }
                res.body?.bytes() ?: throw IOException("Leerer Body")
            }
        } finally {
            session.unregisterCall(call)
        }
    }

    private fun buildHttpClient(profile: TimeshiftProfile): OkHttpClient {
        return SharedHttpClients.newBuilder()
            .cache(null)
            .cookieJar(InMemorySessionCookieJar.sharedInstance)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(profile.connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(profile.readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun buildOkHttpRequest(
        url: String,
        headers: Map<String, String>,
        defaultUserAgent: String? = null
    ): Request {
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                if (k.equals("user-agent", ignoreCase = true)) {
                    hasUserAgent = true
                }
                builder.header(k, v)
            }
        }
        if (!hasUserAgent && !defaultUserAgent.isNullOrBlank()) {
            builder.header("User-Agent", defaultUserAgent)
        }
        return builder.build()
    }

    private fun readLimitedUtf8(stream: InputStream, maxBytes: Int): String {
        return readLimitedBytes(stream, maxBytes).toString(Charsets.UTF_8)
    }

    private fun readLimitedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val cap = maxBytes.coerceAtLeast(0)
        val baos = ByteArrayOutputStream(min(cap, 32 * 1024))
        val buf = ByteArray(8192)
        var total = 0
        while (total < cap) {
            val toRead = min(buf.size, cap - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            baos.write(buf, 0, n)
            total += n
        }
        return baos.toByteArray()
    }

    companion object {
        private const val TAG = "TimeshiftStreamProxy"

        internal fun isProxyableScheme(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.startsWith("http://") || lower.startsWith("https://")
        }

        internal fun isLocalLoopbackUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.startsWith("http://127.0.0.1") ||
                lower.startsWith("http://localhost") ||
                lower.startsWith("http://[::1]")
        }

        internal fun isHlsManifestBytes(bytes: ByteArray, length: Int): Boolean {
            if (length <= 0) return false
            val text = bytes.copyOf(length.coerceAtMost(bytes.size)).toString(Charsets.UTF_8)
            val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            return trimmed.startsWith("#EXTM3U")
        }

        /**
         * Wählt streng vorwärts laufende HLS-Segment-Indizes aus, um Rücksprünge
         * in PTS/DTS (schwarzes Bild / eingefrorener Decoder) zuverlässig zu verhindern.
         */
        internal fun selectNextHlsSegmentIndices(
            segmentCount: Int,
            lastSeenIndex: Int,
            initialStartSelected: Boolean
        ): Triple<Int, Int, Boolean> {
            if (segmentCount <= 0) return Triple(0, 0, false)
            return when {
                !initialStartSelected -> Triple((segmentCount - 3).coerceAtLeast(0), segmentCount, false)
                lastSeenIndex >= 0 -> Triple((lastSeenIndex + 1).coerceAtMost(segmentCount), segmentCount, false)
                else -> Triple((segmentCount - 3).coerceAtLeast(0), segmentCount, true)
            }
        }

        internal fun hasUnsupportedDrm(manifest: String): Boolean {
            val upper = manifest.uppercase()
            return upper.contains("METHOD=SAMPLE-AES") ||
                upper.contains("EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED") || // Widevine
                upper.contains("SKD://") // FairPlay
        }

        private fun sanitizeRequestHeaders(raw: Map<String, String>): Map<String, String> {
            return buildMap {
                raw.forEach { (key, value) ->
                    val lower = key.trim().lowercase()
                    if (lower.isNotEmpty() &&
                        lower != "host" &&
                        lower != "content-length" &&
                        lower != "connection" &&
                        lower != "accept-encoding" &&
                        lower != "range"
                    ) {
                        put(key, value)
                    }
                }
            }
        }

        private fun inferSegmentExtension(url: String): String {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".m4s") -> "m4s"
                path.endsWith(".mp4") -> "mp4"
                path.endsWith(".aac") -> "aac"
                path.endsWith(".fmp4") -> "mp4"
                else -> "ts"
            }
        }

        private fun inferMimeForFile(file: File): String {
            return when (file.extension.lowercase()) {
                "m4s", "mp4" -> "video/mp4"
                "aac" -> "audio/aac"
                "key" -> "application/octet-stream"
                else -> "video/mp2t"
            }
        }

        private fun computeBackoffDelayMs(profile: TimeshiftProfile, attempt: Int): Long {
            val factor = 1L shl (attempt - 1).coerceIn(0, 4)
            return (profile.reconnectBaseDelayMs * factor).coerceAtMost(profile.reconnectMaxDelayMs)
        }

        private fun shortHash(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return buildString(16) {
                for (i in 0 until 8) {
                    append(String.format("%02x", digest[i]))
                }
            }
        }

        private fun sleepSafely(ms: Long) {
            if (ms <= 0L) return
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        private fun safeLogWarn(message: String) {
            try {
                Log.w(TAG, message)
            } catch (_: Throwable) {
                // JVM Unit-Test-Umgebung
            }
        }
    }
}
