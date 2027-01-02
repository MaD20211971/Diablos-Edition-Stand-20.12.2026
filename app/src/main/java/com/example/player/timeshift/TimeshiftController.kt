package com.example.player.timeshift

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.example.player.ResilientLiveLoadErrorHandlingPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Zentraler Koordinator für echtes Live-TV-Timeshift (Pause + Hintergrundaufnahme in
 * `cacheDir/timeshift/` + zeitversetztes Weitersehen + Spulen + „Zurück zu Live“).
 *
 * Verwaltet genau **eine** aktive Sitzung über [TimeshiftOwner] ([TimeshiftOwner.MAIN_APP]
 * und [TimeshiftOwner.TV_LIGHT]), sodass beim Wechsel zwischen Haupt-App und Android TV Light
 * niemals verwaiste Streams oder konkurrierende Cache-Zugriffe entstehen.
 */
object TimeshiftManager {
    private const val TAG = "TimeshiftManager"

    private val lock = Any()
    private val cleanupExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "TimeshiftCleanup").apply { isDaemon = true }
    }

    @Volatile
    private var proxy: TimeshiftStreamProxy? = null

    @Volatile
    private var activeOwner: TimeshiftOwner? = null

    @Volatile
    private var activeChannelKey: String? = null

    @Volatile
    private var activePreparedResult: TimeshiftPrepareResult? = null

    @Volatile
    private var activeProfile: TimeshiftProfile = TimeshiftProfile.STANDARD

    @Volatile
    private var isUserPaused: Boolean = false

    @Volatile
    private var pausedAtWallClockMs: Long = 0L

    @Volatile
    private var baseDelayWhenPausedMs: Long = 0L

    @Volatile
    private var chunkSeekOffsetSecondsAgo: Long = 0L

    private val _status = MutableStateFlow(TimeshiftStatus())
    val status: StateFlow<TimeshiftStatus> = _status.asStateFlow()

    /**
     * Löscht beim App-Start asynchron etwaige Restdateien eines früheren Absturzes.
     */
    fun clearOnAppStart(context: Context) {
        val appCtx = context.applicationContext
        cleanupExecutor.execute {
            val deleted = TimeshiftRingBufferStore.clearDirectory(appCtx)
            if (deleted > 0) {
                safeLogInfo("Start-Bereinigung: $deleted alte Timeshift-Dateien entfernt.")
            }
        }
    }

    /**
     * Baut einen großzügigen Media3-[DefaultLoadControl]-Puffer passend zum aktiven
     * [TimeshiftProfile] (für schwaches Internet / langsame Streams), abgesichert nach
     * verfügbarer RAM-Klasse des Geräts.
     */
    @OptIn(UnstableApi::class)
    fun buildLoadControl(
        profile: TimeshiftProfile,
        deviceMemoryClassMb: Int,
        fallbackMinBufferMs: Int = profile.minBufferMs,
        fallbackMaxBufferMs: Int = profile.maxBufferMs,
        fallbackPlaybackMs: Int = profile.bufferForPlaybackMs,
        fallbackAfterRebufferMs: Int = profile.bufferForPlaybackAfterRebufferMs,
        fallbackBackBufferMs: Int = profile.backBufferMs
    ): DefaultLoadControl {
        val safeMemMb = deviceMemoryClassMb.coerceAtLeast(128)
        val isLowRam = safeMemMb < 256
        val maxSafeRamBytes = ((safeMemMb * if (isLowRam) 0.34f else 0.48f).toInt().coerceAtLeast(24)) * 1024 * 1024

        val minBuf = maxOf(profile.minBufferMs, fallbackMinBufferMs).let {
            if (isLowRam) it.coerceAtMost(120_000) else it
        }
        val maxBuf = maxOf(profile.maxBufferMs, fallbackMaxBufferMs, minBuf + 30_000).let {
            if (isLowRam) it.coerceAtMost(240_000) else it
        }
        val targetBytes = minOf(profile.targetRamBufferBytes, maxSafeRamBytes)
        val backBuf = maxOf(profile.backBufferMs, fallbackBackBufferMs).let {
            if (isLowRam) it.coerceAtMost(60_000) else it
        }

        return DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, 128 * 1024))
            .setBufferDurationsMs(
                minBuf,
                maxBuf,
                maxOf(profile.bufferForPlaybackMs, fallbackPlaybackMs),
                maxOf(profile.bufferForPlaybackAfterRebufferMs, fallbackAfterRebufferMs)
            )
            .setTargetBufferBytes(targetBytes)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(backBuf, false)
            .build()
    }

    /**
     * Erstellt die Reconnect-/Retry-Policy passend zum aktiven [TimeshiftProfile].
     */
    @OptIn(UnstableApi::class)
    fun buildLoadErrorHandlingPolicy(profile: TimeshiftProfile): LoadErrorHandlingPolicy {
        return ResilientLiveLoadErrorHandlingPolicy(
            mediaMinRetryCount = profile.reconnectMaxRetries,
            manifestMinRetryCount = maxOf(8, profile.reconnectMaxRetries - 2)
        )
    }

    /**
     * Bereitet einen Live-Stream für echtes Timeshift vor.
     * Gibt bei nicht-proxybaren Streams (Radio, lokal, DRM, 403 etc.) absturzsicher
     * [TimeshiftPrepareResult.Fallback] mit der Original-URL zurück.
     */
    @Volatile
    private var lastDirectUrlByOwner: MutableMap<TimeshiftOwner, String> = mutableMapOf()

    suspend fun prepareLiveStream(
        context: Context,
        owner: TimeshiftOwner,
        channelKey: String,
        streamUrl: String,
        headers: Map<String, String>,
        isRadio: Boolean,
        isLocal: Boolean,
        mimeHint: String? = null,
        defaultUserAgent: String? = null
    ): TimeshiftPrepareResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        TimeshiftSettings.ensureInitialized(appCtx)
        val profile = TimeshiftSettings.currentProfile(owner)

        if (!TimeshiftSettings.isEnabled() || isRadio || isLocal || streamUrl.isBlank()) {
            stopAndClearBlocking(appCtx, owner = null)
            val reason = when {
                !TimeshiftSettings.isEnabled() -> "Timeshift deaktiviert"
                isRadio -> "Radio-Direktstream"
                isLocal -> "Lokale Datei"
                else -> "Kein Live-Stream"
            }
            val fallback = TimeshiftPrepareResult.Fallback(streamUrl, reason, profile)
            publishStatus(
                TimeshiftStatus(
                    mode = TimeshiftPlaybackMode.FALLBACK,
                    profile = profile,
                    owner = owner,
                    isActive = false,
                    isEnabled = TimeshiftSettings.isEnabled(),
                    isProxySupported = false,
                    bufferLimitBytes = profile.ringBufferLimitBytes,
                    fallbackReason = reason,
                    channelKey = channelKey
                )
            )
            return@withContext fallback
        }

        // Bestehende aktive Sitzung für genau denselben Sender & Profil wiederverwenden
        synchronized(lock) {
            val existing = activePreparedResult
            if (existing is TimeshiftPrepareResult.Proxied &&
                activeOwner == owner &&
                activeChannelKey == channelKey &&
                activeProfile == profile &&
                proxy?.isSessionActive() == true
            ) {
                return@withContext existing
            }
        }

        // Alten Stream sauber schließen & Timeshift-Ordner leeren
        stopAndClearBlocking(appCtx, owner = null)

        val localProxy = synchronized(lock) {
            proxy ?: TimeshiftStreamProxy(appCtx).also { proxy = it }
        }
        val result = localProxy.startSession(
            streamUrl = streamUrl,
            headers = headers,
            profile = profile,
            mimeHint = mimeHint,
            defaultUserAgent = defaultUserAgent
        )

        synchronized(lock) {
            activeOwner = owner
            activeChannelKey = channelKey
            activeProfile = profile
            activePreparedResult = result
            lastDirectUrlByOwner[owner] = streamUrl
            isUserPaused = false
            pausedAtWallClockMs = 0L
            baseDelayWhenPausedMs = 0L
            chunkSeekOffsetSecondsAgo = 0L
        }

        when (result) {
            is TimeshiftPrepareResult.Proxied -> {
                val stats = localProxy.currentStats()
                publishStatus(
                    TimeshiftStatus(
                        mode = TimeshiftPlaybackMode.LIVE,
                        profile = profile,
                        owner = owner,
                        isActive = true,
                        isEnabled = true,
                        isProxySupported = true,
                        isHlsStream = result.isHls,
                        behindLiveMs = 0L,
                        bufferUsedBytes = stats?.usedBytes ?: 0L,
                        bufferLimitBytes = profile.ringBufferLimitBytes,
                        bufferedDurationMs = stats?.bufferedDurationMs ?: 0L,
                        segmentCount = stats?.segmentCount ?: 0,
                        evictedSegmentCount = stats?.evictedCount ?: 0,
                        reconnectCount = localProxy.currentReconnectCount(),
                        canSeekInBuffer = true,
                        channelKey = channelKey
                    )
                )
            }
            is TimeshiftPrepareResult.Fallback -> {
                safeLogInfo("Timeshift-Fallback ($channelKey): ${result.reason}")
                publishStatus(
                    TimeshiftStatus(
                        mode = TimeshiftPlaybackMode.FALLBACK,
                        profile = profile,
                        owner = owner,
                        isActive = false,
                        isEnabled = true,
                        isProxySupported = false,
                        bufferLimitBytes = profile.ringBufferLimitBytes,
                        fallbackReason = result.reason,
                        channelKey = channelKey
                    )
                )
            }
        }
        result
    }

    /**
     * Prüft, ob aktuell eine aktive Timeshift-Aufnahmesitzung läuft (optional auf [owner] begrenzt).
     */
    fun isActiveForOwner(owner: TimeshiftOwner? = null): Boolean {
        return synchronized(lock) {
            val matchesOwner = owner == null || activeOwner == owner
            matchesOwner && _status.value.isActive && proxy?.isSessionActive() == true
        }
    }

    /**
     * Prüft, ob eine aktive Timeshift-Sitzung exakt für [channelKey] läuft.
     */
    fun isActiveSessionForChannel(owner: TimeshiftOwner, channelKey: String): Boolean {
        return synchronized(lock) {
            activeOwner == owner &&
                activeChannelKey == channelKey &&
                _status.value.isActive &&
                proxy?.isSessionActive() == true
        }
    }

    /**
     * Gibt zurück, ob die aktive Timeshift-Sitzung aktuell pausiert ist.
     */
    fun isPausedByUser(owner: TimeshiftOwner): Boolean {
        return synchronized(lock) {
            activeOwner == owner && isUserPaused
        }
    }

    /**
     * Markiert eine aktive Live-Wiedergabe als pausiert. Der Proxy nimmt im Hintergrund
     * weiterhin in den FIFO-Ringbuffer unter `cacheDir/timeshift/` auf.
     */
    fun onPlayerPaused(owner: TimeshiftOwner, player: ExoPlayer?) {
        if (activeOwner != owner) return
        val current = _status.value
        if (!current.isActive) return
        synchronized(lock) {
            if (!isUserPaused) {
                isUserPaused = true
                pausedAtWallClockMs = System.currentTimeMillis()
                baseDelayWhenPausedMs = measureBehindLiveMs(player)
            }
        }
        player?.pause()
        samplePlaybackState(owner, player)
    }

    /**
     * Setzt die Wiedergabe zeitversetzt ab der Pauseposition im Ringbuffer fort.
     */
    fun onPlayerResumed(owner: TimeshiftOwner, player: ExoPlayer?) {
        if (activeOwner != owner) return
        synchronized(lock) {
            if (isUserPaused) {
                val pauseElapsed = (System.currentTimeMillis() - pausedAtWallClockMs).coerceAtLeast(0L)
                val isHls = proxy?.isHlsSession() == true
                if (!isHls) {
                    chunkSeekOffsetSecondsAgo += (pauseElapsed / 1_000L)
                }
                isUserPaused = false
                pausedAtWallClockMs = 0L
            }
        }
        player?.let {
            it.playWhenReady = true
            it.play()
        }
        samplePlaybackState(owner, player)
    }

    /**
     * Spult innerhalb des lokalen Timeshift-Ringbuffers vor oder zurück.
     */
    @OptIn(UnstableApi::class)
    fun seekBy(owner: TimeshiftOwner, player: ExoPlayer?, deltaMs: Long) {
        if (player == null || activeOwner != owner) return
        val currentProxy = proxy ?: return
        if (!currentProxy.isSessionActive()) return

        if (currentProxy.isHlsSession()) {
            val dur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
            val currentPos = player.currentPosition.coerceAtLeast(0L)
            val target = if (dur > 0L) {
                (currentPos + deltaMs).coerceIn(0L, dur)
            } else {
                (currentPos + deltaMs).coerceAtLeast(0L)
            }
            player.seekTo(target)
            if (isUserPaused) {
                synchronized(lock) {
                    baseDelayWhenPausedMs = if (dur > 0L) (dur - target).coerceAtLeast(0L) else baseDelayWhenPausedMs
                    pausedAtWallClockMs = System.currentTimeMillis()
                }
            }
        } else {
            val deltaSec = (deltaMs / 1_000L)
            val bufferedSec = (currentProxy.currentStats()?.bufferedDurationMs ?: 0L) / 1_000L
            val targetAgoSec = (chunkSeekOffsetSecondsAgo - deltaSec).coerceIn(0L, bufferedSec.coerceAtLeast(0L))
            val targetByteOffset = currentProxy.estimateByteOffsetForSecondsAgo(targetAgoSec) ?: return
            val seekUrl = currentProxy.buildChunkSeekUrl(targetByteOffset) ?: return
            val currentItem = player.currentMediaItem ?: return
            chunkSeekOffsetSecondsAgo = targetAgoSec
            val updatedItem = currentItem.buildUpon().setUri(seekUrl).build()
            player.setMediaItem(updatedItem)
            player.prepare()
            player.playWhenReady = !isUserPaused
        }
        samplePlaybackState(owner, player)
    }

    /**
     * Springt sofort zurück an die aktuelle Live-Kante und setzt die Wiedergabe fort.
     */
    @OptIn(UnstableApi::class)
    fun jumpToLive(owner: TimeshiftOwner, player: ExoPlayer?) {
        if (activeOwner != owner) return
        synchronized(lock) {
            isUserPaused = false
            pausedAtWallClockMs = 0L
            baseDelayWhenPausedMs = 0L
            chunkSeekOffsetSecondsAgo = 0L
        }
        val active = player ?: return
        val currentProxy = proxy
        if (currentProxy != null && currentProxy.isSessionActive() && !currentProxy.isHlsSession()) {
            val latestOffset = currentProxy.currentStats()?.totalStreamBytesWritten ?: 0L
            val seekUrl = currentProxy.buildChunkSeekUrl((latestOffset - 128 * 1024L).coerceAtLeast(0L))
            val currentItem = active.currentMediaItem
            if (seekUrl != null && currentItem != null) {
                active.setMediaItem(currentItem.buildUpon().setUri(seekUrl).build())
                active.prepare()
                active.playWhenReady = true
                active.play()
                samplePlaybackState(owner, active)
                return
            }
        }
        runCatching {
            active.seekToDefaultPosition()
            if (active.playbackState == ExoPlayer.STATE_IDLE || active.playbackState == ExoPlayer.STATE_ENDED) {
                active.prepare()
            }
            active.playWhenReady = true
            active.play()
        }
        samplePlaybackState(owner, active)
    }

    /**
     * Aktualisiert zyklisch die Telemetrie (`LIVE`, `PAUSIERT -mm:ss`, `TIMESHIFT -mm:ss`,
     * Buffer-Belegung, Profil).
     */
    fun samplePlaybackState(owner: TimeshiftOwner, player: ExoPlayer?) {
        if (activeOwner != owner) return
        val currentProxy = proxy
        val current = _status.value
        if (!current.isActive || currentProxy == null || !currentProxy.isSessionActive()) {
            return
        }

        val stats = currentProxy.currentStats()
        val paused = isUserPaused || (player != null && !player.playWhenReady && current.isProxySupported)
        val behindMs = measureBehindLiveMs(player)
        val mode = when {
            paused -> TimeshiftPlaybackMode.PAUSED
            behindMs >= 6_000L -> TimeshiftPlaybackMode.TIMESHIFT
            else -> TimeshiftPlaybackMode.LIVE
        }
        publishStatus(
            current.copy(
                mode = mode,
                behindLiveMs = if (mode == TimeshiftPlaybackMode.LIVE) 0L else behindMs,
                bufferUsedBytes = stats?.usedBytes ?: 0L,
                bufferLimitBytes = activeProfile.ringBufferLimitBytes,
                bufferedDurationMs = stats?.bufferedDurationMs ?: 0L,
                segmentCount = stats?.segmentCount ?: 0,
                evictedSegmentCount = stats?.evictedCount ?: 0,
                reconnectCount = currentProxy.currentReconnectCount(),
                canSeekInBuffer = (stats?.bufferedDurationMs ?: 0L) >= 4_000L
            )
        )
    }

    /**
     * Wenn ExoPlayer auf einer lokalen `127.0.0.1`-Timeshift-URL einen Fehler meldet,
     * beendet dieser Helfer die Proxy-Sitzung sicher und liefert die Original-URL für
     * einen sofortigen, absturzsicheren Direkt-Fallback zurück.
     */
    fun consumeDirectFallbackOnProxyError(context: Context, owner: TimeshiftOwner): String? {
        val directUrl = synchronized(lock) {
            if (activeOwner != owner) return null
            val current = _status.value
            if (!current.isProxySupported) return null
            lastDirectUrlByOwner.remove(owner)
        } ?: return null
        stopAndClear(context, owner)
        publishStatus(
            TimeshiftStatus(
                mode = TimeshiftPlaybackMode.FALLBACK,
                profile = TimeshiftSettings.currentProfile(owner),
                owner = owner,
                isActive = false,
                isEnabled = TimeshiftSettings.isEnabled(),
                isProxySupported = false,
                bufferLimitBytes = TimeshiftSettings.currentProfile(owner).ringBufferLimitBytes,
                fallbackReason = "Direktstream-Fallback aktiv"
            )
        )
        return directUrl
    }

    /**
     * Stoppt den aktiven Stream asynchron und leert ausschließlich das abgelöste
     * Sitzungs-Verzeichnis, sodass eine sofort nachfolgende Live-Sitzung niemals
     * versehentlich durch einen verzögerten Cleanup-Task gelöscht wird.
     */
    fun stopAndClear(context: Context, owner: TimeshiftOwner? = null) {
        val appCtx = context.applicationContext
        val detachTask: Runnable?
        synchronized(lock) {
            if (owner != null && activeOwner != null && activeOwner != owner) {
                return
            }
            activePreparedResult = null
            activeChannelKey = null
            activeOwner = null
            isUserPaused = false
            pausedAtWallClockMs = 0L
            baseDelayWhenPausedMs = 0L
            chunkSeekOffsetSecondsAgo = 0L
            detachTask = proxy?.detachActiveSessionForCleanup()
        }
        cleanupExecutor.execute {
            if (detachTask != null) {
                runCatching { detachTask.run() }
            } else if (owner == null) {
                TimeshiftRingBufferStore.clearDirectory(appCtx)
            }
        }
        publishStatus(
            TimeshiftStatus(
                mode = TimeshiftPlaybackMode.LIVE,
                profile = TimeshiftSettings.currentProfile(owner ?: TimeshiftOwner.MAIN_APP),
                owner = owner ?: TimeshiftOwner.MAIN_APP,
                isActive = false,
                isEnabled = TimeshiftSettings.isEnabled(),
                isProxySupported = false,
                bufferLimitBytes = TimeshiftSettings.currentProfile(owner ?: TimeshiftOwner.MAIN_APP).ringBufferLimitBytes
            )
        )
    }

    /**
     * Synchroner Cleanup beim App-Beenden (`onExitApp` / `onDestroy`).
     */
    fun clearOnAppExit(context: Context) {
        stopAndClearBlocking(context.applicationContext, owner = null)
    }

    private fun stopAndClearBlocking(appCtx: Context, owner: TimeshiftOwner?) {
        val detachTask: Runnable?
        synchronized(lock) {
            if (owner != null && activeOwner != null && activeOwner != owner) {
                return
            }
            detachTask = proxy?.detachActiveSessionForCleanup()
            activePreparedResult = null
            activeChannelKey = null
            activeOwner = null
            isUserPaused = false
            pausedAtWallClockMs = 0L
            baseDelayWhenPausedMs = 0L
            chunkSeekOffsetSecondsAgo = 0L
        }
        if (detachTask != null) {
            runCatching { detachTask.run() }
        }
        if (owner == null) {
            TimeshiftRingBufferStore.clearDirectory(appCtx)
        }
    }

    private fun measureBehindLiveMs(player: ExoPlayer?): Long {
        val currentProxy = proxy ?: return 0L
        if (!currentProxy.isSessionActive()) return 0L

        if (isUserPaused) {
            val pausedDelta = (System.currentTimeMillis() - pausedAtWallClockMs).coerceAtLeast(0L)
            return (baseDelayWhenPausedMs + pausedDelta).coerceAtLeast(0L)
        }

        if (currentProxy.isHlsSession() && player != null) {
            val offset = runCatching { player.currentLiveOffset }.getOrDefault(C.TIME_UNSET)
            if (offset != C.TIME_UNSET && offset >= 0L) {
                return offset
            }
            val dur = runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
            val pos = runCatching { player.currentPosition }.getOrDefault(0L)
            if (dur != C.TIME_UNSET && dur > 0L) {
                return (dur - pos).coerceAtLeast(0L)
            }
        }
        return chunkSeekOffsetSecondsAgo * 1_000L
    }

    private fun publishStatus(next: TimeshiftStatus) {
        _status.value = next
    }

    private fun safeLogInfo(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
            // JVM Unit-Test-Umgebung
        }
    }
}
