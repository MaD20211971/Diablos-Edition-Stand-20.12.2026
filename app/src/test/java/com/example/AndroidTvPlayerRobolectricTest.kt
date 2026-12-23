package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.RecentlyWatchedItem
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.domain.repository.TvRepository
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvEffect
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvUiState
import com.example.presentation.KoolTvViewModel
import com.example.ui.theme.KoolTVTheme
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidTvPlayerRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        KoolTvPlaybackEngine.networkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        KoolTvPlaybackEngine.shutdown(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = null
        Dispatchers.resetMain()
    }

    @Test
    fun `manifest declares LEANBACK_LAUNCHER and tv_banner drawable resolves in 16_9 aspect ratio`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pm = context.packageManager

        val leanbackIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            setPackage(context.packageName)
        }
        val resolved = pm.queryIntentActivities(leanbackIntent, 0)
        assertTrue(
            "Expected MainActivity to be resolvable under LEANBACK_LAUNCHER for Android TV Favorites bar",
            resolved.any { it.activityInfo.name == MainActivity::class.java.name }
        )

        val appInfo = pm.getApplicationInfo(context.packageName, 0)
        val activityInfo = pm.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(R.mipmap.ic_launcher, appInfo.icon)
        assertEquals(R.drawable.tv_banner, appInfo.banner)
        assertEquals(R.drawable.tv_banner, activityInfo.banner)

        val bannerBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.tv_banner)
        assertNotNull(bannerBitmap)
        assertTrue(bannerBitmap.width > bannerBitmap.height)
    }

    @Test
    fun `viewmodel on android tv automatically launches stream in fullscreen and clears inspected overlays`() {
        val sampleChannel = TvChannel(
            id = "de_ard",
            number = 1,
            name = "Das Erste HD",
            shortCode = "ARD",
            group = "Germany",
            logoUrl = "",
            playUrl = "https://cdn.example.com/ard.m3u8",
            accentColorHex = 0xFF00E5FF,
            programs = emptyList()
        )
        val sampleMovie = VodMovie(
            id = "mov_1",
            ids = emptyMap(),
            title = "Test Movie",
            originalTitle = "Test Movie",
            releaseDate = "2025-01-01",
            releaseYear = 2025,
            runtimeMinutes = 110,
            rating = "8.0",
            genres = listOf("Action"),
            description = "Test",
            posterUrl = "",
            backdropUrl = "",
            director = "Director",
            cast = "Cast",
            accentColorHex = 0xFF00E5FF
        )
        val resolvedStream = PlayableStream(
            id = "de_ard",
            title = "Das Erste HD",
            subtitle = "Live",
            badgeText = "LIVE",
            isLive = true,
            streamUrl = "https://cdn.example.com/ard.m3u8",
            resolution = "1080p",
            accentColorHex = 0xFF00E5FF
        )

        val fakeRepo = object : TvRepository {
            override val favoriteChannelIds: Flow<Set<String>> = flowOf(emptySet())
            override val favoriteMovieIds: Flow<Set<String>> = flowOf(emptySet())
            override val favoriteSeriesIds: Flow<Set<String>> = flowOf(emptySet())
            override val activeChannelId: Flow<String> = flowOf("")
            override val preferredPlayerEngine: Flow<PlayerEngine> = flowOf(PlayerEngine.NEXUS_PLAYER)
            override val selectedLiveGroup: Flow<String> = flowOf("Germany")
            override val customLiveGroups: Flow<Set<String>> = flowOf(emptySet())
            override val backgroundPlaybackEnabled: Flow<Boolean> = flowOf(true)
            override val installationPinUnlocked: Flow<Boolean> = flowOf(true)
            override val cacheSizeLimitMb: Flow<Int> = flowOf(256)
            override val storageCacheTreeUri: Flow<String?> = flowOf(null)
            override val storagePermissionPromptSeen: Flow<Boolean> = flowOf(true)
            override val lastPlayedLiveChannel: Flow<TvChannel?> = flowOf(null)
            override val recentlyWatchedItems: Flow<List<RecentlyWatchedItem>> = flowOf(emptyList())
            override suspend fun getMovieGenres(): List<VodGenreFilter> = emptyList()
            override suspend fun getSeriesGenres(): List<VodGenreFilter> = emptyList()
            override suspend fun fetchLiveChannels(group: String?, searchQuery: String, cursor: String?): Result<KoolPagedResult<TvChannel>> =
                Result.success(KoolPagedResult(listOf(sampleChannel), null, listOf("Germany")))
            override suspend fun fetchMovies(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?): Result<KoolPagedResult<VodMovie>> =
                Result.success(KoolPagedResult(emptyList(), null))
            override suspend fun fetchSeries(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?): Result<KoolPagedResult<VodSeries>> =
                Result.success(KoolPagedResult(emptyList(), null))
            override suspend fun fetchMovieDetails(movie: VodMovie): Result<VodMovie> = Result.success(movie)
            override suspend fun fetchSeriesDetails(series: VodSeries): Result<VodSeries> = Result.success(series)
            override suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>> = Result.success(emptyList())
            override suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int): Result<List<StreamSource>> = Result.success(emptyList())
            override suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream> = Result.success(resolvedStream)
            override suspend fun resolveMovieStream(movie: VodMovie, preferredSourceUrl: String?, preloadedSources: List<StreamSource>?, excludedSourceUrls: Set<String>): Result<PlayableStream> = Result.failure(IOException("unused"))
            override suspend fun resolveEpisodeStream(series: VodSeries, season: Int, episode: Int, episodeTitle: String, preferredSourceUrl: String?, preloadedSources: List<StreamSource>?, excludedSourceUrls: Set<String>): Result<PlayableStream> = Result.failure(IOException("unused"))
            override suspend fun clearVodCatalogCache() {}
            override suspend fun scanKoolToPortal(liveGroup: String?, movieSort: VodSortOption, seriesSort: VodSortOption): Result<KoolScanReport> = Result.success(KoolScanReport())
            override suspend fun toggleFavoriteChannel(channelId: String): Result<Boolean> = Result.success(true)
            override suspend fun toggleFavoriteMovie(movieId: String): Result<Boolean> = Result.success(true)
            override suspend fun toggleFavoriteSeries(seriesId: String): Result<Boolean> = Result.success(true)
            override suspend fun setActiveChannel(channelId: String): Result<Unit> = Result.success(Unit)
            override suspend fun saveLastPlayedLiveChannel(channel: TvChannel): Result<Unit> = Result.success(Unit)
            override suspend fun recordRecentlyWatchedItem(item: RecentlyWatchedItem): Result<Unit> = Result.success(Unit)
            override suspend fun setPreferredPlayerEngine(engine: PlayerEngine): Result<Unit> = Result.success(Unit)
            override suspend fun setSelectedLiveGroup(group: String): Result<Unit> = Result.success(Unit)
            override suspend fun addCustomLiveGroup(group: String): Result<Unit> = Result.success(Unit)
            override suspend fun removeCustomLiveGroup(group: String): Result<Unit> = Result.success(Unit)
            override suspend fun setBackgroundPlaybackEnabled(enabled: Boolean): Result<Unit> = Result.success(Unit)
            override suspend fun setInstallationPinUnlocked(unlocked: Boolean): Result<Unit> = Result.success(Unit)
            override suspend fun setCacheSizeLimitMb(limitMb: Int): Result<Unit> = Result.success(Unit)
            override suspend fun setStorageCacheTreeUri(uriString: String?): Result<Unit> = Result.success(Unit)
            override suspend fun setStoragePermissionPromptSeen(seen: Boolean): Result<Unit> = Result.success(Unit)
        }

        runBlocking {
            val tvVm = KoolTvViewModel(repository = fakeRepo, isTvDevice = true)
            tvVm.onIntent(KoolTvIntent.OpenChannelProgramSheet(sampleChannel.id))
            tvVm.onIntent(KoolTvIntent.OpenMovieDetailSheet(sampleMovie))
            tvVm.onIntent(KoolTvIntent.PlayChannel(sampleChannel, PlayerEngine.NEXUS_PLAYER))

            var waited = 0
            while (tvVm.uiState.value.activeStream == null && waited < 40) {
                ShadowLooper.idleMainLooper()
                kotlinx.coroutines.delay(20L)
                waited++
            }

            val state = tvVm.uiState.value
            assertNotNull(state.activeStream)
            assertTrue("Expected TV playback to automatically launch in fullscreen", state.isPlayerFullscreen)
            assertNull("Expected inspected channel sheet to be dismissed on TV playback start", state.inspectedChannel)
            assertNull("Expected inspected movie sheet to be dismissed on TV playback start", state.inspectedMovie)

            tvVm.onIntent(KoolTvIntent.SetPlayerFullscreen(false))
            assertFalse(tvVm.uiState.value.isPlayerFullscreen)
        }
    }

    @Test
    fun `tv root screen renders exclusive fullscreen without overlapping scaffold and switches to compact mini player when exiting fullscreen`() {
        val stream = PlayableStream(
            id = "de_zdf",
            title = "ZDF HD",
            subtitle = "heute",
            badgeText = "LIVE",
            isLive = true,
            streamUrl = "https://cdn.example.com/zdf.m3u8",
            resolution = "1080p",
            accentColorHex = 0xFF00E5FF
        )
        val channel = TvChannel(
            id = "de_zdf",
            number = 2,
            name = "ZDF HD",
            shortCode = "ZDF",
            group = "Germany",
            logoUrl = "",
            playUrl = "https://cdn.example.com/zdf.m3u8",
            accentColorHex = 0xFF00E5FF,
            programs = emptyList()
        )
        val scheduleItem = ChannelWithSchedule(
            channel = channel,
            currentProgram = null,
            nextProgram = null,
            liveProgress = 0f,
            remainingLiveMinutes = 0,
            isFavorite = false
        )
        val baseState = KoolTvUiState(
            isInstallationPinUnlocked = true,
            isLoadingLive = false,
            isLoadingMovies = false,
            isLoadingSeries = false,
            guideItems = listOf(scheduleItem),
            allChannels = listOf(channel),
            activeStream = stream,
            isPlayerFullscreen = true,
            backgroundPlaybackEnabled = false,
            storagePermissionPromptSeen = true
        )
        val effects = MutableSharedFlow<KoolTvEffect>()

        var currentFullscreen by mutableStateOf(true)
        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.size(960.dp, 540.dp)) {
                    KoolTvRootScreen(
                        uiState = baseState.copy(isPlayerFullscreen = currentFullscreen),
                        effects = effects,
                        onIntent = {},
                        isTvDevice = true
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        // Exclusive top-level TV fullscreen: player occupies whole viewport; NavigationRail, bottom bar, and channel list must not exist.
        composeRule.onNodeWithTag("tv_fullscreen_player_container", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("navigation_rail", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("bottom_navigation_bar", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("channel_program_list", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Exit fullscreen -> non-overlapping compact TV mini-player (~126dp) + NavigationRail + channel list below
        currentFullscreen = false
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("tv_fullscreen_player_container", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("navigation_rail", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("channel_program_list", useUnmergedTree = true).assertIsDisplayed()

        val dockBounds = composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val listBounds = composeRule.onNodeWithTag("channel_program_list", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected compact TV mini-player (bottom=${dockBounds.bottom}) not to overlap channel list (top=${listBounds.top})",
            dockBounds.bottom <= listBounds.top + 2f
        )
    }
}
