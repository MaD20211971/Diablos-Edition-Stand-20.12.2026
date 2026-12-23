package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.DownloadManagerRepositoryImpl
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
import com.example.domain.repository.TvRepository
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvViewModel
import java.io.File
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadManagerRobolectricTest {

    @Test
    fun `download manager enforces strict sequential 1-at-a-time execution`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val inFlightDownloads = AtomicInteger(0)
        val maxObservedConcurrency = AtomicInteger(0)
        val downloadedOrder = Collections.synchronizedList(mutableListOf<String>())

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val current = inFlightDownloads.incrementAndGet()
                maxObservedConcurrency.updateAndGet { prev -> max(prev, current) }
                try {
                    Thread.sleep(45L)
                    downloadedOrder.add(url.substringAfterLast("/"))
                    val payload = ByteArray(2048) { 0x42 }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Length", payload.size.toString())
                        .body(payload.toResponseBody("video/mp4".toMediaType()))
                        .build()
                } finally {
                    inFlightDownloads.decrementAndGet()
                }
            }
            .build()

        val manager = DownloadManagerRepositoryImpl(
            context = context,
            tvRepository = FakeDownloadTestTvRepository(),
            httpClient = fakeClient
        )

        runBlocking {
            val m1 = sampleMovie("m1", "Alpha Film")
            val m2 = sampleMovie("m2", "Beta Film")
            val m3 = sampleMovie("m3", "Gamma Film")

            assertTrue(manager.enqueueMovieDownload(m1).isSuccess)
            assertTrue(manager.enqueueMovieDownload(m2).isSuccess)
            assertTrue(manager.enqueueMovieDownload(m3).isSuccess)

            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                val items = manager.downloadItems.first()
                if (items.size >= 3 && items.all { it.status == DownloadStatus.COMPLETED }) break
                delay(30L)
            }

            val completed = manager.downloadItems.first()
            assertEquals(3, completed.size)
            assertTrue(completed.all { it.status == DownloadStatus.COMPLETED })
            assertEquals(1, maxObservedConcurrency.get())
            assertEquals(listOf("m1.mp4", "m2.mp4", "m3.mp4"), downloadedOrder)
            completed.forEach { item ->
                val file = File(Uri.parse(item.localUriString).path ?: "")
                assertTrue(file.exists() && file.length() == 2048L)
                file.delete()
                manager.cancelOrRemoveDownload(item.id)
            }
        }
    }

    @Test
    fun `download manager caps pending queue at 99 items`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val gate = CompletableDeferred<Unit>()
        val gateClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                runBlocking {
                    withTimeoutOrNull(1_500L) { gate.await() }
                }
                val payload = ByteArray(64) { 0x11 }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("video/mp4".toMediaType()))
                    .build()
            }
            .build()

        val manager = DownloadManagerRepositoryImpl(
            context = context,
            tvRepository = FakeDownloadTestTvRepository(),
            httpClient = gateClient
        )

        runBlocking {
            val series = VodSeries(
                id = "ser1",
                ids = mapOf("tmdb" to "ser1"),
                title = "Test Serie",
                originalTitle = "Test Serie",
                releaseDate = "2024-01-01",
                rating = "9.0",
                genres = emptyList(),
                description = "",
                posterUrl = "",
                backdropUrl = "",
                accentColorHex = 0xFF00E5FFL
            )
            val episodes = (1..105).map { idx ->
                SeriesEpisode(
                    id = "ep_$idx",
                    seriesId = "ser1",
                    seasonNumber = 1,
                    episodeNumber = idx,
                    title = "Folge $idx",
                    releaseDate = "2024-01-01",
                    posterUrl = ""
                )
            }
            val addedCount = manager.enqueueSeasonDownloads(series, episodes).getOrThrow()
            assertEquals(DownloadItem.MAX_QUEUE_SIZE, addedCount)

            val overflow = sampleMovie("overflow", "Overflow Movie")
            assertTrue(manager.enqueueMovieDownload(overflow).isFailure)
            gate.complete(Unit)
            manager.downloadItems.first().forEach { manager.cancelOrRemoveDownload(it.id) }
        }
    }

    @Test
    fun `live recording toggles start and stop cleanly writing mp4 output`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val streamClosed = AtomicBoolean(false)

        val continuousTsBody = object : ResponseBody() {
            override fun contentType(): MediaType = "video/mp2t".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source(): BufferedSource {
                val input = object : InputStream() {
                    private var pos = 0
                    override fun read(): Int = 0x47
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (streamClosed.get()) return -1
                        Thread.sleep(10L)
                        if (streamClosed.get()) return -1
                        val count = minOf(len, 188 * 4)
                        for (i in 0 until count) {
                            b[off + i] = if ((pos + i) % 188 == 0) 0x47.toByte() else 0x5A.toByte()
                        }
                        pos += count
                        return count
                    }

                    override fun close() {
                        streamClosed.set(true)
                        super.close()
                    }
                }
                return input.source().buffer()
            }
        }

        val tsClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(continuousTsBody)
                    .build()
            }
            .build()

        val manager = DownloadManagerRepositoryImpl(
            context = context,
            tvRepository = FakeDownloadTestTvRepository(),
            httpClient = tsClient
        )

        val liveStream = PlayableStream(
            id = "live_ard",
            title = "Das Erste HD",
            subtitle = "Tagesschau",
            badgeText = "LIVE",
            resolution = "1080p",
            streamUrl = "https://stream.invalid/live.ts",
            accentColorHex = 0xFF00E5FFL,
            isLive = true
        )

        runBlocking {
            val started = manager.toggleLiveRecording(liveStream).getOrThrow()
            assertTrue(started)

            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline) {
                val rec = manager.downloadItems.first().firstOrNull {
                    it.mediaType == DownloadMediaType.LIVE_RECORDING
                }
                if (rec != null && rec.bytesDownloaded > 0L) break
                delay(30L)
            }

            val stopped = manager.toggleLiveRecording(liveStream).getOrThrow()
            assertFalse(stopped)
            streamClosed.set(true)

            val stopDeadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < stopDeadline) {
                val rec = manager.downloadItems.first().firstOrNull {
                    it.mediaType == DownloadMediaType.LIVE_RECORDING
                }
                if (rec?.status == DownloadStatus.COMPLETED) break
                delay(25L)
            }

            val recItem = manager.downloadItems.first().first {
                it.mediaType == DownloadMediaType.LIVE_RECORDING
            }
            assertEquals(DownloadStatus.COMPLETED, recItem.status)
            assertTrue(recItem.fileName.endsWith(".mp4"))
            assertFalse(recItem.fileName.endsWith(".ts"))
            assertTrue(recItem.bytesDownloaded > 0L)
            val file = File(Uri.parse(recItem.localUriString).path ?: "")
            assertTrue(file.name.endsWith(".mp4"))
            assertTrue(file.exists() && file.length() > 0L)
            file.delete()
            manager.cancelOrRemoveDownload(recItem.id)
        }
    }

    @Test
    fun `viewmodel exposes download manager sheet state and movie download enqueue`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tsClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val chunk = ByteArray(188 * 4) { 0x47 }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(chunk.toResponseBody("video/mp4".toMediaType()))
                    .build()
            }
            .build()

        val fakeTvRepo = FakeDownloadTestTvRepository()
        val downloadRepo = DownloadManagerRepositoryImpl(
            context = context,
            tvRepository = fakeTvRepo,
            httpClient = tsClient
        )
        val viewModel = KoolTvViewModel(
            repository = fakeTvRepo,
            downloadRepository = downloadRepo
        )

        runBlocking {
            val collectJob = launch { viewModel.uiState.collect {} }
            try {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.onIntent(KoolTvIntent.SetDownloadManagerOpen(true))
                val deadline = System.currentTimeMillis() + 3_000L
                while (System.currentTimeMillis() < deadline && !viewModel.uiState.value.isDownloadManagerOpen) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
                assertTrue(viewModel.uiState.value.isDownloadManagerOpen)

                val movie = sampleMovie("m99", "Download Test")
                viewModel.onIntent(KoolTvIntent.EnqueueMovieDownload(movie))
                val dlDeadline = System.currentTimeMillis() + 3_000L
                while (System.currentTimeMillis() < dlDeadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    if (viewModel.uiState.value.downloadItems.any { it.moviePayload?.id == "m99" }) break
                    delay(20L)
                }
                val found = viewModel.uiState.value.downloadItems.firstOrNull { it.moviePayload?.id == "m99" }
                assertNotNull(found)
                found?.let {
                    File(Uri.parse(it.localUriString).path ?: "").delete()
                    downloadRepo.cancelOrRemoveDownload(it.id)
                }
            } finally {
                collectJob.cancel()
                Shadows.shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }

    private fun sampleMovie(id: String, title: String) = VodMovie(
        id = id,
        ids = mapOf("tmdb" to id),
        title = title,
        originalTitle = title,
        releaseDate = "2024-01-01",
        releaseYear = 2024,
        runtimeMinutes = 110,
        rating = "8.0",
        genres = listOf("Action"),
        description = "",
        posterUrl = "",
        backdropUrl = "",
        director = "",
        cast = "",
        accentColorHex = 0xFF00E5FFL
    )

    private class FakeDownloadTestTvRepository : TvRepository {
        override val favoriteChannelIds = flowOf(emptySet<String>())
        override val favoriteMovieIds = flowOf(emptySet<String>())
        override val favoriteSeriesIds = flowOf(emptySet<String>())
        override val activeChannelId = flowOf("")
        override val preferredPlayerEngine = flowOf(PlayerEngine.NEXUS_PLAYER)
        override val selectedLiveGroup = flowOf("Germany")
        override val customLiveGroups = flowOf(emptySet<String>())
        override val backgroundPlaybackEnabled = flowOf(false)
        override val installationPinUnlocked = flowOf(true)
        override val cacheSizeLimitMb = flowOf(128)
        override val storageCacheTreeUri = flowOf<String?>(null)
        override val storagePermissionPromptSeen = flowOf(true)
        override val lastPlayedLiveChannel = flowOf<TvChannel?>(null)
        override val recentlyWatchedItems = flowOf<List<RecentlyWatchedItem>>(emptyList())

        override suspend fun getMovieGenres() = emptyList<VodGenreFilter>()
        override suspend fun getSeriesGenres() = emptyList<VodGenreFilter>()
        override suspend fun fetchLiveChannels(group: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<TvChannel>(emptyList(), null))
        override suspend fun fetchMovies(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<VodMovie>(emptyList(), null))
        override suspend fun fetchSeries(sortOption: VodSortOption, genreKey: String?, searchQuery: String, cursor: String?) =
            Result.success(KoolPagedResult<VodSeries>(emptyList(), null))
        override suspend fun fetchMovieDetails(movie: VodMovie) = Result.success(movie)
        override suspend fun fetchSeriesDetails(series: VodSeries) = Result.success(series)
        override suspend fun fetchMovieSources(movie: VodMovie) = Result.success(emptyList<StreamSource>())
        override suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int) =
            Result.success(emptyList<StreamSource>())
        override suspend fun resolveLiveChannelStream(channel: TvChannel) =
            Result.failure<PlayableStream>(IllegalStateException("unused"))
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
                    badgeText = "VOD",
                    resolution = "1080p",
                    streamUrl = "https://download.invalid/${movie.id}.mp4",
                    accentColorHex = 0xFF00E5FFL,
                    isLive = false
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
        ): Result<PlayableStream> = Result.success(
            PlayableStream(
                id = "${series.id}_${season}_$episode",
                title = "${series.title} S${season}E${episode}",
                subtitle = episodeTitle,
                badgeText = "SERIE",
                resolution = "1080p",
                streamUrl = "https://download.invalid/${series.id}_s${season}e${episode}.mp4",
                accentColorHex = 0xFF00E5FFL,
                isLive = false
            )
        )
        override suspend fun scanKoolToPortal(liveGroup: String?, movieSort: VodSortOption, seriesSort: VodSortOption) =
            Result.success(KoolScanReport())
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
