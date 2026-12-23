package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.NavigationTab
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
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.domain.repository.TvRepository
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvViewModel
import com.example.ui.theme.KoolTVTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
class PlayerBrowseOverlayRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = UnconfinedTestDispatcher()

    private val channel1 = TvChannel(
        id = "ch_1",
        number = 1,
        name = "Das Erste HD",
        shortCode = "ARD",
        group = "Germany",
        logoUrl = "",
        playUrl = "https://cdn.example.com/1.m3u8",
        accentColorHex = 0xFF00E5FF,
        programs = emptyList()
    )

    private val channel2 = TvChannel(
        id = "ch_2",
        number = 2,
        name = "ZDF HD",
        shortCode = "ZDF",
        group = "Germany",
        logoUrl = "",
        playUrl = "https://cdn.example.com/2.m3u8",
        accentColorHex = 0xFFFFB300,
        programs = emptyList()
    )

    private val sampleMovie = VodMovie(
        id = "mov_1",
        ids = emptyMap(),
        title = "Berlin Express",
        originalTitle = "Berlin Express",
        releaseDate = "2025-03-01",
        releaseYear = 2025,
        runtimeMinutes = 112,
        rating = "8.0",
        genres = listOf("Thriller"),
        description = "Thriller in Berlin",
        posterUrl = "",
        backdropUrl = "",
        director = "Regie",
        cast = "Cast",
        accentColorHex = 0xFF00E5FF
    )

    private val sampleSeries = VodSeries(
        id = "ser_1",
        ids = emptyMap(),
        title = "Nordsee Akte",
        originalTitle = "North Sea File",
        releaseDate = "2025-01-15",
        rating = "8.4",
        genres = listOf("Krimi"),
        description = "Krimiserie",
        posterUrl = "",
        backdropUrl = "",
        accentColorHex = 0xFF00E5FF,
        episodes = listOf(
            SeriesEpisode(
                id = "ep_1",
                seriesId = "ser_1",
                seasonNumber = 1,
                episodeNumber = 1,
                title = "Folge 1",
                releaseDate = "2025-01-15",
                posterUrl = ""
            )
        ),
        isDetailsLoaded = true
    )

    private fun createFakeRepository(): TvRepository = object : TvRepository {
        override val favoriteChannelIds: Flow<Set<String>> = flowOf(emptySet())
        override val favoriteMovieIds: Flow<Set<String>> = flowOf(emptySet())
        override val favoriteSeriesIds: Flow<Set<String>> = flowOf(emptySet())
        override val activeChannelId: Flow<String> = flowOf("")
        override val preferredPlayerEngine: Flow<PlayerEngine> = flowOf(PlayerEngine.NEXUS_PLAYER)
        override val selectedLiveGroup: Flow<String> = flowOf("Germany")
        override val customLiveGroups: Flow<Set<String>> = flowOf(emptySet())
        override val backgroundPlaybackEnabled: Flow<Boolean> = flowOf(false)
        override val installationPinUnlocked: Flow<Boolean> = flowOf(true)
        override val cacheSizeLimitMb: Flow<Int> = flowOf(256)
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
        ): Result<KoolPagedResult<TvChannel>> =
            Result.success(KoolPagedResult(listOf(channel1, channel2), null, listOf("Germany")))

        override suspend fun fetchMovies(
            sortOption: VodSortOption,
            genreKey: String?,
            searchQuery: String,
            cursor: String?
        ): Result<KoolPagedResult<VodMovie>> =
            Result.success(KoolPagedResult(listOf(sampleMovie), null))

        override suspend fun fetchSeries(
            sortOption: VodSortOption,
            genreKey: String?,
            searchQuery: String,
            cursor: String?
        ): Result<KoolPagedResult<VodSeries>> =
            Result.success(KoolPagedResult(listOf(sampleSeries), null))

        override suspend fun fetchMovieDetails(movie: VodMovie): Result<VodMovie> = Result.success(movie)
        override suspend fun fetchSeriesDetails(series: VodSeries): Result<VodSeries> = Result.success(series)
        override suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>> = Result.success(emptyList())
        override suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int): Result<List<StreamSource>> =
            Result.success(emptyList())

        override suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream> =
            Result.success(
                PlayableStream(
                    id = channel.id,
                    title = channel.name,
                    subtitle = "Live",
                    badgeText = "LIVE",
                    isLive = true,
                    streamUrl = channel.playUrl,
                    resolution = "1080p",
                    accentColorHex = channel.accentColorHex
                )
            )

        override suspend fun resolveMovieStream(
            movie: VodMovie,
            preferredSourceUrl: String?,
            preloadedSources: List<StreamSource>?,
            excludedSourceUrls: Set<String>
        ): Result<PlayableStream> =
            Result.success(
                PlayableStream(
                    id = movie.id,
                    title = movie.title,
                    subtitle = "Film",
                    badgeText = "FILM",
                    isLive = false,
                    streamUrl = "https://cdn.example.com/movie.mp4",
                    resolution = "1080p",
                    accentColorHex = movie.accentColorHex
                )
            )

        override suspend fun resolveEpisodeStream(
            series: VodSeries,
            season: Int,
            episode: Int,
            episodeTitle: String,
            preferredSourceUrl: String?,
            preloadedSources: List<StreamSource>?,
            excludedSourceUrls: Set<String>
        ): Result<PlayableStream> =
            Result.success(
                PlayableStream(
                    id = "${series.id}_s${season}_e$episode",
                    title = "${series.title} S01E01",
                    subtitle = episodeTitle,
                    badgeText = "SERIE",
                    isLive = false,
                    streamUrl = "https://cdn.example.com/ep1.mp4",
                    resolution = "1080p",
                    accentColorHex = series.accentColorHex
                )
            )

        override suspend fun clearVodCatalogCache() {}
        override suspend fun scanKoolToPortal(
            liveGroup: String?,
            movieSort: VodSortOption,
            seriesSort: VodSortOption
        ): Result<KoolScanReport> = Result.success(KoolScanReport())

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
    fun `viewmodel opens overlay window for all tabs while player is docked and auto closes on channel movie or series selection`() = runBlocking {
        val vm = KoolTvViewModel(repository = createFakeRepository(), isTvDevice = false)

        // When no player is active, clicking a tab navigates inline without opening an overlay window
        vm.onIntent(KoolTvIntent.SelectTab(NavigationTab.MOVIES))
        assertNull(vm.uiState.value.browseOverlayTab)

        // Start playback in docked window
        vm.onIntent(KoolTvIntent.PlayChannel(channel1, PlayerEngine.NEXUS_PLAYER))
        var waited = 0
        while (vm.uiState.value.activeStream == null && waited < 40) {
            ShadowLooper.idleMainLooper()
            delay(20L)
            waited++
        }
        assertNotNull(vm.uiState.value.activeStream)
        assertEquals(false, vm.uiState.value.isPlayerFullscreen)
        assertNull(vm.uiState.value.browseOverlayTab)

        // Every navigation tab opens in the overlay window while player runs in docked window
        for (tab in NavigationTab.entries) {
            vm.onIntent(KoolTvIntent.SelectTab(tab))
            assertEquals("Expected overlay window for tab $tab", tab, vm.uiState.value.browseOverlayTab)
        }

        // Manual close via X dismisses window without stopping player
        vm.onIntent(KoolTvIntent.DismissBrowseOverlay)
        assertNull(vm.uiState.value.browseOverlayTab)
        assertNotNull(vm.uiState.value.activeStream)

        // Selecting a new live channel closes the overlay window automatically
        vm.onIntent(KoolTvIntent.SelectTab(NavigationTab.LIVE_TV))
        assertEquals(NavigationTab.LIVE_TV, vm.uiState.value.browseOverlayTab)
        vm.onIntent(KoolTvIntent.PlayChannel(channel2, PlayerEngine.NEXUS_PLAYER))
        waited = 0
        while (vm.uiState.value.activeStream?.id != channel2.id && waited < 40) {
            ShadowLooper.idleMainLooper()
            delay(20L)
            waited++
        }
        assertNull(vm.uiState.value.browseOverlayTab)
        assertEquals(channel2.id, vm.uiState.value.activeStream?.id)

        // Selecting a new movie closes the overlay window automatically
        vm.onIntent(KoolTvIntent.SelectTab(NavigationTab.MOVIES))
        assertEquals(NavigationTab.MOVIES, vm.uiState.value.browseOverlayTab)
        vm.onIntent(KoolTvIntent.PlayMovie(sampleMovie, targetEngine = PlayerEngine.NEXUS_PLAYER))
        waited = 0
        while (vm.uiState.value.activeStream?.id != sampleMovie.id && waited < 40) {
            ShadowLooper.idleMainLooper()
            delay(20L)
            waited++
        }
        assertNull(vm.uiState.value.browseOverlayTab)
        assertEquals(sampleMovie.id, vm.uiState.value.activeStream?.id)

        // Selecting a series episode closes the overlay window automatically
        vm.onIntent(KoolTvIntent.SelectTab(NavigationTab.SERIES))
        assertEquals(NavigationTab.SERIES, vm.uiState.value.browseOverlayTab)
        vm.onIntent(
            KoolTvIntent.PlayEpisode(
                series = sampleSeries,
                episode = sampleSeries.episodes.first(),
                targetEngine = PlayerEngine.NEXUS_PLAYER
            )
        )
        waited = 0
        while (vm.uiState.value.activeStream?.id != "ser_1_s1_e1" && waited < 40) {
            ShadowLooper.idleMainLooper()
            delay(20L)
            waited++
        }
        assertNull(vm.uiState.value.browseOverlayTab)
        assertEquals("ser_1_s1_e1", vm.uiState.value.activeStream?.id)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w390dp-h844dp-port-mdpi")
    fun `phone docked player opens overlay window with top right X button and auto closes on movie click`() {
        val vm = KoolTvViewModel(repository = createFakeRepository(), isTvDevice = false)
        vm.onIntent(KoolTvIntent.PlayChannel(channel1, PlayerEngine.NEXUS_PLAYER))

        composeRule.setContent {
            val state by vm.uiState.collectAsStateWithLifecycle()
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    KoolTvRootScreen(
                        uiState = state,
                        effects = vm.effects,
                        onIntent = vm::onIntent,
                        isTvDevice = false
                    )
                }
            }
        }

        var waited = 0
        while (vm.uiState.value.activeStream == null && waited < 40) {
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            waited++
        }

        composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("player_browse_overlay_window", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Click Movies tab while player runs in docked window
        composeRule.onNodeWithTag("nav_tab_movies", useUnmergedTree = true).performClick()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("player_browse_overlay_window", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("browse_overlay_close_button", useUnmergedTree = true).assertIsDisplayed()

        // Verify X close button is positioned in the top-right corner of the overlay window
        val windowBounds = composeRule.onNodeWithTag("player_browse_overlay_window", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val closeBounds = composeRule.onNodeWithTag("browse_overlay_close_button", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected close X on right side (close.left=${closeBounds.left}, window.centerX=${(windowBounds.left + windowBounds.right) / 2f})",
            closeBounds.left > (windowBounds.left + windowBounds.right) / 2f
        )
        assertTrue(
            "Expected close X near top of window (close.top=${closeBounds.top}, window.top=${windowBounds.top})",
            closeBounds.top - windowBounds.top < 120f
        )

        // Close with X button -> window disappears, player stays running
        composeRule.onNodeWithTag("browse_overlay_close_button", useUnmergedTree = true).performClick()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("player_browse_overlay_window", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true).assertIsDisplayed()

        // Re-open Movies overlay and select a movie -> overlay auto-closes and playback switches
        composeRule.onNodeWithTag("nav_tab_movies", useUnmergedTree = true).performClick()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_browse_overlay_window", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("play_movie_nexus_mov_1", useUnmergedTree = true).performClick()
        waited = 0
        while (vm.uiState.value.activeStream?.id != sampleMovie.id && waited < 40) {
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            waited++
        }

        assertEquals(0, composeRule.onAllNodesWithTag("player_browse_overlay_window", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(sampleMovie.id, vm.uiState.value.activeStream?.id)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h720dp-land-mdpi")
    fun `android tv docked mini player opens overlay window from navigation rail and closes via X`() {
        val vm = KoolTvViewModel(repository = createFakeRepository(), isTvDevice = true)
        vm.onIntent(KoolTvIntent.PlayChannel(channel1, PlayerEngine.NEXUS_PLAYER))

        var waited = 0
        while (vm.uiState.value.activeStream == null && waited < 40) {
            ShadowLooper.idleMainLooper()
            waited++
        }
        // Exit TV fullscreen into docked window
        vm.onIntent(KoolTvIntent.SetPlayerFullscreen(false))

        composeRule.setContent {
            val state by vm.uiState.collectAsStateWithLifecycle()
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    KoolTvRootScreen(
                        uiState = state,
                        effects = vm.effects,
                        onIntent = vm::onIntent,
                        isTvDevice = true
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        // Click Settings ("Optionen") in NavigationRail while mini-player runs in window
        composeRule.onNodeWithTag("rail_tab_settings", useUnmergedTree = true).performClick()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("player_browse_overlay_window", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("browse_overlay_close_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screen_list", useUnmergedTree = true).assertIsDisplayed()

        // Close via X -> returns to mini-player + navigation rail
        composeRule.onNodeWithTag("browse_overlay_close_button", useUnmergedTree = true).performClick()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("player_browse_overlay_window", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("nexus_player_dock", useUnmergedTree = true).assertIsDisplayed()
    }
}
