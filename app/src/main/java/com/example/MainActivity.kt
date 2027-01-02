package com.example

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.ViewTimeline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cast.UniversalCastManager
import com.example.data.cache.NexusMediaCacheManager
import com.example.data.network.AndroidNetworkReachabilityMonitor
import com.example.data.radio.RadioBrowserRepository
import com.example.data.repository.DownloadManagerRepositoryImpl
import com.example.data.repository.TvRepositoryImpl
import com.example.domain.model.KoolScanReport
import com.example.domain.model.NavigationTab
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.VodSortOption
import com.example.domain.network.NetworkUiState
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvEffect
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvUiState
import com.example.presentation.KoolTvViewModel
import com.example.iptv.IptvActivity
import com.example.tvlight.TvLightActivity
import com.example.ui.components.ChannelProgramCard
import com.example.ui.components.ChannelProgramList
import com.example.ui.components.ContinueWatchingVodSection
import com.example.ui.components.DownloadManagerSheet
import com.example.ui.components.EmptyGuideState
import com.example.ui.components.EpgTimelineScreen
import com.example.ui.components.ExternalPlayerLauncher
import com.example.ui.components.ExtrasFolderSheet
import com.example.ui.components.InstallationPinScreen
import com.example.ui.components.LastChannelQuickPlayCard
import com.example.ui.components.LiveTvFilterControls
import com.example.ui.components.MhubChallengeDialog
import com.example.ui.components.MovieDetailBottomSheet
import com.example.ui.components.NetworkErrorBanner
import com.example.ui.components.NetworkErrorEmptyScreen
import com.example.ui.components.NexusPlayerDock
import com.example.ui.components.PhoneLandscapeAutoFullscreenEffect
import com.example.ui.components.rememberPhoneLandscapeFullscreenController
import com.example.ui.components.ProgramDetailBottomSheet
import com.example.ui.components.RadioExplorerScreen
import com.example.ui.components.RadioStationCard
import com.example.ui.components.RecentlyWatchedSection
import com.example.ui.components.SectionTitleRow
import com.example.ui.components.SeriesDetailBottomSheet
import com.example.ui.components.SettingsScreen
import com.example.ui.components.UniversalCastSheet
import com.example.ui.components.VodCatalogFilterControls
import com.example.ui.components.VodMovieCard
import com.example.ui.components.VodMoviesCatalogScreen
import com.example.ui.components.VodSeriesCard
import com.example.ui.components.VodSeriesCatalogScreen
import com.example.ui.components.dpadFocusHighlight
import androidx.compose.ui.graphics.Brush
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBg
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.KoolTVTheme
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextWarmGray
import kotlinx.coroutines.flow.SharedFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val appContext = LocalContext.current.applicationContext
            val koolApp = appContext as? KoolTvApplication
            val repository = remember(appContext) {
                koolApp?.tvRepository ?: TvRepositoryImpl(appContext)
            }
            val downloadRepository = remember(appContext, repository) {
                koolApp?.downloadRepository ?: DownloadManagerRepositoryImpl(appContext, repository)
            }
            val radioRepository = remember(appContext) {
                koolApp?.radioRepository ?: RadioBrowserRepository(appContext)
            }
            val networkMonitor = remember(appContext) {
                koolApp?.networkReachabilityMonitor
                    ?: AndroidNetworkReachabilityMonitor(appContext).also { it.start() }
            }
            val isTvDevice = remember(appContext) { isAndroidTvDevice(appContext) }
            val viewModel: KoolTvViewModel = viewModel(
                factory = KoolTvViewModel.provideFactory(
                    repository = repository,
                    downloadRepository = downloadRepository,
                    radioRepository = radioRepository,
                    networkReachabilityMonitor = networkMonitor,
                    isTvDevice = isTvDevice
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            KoolTVTheme {
                com.example.ui.scale.ProvideResponsiveUiScale(isTvDevice = isTvDevice) { _ ->
                when (uiState.isInstallationPinUnlocked) {
                    null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(CharcoalBg)
                        )
                    }
                    false -> {
                        InstallationPinScreen(
                            errorMessage = uiState.pinErrorMessage,
                            onClearError = { viewModel.onIntent(KoolTvIntent.ClearPinError) },
                            onSubmitPin = { pin ->
                                viewModel.onIntent(KoolTvIntent.SubmitInstallationPin(pin))
                            }
                        )
                    }
                    true -> {
                        KoolTvRootScreen(
                            uiState = uiState,
                            effects = viewModel.effects,
                            onIntent = viewModel::onIntent,
                            isTvDevice = isTvDevice
                        )
                    }
                }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            com.example.player.timeshift.TimeshiftManager.clearOnAppExit(applicationContext)
        }
        super.onDestroy()
    }
}

@Composable
fun KoolTvRootScreen(
    uiState: KoolTvUiState,
    effects: SharedFlow<KoolTvEffect>,
    onIntent: (KoolTvIntent) -> Unit,
    isTvDevice: Boolean = isAndroidTvDevice(LocalContext.current)
) {
    val context = LocalContext.current
    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var isExtrasFolderOpen by rememberSaveable { mutableStateOf(false) }
    val castUiState by UniversalCastManager.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.activeStream?.id, uiState.activeStream?.streamUrl, castUiState.isCastActive) {
        if (castUiState.isCastActive) {
            UniversalCastManager.updateActiveStreamIfCasting(context, uiState.activeStream)
        }
    }

    val storageTreePromptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            onIntent(KoolTvIntent.SetStorageCacheTreeUri(treeUri.toString()))
        } else {
            onIntent(KoolTvIntent.DismissStoragePermissionPrompt)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                KoolTvPlaybackEngine.stopVlcProxyBridgeIfIdle(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(effects) {
        effects.collect { effect ->
            when (effect) {
                is KoolTvEffect.LaunchVlcPlayer -> {
                    KoolTvPlaybackEngine.startVlcProxyBridge(context, effect.stream.title)
                    ExternalPlayerLauncher.launchInVlcOrExternal(context, effect.stream)
                        .onFailure { err ->
                            KoolTvPlaybackEngine.stopVlcProxyBridge(context)
                            onIntent(KoolTvIntent.SetPlayerStatusMessage(err.localizedMessage))
                        }
                }
                KoolTvEffect.PausePlaybackForNetworkLoss -> {
                    KoolTvPlaybackEngine.pausePlaybackForNetworkLoss()
                }
            }
        }
    }

    var isOverlaySearchVisible by rememberSaveable(uiState.browseOverlayTab) { mutableStateOf(false) }

    val activeStream = uiState.activeStream
    val activeVideoStreamId = activeStream?.takeIf { !it.isRadio }?.id
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isCurrentlyLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val landscapeFullscreenController = rememberPhoneLandscapeFullscreenController()

    PhoneLandscapeAutoFullscreenEffect(
        isTvDevice = isTvDevice,
        activeVideoStreamId = activeVideoStreamId,
        isFullscreen = uiState.isPlayerFullscreen,
        controller = landscapeFullscreenController,
        onEnterFullscreen = { onIntent(KoolTvIntent.SetPlayerFullscreen(true)) }
    )

    val handleTogglePlayerFullscreen: () -> Unit = {
        if (uiState.isPlayerFullscreen) {
            landscapeFullscreenController.onManualExitFullscreen(
                streamId = activeVideoStreamId,
                isLandscape = isCurrentlyLandscape
            )
        } else {
            landscapeFullscreenController.clearSuppression()
        }
        onIntent(KoolTvIntent.TogglePlayerFullscreen)
    }

    if (isExtrasFolderOpen) {
        BackHandler {
            isExtrasFolderOpen = false
        }
    } else if (uiState.isPlayerFullscreen && uiState.activeStream != null) {
        BackHandler {
            handleTogglePlayerFullscreen()
        }
    } else if (uiState.browseOverlayTab != null) {
        BackHandler {
            if (isOverlaySearchVisible) {
                isOverlaySearchVisible = false
            } else {
                onIntent(KoolTvIntent.DismissBrowseOverlay)
            }
        }
    } else if (isSearchVisible) {
        BackHandler {
            isSearchVisible = false
        }
    } else if (uiState.activeStream != null) {
        BackHandler {
            KoolTvPlaybackEngine.stopPlayback(context)
            onIntent(KoolTvIntent.CloseNexusPlayer)
        }
    } else if (uiState.selectedTab != NavigationTab.LIVE_TV) {
        BackHandler {
            onIntent(KoolTvIntent.SelectTab(NavigationTab.LIVE_TV))
        }
    }

    val mainBrowseStateHolder = rememberSaveableStateHolder()
    val mainTabStateHolder = rememberSaveableStateHolder()
    val liveTvGridState = rememberLazyGridState()

    val fullscreenStream = if (uiState.isPlayerFullscreen) activeStream else null
    val hasOpenModalOverlay = isExtrasFolderOpen ||
        uiState.browseOverlayTab != null ||
        uiState.inspectedChannel != null ||
        uiState.inspectedMovie != null ||
        uiState.inspectedSeries != null ||
        uiState.isDownloadManagerOpen ||
        uiState.activeBrowserChallenge != null ||
        castUiState.isSheetOpen

    if (fullscreenStream != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("tv_fullscreen_player_container")
        ) {
            NexusPlayerDock(
                stream = fullscreenStream,
                backgroundPlaybackEnabled = uiState.backgroundPlaybackEnabled,
                cacheSizeLimitMb = uiState.cacheSizeLimitMb,
                hasPreviousChannel = uiState.previousLiveChannel != null,
                isFullscreen = true,
                isTvMode = isTvDevice,
                isRecordingLive = uiState.isRecordingLive,
                recordingElapsedSeconds = uiState.recordingElapsedSeconds,
                radioRecordingInfo = uiState.activeRadioRecordingInfo,
                radioSongTitle = uiState.activeRadioSongTitle,
                isCastActive = castUiState.isCastActive,
                statusBanner = uiState.playerStatusBanner,
                networkUiState = uiState.networkUiState,
                onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                onToggleFullscreen = handleTogglePlayerFullscreen,
                onReloadStream = { onIntent(KoolTvIntent.ReloadActiveStream) },
                onToggleLiveRecording = { onIntent(KoolTvIntent.ToggleLiveRecording) },
                onRadioSongTitleDetected = { onIntent(KoolTvIntent.UpdateActiveRadioSongTitle(it)) },
                onOpenCastPicker = { UniversalCastManager.openCastSheet(context) },
                onOpenInVlc = {
                    if (!it.isLive && !it.isRadio) {
                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                        if (posMs >= 5_000L) {
                            onIntent(KoolTvIntent.ReportVodProgress(it, posMs, durMs, false))
                        }
                    }
                    KoolTvPlaybackEngine.stopPlayback(context)
                    onIntent(KoolTvIntent.HandoverActiveStreamToVlc(it))
                },
                onSwitchMirror = { src -> onIntent(KoolTvIntent.SwitchStreamMirror(src)) },
                onVodPlaybackErrorFallback = { failed ->
                    onIntent(KoolTvIntent.HandleVodPlaybackFailure(failed))
                },
                onVodProgressUpdate = { stream, posMs, durMs, isEnded ->
                    onIntent(KoolTvIntent.ReportVodProgress(stream, posMs, durMs, isEnded))
                },
                onRestartVodFromBeginning = {
                    onIntent(KoolTvIntent.RestartActiveVodFromBeginning)
                },
                onZapPrevious = { onIntent(KoolTvIntent.ZapPreviousChannel) },
                onZapNext = { onIntent(KoolTvIntent.ZapNextChannel) },
                onSwitchToLastChannel = { onIntent(KoolTvIntent.PlayLastTvChannel()) },
                onClosePlayer = {
                    if (!fullscreenStream.isLive && !fullscreenStream.isRadio) {
                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                        if (posMs >= 5_000L) {
                            onIntent(KoolTvIntent.ReportVodProgress(fullscreenStream, posMs, durMs, false))
                        }
                    }
                    KoolTvPlaybackEngine.stopPlayback(context)
                    onIntent(KoolTvIntent.CloseNexusPlayer)
                },
                onExitApp = {
                    if (!fullscreenStream.isLive && !fullscreenStream.isRadio) {
                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                        if (posMs >= 5_000L) {
                            onIntent(KoolTvIntent.ReportVodProgress(fullscreenStream, posMs, durMs, false))
                        }
                    }
                    onIntent(KoolTvIntent.StopLiveRecording)
                    UniversalCastManager.shutdown(context)
                    KoolTvPlaybackEngine.shutdown(context)
                    context.findHostActivity()?.finishAndRemoveTask()
                },
                modifier = Modifier.fillMaxSize()
            )

            if (castUiState.isSheetOpen) {
                UniversalCastSheet(
                    castState = castUiState,
                    activeStream = fullscreenStream,
                    onRefreshScan = { UniversalCastManager.startScan(context) },
                    onSelectDevice = { device ->
                        UniversalCastManager.castToDevice(
                            context = context,
                            device = device,
                            stream = fullscreenStream,
                            posterUrl = fullscreenStream.logoUrl,
                            isAudioOnly = fullscreenStream.isRadio
                        )
                    },
                    onStartWebCast = {
                        UniversalCastManager.startWebCast(
                            context = context,
                            stream = fullscreenStream,
                            posterUrl = fullscreenStream.logoUrl,
                            isAudioOnly = fullscreenStream.isRadio
                        )
                    },
                    onLaunchMiracast = { UniversalCastManager.launchMiracast(context) },
                    onConnectManual = { protocol, host, port ->
                        UniversalCastManager.connectManualDevice(context, protocol, host, port, fullscreenStream)
                    },
                    onToggleRemotePlayPause = { UniversalCastManager.toggleRemotePlayPause() },
                    onSeekRemoteBy = { delta -> UniversalCastManager.seekRemoteBy(delta) },
                    onSetRemoteVolume = { vol -> UniversalCastManager.setRemoteVolume(vol) },
                    onDisconnect = { UniversalCastManager.disconnect(context) },
                    onDismiss = { UniversalCastManager.closeCastSheet() }
                )
            }

            val activeChallenge = uiState.activeBrowserChallenge
            if (activeChallenge != null) {
                MhubChallengeDialog(
                    challenge = activeChallenge,
                    onCompleted = { challengeId, capturedUrl, hdrs, finalUrl, cookies ->
                        onIntent(
                            KoolTvIntent.CompleteBrowserChallenge(
                                challengeId = challengeId,
                                capturedMediaUrl = capturedUrl,
                                headers = hdrs,
                                finalPageUrl = finalUrl,
                                cookies = cookies
                            )
                        )
                    },
                    onCancel = { challengeId ->
                        onIntent(KoolTvIntent.CancelBrowserChallenge(challengeId))
                    }
                )
            }
        }
        return
    }

    val showSearchAction = uiState.selectedTab == NavigationTab.LIVE_TV ||
        uiState.selectedTab == NavigationTab.MOVIES ||
        uiState.selectedTab == NavigationTab.SERIES

    mainBrowseStateHolder.SaveableStateProvider("kooltv_main_shell") {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp || isTvDevice
        val isCompactViewport = isTvDevice || maxHeight < 600.dp
        val showTvQuickModulesInTopBar = isTvDevice || (useNavigationRail && maxHeight < 680.dp)

        val openAndroidTvLight: () -> Unit = {
            KoolTvPlaybackEngine.currentPlayerOrNull()?.pause()
            runCatching {
                context.startActivity(Intent(context, TvLightActivity::class.java))
            }
        }

        val openIptvSuite: () -> Unit = {
            KoolTvPlaybackEngine.currentPlayerOrNull()?.pause()
            runCatching {
                context.startActivity(Intent(context, IptvActivity::class.java))
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = CharcoalBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                KoolTvTopAppBar(
                    selectedTab = uiState.selectedTab,
                    showSettingsInTopBar = !useNavigationRail,
                    showTvQuickModules = showTvQuickModulesInTopBar,
                    preferredEngine = uiState.preferredPlayerEngine,
                    scanReport = uiState.scanReport,
                    isNetworkError = uiState.isNetworkError,
                    showSearchAction = showSearchAction,
                    isSearchVisible = isSearchVisible || uiState.currentSearchQuery.isNotEmpty(),
                    downloadBadgeCount = uiState.downloadBadgeCount,
                    isRecordingLive = uiState.isRecordingLive,
                    onToggleSearch = { isSearchVisible = !isSearchVisible },
                    onOpenDownloadManager = { onIntent(KoolTvIntent.SetDownloadManagerOpen(true)) },
                    onOpenSettings = { onIntent(KoolTvIntent.SelectTab(NavigationTab.SETTINGS)) },
                    onOpenIptv = openIptvSuite,
                    onOpenTvLight = openAndroidTvLight,
                    onTriggerScan = { onIntent(KoolTvIntent.TriggerKoolPortalScan) },
                    onTogglePlayerEngine = { onIntent(KoolTvIntent.TogglePreferredPlayerEngine) }
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    KoolTvBottomNavigation(
                        selectedTab = uiState.selectedTab,
                        favoritesCount = uiState.totalFavoritesCount,
                        isExtrasFolderOpen = isExtrasFolderOpen,
                        isRadioStreamPlaying = activeStream?.isRadio == true,
                        onSelectTab = {
                            isExtrasFolderOpen = false
                            onIntent(KoolTvIntent.SelectTab(it))
                        },
                        onToggleExtrasFolder = {
                            isExtrasFolderOpen = !isExtrasFolderOpen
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
                if (useNavigationRail) {
                    KoolTvNavigationRail(
                        selectedTab = uiState.selectedTab,
                        favoritesCount = uiState.totalFavoritesCount,
                        showExternalModulesInRail = !showTvQuickModulesInTopBar,
                        compactVerticalLayout = showTvQuickModulesInTopBar,
                        onSelectTab = { onIntent(KoolTvIntent.SelectTab(it)) },
                        onOpenTvLight = openAndroidTvLight,
                        onOpenIptv = openIptvSuite
                    )
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    val activeUiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
                    val contentMaxWidthDp = activeUiSpec.maxContentWidthDp
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (contentMaxWidthDp == null) Modifier
                                else Modifier.widthIn(max = contentMaxWidthDp.dp)
                            )
                    ) {
                        val networkErrorState = uiState.networkUiState as? NetworkUiState.NetworkError
                        AnimatedVisibility(
                            visible = networkErrorState != null,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            if (networkErrorState != null) {
                                NetworkErrorBanner(
                                    networkError = networkErrorState,
                                    onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                                    onOpenDownloads = { onIntent(KoolTvIntent.SetDownloadManagerOpen(true)) }
                                )
                            }
                        }

                        if (uiState.isResolvingStream) {
                            Surface(
                                color = CinemaCrimson.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = CinemaCrimsonBright,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${stringResource(R.string.resolving_stream)} ${uiState.resolvingStreamLabel.orEmpty()}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextIvory,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (uiState.activeStream == null && !uiState.playerStatusBanner.isNullOrBlank()) {
                            Surface(
                                color = ChampagneGold.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .border(1.dp, ChampagneGold.copy(alpha = 0.48f), RoundedCornerShape(14.dp))
                                    .clickable { onIntent(KoolTvIntent.SetPlayerStatusMessage(null)) }
                            ) {
                                Text(
                                    text = uiState.playerStatusBanner,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ChampagneGold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }

                        // Docked / Mini player when not in exclusive fullscreen
                        if (activeStream != null) {
                            NexusPlayerDock(
                                stream = activeStream,
                                backgroundPlaybackEnabled = uiState.backgroundPlaybackEnabled,
                                cacheSizeLimitMb = uiState.cacheSizeLimitMb,
                                hasPreviousChannel = uiState.previousLiveChannel != null,
                                isFullscreen = false,
                                isTvMode = isCompactViewport,
                                isObscuredByModal = hasOpenModalOverlay,
                                isRecordingLive = uiState.isRecordingLive,
                                recordingElapsedSeconds = uiState.recordingElapsedSeconds,
                                radioRecordingInfo = uiState.activeRadioRecordingInfo,
                                radioSongTitle = uiState.activeRadioSongTitle,
                                isCastActive = castUiState.isCastActive,
                                statusBanner = uiState.playerStatusBanner,
                                networkUiState = uiState.networkUiState,
                                onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                                onToggleFullscreen = handleTogglePlayerFullscreen,
                                onReloadStream = { onIntent(KoolTvIntent.ReloadActiveStream) },
                                onToggleLiveRecording = { onIntent(KoolTvIntent.ToggleLiveRecording) },
                                onRadioSongTitleDetected = { onIntent(KoolTvIntent.UpdateActiveRadioSongTitle(it)) },
                                onOpenCastPicker = { UniversalCastManager.openCastSheet(context) },
                                onOpenInVlc = {
                                    if (!it.isLive && !it.isRadio) {
                                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                                        if (posMs >= 5_000L) {
                                            onIntent(KoolTvIntent.ReportVodProgress(it, posMs, durMs, false))
                                        }
                                    }
                                    KoolTvPlaybackEngine.stopPlayback(context)
                                    onIntent(KoolTvIntent.HandoverActiveStreamToVlc(it))
                                },
                                onSwitchMirror = { src -> onIntent(KoolTvIntent.SwitchStreamMirror(src)) },
                                onVodPlaybackErrorFallback = { failed ->
                                    onIntent(KoolTvIntent.HandleVodPlaybackFailure(failed))
                                },
                                onVodProgressUpdate = { stream, posMs, durMs, isEnded ->
                                    onIntent(KoolTvIntent.ReportVodProgress(stream, posMs, durMs, isEnded))
                                },
                                onRestartVodFromBeginning = {
                                    onIntent(KoolTvIntent.RestartActiveVodFromBeginning)
                                },
                                onZapPrevious = { onIntent(KoolTvIntent.ZapPreviousChannel) },
                                onZapNext = { onIntent(KoolTvIntent.ZapNextChannel) },
                                onSwitchToLastChannel = { onIntent(KoolTvIntent.PlayLastTvChannel()) },
                                onClosePlayer = {
                                    if (!activeStream.isLive && !activeStream.isRadio) {
                                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                                        if (posMs >= 5_000L) {
                                            onIntent(KoolTvIntent.ReportVodProgress(activeStream, posMs, durMs, false))
                                        }
                                    }
                                    KoolTvPlaybackEngine.stopPlayback(context)
                                    onIntent(KoolTvIntent.CloseNexusPlayer)
                                },
                                onExitApp = {
                                    if (!activeStream.isLive && !activeStream.isRadio) {
                                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                                        val posMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                                        val durMs = player?.duration?.takeIf { d -> d > 0L && d != androidx.media3.common.C.TIME_UNSET } ?: 0L
                                        if (posMs >= 5_000L) {
                                            onIntent(KoolTvIntent.ReportVodProgress(activeStream, posMs, durMs, false))
                                        }
                                    }
                                    onIntent(KoolTvIntent.StopLiveRecording)
                                    UniversalCastManager.shutdown(context)
                                    KoolTvPlaybackEngine.shutdown(context)
                                    context.findHostActivity()?.finishAndRemoveTask()
                                }
                            )
                        }

                        if (uiState.browseOverlayTab == null) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                mainTabStateHolder.SaveableStateProvider("kooltv_tab_${uiState.selectedTab.name}") {
                                    KoolTvTabBody(
                                        tab = uiState.selectedTab,
                                        uiState = uiState,
                                        isSearchVisible = isSearchVisible,
                                        networkErrorState = networkErrorState,
                                        liveTvGridState = liveTvGridState,
                                        onIntent = onIntent,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        val overlayTab = uiState.browseOverlayTab
        if (overlayTab != null) {
            PlayerBrowseOverlayWindow(
                tab = overlayTab,
                uiState = uiState,
                activeStream = activeStream,
                isTvMode = isCompactViewport,
                isSearchVisible = isOverlaySearchVisible,
                networkErrorState = uiState.networkUiState as? NetworkUiState.NetworkError,
                liveTvGridState = liveTvGridState,
                onToggleSearch = { isOverlaySearchVisible = !isOverlaySearchVisible },
                onClose = {
                    isOverlaySearchVisible = false
                    onIntent(KoolTvIntent.DismissBrowseOverlay)
                },
                onIntent = onIntent
            )
        }

        val inspectedChannel = uiState.inspectedChannel
        if (inspectedChannel != null) {
            ProgramDetailBottomSheet(
                channel = inspectedChannel,
                selectedProgram = uiState.inspectedProgram,
                currentEpochSec = uiState.currentEpochSec,
                onSelectProgramInChannel = { progId ->
                    onIntent(
                        KoolTvIntent.OpenChannelProgramSheet(
                            channelId = inspectedChannel.id,
                            programId = progId
                        )
                    )
                },
                onPlayChannel = { ch, engine ->
                    onIntent(KoolTvIntent.PlayChannel(ch, engine))
                },
                onDismiss = { onIntent(KoolTvIntent.DismissSheet) }
            )
        }

        val inspectedMovie = uiState.inspectedMovie
        if (inspectedMovie != null) {
            MovieDetailBottomSheet(
                movie = inspectedMovie,
                sources = uiState.inspectedMovieSources,
                isLoadingDetails = uiState.isLoadingMovieDetails,
                watchProgress = uiState.movieProgressById[inspectedMovie.id],
                onPlayMovie = { movie, sourceUrl, engine ->
                    onIntent(KoolTvIntent.PlayMovie(movie, preferredSourceUrl = sourceUrl, targetEngine = engine))
                },
                onRestartMovie = { movie, sourceUrl, engine ->
                    onIntent(
                        KoolTvIntent.PlayMovie(
                            movie = movie,
                            preferredSourceUrl = sourceUrl,
                            targetEngine = engine,
                            startFromBeginning = true
                        )
                    )
                },
                onRemoveWatchProgress = { key ->
                    onIntent(KoolTvIntent.RemoveVodProgress(key))
                },
                onDownloadMovie = { movie, sourceUrl ->
                    onIntent(KoolTvIntent.EnqueueMovieDownload(movie, preferredSourceUrl = sourceUrl))
                },
                onRetrySources = { movie ->
                    onIntent(KoolTvIntent.RetryMovieSources(movie))
                },
                onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteMovie(it)) },
                onDismiss = { onIntent(KoolTvIntent.DismissSheet) }
            )
        }

        val inspectedSeries = uiState.inspectedSeries
        if (inspectedSeries != null) {
            SeriesDetailBottomSheet(
                series = inspectedSeries,
                episodeSources = uiState.inspectedEpisodeSources,
                isLoadingDetails = uiState.isLoadingSeriesDetails,
                loadingEpisodeSourcesId = uiState.loadingEpisodeSourcesId,
                latestSeriesProgress = uiState.latestSeriesProgressBySeriesId[inspectedSeries.id],
                episodeProgressByKey = uiState.episodeProgressByKey,
                onResumeSeries = { progress ->
                    onIntent(KoolTvIntent.ResumeVodProgress(progress))
                },
                onPlayEpisode = { ser, ep, sourceUrl, engine ->
                    onIntent(KoolTvIntent.PlayEpisode(ser, ep, preferredSourceUrl = sourceUrl, targetEngine = engine))
                },
                onRestartEpisode = { ser, ep, sourceUrl, engine ->
                    onIntent(
                        KoolTvIntent.PlayEpisode(
                            series = ser,
                            episode = ep,
                            preferredSourceUrl = sourceUrl,
                            targetEngine = engine,
                            startFromBeginning = true
                        )
                    )
                },
                onRemoveWatchProgress = { key ->
                    onIntent(KoolTvIntent.RemoveVodProgress(key))
                },
                onDownloadEpisode = { ser, ep, sourceUrl ->
                    onIntent(KoolTvIntent.EnqueueEpisodeDownload(ser, ep, preferredSourceUrl = sourceUrl))
                },
                onDownloadSeason = { ser, seasonEpisodes ->
                    onIntent(KoolTvIntent.EnqueueSeasonDownloads(ser, seasonEpisodes))
                },
                onLoadEpisodeSources = { ser, ep ->
                    onIntent(KoolTvIntent.LoadEpisodeSources(ser, ep))
                },
                onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteSeries(it)) },
                onDismiss = { onIntent(KoolTvIntent.DismissSheet) }
            )
        }

        if (uiState.isDownloadManagerOpen) {
            DownloadManagerSheet(
                items = uiState.downloadItems,
                queuedCount = uiState.queuedDownloadCount,
                isRecordingLive = uiState.isRecordingLive,
                recordingElapsedSeconds = uiState.recordingElapsedSeconds,
                onStopLiveRecording = { onIntent(KoolTvIntent.StopLiveRecording) },
                onCancelOrRemove = { onIntent(KoolTvIntent.CancelOrRemoveDownload(it)) },
                onRetry = { onIntent(KoolTvIntent.RetryDownload(it)) },
                onPlayDownloaded = { onIntent(KoolTvIntent.PlayDownloadedMedia(it)) },
                onClearCompleted = { onIntent(KoolTvIntent.ClearCompletedDownloads) },
                onDismiss = { onIntent(KoolTvIntent.SetDownloadManagerOpen(false)) }
            )
        }

        if (castUiState.isSheetOpen && activeStream != null) {
            UniversalCastSheet(
                castState = castUiState,
                activeStream = activeStream,
                onRefreshScan = { UniversalCastManager.startScan(context) },
                onSelectDevice = { device ->
                    UniversalCastManager.castToDevice(
                        context = context,
                        device = device,
                        stream = activeStream,
                        posterUrl = activeStream.logoUrl,
                        isAudioOnly = activeStream.isRadio
                    )
                },
                onStartWebCast = {
                    UniversalCastManager.startWebCast(
                        context = context,
                        stream = activeStream,
                        posterUrl = activeStream.logoUrl,
                        isAudioOnly = activeStream.isRadio
                    )
                },
                onLaunchMiracast = { UniversalCastManager.launchMiracast(context) },
                onConnectManual = { protocol, host, port ->
                    UniversalCastManager.connectManualDevice(context, protocol, host, port, activeStream)
                },
                onToggleRemotePlayPause = { UniversalCastManager.toggleRemotePlayPause() },
                onSeekRemoteBy = { delta -> UniversalCastManager.seekRemoteBy(delta) },
                onSetRemoteVolume = { vol -> UniversalCastManager.setRemoteVolume(vol) },
                onDisconnect = { UniversalCastManager.disconnect(context) },
                onDismiss = { UniversalCastManager.closeCastSheet() }
            )
        }

        val hasPersistedStorage = remember(uiState.storageCacheTreeUri) {
            NexusMediaCacheManager.hasPersistedStoragePermission(context, uiState.storageCacheTreeUri)
        }
        if (!uiState.storagePermissionPromptSeen && !hasPersistedStorage && !isTvDevice) {
            AlertDialog(
                onDismissRequest = { onIntent(KoolTvIntent.DismissStoragePermissionPrompt) },
                containerColor = CharcoalSurface,
                titleContentColor = TextIvory,
                textContentColor = TextWarmGray,
                shape = RoundedCornerShape(22.dp),
                title = {
                    Text(
                        text = stringResource(R.string.storage_permission_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.storage_permission_dialog_body),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onIntent(KoolTvIntent.DismissStoragePermissionPrompt)
                            runCatching { storageTreePromptLauncher.launch(null) }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaCrimson,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("storage_prompt_allow_button")
                    ) {
                        Text(
                            text = stringResource(R.string.storage_permission_dialog_allow),
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { onIntent(KoolTvIntent.DismissStoragePermissionPrompt) },
                        modifier = Modifier.testTag("storage_prompt_later_button")
                    ) {
                        Text(
                            text = stringResource(R.string.storage_permission_dialog_later),
                            color = TextWarmGray
                        )
                    }
                }
            )
        }

        val activeChallenge = uiState.activeBrowserChallenge
        if (activeChallenge != null) {
            MhubChallengeDialog(
                challenge = activeChallenge,
                onCompleted = { challengeId, capturedUrl, hdrs, finalUrl, cookies ->
                    onIntent(
                        KoolTvIntent.CompleteBrowserChallenge(
                            challengeId = challengeId,
                            capturedMediaUrl = capturedUrl,
                            headers = hdrs,
                            finalPageUrl = finalUrl,
                            cookies = cookies
                        )
                    )
                },
                onCancel = { challengeId ->
                    onIntent(KoolTvIntent.CancelBrowserChallenge(challengeId))
                }
            )
        }
        if (isExtrasFolderOpen) {
            ExtrasFolderSheet(
                isRadioSelected = uiState.selectedTab == NavigationTab.RADIO,
                isRadioStreamPlaying = activeStream?.isRadio == true,
                onOpenIptv = openIptvSuite,
                onOpenRadio = { onIntent(KoolTvIntent.SelectTab(NavigationTab.RADIO)) },
                onOpenTvLight = openAndroidTvLight,
                onDismiss = { isExtrasFolderOpen = false }
            )
        }
    }
    }
}

@Composable
private fun PlayerBrowseOverlayWindow(
    tab: NavigationTab,
    uiState: KoolTvUiState,
    activeStream: PlayableStream?,
    isTvMode: Boolean,
    isSearchVisible: Boolean,
    networkErrorState: NetworkUiState.NetworkError?,
    liveTvGridState: LazyGridState,
    onToggleSearch: () -> Unit,
    onClose: () -> Unit,
    onIntent: (KoolTvIntent) -> Unit
) {
    val windowShape = RoundedCornerShape(22.dp)
    val showSearchAction = tab == NavigationTab.LIVE_TV ||
        tab == NavigationTab.MOVIES ||
        tab == NavigationTab.SERIES
    val titleRes = tab.labelResId

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(
                horizontal = if (isTvMode) 28.dp else 10.dp,
                vertical = if (isTvMode) 18.dp else 10.dp
            )
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("player_browse_overlay_window")
    ) {
        Surface(
            color = CharcoalBg,
            contentColor = TextIvory,
            shape = windowShape,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isTvMode) 1140.dp else 860.dp)
                .border(1.5.dp, CinemaCrimson.copy(alpha = 0.52f), windowShape)
                .clip(windowShape)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = CharcoalSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    color = CinemaCrimson.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.border(
                                        width = 1.dp,
                                        color = CinemaCrimsonBright.copy(alpha = 0.42f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                ) {
                                    Box(modifier = Modifier.padding(8.dp)) {
                                        NavigationTabIcon(
                                            tab = tab,
                                            selected = true,
                                            favoritesCount = 0,
                                            tint = CinemaCrimsonBright
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(titleRes),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextIvory,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("browse_overlay_title")
                                    )
                                    if (activeStream != null) {
                                        Text(
                                            text = stringResource(R.string.playing_in_background_format, activeStream.title),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CinemaCrimsonBright,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (showSearchAction) {
                                    val searchActive = isSearchVisible || uiState.currentSearchQuery.isNotEmpty()
                                    IconButton(
                                        onClick = onToggleSearch,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                            .testTag("browse_overlay_search_button")
                                    ) {
                                        Icon(
                                            imageVector = if (searchActive) Icons.Default.Close else Icons.Default.Search,
                                            contentDescription = stringResource(R.string.search_toggle),
                                            tint = if (searchActive) CinemaCrimsonBright else TextIvory
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = onClose,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(CharcoalElevated)
                                        .border(1.dp, CharcoalBorder, CircleShape)
                                        .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                        .testTag("browse_overlay_close_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.close_window),
                                        tint = TextIvory
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.65f))
                    }
                }

                if (networkErrorState != null) {
                    NetworkErrorBanner(
                        networkError = networkErrorState,
                        onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                        onOpenDownloads = { onIntent(KoolTvIntent.SetDownloadManagerOpen(true)) }
                    )
                }

                KoolTvTabBody(
                    tab = tab,
                    uiState = uiState,
                    isSearchVisible = isSearchVisible,
                    networkErrorState = networkErrorState,
                    liveTvGridState = liveTvGridState,
                    onIntent = onIntent,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun KoolTvTabBody(
    tab: NavigationTab,
    uiState: KoolTvUiState,
    isSearchVisible: Boolean,
    networkErrorState: NetworkUiState.NetworkError?,
    liveTvGridState: LazyGridState,
    onIntent: (KoolTvIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val showRecentlyWatched = uiState.recentlyWatchedItems.isNotEmpty()

    Column(modifier = modifier.fillMaxWidth()) {
        when (tab) {
            NavigationTab.LIVE_TV -> {
                LiveTvFilterControls(
                    searchQuery = uiState.liveSearchQuery,
                    isSearchVisible = isSearchVisible,
                    onSearchQueryChange = { onIntent(KoolTvIntent.UpdateSearchQuery(it)) }
                )

                val lastChannel = uiState.lastPlayedLiveChannel
                val liveHeader: (@Composable () -> Unit)? = if (
                    showRecentlyWatched || (uiState.activeStream == null && lastChannel != null)
                ) {
                    {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (showRecentlyWatched) {
                                RecentlyWatchedSection(
                                    items = uiState.recentlyWatchedItems,
                                    activeStreamId = uiState.activeStream?.id,
                                    onSelectItem = { item ->
                                        onIntent(KoolTvIntent.PlayRecentlyWatched(item))
                                    }
                                )
                            }
                            if (!showRecentlyWatched && uiState.activeStream == null && lastChannel != null) {
                                LastChannelQuickPlayCard(
                                    channel = lastChannel,
                                    onPlayLastChannel = {
                                        onIntent(KoolTvIntent.PlayLastTvChannel())
                                    }
                                )
                            }
                        }
                    }
                } else {
                    null
                }

                if (networkErrorState != null && uiState.guideItems.isEmpty()) {
                    NetworkErrorEmptyScreen(
                        networkError = networkErrorState,
                        onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    ChannelProgramList(
                        items = uiState.guideItems,
                        activeChannelId = uiState.activeChannelSchedule?.channel?.id,
                        isLoading = uiState.isLoadingLive,
                        isLoadingMore = uiState.isLoadingMoreLive,
                        canLoadMore = uiState.canLoadMoreLive,
                        errorMessage = uiState.liveError,
                        onPlayChannel = { ch, engine ->
                            onIntent(KoolTvIntent.PlayChannel(ch, engine))
                        },
                        onOpenChannelDetails = { chId, progId ->
                            onIntent(KoolTvIntent.OpenChannelProgramSheet(chId, progId))
                        },
                        onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteChannel(it)) },
                        onLoadMore = { onIntent(KoolTvIntent.LoadMoreLive) },
                        onRetry = { onIntent(KoolTvIntent.RetryActiveTab) },
                        emptyTitle = stringResource(R.string.empty_search_title),
                        emptySubtitle = stringResource(R.string.empty_search_subtitle),
                        gridState = liveTvGridState,
                        headerContent = liveHeader,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            NavigationTab.MOVIES -> {
                VodCatalogFilterControls(
                    searchQuery = uiState.moviesSearchQuery,
                    isSearchVisible = isSearchVisible,
                    selectedSort = uiState.movieSortOption,
                    availableSorts = VodSortOption.entries,
                    genres = uiState.movieGenres,
                    selectedGenreKey = uiState.selectedMovieGenreKey,
                    onSearchQueryChange = { onIntent(KoolTvIntent.UpdateSearchQuery(it)) },
                    onSelectSort = { onIntent(KoolTvIntent.SelectMovieSort(it)) },
                    onSelectGenre = { onIntent(KoolTvIntent.SelectMovieGenre(it)) }
                )

                val unfinishedMovies = uiState.unfinishedMovieProgress
                val moviesHeader: (@Composable () -> Unit)? = if (unfinishedMovies.isNotEmpty() || showRecentlyWatched) {
                    {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (unfinishedMovies.isNotEmpty()) {
                                ContinueWatchingVodSection(
                                    title = stringResource(R.string.continue_watching_movies_title),
                                    items = unfinishedMovies,
                                    onResumeItem = { progress ->
                                        onIntent(KoolTvIntent.ResumeVodProgress(progress))
                                    },
                                    onOpenDetails = { progress ->
                                        progress.movie?.let { movie ->
                                            onIntent(KoolTvIntent.OpenMovieDetailSheet(movie))
                                        }
                                    },
                                    onRemoveItem = { key ->
                                        onIntent(KoolTvIntent.RemoveVodProgress(key))
                                    }
                                )
                            }
                            if (showRecentlyWatched) {
                                RecentlyWatchedSection(
                                    items = uiState.recentlyWatchedItems,
                                    activeStreamId = uiState.activeStream?.id,
                                    onSelectItem = { item ->
                                        onIntent(KoolTvIntent.PlayRecentlyWatched(item))
                                    }
                                )
                            }
                        }
                    }
                } else {
                    null
                }

                if (networkErrorState != null && uiState.movies.isEmpty()) {
                    NetworkErrorEmptyScreen(
                        networkError = networkErrorState,
                        onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    VodMoviesCatalogScreen(
                        movies = uiState.movies,
                        isLoading = uiState.isLoadingMovies,
                        isLoadingMore = uiState.isLoadingMoreMovies,
                        canLoadMore = uiState.canLoadMoreMovies,
                        errorMessage = uiState.moviesError,
                        movieProgressById = uiState.movieProgressById,
                        onOpenMovieDetails = { onIntent(KoolTvIntent.OpenMovieDetailSheet(it)) },
                        onPlayMovie = { movie, engine ->
                            onIntent(KoolTvIntent.PlayMovie(movie, targetEngine = engine))
                        },
                        onDownloadMovie = { movie ->
                            onIntent(KoolTvIntent.EnqueueMovieDownload(movie))
                        },
                        onToggleFavoriteMovie = { onIntent(KoolTvIntent.ToggleFavoriteMovie(it)) },
                        onLoadMore = { onIntent(KoolTvIntent.LoadMoreMovies) },
                        onRetry = { onIntent(KoolTvIntent.RetryActiveTab) },
                        headerContent = moviesHeader,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            NavigationTab.SERIES -> {
                VodCatalogFilterControls(
                    searchQuery = uiState.seriesSearchQuery,
                    isSearchVisible = isSearchVisible,
                    selectedSort = uiState.seriesSortOption,
                    availableSorts = listOf(
                        VodSortOption.TRENDING_DAY,
                        VodSortOption.POPULARITY,
                        VodSortOption.TRENDING_WEEK
                    ),
                    genres = uiState.seriesGenres,
                    selectedGenreKey = uiState.selectedSeriesGenreKey,
                    onSearchQueryChange = { onIntent(KoolTvIntent.UpdateSearchQuery(it)) },
                    onSelectSort = { onIntent(KoolTvIntent.SelectSeriesSort(it)) },
                    onSelectGenre = { onIntent(KoolTvIntent.SelectSeriesGenre(it)) }
                )

                val unfinishedSeries = uiState.unfinishedSeriesProgress
                val seriesHeader: (@Composable () -> Unit)? = if (unfinishedSeries.isNotEmpty()) {
                    {
                        ContinueWatchingVodSection(
                            title = stringResource(R.string.continue_watching_series_title),
                            items = unfinishedSeries,
                            onResumeItem = { progress ->
                                onIntent(KoolTvIntent.ResumeVodProgress(progress))
                            },
                            onOpenDetails = { progress ->
                                progress.series?.let { ser ->
                                    onIntent(KoolTvIntent.OpenSeriesDetailSheet(ser))
                                }
                            },
                            onRemoveItem = { key ->
                                onIntent(KoolTvIntent.RemoveVodProgress(key))
                            }
                        )
                    }
                } else {
                    null
                }

                if (networkErrorState != null && uiState.series.isEmpty()) {
                    NetworkErrorEmptyScreen(
                        networkError = networkErrorState,
                        onRetryNetwork = { onIntent(KoolTvIntent.RetryNetworkCheck) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    VodSeriesCatalogScreen(
                        seriesList = uiState.series,
                        isLoading = uiState.isLoadingSeries,
                        isLoadingMore = uiState.isLoadingMoreSeries,
                        canLoadMore = uiState.canLoadMoreSeries,
                        errorMessage = uiState.seriesError,
                        seriesProgressById = uiState.latestSeriesProgressBySeriesId,
                        onResumeSeries = { progress ->
                            onIntent(KoolTvIntent.ResumeVodProgress(progress))
                        },
                        onOpenSeriesDetails = { onIntent(KoolTvIntent.OpenSeriesDetailSheet(it)) },
                        onToggleFavoriteSeries = { onIntent(KoolTvIntent.ToggleFavoriteSeries(it)) },
                        onLoadMore = { onIntent(KoolTvIntent.LoadMoreSeries) },
                        onRetry = { onIntent(KoolTvIntent.RetryActiveTab) },
                        headerContent = seriesHeader,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            NavigationTab.EPG_TIMELINE -> {
                EpgTimelineScreen(
                    channels = uiState.allChannels,
                    currentEpochSec = uiState.currentEpochSec,
                    onInspectProgram = { chId, progId ->
                        onIntent(KoolTvIntent.OpenChannelProgramSheet(chId, progId))
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            NavigationTab.RADIO -> {
                RadioExplorerScreen(
                    localRadioStations = uiState.localRadioStations,
                    onlineSearchResults = uiState.radioOnlineResults,
                    syncState = uiState.radioSyncState,
                    isSearchingOnline = uiState.isSearchingRadioOnline,
                    onlineSearchError = uiState.radioOnlineError,
                    activeRadioStationUuid = uiState.activeStream?.takeIf { it.isRadio }?.radioStationUuid,
                    onPlayStation = { station, engine ->
                        onIntent(KoolTvIntent.PlayRadioStation(station, engine))
                    },
                    onToggleFavorite = { station ->
                        onIntent(KoolTvIntent.ToggleFavoriteRadioStation(station))
                    },
                    onSyncRadioBrowser = {
                        onIntent(KoolTvIntent.SyncRadioBrowserStations)
                    },
                    onSearchOnline = { query, onlyMp3 ->
                        onIntent(KoolTvIntent.SearchRadioBrowserOnline(query, onlyMp3))
                    },
                    onClearOnlineSearch = {
                        onIntent(KoolTvIntent.ClearRadioOnlineSearch)
                    },
                    onSaveStationLocally = { station ->
                        onIntent(KoolTvIntent.SaveRadioStationLocally(station))
                    },
                    onOpenRecordings = {
                        onIntent(KoolTvIntent.SetDownloadManagerOpen(true))
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            NavigationTab.FAVORITES -> {
                FavoritesCombinedScreen(
                    uiState = uiState,
                    onIntent = onIntent,
                    modifier = Modifier.weight(1f)
                )
            }

            NavigationTab.SETTINGS -> {
                SettingsScreen(
                    selectedLiveGroup = uiState.selectedLiveGroup,
                    availableLiveGroups = uiState.availableLiveGroups,
                    customLiveGroups = uiState.customLiveGroups,
                    preferredEngine = uiState.preferredPlayerEngine,
                    backgroundPlaybackEnabled = uiState.backgroundPlaybackEnabled,
                    radioAutostartEnabled = uiState.radioAutostartEnabled,
                    cacheSizeLimitMb = uiState.cacheSizeLimitMb,
                    storageCacheTreeUri = uiState.storageCacheTreeUri,
                    queuedDownloadCount = uiState.queuedDownloadCount,
                    isRecordingLive = uiState.isRecordingLive,
                    scanReport = uiState.scanReport,
                    liveTvBaseUrl = uiState.liveTvBaseUrl,
                    liveTvUrlStatusMessage = uiState.liveTvUrlStatusMessage,
                    liveTvUrlIsError = uiState.liveTvUrlIsError,
                    onSelectLiveGroup = { onIntent(KoolTvIntent.SelectLiveGroup(it)) },
                    onAddCustomCountry = { onIntent(KoolTvIntent.AddCustomLiveGroup(it)) },
                    onRemoveCustomCountry = { onIntent(KoolTvIntent.RemoveCustomLiveGroup(it)) },
                    onSetLiveTvBaseUrl = { onIntent(KoolTvIntent.SetLiveTvBaseUrl(it)) },
                    onResetLiveTvBaseUrl = { onIntent(KoolTvIntent.ResetLiveTvBaseUrl) },
                    onSelectPlayerEngine = { onIntent(KoolTvIntent.SelectPlayerEngine(it)) },
                    onSetBackgroundPlayback = { onIntent(KoolTvIntent.SetBackgroundPlayback(it)) },
                    onSetRadioAutostartEnabled = { onIntent(KoolTvIntent.SetRadioAutostartEnabled(it)) },
                    onSetCacheSizeLimit = { onIntent(KoolTvIntent.SetCacheSizeLimit(it)) },
                    onSetStorageCacheTreeUri = { onIntent(KoolTvIntent.SetStorageCacheTreeUri(it)) },
                    onOpenDownloadManager = { onIntent(KoolTvIntent.SetDownloadManagerOpen(true)) },
                    onTriggerPortalSync = { onIntent(KoolTvIntent.TriggerKoolPortalScan) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FavoritesCombinedScreen(
    uiState: KoolTvUiState,
    onIntent: (KoolTvIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val continueWatchingAll = remember(uiState.vodWatchProgress) {
        uiState.allUnfinishedVodProgress
    }
    if (uiState.totalFavoritesCount == 0 && continueWatchingAll.isEmpty()) {
        EmptyGuideState(
            title = stringResource(R.string.empty_favorites_title),
            subtitle = stringResource(R.string.empty_favorites_subtitle),
            modifier = modifier
        )
        return
    }

    val favChannels = remember(uiState.favoriteChannels) { uiState.favoriteChannels.distinctBy { it.channel.id } }
    val favMovies = remember(uiState.favoriteMovies) { uiState.favoriteMovies.distinctBy { it.id } }
    val favSeries = remember(uiState.favoriteSeries) { uiState.favoriteSeries.distinctBy { it.id } }
    val favRadio = remember(uiState.localRadioStations) { uiState.favoriteRadioStations.distinctBy { it.stationUuid } }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columnCount = when {
            maxWidth >= 1020.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val sidePadding = if (columnCount > 1) 16.dp else 12.dp

        LazyVerticalGrid(
            columns = GridCells.Fixed(columnCount),
            modifier = Modifier
                .fillMaxSize()
                .testTag("favorites_combined_list"),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(
                key = "fav_hdr_diablos_brand",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.diablos_emblem_transparent),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "${stringResource(R.string.app_name)} • ${stringResource(R.string.nav_favorites)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = TextIvory
                    )
                }
            }

            if (continueWatchingAll.isNotEmpty()) {
                item(
                    key = "fav_continue_watching_all",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    ContinueWatchingVodSection(
                        title = stringResource(R.string.continue_watching_all_title),
                        items = continueWatchingAll,
                        onResumeItem = { progress ->
                            onIntent(KoolTvIntent.ResumeVodProgress(progress))
                        },
                        onOpenDetails = { progress ->
                            if (progress.isSeries) {
                                progress.series?.let { ser ->
                                    onIntent(KoolTvIntent.OpenSeriesDetailSheet(ser))
                                }
                            } else {
                                progress.movie?.let { movie ->
                                    onIntent(KoolTvIntent.OpenMovieDetailSheet(movie))
                                }
                            }
                        },
                        onRemoveItem = { key ->
                            onIntent(KoolTvIntent.RemoveVodProgress(key))
                        }
                    )
                }
            }

            if (favChannels.isNotEmpty()) {
                item(
                    key = "fav_hdr_live",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    SectionTitleRow(
                        title = "LiveTV",
                        countBadge = favChannels.size.toString(),
                        accentColor = CinemaCrimsonBright,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                items(favChannels, key = { "fav_ch_${it.channel.id}" }) { item ->
                    ChannelProgramCard(
                        item = item,
                        isTuned = item.channel.id == uiState.activeChannelSchedule?.channel?.id,
                        onPlayNexus = { onIntent(KoolTvIntent.PlayChannel(item.channel, PlayerEngine.NEXUS_PLAYER)) },
                        onPlayVlc = { onIntent(KoolTvIntent.PlayChannel(item.channel, PlayerEngine.VLC_PLAYER)) },
                        onInspect = { onIntent(KoolTvIntent.OpenChannelProgramSheet(item.channel.id, item.currentProgram?.id)) },
                        onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteChannel(item.channel.id)) }
                    )
                }
            }

            if (favMovies.isNotEmpty()) {
                item(
                    key = "fav_hdr_movies",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    SectionTitleRow(
                        title = "Filme",
                        countBadge = favMovies.size.toString(),
                        accentColor = ChampagneGold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                items(favMovies, key = { "fav_mov_${it.id}" }) { movie ->
                    VodMovieCard(
                        movie = movie,
                        watchProgress = uiState.movieProgressById[movie.id],
                        onOpenDetails = { onIntent(KoolTvIntent.OpenMovieDetailSheet(movie)) },
                        onPlayNexus = { onIntent(KoolTvIntent.PlayMovie(movie, targetEngine = PlayerEngine.NEXUS_PLAYER)) },
                        onPlayVlc = { onIntent(KoolTvIntent.PlayMovie(movie, targetEngine = PlayerEngine.VLC_PLAYER)) },
                        onDownload = { onIntent(KoolTvIntent.EnqueueMovieDownload(movie)) },
                        onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteMovie(movie.id)) }
                    )
                }
            }

            if (favSeries.isNotEmpty()) {
                item(
                    key = "fav_hdr_series",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    SectionTitleRow(
                        title = "Serien",
                        countBadge = favSeries.size.toString(),
                        accentColor = EmeraldOnline,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                items(favSeries, key = { "fav_ser_${it.id}" }) { series ->
                    VodSeriesCard(
                        series = series,
                        watchProgress = uiState.latestSeriesProgressBySeriesId[series.id],
                        onResumeSeries = { progress ->
                            onIntent(KoolTvIntent.ResumeVodProgress(progress))
                        },
                        onOpenDetails = { onIntent(KoolTvIntent.OpenSeriesDetailSheet(series)) },
                        onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteSeries(series.id)) }
                    )
                }
            }

            if (favRadio.isNotEmpty()) {
                item(
                    key = "fav_hdr_radio",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    SectionTitleRow(
                        title = "Radio",
                        countBadge = favRadio.size.toString(),
                        accentColor = ChampagneGold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                items(favRadio, key = { "fav_rad_${it.stationUuid}" }) { station ->
                    RadioStationCard(
                        station = station,
                        isPlaying = station.stationUuid == uiState.activeStream?.radioStationUuid,
                        isSavedLocally = true,
                        onPlayDefault = { onIntent(KoolTvIntent.PlayRadioStation(station)) },
                        onPlayNexus = { onIntent(KoolTvIntent.PlayRadioStation(station, PlayerEngine.NEXUS_PLAYER)) },
                        onPlayVlc = { onIntent(KoolTvIntent.PlayRadioStation(station, PlayerEngine.VLC_PLAYER)) },
                        onToggleFavorite = { onIntent(KoolTvIntent.ToggleFavoriteRadioStation(station)) },
                        onSaveLocally = {}
                    )
                }
            }
        }
    }
}

private val PRIMARY_BOTTOM_TABS = listOf(
    NavigationTab.LIVE_TV,
    NavigationTab.EPG_TIMELINE,
    NavigationTab.MOVIES,
    NavigationTab.SERIES,
    NavigationTab.FAVORITES
)

private val RAIL_NAVIGATION_TABS = listOf(
    NavigationTab.LIVE_TV,
    NavigationTab.EPG_TIMELINE,
    NavigationTab.MOVIES,
    NavigationTab.SERIES,
    NavigationTab.RADIO,
    NavigationTab.FAVORITES,
    NavigationTab.SETTINGS
)

@Composable
private fun KoolTvTopAppBar(
    selectedTab: NavigationTab,
    showSettingsInTopBar: Boolean,
    showTvQuickModules: Boolean = false,
    preferredEngine: PlayerEngine,
    scanReport: KoolScanReport,
    isNetworkError: Boolean = false,
    showSearchAction: Boolean,
    isSearchVisible: Boolean,
    downloadBadgeCount: Int = 0,
    isRecordingLive: Boolean = false,
    onToggleSearch: () -> Unit,
    onOpenDownloadManager: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenIptv: () -> Unit = {},
    onOpenTvLight: () -> Unit = {},
    onTriggerScan: () -> Unit,
    onTogglePlayerEngine: () -> Unit
) {
    val isSettingsSelected = selectedTab == NavigationTab.SETTINGS
    Surface(
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF21070A),
                        CharcoalSurface
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
        ) {
            // Row 1: Brand Identity + Clean Global Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = CharcoalElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .size(36.dp)
                            .border(
                                width = 1.4.dp,
                                color = ChampagneGold,
                                shape = RoundedCornerShape(12.dp)
                            )
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.diablos_emblem_transparent),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = CinemaCrimsonContainer,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .border(1.dp, CinemaCrimson.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .testTag("topbar_version_badge")
                        ) {
                            Text(
                                text = "V.7.0",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.example.ui.theme.JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = ChampagneGold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isNetworkError -> LivePulseRed
                                        scanReport.errorMessage == null -> EmeraldOnline
                                        else -> ChampagneGold
                                    }
                                )
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (showSearchAction) {
                        IconButton(
                            onClick = onToggleSearch,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                .testTag("toggle_search_button")
                        ) {
                            Icon(
                                imageVector = if (isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = stringResource(R.string.search_toggle),
                                tint = if (isSearchVisible) CinemaCrimsonBright else TextIvory
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenDownloadManager,
                        modifier = Modifier
                            .size(48.dp)
                            .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                            .testTag("open_download_manager_button")
                    ) {
                        if (downloadBadgeCount > 0 || isRecordingLive) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = if (isRecordingLive) LivePulseRed else ChampagneGold,
                                        contentColor = if (isRecordingLive) Color.White else Color.Black
                                    ) {
                                        Text(
                                            text = if (downloadBadgeCount > 0) downloadBadgeCount.toString() else "REC"
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(R.string.download_manager_title),
                                    tint = if (isRecordingLive) LivePulseRed else ChampagneGold
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.download_manager_title),
                                tint = TextIvory
                            )
                        }
                    }

                    IconButton(
                        onClick = onTriggerScan,
                        enabled = !scanReport.isScanning,
                        modifier = Modifier
                            .size(48.dp)
                            .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                            .testTag("scan_kool_button")
                    ) {
                        if (scanReport.isScanning) {
                            CircularProgressIndicator(
                                color = CinemaCrimsonBright,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.scan_kool_to),
                                tint = TextIvory
                            )
                        }
                    }

                    if (showSettingsInTopBar) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                .testTag("nav_tab_settings")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSettingsSelected) CinemaCrimson.copy(alpha = 0.22f)
                                        else Color.Transparent
                                    )
                            ) {
                                Icon(
                                    imageVector = if (isSettingsSelected) Icons.Filled.Settings else Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.nav_settings),
                                    tint = if (isSettingsSelected) CinemaCrimsonBright else TextIvory
                                )
                            }
                        }
                    }
                }
            }

            // Row 2: Uncluttered Status Counter + Android TV IPTV / TV Light Shortcuts + Preferred Player Engine Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (isNetworkError) {
                            stringResource(R.string.network_error_title)
                        } else if (scanReport.isScanning) {
                            stringResource(R.string.scanning_kool_to)
                        } else if (scanReport.errorMessage != null) {
                            scanReport.errorMessage
                        } else {
                            "${scanReport.liveTvDiscovered} TV  •  ${scanReport.moviesDiscovered} Filme  •  ${scanReport.seriesDiscovered} Serien"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isNetworkError -> LivePulseRed
                            scanReport.errorMessage != null -> ChampagneGold
                            else -> TextWarmGray
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (showTvQuickModules) {
                        val quickPillShape = RoundedCornerShape(20.dp)
                        Surface(
                            color = CinemaCrimson.copy(alpha = 0.22f),
                            shape = quickPillShape,
                            modifier = Modifier
                                .height(30.dp)
                                .clip(quickPillShape)
                                .dpadFocusHighlight(
                                    shape = quickPillShape,
                                    focusColor = Color.White,
                                    unfocusedBorderColor = CinemaCrimsonBright.copy(alpha = 0.72f),
                                    unfocusedBorderWidth = 1.dp
                                )
                                .clickable(onClick = onOpenIptv)
                                .testTag("rail_tab_iptv")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 11.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LiveTv,
                                    contentDescription = stringResource(R.string.iptv_open_desc),
                                    tint = CinemaCrimsonBright,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.nav_iptv),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = com.example.ui.theme.OutfitFontFamily
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = TextIvory,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            color = ChampagneGold.copy(alpha = 0.16f),
                            shape = quickPillShape,
                            modifier = Modifier
                                .height(30.dp)
                                .clip(quickPillShape)
                                .dpadFocusHighlight(
                                    shape = quickPillShape,
                                    focusColor = Color.White,
                                    unfocusedBorderColor = ChampagneGold.copy(alpha = 0.72f),
                                    unfocusedBorderWidth = 1.dp
                                )
                                .clickable(onClick = onOpenTvLight)
                                .testTag("rail_tab_tv_light")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 11.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LightMode,
                                    contentDescription = stringResource(R.string.tv_light_open_desc),
                                    tint = ChampagneGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.nav_tv_light),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = com.example.ui.theme.OutfitFontFamily
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = ChampagneGold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                val isNexus = preferredEngine == PlayerEngine.NEXUS_PLAYER
                val pillShape = RoundedCornerShape(20.dp)
                val pillAccent = if (isNexus) CinemaCrimsonBright else ChampagneGold
                Surface(
                    color = if (isNexus) CinemaCrimson.copy(alpha = 0.20f) else ChampagneGold.copy(alpha = 0.16f),
                    shape = pillShape,
                    modifier = Modifier
                        .height(30.dp)
                        .clip(pillShape)
                        .dpadFocusHighlight(
                            shape = pillShape,
                            focusColor = Color.White,
                            unfocusedBorderColor = pillAccent.copy(alpha = 0.65f),
                            unfocusedBorderWidth = 1.dp
                        )
                        .clickable(onClick = onTogglePlayerEngine)
                        .testTag("toggle_preferred_player_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircleFilled,
                            contentDescription = null,
                            tint = pillAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isNexus) "NexusPlayer" else "VLC Player",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isNexus) TextIvory else ChampagneGold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            HorizontalDivider(color = CinemaCrimson.copy(alpha = 0.45f))
        }
    }
}

@Composable
private fun KoolTvBottomNavigation(
    selectedTab: NavigationTab,
    favoritesCount: Int,
    isExtrasFolderOpen: Boolean,
    isRadioStreamPlaying: Boolean,
    onSelectTab: (NavigationTab) -> Unit,
    onToggleExtrasFolder: () -> Unit
) {
    val isExtrasActive = isExtrasFolderOpen || selectedTab == NavigationTab.RADIO
    Surface(
        color = CharcoalSurface,
        contentColor = TextIvory,
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bottom_navigation_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                    )
                )
        ) {
            HorizontalDivider(color = CinemaCrimson.copy(alpha = 0.45f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PRIMARY_BOTTOM_TABS.forEach { tab ->
                    val selected = !isExtrasFolderOpen && tab == selectedTab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 1.dp, vertical = 3.dp)
                            .testTag("nav_tab_${tab.name.lowercase()}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selected) CinemaCrimsonContainer else Color.Transparent
                                )
                                .then(
                                    if (selected) {
                                        Modifier.border(1.dp, CinemaCrimson, RoundedCornerShape(16.dp))
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            NavigationTabIcon(
                                tab = tab,
                                selected = selected,
                                favoritesCount = favoritesCount,
                                tint = if (selected) ChampagneGold else TextWarmGray,
                                iconModifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(tab.labelResId),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = com.example.ui.theme.OutfitFontFamily,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                letterSpacing = 0.sp
                            ),
                            color = if (selected) ChampagneGold else TextWarmGray,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 6. Tab unten rechts neben Favoriten: Ordner EXTRAS (Radio & TV Light)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onToggleExtrasFolder)
                        .padding(horizontal = 1.dp, vertical = 3.dp)
                        .testTag("nav_tab_extras")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isExtrasActive) CinemaCrimsonContainer else Color.Transparent
                            )
                            .then(
                                if (isExtrasActive) {
                                    Modifier.border(1.dp, CinemaCrimson, RoundedCornerShape(16.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Box {
                            Icon(
                                imageVector = if (isExtrasActive) Icons.Filled.FolderOpen else Icons.Outlined.Folder,
                                contentDescription = stringResource(R.string.extras_open_desc),
                                tint = if (isExtrasActive) ChampagneGold else TextWarmGray,
                                modifier = Modifier.size(20.dp)
                            )
                            if (isRadioStreamPlaying) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldOnline)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.nav_extras),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = com.example.ui.theme.OutfitFontFamily,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            letterSpacing = 0.sp
                        ),
                        color = if (isExtrasActive) ChampagneGold else TextWarmGray,
                        fontWeight = if (isExtrasActive) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun KoolTvNavigationRail(
    selectedTab: NavigationTab,
    favoritesCount: Int,
    showExternalModulesInRail: Boolean = true,
    compactVerticalLayout: Boolean = false,
    onSelectTab: (NavigationTab) -> Unit,
    onOpenTvLight: () -> Unit = {},
    onOpenIptv: () -> Unit = {}
) {
    val uiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
    val railWidth = uiSpec.railWidthDp.dp
    val railIconSize = uiSpec.railIconSizeDp.dp
    val railLabelSize = uiSpec.railLabelSp.sp
    val railTileMinHeight = uiSpec.railTileMinHeightDp.dp
    val railVerticalPad = uiSpec.railItemVerticalPaddingDp.dp

    Row(modifier = Modifier.fillMaxHeight()) {
        NavigationRail(
            containerColor = CharcoalSurface,
            contentColor = TextIvory,
            windowInsets = WindowInsets.safeDrawing.only(
                WindowInsetsSides.Start + WindowInsetsSides.Bottom
            ),
            modifier = Modifier
                .widthIn(min = railWidth)
                .testTag("navigation_rail")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = railWidth)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (compactVerticalLayout) {
                    Arrangement.spacedBy(2.dp)
                } else {
                    Arrangement.spacedBy(4.dp)
                }
            ) {
                Spacer(modifier = Modifier.height(if (compactVerticalLayout) 4.dp else 10.dp))
                RAIL_NAVIGATION_TABS.forEach { tab ->
                    val selected = tab == selectedTab
                    if (compactVerticalLayout) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .widthIn(min = railWidth)
                                .heightIn(min = railTileMinHeight)
                                .clip(RoundedCornerShape(14.dp))
                                .dpadFocusHighlight(RoundedCornerShape(14.dp), ChampagneGold)
                                .clickable { onSelectTab(tab) }
                                .padding(horizontal = 8.dp, vertical = railVerticalPad)
                                .testTag("rail_tab_${tab.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selected) CinemaCrimsonContainer else Color.Transparent
                                    )
                                    .then(
                                        if (selected) {
                                            Modifier.border(1.dp, CinemaCrimson, RoundedCornerShape(14.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                NavigationTabIcon(
                                    tab = tab,
                                    selected = selected,
                                    favoritesCount = favoritesCount,
                                    tint = if (selected) ChampagneGold else TextWarmGray,
                                    iconModifier = Modifier.size(railIconSize)
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(tab.labelResId),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.example.ui.theme.OutfitFontFamily,
                                    fontSize = railLabelSize,
                                    lineHeight = (railLabelSize.value + 2.5f).sp
                                ),
                                color = if (selected) ChampagneGold else TextWarmGray,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        NavigationRailItem(
                            selected = selected,
                            onClick = { onSelectTab(tab) },
                            alwaysShowLabel = true,
                            icon = {
                                NavigationTabIcon(
                                    tab = tab,
                                    selected = selected,
                                    favoritesCount = favoritesCount,
                                    tint = if (selected) ChampagneGold else TextWarmGray,
                                    iconModifier = Modifier.size(railIconSize)
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(tab.labelResId),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = com.example.ui.theme.OutfitFontFamily,
                                        fontSize = railLabelSize
                                    ),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ChampagneGold,
                                selectedTextColor = ChampagneGold,
                                indicatorColor = CinemaCrimsonContainer,
                                unselectedIconColor = TextWarmGray,
                                unselectedTextColor = TextWarmGray
                            ),
                            modifier = Modifier
                                .widthIn(min = railWidth)
                                .dpadFocusHighlight(RoundedCornerShape(14.dp), ChampagneGold)
                                .testTag("rail_tab_${tab.name.lowercase()}")
                        )
                    }
                }

                if (showExternalModulesInRail) {
                    NavigationRailItem(
                        selected = false,
                        onClick = onOpenIptv,
                        alwaysShowLabel = true,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.LiveTv,
                                contentDescription = stringResource(R.string.iptv_open_desc),
                                modifier = Modifier.size(railIconSize)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_iptv),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.example.ui.theme.OutfitFontFamily,
                                    fontSize = railLabelSize
                                ),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = CinemaCrimsonBright,
                            selectedTextColor = TextIvory,
                            indicatorColor = CinemaCrimson.copy(alpha = 0.22f),
                            unselectedIconColor = CinemaCrimsonBright,
                            unselectedTextColor = TextIvory
                        ),
                        modifier = Modifier
                            .widthIn(min = railWidth)
                            .dpadFocusHighlight(RoundedCornerShape(14.dp), CinemaCrimsonBright)
                            .testTag("rail_tab_iptv")
                    )

                    NavigationRailItem(
                        selected = false,
                        onClick = onOpenTvLight,
                        alwaysShowLabel = true,
                        icon = {
                            Icon(
                                imageVector = Icons.Default.LightMode,
                                contentDescription = stringResource(R.string.tv_light_open_desc),
                                modifier = Modifier.size(railIconSize)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_tv_light),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.example.ui.theme.OutfitFontFamily,
                                    fontSize = railLabelSize
                                ),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = ChampagneGold,
                            selectedTextColor = TextIvory,
                            indicatorColor = ChampagneGold.copy(alpha = 0.22f),
                            unselectedIconColor = ChampagneGold,
                            unselectedTextColor = ChampagneGold
                        ),
                        modifier = Modifier
                            .widthIn(min = railWidth)
                            .dpadFocusHighlight(RoundedCornerShape(14.dp), ChampagneGold)
                            .testTag("rail_tab_tv_light")
                    )
                }
                Spacer(modifier = Modifier.height(if (compactVerticalLayout) 4.dp else 10.dp))
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(CharcoalBorder.copy(alpha = 0.55f))
        )
    }
}

@Composable
private fun NavigationTabIcon(
    tab: NavigationTab,
    selected: Boolean,
    favoritesCount: Int,
    tint: Color = Color.Unspecified,
    iconModifier: Modifier = Modifier
) {
    val iconVector = when (tab) {
        NavigationTab.LIVE_TV -> if (selected) Icons.Filled.LiveTv else Icons.Outlined.LiveTv
        NavigationTab.MOVIES -> if (selected) Icons.Filled.Movie else Icons.Outlined.Movie
        NavigationTab.SERIES -> if (selected) Icons.Filled.Tv else Icons.Outlined.Tv
        NavigationTab.EPG_TIMELINE -> if (selected) Icons.Filled.ViewTimeline else Icons.Outlined.ViewTimeline
        NavigationTab.RADIO -> if (selected) Icons.Filled.Radio else Icons.Outlined.Radio
        NavigationTab.FAVORITES -> if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder
        NavigationTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
    }
    val resolvedTint = if (tint != Color.Unspecified) {
        tint
    } else if (selected) {
        ChampagneGold
    } else {
        TextWarmGray
    }

    if (tab == NavigationTab.FAVORITES && favoritesCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = ChampagneGold,
                    contentColor = Color.Black
                ) {
                    Text(text = favoritesCount.toString())
                }
            }
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = stringResource(tab.labelResId),
                tint = resolvedTint,
                modifier = iconModifier
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = stringResource(tab.labelResId),
            tint = resolvedTint,
            modifier = iconModifier
        )
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

internal fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
        return true
    }
    val pm = context.packageManager
    return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
        !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

