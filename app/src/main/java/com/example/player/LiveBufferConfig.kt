package com.example.player

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.example.data.remote.InMemorySessionCookieJar
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.min
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Wählbarer Live-TV-Puffer- & Timeshift-Modus (Standard: STABLE_30S).
 * Steuert den Zielabstand zur Live-Kante sowie den Vorlauf- und Rückwärtspuffer
 * für Live-Streams unabhängig vom Disk-Cache-Limit. VOD-Inhalte bleiben unberührt.
 */
enum class LiveBufferMode(
    val storageKey: String,
    val labelDe: String,
    val shortLabel: String,
    val targetOffsetMs: Long,
    val minOffsetMs: Long,
    val maxOffsetMs: Long,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val backBufferMs: Int,
    val descriptionDe: String
) {
    FAST_15S(
        storageKey = "fast_15s",
        labelDe = "Schnell (15 s)",
        shortLabel = "15s",
        targetOffsetMs = 15_000L,
        minOffsetMs = 5_000L,
        maxOffsetMs = 60_000L,
        minBufferMs = 45_000,
        maxBufferMs = 90_000,
        backBufferMs = 15_000,
        descriptionDe = "Geringste Verzögerung zur Live-Kante – ideal bei sehr stabiler Leitung."
    ),
    STABLE_30S(
        storageKey = "stable_30s",
        labelDe = "Stabil (30 s)",
        shortLabel = "30s",
        targetOffsetMs = 30_000L,
        minOffsetMs = 10_000L,
        maxOffsetMs = 180_000L,
        minBufferMs = 90_000,
        maxBufferMs = 210_000,
        backBufferMs = 30_000,
        descriptionDe = "Voreinstellung: 30 s Live-Reserve gegen Mikroruckler & kurze Aussetzer."
    ),
    LARGE_60S(
        storageKey = "large_60s",
        labelDe = "Groß (60 s)",
        shortLabel = "60s",
        targetOffsetMs = 60_000L,
        minOffsetMs = 20_000L,
        maxOffsetMs = 240_000L,
        minBufferMs = 135_000,
        maxBufferMs = 270_000,
        backBufferMs = 45_000,
        descriptionDe = "Hohe Sicherheit bei schwankendem WLAN oder überlasteten Live-Servern."
    ),
    MAX_90S(
        storageKey = "max_90s",
        labelDe = "Maximal (90 s)",
        shortLabel = "90s",
        targetOffsetMs = 90_000L,
        minOffsetMs = 30_000L,
        maxOffsetMs = 300_000L,
        minBufferMs = 180_000,
        maxBufferMs = 360_000,
        backBufferMs = 60_000,
        descriptionDe = "Maximale Live-Reserve (sofern der Sender ein ausreichend großes Live-Fenster liefert)."
    );

    val targetSeconds: Int get() = (targetOffsetMs / 1_000L).toInt()

    companion object {
        fun fromStorageKey(key: String?): LiveBufferMode {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: STABLE_30S
        }
    }
}

/**
 * Zentraler, persistenter Konfigurations-Store für den gewählten Live-TV-Puffer-Modus.
 */
object LiveBufferSettings {
    private const val TAG = "LiveBufferSettings"
    private const val PREFS_NAME = "live_buffer_prefs"
    private const val KEY_BUFFER_MODE = "live_buffer_mode"

    @Volatile
    private var initialized: Boolean = false

    private val _bufferMode = MutableStateFlow(LiveBufferMode.STABLE_30S)
    val bufferMode: StateFlow<LiveBufferMode> = _bufferMode.asStateFlow()

    private val _bufferRebuildRevision = MutableStateFlow(0)
    val bufferRebuildRevision: StateFlow<Int> = _bufferRebuildRevision.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _bufferMode.value = LiveBufferMode.fromStorageKey(prefs.getString(KEY_BUFFER_MODE, null))
        initialized = true
    }

    fun currentMode(): LiveBufferMode = _bufferMode.value

    @Synchronized
    fun setBufferMode(context: Context, mode: LiveBufferMode) {
        ensureInitialized(context)
        if (_bufferMode.value == mode) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_BUFFER_MODE, mode.storageKey).apply()
        _bufferMode.value = mode
        _bufferRebuildRevision.value = _bufferRebuildRevision.value + 1
        safeLogInfo("Live buffer mode set to $mode")
    }

    fun cycleNextMode(context: Context): LiveBufferMode {
        ensureInitialized(context)
        val entries = LiveBufferMode.entries
        val next = entries[(entries.indexOf(_bufferMode.value) + 1) % entries.size]
        setBufferMode(context, next)
        return next
    }

    internal fun resetForTesting(mode: LiveBufferMode = LiveBufferMode.STABLE_30S) {
        initialized = true
        _bufferMode.value = mode
        _bufferRebuildRevision.value = 0
    }

    private fun safeLogInfo(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
            // Plain JVM unit test environment
        }
    }
}

data class ResolvedBufferDurationsMs(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferDurationMs: Int
)

/**
 * Berechnet die effektiven ExoPlayer-Pufferzeiten für die IPTV-Suite ohne den früheren
 * harten 30s/60s-Cap, damit `STABLE`, `WEAK_INTERNET` und der gewählte [LiveBufferMode]
 * tatsächlich greifen.
 */
fun resolveIptvBufferDurationsMs(
    cachingModeMinMs: Int,
    cachingModeMaxMs: Int,
    cachingModePlaybackMs: Int,
    liveBufferMode: LiveBufferMode
): ResolvedBufferDurationsMs {
    val minBuffer = maxOf(cachingModeMinMs, liveBufferMode.minBufferMs).coerceIn(6_000, 240_000)
    val maxBuffer = maxOf(cachingModeMaxMs, liveBufferMode.maxBufferMs, minBuffer + 15_000).coerceIn(20_000, 360_000)
    val playbackStart = cachingModePlaybackMs.coerceIn(800, 7_000)
    val afterRebuffer = (playbackStart * 2).coerceIn(1_800, 10_000)
    return ResolvedBufferDurationsMs(
        minBufferMs = minBuffer,
        maxBufferMs = maxBuffer,
        bufferForPlaybackMs = playbackStart,
        bufferForPlaybackAfterRebufferMs = afterRebuffer,
        backBufferDurationMs = liveBufferMode.backBufferMs
    )
}

enum class LiveBufferHealth {
    HEALTHY,
    BUILDING_OR_LOW,
    SERVER_LIMITED,
    CRITICAL
}

data class LiveBufferStatus(
    val bufferedSecondsAhead: Int,
    val targetSeconds: Int,
    val isServerWindowLimited: Boolean,
    val health: LiveBufferHealth,
    val displayText: String
)

/**
 * Bewertet den gemessenen Live-TV-Vorlauf im Verhältnis zum gewählten Zielwert und
 * erkennt, ob der Vorlauf durch ein kurzes Live-Manifest-Fenster des Senders begrenzt ist.
 */
fun evaluateLiveBufferStatus(
    bufferedSecondsAhead: Int,
    targetSeconds: Int,
    isDynamicLiveWindow: Boolean,
    liveWindowDurationMs: Long,
    currentLiveOffsetMs: Long
): LiveBufferStatus {
    val safeBuffered = bufferedSecondsAhead.coerceAtLeast(0)
    val safeTarget = targetSeconds.coerceAtLeast(5)
    val hasMeasuredWindow = isDynamicLiveWindow && liveWindowDurationMs in 1_000L..600_000L
    val windowSeconds = if (hasMeasuredWindow) (liveWindowDurationMs / 1_000L).toInt() else -1
    val offsetSeconds = if (currentLiveOffsetMs >= 0L) (currentLiveOffsetMs / 1_000L).toInt() else -1

    val nearServerWindowCap = hasMeasuredWindow &&
        safeBuffered < safeTarget - 2 &&
        (
            windowSeconds in 1 until safeTarget && safeBuffered >= (windowSeconds - 4).coerceAtLeast(1) ||
                offsetSeconds in 0 until safeTarget && safeBuffered >= (offsetSeconds - 2).coerceAtLeast(1) && windowSeconds <= safeTarget + 4
            )

    val health = when {
        safeBuffered <= 2 -> LiveBufferHealth.CRITICAL
        nearServerWindowCap -> LiveBufferHealth.SERVER_LIMITED
        safeBuffered >= (safeTarget * 0.7f).toInt().coerceAtLeast(10) -> LiveBufferHealth.HEALTHY
        else -> LiveBufferHealth.BUILDING_OR_LOW
    }

    val displayText = if (nearServerWindowCap) {
        "Puffer: ${safeBuffered}s (Max)"
    } else {
        "Puffer: ${safeBuffered}s / ${safeTarget}s"
    }

    return LiveBufferStatus(
        bufferedSecondsAhead = safeBuffered,
        targetSeconds = safeTarget,
        isServerWindowLimited = nearServerWindowCap,
        health = health,
        displayText = displayText
    )
}

data class LiveBufferProfile(
    val cacheLimitMb: Int,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferDurationMs: Int,
    val retainBackBufferFromKeyframe: Boolean,
    val targetRamBufferBytes: Int,
    val diskCacheBytes: Long,
    val prioritizeTimeOverSizeThresholds: Boolean,
    val liveTargetOffsetMs: Long,
    val liveMaxOffsetMs: Long,
    val liveMinOffsetMs: Long = LIVE_MIN_OFFSET_MS
) {
    companion object {
        const val DEFAULT_CACHE_LIMIT_MB = 256
        const val MAX_CACHE_LIMIT_MB = 512

        const val LIVE_TARGET_OFFSET_MS = 30_000L
        const val LIVE_MIN_OFFSET_MS = 5_000L
        const val LIVE_MAX_OFFSET_MS = 240_000L
        const val LIVE_MIN_PLAYBACK_SPEED = 0.95f
        const val LIVE_MAX_PLAYBACK_SPEED = 1.01f
        const val LIVE_REBUFFER_OFFSET_INCREMENT_MS = 6_000L

        const val HTTP_CONNECT_TIMEOUT_MS = 15_000
        const val HTTP_READ_TIMEOUT_MS = 35_000

        const val STALL_WATCHDOG_TIMEOUT_MS = 22_000L
        const val STABLE_RESET_DELAY_MS = 20_000L
        const val MAX_LIVE_AUTO_RECOVERY_ATTEMPTS = 5

        private const val BYTES_PER_MB = 1024 * 1024
        private const val BYTES_PER_MB_LONG = 1024L * 1024L

        fun forCacheLimit(
            cacheLimitMb: Int,
            deviceMemoryClassMb: Int,
            liveBufferMode: LiveBufferMode = LiveBufferSettings.currentMode()
        ): LiveBufferProfile {
            val normalizedLimitMb = cacheLimitMb.coerceIn(0, MAX_CACHE_LIMIT_MB)
            val safeMemoryClassMb = deviceMemoryClassMb.coerceAtLeast(128)
            val ramRatio = if (safeMemoryClassMb >= 256) 0.48f else 0.36f
            val maxSafeRamMb = ((safeMemoryClassMb * ramRatio).toInt()).coerceAtLeast(16)
            val maxSafeRamBytes = maxSafeRamMb * BYTES_PER_MB
            val isLowRamDevice = safeMemoryClassMb < 256

            val lowRamMinCap = 90_000
            val lowRamMaxCap = 180_000
            val resolvedMin = { base: Int ->
                val wanted = maxOf(base, liveBufferMode.minBufferMs)
                if (isLowRamDevice) wanted.coerceAtMost(lowRamMinCap) else wanted
            }
            val resolvedMax = { base: Int ->
                val wanted = maxOf(base, liveBufferMode.maxBufferMs)
                if (isLowRamDevice) wanted.coerceAtMost(lowRamMaxCap) else wanted
            }

            return when {
                normalizedLimitMb <= 0 -> LiveBufferProfile(
                    cacheLimitMb = 0,
                    minBufferMs = if (isLowRamDevice) minOf(liveBufferMode.minBufferMs, 60_000) else maxOf(45_000, liveBufferMode.minBufferMs),
                    maxBufferMs = if (isLowRamDevice) minOf(liveBufferMode.maxBufferMs, 120_000) else maxOf(90_000, liveBufferMode.maxBufferMs),
                    bufferForPlaybackMs = 1_000,
                    bufferForPlaybackAfterRebufferMs = 2_000,
                    backBufferDurationMs = liveBufferMode.backBufferMs,
                    retainBackBufferFromKeyframe = false,
                    targetRamBufferBytes = minOf(48 * BYTES_PER_MB, maxSafeRamBytes),
                    diskCacheBytes = 0L,
                    prioritizeTimeOverSizeThresholds = true,
                    liveTargetOffsetMs = liveBufferMode.targetOffsetMs,
                    liveMaxOffsetMs = liveBufferMode.maxOffsetMs,
                    liveMinOffsetMs = liveBufferMode.minOffsetMs
                )

                normalizedLimitMb <= 64 -> LiveBufferProfile(
                    cacheLimitMb = normalizedLimitMb,
                    minBufferMs = resolvedMin(45_000),
                    maxBufferMs = resolvedMax(110_000),
                    bufferForPlaybackMs = 1_100,
                    bufferForPlaybackAfterRebufferMs = 2_200,
                    backBufferDurationMs = maxOf(10_000, liveBufferMode.backBufferMs),
                    retainBackBufferFromKeyframe = false,
                    targetRamBufferBytes = minOf(72 * BYTES_PER_MB, maxSafeRamBytes),
                    diskCacheBytes = normalizedLimitMb.toLong() * BYTES_PER_MB_LONG,
                    prioritizeTimeOverSizeThresholds = true,
                    liveTargetOffsetMs = liveBufferMode.targetOffsetMs,
                    liveMaxOffsetMs = liveBufferMode.maxOffsetMs,
                    liveMinOffsetMs = liveBufferMode.minOffsetMs
                )

                normalizedLimitMb <= 128 -> LiveBufferProfile(
                    cacheLimitMb = normalizedLimitMb,
                    minBufferMs = resolvedMin(75_000),
                    maxBufferMs = resolvedMax(150_000),
                    bufferForPlaybackMs = 1_200,
                    bufferForPlaybackAfterRebufferMs = 2_500,
                    backBufferDurationMs = maxOf(15_000, liveBufferMode.backBufferMs),
                    retainBackBufferFromKeyframe = false,
                    targetRamBufferBytes = minOf(112 * BYTES_PER_MB, maxSafeRamBytes),
                    diskCacheBytes = normalizedLimitMb.toLong() * BYTES_PER_MB_LONG,
                    prioritizeTimeOverSizeThresholds = true,
                    liveTargetOffsetMs = liveBufferMode.targetOffsetMs,
                    liveMaxOffsetMs = liveBufferMode.maxOffsetMs,
                    liveMinOffsetMs = liveBufferMode.minOffsetMs
                )

                normalizedLimitMb <= 256 -> LiveBufferProfile(
                    cacheLimitMb = normalizedLimitMb,
                    minBufferMs = resolvedMin(105_000),
                    maxBufferMs = resolvedMax(210_000),
                    bufferForPlaybackMs = 1_300,
                    bufferForPlaybackAfterRebufferMs = 2_800,
                    backBufferDurationMs = maxOf(20_000, liveBufferMode.backBufferMs),
                    retainBackBufferFromKeyframe = false,
                    targetRamBufferBytes = minOf(176 * BYTES_PER_MB, maxSafeRamBytes),
                    diskCacheBytes = normalizedLimitMb.toLong() * BYTES_PER_MB_LONG,
                    prioritizeTimeOverSizeThresholds = true,
                    liveTargetOffsetMs = liveBufferMode.targetOffsetMs,
                    liveMaxOffsetMs = liveBufferMode.maxOffsetMs,
                    liveMinOffsetMs = liveBufferMode.minOffsetMs
                )

                else -> LiveBufferProfile(
                    cacheLimitMb = normalizedLimitMb,
                    minBufferMs = resolvedMin(135_000),
                    maxBufferMs = resolvedMax(270_000),
                    bufferForPlaybackMs = 1_500,
                    bufferForPlaybackAfterRebufferMs = 3_000,
                    backBufferDurationMs = maxOf(30_000, liveBufferMode.backBufferMs),
                    retainBackBufferFromKeyframe = false,
                    targetRamBufferBytes = minOf(240 * BYTES_PER_MB, maxSafeRamBytes),
                    diskCacheBytes = normalizedLimitMb.toLong() * BYTES_PER_MB_LONG,
                    prioritizeTimeOverSizeThresholds = true,
                    liveTargetOffsetMs = liveBufferMode.targetOffsetMs,
                    liveMaxOffsetMs = liveBufferMode.maxOffsetMs,
                    liveMinOffsetMs = liveBufferMode.minOffsetMs
                )
            }
        }

        fun resolveDeviceMemoryClassMb(context: Context): Int {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val baseClass = activityManager?.memoryClass ?: 0
            val isLargeHeap = (context.applicationInfo.flags and ApplicationInfo.FLAG_LARGE_HEAP) != 0
            val resolved = if (isLargeHeap) {
                maxOf(baseClass, activityManager?.largeMemoryClass ?: 0)
            } else {
                baseClass
            }
            return resolved.takeIf { it > 0 } ?: 384
        }
    }
}

fun isPlaylistOrManifestUri(
    uri: Uri?,
    activeRootStreamUrl: String? = null,
    isLiveStream: Boolean = false
): Boolean {
    if (uri == null) return true
    val host = uri.host?.lowercase().orEmpty()
    if (host == "127.0.0.1" || host == "localhost" || host == "::1") {
        return true
    }
    val raw = uri.toString().trim()
    val lowerRaw = raw.lowercase()
    val lowerPath = (uri.path ?: "").lowercase()

    if (lowerPath.endsWith(".m3u8") ||
        lowerPath.endsWith(".m3u") ||
        lowerPath.endsWith(".mpd") ||
        lowerPath.endsWith("master.txt") ||
        lowerPath.endsWith("index.txt") ||
        lowerPath.contains(".m3u8") ||
        lowerPath.contains(".mpd") ||
        lowerPath.endsWith("/manifest") ||
        lowerRaw.contains(".m3u8") ||
        lowerRaw.contains(".mpd")
    ) {
        return true
    }

    // Bypass disk SimpleCache for infinite root LiveTV streams (including continuous .ts HTTP streams)
    // while allowing finite child HLS/DASH media segments (uri != activeRootStreamUrl) to be cached.
    if (isLiveStream && !activeRootStreamUrl.isNullOrBlank() && raw == activeRootStreamUrl.trim()) {
        return true
    }

    val isMediaSegmentExtension = lowerPath.endsWith(".ts") ||
        lowerPath.endsWith(".m4s") ||
        lowerPath.endsWith(".aac") ||
        lowerPath.endsWith(".cmfv") ||
        lowerPath.endsWith(".cmfa") ||
        lowerPath.endsWith(".mp4") ||
        lowerPath.endsWith(".m4v") ||
        lowerPath.endsWith(".mkv") ||
        lowerPath.endsWith(".key")
    if (isMediaSegmentExtension) {
        return false
    }

    return false
}

@OptIn(UnstableApi::class)
class ResilientLiveLoadErrorHandlingPolicy(
    private val mediaMinRetryCount: Int = 12,
    private val manifestMinRetryCount: Int = 10
) : DefaultLoadErrorHandlingPolicy(mediaMinRetryCount) {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int {
        return when (dataType) {
            C.DATA_TYPE_MANIFEST -> manifestMinRetryCount
            else -> mediaMinRetryCount
        }
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (loadErrorInfo.exception is BehindLiveWindowException) {
            return C.TIME_UNSET
        }
        val baseDelay = super.getRetryDelayMsFor(loadErrorInfo)
        if (baseDelay == C.TIME_UNSET) {
            return C.TIME_UNSET
        }
        return baseDelay.coerceIn(400L, 3_500L)
    }

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        val baseSelection = super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo) ?: return null
        return LoadErrorHandlingPolicy.FallbackSelection(
            baseSelection.type,
            maxOf(baseSelection.exclusionDurationMs, 25_000L)
        )
    }
}

@OptIn(UnstableApi::class)
class SelectiveCacheRoutingDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val cacheFactoryProvider: () -> DataSource.Factory?,
    private val activeRootUrlProvider: () -> String?,
    private val isLiveStreamProvider: () -> Boolean
) : DataSource {

    private val transferListeners = mutableListOf<TransferListener>()
    private var upstreamDelegate: DataSource? = null
    private var cacheDelegate: DataSource? = null
    private var activeDelegate: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        if (transferListener !in transferListeners) {
            transferListeners += transferListener
            upstreamDelegate?.addTransferListener(transferListener)
            cacheDelegate?.addTransferListener(transferListener)
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        val bypassCache = isPlaylistOrManifestUri(
            uri = dataSpec.uri,
            activeRootStreamUrl = activeRootUrlProvider(),
            isLiveStream = isLiveStreamProvider()
        )
        val cacheFactory = if (!bypassCache) cacheFactoryProvider() else null
        val selected = if (cacheFactory != null) {
            getOrCreateCacheDelegate(cacheFactory)
        } else {
            getOrCreateUpstreamDelegate()
        }
        activeDelegate = selected
        return selected.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return activeDelegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = activeDelegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> {
        return activeDelegate?.responseHeaders ?: emptyMap()
    }

    override fun close() {
        val current = activeDelegate
        activeDelegate = null
        current?.close()
    }

    private fun getOrCreateUpstreamDelegate(): DataSource {
        upstreamDelegate?.let { return it }
        return upstreamFactory.createDataSource().also { created ->
            transferListeners.forEach { created.addTransferListener(it) }
            upstreamDelegate = created
        }
    }

    private fun getOrCreateCacheDelegate(cacheFactory: DataSource.Factory): DataSource {
        cacheDelegate?.let { return it }
        return cacheFactory.createDataSource().also { created ->
            transferListeners.forEach { created.addTransferListener(it) }
            cacheDelegate = created
        }
    }
}

/**
 * Connection-pooled HTTP/2 + Keep-Alive Media3 [HttpDataSource] with a 2 MB async read-ahead
 * ring buffer so slow or bursty IPTV/VOD CDNs keep draining sockets continuously ahead of ExoPlayer.
 */
@OptIn(UnstableApi::class)
class PooledOkHttpStreamDataSource(
    private val client: OkHttpClient,
    private val userAgent: String?,
    defaultProperties: HttpDataSource.RequestProperties?
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    class Factory(
        private val client: OkHttpClient = sharedPlaybackHttpClient
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        @Volatile
        private var userAgent: String? = null

        fun setUserAgent(userAgent: String?): Factory {
            this.userAgent = userAgent
            return this
        }

        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }

        override fun createDataSource(): PooledOkHttpStreamDataSource {
            return PooledOkHttpStreamDataSource(
                client = client,
                userAgent = userAgent,
                defaultProperties = defaultRequestProperties
            )
        }

        companion object {
            internal const val READ_AHEAD_RING_BYTES = 512 * 1024
            internal const val SHORT_SEGMENT_THRESHOLD_BYTES = 8L * 1024L * 1024L

            val sharedPlaybackHttpClient: OkHttpClient by lazy {
                com.example.data.network.SharedHttpClients.newBuilder()
                    .cache(null)
                    .cookieJar(InMemorySessionCookieJar.sharedInstance)
                    .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
                    .pingInterval(20, TimeUnit.SECONDS)
                    .connectTimeout(LiveBufferProfile.HTTP_CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                    .readTimeout(LiveBufferProfile.HTTP_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .retryOnConnectionFailure(true)
                    .build()
            }
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()
    private val defaultRequestProperties = defaultRequestPropertiesOrNull(defaultProperties)

    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseByteStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = 0L
    private var bytesRead: Long = 0L

    private fun defaultRequestPropertiesOrNull(
        props: HttpDataSource.RequestProperties?
    ): HttpDataSource.RequestProperties? = props

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> {
        return response?.headers?.toMultimap() ?: emptyMap()
    }

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val request = buildOkHttpRequest(dataSpec)
        val executedResponse = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }

        this.response = executedResponse
        val body = executedResponse.body
        val statusCode = executedResponse.code

        if (!executedResponse.isSuccessful) {
            if (statusCode == 416) {
                val docSize = parseContentRangeTotalSize(executedResponse.headers["Content-Range"])
                if (dataSpec.position == docSize) {
                    opened = true
                    transferStarted(dataSpec)
                    return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else 0L
                }
            }
            val errorPreview = runCatching {
                body?.byteStream()?.use { stream ->
                    val preview = ByteArray(2048)
                    val count = stream.read(preview)
                    if (count > 0) preview.copyOf(count) else ByteArray(0)
                } ?: ByteArray(0)
            }.getOrDefault(ByteArray(0))
            closeConnectionQuietly()
            val cause = if (statusCode == 416) {
                DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            } else {
                null
            }
            throw HttpDataSource.InvalidResponseCodeException(
                statusCode,
                executedResponse.message,
                cause,
                executedResponse.headers.toMultimap(),
                dataSpec,
                errorPreview
            )
        }

        val rawStream = body?.byteStream() ?: run {
            closeConnectionQuietly()
            throw HttpDataSource.HttpDataSourceException(
                "Empty HTTP response body",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        val contentType = body.contentType()?.toString()?.lowercase().orEmpty()
        val contentLengthBytes = body.contentLength()
        val isManifestPayload = isPlaylistOrManifestUri(dataSpec.uri) ||
            contentType.contains("mpegurl") ||
            contentType.contains("dash+xml")
        val isShortSegment = contentLengthBytes in 1L..Factory.SHORT_SEGMENT_THRESHOLD_BYTES
        val bufferedStream: InputStream = if (isManifestPayload || isShortSegment) {
            BufferedInputStream(rawStream, 64 * 1024)
        } else {
            AsyncReadAheadInputStream(
                upstream = BufferedInputStream(rawStream, 64 * 1024),
                capacityBytes = Factory.READ_AHEAD_RING_BYTES
            )
        }
        responseByteStream = bufferedStream

        val bytesToSkip = if (statusCode == 200 && dataSpec.position != 0L) dataSpec.position else 0L
        if (bytesToSkip > 0L) {
            try {
                skipFully(bufferedStream, bytesToSkip, dataSpec)
            } catch (e: IOException) {
                closeConnectionQuietly()
                if (e is HttpDataSource.HttpDataSourceException) throw e
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
        }

        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            val contentLength = body.contentLength()
            if (contentLength != -1L) (contentLength - bytesToSkip).coerceAtLeast(0L) else C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val bytesRemaining = bytesToRead - bytesRead
            if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        }
        val currentSpec = dataSpec ?: return C.RESULT_END_OF_INPUT
        val toRead = if (bytesToRead == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(length.toLong(), bytesToRead - bytesRead).toInt()
        }

        val stream = responseByteStream ?: return C.RESULT_END_OF_INPUT
        val readCount = try {
            stream.read(buffer, offset, toRead)
        } catch (e: IOException) {
            val mapped = if (e is SocketTimeoutException) {
                SocketTimeoutException(e.message)
            } else {
                e
            }
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                mapped,
                currentSpec,
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }

        if (readCount == -1) {
            return C.RESULT_END_OF_INPUT
        }
        bytesRead += readCount
        bytesTransferred(readCount)
        return readCount
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        closeConnectionQuietly()
    }

    private fun buildOkHttpRequest(dataSpec: DataSpec): Request {
        val urlString = dataSpec.uri.toString()
        val builder = Request.Builder().url(urlString)

        val combinedHeaders = LinkedHashMap<String, String>()
        defaultRequestProperties?.snapshot?.let { combinedHeaders.putAll(it) }
        combinedHeaders.putAll(dataSpec.httpRequestHeaders)
        combinedHeaders.putAll(requestProperties.snapshot)

        for ((key, value) in combinedHeaders) {
            if (key.isNotBlank() && value.isNotBlank()) {
                builder.header(key, value)
            }
        }

        val rangeHeader = buildRangeHeader(dataSpec.position, dataSpec.length)
        if (rangeHeader != null) {
            builder.header("Range", rangeHeader)
        }

        val ua = userAgent
        if (!ua.isNullOrBlank() && combinedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", ua)
        }

        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
            builder.header("Accept-Encoding", "identity")
        }

        val method = DataSpec.getStringForHttpMethod(dataSpec.httpMethod)
        val postBodyBytes = dataSpec.httpBody
        val requestBody = when {
            postBodyBytes != null -> postBodyBytes.toRequestBody(null)
            dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        builder.method(method, requestBody)
        return builder.build()
    }

    private fun buildRangeHeader(position: Long, length: Long): String? {
        if (position == 0L && length == C.LENGTH_UNSET.toLong()) return null
        val endPart = if (length != C.LENGTH_UNSET.toLong()) {
            (position + length - 1L).toString()
        } else {
            ""
        }
        return "bytes=$position-$endPart"
    }

    private fun parseContentRangeTotalSize(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
        val slashIndex = contentRange.lastIndexOf('/')
        if (slashIndex < 0 || slashIndex + 1 >= contentRange.length) return C.LENGTH_UNSET.toLong()
        return contentRange.substring(slashIndex + 1).trim().toLongOrNull() ?: C.LENGTH_UNSET.toLong()
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long, spec: DataSpec) {
        var remaining = bytesToSkip
        val skipBuffer = ByteArray(16 * 1024)
        while (remaining > 0L) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException()
            }
            val read = stream.read(skipBuffer, 0, min(remaining, skipBuffer.size.toLong()).toInt())
            if (read == -1) {
                throw HttpDataSource.HttpDataSourceException(
                    EOFException(),
                    spec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            remaining -= read
            bytesTransferred(read)
        }
    }

    private fun closeConnectionQuietly() {
        runCatching { responseByteStream?.close() }
        responseByteStream = null
        runCatching { response?.body?.close() }
        response = null
    }
}

/**
 * Thread-safe producer-consumer ring buffer that continuously reads ahead from [upstream] on a
 * dedicated daemon thread so brief CDN stalls or bursty TCP throttles do not freeze ExoPlayer's
 * loader loop. Buffered bytes are drained completely before surfacing any upstream [IOException].
 */
internal class AsyncReadAheadInputStream(
    private val upstream: InputStream,
    capacityBytes: Int = 512 * 1024
) : InputStream() {

    private val capacity = capacityBytes.coerceAtLeast(1024)
    private val ring = acquireRingBuffer(capacity)
    private val lock = Object()

    private var readPos = 0
    private var writePos = 0
    private var bufferedCount = 0
    private var eof = false
    private var closed = false
    private var releasedToPool = false
    private var upstreamError: IOException? = null

    @Volatile
    private var readerTask: java.util.concurrent.Future<*>? = null

    init {
        readerTask = readAheadExecutor.submit { pumpLoop() }
    }

    private fun pumpLoop() {
        val chunk = ByteArray(min(64 * 1024, capacity))
        try {
            while (true) {
                synchronized(lock) {
                    while (!closed && bufferedCount >= capacity) {
                        lock.wait()
                    }
                    if (closed) return
                }

                val count = upstream.read(chunk, 0, chunk.size)
                if (count == -1) {
                    synchronized(lock) {
                        eof = true
                        lock.notifyAll()
                    }
                    return
                }
                if (count <= 0) continue

                var offset = 0
                while (offset < count) {
                    synchronized(lock) {
                        while (!closed && bufferedCount >= capacity) {
                            lock.wait()
                        }
                        if (closed) return
                        val freeSpace = capacity - bufferedCount
                        val toCopy = min(count - offset, freeSpace)
                        val firstPart = min(toCopy, capacity - writePos)
                        System.arraycopy(chunk, offset, ring, writePos, firstPart)
                        val secondPart = toCopy - firstPart
                        if (secondPart > 0) {
                            System.arraycopy(chunk, offset + firstPart, ring, 0, secondPart)
                        }
                        writePos = (writePos + toCopy) % capacity
                        bufferedCount += toCopy
                        offset += toCopy
                        lock.notifyAll()
                    }
                }
            }
        } catch (e: InterruptedException) {
            synchronized(lock) {
                if (!closed && upstreamError == null && !eof) {
                    upstreamError = InterruptedIOException("Read-ahead interrupted").apply {
                        initCause(e)
                    }
                }
                lock.notifyAll()
            }
        } catch (e: IOException) {
            synchronized(lock) {
                if (!closed) {
                    upstreamError = e
                }
                lock.notifyAll()
            }
        } finally {
            runCatching { upstream.close() }
            maybeReturnBuffer()
        }
    }

    override fun read(): Int {
        val single = ByteArray(1)
        val n = read(single, 0, 1)
        return if (n <= 0) -1 else (single[0].toInt() and 0xFF)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || len > b.size - off) {
            throw IndexOutOfBoundsException("Invalid offset=$off length=$len bufferSize=${b.size}")
        }
        if (len == 0) return 0

        synchronized(lock) {
            while (!closed && bufferedCount == 0 && !eof && upstreamError == null) {
                try {
                    lock.wait()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Consumer read interrupted").apply {
                        initCause(e)
                    }
                }
            }
            if (closed) {
                throw IOException("AsyncReadAheadInputStream closed")
            }
            if (bufferedCount == 0) {
                upstreamError?.let { throw it }
                return -1
            }

            val toCopy = min(len, bufferedCount)
            val firstPart = min(toCopy, capacity - readPos)
            System.arraycopy(ring, readPos, b, off, firstPart)
            val secondPart = toCopy - firstPart
            if (secondPart > 0) {
                System.arraycopy(ring, 0, b, off + firstPart, secondPart)
            }
            readPos = (readPos + toCopy) % capacity
            bufferedCount -= toCopy
            lock.notifyAll()
            return toCopy
        }
    }

    override fun available(): Int {
        synchronized(lock) {
            return if (closed) 0 else bufferedCount
        }
    }

    private fun maybeReturnBuffer() {
        val shouldRelease = synchronized(lock) {
            if (closed && !releasedToPool) {
                releasedToPool = true
                true
            } else {
                false
            }
        }
        if (shouldRelease) {
            releaseRingBuffer(ring)
        }
    }

    override fun close() {
        val shouldClose = synchronized(lock) {
            if (closed) {
                false
            } else {
                closed = true
                lock.notifyAll()
                true
            }
        }
        if (shouldClose) {
            runCatching { upstream.close() }
            readerTask?.cancel(true)
        }
    }

    companion object {
        private val readAheadExecutor = java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "NexusReadAhead").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY + 1
            }
        }

        private val bufferPool = ArrayDeque<ByteArray>(2)

        private fun acquireRingBuffer(size: Int): ByteArray {
            if (size != PooledOkHttpStreamDataSource.Factory.READ_AHEAD_RING_BYTES) {
                return ByteArray(size)
            }
            synchronized(bufferPool) {
                return bufferPool.removeFirstOrNull() ?: ByteArray(size)
            }
        }

        private fun releaseRingBuffer(buf: ByteArray) {
            if (buf.size != PooledOkHttpStreamDataSource.Factory.READ_AHEAD_RING_BYTES) return
            synchronized(bufferPool) {
                if (bufferPool.size < 2) {
                    bufferPool.addLast(buf)
                }
            }
        }
    }
}

