package com.example.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.R
import com.example.data.cache.NexusMediaCacheManager
import com.example.data.network.AndroidNetworkReachabilityMonitor
import com.example.data.radio.RadioStationEntity
import com.example.data.radio.RadioStreamRecorder
import com.example.data.remote.NetworkStreamLogger
import com.example.data.remote.ResolvedPlayTarget
import com.example.data.remote.StreamValidator
import com.example.domain.model.PlayableStream
import com.example.domain.model.StreamSource
import com.example.domain.network.NetworkReachabilityMonitor
import com.example.domain.network.NetworkReachabilityState
import com.example.domain.network.NetworkUnavailableException
import com.example.domain.network.isLocalOfflineMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
object KoolTvPlaybackEngine {
    private var exoPlayer: ExoPlayer? = null
    private var activeSession: MediaSession? = null
    private var activeStreamKey: String? = null

    @Volatile
    var streamValidator: StreamValidator = StreamValidator.defaultInstance

    @Volatile
    var vodCandidateUnwrapper: (suspend (StreamSource) -> ResolvedPlayTarget?)? = null

    @Volatile
    var networkReachabilityMonitor: NetworkReachabilityMonitor? = null

    @Volatile
    var isBackgroundPlaybackEnabled: Boolean = true

    @Volatile
    var cacheLimitMb: Int = LiveBufferProfile.DEFAULT_CACHE_LIMIT_MB

    @Volatile
    private var useDiskCacheForCurrentStream: Boolean = false

    @Volatile
    private var activeStreamRootUrl: String? = null

    @Volatile
    private var activeStreamIsLive: Boolean = false

    @Volatile
    private var activeLoadControlLimitMb: Int = -1

    @Volatile
    private var activeBufferProfile: LiveBufferProfile? = null

    @Volatile
    private var activeDecoderMode: VideoDecoderMode? = null

    @Volatile
    private var activeLiveBufferMode: LiveBufferMode? = null

    @Volatile
    private var activeTimeshiftProfile: com.example.player.timeshift.TimeshiftProfile? = null

    @Volatile
    private var activeTimeshiftEnabled: Boolean = true

    private val decoderDiagnosticsListener = VideoDecoderDiagnosticsListener()

    private val httpDataSourceFactory: PooledOkHttpStreamDataSource.Factory =
        PooledOkHttpStreamDataSource.Factory()

    private fun buildDynamicDataSourceFactory(appContext: Context): DataSource.Factory {
        val mixedUpstreamFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
        return DataSource.Factory {
            SelectiveCacheRoutingDataSource(
                upstreamFactory = mixedUpstreamFactory,
                cacheFactoryProvider = {
                    val activeLimit = cacheLimitMb
                    if (useDiskCacheForCurrentStream && activeLimit > 0) {
                        NexusMediaCacheManager.getOrCreateSimpleCache(appContext, activeLimit)
                            ?.let { simpleCache ->
                                val dataSinkFactory = CacheDataSink.Factory()
                                    .setCache(simpleCache)
                                    .setFragmentSize(2L * 1024L * 1024L)
                                    .setBufferSize(128 * 1024)
                                CacheDataSource.Factory()
                                    .setCache(simpleCache)
                                    .setCacheWriteDataSinkFactory(dataSinkFactory)
                                    .setUpstreamDataSourceFactory(mixedUpstreamFactory)
                                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                            }
                    } else {
                        null
                    }
                },
                activeRootUrlProvider = { activeStreamRootUrl },
                isLiveStreamProvider = { activeStreamIsLive }
            )
        }
    }

    @Synchronized
    fun getOrCreatePlayer(context: Context): ExoPlayer {
        val appContext = context.applicationContext
        VideoDecoderSupport.ensureInitialized(appContext)
        LiveBufferSettings.ensureInitialized(appContext)
        com.example.player.timeshift.TimeshiftSettings.ensureInitialized(appContext)
        val targetLimitMb = cacheLimitMb.coerceAtLeast(0)
        val targetDecoderMode = VideoDecoderSupport.effectiveMode()
        val targetLiveBufferMode = LiveBufferSettings.currentMode()
        val targetTimeshiftProfile = com.example.player.timeshift.TimeshiftSettings.currentProfile(
            com.example.player.timeshift.TimeshiftOwner.MAIN_APP
        )
        val targetTimeshiftEnabled = com.example.player.timeshift.TimeshiftSettings.isEnabled()
        val existingPlayer = exoPlayer
        if (existingPlayer != null &&
            activeLoadControlLimitMb == targetLimitMb &&
            activeDecoderMode == targetDecoderMode &&
            activeLiveBufferMode == targetLiveBufferMode &&
            activeTimeshiftProfile == targetTimeshiftProfile &&
            activeTimeshiftEnabled == targetTimeshiftEnabled
        ) {
            return existingPlayer
        }
        if (existingPlayer != null) {
            activeStreamKey = null
            runCatching {
                existingPlayer.clearVideoSurface()
                existingPlayer.stop()
                existingPlayer.release()
            }
            exoPlayer = null
        }

        val memoryClassMb = LiveBufferProfile.resolveDeviceMemoryClassMb(appContext)
        val profile = LiveBufferProfile.forCacheLimit(
            cacheLimitMb = targetLimitMb,
            deviceMemoryClassMb = memoryClassMb,
            liveBufferMode = targetLiveBufferMode
        )
        activeLoadControlLimitMb = targetLimitMb
        activeBufferProfile = profile
        activeDecoderMode = targetDecoderMode
        activeLiveBufferMode = targetLiveBufferMode
        activeTimeshiftProfile = targetTimeshiftProfile
        activeTimeshiftEnabled = targetTimeshiftEnabled

        val loadControl = if (targetTimeshiftEnabled) {
            com.example.player.timeshift.TimeshiftManager.buildLoadControl(
                profile = targetTimeshiftProfile,
                deviceMemoryClassMb = memoryClassMb,
                fallbackMinBufferMs = profile.minBufferMs,
                fallbackMaxBufferMs = profile.maxBufferMs,
                fallbackPlaybackMs = profile.bufferForPlaybackMs,
                fallbackAfterRebufferMs = profile.bufferForPlaybackAfterRebufferMs,
                fallbackBackBufferMs = profile.backBufferDurationMs
            )
        } else {
            DefaultLoadControl.Builder()
                .setAllocator(DefaultAllocator(true, 128 * 1024))
                .setBufferDurationsMs(
                    profile.minBufferMs,
                    profile.maxBufferMs,
                    profile.bufferForPlaybackMs,
                    profile.bufferForPlaybackAfterRebufferMs
                )
                .setTargetBufferBytes(profile.targetRamBufferBytes)
                .setPrioritizeTimeOverSizeThresholds(profile.prioritizeTimeOverSizeThresholds)
                .setBackBuffer(profile.backBufferDurationMs, profile.retainBackBufferFromKeyframe)
                .build()
        }

        val livePlaybackSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setProportionalControlFactor(0.03f)
            .setFallbackMinPlaybackSpeed(LiveBufferProfile.LIVE_MIN_PLAYBACK_SPEED)
            .setFallbackMaxPlaybackSpeed(LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED)
            .setTargetLiveOffsetIncrementOnRebufferMs(LiveBufferProfile.LIVE_REBUFFER_OFFSET_INCREMENT_MS)
            .build()

        val adaptiveTrackFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 15_000,
            /* maxDurationForQualityDecreaseMs = */ 3_000,
            /* minDurationToRetainAfterDiscardMs = */ 8_000,
            /* bandwidthFraction = */ 0.70f
        )
        val trackSelector = DefaultTrackSelector(appContext, adaptiveTrackFactory).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages("de", "deu", "ger", "en", "eng")
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowVideoNonSeamlessAdaptiveness(true)
                .setTunnelingEnabled(false)
                .build()
        }

        val loadErrorPolicy = if (targetTimeshiftEnabled) {
            com.example.player.timeshift.TimeshiftManager.buildLoadErrorHandlingPolicy(targetTimeshiftProfile)
        } else {
            ResilientLiveLoadErrorHandlingPolicy()
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(buildDynamicDataSourceFactory(appContext))
            .setLiveTargetOffsetMs(profile.liveTargetOffsetMs)
            .setLiveMinOffsetMs(profile.liveMinOffsetMs)
            .setLiveMaxOffsetMs(profile.liveMaxOffsetMs)
            .setLiveMinSpeed(LiveBufferProfile.LIVE_MIN_PLAYBACK_SPEED)
            .setLiveMaxSpeed(LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val renderersFactory = ResilientRenderersFactory(
            context = appContext,
            decoderMode = targetDecoderMode
        )

        val newPlayer = ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(livePlaybackSpeedControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build().apply {
                playWhenReady = true
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                addAnalyticsListener(decoderDiagnosticsListener)
            }

        exoPlayer = newPlayer
        activeSession?.player = newPlayer
        return newPlayer
    }

    /**
     * Erstellt den Player bei Änderung des Video-Decoder-Modus neu und übernimmt
     * dabei den laufenden Stream, die exakte Wiedergabeposition (bei VOD) und den Play-Status.
     */
    @Synchronized
    fun recreatePlayerForDecoderChange(context: Context): ExoPlayer {
        val oldPlayer = exoPlayer
        val savedItem = oldPlayer?.currentMediaItem
        val savedPosMs = oldPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val savedIsLive = activeStreamIsLive
        val savedPlayWhenReady = oldPlayer?.playWhenReady ?: true
        val savedStreamKey = activeStreamKey

        val newPlayer = getOrCreatePlayer(context)
        if (savedItem != null && newPlayer !== oldPlayer) {
            activeStreamKey = savedStreamKey
            newPlayer.playWhenReady = savedPlayWhenReady
            if (!savedIsLive && savedPosMs > 0L) {
                newPlayer.setMediaItem(savedItem, savedPosMs)
            } else {
                newPlayer.setMediaItem(savedItem)
            }
            newPlayer.prepare()
        }
        return newPlayer
    }

    @Synchronized
    fun recreatePlayerForLiveBufferChange(context: Context): ExoPlayer =
        recreatePlayerForDecoderChange(context)

    @Synchronized
    fun onCacheLimitChanged(limitMb: Int) {
        cacheLimitMb = limitMb.coerceAtLeast(0)
    }

    fun currentBufferProfile(): LiveBufferProfile? = activeBufferProfile

    fun currentLoadControlLimitMb(): Int = activeLoadControlLimitMb

    fun isDiskCacheEnabledForCurrentStream(): Boolean = useDiskCacheForCurrentStream

    @Synchronized
    fun currentPlayerOrNull(): ExoPlayer? = exoPlayer

    suspend fun validateAndPrepare(
        context: Context,
        stream: PlayableStream,
        backgroundEnabled: Boolean,
        cacheLimitMb: Int = this.cacheLimitMb,
        validator: StreamValidator = streamValidator,
        reachabilityMonitor: NetworkReachabilityMonitor? = networkReachabilityMonitor
    ): Result<Pair<ExoPlayer, PlayableStream>> {
        if (!stream.isLocalOfflineMedia()) {
            val monitorState = reachabilityMonitor?.checkReachabilityNow()
                ?: AndroidNetworkReachabilityMonitor.checkConnectivitySnapshot(context)
            if (!monitorState.isOnline) {
                val reason = (monitorState as? NetworkReachabilityState.Disconnected)?.reason
                    ?: "Keine Internetverbindung"
                NetworkStreamLogger.logEndpointFailure(
                    stage = "ExoPlayer.ValidateAndPrepare.OfflineBlocked",
                    endpointUrl = stream.streamUrl,
                    reason = reason
                )
                return Result.failure(NetworkUnavailableException("Netzwerkfehler: $reason"))
            }
        }

        NetworkStreamLogger.logResolvedUrlBeforeValidation(
            stage = "ExoPlayer.ValidateAndPrepare",
            finalResolvedUrl = stream.streamUrl,
            sourceUrl = stream.activeSourceUrl,
            headers = stream.headers
        )
        val validatedStream = if (stream.isRadio && !stream.isLocalOfflineMedia()) {
            val resolvedAudioUrl = withContext(Dispatchers.IO) {
                RadioStreamRecorder.resolveDirectAudioUrl(stream.streamUrl)
            }
            stream.copy(streamUrl = resolvedAudioUrl)
        } else {
            val candidateUnwrapper = vodCandidateUnwrapper
            val validatedResult = validator.validatePlayableStreamOrFallback(
                stream = stream,
                useRecentCache = true,
                unwrapCandidate = candidateUnwrapper
            )
            validatedResult.getOrElse { err ->
                return Result.failure(err)
            }
        }
        val streamForPlayback = if (validatedStream.isLive && !validatedStream.isRadio && !validatedStream.isLocalOfflineMedia()) {
            val timeshiftResult = com.example.player.timeshift.TimeshiftManager.prepareLiveStream(
                context = context,
                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                channelKey = "${validatedStream.id}|${validatedStream.streamUrl}",
                streamUrl = validatedStream.streamUrl,
                headers = validatedStream.headers,
                isRadio = false,
                isLocal = false,
                mimeHint = validatedStream.mimeType,
                defaultUserAgent = "MediaHubMX/2"
            )
            when (timeshiftResult) {
                is com.example.player.timeshift.TimeshiftPrepareResult.Proxied -> validatedStream.copy(
                    streamUrl = timeshiftResult.localUrl,
                    mimeType = timeshiftResult.mimeType
                )
                is com.example.player.timeshift.TimeshiftPrepareResult.Fallback -> validatedStream
            }
        } else {
            com.example.player.timeshift.TimeshiftManager.stopAndClear(
                context = context,
                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP
            )
            validatedStream
        }
        val player = withContext(Dispatchers.Main.immediate) {
            prepareAndPlay(
                context = context,
                stream = streamForPlayback,
                backgroundEnabled = backgroundEnabled,
                cacheLimitMb = cacheLimitMb
            )
        }
        return Result.success(player to validatedStream)
    }

    @Synchronized
    fun prepareAndPlay(
        context: Context,
        stream: PlayableStream,
        backgroundEnabled: Boolean,
        cacheLimitMb: Int = this.cacheLimitMb
    ): ExoPlayer {
        stopVlcProxyBridge(context)
        isBackgroundPlaybackEnabled = backgroundEnabled
        this.cacheLimitMb = cacheLimitMb.coerceAtLeast(0)
        val effectiveMimeType = if (stream.isRadio) {
            stream.mimeType
        } else {
            stream.mimeType
                ?: StreamValidator.inferMimeType(stream.streamUrl)
                ?: if (stream.isLive) androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null
        }
        val isLocalUri = stream.streamUrl.startsWith("file://", ignoreCase = true) ||
            stream.streamUrl.startsWith("content://", ignoreCase = true)
        val isLocalLoopbackProxy = com.example.player.timeshift.TimeshiftStreamProxy.isLocalLoopbackUrl(stream.streamUrl)
        activeStreamIsLive = stream.isLive && !stream.isRadio
        activeStreamRootUrl = stream.streamUrl
        useDiskCacheForCurrentStream = !isLocalUri && !isLocalLoopbackProxy && !stream.isRadio && this.cacheLimitMb > 0

        val player = getOrCreatePlayer(context)

        val subKey = stream.subtitles.joinToString(",") { it.url }
        val resumeStartMs = if (!stream.isLive && !stream.isRadio) stream.startPositionMs.coerceAtLeast(0L) else 0L
        val streamKey = "${stream.id}|${stream.streamUrl}|$effectiveMimeType|${stream.headers.hashCode()}|${subKey.hashCode()}|$useDiskCacheForCurrentStream|${this.cacheLimitMb}|$resumeStartMs"
        val needsPrepare = activeStreamKey != streamKey ||
            player.playbackState == Player.STATE_IDLE ||
            player.playerError != null

        if (needsPrepare) {
            val uaEntry = stream.headers.entries
                .firstOrNull { it.key.equals("user-agent", ignoreCase = true) }
            val defaultUa = when {
                stream.isRadio -> RadioStationEntity.RADIO_USER_AGENT
                stream.isLive -> "MediaHubMX/2"
                else -> StreamValidator.BROWSER_USER_AGENT
            }
            val ua = uaEntry?.value?.trim()?.ifEmpty { null } ?: defaultUa
            val effectiveHeaders = buildMap {
                stream.headers.forEach { (key, value) ->
                    val lowerKey = key.trim().lowercase()
                    if (lowerKey.isNotEmpty() &&
                        lowerKey != "user-agent" &&
                        lowerKey != "host" &&
                        lowerKey != "content-length" &&
                        lowerKey != "connection" &&
                        lowerKey != "accept-encoding" &&
                        lowerKey != "range"
                    ) {
                        put(key, value)
                    }
                }
                if (stream.isRadio && keys.none { it.equals("Icy-MetaData", ignoreCase = true) }) {
                    put("Icy-MetaData", "1")
                }
            }
            httpDataSourceFactory.setUserAgent(if (isLocalLoopbackProxy) "DiablosTimeshift/1.0" else ua)
            httpDataSourceFactory.setDefaultRequestProperties(
                if (isLocalLoopbackProxy) emptyMap() else effectiveHeaders
            )

            val mediaItemBuilder = MediaItem.Builder()
                .setUri(stream.streamUrl)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(stream.title)
                        .setSubtitle(stream.subtitle)
                        .build()
                )
            if (effectiveMimeType != null) {
                mediaItemBuilder.setMimeType(effectiveMimeType)
            }
            if (stream.subtitles.isNotEmpty()) {
                val subConfigs = stream.subtitles.mapNotNull { sub ->
                    if (sub.url.isBlank()) return@mapNotNull null
                    val inferredSubMime = sub.mimeType ?: when {
                        sub.url.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                        sub.url.contains(".ass", ignoreCase = true) ||
                            sub.url.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                        else -> MimeTypes.APPLICATION_SUBRIP
                    }
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                        .setMimeType(inferredSubMime)
                        .setLanguage(sub.language.ifBlank { null })
                        .setLabel(sub.label.ifBlank { sub.language.ifBlank { "Untertitel" } })
                        .setSelectionFlags(if (sub.isForced) C.SELECTION_FLAG_FORCED else C.SELECTION_FLAG_DEFAULT)
                        .build()
                }
                if (subConfigs.isNotEmpty()) {
                    mediaItemBuilder.setSubtitleConfigurations(subConfigs)
                }
            }
            if (stream.isLive && !stream.isRadio) {
                val activeProfile = activeBufferProfile
                val targetOffset = if (isLocalLoopbackProxy) {
                    minOf(activeProfile?.liveTargetOffsetMs ?: 8_000L, 8_000L)
                } else {
                    activeProfile?.liveTargetOffsetMs ?: LiveBufferProfile.LIVE_TARGET_OFFSET_MS
                }
                val minOffset = if (isLocalLoopbackProxy) {
                    1_000L
                } else {
                    activeProfile?.liveMinOffsetMs ?: LiveBufferProfile.LIVE_MIN_OFFSET_MS
                }
                val maxOffset = if (isLocalLoopbackProxy) {
                    maxOf(activeProfile?.liveMaxOffsetMs ?: 60_000L, 120_000L)
                } else {
                    activeProfile?.liveMaxOffsetMs ?: LiveBufferProfile.LIVE_MAX_OFFSET_MS
                }
                mediaItemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(targetOffset)
                        .setMinOffsetMs(minOffset)
                        .setMaxOffsetMs(maxOffset)
                        .setMinPlaybackSpeed(LiveBufferProfile.LIVE_MIN_PLAYBACK_SPEED)
                        .setMaxPlaybackSpeed(LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED)
                        .build()
                )
            }
            if (resumeStartMs > 0L) {
                player.setMediaItem(mediaItemBuilder.build(), resumeStartMs)
            } else {
                player.setMediaItem(mediaItemBuilder.build())
            }
            player.prepare()
            player.playWhenReady = true
            activeStreamKey = streamKey
        }

        val keepServiceAlive = backgroundEnabled ||
            com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
                com.example.player.timeshift.TimeshiftOwner.MAIN_APP
            )
        if (keepServiceAlive) {
            ensureServiceRunning(context)
        }
        return player
    }

    @Synchronized
    fun reloadAtLiveEdge() {
        exoPlayer?.let { player ->
            player.seekToDefaultPosition()
            player.prepare()
            player.playWhenReady = true
        }
    }

    @Synchronized
    fun pauseOnBackgroundIfNeeded() {
        if (!isBackgroundPlaybackEnabled) {
            val player = exoPlayer
            if (com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
                    com.example.player.timeshift.TimeshiftOwner.MAIN_APP
                )
            ) {
                com.example.player.timeshift.TimeshiftManager.onPlayerPaused(
                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                    player = player
                )
            } else {
                player?.pause()
            }
        }
    }

    @Synchronized
    fun pausePlaybackForNetworkLoss() {
        activeStreamKey = null
        exoPlayer?.let { player ->
            runCatching {
                player.playWhenReady = false
                player.pause()
                player.stop()
            }
        }
    }

    @Synchronized
    fun stopPlayback(context: Context) {
        activeStreamKey = null
        com.example.player.timeshift.TimeshiftManager.stopAndClear(
            context = context,
            owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP
        )
        exoPlayer?.let { player ->
            runCatching {
                player.pause()
                player.stop()
                player.clearMediaItems()
            }
        }
        runCatching {
            context.applicationContext.stopService(
                Intent(context.applicationContext, KoolTvPlaybackService::class.java)
            )
        }
    }

    @Synchronized
    fun shutdown(context: Context) {
        activeStreamKey = null
        activeStreamRootUrl = null
        activeStreamIsLive = false
        activeLoadControlLimitMb = -1
        activeBufferProfile = null
        activeTimeshiftProfile = null
        com.example.player.timeshift.TimeshiftManager.clearOnAppExit(context)
        stopVlcProxyBridge(context)
        runCatching {
            context.applicationContext.stopService(
                Intent(context.applicationContext, KoolTvPlaybackService::class.java)
            )
        }
        activeSession?.let { session ->
            runCatching { session.release() }
        }
        activeSession = null
        exoPlayer?.let { player ->
            runCatching {
                player.stop()
                player.release()
            }
        }
        exoPlayer = null
    }

    @Synchronized
    fun attachSession(session: MediaSession) {
        activeSession = session
    }

    @Synchronized
    fun detachSession(session: MediaSession?) {
        if (activeSession === session) {
            activeSession = null
        }
    }

    @Volatile
    var isVlcProxyBridgeActive: Boolean = false
        private set

    @Volatile
    private var vlcProxyBridgeStartedAtMs: Long = 0L

    fun startVlcProxyBridge(context: Context, streamTitle: String) {
        val appContext = context.applicationContext
        stopPlayback(appContext)
        isVlcProxyBridgeActive = true
        vlcProxyBridgeStartedAtMs = System.currentTimeMillis()
        val intent = Intent(appContext, VlcProxyBridgeService::class.java).apply {
            action = VlcProxyBridgeService.ACTION_START
            putExtra(VlcProxyBridgeService.EXTRA_STREAM_TITLE, streamTitle)
        }
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    fun stopVlcProxyBridge(context: Context) {
        val appContext = context.applicationContext
        isVlcProxyBridgeActive = false
        vlcProxyBridgeStartedAtMs = 0L
        runCatching {
            appContext.stopService(Intent(appContext, VlcProxyBridgeService::class.java))
        }
    }

    fun stopVlcProxyBridgeIfIdle(context: Context, minElapsedMs: Long = 1_500L) {
        if (!isVlcProxyBridgeActive) return
        if (System.currentTimeMillis() - vlcProxyBridgeStartedAtMs < minElapsedMs) return
        stopVlcProxyBridge(context)
    }

    fun ensureServiceRunning(context: Context) {
        val appContext = context.applicationContext
        val intent = Intent(appContext, KoolTvPlaybackService::class.java)
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }
}

@OptIn(UnstableApi::class)
class KoolTvPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        acquireStandbyLocks()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.notification_channel_playback)
                .setNotificationId(PLAYBACK_NOTIFICATION_ID)
                .build()
                .apply {
                    setSmallIcon(R.drawable.ic_notification_tv)
                }
        )

        val sessionActivity = createSessionPendingIntent()
        val player = KoolTvPlaybackEngine.getOrCreatePlayer(applicationContext)

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
            .also { session ->
                KoolTvPlaybackEngine.attachSession(session)
                runCatching { addSession(session) }
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        acquireStandbyLocks()
        promoteToForegroundSafely()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val timeshiftActive = com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
            com.example.player.timeshift.TimeshiftOwner.MAIN_APP
        )
        if (!timeshiftActive && (
            !KoolTvPlaybackEngine.isBackgroundPlaybackEnabled ||
                player == null ||
                !player.playWhenReady ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            )
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        releaseStandbyLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        val session = mediaSession
        mediaSession = null
        KoolTvPlaybackEngine.detachSession(session)
        runCatching { session?.release() }
        super.onDestroy()
    }

    private fun acquireStandbyLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && (wakeLock == null || wakeLock?.isHeld == false)) {
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "DiablosEdition::PlaybackWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire(6L * 60L * 60L * 1_000L)
                }
            }
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null && (wifiLock == null || wifiLock?.isHeld == false)) {
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "DiablosEdition::PlaybackWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseStandbyLocks() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
        }
        wifiLock = null
    }

    private fun promoteToForegroundSafely() {
        val notification = buildFallbackNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                PLAYBACK_NOTIFICATION_ID,
                notification,
                fgsType
            )
        }
    }

    private fun buildFallbackNotification(): Notification {
        val activeTitle = mediaSession?.player?.mediaMetadata?.title?.toString()?.ifBlank { null }
            ?: getString(R.string.app_name)
        val activeSubtitle = mediaSession?.player?.mediaMetadata?.subtitle?.toString()?.ifBlank { null }
            ?: getString(R.string.notification_channel_playback)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_tv)
            .setContentTitle(activeTitle)
            .setContentText(activeSubtitle)
            .setContentIntent(createSessionPendingIntent())
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createSessionPendingIntent(): PendingIntent {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_playback),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "kool_tv_playback_channel"
        private const val PLAYBACK_NOTIFICATION_ID = 1001
    }
}

/**
 * Lightweight mediaPlayback ForegroundService that keeps the app process exempt from Android's
 * Cached App Freezer (~5-10s after leaving foreground) and background socket throttling while VLC
 * streams LiveTV, movies, or series via [com.example.data.remote.LocalStreamProxyServer].
 */
class VlcProxyBridgeService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            KoolTvPlaybackEngine.stopVlcProxyBridge(applicationContext)
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val streamTitle = intent?.getStringExtra(EXTRA_STREAM_TITLE)?.ifBlank { null }
            ?: getString(R.string.app_name)
        promoteToForegroundSafely(streamTitle)
        acquirePartialWakeLock()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        super.onDestroy()
    }

    private fun promoteToForegroundSafely(streamTitle: String) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            10,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, VlcProxyBridgeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_tv)
            .setContentTitle(getString(R.string.vlc_proxy_bridge_title, streamTitle))
            .setContentText(getString(R.string.vlc_proxy_bridge_subtitle))
            .setContentIntent(contentPendingIntent)
            .addAction(0, getString(R.string.vlc_proxy_bridge_stop), stopPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                fgsType
            )
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vlc_proxy_bridge_channel),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun acquirePartialWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KoolTV:VlcProxyBridge").apply {
                setReferenceCounted(false)
                acquire(6L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.example.action.START_VLC_PROXY_BRIDGE"
        const val ACTION_STOP = "com.example.action.STOP_VLC_PROXY_BRIDGE"
        const val EXTRA_STREAM_TITLE = "extra_stream_title"
        private const val CHANNEL_ID = "kool_tv_vlc_bridge_channel"
        private const val NOTIFICATION_ID = 1002
    }
}
