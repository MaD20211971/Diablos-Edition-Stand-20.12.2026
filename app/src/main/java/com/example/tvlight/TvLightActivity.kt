package com.example.tvlight

import android.Manifest
import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cast.UniversalCastManager
import com.example.domain.model.PlayableStream
import com.example.domain.model.StreamSource
import com.example.tvlight.data.recorder.TvStreamRecorder
import com.example.tvlight.data.repository.TvLightRepository
import com.example.tvlight.domain.model.TvChannelItem
import com.example.tvlight.domain.model.TvRubrik
import com.example.tvlight.domain.model.TvSection
import com.example.ui.components.UniversalCastSheet
import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.tvlight.service.TvMediaPlaybackService
import com.example.tvlight.service.TvPlayerManager
import com.example.tvlight.ui.components.AmbientBiasLightCanvas
import com.example.tvlight.ui.components.TvExoPlayerView
import com.example.tvlight.ui.components.VirtualRemotePadDock
import com.example.tvlight.ui.screens.AmbientLightSectionContent
import com.example.tvlight.ui.screens.EpgFullFeaturedScreen
import com.example.tvlight.ui.screens.ExoPlayerLiveScreen
import com.example.tvlight.ui.screens.HomeDashboardContent
import com.example.tvlight.ui.screens.RecordingsDialog
import com.example.tvlight.ui.screens.RecordingsSectionContent
import com.example.tvlight.ui.screens.RemoteAndSettingsSectionContent
import com.example.tvlight.ui.screens.RubrikChannelsScreen
import com.example.tvlight.ui.screens.Tv2OhaSectionContent
import com.example.tvlight.ui.screens.Tv3LiveSectionContent
import com.example.tvlight.ui.theme.TvLightTheme
import com.example.tvlight.ui.theme.TvBrightSky
import com.example.tvlight.ui.theme.TvCoralAlert
import com.example.tvlight.ui.theme.TvElectricCyan
import com.example.tvlight.ui.theme.TvEmeraldLive
import com.example.tvlight.ui.theme.TvGoldenFocus
import com.example.tvlight.ui.theme.TvOnPrimaryDark
import com.example.tvlight.ui.viewmodel.RemoteCommand
import com.example.tvlight.ui.viewmodel.TvLightUiState
import com.example.tvlight.ui.viewmodel.TvLightViewModel
import kotlinx.coroutines.delay

class TvLightActivity : ComponentActivity() {

    private var isExitingToMain: Boolean = false
    private var playerSessionToken: Int = 0
    private val repository by lazy { TvLightRepository(applicationContext) }
    private val streamRecorder by lazy { TvStreamRecorder(applicationContext) }
    private val viewModel: TvLightViewModel by viewModels {
        TvLightViewModel.Factory(repository, streamRecorder)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isExitingToMain = false
        playerSessionToken = TvPlayerManager.beginSession()
        enableEdgeToEdge()
        // Prevent Standby immediately on startup & start foreground media service
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TvPlayerManager.ensureForegroundServiceStarted(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val isTvDevice = detectTelevisionDevice(this)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            com.example.ui.scale.ProvideResponsiveUiScale(isTvDevice = isTvDevice) {
                TvLightTheme(
                    highContrast = uiState.settings.highContrastMode,
                    largeText = uiState.settings.largeTextMode
                ) {
                    AndroidTvLightApp(
                        uiState = uiState,
                        isTelevisionDevice = isTvDevice,
                        viewModel = viewModel,
                        onReturnToMain = { returnToKoolTvMain() }
                    )
                }
            }
        }
    }

    internal fun returnToKoolTvMain() {
        if (isExitingToMain) return
        isExitingToMain = true
        viewModel.stopForAppExit()
        TvPlayerManager.stopPlaybackForExit(applicationContext)
        if (isTaskRoot) {
            runCatching {
                startActivity(
                    Intent(this, com.example.MainActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    }
                )
            }
        }
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (!isExitingToMain && !isFinishing) {
            TvPlayerManager.resetForActiveSession()
            TvPlayerManager.ensureForegroundServiceStarted(applicationContext)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing && !isExitingToMain && !TvPlayerManager.isShuttingDown) {
            val state = viewModel.uiState.value
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val isDisplayOff = pm?.isInteractive == false
            val keepPlayingInBackground = isDisplayOff ||
                state.settings.backgroundPlaybackEnabled ||
                state.settings.preventStandbyEnabled ||
                state.playerState.isRecordingMp4
            val isTimeshiftActive = com.example.player.timeshift.TimeshiftManager.isActiveForOwner(
                com.example.player.timeshift.TimeshiftOwner.TV_LIGHT
            )
            if (keepPlayingInBackground || isTimeshiftActive) {
                TvPlayerManager.ensureForegroundServiceStarted(applicationContext)
                if (keepPlayingInBackground) {
                    TvPlayerManager.onScreenTurnedOff(applicationContext)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            viewModel.stopForAppExit()
            TvPlayerManager.shutdownAndRelease(applicationContext, playerSessionToken)
        }
    }

    private fun detectTelevisionDevice(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvMode || hasLeanback
    }
}

@Composable
fun AndroidTvLightApp(
    uiState: TvLightUiState,
    isTelevisionDevice: Boolean,
    viewModel: TvLightViewModel,
    onReturnToMain: () -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isPhoneLandscape = !isTelevisionDevice &&
        configuration.smallestScreenWidthDp < 600 &&
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val landscapeFullscreenController = com.example.ui.components.rememberPhoneLandscapeFullscreenController()

    // Clean return to KoolTV MeGa6 main screen (EXIT Button & Back on Home)
    val onExitApp: () -> Unit = {
        onReturnToMain()
    }



    // Storage permission check (Android 10+ uses MediaStore.Downloads directly without runtime permission;
    // Android 7-9 requires WRITE_EXTERNAL_STORAGE)
    var hasStoragePermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var startRecordingAfterPermission by remember { mutableStateOf(false) }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasStoragePermission = granted || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (hasStoragePermission && startRecordingAfterPermission) {
            startRecordingAfterPermission = false
            viewModel.toggleMp4Recording()
        }
    }

    val onTriggerMp4Recording: () -> Unit = {
        if (hasStoragePermission || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            viewModel.toggleMp4Recording()
        } else {
            startRecordingAfterPermission = true
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val onRequestStoragePermissionExplicitly: () -> Unit = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            hasStoragePermission = true
        }
    }

    // STANDBY PREVENTION: Keep Screen On + CPU WakeLock whenever preventStandbyEnabled or MP4 recording is active
    DisposableEffect(uiState.settings.preventStandbyEnabled, uiState.playerState.isRecordingMp4) {
        val activity = context as? Activity
        val keepAwake = uiState.settings.preventStandbyEnabled || uiState.playerState.isRecordingMp4
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val cpuWakeLock = if (keepAwake && pm != null) {
            pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "AndroidTvLight::AppStandbyGuard"
            ).apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
        } else {
            null
        }

        if (keepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        onDispose {
            runCatching {
                if (cpuWakeLock?.isHeld == true) {
                    cpuWakeLock.release()
                }
            }
        }
    }

    // 2. AUTOMATIC FULLSCREEN WHEN ROTATING PHONE TO LANDSCAPE WITHOUT STOPPING PLAYBACK
    // Stays in fullscreen when rotating back to portrait until exited manually.
    com.example.ui.components.PhoneLandscapeAutoFullscreenEffect(
        isTvDevice = isTelevisionDevice,
        activeVideoStreamId = uiState.activeChannel?.id,
        isFullscreen = uiState.playerState.isFullscreenPlayer,
        controller = landscapeFullscreenController,
        onEnterFullscreen = { viewModel.setFullscreenPlayer(true) }
    )

    val isTrueFullscreenMode = uiState.playerState.isFullscreenPlayer ||
        uiState.isFullscreenAmbient

    // 4. TRUE IMMERSIVE FULLSCREEN: Hide WiFi icon, Clock, Battery, Status Bar & Navigation Bar completely!
    LaunchedEffect(isTrueFullscreenMode) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (isTrueFullscreenMode) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val onToggleManualFullscreen: () -> Unit = {
        val activity = context as? Activity
        val nextFullscreen = !uiState.playerState.isFullscreenPlayer
        if (!nextFullscreen) {
            landscapeFullscreenController.onManualExitFullscreen(
                streamId = uiState.activeChannel?.id,
                isLandscape = isPhoneLandscape
            )
        } else {
            landscapeFullscreenController.clearSuppression()
        }
        viewModel.setFullscreenPlayer(nextFullscreen)
        if (!isTelevisionDevice && activity != null) {
            if (nextFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    val castUiState by UniversalCastManager.uiState.collectAsStateWithLifecycle()
    val activePlayableStream = remember(
        uiState.activeChannel,
        uiState.playerState.currentStreamUrl,
        uiState.playerState.activeRecording,
        uiState.playerState.videoResolutionLabel,
        uiState.activeStreamUrls
    ) {
        buildTvLightPlayableStream(uiState)
    }

    // Automatically push channel or recording changes to the active Universal Cast receiver
    LaunchedEffect(
        activePlayableStream?.id,
        activePlayableStream?.streamUrl,
        castUiState.isCastActive,
        castUiState.activeDevice?.id
    ) {
        if (castUiState.isCastActive && activePlayableStream != null) {
            UniversalCastManager.updateActiveStreamIfCasting(context, activePlayableStream)
        }
    }

    BackHandler(enabled = true) {
        when {
            uiState.isFullscreenAmbient -> viewModel.setFullscreenAmbient(false)
            uiState.playerState.isFullscreenPlayer -> {
                landscapeFullscreenController.onManualExitFullscreen(
                    streamId = uiState.activeChannel?.id,
                    isLandscape = isPhoneLandscape
                )
                viewModel.setFullscreenPlayer(false)
                val activity = context as? Activity
                if (!isTelevisionDevice) {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            uiState.currentSection != TvSection.HOME -> viewModel.selectSection(TvSection.HOME, "Zurück-Taste")
            else -> onExitApp()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isTrueFullscreenMode) Color.Black else MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    val mappedCommand = when (event.key) {
                        Key.DirectionUp -> RemoteCommand.UP
                        Key.DirectionDown -> RemoteCommand.DOWN
                        Key.DirectionLeft -> RemoteCommand.LEFT
                        Key.DirectionRight -> RemoteCommand.RIGHT
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> RemoteCommand.OK
                        Key.ChannelUp, Key.PageUp -> RemoteCommand.CHANNEL_UP
                        Key.ChannelDown, Key.PageDown -> RemoteCommand.CHANNEL_DOWN
                        Key.Escape -> RemoteCommand.BACK
                        else -> null
                    }
                    if (mappedCommand != null) {
                        viewModel.handleRemoteCommand(
                            command = mappedCommand,
                            sourceLabel = "TV-Fernbedienung (D-Pad)"
                        )
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
    ) {
        val isWideTvOrTablet = maxWidth >= 680.dp || isTelevisionDevice
        val tvLightShellStateHolder = rememberSaveableStateHolder()
        val tvLightSectionStateHolder = rememberSaveableStateHolder()

        when {
            uiState.isFullscreenAmbient -> {
                FullscreenAmbientBiasScreen(
                    uiState = uiState,
                    onExitFullscreen = { viewModel.setFullscreenAmbient(false) }
                )
            }

            // Fullscreen TV Player (triggered via #1 Fullscreen button OR automatically when rotating phone!)
            uiState.playerState.isFullscreenPlayer -> {
                val activeChannel = uiState.activeChannel ?: uiState.channels.firstOrNull()
                if (activeChannel != null) {
                    TvExoPlayerView(
                        channel = activeChannel,
                        playerState = uiState.playerState.copy(isFullscreenPlayer = true),
                        allChannelsInRubrik = uiState.filteredChannels.ifEmpty { uiState.channels },
                        streamServerCount = uiState.activeStreamUrls.size,
                        onSelectChannel = { ch ->
                            viewModel.playChannelInExoPlayer(
                                channel = ch,
                                openPlayerSection = false,
                                enterFullscreen = true,
                                sourceLabel = "Vollbild-Zapping"
                            )
                        },
                        onPreviousChannel = { viewModel.stepChannel(-1, "Vollbild CH-") },
                        onNextChannel = { viewModel.stepChannel(1, "Vollbild CH+") },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onToggleMute = viewModel::toggleMute,
                        onVolumeChange = viewModel::setVolume,
                        onCycleResizeMode = viewModel::cycleResizeMode,
                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                        onToggleSubtitles = viewModel::toggleSubtitles,
                        onToggleFullscreen = onToggleManualFullscreen,
                        onToggleRecording = onTriggerMp4Recording,
                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                        onToggleFavorite = { viewModel.toggleFavoriteChannel(activeChannel.id) },
                        onShowTrackSelector = viewModel::setShowTrackDialog,
                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                        onStreamError = viewModel::onPlayerError,
                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                        onOpenEpg = {
                            viewModel.setFullscreenPlayer(false)
                            viewModel.selectSection(TvSection.EPG, "ExoPlayer EPG")
                        },
                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                        onExitApp = onExitApp,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            else -> {
                tvLightShellStateHolder.SaveableStateProvider("tvlight_main_shell") {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TvCompactTopBar(
                            uiState = uiState,
                            isCastActive = castUiState.isCastActive,
                            activeCastDeviceName = castUiState.activeDevice?.name,
                            onOpenCastPicker = { UniversalCastManager.openCastSheet(context) },
                            onToggleRecording = onTriggerMp4Recording,
                            onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                            onToggleRemoteDock = viewModel::toggleVirtualRemoteOverlay,
                            onExitApp = onExitApp
                        )
                    },
                    bottomBar = {
                        if (!isWideTvOrTablet) {
                            TvTouchBottomNavigationBar(
                                currentSection = uiState.currentSection,
                                tv2ChannelCount = uiState.tv2Channels.size,
                                onSelectSection = { section ->
                                    viewModel.selectSection(section, "Touch-Navigation")
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (isWideTvOrTablet) {
                            TvSideNavigationRail(
                                currentSection = uiState.currentSection,
                                tv2ChannelCount = uiState.tv2Channels.size,
                                onSelectSection = { section ->
                                    viewModel.selectSection(section, "TV-Seitenleiste")
                                }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 16.dp)
                        ) {
                            tvLightSectionStateHolder.SaveableStateProvider("tvlight_section_${uiState.currentSection.name}") {
                            when (uiState.currentSection) {
                                TvSection.HOME -> {
                                    HomeDashboardContent(
                                        uiState = uiState,
                                        onSelectChannelForPlayer = { ch, fullscreen ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = fullscreen,
                                                enterFullscreen = fullscreen,
                                                sourceLabel = "Direktwahl"
                                            )
                                            if (fullscreen) {
                                                onToggleManualFullscreen()
                                            }
                                        },
                                        onSelectRubrikSection = { rubrik ->
                                            viewModel.selectRubrik(rubrik, openSection = false)
                                        },
                                        onToggleFavorite = viewModel::toggleFavoriteChannel,
                                        onOpenAmbientFullscreen = { viewModel.setFullscreenAmbient(true) },
                                        onNavigateSection = { sec -> viewModel.selectSection(sec) },
                                        onToggleHighContrast = viewModel::toggleHighContrastMode,
                                        onToggleLargeText = viewModel::toggleLargeTextMode,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onStepChannel = { delta -> viewModel.stepChannel(delta, "Startseite Zapping") },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.DEUTSCHES_TV -> {
                                    RubrikChannelsScreen(
                                        rubrik = TvRubrik.DEUTSCHES_TV,
                                        uiState = uiState,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onToggleFavoritesOnly = viewModel::toggleFavoritesFilter,
                                        onSwitchRubrik = { rubrik ->
                                            viewModel.selectRubrik(rubrik, openSection = true)
                                        },
                                        onPlayChannel = { ch, fullscreen ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = true,
                                                enterFullscreen = fullscreen,
                                                sourceLabel = "1: Deutsches TV"
                                            )
                                        },
                                        onToggleFavorite = viewModel::toggleFavoriteChannel
                                    )
                                }
                                TvSection.OESTERREICH_TV -> {
                                    RubrikChannelsScreen(
                                        rubrik = TvRubrik.OESTERREICH_TV,
                                        uiState = uiState,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onToggleFavoritesOnly = viewModel::toggleFavoritesFilter,
                                        onSwitchRubrik = { rubrik ->
                                            viewModel.selectRubrik(rubrik, openSection = true)
                                        },
                                        onPlayChannel = { ch, fullscreen ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = true,
                                                enterFullscreen = fullscreen,
                                                sourceLabel = "2: Österreich TV"
                                            )
                                        },
                                        onToggleFavorite = viewModel::toggleFavoriteChannel
                                    )
                                }
                                TvSection.TV2 -> {
                                    Tv2OhaSectionContent(
                                        uiState = uiState,
                                        onSelectChannelForPlayer = { ch, fullscreen ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = false,
                                                enterFullscreen = fullscreen,
                                                sourceLabel = "DE TV2"
                                            )
                                            if (fullscreen) {
                                                onToggleManualFullscreen()
                                            }
                                        },
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onToggleFavoritesOnly = viewModel::toggleFavoritesFilter,
                                        onRefreshTv2Feed = viewModel::refreshTv2Channels,
                                        onToggleFavorite = viewModel::toggleFavoriteChannel,
                                        onStepChannel = { delta ->
                                            viewModel.stepChannel(delta, "DE TV2 Zapping")
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.TV3 -> {
                                    Tv3LiveSectionContent(
                                        uiState = uiState,
                                        onSelectChannelForPlayer = { ch, fullscreen ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = false,
                                                enterFullscreen = fullscreen,
                                                sourceLabel = "TV3"
                                            )
                                            if (fullscreen) {
                                                onToggleManualFullscreen()
                                            }
                                        },
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onToggleFavoritesOnly = viewModel::toggleFavoritesFilter,
                                        onRefreshTv3Feed = viewModel::refreshTv3Channels,
                                        onToggleFavorite = viewModel::toggleFavoriteChannel,
                                        onStepChannel = { delta ->
                                            viewModel.stepChannel(delta, "TV3 Zapping")
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.EPG -> {
                                    EpgFullFeaturedScreen(
                                        uiState = uiState,
                                        onClickProgramToPlayChannel = { program, fullscreen ->
                                            viewModel.playChannelFromEpgProgram(
                                                program = program,
                                                openPlayerSection = false,
                                                enterFullscreen = fullscreen
                                            )
                                            if (fullscreen) {
                                                onToggleManualFullscreen()
                                            }
                                        },
                                        onShowProgramDetails = viewModel::setSelectedEpgDetailProgram,
                                        onSelectTimeFilter = viewModel::selectEpgTimeFilter,
                                        onSelectCategoryFilter = viewModel::selectEpgCategoryFilter,
                                        onSelectRubrik = { rubrik ->
                                            viewModel.selectRubrik(rubrik, openSection = false)
                                        },
                                        onToggleFavoritesOnly = viewModel::toggleFavoritesFilter,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onToggleEpgAutoUpdate = viewModel::toggleEpgAutoUpdate,
                                        onCycleEpgInterval = viewModel::cycleEpgAutoUpdateInterval,
                                        onManualRefreshEpg = { viewModel.refreshEpgNow(manualTrigger = true) },
                                        onToggleFavoriteChannel = viewModel::toggleFavoriteChannel,
                                        onSelectChannelInPlayer = { ch ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = false,
                                                sourceLabel = "EPG Zapping"
                                            )
                                        },
                                        onStepChannel = { delta ->
                                            viewModel.stepChannel(delta, "EPG Zapping")
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.PLAYER -> {
                                    ExoPlayerLiveScreen(
                                        uiState = uiState,
                                        onSelectChannel = { ch ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = true,
                                                sourceLabel = "ExoPlayer Zapping"
                                            )
                                        },
                                        onStepChannel = { delta ->
                                            viewModel.stepChannel(delta, "ExoPlayer Zapping")
                                        },
                                        onSelectRubrik = { rubrik ->
                                            viewModel.selectRubrik(rubrik, openSection = false)
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onToggleFavorite = viewModel::toggleFavoriteChannel,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.RECORDINGS -> {
                                    RecordingsSectionContent(
                                        uiState = uiState,
                                        onPlayRecording = { rec, fullscreen ->
                                            viewModel.playRecordingInExoPlayer(rec, enterFullscreen = fullscreen)
                                            if (fullscreen) {
                                                onToggleManualFullscreen()
                                            }
                                        },
                                        onDeleteRecording = viewModel::deleteRecording,
                                        onOpenRecordingsDialog = { viewModel.setShowRecordingsDialog(true) },
                                        onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                                        onRefreshRecordings = viewModel::refreshRecordings,
                                        onSelectChannel = { ch ->
                                            viewModel.playChannelInExoPlayer(
                                                channel = ch,
                                                openPlayerSection = false,
                                                sourceLabel = "Aufnahmen Zapping"
                                            )
                                        },
                                        onStepChannel = { delta ->
                                            viewModel.stepChannel(delta, "Aufnahmen Zapping")
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onToggleMute = viewModel::toggleMute,
                                        onVolumeChange = viewModel::setVolume,
                                        onCycleResizeMode = viewModel::cycleResizeMode,
                                        onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                                        onToggleSubtitles = viewModel::toggleSubtitles,
                                        onToggleFullscreen = onToggleManualFullscreen,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onDismissRecordingBanner = viewModel::dismissRecordingBanner,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onSwitchStreamServer = viewModel::switchToFallbackStream,
                                        onToggleFavorite = viewModel::toggleFavoriteChannel,
                                        onShowTrackSelector = viewModel::setShowTrackDialog,
                                        onToggleZapperOverlay = viewModel::toggleChannelZapperOverlay,
                                        onPlayerStatusChanged = viewModel::updatePlayerStatus,
                                        onStreamError = viewModel::onPlayerError,
                                        onExitApp = onExitApp
                                    )
                                }
                                TvSection.AMBIENT -> {
                                    AmbientLightSectionContent(
                                        uiState = uiState,
                                        onSelectScene = { scene ->
                                            viewModel.selectAmbientScene(scene.id, "Ambient Auswahl")
                                        },
                                        onBrightnessChange = viewModel::setAmbientBrightness,
                                        onWarmFilterChange = viewModel::setWarmEyeCareFilter,
                                        onTogglePulse = viewModel::toggleAmbientPulse,
                                        onCycleSleepTimer = viewModel::cycleSleepTimer,
                                        onStartFullscreen = { viewModel.setFullscreenAmbient(true) }
                                    )
                                }
                                TvSection.REMOTE -> {
                                    RemoteAndSettingsSectionContent(
                                        uiState = uiState,
                                        isTelevisionDevice = isTelevisionDevice,
                                        hasStoragePermission = hasStoragePermission,
                                        onRequestStoragePermission = onRequestStoragePermissionExplicitly,
                                        onToggleRecording = onTriggerMp4Recording,
                                        onTogglePreventStandby = viewModel::togglePreventStandby,
                                        onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback,
                                        onToggleHighContrast = viewModel::toggleHighContrastMode,
                                        onToggleLargeText = viewModel::toggleLargeTextMode,
                                        onToggleVirtualRemote = viewModel::toggleVirtualRemoteOverlay,
                                        onCommand = { cmd ->
                                            viewModel.handleRemoteCommand(cmd, "TV-Teststeuerung")
                                        }
                                    )
                                }
                            }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.settings.showVirtualRemoteOverlay,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(bottom = 14.dp, end = 4.dp)
                            ) {
                                VirtualRemotePadDock(
                                    onCommand = { cmd ->
                                        viewModel.handleRemoteCommand(cmd, "Virtuelles Steuerkreuz")
                                    },
                                    onCloseDock = viewModel::toggleVirtualRemoteOverlay
                                )
                            }
                        }
                    }
                }
                }
            }
        }

        // AUFNAHMEN DIALOG (Opens when selecting "Aufnahmen" in the bottom menu or player bar)
        if (uiState.playerState.showRecordingsDialog) {
            RecordingsDialog(
                recordings = uiState.recordings,
                activeRecording = uiState.playerState.activeRecording,
                isRecordingActive = uiState.playerState.isRecordingMp4,
                recordingTargetPath = uiState.playerState.recordingTargetPath,
                recordingElapsedSeconds = uiState.playerState.recordingElapsedSeconds,
                onPlayRecording = { recording, fullscreen ->
                    viewModel.playRecordingInExoPlayer(recording, enterFullscreen = fullscreen)
                    if (fullscreen) {
                        onToggleManualFullscreen()
                    }
                },
                onDeleteRecording = viewModel::deleteRecording,
                onToggleRecording = onTriggerMp4Recording,
                onReturnToLiveTv = viewModel::stopRecordingPlaybackAndReturnToLive,
                onRefresh = viewModel::refreshRecordings,
                onDismiss = { viewModel.setShowRecordingsDialog(false) }
            )
        }

        // UNIVERSAL CAST SHEET (All 7 Cast Technologies: Google Cast, DLNA/UPnP, Roku, AirPlay, Kodi, Web Cast, Miracast)
        if (castUiState.isSheetOpen && activePlayableStream != null) {
            UniversalCastSheet(
                castState = castUiState,
                activeStream = activePlayableStream,
                onRefreshScan = { UniversalCastManager.startScan(context) },
                onSelectDevice = { device ->
                    UniversalCastManager.castToDevice(context, device, activePlayableStream)
                },
                onStartWebCast = {
                    UniversalCastManager.startWebCast(context, activePlayableStream)
                },
                onLaunchMiracast = {
                    UniversalCastManager.launchMiracast(context)
                },
                onConnectManual = { protocol, host, port ->
                    UniversalCastManager.connectManualDevice(
                        context = context,
                        protocol = protocol,
                        hostInput = host,
                        portInput = port,
                        stream = activePlayableStream
                    )
                },
                onToggleRemotePlayPause = { UniversalCastManager.toggleRemotePlayPause() },
                onSeekRemoteBy = { deltaSec -> UniversalCastManager.seekRemoteBy(deltaSec) },
                onSetRemoteVolume = { vol -> UniversalCastManager.setRemoteVolume(vol) },
                onDisconnect = { UniversalCastManager.disconnect(context) },
                onDismiss = { UniversalCastManager.closeCastSheet() }
            )
        }
    }
}

private fun buildTvLightPlayableStream(uiState: TvLightUiState): PlayableStream? {
    val activeRecording = uiState.playerState.activeRecording
    if (activeRecording != null && activeRecording.playbackUri.isNotBlank()) {
        return PlayableStream(
            id = "tvlight_rec_${activeRecording.id}",
            title = "Aufnahme: ${activeRecording.channelTitle}",
            subtitle = "${activeRecording.formattedDate} • ${activeRecording.formattedSize}",
            streamUrl = activeRecording.playbackUri,
            headers = emptyMap(),
            badgeText = "AUFNAHME MP4",
            resolution = "MP4",
            isLive = false,
            accentColorHex = 0xFFF59E0B,
            mimeType = "video/mp4"
        )
    }

    val channel: TvChannelItem = uiState.activeChannel
        ?: uiState.channels.firstOrNull()
        ?: uiState.tv2Channels.firstOrNull()
        ?: uiState.tv3Channels.firstOrNull()
        ?: return null

    val resolvedUrl = uiState.playerState.currentStreamUrl.ifBlank { channel.primaryStreamUrl }
    if (resolvedUrl.isBlank()) return null

    val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        "Referer" to "https://www.2ix2.com/",
        "Origin" to "https://www.2ix2.com"
    )
    val allUrls = uiState.activeStreamUrls.ifEmpty {
        listOf(channel.primaryStreamUrl) + channel.fallbackStreamUrls
    }.filter { it.isNotBlank() }.distinct()

    val sources = allUrls.mapIndexed { idx, url ->
        StreamSource(
            url = url,
            name = if (idx == 0) "${channel.name} Hauptstream" else "${channel.name} Server ${idx + 1}",
            headers = headers
        )
    }

    return PlayableStream(
        id = "tvlight_${channel.id}",
        title = "${channel.number}. ${channel.name}",
        subtitle = "${channel.currentShow} • ${channel.rubrik.flagBadge}",
        streamUrl = resolvedUrl,
        headers = headers,
        badgeText = channel.qualityBadge,
        resolution = uiState.playerState.videoResolutionLabel,
        isLive = true,
        accentColorHex = channel.accentHex,
        sources = sources,
        activeSourceUrl = resolvedUrl,
        logoUrl = channel.logoUrl
    )
}

/**
 * Clean, uncluttered Top Bar (Easy Handling) with 1-Click Universal Cast, 1-Click MP4 Recording (Download/MaDIPTV),
 * 1-Click Premium Background Playback status, Remote Dock button, and prominent EXIT Button.
 */
@Composable
private fun TvCompactTopBar(
    uiState: TvLightUiState,
    isCastActive: Boolean,
    activeCastDeviceName: String?,
    onOpenCastPicker: () -> Unit,
    onToggleRecording: () -> Unit,
    onToggleBackgroundPlayback: () -> Unit,
    onToggleRemoteDock: () -> Unit,
    onExitApp: () -> Unit
) {
    val isRec = uiState.playerState.isRecordingMp4
    val recMins = uiState.playerState.recordingElapsedSeconds / 60
    val recSecs = uiState.playerState.recordingElapsedSeconds % 60
    val recTimer = "%02d:%02d".format(recMins, recSecs)

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = Color(0xFF161616),
                    border = BorderStroke(1.5.dp, TvGoldenFocus),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.diablos_emblem_transparent),
                            contentDescription = "Diablos Edition",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = "Diablos Edition • TV Light",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = Color.White,
                    modifier = Modifier.testTag("app_header_title")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1-Click Universal TV Cast Pill (All 7 Cast Technologies)
                Surface(
                    onClick = onOpenCastPicker,
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCastActive) Color(0xFF13382E) else Color(0xFF161616),
                    border = BorderStroke(
                        1.5.dp,
                        if (isCastActive) TvEmeraldLive else TvElectricCyan
                    ),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("header_cast_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isCastActive) Icons.Default.CastConnected else Icons.Default.Cast,
                            contentDescription = "Universal TV Cast öffnen",
                            tint = if (isCastActive) TvEmeraldLive else TvElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isCastActive) {
                                "CAST: ${(activeCastDeviceName ?: "AKTIV").take(12)}"
                            } else {
                                "CAST"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }

                // 1-Click MP4 Recording Pill (Saves into Download/MaDIPTV)
                Surface(
                    onClick = onToggleRecording,
                    shape = RoundedCornerShape(12.dp),
                    color = if (isRec) TvCoralAlert else Color(0xFF222222),
                    border = BorderStroke(
                        1.5.dp,
                        if (isRec) Color.White else TvCoralAlert
                    ),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("header_record_mp4_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isRec) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                            contentDescription = "MP4 Aufnahme starten oder stoppen",
                            tint = if (isRec) Color.White else TvCoralAlert,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isRec) "REC $recTimer" else "REC MP4",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White
                        )
                    }
                }

                // Premium Feature 1: Background Playback Pill
                Surface(
                    onClick = onToggleBackgroundPlayback,
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.settings.backgroundPlaybackEnabled) Color(0xFF13382E) else Color(0xFF161616),
                    border = BorderStroke(
                        1.5.dp,
                        if (uiState.settings.backgroundPlaybackEnabled) TvEmeraldLive else TvBrightSky.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("header_bg_play_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Hintergrundwiedergabe umschalten",
                            tint = if (uiState.settings.backgroundPlaybackEnabled) TvEmeraldLive else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.settings.backgroundPlaybackEnabled) "Hintergrund AN" else "Hintergrund AUS",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }

                IconButton(
                    onClick = onToggleRemoteDock,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("header_remote_dock_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SettingsRemote,
                        contentDescription = "Virtuelle Fernbedienung ein-/ausblenden",
                        tint = if (uiState.settings.showVirtualRemoteOverlay) TvGoldenFocus else TvBrightSky
                    )
                }

                // 1 : EXIT BUTTON (Programm komplett beenden)
                Surface(
                    onClick = onExitApp,
                    shape = RoundedCornerShape(12.dp),
                    color = TvCoralAlert,
                    border = BorderStroke(1.5.dp, Color.White),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("header_exit_app_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = "Zurück zur Hauptansicht (EXIT)",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "EXIT",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSideNavigationRail(
    currentSection: TvSection,
    tv2ChannelCount: Int,
    onSelectSection: (TvSection) -> Unit
) {
    val uiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
    NavigationRail(
        containerColor = Color(0xFF0E0E0E),
        contentColor = Color.White,
        modifier = Modifier
            .width((uiSpec.railWidthDp + 8f).dp)
            .fillMaxHeight()
            .padding(end = 4.dp)
            .testTag("tv_side_navigation_rail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            TvSection.entries.forEach { section ->
            val selected = currentSection == section
            val labelText = if (section == TvSection.TV2) {
                "DE TV2 ($tv2ChannelCount)"
            } else {
                section.title
            }
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectSection(section) },
                icon = {
                    Icon(
                        imageVector = iconForSection(section),
                        contentDescription = labelText,
                        modifier = Modifier.size(uiSpec.railIconSizeDp.dp)
                    )
                },
                label = {
                    Text(
                        text = labelText,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        fontSize = uiSpec.railLabelSp.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = TvOnPrimaryDark,
                    selectedTextColor = TvGoldenFocus,
                    indicatorColor = TvElectricCyan,
                    unselectedIconColor = TvBrightSky,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier
                    .padding(vertical = uiSpec.railItemVerticalPaddingDp.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("nav_rail_${section.id}")
            )
        }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TvTouchBottomNavigationBar(
    currentSection: TvSection,
    tv2ChannelCount: Int,
    onSelectSection: (TvSection) -> Unit
) {
    Surface(
        color = Color(0xFF0E0E0E),
        contentColor = Color.White,
        border = BorderStroke(1.dp, TvBrightSky.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("tv_bottom_navigation_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvSection.entries.forEach { section ->
                val selected = currentSection == section
                val shortTitle = when (section) {
                    TvSection.HOME -> "Start"
                    TvSection.DEUTSCHES_TV -> "DE TV"
                    TvSection.OESTERREICH_TV -> "AT TV"
                    TvSection.TV2 -> "DE TV2"
                    TvSection.TV3 -> "TV3"
                    TvSection.EPG -> "EPG"
                    TvSection.PLAYER -> "Player"
                    TvSection.RECORDINGS -> "Aufn."
                    TvSection.AMBIENT -> "Ambient"
                    TvSection.REMOTE -> "Steuer."
                }
                Surface(
                    onClick = { onSelectSection(section) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) TvElectricCyan else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("nav_bottom_${section.id}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = iconForSection(section),
                            contentDescription = if (section == TvSection.TV2) {
                                "DE TV2 ($tv2ChannelCount)"
                            } else {
                                section.title
                            },
                            tint = if (selected) TvOnPrimaryDark else TvBrightSky,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = shortTitle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                            ),
                            color = if (selected) TvOnPrimaryDark else Color.White,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenAmbientBiasScreen(
    uiState: TvLightUiState,
    onExitFullscreen: () -> Unit
) {
    val activeScene = uiState.activeAmbientScene ?: uiState.ambientScenes.firstOrNull()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable { onExitFullscreen() }
            .testTag("fullscreen_ambient_overlay")
    ) {
        if (activeScene != null) {
            AmbientBiasLightCanvas(
                scene = activeScene,
                brightness = uiState.settings.ambientBrightness,
                dynamicPulse = uiState.settings.ambientDynamicPulse,
                warmFilter = uiState.settings.warmEyeCareFilter
            )
        }

        Surface(
            color = Color(0xFF050505).copy(alpha = 0.85f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.5.dp, TvElectricCyan),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(32.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column {
                    Text(
                        text = activeScene?.name ?: "Ambient Bias-Light",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        text = "Tippen oder OK / Zurück auf der Fernbedienung drücken zum Beenden",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvBrightSky
                    )
                }

                Button(
                    onClick = onExitFullscreen,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TvGoldenFocus,
                        contentColor = TvOnPrimaryDark
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("exit_fullscreen_ambient_button")
                ) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Beenden", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun iconForSection(section: TvSection): ImageVector = when (section) {
    TvSection.HOME -> Icons.Default.Home
    TvSection.DEUTSCHES_TV -> Icons.Default.LiveTv
    TvSection.OESTERREICH_TV -> Icons.Default.Public
    TvSection.TV2 -> Icons.Default.Tv
    TvSection.TV3 -> Icons.Default.LiveTv
    TvSection.EPG -> Icons.Default.Schedule
    TvSection.PLAYER -> Icons.Default.PlayCircleFilled
    TvSection.RECORDINGS -> Icons.Default.VideoLibrary
    TvSection.AMBIENT -> Icons.Default.LightMode
    TvSection.REMOTE -> Icons.Default.SettingsRemote
}
