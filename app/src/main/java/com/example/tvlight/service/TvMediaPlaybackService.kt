package com.example.tvlight.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.tvlight.TvLightActivity
import com.example.R
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent offscreen hardware buffer consumer ([ImageReader] with [ImageFormat.PRIVATE])
 * on a dedicated background [HandlerThread].
 *
 * Why this solves the 10-second stop, the screen-off stutter, AND avoids EGL_BAD_ATTRIBUTE:
 * 1) Disabling C.TRACK_TYPE_VIDEO on screen-off caused HlsSampleStreamWrapper to reset its sample
 *    queues and re-buffer over HTTP (~1s audio stutter).
 * 2) Passing null when SurfaceView is destroyed on screen-off causes MediaCodec teardown or buffer
 *    stalls after 10 seconds.
 * 3) Hot-swapping MediaCodec.setOutputSurface() to this EGL-free hardware ImageReader surface when
 *    SurfaceView is destroyed keeps the hardware video decoder running without resetting tracks,
 *    without flushing the audio buffer, and without creating an EGLContext/SurfaceTexture that
 *    triggers `eglQueryContext 32c0 EGL_BAD_ATTRIBUTE` on Android emulators.
 */
private class OffscreenVideoDrainSurface {
    private val handlerThread = HandlerThread("TvOffscreenVideoDrain").apply { start() }
    private val handler = Handler(handlerThread.looper)
    private var imageReader: ImageReader? = null

    @Volatile
    var surface: Surface? = null
        private set

    init {
        val latch = CountDownLatch(1)
        handler.post {
            runCatching {
                val reader = ImageReader.newInstance(64, 64, ImageFormat.PRIVATE, 3).apply {
                    setOnImageAvailableListener({ ir ->
                        runCatching {
                            ir.acquireLatestImage()?.close()
                        }
                    }, handler)
                }
                imageReader = reader
                surface = reader.surface
            }
            latch.countDown()
        }
        runCatching { latch.await(1_000L, TimeUnit.MILLISECONDS) }
    }

    fun release() {
        handler.post {
            runCatching {
                surface = null
                imageReader?.close()
                imageReader = null
            }
            runCatching {
                handlerThread.quitSafely()
            }
        }
    }
}

@OptIn(UnstableApi::class)
object TvPlayerManager {
    @Volatile
    private var exoPlayerInstance: ExoPlayer? = null

    @Volatile
    private var trackSelectorInstance: DefaultTrackSelector? = null

    @Volatile
    private var offscreenDrain: OffscreenVideoDrainSurface? = null

    @Volatile
    private var activeScreenSurface: Surface? = null

    @Volatile
    private var activeTextureOutputSurface: Surface? = null

    @Volatile
    private var activeDecoderMode: com.example.player.VideoDecoderMode? = null

    @Volatile
    private var activeLiveBufferMode: com.example.player.LiveBufferMode? = null

    @Volatile
    private var activeTimeshiftProfile: com.example.player.timeshift.TimeshiftProfile? = null

    @Volatile
    private var activeTimeshiftEnabled: Boolean? = null

    private val decoderDiagnosticsListener = com.example.player.VideoDecoderDiagnosticsListener()

    @Volatile
    var isUserPlaying: Boolean = true

    @Volatile
    var isShuttingDown: Boolean = false
        private set

    @Volatile
    private var activeSessionToken: Int = 0

    fun currentPlayerOrNull(): ExoPlayer? = exoPlayerInstance

    fun beginSession(): Int = synchronized(this) {
        isShuttingDown = false
        activeSessionToken += 1
        activeSessionToken
    }

    fun resetForActiveSession() {
        isShuttingDown = false
    }

    fun getTrackSelector(context: Context): DefaultTrackSelector {
        return trackSelectorInstance ?: synchronized(this) {
            trackSelectorInstance ?: DefaultTrackSelector(context.applicationContext).apply {
                setParameters(buildUponParameters().clearVideoSizeConstraints())
            }.also { trackSelectorInstance = it }
        }
    }

    private fun getOrCreateOffscreenSurface(): Surface? {
        val existing = offscreenDrain?.surface
        if (existing != null && existing.isValid) {
            return existing
        }
        return synchronized(this) {
            val current = offscreenDrain?.surface
            if (current != null && current.isValid) {
                current
            } else {
                offscreenDrain?.release()
                OffscreenVideoDrainSurface().also { offscreenDrain = it }.surface
            }
        }
    }

    fun getOrCreatePlayer(context: Context): ExoPlayer {
        val appContext = context.applicationContext
        com.example.player.VideoDecoderSupport.ensureInitialized(appContext)
        com.example.player.LiveBufferSettings.ensureInitialized(appContext)
        com.example.player.timeshift.TimeshiftSettings.ensureInitialized(appContext)
        val targetMode = com.example.player.VideoDecoderSupport.effectiveMode()
        val targetBufferMode = com.example.player.LiveBufferSettings.currentMode()
        val targetTimeshiftProfile = com.example.player.timeshift.TimeshiftSettings.currentProfile(
            com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
        )
        val targetTimeshiftEnabled = com.example.player.timeshift.TimeshiftSettings.isEnabled()
        val existing = exoPlayerInstance
        if (existing != null &&
            activeDecoderMode == targetMode &&
            activeLiveBufferMode == targetBufferMode &&
            activeTimeshiftProfile == targetTimeshiftProfile &&
            activeTimeshiftEnabled == targetTimeshiftEnabled
        ) {
            return existing
        }
        return synchronized(this) {
            val current = exoPlayerInstance
            if (current != null &&
                activeDecoderMode == targetMode &&
                activeLiveBufferMode == targetBufferMode &&
                activeTimeshiftProfile == targetTimeshiftProfile &&
                activeTimeshiftEnabled == targetTimeshiftEnabled
            ) {
                current
            } else {
                if (current != null) {
                    runCatching {
                        current.clearVideoSurface()
                        current.stop()
                        current.release()
                    }
                    exoPlayerInstance = null
                }
                activeDecoderMode = targetMode
                activeLiveBufferMode = targetBufferMode
                activeTimeshiftProfile = targetTimeshiftProfile
                activeTimeshiftEnabled = targetTimeshiftEnabled
                buildExoPlayer(
                    appContext = appContext,
                    decoderMode = targetMode,
                    liveBufferMode = targetBufferMode,
                    timeshiftProfile = targetTimeshiftProfile,
                    timeshiftEnabled = targetTimeshiftEnabled
                ).also { player ->
                    exoPlayerInstance = player
                }
            }
        }
    }

    /**
     * Erstellt den TV-Light-Player bei Änderung des Video-Decoder-Modus neu und
     * erhält Stream, Position (falls suchbar), Surface und Play-Status.
     */
    fun recreatePlayerForDecoderChange(context: Context): ExoPlayer {
        val oldPlayer = exoPlayerInstance
        val savedItem = oldPlayer?.currentMediaItem
        val savedPosMs = oldPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val savedIsLive = oldPlayer?.isCurrentMediaItemLive ?: true
        val savedPlayWhenReady = oldPlayer?.playWhenReady ?: isUserPlaying
        val savedSurface = activeScreenSurface

        val newPlayer = getOrCreatePlayer(context)
        if (savedSurface != null && savedSurface.isValid) {
            runCatching { newPlayer.setVideoSurface(savedSurface) }
        }
        if (savedItem != null && newPlayer !== oldPlayer) {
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

    /**
     * Binds a [SurfaceView] to the shared [ExoPlayer] with zero-stutter hot-swapping:
     * - When the screen surface is created/available, video renders to the screen.
     * - When the display is turned off and Android destroys the [SurfaceView]'s surface,
     *   we immediately hot-swap ExoPlayer's output surface to the offscreen [ImageReader] drain
     *   instead of passing null or resetting tracks. This eliminates any audio stutter on screen-off.
     */
    fun bindSurfaceView(context: Context, surfaceView: SurfaceView): SurfaceHolder.Callback {
        val initialPlayer = if (isShuttingDown) null else getOrCreatePlayer(context)
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (isShuttingDown) return
                val player = currentPlayerOrNull() ?: return
                val s = holder.surface
                if (s != null && s.isValid) {
                    activeScreenSurface = s
                    runCatching { player.setVideoSurface(s) }
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (isShuttingDown) return
                val player = currentPlayerOrNull() ?: return
                val s = holder.surface
                if (s != null && s.isValid && activeScreenSurface !== s) {
                    activeScreenSurface = s
                    runCatching { player.setVideoSurface(s) }
                }
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (activeScreenSurface == holder.surface || activeScreenSurface == null) {
                    activeScreenSurface = null
                    if (isShuttingDown) {
                        currentPlayerOrNull()?.let { player ->
                            runCatching { player.clearVideoSurface() }
                        }
                        return
                    }
                    val player = currentPlayerOrNull() ?: return
                    val drainSurface = getOrCreateOffscreenSurface()
                    if (drainSurface != null && drainSurface.isValid) {
                        runCatching { player.setVideoSurface(drainSurface) }
                    }
                }
            }
        }
        surfaceView.holder.addCallback(callback)
        val currentSurface = surfaceView.holder.surface
        if (initialPlayer != null && currentSurface != null && currentSurface.isValid) {
            activeScreenSurface = currentSurface
            runCatching { initialPlayer.setVideoSurface(currentSurface) }
        }
        return callback
    }

    /**
     * Binds a [TextureView] for Android-x86 / GPU compatibility (bypasses broken
     * SurfaceView hardware overlays such as nouveau/DRM HWC bugs on RTX 3080).
     */
    fun bindTextureView(context: Context, textureView: TextureView): TextureView.SurfaceTextureListener {
        val initialPlayer = if (isShuttingDown) null else getOrCreatePlayer(context)
        val listener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                if (isShuttingDown) return
                val player = currentPlayerOrNull() ?: return
                com.example.player.VideoDecoderSupport.markTextureViewInitStarted(context)
                val old = activeTextureOutputSurface
                if (old != null) {
                    runCatching { player.clearVideoSurface(old) }
                    runCatching { old.release() }
                    activeTextureOutputSurface = null
                }
                val wrapped = Surface(surfaceTexture)
                activeTextureOutputSurface = wrapped
                activeScreenSurface = wrapped
                runCatching { player.setVideoSurface(wrapped) }
            }

            override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                // No-op: TextureView scales automatically with ExoPlayer video size
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                val old = activeTextureOutputSurface
                if (activeScreenSurface === old) {
                    activeScreenSurface = null
                }
                if (isShuttingDown) {
                    currentPlayerOrNull()?.let { player ->
                        if (old != null) {
                            runCatching { player.clearVideoSurface(old) }
                        } else {
                            runCatching { player.clearVideoSurface() }
                        }
                    }
                } else {
                    val player = currentPlayerOrNull()
                    val drainSurface = getOrCreateOffscreenSurface()
                    if (player != null && drainSurface != null && drainSurface.isValid) {
                        runCatching { player.setVideoSurface(drainSurface) }
                    } else if (player != null && old != null) {
                        runCatching { player.clearVideoSurface(old) }
                    }
                }
                runCatching { old?.release() }
                activeTextureOutputSurface = null
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
        }
        textureView.surfaceTextureListener = listener
        val existingTexture = textureView.surfaceTexture
        if (initialPlayer != null && existingTexture != null) {
            com.example.player.VideoDecoderSupport.markTextureViewInitStarted(context)
            val old = activeTextureOutputSurface
            if (old != null) {
                runCatching { initialPlayer.clearVideoSurface(old) }
                runCatching { old.release() }
                activeTextureOutputSurface = null
            }
            val wrapped = Surface(existingTexture)
            activeTextureOutputSurface = wrapped
            activeScreenSurface = wrapped
            runCatching { initialPlayer.setVideoSurface(wrapped) }
        }
        return listener
    }

    /**
     * Binds a pure CPU [com.example.player.CpuVideoCanvasView] (`ImageReader` YUV -> ARGB `Canvas`)
     * for Android-x86 / RTX 3080 environments where both SurfaceView overlays and TextureView EGL fail.
     */
    fun bindCpuCanvas(
        context: Context,
        cpuCanvasView: com.example.player.CpuVideoCanvasView
    ) {
        if (isShuttingDown) return
        val player = getOrCreatePlayer(context)
        val oldTexture = activeTextureOutputSurface
        if (oldTexture != null) {
            runCatching { player.clearVideoSurface(oldTexture) }
            runCatching { oldTexture.release() }
            activeTextureOutputSurface = null
        }
        cpuCanvasView.attachPlayer(player)
        activeScreenSurface = cpuCanvasView.surfaceOrNull()
    }

    fun unbindCpuCanvas(cpuCanvasView: com.example.player.CpuVideoCanvasView) {
        val ownedSurface = cpuCanvasView.surfaceOrNull()
        val wasActive = ownedSurface != null && activeScreenSurface === ownedSurface
        cpuCanvasView.detachAndRelease()
        if (wasActive) {
            activeScreenSurface = null
            if (!isShuttingDown) {
                val player = currentPlayerOrNull()
                val drainSurface = getOrCreateOffscreenSurface()
                if (player != null && drainSurface != null && drainSurface.isValid) {
                    runCatching { player.setVideoSurface(drainSurface) }
                }
            }
        }
    }

    /**
     * Switches to the offscreen drain surface if no valid screen surface is currently active.
     * Never resets TrackSelectionParameters so the HLS audio buffer never stutters.
     */
    fun onScreenTurnedOff(context: Context) {
        if (isShuttingDown) return
        val player = currentPlayerOrNull() ?: return
        val currentScreen = activeScreenSurface
        if (currentScreen == null || !currentScreen.isValid) {
            getOrCreateOffscreenSurface()?.let { drainSurface ->
                if (drainSurface.isValid) {
                    runCatching { player.setVideoSurface(drainSurface) }
                }
            }
        }
        if (isUserPlaying && !player.playWhenReady) {
            runCatching {
                player.playWhenReady = true
                player.play()
            }
        }
    }

    fun ensureForegroundServiceStarted(context: Context) {
        if (isShuttingDown) return
        runCatching {
            val appCtx = context.applicationContext
            val serviceIntent = Intent(appCtx, TvMediaPlaybackService::class.java)
            ContextCompat.startForegroundService(appCtx, serviceIntent)
        }
    }

    /**
     * Phase 1 of clean exit from TvLightActivity back to KoolTV main screen:
     * Immediately halts playback & stops the foreground service while keeping the ExoPlayer
     * instance alive until Activity onDestroy() so SurfaceView / Compose disposal never hits
     * a released ExoPlayer.
     */
    fun stopPlaybackForExit(context: Context) {
        isShuttingDown = true
        isUserPlaying = false
        runCatching {
            exoPlayerInstance?.apply {
                playWhenReady = false
                pause()
                stop()
                clearMediaItems()
                clearVideoSurface()
            }
        }
        runCatching {
            com.example.player.timeshift.TimeshiftManager.stopAndClear(
                context = context,
                owner = com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
            )
        }
        runCatching {
            activeScreenSurface = null
        }
        runCatching {
            val appCtx = context.applicationContext
            appCtx.stopService(Intent(appCtx, TvMediaPlaybackService::class.java))
        }
    }

    fun shutdownAndRelease(context: Context, sessionToken: Int? = null) {
        if (sessionToken != null && sessionToken != activeSessionToken) {
            return
        }
        isShuttingDown = true
        isUserPlaying = false
        runCatching {
            val appCtx = context.applicationContext
            appCtx.stopService(Intent(appCtx, TvMediaPlaybackService::class.java))
        }
        runCatching {
            exoPlayerInstance?.apply {
                playWhenReady = false
                stop()
                clearMediaItems()
                clearVideoSurface()
                release()
            }
            exoPlayerInstance = null
        }
        runCatching {
            com.example.player.timeshift.TimeshiftManager.stopAndClear(
                context = context,
                owner = com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
            )
        }
        runCatching {
            activeScreenSurface = null
            activeTextureOutputSurface?.release()
            activeTextureOutputSurface = null
            offscreenDrain?.release()
            offscreenDrain = null
            activeDecoderMode = null
            activeLiveBufferMode = null
            activeTimeshiftProfile = null
            activeTimeshiftEnabled = null
        }
    }

    private fun buildExoPlayer(
        appContext: Context,
        decoderMode: com.example.player.VideoDecoderMode,
        liveBufferMode: com.example.player.LiveBufferMode,
        timeshiftProfile: com.example.player.timeshift.TimeshiftProfile,
        timeshiftEnabled: Boolean
    ): ExoPlayer {
        val connectTimeoutMs = if (timeshiftEnabled) timeshiftProfile.connectTimeoutMs else 15_000
        val readTimeoutMs = if (timeshiftEnabled) timeshiftProfile.readTimeoutMs else 15_000
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.2ix2.com/",
                    "Origin" to "https://www.2ix2.com"
                )
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(connectTimeoutMs)
            .setReadTimeoutMs(readTimeoutMs)

        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
        val extractorsFactory = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )

        val loadControl = if (timeshiftEnabled) {
            val memoryClassMb = runCatching {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                am?.memoryClass ?: 256
            }.getOrDefault(256)
            com.example.player.timeshift.TimeshiftManager.buildLoadControl(
                profile = timeshiftProfile,
                deviceMemoryClassMb = memoryClassMb,
                fallbackMinBufferMs = liveBufferMode.minBufferMs,
                fallbackMaxBufferMs = liveBufferMode.maxBufferMs,
                fallbackBackBufferMs = liveBufferMode.backBufferMs
            )
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    liveBufferMode.minBufferMs,
                    liveBufferMode.maxBufferMs,
                    1_200,
                    2_500
                )
                .setBackBuffer(liveBufferMode.backBufferMs, false)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setLiveTargetOffsetMs(liveBufferMode.targetOffsetMs)
            .setLiveMinOffsetMs(liveBufferMode.minOffsetMs)
            .setLiveMaxOffsetMs(liveBufferMode.maxOffsetMs)
            .setLiveMinSpeed(com.example.player.LiveBufferProfile.LIVE_MIN_PLAYBACK_SPEED)
            .setLiveMaxSpeed(com.example.player.LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED)
            .apply {
                if (timeshiftEnabled) {
                    setLoadErrorHandlingPolicy(
                        com.example.player.timeshift.TimeshiftManager.buildLoadErrorHandlingPolicy(timeshiftProfile)
                    )
                }
            }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val renderersFactory = com.example.player.ResilientRenderersFactory(
            context = appContext,
            decoderMode = decoderMode
        )

        return ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(getTrackSelector(appContext))
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().apply {
                addAnalyticsListener(decoderDiagnosticsListener)
            }
    }
}

@OptIn(UnstableApi::class)
class TvMediaPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var attachedPlayer: ExoPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (TvPlayerManager.isShuttingDown) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    acquireStandbyLocks()
                    TvPlayerManager.onScreenTurnedOff(applicationContext)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    acquireStandbyLocks()
                }
            }
        }
    }

    private val keepAlivePlayerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (TvPlayerManager.isShuttingDown) return
            val player = TvPlayerManager.currentPlayerOrNull() ?: return
            if (TvPlayerManager.isUserPlaying &&
                !com.example.player.timeshift.TimeshiftManager.isPausedByUser(
                    com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
                )
            ) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        if (!player.isPlaying) {
                            player.playWhenReady = true
                            player.play()
                        }
                    }
                    Player.STATE_ENDED, Player.STATE_IDLE -> {
                        if (player.mediaItemCount > 0) {
                            player.playWhenReady = true
                            player.seekToDefaultPosition()
                            player.prepare()
                            player.play()
                        }
                    }
                }
            }
            updateForegroundNotification()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (TvPlayerManager.isShuttingDown) return
            val player = TvPlayerManager.currentPlayerOrNull() ?: return
            if (!playWhenReady && TvPlayerManager.isUserPlaying &&
                reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                !com.example.player.timeshift.TimeshiftManager.isPausedByUser(
                    com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
                )
            ) {
                player.playWhenReady = true
                player.play()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (TvPlayerManager.isShuttingDown) return
            val player = TvPlayerManager.currentPlayerOrNull() ?: return
            if (TvPlayerManager.isUserPlaying && player.mediaItemCount > 0) {
                serviceScope.launch {
                    delay(1_200L)
                    if (TvPlayerManager.isShuttingDown) return@launch
                    val activePlayer = TvPlayerManager.currentPlayerOrNull() ?: return@launch
                    runCatching {
                        activePlayer.playWhenReady = true
                        activePlayer.seekToDefaultPosition()
                        activePlayer.prepare()
                        activePlayer.play()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        if (TvPlayerManager.isShuttingDown) {
            stopSelf()
            return
        }
        acquireStandbyLocks()
        promoteToForeground()

        val player = TvPlayerManager.getOrCreatePlayer(applicationContext)
        attachedPlayer = player
        player.addListener(keepAlivePlayerListener)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, TvLightActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityIntent)
            .build()

        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenStateReceiver, filter)
            }
        }

        startWatchdogLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (TvPlayerManager.isShuttingDown) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireStandbyLocks()
        promoteToForeground()
        return START_STICKY
    }

    private fun startWatchdogLoop() {
        serviceScope.launch {
            while (isActive) {
                delay(3_000L)
                if (TvPlayerManager.isShuttingDown) break
                if (TvPlayerManager.isUserPlaying &&
                    !com.example.player.timeshift.TimeshiftManager.isPausedByUser(
                        com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
                    )
                ) {
                    acquireStandbyLocks()
                    val player = TvPlayerManager.currentPlayerOrNull() ?: continue
                    runCatching {
                        if (player.mediaItemCount > 0) {
                            if (!player.playWhenReady) {
                                player.playWhenReady = true
                            }
                            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                                player.seekToDefaultPosition()
                                player.prepare()
                                player.play()
                            } else if (player.playbackState == Player.STATE_READY && !player.isPlaying) {
                                player.play()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Android TV Light Live-Wiedergabe",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Hält den TV-Live-Stream bei ausgeschaltetem Display aktiv"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val player = TvPlayerManager.currentPlayerOrNull()
        val currentTitle = runCatching { player?.currentMediaItem?.mediaMetadata?.title?.toString() }.getOrNull()
            ?: "Android TV Light • Live-TV"
        val currentSubtitle = runCatching { player?.currentMediaItem?.mediaMetadata?.subtitle?.toString() }.getOrNull()
            ?: "Hintergrundwiedergabe aktiv (Display aus unterstützt)"

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, TvLightActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(currentTitle)
            .setContentText(currentSubtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun promoteToForeground() {
        runCatching {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun updateForegroundNotification() {
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun acquireStandbyLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && (wakeLock == null || wakeLock?.isHeld == false)) {
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "AndroidTvLight::StandbyPreventionWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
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
                wifiLock = wm.createWifiLock(mode, "AndroidTvLight::StandbyPreventionWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseStandbyLocks() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
            wakeLock = null
            wifiLock?.let {
                if (it.isHeld) it.release()
            }
            wifiLock = null
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val timeshiftActive = com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
            com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
        )
        if (!timeshiftActive && (player == null || !TvPlayerManager.isUserPlaying || player.mediaItemCount == 0)) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { unregisterReceiver(screenStateReceiver) }
        runCatching {
            mediaSession?.release()
            mediaSession = null
        }
        runCatching {
            (attachedPlayer ?: TvPlayerManager.currentPlayerOrNull())
                ?.removeListener(keepAlivePlayerListener)
            attachedPlayer = null
        }
        releaseStandbyLocks()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "tv_light_live_playback_channel"
        private const val NOTIFICATION_ID = 4101
    }
}
