package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.AndroidNetworkReachabilityMonitor
import com.example.data.remote.NetworkStreamLogger
import com.example.data.remote.StreamValidator
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadMediaType
import com.example.domain.model.DownloadStatus
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.RecentlyWatchedItem
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.network.NetworkReachabilityMonitor
import com.example.domain.network.NetworkReachabilityState
import com.example.domain.network.NetworkUiState
import com.example.domain.network.NetworkUnavailableException
import com.example.domain.repository.TvRepository
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvEffect
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvViewModel
import com.example.ui.components.NetworkErrorBanner
import com.example.ui.components.NexusPlayerDock
import com.example.ui.theme.KoolTVTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNetworkCapabilities

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkReachabilityRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        NetworkStreamLogger.clear()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        KoolTvPlaybackEngine.shutdown(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = null
        Dispatchers.resetMain()
    }

    @Test
    fun `android reachability monitor detects missing validation, internet loss, and recovery`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val monitor = AndroidNetworkReachabilityMonitor(
            context = context,
            requireValidatedCapability = true
        )

        val unvalidatedWifi = ShadowNetworkCapabilities.newInstance().also { caps ->
            shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val unvalidatedState = monitor.evaluateCapabilities(unvalidatedWifi)
        assertFalse(unvalidatedState.isOnline)
        assertTrue(unvalidatedState is NetworkReachabilityState.Disconnected)

        val validatedWifi = ShadowNetworkCapabilities.newInstance().also { caps ->
            shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val onlineState = monitor.evaluateCapabilities(validatedWifi)
        assertTrue(onlineState.isOnline)
        assertEquals("WLAN", (onlineState as NetworkReachabilityState.Connected).transportLabel)

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).clearAllNetworks()
        val offlineAfterLoss = monitor.checkReachabilityNow()
        assertFalse(offlineAfterLoss.isOnline)
    }

    @Test
    fun `viewmodel triggers NetworkError UI state when offline and prevents useless player attempts`() = runBlocking {
        val fakeMonitor = FakeNetworkReachabilityMonitor(
            NetworkReachabilityState.Connected(transportLabel = "WLAN")
        )
        val fakeRepo = CountingFakeTvRepository()
        val viewModel = KoolTvViewModel(
            repository = fakeRepo,
            downloadRepository = null,
            networkReachabilityMonitor = fakeMonitor
        )

        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.uiState.collect {}
        }
        try {
            testDispatcher.scheduler.advanceUntilIdle()
            val initialState = viewModel.uiState.first { !it.isLoadingLive }
            assertTrue(initialState.networkUiState is NetworkUiState.Available)
            assertFalse(initialState.isNetworkError)

            // Device loses internet access
            fakeMonitor.setDisconnected("Keine Internetverbindung (Flugmodus)")
            testDispatcher.scheduler.advanceUntilIdle()

            val offlineState = viewModel.uiState.first { it.isNetworkError }
            assertTrue(offlineState.networkUiState is NetworkUiState.NetworkError)

            val channel = TvChannel(
                id = "ard",
                number = 1,
                name = "Das Erste",
                shortCode = "ARD",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://stream.invalid/ard.m3u8",
                accentColorHex = 0xFF00E5FFL,
                programs = emptyList()
            )
            val movie = VodMovie(
                id = "m1",
                ids = mapOf("tmdb" to "101"),
                title = "Offline Blocked Movie",
                originalTitle = "Offline Blocked Movie",
                releaseDate = "2025",
                releaseYear = 2025,
                runtimeMinutes = 100,
                rating = "8.0",
                genres = emptyList(),
                description = "",
                posterUrl = "",
                backdropUrl = "",
                director = "",
                cast = "",
                accentColorHex = 0xFF00E5FFL
            )
            val series = VodSeries(
                id = "s1",
                ids = mapOf("tmdb" to "202"),
                title = "Offline Blocked Series",
                originalTitle = "Offline Blocked Series",
                releaseDate = "2025",
                rating = "8.5",
                genres = emptyList(),
                description = "",
                posterUrl = "",
                backdropUrl = "",
                accentColorHex = 0xFF00E5FFL
            )
            val episode = SeriesEpisode(
                id = "ep1",
                seriesId = "s1",
                seasonNumber = 1,
                episodeNumber = 1,
                title = "Pilot",
                releaseDate = "2025",
                posterUrl = ""
            )

            val resolveCallsBefore = fakeRepo.resolveAttempts.get()
            viewModel.onIntent(KoolTvIntent.PlayChannel(channel))
            viewModel.onIntent(KoolTvIntent.PlayMovie(movie))
            viewModel.onIntent(KoolTvIntent.PlayEpisode(series, episode))
            testDispatcher.scheduler.advanceUntilIdle()

            // Zero useless stream resolution attempts made while offline
            assertEquals(resolveCallsBefore, fakeRepo.resolveAttempts.get())
            val afterBlockedPlay = viewModel.uiState.value
            assertEquals(null, afterBlockedPlay.activeStream)
            assertFalse(afterBlockedPlay.isResolvingStream)
            val netErr = afterBlockedPlay.networkUiState as NetworkUiState.NetworkError
            assertTrue((netErr.blockedAttemptLabel ?: "").contains("Offline Blocked Series"))

            // Downloaded local file:// media MUST still remain playable offline
            val localItem = DownloadItem(
                id = "dl_local_1",
                title = "Downloaded Movie",
                subtitle = "1080p",
                mediaType = DownloadMediaType.MOVIE,
                status = DownloadStatus.COMPLETED,
                localUriString = "file:///data/user/0/com.example/files/movie.mp4",
                preferredSourceUrl = "https://cdn.example.invalid/movie.mp4"
            )
            viewModel.onIntent(KoolTvIntent.PlayDownloadedMedia(localItem))
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals("file:///data/user/0/com.example/files/movie.mp4", viewModel.uiState.value.activeStream?.streamUrl)

            // Close offline stream, go back online -> state restores cleanly
            viewModel.onIntent(KoolTvIntent.CloseNexusPlayer)
            fakeMonitor.setConnected("WLAN")
            testDispatcher.scheduler.advanceUntilIdle()
            val recoveredState = viewModel.uiState.first { !it.isNetworkError }
            assertTrue(recoveredState.networkUiState is NetworkUiState.Available)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `mid-playback internet loss pauses active remote stream and emits PausePlaybackForNetworkLoss`() = runBlocking {
        val fakeMonitor = FakeNetworkReachabilityMonitor(
            NetworkReachabilityState.Connected(transportLabel = "WLAN")
        )
        val fakeRepo = CountingFakeTvRepository()
        val viewModel = KoolTvViewModel(
            repository = fakeRepo,
            downloadRepository = null,
            networkReachabilityMonitor = fakeMonitor
        )
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.uiState.collect {}
        }
        try {
            testDispatcher.scheduler.advanceUntilIdle()

            val channel = TvChannel(
                id = "zdf",
                number = 2,
                name = "ZDF HD",
                shortCode = "ZDF",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://stream.invalid/zdf.m3u8",
                accentColorHex = 0xFF00E5FFL,
                programs = emptyList()
            )
            viewModel.onIntent(KoolTvIntent.PlayChannel(channel, PlayerEngine.NEXUS_PLAYER))
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals("ZDF HD", viewModel.uiState.value.activeStream?.title)

            val pauseEffectDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                viewModel.effects.first { it is KoolTvEffect.PausePlaybackForNetworkLoss }
            }
            testDispatcher.scheduler.runCurrent()

            fakeMonitor.setDisconnected("Verbindung verloren")
            testDispatcher.scheduler.advanceUntilIdle()

            val effect = pauseEffectDeferred.await()
            assertTrue(effect is KoolTvEffect.PausePlaybackForNetworkLoss)
            assertTrue(viewModel.uiState.value.isNetworkError)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `playback engine validateAndPrepare blocks StreamValidator and ExoPlayer when offline`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val httpAttempts = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                httpAttempts.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ByteArray(0).toResponseBody(null))
                    .build()
            }
            .build()
        val validator = StreamValidator(client = client)
        val offlineMonitor = FakeNetworkReachabilityMonitor(
            NetworkReachabilityState.Disconnected("Keine Internetverbindung")
        )
        val remoteStream = PlayableStream(
            id = "remote_1",
            title = "Remote Stream",
            subtitle = "HD",
            streamUrl = "https://cdn.example.invalid/live.m3u8",
            badgeText = "LIVE",
            resolution = "1080p",
            isLive = true,
            accentColorHex = 0xFF00E5FFL
        )

        val result = KoolTvPlaybackEngine.validateAndPrepare(
            context = context,
            stream = remoteStream,
            backgroundEnabled = false,
            validator = validator,
            reachabilityMonitor = offlineMonitor
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is NetworkUnavailableException)
        assertEquals(0, httpAttempts.get())
        assertEquals(null, KoolTvPlaybackEngine.currentPlayerOrNull())
    }

    @Test
    fun `network error banner and player viewport overlay render and invoke retry`() {
        var bannerRetries = 0
        var playerRetries = 0
        val remoteStream = PlayableStream(
            id = "m_ui",
            title = "Test Stream",
            subtitle = "HD",
            streamUrl = "https://cdn.example.invalid/stream.mp4",
            badgeText = "FILM",
            resolution = "1080p",
            isLive = false,
            accentColorHex = 0xFF00E5FFL
        )
        val netError = NetworkUiState.NetworkError(
            title = "Netzwerkfehler",
            message = "Keine Internetverbindung verfügbar",
            blockedAttemptLabel = "Test Stream"
        )

        composeRule.activity.runOnUiThread {
            composeRule.activity.setContentView(
                ComposeView(composeRule.activity).apply {
                    setContent {
                        KoolTVTheme {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                NetworkErrorBanner(
                                    networkError = netError,
                                    onRetryNetwork = { bannerRetries++ },
                                    onOpenDownloads = {}
                                )
                                NexusPlayerDock(
                                    stream = remoteStream,
                                    backgroundPlaybackEnabled = false,
                                    isFullscreen = false,
                                    statusBanner = null,
                                    networkUiState = netError,
                                    onRetryNetwork = { playerRetries++ },
                                    onToggleFullscreen = {},
                                    onOpenInVlc = {},
                                    onSwitchMirror = {},
                                    onClosePlayer = {}
                                )
                            }
                        }
                    }
                }
            )
        }
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("network_error_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("network_error_blocked_label").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("player_network_error_retry_button").performScrollTo()
        composeRule.onNodeWithTag("player_network_error_overlay", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("network_error_retry_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_network_error_retry_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, bannerRetries)
        assertEquals(1, playerRetries)
    }

    private class FakeNetworkReachabilityMonitor(
        initialState: NetworkReachabilityState
    ) : NetworkReachabilityMonitor {
        private val _reachability = MutableStateFlow(initialState)
        override val reachability: StateFlow<NetworkReachabilityState> = _reachability.asStateFlow()

        override fun checkReachabilityNow(): NetworkReachabilityState = _reachability.value
        override fun start() = Unit
        override fun stop() = Unit

        fun setDisconnected(reason: String) {
            _reachability.value = NetworkReachabilityState.Disconnected(reason)
        }

        fun setConnected(transport: String) {
            _reachability.value = NetworkReachabilityState.Connected(transportLabel = transport, isValidated = true)
        }
    }

    private class CountingFakeTvRepository : TvRepository {
        val resolveAttempts = AtomicInteger(0)

        override val favoriteChannelIds: Flow<Set<String>> = flowOf(emptySet())
        override val favoriteMovieIds: Flow<Set<String>> = flowOf(emptySet())
        override val favoriteSeriesIds: Flow<Set<String>> = flowOf(emptySet())
        override val activeChannelId: Flow<String> = flowOf("")
        override val preferredPlayerEngine: Flow<PlayerEngine> = flowOf(PlayerEngine.NEXUS_PLAYER)
        override val selectedLiveGroup: Flow<String> = flowOf("Germany")
        override val customLiveGroups: Flow<Set<String>> = flowOf(emptySet())
        override val backgroundPlaybackEnabled: Flow<Boolean> = flowOf(false)
        override val installationPinUnlocked: Flow<Boolean> = flowOf(true)
        override val cacheSizeLimitMb: Flow<Int> = flowOf(64)
        override val storageCacheTreeUri: Flow<String?> = flowOf(null)
        override val storagePermissionPromptSeen: Flow<Boolean> = flowOf(true)
        override val lastPlayedLiveChannel: Flow<TvChannel?> = flowOf(null)
        override val recentlyWatchedItems: Flow<List<RecentlyWatchedItem>> = flowOf(emptyList())

        override suspend fun getMovieGenres(): List<VodGenreFilter> = emptyList()
        override suspend fun getSeriesGenres(): List<VodGenreFilter> = emptyList()

        override suspend fun fetchLiveChannels(
            group: String?,
            searchQuery: String,
            cursor: String?
        ): Result<KoolPagedResult<TvChannel>> = Result.success(
            KoolPagedResult(emptyList(), null, listOf("Germany"))
        )

        override suspend fun fetchMovies(
            sortOption: VodSortOption,
            genreKey: String?,
            searchQuery: String,
            cursor: String?
        ): Result<KoolPagedResult<VodMovie>> = Result.success(KoolPagedResult(emptyList(), null))

        override suspend fun fetchSeries(
            sortOption: VodSortOption,
            genreKey: String?,
            searchQuery: String,
            cursor: String?
        ): Result<KoolPagedResult<VodSeries>> = Result.success(KoolPagedResult(emptyList(), null))

        override suspend fun fetchMovieDetails(movie: VodMovie): Result<VodMovie> = Result.success(movie)
        override suspend fun fetchSeriesDetails(series: VodSeries): Result<VodSeries> = Result.success(series)
        override suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>> =
            Result.success(emptyList())

        override suspend fun fetchEpisodeSources(
            series: VodSeries,
            season: Int,
            episode: Int
        ): Result<List<StreamSource>> = Result.success(emptyList())

        override suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream> {
            resolveAttempts.incrementAndGet()
            return Result.success(
                PlayableStream(
                    id = channel.id,
                    title = channel.name,
                    subtitle = channel.group,
                    streamUrl = channel.playUrl,
                    badgeText = "LIVE",
                    resolution = "1080p",
                    isLive = true,
                    accentColorHex = channel.accentColorHex
                )
            )
        }

        override suspend fun resolveMovieStream(
            movie: VodMovie,
            preferredSourceUrl: String?,
            preloadedSources: List<StreamSource>?,
            excludedSourceUrls: Set<String>
        ): Result<PlayableStream> {
            resolveAttempts.incrementAndGet()
            return Result.success(
                PlayableStream(
                    id = movie.id,
                    title = movie.title,
                    subtitle = movie.releaseDate,
                    streamUrl = "https://cdn.example.invalid/${movie.id}.mp4",
                    badgeText = "FILM",
                    resolution = "1080p",
                    isLive = false,
                    accentColorHex = 0xFF00E5FFL
                )
            )
        }

        override suspend fun resolveEpisodeStream(
            series: VodSeries,
            season: Int,
            episode: Int,
            episodeTitle: String,
            preferredSourceUrl: String?,
            preloadedSources: List<StreamSource>?,
            excludedSourceUrls: Set<String>
        ): Result<PlayableStream> {
            resolveAttempts.incrementAndGet()
            return Result.success(
                PlayableStream(
                    id = "${series.id}_s${season}_e$episode",
                    title = series.title,
                    subtitle = episodeTitle,
                    streamUrl = "https://cdn.example.invalid/${series.id}.mp4",
                    badgeText = "SERIE",
                    resolution = "1080p",
                    isLive = false,
                    accentColorHex = 0xFF00E5FFL
                )
            )
        }

        override suspend fun scanKoolToPortal(
            liveGroup: String?,
            movieSort: VodSortOption,
            seriesSort: VodSortOption
        ): Result<KoolScanReport> = Result.success(KoolScanReport())

        override suspend fun toggleFavoriteChannel(channelId: String) = Result.success(true)
        override suspend fun toggleFavoriteMovie(movieId: String) = Result.success(true)
        override suspend fun toggleFavoriteSeries(seriesId: String) = Result.success(true)
        override suspend fun setActiveChannel(channelId: String) = Result.success(Unit)
        override suspend fun setPreferredPlayerEngine(engine: PlayerEngine) = Result.success(Unit)
        override suspend fun setSelectedLiveGroup(group: String) = Result.success(Unit)
        override suspend fun addCustomLiveGroup(group: String) = Result.success(Unit)
        override suspend fun removeCustomLiveGroup(group: String) = Result.success(Unit)
        override suspend fun setBackgroundPlaybackEnabled(enabled: Boolean) = Result.success(Unit)
        override suspend fun setInstallationPinUnlocked(unlocked: Boolean) = Result.success(Unit)
        override suspend fun setCacheSizeLimitMb(limitMb: Int) = Result.success(Unit)
        override suspend fun setStorageCacheTreeUri(uriString: String?) = Result.success(Unit)
        override suspend fun setStoragePermissionPromptSeen(seen: Boolean) = Result.success(Unit)
        override suspend fun saveLastPlayedLiveChannel(channel: TvChannel) = Result.success(Unit)
        override suspend fun recordRecentlyWatchedItem(item: RecentlyWatchedItem) = Result.success(Unit)
    }
}
