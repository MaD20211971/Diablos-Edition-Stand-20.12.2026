package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.remote.LocalStreamProxyServer
import com.example.domain.model.PlayableStream
import com.example.domain.model.StreamSource
import com.example.domain.model.VodWatchProgress
import com.example.domain.network.NetworkUiState
import com.example.domain.network.isLocalOfflineMedia
import com.example.player.KoolTvPlaybackEngine
import com.example.player.RadioMetadataParser
import com.example.player.LiveBufferProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.example.ui.theme.BroadcastAmber
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBg
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.TextWarmGray

object ExternalPlayerLauncher {
    private val VLC_PACKAGES = listOf(
        "org.videolan.vlc",
        "org.videolan.vlc.betav7neon",
        "org.videolan.vlc.debug"
    )

    internal fun buildVlcMimeOrder(stream: PlayableStream, targetUrl: String): List<String?> {
        val lowerUrl = targetUrl.substringBefore('?').substringBefore('#').lowercase()
        val lowerMime = stream.mimeType.orEmpty().lowercase()
        if (stream.isRadio) {
            return listOf(
                stream.mimeType?.takeIf { it.isNotBlank() },
                "audio/*",
                null
            ).distinct()
        }
        val isHls = lowerUrl.endsWith(".m3u8") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("m3u8")
        val isMpegTs = lowerUrl.endsWith(".ts") ||
            lowerMime.contains("mp2t") ||
            lowerMime.contains("mpegts")
        return when {
            isHls -> listOf(
                "application/x-mpegURL",
                "application/vnd.apple.mpegurl",
                "video/*",
                null
            )
            isMpegTs -> listOf(
                "video/mp2t",
                "video/*",
                null
            )
            else -> listOf(
                "video/*",
                stream.mimeType?.takeIf { it.isNotBlank() },
                null
            ).distinct()
        }
    }

    suspend fun launchInVlcOrExternal(context: Context, stream: PlayableStream): Result<String> =
        runCatching {
            val targetUrl = if (stream.isLocalOfflineMedia()) {
                stream.streamUrl
            } else {
                withContext(Dispatchers.IO) {
                    LocalStreamProxyServer.registerStream(stream)
                }
            }
            val targetUri = Uri.parse(targetUrl)
            val packageManager = context.packageManager
            val mimeCandidates = buildVlcMimeOrder(stream, targetUrl)
            val grantReadFlags = if (stream.isLocalOfflineMedia()) {
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            } else {
                0
            }

            for (pkg in VLC_PACKAGES) {
                if (!isPackageInstalled(packageManager, pkg)) continue

                val candidates = mutableListOf<Intent>()
                for (mime in mimeCandidates) {
                    candidates += Intent(Intent.ACTION_VIEW).apply {
                        if (mime != null) {
                            setDataAndType(targetUri, mime)
                        } else {
                            data = targetUri
                        }
                        setPackage(pkg)
                        putExtra("title", stream.title)
                        putExtra("from_start", false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or grantReadFlags)
                    }
                }
                candidates += Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(targetUri, mimeCandidates.firstOrNull() ?: "video/*")
                    component = ComponentName(pkg, "$pkg.StartActivity")
                    putExtra("title", stream.title)
                    putExtra("from_start", false)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or grantReadFlags)
                }

                for (intent in candidates) {
                    if (intent.resolveActivity(packageManager) == null) continue
                    val started = runCatching {
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                    if (started) {
                        return@runCatching "VLC Player gestartet: ${stream.title}"
                    }
                }
            }

            val genericCandidates = mimeCandidates.map { mime ->
                Intent(Intent.ACTION_VIEW).apply {
                    if (mime != null) {
                        setDataAndType(targetUri, mime)
                    } else {
                        data = targetUri
                    }
                    putExtra("title", stream.title)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or grantReadFlags)
                }
            }

            for (intent in genericCandidates) {
                if (intent.resolveActivity(packageManager) != null) {
                    val started = runCatching {
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                    if (started) {
                        return@runCatching "Externer Video-Player gestartet: ${stream.title}"
                    }
                }
            }

            throw IllegalStateException("VLC Player nicht installiert – Wiedergabe läuft im integrierten NexusPlayer")
        }

    private fun isPackageInstalled(packageManager: PackageManager, packageName: String): Boolean {
        return runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}

private data class PlayerErrorState(
    val message: String,
    val isBehindLiveWindow: Boolean,
    val attemptCount: Int
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Modifier.dpadFocusableRing(
    shape: Shape,
    focusColor: Color = ElectricCyan
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { isFocused = it.isFocused }
        .then(
            if (isFocused) {
                Modifier.border(2.dp, focusColor, shape)
            } else {
                Modifier
            }
        )
}

@OptIn(UnstableApi::class)
@Composable
fun NexusPlayerDock(
    stream: PlayableStream,
    backgroundPlaybackEnabled: Boolean,
    cacheSizeLimitMb: Int = 128,
    hasPreviousChannel: Boolean = false,
    isFullscreen: Boolean,
    isTvMode: Boolean = false,
    isObscuredByModal: Boolean = false,
    isRecordingLive: Boolean = false,
    recordingElapsedSeconds: Long = 0L,
    radioRecordingInfo: String? = null,
    radioSongTitle: String? = null,
    isCastActive: Boolean = false,
    statusBanner: String?,
    networkUiState: NetworkUiState = NetworkUiState.Available,
    onRetryNetwork: () -> Unit = {},
    onToggleFullscreen: () -> Unit,
    onReloadStream: () -> Unit = {},
    onToggleLiveRecording: () -> Unit = {},
    onRadioSongTitleDetected: (String?) -> Unit = {},
    onOpenCastPicker: () -> Unit = {},
    onOpenInVlc: (PlayableStream) -> Unit,
    onSwitchMirror: (StreamSource) -> Unit,
    onVodPlaybackErrorFallback: (PlayableStream) -> Unit = {},
    onVodProgressUpdate: (PlayableStream, Long, Long, Boolean) -> Unit = { _, _, _, _ -> },
    onRestartVodFromBeginning: (PlayableStream) -> Unit = {},
    onZapPrevious: () -> Unit = {},
    onZapNext: () -> Unit = {},
    onSwitchToLastChannel: () -> Unit = {},
    onClosePlayer: () -> Unit,
    onExitApp: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentStream by rememberUpdatedState(stream)
    val currentVodFallback by rememberUpdatedState(onVodPlaybackErrorFallback)
    val currentVodProgressCallback by rememberUpdatedState(onVodProgressUpdate)
    val currentRestartVodCallback by rememberUpdatedState(onRestartVodFromBeginning)
    val currentRadioTitleCallback by rememberUpdatedState(onRadioSongTitleDetected)
    var showStopRadioRecDialog by remember { mutableStateOf(false) }
    val handleRecButtonClick: () -> Unit = {
        if (currentStream.isRadio && isRecordingLive) {
            showStopRadioRecDialog = true
        } else {
            onToggleLiveRecording()
        }
    }
    val isNetworkBlocked = networkUiState is NetworkUiState.NetworkError && !stream.isLocalOfflineMedia()
    val currentNetworkBlocked by rememberUpdatedState(isNetworkBlocked)
    val networkErrorReason = (networkUiState as? NetworkUiState.NetworkError)?.message
        ?: stringResource(R.string.network_error_subtitle)

    val initialPlayer = remember { KoolTvPlaybackEngine.currentPlayerOrNull() }
    var isPlaying by remember { mutableStateOf(initialPlayer?.isPlaying ?: true) }
    var isBuffering by remember {
        mutableStateOf(
            initialPlayer == null ||
                initialPlayer.playbackState == Player.STATE_BUFFERING ||
                initialPlayer.playbackState == Player.STATE_IDLE
        )
    }
    val configuration = LocalConfiguration.current
    val isSmartphoneLandscape = !isTvMode &&
        configuration.smallestScreenWidthDp < 600 &&
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val defaultResizeMode = if (isFullscreen && isSmartphoneLandscape && stream.isLive && !stream.isRadio) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    var isMuted by remember { mutableStateOf(false) }
    var validationNonce by remember { mutableIntStateOf(0) }
    var hasManualResizeOverride by remember(stream.id) { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(defaultResizeMode) }
    LaunchedEffect(defaultResizeMode, hasManualResizeOverride) {
        if (!hasManualResizeOverride) {
            resizeMode = defaultResizeMode
        }
    }
    var playerError by remember { mutableStateOf<PlayerErrorState?>(null) }
    var autoFallbackTriggeredForStream by remember(stream.id, stream.streamUrl) { mutableStateOf(false) }
    var vodTransientRetryCount by remember(stream.id, stream.streamUrl) { mutableIntStateOf(0) }
    var liveRecoveryAttemptCount by remember(stream.id, stream.streamUrl) { mutableIntStateOf(0) }
    var liveRecoveryNotice by remember(stream.id, stream.streamUrl) { mutableStateOf<String?>(null) }
    var bufferedSecondsAhead by remember(stream.id, stream.streamUrl) { mutableIntStateOf(0) }
    var liveWindowDurationMs by remember(stream.id, stream.streamUrl) { mutableLongStateOf(0L) }
    var currentLiveOffsetMs by remember(stream.id, stream.streamUrl) { mutableLongStateOf(-1L) }
    var isDynamicLiveWindow by remember(stream.id, stream.streamUrl) { mutableStateOf(false) }
    val isVodSeekable = !stream.isLive && !stream.isRadio
    var vodCurrentPositionMs by remember(stream.id, stream.streamUrl) {
        mutableLongStateOf(if (isVodSeekable) stream.startPositionMs.coerceAtLeast(0L) else 0L)
    }
    var vodDurationMs by remember(stream.id, stream.streamUrl) { mutableLongStateOf(0L) }
    var vodBufferedPositionMs by remember(stream.id, stream.streamUrl) {
        mutableLongStateOf(if (isVodSeekable) stream.startPositionMs.coerceAtLeast(0L) else 0L)
    }
    var isScrubbingVodTimeline by remember(stream.id, stream.streamUrl) { mutableStateOf(false) }
    var appliedResumeFallbackForStream by remember(stream.id, stream.streamUrl, stream.startPositionMs) {
        mutableStateOf(false)
    }
    var showResumeBanner by remember(stream.id, stream.streamUrl, stream.startPositionMs) {
        mutableStateOf(isVodSeekable && stream.startPositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS)
    }
    LaunchedEffect(showResumeBanner, stream.id, stream.streamUrl) {
        if (showResumeBanner) {
            delay(7_500L)
            showResumeBanner = false
        }
    }
    var showDisplayOverlay by remember(isFullscreen, stream.id, isTvMode) {
        mutableStateOf(isFullscreen && isTvMode)
    }
    var overlayInteractionTick by remember { mutableIntStateOf(0) }
    var selectedSubtitleIndex by remember(stream.id, stream.streamUrl, stream.subtitles) {
        mutableIntStateOf(if (stream.subtitles.isNotEmpty()) 0 else -1)
    }

    val attemptLiveAutoRecovery: (Boolean) -> Boolean = { isBehindLiveWindow ->
        val active = currentStream
        if (!active.isLive || currentNetworkBlocked) {
            false
        } else {
            val nextAttempt = liveRecoveryAttemptCount + 1
            if (nextAttempt > LiveBufferProfile.MAX_LIVE_AUTO_RECOVERY_ATTEMPTS) {
                false
            } else {
                liveRecoveryAttemptCount = nextAttempt
                playerError = null
                isBuffering = true
                if (nextAttempt <= 2) {
                    liveRecoveryNotice = if (isBehindLiveWindow) {
                        context.getString(R.string.live_recovery_behind_window)
                    } else {
                        context.getString(
                            R.string.live_recovery_reconnecting_format,
                            nextAttempt,
                            LiveBufferProfile.MAX_LIVE_AUTO_RECOVERY_ATTEMPTS
                        )
                    }
                    KoolTvPlaybackEngine.reloadAtLiveEdge()
                } else {
                    liveRecoveryNotice = context.getString(
                        R.string.live_recovery_reloading_source_format,
                        nextAttempt,
                        LiveBufferProfile.MAX_LIVE_AUTO_RECOVERY_ATTEMPTS
                    )
                    validationNonce++
                    KoolTvPlaybackEngine.reloadAtLiveEdge()
                    onReloadStream()
                }
                true
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(backgroundPlaybackEnabled) {
        KoolTvPlaybackEngine.isBackgroundPlaybackEnabled = backgroundPlaybackEnabled
        if (backgroundPlaybackEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val fullscreenFocusRequester = remember { FocusRequester() }
    val osdPlayPauseFocusRequester = remember { FocusRequester() }

    LaunchedEffect(showDisplayOverlay, isFullscreen) {
        if (showDisplayOverlay) {
            if (isFullscreen && isTvMode) {
                runCatching { osdPlayPauseFocusRequester.requestFocus() }
            }
        } else if (isFullscreen) {
            runCatching { fullscreenFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showDisplayOverlay, overlayInteractionTick, isFullscreen, isScrubbingVodTimeline) {
        if (showDisplayOverlay && !isScrubbingVodTimeline) {
            delay(if (isTvMode) 4_800L else 3_500L)
            showDisplayOverlay = false
        }
    }

    DisposableEffect(isFullscreen, view) {
        val window = context.findActivity()?.window
        val previousCutoutMode = if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode
        } else {
            null
        }
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (isFullscreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val targetCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (window.attributes.layoutInDisplayCutoutMode != targetCutoutMode) {
                    val attrs = window.attributes
                    attrs.layoutInDisplayCutoutMode = targetCutoutMode
                    window.attributes = attrs
                }
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && window != null) {
                if (previousCutoutMode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val attrs = window.attributes
                    attrs.layoutInDisplayCutoutMode = previousCutoutMode
                    window.attributes = attrs
                }
                WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(context) {
        com.example.player.VideoDecoderSupport.ensureInitialized(context)
        com.example.player.LiveBufferSettings.ensureInitialized(context)
        com.example.player.timeshift.TimeshiftSettings.ensureInitialized(context)
    }
    val globalRenderSurfaceMode by com.example.player.VideoDecoderSupport.renderSurfaceMode.collectAsStateWithLifecycle()
    val decoderRebuildRevision by com.example.player.VideoDecoderSupport.decoderRebuildRevision.collectAsStateWithLifecycle()
    val liveBufferMode by com.example.player.LiveBufferSettings.bufferMode.collectAsStateWithLifecycle()
    val liveBufferRebuildRevision by com.example.player.LiveBufferSettings.bufferRebuildRevision.collectAsStateWithLifecycle()
    val timeshiftStatus by com.example.player.timeshift.TimeshiftManager.status.collectAsStateWithLifecycle()
    val timeshiftConfigRevision by com.example.player.timeshift.TimeshiftSettings.configRevision.collectAsStateWithLifecycle()

    var exoPlayer by remember(context) {
        mutableStateOf<ExoPlayer?>(KoolTvPlaybackEngine.currentPlayerOrNull())
    }

    val handleTimeshiftAwarePlayPause: (ExoPlayer) -> Unit = { player ->
        if (currentStream.isLive && !currentStream.isRadio && timeshiftStatus.isActive) {
            if (player.isPlaying || player.playWhenReady) {
                com.example.player.timeshift.TimeshiftManager.onPlayerPaused(
                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                    player = player
                )
            } else {
                com.example.player.timeshift.TimeshiftManager.onPlayerResumed(
                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                    player = player
                )
            }
        } else {
            if (player.isPlaying) player.pause() else player.play()
        }
    }

    LaunchedEffect(decoderRebuildRevision) {
        if (decoderRebuildRevision > 0 && KoolTvPlaybackEngine.currentPlayerOrNull() != null) {
            exoPlayer = KoolTvPlaybackEngine.recreatePlayerForDecoderChange(context)
        }
    }

    LaunchedEffect(liveBufferRebuildRevision) {
        if (liveBufferRebuildRevision > 0 && currentStream.isLive && !currentStream.isRadio && KoolTvPlaybackEngine.currentPlayerOrNull() != null) {
            exoPlayer = KoolTvPlaybackEngine.recreatePlayerForLiveBufferChange(context)
        }
    }

    var lastAppliedTimeshiftRevision by remember { mutableStateOf(timeshiftConfigRevision) }
    LaunchedEffect(timeshiftConfigRevision) {
        if (timeshiftConfigRevision != lastAppliedTimeshiftRevision) {
            lastAppliedTimeshiftRevision = timeshiftConfigRevision
            if (currentStream.isLive && !currentStream.isRadio && KoolTvPlaybackEngine.currentPlayerOrNull() != null) {
                exoPlayer = KoolTvPlaybackEngine.recreatePlayerForLiveBufferChange(context)
                validationNonce++
            }
        }
    }

    LaunchedEffect(
        stream.id,
        stream.streamUrl,
        stream.mimeType,
        stream.headers,
        backgroundPlaybackEnabled,
        cacheSizeLimitMb,
        validationNonce,
        isNetworkBlocked
    ) {
        if (isNetworkBlocked) {
            KoolTvPlaybackEngine.pausePlaybackForNetworkLoss()
            isBuffering = false
            isPlaying = false
            playerError = null
            return@LaunchedEffect
        }
        playerError = null
        val existingPlayer = KoolTvPlaybackEngine.currentPlayerOrNull()
        val existingUri = existingPlayer?.currentMediaItem?.localConfiguration?.uri?.toString()
        val matchesSameStream = existingUri == stream.streamUrl ||
            (stream.isLive && !stream.isRadio &&
                com.example.player.timeshift.TimeshiftManager.isActiveSessionForChannel(
                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                    channelKey = "${stream.id}|${stream.streamUrl}"
                ))
        val isAlreadyReadySameStream = existingPlayer != null &&
            existingPlayer.playbackState == Player.STATE_READY &&
            existingPlayer.playerError == null &&
            matchesSameStream
        if (isAlreadyReadySameStream && validationNonce == 0) {
            exoPlayer = existingPlayer
            isPlaying = existingPlayer.isPlaying
            isBuffering = false
            playerError = null
            return@LaunchedEffect
        }
        isBuffering = !isAlreadyReadySameStream
        KoolTvPlaybackEngine.validateAndPrepare(
            context = context,
            stream = stream,
            backgroundEnabled = backgroundPlaybackEnabled,
            cacheLimitMb = cacheSizeLimitMb
        ).onSuccess { (player, _) ->
            exoPlayer = player
            isPlaying = player.isPlaying
            isBuffering = player.playbackState == Player.STATE_BUFFERING
            if (player.playbackState == Player.STATE_READY) {
                playerError = null
            }
        }.onFailure { err ->
            if (currentNetworkBlocked) {
                isBuffering = false
                isPlaying = false
                playerError = null
                return@onFailure
            }
            val hasAlternateMirror = !stream.isLive &&
                !autoFallbackTriggeredForStream &&
                stream.sources.any {
                    val active = stream.activeSourceUrl ?: stream.streamUrl
                    it.url.isNotBlank() && it.url != active && it.url != stream.streamUrl
                }
            if (hasAlternateMirror) {
                autoFallbackTriggeredForStream = true
                currentVodFallback(stream)
            } else {
                isBuffering = false
                isPlaying = false
                playerError = PlayerErrorState(
                    message = err.localizedMessage ?: "Kein abspielbarer Stream gefunden",
                    isBehindLiveWindow = false,
                    attemptCount = (playerError?.attemptCount ?: 0) + 1
                )
            }
        }
    }

    val seekVodTo: (Long) -> Unit = { targetMs ->
        val activePlayer = exoPlayer
        if (activePlayer != null && isVodSeekable) {
            val durMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: vodDurationMs
            val clampedMs = if (durMs > 0L) {
                targetMs.coerceIn(0L, durMs)
            } else {
                targetMs.coerceAtLeast(0L)
            }
            activePlayer.seekTo(clampedMs)
            vodCurrentPositionMs = clampedMs
            if (durMs > 0L) {
                vodDurationMs = durMs
            }
            if (clampedMs < VodWatchProgress.MIN_RESUME_POSITION_MS) {
                showResumeBanner = false
            }
            if (isFullscreen && showDisplayOverlay) {
                overlayInteractionTick++
            }
            if (clampedMs >= VodWatchProgress.MIN_RESUME_POSITION_MS) {
                currentVodProgressCallback(currentStream, clampedMs, durMs, false)
            }
        }
    }

    val seekVodByDelta: (Long) -> Unit = { deltaMs ->
        val activePlayer = exoPlayer
        if (activePlayer != null && isVodSeekable) {
            val basePos = activePlayer.currentPosition.coerceAtLeast(0L)
            seekVodTo(basePos + deltaMs)
        }
    }

    val restartVodFromBeginning: () -> Unit = {
        showResumeBanner = false
        appliedResumeFallbackForStream = true
        val activePlayer = exoPlayer
        if (activePlayer != null && isVodSeekable) {
            activePlayer.seekTo(0L)
            vodCurrentPositionMs = 0L
        }
        if (isFullscreen && showDisplayOverlay) {
            overlayInteractionTick++
        }
        currentRestartVodCallback(currentStream)
    }

    LaunchedEffect(exoPlayer, stream.id, stream.streamUrl, isVodSeekable, isNetworkBlocked) {
        val activePlayer = exoPlayer ?: return@LaunchedEffect
        if (!isVodSeekable || isNetworkBlocked) return@LaunchedEffect
        while (true) {
            val durMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
            val posMs = activePlayer.currentPosition.coerceAtLeast(0L)
            val bufMs = activePlayer.bufferedPosition.coerceAtLeast(posMs)
            if (durMs > 0L) {
                vodDurationMs = durMs
            }
            vodCurrentPositionMs = if (durMs > 0L) posMs.coerceAtMost(durMs) else posMs
            vodBufferedPositionMs = if (durMs > 0L) bufMs.coerceAtMost(durMs) else bufMs
            delay(400L)
        }
    }

    LaunchedEffect(exoPlayer, stream.id, stream.streamUrl, isNetworkBlocked) {
        val activePlayer = exoPlayer ?: return@LaunchedEffect
        if (isNetworkBlocked) {
            bufferedSecondsAhead = 0
            return@LaunchedEffect
        }
        var lastKnownPosMs = activePlayer.currentPosition.coerceAtLeast(0L)
        var lastBufferedAheadMs = activePlayer.totalBufferedDuration.coerceAtLeast(0L)
        var bufferingStallMs = 0L
        var stableReadyMs = 0L
        var vodProgressTicks = 0
        var lastReportedVodPosMs = -1L
        while (true) {
            delay(1_000L)
            if (currentNetworkBlocked) {
                bufferedSecondsAhead = 0
                bufferingStallMs = 0L
                stableReadyMs = 0L
                continue
            }
            val currentPosMs = activePlayer.currentPosition.coerceAtLeast(0L)
            val bufferedPosMs = activePlayer.bufferedPosition.coerceAtLeast(currentPosMs)
            val totalBufMs = activePlayer.totalBufferedDuration.coerceAtLeast(0L)
            val bufferedAheadMs = maxOf(totalBufMs, (bufferedPosMs - currentPosMs).coerceAtLeast(0L))
            bufferedSecondsAhead = (bufferedAheadMs / 1_000L).toInt()
            if (currentStream.isLive) {
                isDynamicLiveWindow = activePlayer.isCurrentMediaItemDynamic
                val winDur = activePlayer.duration
                liveWindowDurationMs = if (winDur > 0L && winDur != C.TIME_UNSET) winDur else 0L
                val liveOff = activePlayer.currentLiveOffset
                currentLiveOffsetMs = if (liveOff >= 0L && liveOff != C.TIME_UNSET) liveOff else -1L
                if (!currentStream.isRadio) {
                    com.example.player.timeshift.TimeshiftManager.samplePlaybackState(
                        owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                        player = activePlayer
                    )
                }
            } else {
                isDynamicLiveWindow = false
                liveWindowDurationMs = 0L
                currentLiveOffsetMs = -1L
            }

            val playbackState = activePlayer.playbackState
            val wantsPlay = activePlayer.playWhenReady
            if (playbackState == Player.STATE_READY) {
                if (isBuffering) {
                    isBuffering = false
                }
            }
            if (playbackState == Player.STATE_READY && activePlayer.isPlaying) {
                bufferingStallMs = 0L
                stableReadyMs += 1_000L
                if (!currentStream.isLive && !currentStream.isRadio) {
                    vodProgressTicks += 1
                    val rawDurationMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                    val jumpedSignificantly = lastReportedVodPosMs >= 0L &&
                        kotlin.math.abs(currentPosMs - lastReportedVodPosMs) >= 8_000L
                    if (currentPosMs >= 5_000L && (vodProgressTicks >= 5 || jumpedSignificantly)) {
                        vodProgressTicks = 0
                        lastReportedVodPosMs = currentPosMs
                        currentVodProgressCallback(currentStream, currentPosMs, rawDurationMs, false)
                    }
                }
                if (stableReadyMs >= LiveBufferProfile.STABLE_RESET_DELAY_MS) {
                    if (currentStream.isLive) {
                        liveRecoveryAttemptCount = 0
                        liveRecoveryNotice = null
                    } else {
                        vodTransientRetryCount = 0
                    }
                }
            } else if (wantsPlay &&
                playbackState == Player.STATE_BUFFERING &&
                playerError == null
            ) {
                stableReadyMs = 0L
                val isDownloadingBuffer = bufferedAheadMs > lastBufferedAheadMs + 250L
                if (currentPosMs == lastKnownPosMs && !isDownloadingBuffer) {
                    bufferingStallMs += 1_000L
                } else {
                    bufferingStallMs = 0L
                }
                if (bufferingStallMs >= LiveBufferProfile.STALL_WATCHDOG_TIMEOUT_MS) {
                    bufferingStallMs = 0L
                    if (currentStream.isLive) {
                        val recovered = attemptLiveAutoRecovery(false)
                        if (!recovered) {
                            isBuffering = false
                            liveRecoveryNotice = null
                            playerError = PlayerErrorState(
                                message = context.getString(R.string.live_stall_timeout_error),
                                isBehindLiveWindow = false,
                                attemptCount = liveRecoveryAttemptCount
                            )
                        }
                    } else if (vodTransientRetryCount < 2) {
                        vodTransientRetryCount += 1
                        playerError = null
                        isBuffering = true
                        activePlayer.seekTo(currentPosMs)
                        activePlayer.prepare()
                        activePlayer.play()
                    }
                }
            } else {
                stableReadyMs = 0L
                if (playbackState != Player.STATE_BUFFERING) {
                    bufferingStallMs = 0L
                }
            }
            lastKnownPosMs = currentPosMs
            lastBufferedAheadMs = bufferedAheadMs
        }
    }

    LaunchedEffect(exoPlayer, stream.id, stream.isRadio) {
        val activePlayer = exoPlayer ?: return@LaunchedEffect
        if (!stream.isRadio || activePlayer.playbackState == Player.STATE_IDLE) return@LaunchedEffect
        RadioMetadataParser.extractFromMediaMetadata(
            mediaMetadata = activePlayer.mediaMetadata,
            stationTitle = stream.title
        )?.let { extracted ->
            currentRadioTitleCallback(extracted)
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner, backgroundPlaybackEnabled) {
        val activePlayer = exoPlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                if (!currentStream.isRadio) return
                RadioMetadataParser.extractFromMediaMetadata(
                    mediaMetadata = mediaMetadata,
                    stationTitle = currentStream.title
                )?.let { extracted ->
                    currentRadioTitleCallback(extracted)
                }
            }

            override fun onMetadata(metadata: Metadata) {
                if (!currentStream.isRadio) return
                RadioMetadataParser.extractFromStreamMetadata(
                    metadata = metadata,
                    stationTitle = currentStream.title
                )?.let { extracted ->
                    currentRadioTitleCallback(extracted)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && activePlayer.playbackState == Player.STATE_READY) {
                    isBuffering = false
                    vodTransientRetryCount = 0
                } else if (!playing && !currentStream.isLive && !currentStream.isRadio) {
                    val posMs = activePlayer.currentPosition.coerceAtLeast(0L)
                    val durMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                    if (posMs >= 5_000L) {
                        currentVodProgressCallback(currentStream, posMs, durMs, false)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                    if (activePlayer.isPlaying) {
                        vodTransientRetryCount = 0
                    }
                    if (!currentStream.isLive && !currentStream.isRadio) {
                        val readyDurMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                        if (readyDurMs > 0L) {
                            vodDurationMs = readyDurMs
                        }
                        if (!appliedResumeFallbackForStream &&
                            currentStream.startPositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS
                        ) {
                            appliedResumeFallbackForStream = true
                            val curPos = activePlayer.currentPosition.coerceAtLeast(0L)
                            if (curPos < 2_000L) {
                                val safeTarget = if (readyDurMs > 10_000L) {
                                    currentStream.startPositionMs.coerceIn(0L, readyDurMs - 5_000L)
                                } else {
                                    currentStream.startPositionMs
                                }
                                activePlayer.seekTo(safeTarget)
                                vodCurrentPositionMs = safeTarget
                            }
                        } else {
                            vodCurrentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
                        }
                        vodBufferedPositionMs = activePlayer.bufferedPosition.coerceAtLeast(vodCurrentPositionMs)
                    }
                } else if (playbackState == Player.STATE_ENDED &&
                    !currentStream.isLive &&
                    !currentStream.isRadio
                ) {
                    val durMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                    val posMs = if (durMs > 0L) durMs else activePlayer.currentPosition.coerceAtLeast(0L)
                    currentVodProgressCallback(currentStream, posMs, durMs, true)
                } else if (playbackState == Player.STATE_ENDED &&
                    currentStream.isLive &&
                    !currentNetworkBlocked
                ) {
                    if (!attemptLiveAutoRecovery(false)) {
                        liveRecoveryNotice = null
                        playerError = PlayerErrorState(
                            message = context.getString(R.string.live_stream_ended_error),
                            isBehindLiveWindow = false,
                            attemptCount = liveRecoveryAttemptCount
                        )
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (currentNetworkBlocked) {
                    isBuffering = false
                    isPlaying = false
                    playerError = null
                    return
                }
                val isBehindLive = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                val active = currentStream
                val currentItemUri = activePlayer.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                if (active.isLive && com.example.player.timeshift.TimeshiftStreamProxy.isLocalLoopbackUrl(currentItemUri)) {
                    val directFallbackUrl = com.example.player.timeshift.TimeshiftManager.consumeDirectFallbackOnProxyError(
                        context = context,
                        owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP
                    )
                    if (!directFallbackUrl.isNullOrBlank()) {
                        playerError = null
                        isBuffering = true
                        liveRecoveryNotice = null
                        exoPlayer = KoolTvPlaybackEngine.prepareAndPlay(
                            context = context,
                            stream = active.copy(streamUrl = directFallbackUrl),
                            backgroundEnabled = backgroundPlaybackEnabled,
                            cacheLimitMb = cacheSizeLimitMb
                        )
                        return
                    }
                }
                if (active.isLive && attemptLiveAutoRecovery(isBehindLive)) {
                    return
                }
                val isTransientVodIo = !active.isLive &&
                    !isBehindLive &&
                    vodTransientRetryCount < 2 &&
                    (error.errorCode in 2000..2999) &&
                    (activePlayer.currentPosition > 1_500L ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
                if (isTransientVodIo) {
                    vodTransientRetryCount += 1
                    playerError = null
                    isBuffering = true
                    val resumePosMs = activePlayer.currentPosition.coerceAtLeast(0L)
                    activePlayer.seekTo(resumePosMs)
                    activePlayer.prepare()
                    activePlayer.play()
                    return
                }
                val activeSourceUrl = active.activeSourceUrl ?: active.streamUrl
                val hasAlternateMirror = !isBehindLive &&
                    !active.isLive &&
                    !autoFallbackTriggeredForStream &&
                    active.sources.any {
                        it.url.isNotBlank() && it.url != activeSourceUrl && it.url != active.streamUrl
                    }
                if (hasAlternateMirror) {
                    autoFallbackTriggeredForStream = true
                    isBuffering = true
                    playerError = null
                    currentVodFallback(active)
                } else {
                    isBuffering = false
                    liveRecoveryNotice = null
                    playerError = PlayerErrorState(
                        message = "Stream-Hinweis: ${error.errorCodeName}",
                        isBehindLiveWindow = isBehindLive,
                        attemptCount = (playerError?.attemptCount ?: 0) + 1
                    )
                }
            }
        }
        activePlayer.addListener(listener)
        isPlaying = activePlayer.isPlaying
        isBuffering = activePlayer.playbackState == Player.STATE_BUFFERING

        var wasPlayingBeforeBackground = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    wasPlayingBeforeBackground = activePlayer.isPlaying || activePlayer.playWhenReady
                    if (!currentStream.isLive && !currentStream.isRadio) {
                        val posMs = activePlayer.currentPosition.coerceAtLeast(0L)
                        val durMs = activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                        if (posMs >= 5_000L) {
                            currentVodProgressCallback(currentStream, posMs, durMs, false)
                        }
                    } else if (!currentStream.isRadio &&
                        com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
                            com.example.player.timeshift.TimeshiftOwner.MAIN_APP
                        )
                    ) {
                        KoolTvPlaybackEngine.ensureServiceRunning(context)
                    }
                    KoolTvPlaybackEngine.pauseOnBackgroundIfNeeded()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!backgroundPlaybackEnabled && wasPlayingBeforeBackground && !currentNetworkBlocked) {
                        if (currentStream.isLive && !currentStream.isRadio &&
                            com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
                                com.example.player.timeshift.TimeshiftOwner.MAIN_APP
                            )
                        ) {
                            com.example.player.timeshift.TimeshiftManager.onPlayerResumed(
                                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                player = activePlayer
                            )
                        } else {
                            activePlayer.play()
                        }
                    }
                    wasPlayingBeforeBackground = false
                    isPlaying = activePlayer.isPlaying
                    isBuffering = activePlayer.playbackState == Player.STATE_BUFFERING
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            if (!currentStream.isLive && !currentStream.isRadio) {
                val posMs = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                val durMs = runCatching {
                    activePlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                }.getOrDefault(0L)
                if (posMs >= 5_000L) {
                    currentVodProgressCallback(currentStream, posMs, durMs, false)
                }
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
            activePlayer.removeListener(listener)
        }
    }

    val triggerReload: () -> Unit = {
        if (currentNetworkBlocked) {
            onRetryNetwork()
        } else {
            val currentErr = playerError
            playerError = null
            liveRecoveryNotice = null
            liveRecoveryAttemptCount = 0
            isBuffering = true
            if (currentErr?.isBehindLiveWindow == true && currentErr.attemptCount <= 1) {
                KoolTvPlaybackEngine.reloadAtLiveEdge()
            } else {
                validationNonce++
                KoolTvPlaybackEngine.reloadAtLiveEdge()
                onReloadStream()
            }
        }
    }

    val accentColor = Color(stream.accentColorHex)

    LaunchedEffect(isFullscreen) {
        if (isFullscreen) {
            runCatching {
                if (showDisplayOverlay && isTvMode) {
                    osdPlayPauseFocusRequester.requestFocus()
                } else {
                    fullscreenFocusRequester.requestFocus()
                }
            }
        }
    }

    val cycleResizeMode: () -> Unit = {
        hasManualResizeOverride = true
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    val resizeModeLabel = when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> stringResource(R.string.aspect_mode_zoom)
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> stringResource(R.string.aspect_mode_fill)
        else -> stringResource(R.string.aspect_mode_fit)
    }

    val toggleSubtitleTrack: () -> Unit = {
        if (!stream.isLive && stream.subtitles.isNotEmpty()) {
            val nextIdx = if (selectedSubtitleIndex + 1 >= stream.subtitles.size) {
                -1
            } else {
                selectedSubtitleIndex + 1
            }
            selectedSubtitleIndex = nextIdx
            val player = exoPlayer
            if (player != null) {
                val builder = player.trackSelectionParameters.buildUpon()
                if (nextIdx < 0) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val track = stream.subtitles[nextIdx]
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    if (track.language.isNotBlank()) {
                        builder.setPreferredTextLanguage(track.language)
                    }
                }
                player.trackSelectionParameters = builder.build()
            }
        }
    }

    val handleRemoteOrKeyboardKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
        if (event.type != KeyEventType.KeyDown) {
            false
        } else {
            if (isFullscreen && showDisplayOverlay) {
                overlayInteractionTick++
            }
            when (event.key) {
                Key.MediaPlayPause, Key.Spacebar -> {
                    exoPlayer?.let { player ->
                        handleTimeshiftAwarePlayPause(player)
                    }
                    true
                }
                Key.MediaPlay -> {
                    exoPlayer?.let { player ->
                        if (currentStream.isLive && !currentStream.isRadio && timeshiftStatus.isActive) {
                            com.example.player.timeshift.TimeshiftManager.onPlayerResumed(
                                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                player = player
                            )
                        } else {
                            player.play()
                        }
                    }
                    true
                }
                Key.MediaPause -> {
                    exoPlayer?.let { player ->
                        if (currentStream.isLive && !currentStream.isRadio && timeshiftStatus.isActive) {
                            com.example.player.timeshift.TimeshiftManager.onPlayerPaused(
                                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                player = player
                            )
                        } else {
                            player.pause()
                        }
                    }
                    true
                }
                Key.MediaFastForward, Key.MediaSkipForward -> {
                    if (isVodSeekable) {
                        seekVodByDelta(if (isTvMode) 15_000L else 10_000L)
                        if (isFullscreen) {
                            showDisplayOverlay = true
                            overlayInteractionTick++
                        }
                    }
                    true
                }
                Key.MediaRewind, Key.MediaSkipBackward -> {
                    if (isVodSeekable) {
                        seekVodByDelta(if (isTvMode) -15_000L else -10_000L)
                        if (isFullscreen) {
                            showDisplayOverlay = true
                            overlayInteractionTick++
                        }
                    }
                    true
                }
                Key.ChannelUp, Key.PageUp -> {
                    if (stream.isLive) {
                        onZapNext()
                        true
                    } else {
                        false
                    }
                }
                Key.ChannelDown, Key.PageDown -> {
                    if (stream.isLive) {
                        onZapPrevious()
                        true
                    } else {
                        false
                    }
                }
                Key.F -> {
                    onToggleFullscreen()
                    true
                }
                Key.M, Key.VolumeMute -> {
                    val nextMute = !isMuted
                    isMuted = nextMute
                    exoPlayer?.volume = if (nextMute) 0f else 1f
                    true
                }
                Key.Menu -> {
                    if (isFullscreen) {
                        showDisplayOverlay = !showDisplayOverlay
                        if (showDisplayOverlay) overlayInteractionTick++
                        true
                    } else {
                        false
                    }
                }
                Key.Escape, Key.Back -> {
                    when {
                        isFullscreen && showDisplayOverlay && isTvMode -> {
                            showDisplayOverlay = false
                            true
                        }
                        isFullscreen -> {
                            onToggleFullscreen()
                            true
                        }
                        else -> false
                    }
                }
                Key.DirectionUp, Key.DirectionDown -> {
                    if (isFullscreen && !showDisplayOverlay) {
                        showDisplayOverlay = true
                        overlayInteractionTick++
                        true
                    } else {
                        false
                    }
                }
                Key.DirectionRight -> {
                    if (isFullscreen && !showDisplayOverlay) {
                        if (isVodSeekable) {
                            seekVodByDelta(if (isTvMode) 15_000L else 10_000L)
                        }
                        showDisplayOverlay = true
                        overlayInteractionTick++
                        true
                    } else {
                        false
                    }
                }
                Key.DirectionLeft -> {
                    if (isFullscreen && !showDisplayOverlay) {
                        if (isVodSeekable) {
                            seekVodByDelta(if (isTvMode) -15_000L else -10_000L)
                        }
                        showDisplayOverlay = true
                        overlayInteractionTick++
                        true
                    } else {
                        false
                    }
                }
                Key.DirectionCenter, Key.Enter -> {
                    if (isFullscreen && !showDisplayOverlay) {
                        showDisplayOverlay = true
                        overlayInteractionTick++
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }

    val uniqueSources = remember(stream.sources) { stream.sources.distinctBy { it.url } }

    if (showStopRadioRecDialog) {
        AlertDialog(
            onDismissRequest = { showStopRadioRecDialog = false },
            containerColor = CharcoalSurface,
            titleContentColor = TextIvory,
            textContentColor = TextWarmGray,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = stringResource(R.string.radio_rec_stop_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.radio_rec_stop_dialog_body, stream.title),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStopRadioRecDialog = false
                        onToggleLiveRecording()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.radio_rec_stop_confirm),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopRadioRecDialog = false }) {
                    Text(
                        text = stringResource(R.string.radio_rec_keep_running),
                        color = TextWarmGray
                    )
                }
            }
        )
    }

    if (isFullscreen) {
        Surface(
            color = Color.Black,
            shape = RoundedCornerShape(0.dp),
            modifier = modifier
                .fillMaxSize()
                .focusRequester(fullscreenFocusRequester)
                .focusable()
                .onPreviewKeyEvent(handleRemoteOrKeyboardKey)
                .testTag("nexus_player_dock")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showDisplayOverlay = !showDisplayOverlay
                        if (showDisplayOverlay) overlayInteractionTick++
                    }
            ) {
                NexusVideoViewportView(
                    exoPlayer = exoPlayer,
                    resizeMode = resizeMode,
                    keepScreenOn = isPlaying,
                    renderSurfaceMode = globalRenderSurfaceMode,
                    modifier = Modifier.fillMaxSize()
                )

                if (stream.isRadio) {
                    RadioPlayerVisualizerCanvas(
                        stream = stream,
                        radioSongTitle = radioSongTitle,
                        isPlaying = isPlaying,
                        isRecording = isRecordingLive,
                        radioRecordingInfo = radioRecordingInfo,
                        compact = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (isBuffering && !isNetworkBlocked && playerError == null && !isRecordingLive) {
                    CircularProgressIndicator(
                        color = ElectricCyan,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(48.dp)
                    )
                }

                if (isNetworkBlocked) {
                    PlayerNetworkErrorOverlay(
                        reason = networkErrorReason,
                        onRetryNetwork = onRetryNetwork
                    )
                }

                if (!stream.isRadio) {
                    com.example.player.DecoderFallbackBanner(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 92.dp)
                    )
                } else {
                    playerError?.let { err ->
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .padding(24.dp)
                                .border(1.dp, BroadcastAmber.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                                .dpadFocusableRing(RoundedCornerShape(14.dp), ElectricCyan)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = triggerReload)
                                .testTag("player_reload_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.reload_stream),
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column {
                                    Text(
                                        text = err.message,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BroadcastAmber,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.reload_stream),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                if (isVodSeekable && showResumeBanner) {
                    VodResumeNoticeBanner(
                        visible = showResumeBanner,
                        resumePositionMs = stream.startPositionMs,
                        compact = false,
                        onRestartFromBeginning = restartVodFromBeginning,
                        onDismiss = { showResumeBanner = false },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(
                                top = if (showDisplayOverlay) {
                                    if (isTvMode) 82.dp else 68.dp
                                } else {
                                    18.dp
                                },
                                start = 16.dp,
                                end = 16.dp
                            )
                    )
                }

                if (showDisplayOverlay) {
                    // Top Fullscreen TV OSD Header
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.88f), Color.Transparent)
                                )
                            )
                            .padding(
                                horizontal = if (isTvMode) 28.dp else 14.dp,
                                vertical = if (isTvMode) 20.dp else 12.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(if (stream.isLive) LiveCrimson else EmeraldSignal)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stream.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subLine = (liveRecoveryNotice ?: statusBanner)?.takeIf { it.isNotBlank() }
                                        ?: stream.subtitle
                                    if (subLine.isNotBlank()) {
                                        Text(
                                            text = subLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (liveRecoveryNotice != null || statusBanner != null) {
                                                BroadcastAmber
                                            } else {
                                                TextSecondaryDark
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("player_status_note_text")
                                        )
                                    }
                                }

                                if (stream.isLive) {
                                    LiveBufferBadge(
                                        bufferedSecondsAhead = bufferedSecondsAhead,
                                        targetSeconds = liveBufferMode.targetSeconds,
                                        isDynamicLiveWindow = isDynamicLiveWindow,
                                        liveWindowDurationMs = liveWindowDurationMs,
                                        currentLiveOffsetMs = currentLiveOffsetMs,
                                        modifier = Modifier.testTag("player_live_buffer_badge")
                                    )
                                    if (!stream.isRadio) {
                                        com.example.player.timeshift.TimeshiftStatusBadge(
                                            status = timeshiftStatus,
                                            onJumpToLive = {
                                                com.example.player.timeshift.TimeshiftManager.jumpToLive(
                                                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                    player = exoPlayer
                                                )
                                            },
                                            testTag = "player_timeshift_status_badge"
                                        )
                                        if (timeshiftStatus.isDelayedFromLive) {
                                            com.example.player.timeshift.TimeshiftJumpToLiveChip(
                                                onJumpToLive = {
                                                    com.example.player.timeshift.TimeshiftManager.jumpToLive(
                                                        owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                        player = exoPlayer
                                                    )
                                                },
                                                testTag = "player_timeshift_jump_live_chip"
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    color = accentColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "${stream.badgeText} • ${stream.resolution}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (stream.isLive && !stream.isRadio) {
                                    com.example.player.timeshift.TimeshiftProfileQuickChip(
                                        owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                        testTag = "player_timeshift_profile_chip"
                                    )
                                    com.example.player.LiveBufferQuickCycleChip(
                                        testTag = "player_live_buffer_cycle_chip"
                                    )
                                }
                                if (!stream.isRadio) {
                                    com.example.player.DecoderQuickToggleChip(
                                        testTag = "player_decoder_toggle_chip"
                                    )
                                }
                                Surface(
                                    color = BroadcastAmber.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .border(1.dp, BroadcastAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .dpadFocusableRing(RoundedCornerShape(10.dp), ElectricCyan)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onOpenInVlc(stream) }
                                        .testTag("nexus_to_vlc_button")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = stringResource(R.string.play_vlc),
                                            tint = BroadcastAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "VLC",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = BroadcastAmber
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = onToggleFullscreen,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(ObsidianBg.copy(alpha = 0.85f))
                                        .border(1.dp, ElectricCyan.copy(alpha = 0.7f), CircleShape)
                                        .dpadFocusableRing(CircleShape, Color.White)
                                        .testTag("nexus_fullscreen_exit_tap_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FullscreenExit,
                                        contentDescription = stringResource(R.string.fullscreen_toggle),
                                        tint = ElectricCyan
                                    )
                                }

                                IconButton(
                                    onClick = onClosePlayer,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(ObsidianBg.copy(alpha = 0.85f))
                                        .border(1.dp, ObsidianBorder, CircleShape)
                                        .dpadFocusableRing(CircleShape, ElectricCyan)
                                        .testTag("close_nexus_player_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.close_player),
                                        tint = TextPrimaryDark
                                    )
                                }

                                Surface(
                                    color = ObsidianBg.copy(alpha = 0.86f),
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier
                                        .border(1.5.dp, LiveCrimson, RoundedCornerShape(24.dp))
                                        .dpadFocusableRing(RoundedCornerShape(24.dp), ElectricCyan)
                                        .clip(RoundedCornerShape(24.dp))
                                        .clickable {
                                            KoolTvPlaybackEngine.shutdown(context)
                                            onExitApp()
                                        }
                                        .testTag("display_exit_app_button")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PowerSettingsNew,
                                            contentDescription = stringResource(R.string.exit_app_description),
                                            tint = LiveCrimson,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.exit_app),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = LiveCrimson
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Fullscreen TV OSD Transport Strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))
                                )
                            )
                            .padding(
                                horizontal = if (isTvMode) 28.dp else 14.dp,
                                vertical = if (isTvMode) 20.dp else 12.dp
                            )
                    ) {
                        if (isVodSeekable) {
                            VodPlaybackSeekBar(
                                currentPositionMs = vodCurrentPositionMs,
                                durationMs = vodDurationMs,
                                bufferedPositionMs = vodBufferedPositionMs,
                                isTvMode = isTvMode,
                                compact = false,
                                onScrubStateChanged = { scrubbing ->
                                    isScrubbingVodTimeline = scrubbing
                                    if (!scrubbing) {
                                        overlayInteractionTick++
                                    }
                                },
                                onSeekTo = { targetMs ->
                                    seekVodTo(targetMs)
                                },
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (stream.isLive) {
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            onZapPrevious()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("player_zap_prev_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SkipPrevious,
                                            contentDescription = stringResource(R.string.channel_zap_prev),
                                            tint = TextPrimaryDark
                                        )
                                    }
                                }

                                if (stream.isLive && !stream.isRadio && timeshiftStatus.isProxySupported) {
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            com.example.player.timeshift.TimeshiftManager.seekBy(
                                                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                player = exoPlayer,
                                                deltaMs = -10_000L
                                            )
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("player_timeshift_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Replay10,
                                            contentDescription = "10 Sekunden zurückspulen",
                                            tint = TextPrimaryDark
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        overlayInteractionTick++
                                        val player = exoPlayer ?: return@IconButton
                                        handleTimeshiftAwarePlayPause(player)
                                    },
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(ElectricCyan.copy(alpha = 0.22f))
                                        .border(1.dp, ElectricCyan.copy(alpha = 0.7f), CircleShape)
                                        .focusRequester(osdPlayPauseFocusRequester)
                                        .dpadFocusableRing(CircleShape, Color.White)
                                        .testTag("nexus_play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Play/Pause",
                                        tint = ElectricCyan
                                    )
                                }

                                if (stream.isLive && !stream.isRadio && timeshiftStatus.isProxySupported) {
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            com.example.player.timeshift.TimeshiftManager.seekBy(
                                                owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                player = exoPlayer,
                                                deltaMs = 10_000L
                                            )
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("player_timeshift_forward_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Forward10,
                                            contentDescription = "10 Sekunden vorspulen",
                                            tint = TextPrimaryDark
                                        )
                                    }
                                }

                                if (stream.isLive) {
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            onZapNext()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("player_zap_next_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SkipNext,
                                            contentDescription = stringResource(R.string.channel_zap_next),
                                            tint = TextPrimaryDark
                                        )
                                    }

                                    if (hasPreviousChannel) {
                                        IconButton(
                                            onClick = {
                                                overlayInteractionTick++
                                                onSwitchToLastChannel()
                                            },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(ObsidianSurface.copy(alpha = 0.85f))
                                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                                .testTag("player_last_channel_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.History,
                                                contentDescription = stringResource(R.string.recall_last_channel),
                                                tint = ElectricCyan
                                            )
                                        }
                                    }

                                    Surface(
                                        color = if (isRecordingLive) LiveCrimson else LiveCrimson.copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .border(1.dp, LiveCrimson, RoundedCornerShape(10.dp))
                                            .dpadFocusableRing(RoundedCornerShape(10.dp), ElectricCyan)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                overlayInteractionTick++
                                                handleRecButtonClick()
                                            }
                                            .testTag("nexus_rec_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FiberManualRecord,
                                                contentDescription = stringResource(R.string.rec_content_desc),
                                                tint = if (isRecordingLive) Color.White else LiveCrimson,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (isRecordingLive) {
                                                    "REC ${formatElapsedClock(recordingElapsedSeconds)}"
                                                } else {
                                                    stringResource(R.string.rec_start)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isRecordingLive) Color.White else LiveCrimson
                                            )
                                        }
                                    }
                                } else if (isVodSeekable) {
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            seekVodByDelta(-10_000L)
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("vod_seek_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Replay10,
                                            contentDescription = stringResource(R.string.vod_seek_back_10),
                                            tint = TextPrimaryDark
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            seekVodByDelta(10_000L)
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("vod_seek_forward_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Forward10,
                                            contentDescription = stringResource(R.string.vod_seek_forward_10),
                                            tint = TextPrimaryDark
                                        )
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        overlayInteractionTick++
                                        triggerReload()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(ObsidianSurface.copy(alpha = 0.85f))
                                        .dpadFocusableRing(CircleShape, ElectricCyan)
                                        .testTag("nexus_reload_control_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.reload_stream),
                                        tint = TextPrimaryDark
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        overlayInteractionTick++
                                        onOpenCastPicker()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCastActive) ElectricCyan.copy(alpha = 0.24f)
                                            else ObsidianSurface.copy(alpha = 0.85f)
                                        )
                                        .dpadFocusableRing(CircleShape, ElectricCyan)
                                        .testTag("nexus_cast_button")
                                ) {
                                    Icon(
                                        imageVector = if (isCastActive) {
                                            Icons.Default.CastConnected
                                        } else {
                                            Icons.Default.Cast
                                        },
                                        contentDescription = stringResource(R.string.cast_button_content_desc),
                                        tint = if (isCastActive) ElectricCyan else TextPrimaryDark
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        overlayInteractionTick++
                                        val nextMute = !isMuted
                                        isMuted = nextMute
                                        exoPlayer?.volume = if (nextMute) 0f else 1f
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(ObsidianSurface.copy(alpha = 0.85f))
                                        .dpadFocusableRing(CircleShape, ElectricCyan)
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) {
                                            Icons.AutoMirrored.Filled.VolumeOff
                                        } else {
                                            Icons.AutoMirrored.Filled.VolumeUp
                                        },
                                        contentDescription = "Ton",
                                        tint = if (isMuted) LiveCrimson else TextPrimaryDark
                                    )
                                }

                                if (!stream.isLive && stream.subtitles.isNotEmpty()) {
                                    val activeSub = stream.subtitles.getOrNull(selectedSubtitleIndex)
                                    IconButton(
                                        onClick = {
                                            overlayInteractionTick++
                                            toggleSubtitleTrack()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianSurface.copy(alpha = 0.85f))
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("nexus_subtitles_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Subtitles,
                                            contentDescription = if (activeSub != null) {
                                                "Untertitel: ${activeSub.label}"
                                            } else {
                                                "Untertitel: Aus"
                                            },
                                            tint = if (activeSub != null) ElectricCyan else TextSecondaryDark
                                        )
                                    }
                                }

                                Surface(
                                    color = ObsidianSurface.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                        .dpadFocusableRing(RoundedCornerShape(10.dp), ElectricCyan)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            overlayInteractionTick++
                                            cycleResizeMode()
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AspectRatio,
                                            contentDescription = "Format",
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = resizeModeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextPrimaryDark,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        if (uniqueSources.size > 1) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(uniqueSources, key = { it.url }) { src ->
                                    val isActive = src.url == stream.activeSourceUrl
                                    Surface(
                                        color = if (isActive) CinemaCrimsonContainer else CharcoalSurface.copy(alpha = 0.88f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .border(
                                                width = 1.dp,
                                                color = if (isActive) CinemaCrimsonBright else CharcoalBorder,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .dpadFocusableRing(RoundedCornerShape(10.dp), CinemaCrimsonBright)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !isActive) {
                                                overlayInteractionTick++
                                                onSwitchMirror(src)
                                            }
                                            .testTag("mirror_chip_${src.name}")
                                    ) {
                                        Text(
                                            text = src.displayLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isActive) TextIvory else TextWarmGray,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Non-fullscreen Docked / Mini-Player Modes
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val dockMaxWidth = maxWidth
        val useCompactMiniLayout = isTvMode || dockMaxWidth >= 600.dp

        if (useCompactMiniLayout && stream.isRadio) {
            // Ultra-slim single-row Radio Audio Bar (~64dp tall) for Android TV / tablets / landscape
            // so the Radio station list below remains generously visible and easy to browse.
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .border(
                        width = 1.5.dp,
                        color = if (isRecordingLive) LiveCrimson else ElectricCyan.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .onPreviewKeyEvent(handleRemoteOrKeyboardKey)
                    .clip(RoundedCornerShape(14.dp))
                    .testTag("nexus_player_dock")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Compact Radio emblem (click opens Fullscreen Visualizer)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isRecordingLive) LiveCrimson.copy(alpha = 0.22f)
                                else CinemaCrimson.copy(alpha = 0.22f)
                            )
                            .border(
                                1.dp,
                                if (isRecordingLive) LiveCrimson else CinemaCrimsonBright.copy(alpha = 0.65f),
                                RoundedCornerShape(10.dp)
                            )
                            .dpadFocusableRing(RoundedCornerShape(10.dp), ElectricCyan)
                            .clickable(onClick = onToggleFullscreen)
                    ) {
                        if (isBuffering && !isNetworkBlocked && playerError == null && !isRecordingLive) {
                            CircularProgressIndicator(
                                color = ElectricCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Radio,
                                contentDescription = stringResource(R.string.fullscreen_toggle),
                                tint = if (isRecordingLive) LiveCrimson else CinemaCrimsonBright,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Station title + live ICY song / status line
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = if (isRecordingLive) LiveCrimson else ElectricCyan.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier.border(
                                    1.dp,
                                    if (isRecordingLive) LiveCrimson else ElectricCyan.copy(alpha = 0.6f),
                                    RoundedCornerShape(5.dp)
                                )
                            ) {
                                Text(
                                    text = if (isRecordingLive) {
                                        "REC ${formatElapsedClock(recordingElapsedSeconds)}"
                                    } else {
                                        "RADIO"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isRecordingLive) Color.White else ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }

                            Text(
                                text = stream.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            if (stream.badgeText.isNotBlank()) {
                                Surface(
                                    color = accentColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = stream.badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        val isShowingLiveRadioMeta = !isNetworkBlocked &&
                            playerError == null &&
                            liveRecoveryNotice.isNullOrBlank() &&
                            statusBanner.isNullOrBlank() &&
                            !radioSongTitle.isNullOrBlank()
                        val radioSecondLine = when {
                            isNetworkBlocked -> networkErrorReason
                            playerError != null -> "${playerError?.message} – ${stringResource(R.string.reload_stream)}"
                            !liveRecoveryNotice.isNullOrBlank() -> liveRecoveryNotice.orEmpty()
                            !statusBanner.isNullOrBlank() -> statusBanner
                            !radioSongTitle.isNullOrBlank() -> "🎵 $radioSongTitle"
                            else -> stream.subtitle
                        }
                        if (radioSecondLine.isNotBlank()) {
                            Text(
                                text = radioSecondLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    isNetworkBlocked -> LiveCrimson
                                    playerError != null || liveRecoveryNotice != null || statusBanner != null -> BroadcastAmber
                                    !radioSongTitle.isNullOrBlank() -> ElectricCyan
                                    else -> TextSecondaryDark
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .then(
                                        if (isShowingLiveRadioMeta) {
                                            Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .then(
                                        if (playerError != null) {
                                            Modifier
                                                .clickable(onClick = triggerReload)
                                                .testTag("player_reload_button")
                                        } else {
                                            Modifier.testTag("player_status_note_text")
                                        }
                                    )
                            )
                        }
                    }

                    // Single-row compact controls (48dp touch targets, D-Pad focusable)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = onZapPrevious,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("player_zap_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = stringResource(R.string.channel_zap_prev),
                                tint = TextPrimaryDark
                            )
                        }

                        IconButton(
                            onClick = {
                                val player = exoPlayer ?: return@IconButton
                                handleTimeshiftAwarePlayPause(player)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("nexus_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = ElectricCyan
                            )
                        }

                        IconButton(
                            onClick = onZapNext,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("player_zap_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = stringResource(R.string.channel_zap_next),
                                tint = TextPrimaryDark
                            )
                        }

                        IconButton(
                            onClick = handleRecButtonClick,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, LiveCrimson)
                                .testTag("nexus_rec_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FiberManualRecord,
                                contentDescription = stringResource(R.string.rec_content_desc),
                                tint = if (isRecordingLive) LiveCrimson else TextSecondaryDark
                            )
                        }

                        IconButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("nexus_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = stringResource(R.string.fullscreen_toggle),
                                tint = TextPrimaryDark
                            )
                        }

                        IconButton(
                            onClick = onOpenCastPicker,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("nexus_cast_button")
                        ) {
                            Icon(
                                imageVector = if (isCastActive) Icons.Default.CastConnected else Icons.Default.Cast,
                                contentDescription = stringResource(R.string.cast_button_content_desc),
                                tint = if (isCastActive) ElectricCyan else TextPrimaryDark
                            )
                        }

                        IconButton(
                            onClick = triggerReload,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("nexus_reload_control_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.reload_stream),
                                tint = TextPrimaryDark
                            )
                        }

                        if (dockMaxWidth >= 720.dp) {
                            Surface(
                                color = BroadcastAmber.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .border(1.dp, BroadcastAmber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .dpadFocusableRing(RoundedCornerShape(8.dp), ElectricCyan)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenInVlc(stream) }
                                    .testTag("nexus_to_vlc_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = stringResource(R.string.play_vlc),
                                        tint = BroadcastAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "VLC",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = BroadcastAmber
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onClosePlayer,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("close_nexus_player_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.close_player),
                                tint = TextSecondaryDark
                            )
                        }
                    }
                }
            }
            return@BoxWithConstraints
        }

        if (useCompactMiniLayout) {
            // Compact horizontal TV/landscape mini-player bar (~126dp tall) that never overflows or overlaps the guide below
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .border(1.5.dp, ElectricCyan.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .onPreviewKeyEvent(handleRemoteOrKeyboardKey)
                    .clip(RoundedCornerShape(16.dp))
                    .testTag("nexus_player_dock")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .width(184.dp)
                                .height(104.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                .dpadFocusableRing(RoundedCornerShape(10.dp), ElectricCyan)
                                .clickable(onClick = onToggleFullscreen)
                        ) {
                            NexusVideoViewportView(
                                exoPlayer = exoPlayer,
                                resizeMode = resizeMode,
                                keepScreenOn = isPlaying,
                                renderSurfaceMode = globalRenderSurfaceMode,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (isObscuredByModal) 0f else 1f)
                            )

                            if (stream.isRadio) {
                                RadioPlayerVisualizerCanvas(
                                    stream = stream,
                                    radioSongTitle = radioSongTitle,
                                    isPlaying = isPlaying,
                                    isRecording = isRecordingLive,
                                    radioRecordingInfo = radioRecordingInfo,
                                    compact = true,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            if (isBuffering && !isNetworkBlocked && playerError == null && !isRecordingLive) {
                                CircularProgressIndicator(
                                    color = ElectricCyan,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        color = ElectricCyan.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.border(
                                            1.dp,
                                            ElectricCyan.copy(alpha = 0.6f),
                                            RoundedCornerShape(6.dp)
                                        )
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (stream.isLive) LiveCrimson else EmeraldSignal)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "NEXUSPLAYER",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = ElectricCyan
                                            )
                                        }
                                    }

                                    Text(
                                        text = stream.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (stream.isLive) {
                                        LiveBufferBadge(
                                            bufferedSecondsAhead = bufferedSecondsAhead,
                                            targetSeconds = liveBufferMode.targetSeconds,
                                            isDynamicLiveWindow = isDynamicLiveWindow,
                                            liveWindowDurationMs = liveWindowDurationMs,
                                            currentLiveOffsetMs = currentLiveOffsetMs,
                                            modifier = Modifier.testTag("player_live_buffer_badge")
                                        )
                                        if (!stream.isRadio) {
                                            com.example.player.timeshift.TimeshiftStatusBadge(
                                                status = timeshiftStatus,
                                                compact = true,
                                                onJumpToLive = {
                                                    com.example.player.timeshift.TimeshiftManager.jumpToLive(
                                                        owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                        player = exoPlayer
                                                    )
                                                },
                                                testTag = "player_timeshift_status_badge"
                                            )
                                        }
                                    }

                                    Surface(
                                        color = accentColor.copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "${stream.badgeText} • ${stream.resolution}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }

                                    IconButton(
                                        onClick = onOpenCastPicker,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("nexus_cast_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isCastActive) {
                                                Icons.Default.CastConnected
                                            } else {
                                                Icons.Default.Cast
                                            },
                                            contentDescription = stringResource(R.string.cast_button_content_desc),
                                            tint = if (isCastActive) ElectricCyan else TextPrimaryDark
                                        )
                                    }
                                }
                            }

                            val subLine = (liveRecoveryNotice ?: statusBanner)?.takeIf { it.isNotBlank() }
                                ?: if (stream.isRadio && !radioSongTitle.isNullOrBlank()) {
                                    "🎵 $radioSongTitle"
                                } else {
                                    stream.subtitle
                                }
                            if (subLine.isNotBlank()) {
                                Text(
                                    text = subLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (liveRecoveryNotice != null || statusBanner != null) {
                                        BroadcastAmber
                                    } else {
                                        TextSecondaryDark
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("player_status_note_text")
                                )
                            }

                            if (isNetworkBlocked) {
                                Text(
                                    text = networkErrorReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiveCrimson,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                playerError?.let { err ->
                                    Text(
                                        text = "${err.message} – ${stringResource(R.string.reload_stream)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BroadcastAmber,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .clickable(onClick = triggerReload)
                                            .testTag("player_reload_button")
                                    )
                                }
                            }

                            if (isVodSeekable) {
                                if (showResumeBanner) {
                                    VodResumeNoticeBanner(
                                        visible = showResumeBanner,
                                        resumePositionMs = stream.startPositionMs,
                                        compact = true,
                                        onRestartFromBeginning = restartVodFromBeginning,
                                        onDismiss = { showResumeBanner = false },
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    )
                                }
                                VodPlaybackSeekBar(
                                    currentPositionMs = vodCurrentPositionMs,
                                    durationMs = vodDurationMs,
                                    bufferedPositionMs = vodBufferedPositionMs,
                                    isTvMode = isTvMode,
                                    compact = true,
                                    onScrubStateChanged = { isScrubbingVodTimeline = it },
                                    onSeekTo = { targetMs -> seekVodTo(targetMs) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        color = CinemaCrimson,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .dpadFocusableRing(RoundedCornerShape(10.dp), Color.White)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(onClick = onToggleFullscreen)
                                            .testTag("nexus_fullscreen_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Fullscreen,
                                                contentDescription = stringResource(R.string.fullscreen_toggle),
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.fullscreen_enter),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = OutfitFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }

                                    if (stream.isLive) {
                                        IconButton(
                                            onClick = onZapPrevious,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                                .testTag("player_zap_prev_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipPrevious,
                                                contentDescription = stringResource(R.string.channel_zap_prev),
                                                tint = TextPrimaryDark
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            val player = exoPlayer ?: return@IconButton
                                            handleTimeshiftAwarePlayPause(player)
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("nexus_play_pause_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = ElectricCyan
                                        )
                                    }

                                    if (stream.isLive) {
                                        IconButton(
                                            onClick = onZapNext,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                                .testTag("player_zap_next_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = stringResource(R.string.channel_zap_next),
                                                tint = TextPrimaryDark
                                            )
                                        }
                                    } else if (isVodSeekable) {
                                        IconButton(
                                            onClick = { seekVodByDelta(-10_000L) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                                .testTag("vod_seek_back_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Replay10,
                                                contentDescription = stringResource(R.string.vod_seek_back_10),
                                                tint = TextPrimaryDark
                                            )
                                        }

                                        IconButton(
                                            onClick = { seekVodByDelta(10_000L) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                                .testTag("vod_seek_forward_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Forward10,
                                                contentDescription = stringResource(R.string.vod_seek_forward_10),
                                                tint = TextPrimaryDark
                                            )
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = triggerReload,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("nexus_reload_control_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = stringResource(R.string.reload_stream),
                                            tint = TextPrimaryDark
                                        )
                                    }

                                    Surface(
                                        color = BroadcastAmber.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .border(1.dp, BroadcastAmber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .dpadFocusableRing(RoundedCornerShape(8.dp), ElectricCyan)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onOpenInVlc(stream) }
                                            .testTag("nexus_to_vlc_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = stringResource(R.string.play_vlc),
                                                tint = BroadcastAmber,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = "VLC",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = BroadcastAmber
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = onClosePlayer,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .dpadFocusableRing(CircleShape, ElectricCyan)
                                            .testTag("close_nexus_player_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.close_player),
                                            tint = TextSecondaryDark
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return@BoxWithConstraints
        }

        // Standard Portrait Docked Card (Phones)
        Surface(
            color = ObsidianCard,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .border(1.5.dp, ElectricCyan.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                .onPreviewKeyEvent(handleRemoteOrKeyboardKey)
                .clip(RoundedCornerShape(18.dp))
                .testTag("nexus_player_dock")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = ElectricCyan.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.border(
                                1.dp,
                                ElectricCyan.copy(alpha = 0.6f),
                                RoundedCornerShape(6.dp)
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (stream.isLive) LiveCrimson else EmeraldSignal)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "NEXUSPLAYER",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricCyan
                                )
                            }
                        }

                        Text(
                            text = stream.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimaryDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (stream.isLive) {
                            Surface(
                                color = if (isRecordingLive) LiveCrimson else LiveCrimson.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .border(
                                        width = 1.dp,
                                        color = LiveCrimson,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .dpadFocusableRing(RoundedCornerShape(8.dp), ElectricCyan)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = handleRecButtonClick)
                                    .testTag("nexus_rec_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FiberManualRecord,
                                        contentDescription = stringResource(R.string.rec_content_desc),
                                        tint = if (isRecordingLive) Color.White else LiveCrimson,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRecordingLive) {
                                            "REC ${formatElapsedClock(recordingElapsedSeconds)}"
                                        } else {
                                            stringResource(R.string.rec_start)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isRecordingLive) Color.White else LiveCrimson,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Surface(
                            color = BroadcastAmber.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .border(1.dp, BroadcastAmber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .dpadFocusableRing(RoundedCornerShape(8.dp), ElectricCyan)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenInVlc(stream) }
                                .testTag("nexus_to_vlc_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.play_vlc),
                                    tint = BroadcastAmber,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (stream.isLive) "VLC" else stringResource(R.string.play_vlc),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = BroadcastAmber,
                                    maxLines = 1
                                )
                            }
                        }

                        IconButton(
                            onClick = onClosePlayer,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("close_nexus_player_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.close_player),
                                tint = TextSecondaryDark,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showDisplayOverlay = !showDisplayOverlay }
                ) {
                    NexusVideoViewportView(
                        exoPlayer = exoPlayer,
                        resizeMode = resizeMode,
                        keepScreenOn = isPlaying,
                        renderSurfaceMode = globalRenderSurfaceMode,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isObscuredByModal) 0f else 1f)
                    )

                    if (stream.isRadio) {
                        RadioPlayerVisualizerCanvas(
                            stream = stream,
                            radioSongTitle = radioSongTitle,
                            isPlaying = isPlaying,
                            isRecording = isRecordingLive,
                            radioRecordingInfo = radioRecordingInfo,
                            compact = true,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (isBuffering && !isNetworkBlocked && playerError == null && !isRecordingLive) {
                        CircularProgressIndicator(
                            color = ElectricCyan,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                    if (isNetworkBlocked) {
                        PlayerNetworkErrorOverlay(
                            reason = networkErrorReason,
                            onRetryNetwork = onRetryNetwork
                        )
                    } else {
                        playerError?.let { err ->
                            Surface(
                                color = ObsidianBg.copy(alpha = 0.92f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .padding(16.dp)
                                    .border(1.dp, BroadcastAmber.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = triggerReload)
                                    .testTag("player_reload_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.reload_stream),
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Column {
                                        Text(
                                            text = err.message,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = BroadcastAmber,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = stringResource(R.string.reload_stream),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isVodSeekable && showResumeBanner) {
                        VodResumeNoticeBanner(
                            visible = showResumeBanner,
                            resumePositionMs = stream.startPositionMs,
                            compact = true,
                            onRestartFromBeginning = restartVodFromBeginning,
                            onDismiss = { showResumeBanner = false },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 8.dp, top = 8.dp, end = 64.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        IconButton(
                            onClick = onOpenCastPicker,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCastActive) ElectricCyan.copy(alpha = 0.28f)
                                    else ObsidianBg.copy(alpha = 0.72f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isCastActive) ElectricCyan else ObsidianBorder.copy(alpha = 0.8f),
                                    shape = CircleShape
                                )
                                .dpadFocusableRing(CircleShape, ElectricCyan)
                                .testTag("nexus_cast_button")
                        ) {
                            Icon(
                                imageVector = if (isCastActive) {
                                    Icons.Default.CastConnected
                                } else {
                                    Icons.Default.Cast
                                },
                                contentDescription = stringResource(R.string.cast_button_content_desc),
                                tint = if (isCastActive) ElectricCyan else TextPrimaryDark
                            )
                        }

                        if (showDisplayOverlay) {
                            Surface(
                                color = ObsidianBg.copy(alpha = 0.86f),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .border(1.5.dp, LiveCrimson, RoundedCornerShape(24.dp))
                                    .dpadFocusableRing(RoundedCornerShape(24.dp), ElectricCyan)
                                    .clip(RoundedCornerShape(24.dp))
                                    .clickable {
                                        KoolTvPlaybackEngine.shutdown(context)
                                        onExitApp()
                                    }
                                    .testTag("display_exit_app_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PowerSettingsNew,
                                        contentDescription = stringResource(R.string.exit_app_description),
                                        tint = LiveCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.exit_app),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = LiveCrimson
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.90f))
                                )
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stream.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondaryDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val effectiveStatusNote = liveRecoveryNotice ?: statusBanner
                                effectiveStatusNote?.let { note ->
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BroadcastAmber,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("player_status_note_text")
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (stream.isLive) {
                                    LiveBufferBadge(
                                        bufferedSecondsAhead = bufferedSecondsAhead,
                                        targetSeconds = liveBufferMode.targetSeconds,
                                        isDynamicLiveWindow = isDynamicLiveWindow,
                                        liveWindowDurationMs = liveWindowDurationMs,
                                        currentLiveOffsetMs = currentLiveOffsetMs,
                                        modifier = Modifier.testTag("player_live_buffer_badge")
                                    )
                                    if (!stream.isRadio) {
                                        com.example.player.timeshift.TimeshiftStatusBadge(
                                            status = timeshiftStatus,
                                            compact = true,
                                            onJumpToLive = {
                                                com.example.player.timeshift.TimeshiftManager.jumpToLive(
                                                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                                                    player = exoPlayer
                                                )
                                            },
                                            testTag = "player_timeshift_status_badge"
                                        )
                                    }
                                }

                                Surface(
                                    color = accentColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "${stream.badgeText} • ${stream.resolution}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (isVodSeekable) {
                    VodPlaybackSeekBar(
                        currentPositionMs = vodCurrentPositionMs,
                        durationMs = vodDurationMs,
                        bufferedPositionMs = vodBufferedPositionMs,
                        isTvMode = isTvMode,
                        compact = true,
                        onScrubStateChanged = { isScrubbingVodTimeline = it },
                        onSeekTo = { targetMs -> seekVodTo(targetMs) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianElevated)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianElevated)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (stream.isLive) {
                            IconButton(
                                onClick = onZapPrevious,
                                modifier = Modifier.testTag("player_zap_prev_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = stringResource(R.string.channel_zap_prev),
                                    tint = TextPrimaryDark
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                val player = exoPlayer ?: return@IconButton
                                handleTimeshiftAwarePlayPause(player)
                            },
                            modifier = Modifier.testTag("nexus_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = ElectricCyan
                            )
                        }

                        if (stream.isLive) {
                            IconButton(
                                onClick = onZapNext,
                                modifier = Modifier.testTag("player_zap_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = stringResource(R.string.channel_zap_next),
                                    tint = TextPrimaryDark
                                )
                            }

                            if (hasPreviousChannel) {
                                IconButton(
                                    onClick = onSwitchToLastChannel,
                                    modifier = Modifier.testTag("player_last_channel_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = stringResource(R.string.recall_last_channel),
                                        tint = ElectricCyan
                                    )
                                }
                            }
                        } else if (isVodSeekable) {
                            IconButton(
                                onClick = { seekVodByDelta(-10_000L) },
                                modifier = Modifier.testTag("vod_seek_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Replay10,
                                    contentDescription = stringResource(R.string.vod_seek_back_10),
                                    tint = TextPrimaryDark
                                )
                            }

                            IconButton(
                                onClick = { seekVodByDelta(10_000L) },
                                modifier = Modifier.testTag("vod_seek_forward_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Forward10,
                                    contentDescription = stringResource(R.string.vod_seek_forward_10),
                                    tint = TextPrimaryDark
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = triggerReload,
                            modifier = Modifier.testTag("nexus_reload_control_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.reload_stream),
                                tint = TextPrimaryDark
                            )
                        }

                        IconButton(
                            onClick = {
                                val nextMute = !isMuted
                                isMuted = nextMute
                                exoPlayer?.volume = if (nextMute) 0f else 1f
                            }
                        ) {
                            Icon(
                                imageVector = if (isMuted) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = "Ton",
                                tint = if (isMuted) LiveCrimson else TextPrimaryDark
                            )
                        }

                        if (!stream.isLive && stream.subtitles.isNotEmpty()) {
                            val activeSub = stream.subtitles.getOrNull(selectedSubtitleIndex)
                            IconButton(
                                onClick = toggleSubtitleTrack,
                                modifier = Modifier.testTag("nexus_subtitles_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Subtitles,
                                    contentDescription = if (activeSub != null) {
                                        "Untertitel: ${activeSub.label}"
                                    } else {
                                        "Untertitel: Aus"
                                    },
                                    tint = if (activeSub != null) ElectricCyan else TextSecondaryDark
                                )
                            }
                        }

                        IconButton(onClick = cycleResizeMode) {
                            Icon(
                                imageVector = Icons.Default.AspectRatio,
                                contentDescription = "Format",
                                tint = TextSecondaryDark
                            )
                        }

                        IconButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier.testTag("nexus_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = stringResource(R.string.fullscreen_toggle),
                                tint = ElectricCyan
                            )
                        }
                    }
                }

                if (uniqueSources.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .padding(vertical = 6.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(uniqueSources, key = { it.url }) { src ->
                            val isActive = src.url == stream.activeSourceUrl
                            Surface(
                                color = if (isActive) CinemaCrimsonContainer else CharcoalSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .border(
                                        width = 1.dp,
                                        color = if (isActive) CinemaCrimsonBright else CharcoalBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .dpadFocusableRing(RoundedCornerShape(10.dp), CinemaCrimsonBright)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isActive) { onSwitchMirror(src) }
                                    .testTag("mirror_chip_${src.name}")
                            ) {
                                Text(
                                    text = src.displayLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) TextIvory else TextWarmGray,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBufferBadge(
    bufferedSecondsAhead: Int,
    targetSeconds: Int = com.example.player.LiveBufferMode.STABLE_30S.targetSeconds,
    isDynamicLiveWindow: Boolean = false,
    liveWindowDurationMs: Long = 0L,
    currentLiveOffsetMs: Long = -1L,
    modifier: Modifier = Modifier
) {
    val status = com.example.player.evaluateLiveBufferStatus(
        bufferedSecondsAhead = bufferedSecondsAhead,
        targetSeconds = targetSeconds,
        isDynamicLiveWindow = isDynamicLiveWindow,
        liveWindowDurationMs = liveWindowDurationMs,
        currentLiveOffsetMs = currentLiveOffsetMs
    )
    val bufferBadgeColor = when (status.health) {
        com.example.player.LiveBufferHealth.HEALTHY -> EmeraldOnline
        com.example.player.LiveBufferHealth.SERVER_LIMITED -> ElectricCyan
        com.example.player.LiveBufferHealth.BUILDING_OR_LOW -> ChampagneGold
        com.example.player.LiveBufferHealth.CRITICAL -> LivePulseRed
    }
    Surface(
        color = bufferBadgeColor.copy(alpha = 0.18f),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.border(
            0.8.dp,
            bufferBadgeColor.copy(alpha = 0.55f),
            RoundedCornerShape(6.dp)
        )
    ) {
        Text(
            text = status.displayText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = bufferBadgeColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

private class NexusViewportHolder(
    var mode: com.example.player.VideoRenderSurfaceMode,
    var playerView: PlayerView? = null,
    var cpuView: com.example.player.CpuVideoCanvasView? = null
)

@OptIn(UnstableApi::class)
private fun detachNexusViewport(container: FrameLayout, holder: NexusViewportHolder?) {
    if (holder != null) {
        holder.playerView?.player = null
        holder.cpuView?.detachAndRelease()
        holder.playerView = null
        holder.cpuView = null
    }
    container.removeAllViews()
    container.tag = null
}

@OptIn(UnstableApi::class)
private fun attachNexusViewport(
    container: FrameLayout,
    mode: com.example.player.VideoRenderSurfaceMode,
    exoPlayer: ExoPlayer?,
    resizeMode: Int,
    keepScreenOn: Boolean
) {
    val ctx = container.context
    if (mode == com.example.player.VideoRenderSurfaceMode.CPU_CANVAS) {
        val cpuView = com.example.player.CpuVideoCanvasView(ctx).apply {
            this.keepScreenOn = keepScreenOn
            setResizeMode(resizeMode)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.Gravity.CENTER
            )
        }
        container.addView(cpuView)
        cpuView.attachPlayer(exoPlayer)
        container.tag = NexusViewportHolder(mode = mode, cpuView = cpuView)
        return
    }

    if (mode == com.example.player.VideoRenderSurfaceMode.TEXTURE_VIEW) {
        com.example.player.VideoDecoderSupport.markTextureViewInitStarted(ctx)
    }
    val layoutRes = if (mode == com.example.player.VideoRenderSurfaceMode.SURFACE_VIEW) {
        R.layout.nexus_player_surface_view
    } else {
        R.layout.nexus_player_texture_view
    }
    val inflated = runCatching {
        LayoutInflater.from(ctx).inflate(layoutRes, null, false) as? PlayerView
    }.getOrNull()
    val playerView = (inflated ?: PlayerView(ctx)).apply {
        useController = false
        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
        subtitleView?.visibility = android.view.View.VISIBLE
        this.resizeMode = resizeMode
        this.keepScreenOn = keepScreenOn
        player = exoPlayer
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.Gravity.CENTER
        )
    }
    container.addView(playerView)
    container.tag = NexusViewportHolder(mode = mode, playerView = playerView)
}

@OptIn(UnstableApi::class)
@Composable
private fun NexusVideoViewportView(
    exoPlayer: ExoPlayer?,
    resizeMode: Int,
    keepScreenOn: Boolean,
    renderSurfaceMode: com.example.player.VideoRenderSurfaceMode,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                attachNexusViewport(
                    container = this,
                    mode = renderSurfaceMode,
                    exoPlayer = exoPlayer,
                    resizeMode = resizeMode,
                    keepScreenOn = keepScreenOn
                )
            }
        },
        update = { container ->
            val currentHolder = container.tag as? NexusViewportHolder
            if (currentHolder == null || currentHolder.mode != renderSurfaceMode) {
                detachNexusViewport(container, currentHolder)
                attachNexusViewport(
                    container = container,
                    mode = renderSurfaceMode,
                    exoPlayer = exoPlayer,
                    resizeMode = resizeMode,
                    keepScreenOn = keepScreenOn
                )
                return@AndroidView
            }
            val pv = currentHolder.playerView
            if (pv != null) {
                if (pv.player !== exoPlayer) {
                    pv.player = exoPlayer
                }
                pv.subtitleView?.visibility = android.view.View.VISIBLE
                if (pv.resizeMode != resizeMode) {
                    pv.resizeMode = resizeMode
                    pv.requestLayout()
                }
                pv.keepScreenOn = keepScreenOn
            }
            val cpu = currentHolder.cpuView
            if (cpu != null) {
                cpu.attachPlayer(exoPlayer)
                cpu.setResizeMode(resizeMode)
                cpu.keepScreenOn = keepScreenOn
            }
        },
        onRelease = { container ->
            detachNexusViewport(container, container.tag as? NexusViewportHolder)
        },
        modifier = modifier
    )
}

@Composable
private fun RadioPlayerVisualizerCanvas(
    stream: PlayableStream,
    radioSongTitle: String?,
    isPlaying: Boolean,
    isRecording: Boolean,
    radioRecordingInfo: String?,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val oledDriftProvider = rememberOledRadioDriftProvider(
        enabled = !compact,
        isPlaying = isPlaying
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        CharcoalElevated.copy(alpha = 0.96f),
                        CharcoalSurface,
                        CharcoalBg
                    )
                )
            )
            .testTag("radio_player_visualizer")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .padding(horizontal = if (compact) 10.dp else 24.dp, vertical = if (compact) 8.dp else 20.dp)
                .graphicsLayer {
                    val drift = oledDriftProvider()
                    translationX = drift.x
                    translationY = drift.y
                }
        ) {
            val circleSize = if (compact) 58.dp else 130.dp
            val innerSize = if (compact) 46.dp else 102.dp
            val iconSize = if (compact) 28.dp else 64.dp
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(circleSize)
                    .clip(CircleShape)
                    .background(CharcoalCard)
                    .border(
                        width = if (compact) 2.dp else 3.dp,
                        color = ChampagneGold,
                        shape = CircleShape
                    )
            ) {
                if (stream.logoUrl.isNotBlank()) {
                    AsyncImage(
                        model = stream.logoUrl,
                        contentDescription = stream.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(innerSize)
                            .clip(CircleShape)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(iconSize)
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (compact) 6.dp else 18.dp))

            Text(
                text = stream.title,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.headlineSmall,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Black,
                color = TextIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(if (compact) 2.dp else 4.dp))

            Text(
                text = "${stream.subtitle.ifBlank { "Internet Radio" }} • ${stream.resolution.ifBlank { "Live Radio" }}",
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
                color = ChampagneGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            if (!radioSongTitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(if (compact) 5.dp else 10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CharcoalElevated.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "🎵 $radioSongTitle",
                        fontSize = if (compact) 11.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(
                                horizontal = if (compact) 10.dp else 14.dp,
                                vertical = if (compact) 4.dp else 6.dp
                            )
                            .basicMarquee(iterations = Int.MAX_VALUE)
                    )
                }
            }

            if (isRecording && !radioRecordingInfo.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(if (compact) 5.dp else 12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LivePulseRed.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, LivePulseRed)
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = if (compact) 10.dp else 14.dp,
                            vertical = if (compact) 4.dp else 7.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(LivePulseRed)
                        )
                        Text(
                            text = "REC Original: $radioRecordingInfo",
                            fontSize = if (compact) 10.5.sp else 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Frei schwebendes, transparent freigestelltes Badgers-Emblem über dem Senderlogo
        RadioBadgersOverlay(
            isPlaying = isPlaying,
            compact = compact,
            modifier = Modifier.fillMaxSize()
        )
    }
}


