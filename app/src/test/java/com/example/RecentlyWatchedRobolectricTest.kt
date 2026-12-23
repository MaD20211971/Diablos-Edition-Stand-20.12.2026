package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.TvRepositoryImpl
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
import com.example.domain.repository.TvRepository
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvViewModel
import com.example.ui.components.RecentlyWatchedSection
import com.example.ui.theme.KoolTVTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecentlyWatchedRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `repository persists up to 5 deduplicated recently watched channels and movies`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = TvRepositoryImpl(context)

        val ch1 = sampleChannel("ch1", "Das Erste")
        val ch2 = sampleChannel("ch2", "ZDF")
        val m1 = sampleMovie("m1", "Inception")
        val m2 = sampleMovie("m2", "Interstellar")
        val m3 = sampleMovie("m3", "Arrival")
        val m4 = sampleMovie("m4", "Dune")

        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.LiveChannelEntry(ch1, 100L)).getOrThrow()
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.MovieEntry(m1, "https://cdn.invalid/m1.mp4", 200L)).getOrThrow()
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.LiveChannelEntry(ch2, 300L)).getOrThrow()
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.MovieEntry(m2, null, 400L)).getOrThrow()
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.MovieEntry(m3, null, 500L)).getOrThrow()
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.MovieEntry(m4, null, 600L)).getOrThrow()
        // Re-watch ch2 -> moves back to front without duplicating
        repo.recordRecentlyWatchedItem(RecentlyWatchedItem.LiveChannelEntry(ch2, 700L)).getOrThrow()

        val saved = repo.recentlyWatchedItems.first()
        assertEquals(5, saved.size)
        assertEquals(
            listOf("channel:ch2", "movie:m4", "movie:m3", "movie:m2", "movie:m1"),
            saved.map { it.historyKey }
        )
        assertEquals("https://cdn.invalid/m1.mp4", (saved[4] as RecentlyWatchedItem.MovieEntry).preferredSourceUrl)
    }

    @Test
    fun `viewmodel records watched TV channels and movies and jumps back via PlayRecentlyWatched`() = runBlocking {
        val fakeRepo = HistoryFakeTvRepository()
        val viewModel = KoolTvViewModel(repository = fakeRepo)
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.uiState.collect {}
        }
        try {
            testDispatcher.scheduler.advanceUntilIdle()

            val ch1 = sampleChannel("ch1", "ARD HD")
            val m1 = sampleMovie("m1", "Blade Runner")
            val ch2 = sampleChannel("ch2", "ARTE HD")

            viewModel.onIntent(KoolTvIntent.PlayChannel(ch1, PlayerEngine.NEXUS_PLAYER))
            viewModel.onIntent(KoolTvIntent.PlayMovie(m1, preferredSourceUrl = "https://mirror.invalid/br", targetEngine = PlayerEngine.NEXUS_PLAYER))
            viewModel.onIntent(KoolTvIntent.PlayChannel(ch2, PlayerEngine.NEXUS_PLAYER))
            testDispatcher.scheduler.advanceUntilIdle()

            val history = viewModel.uiState.value.recentlyWatchedItems
            assertEquals(listOf("channel:ch2", "movie:m1", "channel:ch1"), history.map { it.historyKey })

            // Jump back to Blade Runner from Recently Watched
            val movieEntry = history[1]
            viewModel.onIntent(KoolTvIntent.PlayRecentlyWatched(movieEntry, PlayerEngine.NEXUS_PLAYER))
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals("Blade Runner", viewModel.uiState.value.activeStream?.title)
            assertEquals("movie:m1", viewModel.uiState.value.recentlyWatchedItems.first().historyKey)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `recently watched section renders up to 5 cards and dispatches selection`() {
        val items = listOf(
            RecentlyWatchedItem.LiveChannelEntry(sampleChannel("c1", "Das Erste"), 5L),
            RecentlyWatchedItem.MovieEntry(sampleMovie("m1", "Dune"), null, 4L),
            RecentlyWatchedItem.LiveChannelEntry(sampleChannel("c2", "ZDF"), 3L),
            RecentlyWatchedItem.MovieEntry(sampleMovie("m2", "Tenet"), null, 2L),
            RecentlyWatchedItem.LiveChannelEntry(sampleChannel("c3", "ARTE"), 1L)
        )
        var clicked: RecentlyWatchedItem? = null

        composeRule.activity.runOnUiThread {
            composeRule.activity.setContentView(
                ComposeView(composeRule.activity).apply {
                    setContent {
                        KoolTVTheme {
                            RecentlyWatchedSection(
                                items = items,
                                activeStreamId = "c1",
                                onSelectItem = { clicked = it }
                            )
                        }
                    }
                }
            )
        }
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("recently_watched_section").assertIsDisplayed()
        composeRule.onNodeWithTag("recently_watched_card_channel:c1").assertIsDisplayed()
        composeRule.onNodeWithTag("recently_watched_card_movie:m1").performClick()
        composeRule.waitForIdle()

        assertTrue(clicked is RecentlyWatchedItem.MovieEntry)
        assertEquals("Dune", clicked?.title)
    }

    private fun sampleChannel(id: String, name: String) = TvChannel(
        id = id,
        number = 1,
        name = name,
        shortCode = name.take(3).uppercase(),
        group = "Germany",
        logoUrl = "",
        playUrl = "https://live.invalid/$id.m3u8",
        accentColorHex = 0xFF00E5FFL,
        programs = emptyList()
    )

    private fun sampleMovie(id: String, title: String) = VodMovie(
        id = id,
        ids = mapOf("tmdb" to id.filter { it.isDigit() }.ifEmpty { "1" }),
        title = title,
        originalTitle = title,
        releaseDate = "2024-01-01",
        releaseYear = 2024,
        runtimeMinutes = 120,
        rating = "8.2",
        genres = listOf("Sci-Fi"),
        description = "",
        posterUrl = "",
        backdropUrl = "",
        director = "",
        cast = "",
        accentColorHex = 0xFF00E5FFL
    )

    private class HistoryFakeTvRepository : TvRepository {
        private val historyFlow = MutableStateFlow<List<RecentlyWatchedItem>>(emptyList())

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
        override val recentlyWatchedItems: Flow<List<RecentlyWatchedItem>> = historyFlow

        override suspend fun getMovieGenres(): List<VodGenreFilter> = emptyList()
        override suspend fun getSeriesGenres(): List<VodGenreFilter> = emptyList()

        override suspend fun fetchLiveChannels(group: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<TvChannel>(emptyList(), null, listOf("Germany")))

        override suspend fun fetchMovies(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<VodMovie>(emptyList(), null))

        override suspend fun fetchSeries(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<VodSeries>(emptyList(), null))

        override suspend fun fetchMovieDetails(movie: VodMovie) = Result.success(movie)
        override suspend fun fetchSeriesDetails(series: VodSeries) = Result.success(series)
        override suspend fun fetchMovieSources(movie: VodMovie) = Result.success(emptyList<StreamSource>())
        override suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int) =
            Result.success(emptyList<StreamSource>())

        override suspend fun resolveLiveChannelStream(channel: TvChannel) = Result.success(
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

        override suspend fun resolveMovieStream(
            movie: VodMovie,
            preferredSourceUrl: String?,
            preloadedSources: List<StreamSource>?,
            excludedSourceUrls: Set<String>
        ) = Result.success(
            PlayableStream(
                id = movie.id,
                title = movie.title,
                subtitle = movie.releaseDate,
                streamUrl = preferredSourceUrl ?: "https://cdn.invalid/${movie.id}.mp4",
                badgeText = "FILM",
                resolution = "1080p",
                isLive = false,
                accentColorHex = movie.accentColorHex,
                activeSourceUrl = preferredSourceUrl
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
        ) = Result.failure<PlayableStream>(IllegalStateException("unused"))

        override suspend fun scanKoolToPortal(
            liveGroup: String?,
            movieSort: VodSortOption,
            seriesSort: VodSortOption
        ) = Result.success(KoolScanReport())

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

        override suspend fun recordRecentlyWatchedItem(item: RecentlyWatchedItem): Result<Unit> {
            val updated = buildList {
                add(item)
                for (entry in historyFlow.value) {
                    if (entry.historyKey != item.historyKey) add(entry)
                    if (size >= RecentlyWatchedItem.MAX_HISTORY_ITEMS) break
                }
            }
            historyFlow.value = updated
            return Result.success(Unit)
        }
    }
}
