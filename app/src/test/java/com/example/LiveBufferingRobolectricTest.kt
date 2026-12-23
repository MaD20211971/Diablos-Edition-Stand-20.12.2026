package com.example

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import com.example.data.cache.NexusMediaCacheManager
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
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.domain.repository.TvRepository
import com.example.player.AsyncReadAheadInputStream
import com.example.player.KoolTvPlaybackEngine
import com.example.player.LiveBufferProfile
import com.example.player.PooledOkHttpStreamDataSource
import com.example.player.ResilientLiveLoadErrorHandlingPolicy
import com.example.player.SelectiveCacheRoutingDataSource
import com.example.player.isPlaylistOrManifestUri
import com.example.presentation.KoolTvViewModel
import com.example.ui.components.NexusPlayerDock
import com.example.ui.theme.KoolTVTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveBufferingRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Application>()
        NexusMediaCacheManager.clearAllCache(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        KoolTvPlaybackEngine.shutdown(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = null
        NexusMediaCacheManager.clearAllCache(context)
        Dispatchers.resetMain()
    }

    @Test
    fun `buffer profile scales dynamically from 0 MB to 512 MB and caps RAM safely on low memory devices`() {
        val offProfile = LiveBufferProfile.forCacheLimit(cacheLimitMb = 0, deviceMemoryClassMb = 512)
        assertEquals(0L, offProfile.diskCacheBytes)
        assertEquals(45_000, offProfile.maxBufferMs)
        assertEquals(0, offProfile.backBufferDurationMs)
        assertFalse(offProfile.prioritizeTimeOverSizeThresholds)

        val midProfile = LiveBufferProfile.forCacheLimit(cacheLimitMb = 128, deviceMemoryClassMb = 512)
        assertEquals(128L * 1024L * 1024L, midProfile.diskCacheBytes)
        assertEquals(75_000, midProfile.minBufferMs)
        assertEquals(150_000, midProfile.maxBufferMs)
        assertTrue(midProfile.prioritizeTimeOverSizeThresholds)
        assertEquals(18_000L, midProfile.liveTargetOffsetMs)

        val defaultProfile = LiveBufferProfile.forCacheLimit(cacheLimitMb = 256, deviceMemoryClassMb = 512)
        assertEquals(256L * 1024L * 1024L, defaultProfile.diskCacheBytes)
        assertEquals(105_000, defaultProfile.minBufferMs)
        assertEquals(210_000, defaultProfile.maxBufferMs)
        assertEquals(4_000, defaultProfile.bufferForPlaybackMs)
        assertEquals(5_500, defaultProfile.bufferForPlaybackAfterRebufferMs)
        assertEquals(10_000, defaultProfile.backBufferDurationMs)
        assertFalse(defaultProfile.retainBackBufferFromKeyframe)
        assertTrue(defaultProfile.prioritizeTimeOverSizeThresholds)
        assertEquals(22_000L, defaultProfile.liveTargetOffsetMs)
        assertEquals(176 * 1024 * 1024, defaultProfile.targetRamBufferBytes)

        val ultraProfile = LiveBufferProfile.forCacheLimit(cacheLimitMb = 512, deviceMemoryClassMb = 512)
        assertEquals(512L * 1024L * 1024L, ultraProfile.diskCacheBytes)
        assertEquals(135_000, ultraProfile.minBufferMs)
        assertEquals(270_000, ultraProfile.maxBufferMs)
        assertEquals(26_000L, ultraProfile.liveTargetOffsetMs)
        assertEquals(1.02f, LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED)

        val lowMemProfile = LiveBufferProfile.forCacheLimit(cacheLimitMb = 256, deviceMemoryClassMb = 128)
        assertEquals(256L * 1024L * 1024L, lowMemProfile.diskCacheBytes)
        assertTrue(lowMemProfile.targetRamBufferBytes <= 46 * 1024 * 1024)
        assertTrue(lowMemProfile.prioritizeTimeOverSizeThresholds)
        assertEquals(55_000, lowMemProfile.minBufferMs)
        assertEquals(115_000, lowMemProfile.maxBufferMs)
        assertTrue(lowMemProfile.minBufferMs >= lowMemProfile.bufferForPlaybackAfterRebufferMs)
        assertTrue(lowMemProfile.maxBufferMs >= lowMemProfile.minBufferMs)
    }

    @Test
    fun `manifest detector bypasses playlists and infinite root ts streams while allowing finite hls segments`() {
        val rootLiveUrl = "https://kool.to/play/ard-hd"
        assertTrue(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/index.m3u8?token=123"), rootLiveUrl, true))
        assertTrue(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/stream.mpd"), rootLiveUrl, true))
        assertTrue(isPlaylistOrManifestUri(Uri.parse(rootLiveUrl), rootLiveUrl, true))

        val rootContinuousTsUrl = "https://cdn.example.com/live/sky_sport_continuous.ts"
        assertTrue(isPlaylistOrManifestUri(Uri.parse(rootContinuousTsUrl), rootContinuousTsUrl, true))

        assertFalse(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/seg_001.ts?token=abc"), rootLiveUrl, true))
        assertFalse(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/chunk_002.m4s"), rootLiveUrl, true))
        assertFalse(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/audio_003.aac"), rootLiveUrl, true))
        assertFalse(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/live/enc.key"), rootLiveUrl, true))
        assertFalse(isPlaylistOrManifestUri(Uri.parse("https://cdn.example.com/vod/movie.mp4"), rootLiveUrl, false))
    }

    @Test
    fun `selective cache routing caches live hls segments to SimpleCache while bypassing m3u8 manifests`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cache = NexusMediaCacheManager.getOrCreateSimpleCache(context, 256)
        assertTrue(cache != null)

        val manifestPayload = "#EXTM3U\n#EXTINF:6.0,\nseg_1.ts\n".toByteArray()
        val segmentPayload = ByteArray(256 * 1024) { (it % 127).toByte() }
        val upstreamFactory = DataSource.Factory {
            FakeInMemoryDataSource(
                mapOf(
                    "https://live.example.com/channel.m3u8" to manifestPayload,
                    "https://live.example.com/seg_1.ts" to segmentPayload,
                    "https://live.example.com/seg_2.m4s" to segmentPayload
                )
            )
        }

        val routingSource = SelectiveCacheRoutingDataSource(
            upstreamFactory = upstreamFactory,
            cacheFactoryProvider = {
                CacheDataSource.Factory()
                    .setCache(requireNotNull(cache))
                    .setUpstreamDataSourceFactory(upstreamFactory)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            },
            activeRootUrlProvider = { "https://live.example.com/channel.m3u8" },
            isLiveStreamProvider = { true }
        )

        readFully(routingSource, Uri.parse("https://live.example.com/channel.m3u8"))
        assertEquals(0L, cache?.cacheSpace ?: -1L)

        readFully(routingSource, Uri.parse("https://live.example.com/seg_1.ts"))
        readFully(routingSource, Uri.parse("https://live.example.com/seg_2.m4s"))

        val cachedBytes = cache?.cacheSpace ?: 0L
        assertTrue(
            "Expected live segments to be written into 256 MB SimpleCache, actual=$cachedBytes",
            cachedBytes >= segmentPayload.size * 2L
        )
        assertTrue(NexusMediaCacheManager.getCurrentCacheUsageBytes(context) >= cachedBytes)
    }

    @Test
    fun `pooled okhttp data source streams segments with 2 MB async read-ahead and supports range offsets`() {
        val fullPayload = ByteArray(200 * 1024) { (it % 251).toByte() }
        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val rangeHeader = req.header("Range")
                if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                    val start = rangeHeader.removePrefix("bytes=").substringBefore('-').toInt()
                    val slice = fullPayload.copyOfRange(start, fullPayload.size)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Range", "bytes $start-${fullPayload.size - 1}/${fullPayload.size}")
                        .body(slice.toResponseBody("video/mp2t".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fullPayload.toResponseBody("video/mp2t".toMediaType()))
                        .build()
                }
            }
            .build()

        val ds = PooledOkHttpStreamDataSource.Factory(mockOkHttp)
            .setUserAgent("MediaHubMX/2")
            .createDataSource()

        val offsetStart = 50 * 1024L
        val openLen = ds.open(
            DataSpec.Builder()
                .setUri(Uri.parse("https://cdn.example.com/live/seg_large.ts"))
                .setPosition(offsetStart)
                .build()
        )
        assertEquals(fullPayload.size - offsetStart, openLen)
        val out = ByteArray((fullPayload.size - offsetStart).toInt())
        var total = 0
        while (total < out.size) {
            val r = ds.read(out, total, minOf(8192, out.size - total))
            if (r == C.RESULT_END_OF_INPUT) break
            total += r
        }
        ds.close()
        assertEquals(out.size, total)
        assertEquals(fullPayload[offsetStart.toInt()], out[0])
    }

    @Test
    fun `playback engine enables disk cache for live hls and scales live target offset across profiles`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        org.robolectric.Shadows.shadowOf(am).setMemoryClass(512)
        val liveStream = PlayableStream(
            id = "de_ard",
            title = "Das Erste HD",
            subtitle = "Tagesschau",
            badgeText = "LIVE",
            isLive = true,
            streamUrl = "https://cdn.example.com/ard/index.m3u8",
            resolution = "1080p",
            accentColorHex = 0xFF00E5FF
        )

        val player256 = KoolTvPlaybackEngine.prepareAndPlay(
            context = context,
            stream = liveStream,
            backgroundEnabled = false,
            cacheLimitMb = 256
        )

        assertTrue(KoolTvPlaybackEngine.isDiskCacheEnabledForCurrentStream())
        assertEquals(256, KoolTvPlaybackEngine.currentLoadControlLimitMb())
        assertEquals(210_000, KoolTvPlaybackEngine.currentBufferProfile()?.maxBufferMs)
        val liveConfig256 = player256.currentMediaItem?.liveConfiguration
        assertEquals(22_000L, liveConfig256?.targetOffsetMs)
        assertEquals(LiveBufferProfile.LIVE_MIN_OFFSET_MS, liveConfig256?.minOffsetMs)
        assertEquals(LiveBufferProfile.LIVE_MAX_OFFSET_MS, liveConfig256?.maxOffsetMs)
        assertEquals(1.02f, liveConfig256?.maxPlaybackSpeed)

        val trackSelector = checkNotNull(player256.trackSelector as? DefaultTrackSelector)
        assertTrue(trackSelector.parameters.allowVideoMixedMimeTypeAdaptiveness)
        assertTrue(trackSelector.parameters.allowAudioMixedMimeTypeAdaptiveness)

        val player64 = KoolTvPlaybackEngine.prepareAndPlay(
            context = context,
            stream = liveStream,
            backgroundEnabled = false,
            cacheLimitMb = 64
        )

        assertNotSame(player256, player64)
        assertEquals(64, KoolTvPlaybackEngine.currentLoadControlLimitMb())
        assertEquals(110_000, KoolTvPlaybackEngine.currentBufferProfile()?.maxBufferMs)
        assertEquals(16_000L, player64.currentMediaItem?.liveConfiguration?.targetOffsetMs)
    }

    @Test
    fun `async read-ahead ring buffer preserves byte integrity across wraparound and drains before throwing upstream errors`() {
        val sourceBytes = ByteArray(256 * 1024) { ((it * 31) % 251).toByte() }
        val stream = AsyncReadAheadInputStream(
            upstream = ByteArrayInputStream(sourceBytes),
            capacityBytes = 8 * 1024
        )
        val output = ByteArrayOutputStream()
        val chunk = ByteArray(1_537)
        while (true) {
            val read = stream.read(chunk, 0, chunk.size)
            if (read == -1) break
            output.write(chunk, 0, read)
        }
        stream.close()
        assertArrayEquals(sourceBytes, output.toByteArray())

        val partialPayload = ByteArray(6_000) { (it % 199).toByte() }
        val failingUpstream = object : InputStream() {
            private var pos = 0
            override fun read(): Int {
                val single = ByteArray(1)
                val n = read(single, 0, 1)
                return if (n == -1) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= partialPayload.size) {
                    throw IOException("Simulated CDN reset")
                }
                val toCopy = minOf(len, partialPayload.size - pos)
                System.arraycopy(partialPayload, pos, b, off, toCopy)
                pos += toCopy
                return toCopy
            }
        }
        val failingRing = AsyncReadAheadInputStream(
            upstream = failingUpstream,
            capacityBytes = 16 * 1024
        )
        val recoveredBytes = ByteArrayOutputStream()
        var thrown: IOException? = null
        try {
            val buf = ByteArray(1_024)
            while (true) {
                val read = failingRing.read(buf, 0, buf.size)
                if (read == -1) break
                recoveredBytes.write(buf, 0, read)
            }
            fail("Expected upstream IOException after draining buffered bytes")
        } catch (e: IOException) {
            thrown = e
        } finally {
            failingRing.close()
        }
        assertEquals("Simulated CDN reset", thrown?.message)
        assertArrayEquals(partialPayload, recoveredBytes.toByteArray())
    }

    @Test
    fun `resilient live load error policy retries media and manifests and fails fast behind live window`() {
        val policy = ResilientLiveLoadErrorHandlingPolicy()
        assertEquals(12, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(10, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST))

        val dummyLoadEvent = LoadEventInfo(
            0L,
            DataSpec(Uri.parse("https://cdn.example.com/seg.ts")),
            0L
        )
        val dummyMediaData = MediaLoadData(C.DATA_TYPE_MEDIA)

        val behindLiveDelay = policy.getRetryDelayMsFor(
            LoadErrorHandlingPolicy.LoadErrorInfo(
                dummyLoadEvent,
                dummyMediaData,
                BehindLiveWindowException(),
                1
            )
        )
        assertEquals(C.TIME_UNSET, behindLiveDelay)

        val transientIoDelay = policy.getRetryDelayMsFor(
            LoadErrorHandlingPolicy.LoadErrorInfo(
                dummyLoadEvent,
                dummyMediaData,
                IOException("Socket reset"),
                2
            )
        )
        assertTrue(transientIoDelay in 400L..3_500L)
    }

    @Test
    fun `startup scan automatically fetches all live tv pages past 300 channel page boundary`() {
        val page1 = (1..300).map { i ->
            TvChannel(
                id = "de_ch_$i",
                number = i,
                name = "Sender $i",
                shortCode = "S$i",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://live.example.com/ch_$i.m3u8",
                accentColorHex = 0xFF00E5FF,
                programs = emptyList()
            )
        }
        val page2 = (301..600).map { i ->
            TvChannel(
                id = "de_ch_$i",
                number = i,
                name = "Sender $i",
                shortCode = "S$i",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://live.example.com/ch_$i.m3u8",
                accentColorHex = 0xFF00E5FF,
                programs = emptyList()
            )
        }
        val page3 = (601..745).map { i ->
            TvChannel(
                id = "de_ch_$i",
                number = i,
                name = "Sender $i",
                shortCode = "S$i",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://live.example.com/ch_$i.m3u8",
                accentColorHex = 0xFF00E5FF,
                programs = emptyList()
            )
        }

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

            override suspend fun fetchLiveChannels(
                group: String?,
                searchQuery: String,
                cursor: String?
            ): Result<KoolPagedResult<TvChannel>> {
                return when (cursor) {
                    null -> Result.success(KoolPagedResult(page1, "300", listOf("Germany", "Austria")))
                    "300" -> Result.success(KoolPagedResult(page2, "600", listOf("Germany", "Austria")))
                    "600" -> Result.success(KoolPagedResult(page3, null, listOf("Germany", "Austria")))
                    else -> Result.success(KoolPagedResult(emptyList(), null))
                }
            }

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
            override suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>> = Result.success(emptyList())
            override suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int): Result<List<StreamSource>> = Result.success(emptyList())
            override suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream> = Result.failure(IOException("unused"))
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
            val vm = KoolTvViewModel(repository = fakeRepo)
            var waited = 0
            while ((vm.uiState.value.scanReport.isScanning ||
                    vm.uiState.value.isLoadingMoreLive ||
                    vm.uiState.value.allChannels.size < 745) && waited < 60
            ) {
                ShadowLooper.idleMainLooper()
                kotlinx.coroutines.delay(25L)
                ShadowLooper.idleMainLooper()
                waited++
            }

            val state = vm.uiState.value
            assertEquals(745, state.allChannels.size)
            assertEquals(745, state.scanReport.liveTvDiscovered)
            assertFalse(state.canLoadMoreLive)
            assertEquals(1, state.allChannels.first().number)
            assertEquals(745, state.allChannels.last().number)
        }
    }

    @Test
    fun `player surface renders live buffer ahead telemetry badge for live streams`() {
        val liveStream = PlayableStream(
            id = "de_zdf",
            title = "ZDF HD",
            subtitle = "heute journal",
            badgeText = "LIVE",
            isLive = true,
            streamUrl = "https://cdn.example.com/zdf/index.m3u8",
            resolution = "1080p",
            accentColorHex = 0xFF00E5FF
        )

        composeRule.setContent {
            KoolTVTheme {
                NexusPlayerDock(
                    stream = liveStream,
                    backgroundPlaybackEnabled = false,
                    cacheSizeLimitMb = 256,
                    isFullscreen = false,
                    statusBanner = null,
                    onToggleFullscreen = {},
                    onOpenInVlc = {},
                    onSwitchMirror = {},
                    onClosePlayer = {}
                )
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_live_buffer_badge", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Puffer: 0s", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun `channel card displays 14 character channel name without ellipsis alongside compact LIVE and Germany badges`() {
        val channel14Chars = TvChannel(
            id = "de_pro7_maxx",
            number = 12,
            name = "ProSieben MAXX", // 14 characters
            shortCode = "P7M",
            group = "Germany",
            logoUrl = "",
            playUrl = "https://cdn.example.com/p7m.m3u8",
            accentColorHex = 0xFF00E5FF,
            programs = emptyList()
        )
        val scheduleItem = com.example.domain.model.ChannelWithSchedule(
            channel = channel14Chars,
            currentProgram = null,
            nextProgram = null,
            liveProgress = 0f,
            remainingLiveMinutes = 0,
            isFavorite = false
        )

        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.width(336.dp)) {
                    com.example.ui.components.ChannelProgramCard(
                        item = scheduleItem,
                        isTuned = false,
                        onPlayNexus = {},
                        onPlayVlc = {},
                        onInspect = {},
                        onToggleFavorite = {}
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        val nameNode = composeRule.onNodeWithTag("channel_name_de_pro7_maxx", useUnmergedTree = true)
        val liveNode = composeRule.onNodeWithTag("channel_live_badge_de_pro7_maxx", useUnmergedTree = true)
        val groupNode = composeRule.onNodeWithTag("channel_group_badge_de_pro7_maxx", useUnmergedTree = true)

        nameNode.assertIsDisplayed()
        liveNode.assertIsDisplayed()
        groupNode.assertIsDisplayed()

        val layoutResults = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val gotLayout = nameNode.fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(layoutResults)
        assertEquals(true, gotLayout)
        assertEquals(1, layoutResults.size)
        assertFalse(
            "Expected 14-character channel name '${channel14Chars.name}' to fit without '...' ellipsis",
            layoutResults.first().hasVisualOverflow
        )

        val nameWidthPx = nameNode.fetchSemanticsNode().boundsInRoot.width
        val badgesTotalWidthPx = liveNode.fetchSemanticsNode().boundsInRoot.width +
            groupNode.fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            "Expected channel name width ($nameWidthPx) to exceed combined LIVE + Germany badge width ($badgesTotalWidthPx)",
            nameWidthPx > badgesTotalWidthPx
        )
    }

    private fun readFully(dataSource: DataSource, uri: Uri) {
        val buffer = ByteArray(16 * 1024)
        try {
            dataSource.open(DataSpec(uri))
            while (true) {
                val read = dataSource.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
            }
        } finally {
            dataSource.close()
        }
    }

    private class FakeInMemoryDataSource(
        private val payloads: Map<String, ByteArray>
    ) : BaseDataSource(false) {
        private var currentBytes: ByteArray = ByteArray(0)
        private var readPos: Int = 0
        private var currentUri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            currentUri = dataSpec.uri
            currentBytes = payloads[dataSpec.uri.toString()] ?: ByteArray(0)
            readPos = dataSpec.position.toInt().coerceIn(0, currentBytes.size)
            transferStarted(dataSpec)
            return (currentBytes.size - readPos).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (readPos >= currentBytes.size) return C.RESULT_END_OF_INPUT
            val toCopy = minOf(length, currentBytes.size - readPos)
            System.arraycopy(currentBytes, readPos, buffer, offset, toCopy)
            readPos += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        override fun getUri(): Uri? = currentUri

        override fun close() {
            currentUri = null
            transferEnded()
        }
    }
}
