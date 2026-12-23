package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.KoolToApiClient
import com.example.data.remote.MegakinoClient
import com.example.data.remote.NetworkStreamLogger
import com.example.data.remote.StreamValidationResult
import com.example.data.remote.StreamValidator
import com.example.data.remote.VodStreamExtractorClient
import com.example.data.repository.TvRepositoryImpl
import com.example.domain.model.PlayableStream
import com.example.domain.model.StreamSource
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSortOption
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvIntent
import com.example.presentation.KoolTvViewModel
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodFallbackRobolectricTest {

    private fun jsonResponse(request: Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun htmlResponse(request: Request, code: Int, html: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .header("Content-Type", "text/html; charset=utf-8")
            .body(html.toResponseBody("text/html; charset=utf-8".toMediaType()))
            .build()
    }

    private fun hlsResponse(request: Request, body: String = "#EXTM3U\n#EXT-X-VERSION:3\n"): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "application/vnd.apple.mpegurl")
            .body(body.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
            .build()
    }

    @Test
    fun `stream validator checks HTTP HEAD headers and handles 405 Range GET fallback`() {
        val methodsByPath = mutableMapOf<String, MutableList<String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                methodsByPath.getOrPut(url) { mutableListOf() }.add(req.method)
                when (url) {
                    "https://cdn.example.invalid/movie.mp4" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "video/mp4")
                        .header("Content-Length", "1048576")
                        .body(ByteArray(0).toResponseBody("video/mp4".toMediaType()))
                        .build()
                    "https://cdn.example.invalid/hls_no_head.m3u8" -> {
                        if (req.method == "HEAD") {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(405)
                                .message("Method Not Allowed")
                                .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                                .build()
                        } else {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(206)
                                .message("Partial Content")
                                .header("Content-Type", "application/vnd.apple.mpegurl")
                                .body("#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                                .build()
                        }
                    }
                    "https://cdn.example.invalid/empty.mp4" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "video/mp4")
                        .header("Content-Length", "0")
                        .body(ByteArray(0).toResponseBody("video/mp4".toMediaType()))
                        .build()
                    "https://cdn.example.invalid/html_error" -> htmlResponse(req, 200, "<html><body>Blocked</body></html>")
                    else -> jsonResponse(req, 404, """{"error":"not found"}""")
                }
            }
            .build()

        val validator = StreamValidator(client = client)
        runBlocking {
            val mp4Res = validator.validateStreamHeaders("https://cdn.example.invalid/movie.mp4")
            assertTrue(mp4Res is StreamValidationResult.Valid)
            assertEquals(listOf("HEAD"), methodsByPath["https://cdn.example.invalid/movie.mp4"])

            val hlsRes = validator.validateStreamHeaders("https://cdn.example.invalid/hls_no_head.m3u8")
            assertTrue(hlsRes is StreamValidationResult.Valid)
            assertTrue((hlsRes as StreamValidationResult.Valid).isHls)
            assertEquals(listOf("HEAD", "GET"), methodsByPath["https://cdn.example.invalid/hls_no_head.m3u8"])

            val emptyRes = validator.validateStreamHeaders("https://cdn.example.invalid/empty.mp4")
            assertTrue(emptyRes is StreamValidationResult.Invalid)

            val htmlRes = validator.validateStreamHeaders("https://cdn.example.invalid/html_error", allowHtmlBody = false)
            assertTrue(htmlRes is StreamValidationResult.Invalid)
        }
    }

    @Test
    fun `validateAndPrepare blocks ExoPlayer initialization on invalid HTTP headers`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        KoolTvPlaybackEngine.shutdown(context)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                jsonResponse(chain.request(), 404, """{"error":"gone"}""")
            }
            .build()
        val validator = StreamValidator(client = client)
        val brokenStream = PlayableStream(
            id = "broken_movie",
            title = "Broken",
            subtitle = "Test",
            streamUrl = "https://cdn.example.invalid/dead.mp4",
            badgeText = "FILM",
            resolution = "1080P",
            isLive = false,
            accentColorHex = 0xFF00E5FFL
        )

        runBlocking {
            val result = KoolTvPlaybackEngine.validateAndPrepare(
                context = context,
                stream = brokenStream,
                backgroundEnabled = false,
                validator = validator
            )
            assertTrue(result.isFailure)
            assertEquals(null, KoolTvPlaybackEngine.currentPlayerOrNull())
        }
    }

    @Test
    fun `validator retries without Range on 403 and treats HEAD Content-Length 0 via GET fallback`() {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://cdn.example.invalid/no_range.m3u8" -> {
                        if (req.method == "HEAD") {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .header("Content-Type", "text/plain")
                                .header("Content-Length", "0")
                                .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                                .build()
                        } else if (req.header("Range") != null) {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(403)
                                .message("Forbidden Range")
                                .body("No range".toResponseBody("text/plain".toMediaType()))
                                .build()
                        } else {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("\uFEFF#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("text/plain".toMediaType()))
                                .build()
                        }
                    }
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val validator = StreamValidator(client = client)
        runBlocking {
            val res = validator.validateStreamHeaders("https://cdn.example.invalid/no_range.m3u8")
            assertTrue(res is StreamValidationResult.Valid)
            assertTrue((res as StreamValidationResult.Valid).isHls)
        }
    }

    @Test
    fun `stream validator stops at 4KB peek for binary video even with allowHtmlBody true`() {
        val servedBytes = AtomicInteger(0)
        val binaryChunk = ByteArray(128 * 1024) { idx -> (idx % 251).toByte() }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (req.method == "HEAD") 405 else 200)
                    .message(if (req.method == "HEAD") "Method Not Allowed" else "OK")
                    .header("Content-Type", "application/octet-stream")
                    .body(
                        if (req.method == "HEAD") {
                            ByteArray(0).toResponseBody("application/octet-stream".toMediaType())
                        } else {
                            object : ResponseBody() {
                                override fun contentType() = "application/octet-stream".toMediaType()
                                override fun contentLength() = binaryChunk.size.toLong()
                                override fun source(): BufferedSource {
                                    val buffer = Buffer().write(binaryChunk)
                                    return object : ForwardingSource(buffer) {
                                        override fun read(sink: Buffer, byteCount: Long): Long {
                                            val n = super.read(sink, byteCount)
                                            if (n > 0) servedBytes.addAndGet(n.toInt())
                                            return n
                                        }
                                    }.buffer()
                                }
                            }
                        }
                    )
                    .build()
            }
            .build()

        val validator = StreamValidator(client = client)
        runBlocking {
            val res = validator.validateStreamHeaders(
                url = "https://cdn.example.invalid/large_binary_video",
                allowHtmlBody = true
            )
            assertTrue(res is StreamValidationResult.Valid)
            val valid = res as StreamValidationResult.Valid
            assertEquals(null, valid.fullHtmlBody)
            assertTrue("Expected <= 16KB read, read ${servedBytes.get()}", servedBytes.get() <= 16_384)
        }
    }

    @Test
    fun `unpacks Dean Edwards JS beyond 4KB from megakino movie mirrors`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val padding = "<!-- " + "x".repeat(6000) + " -->\n"
        val packedPayload = "eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\\\b'+c.toString(a)+'\\\\b','g'),k[c]);return p}('0.1({2:\\'3://4.5.6/7/8.9\\'});',10,10,'jwplayer|setup|file|https|cdn|packed|invalid|vod|movie|m3u8'.split('|'),0,{}))"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://megakino.test/films/packed-test.html" -> htmlResponse(
                        req,
                        200,
                        """
                        <html>
                          <body>
                            <iframe src="https://dead.hoster.invalid/e/1"></iframe>
                            <iframe src="https://packed.hoster.invalid/e/2"></iframe>
                          </body>
                        </html>
                        """.trimIndent()
                    )
                    "https://dead.hoster.invalid/e/1" -> jsonResponse(req, 404, """{"error":"dead"}""")
                    "https://packed.hoster.invalid/e/2" -> {
                        val rangeHeader = req.header("Range")
                        val fullBody = "$padding<html><script>$packedPayload</script></html>"
                        val bodyBytes = if (rangeHeader == "bytes=0-4095") fullBody.substring(0, 4096) else fullBody
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(if (rangeHeader != null) 206 else 200)
                            .message("OK")
                            .body(bodyBytes.toResponseBody("text/html; charset=utf-8".toMediaType()))
                            .build()
                    }
                    "https://cdn.packed.invalid/vod/movie.m3u8" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("\uFEFF#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino.test")
        val apiClient = KoolToApiClient(customClient = client, overrideHosts = emptyList(), overridePingUrls = emptyList())
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            val movie = VodMovie(
                id = "mk_movie_packed-test",
                ids = mapOf("megakino_url" to "https://megakino.test/films/packed-test.html"),
                title = "Packed Test",
                originalTitle = "Packed Test",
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
            val resolved = repository.resolveMovieStream(movie).getOrThrow()
            assertEquals("https://cdn.packed.invalid/vod/movie.m3u8", resolved.streamUrl)
        }
    }

    @Test
    fun `network stream logger prints final resolved URL before validator fetches and captures 404`() {
        NetworkStreamLogger.clear()
        val events = CopyOnWriteArrayList<String>()
        val sink = NetworkStreamLogger.Sink { entry ->
            events.add(entry.message)
        }
        NetworkStreamLogger.addSink(sink)

        val resolvedDeadUrl = "https://resolved-cdn.invalid/final/stream_404.mp4"
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkStreamLogger.createDiagnosticInterceptor())
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                events.add("HTTP:${req.method}:$url")
                when (url) {
                    "https://hoster.invalid/embed/dead" -> htmlResponse(
                        req,
                        200,
                        """<html><script>var file = "$resolvedDeadUrl";</script></html>"""
                    )
                    resolvedDeadUrl -> jsonResponse(req, 404, """{"error":"Not Found"}""")
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val extractor = VodStreamExtractorClient(client = client)
        try {
            runBlocking {
                val resolved = extractor.probeOrUnwrapStream(
                    StreamSource(
                        url = "https://hoster.invalid/embed/dead",
                        name = "Dead Mirror",
                        tag = "HD"
                    )
                )
                assertEquals(null, resolved)

                val preValidateIdx = events.indexOfFirst {
                    it.contains("[PRE-VALIDATE]") && it.contains(resolvedDeadUrl)
                }
                val httpFetchIdx = events.indexOfFirst {
                    it.startsWith("HTTP:") && it.contains(resolvedDeadUrl)
                }
                assertTrue("Expected pre-validate log for resolved URL", preValidateIdx >= 0)
                assertTrue("Expected HTTP fetch for resolved URL", httpFetchIdx >= 0)
                assertTrue(
                    "Pre-validate log ($preValidateIdx) must precede HTTP fetch ($httpFetchIdx)",
                    preValidateIdx < httpFetchIdx
                )
                assertTrue(
                    "Expected HTTP 404 diagnostic log",
                    events.any { it.contains("404") && it.contains(resolvedDeadUrl) }
                )
            }
        } finally {
            NetworkStreamLogger.removeSink(sink)
        }
    }

    @Test
    fun `megakino fetches movies catalog pagination genre search and prioritizes VOE mirror`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val encodedVoeHls = android.util.Base64.encodeToString(
            "https://cdn.voe.invalid/matrix/master.m3u8".toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val requestedUrls = mutableListOf<String>()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls.add(url)
                when {
                    url == "https://megakino.test/films/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <a class="poster" href="/films/the-matrix-1999.html">
                            <img data-src="/uploads/matrix.jpg" alt="The Matrix" />
                            <div class="poster__title">The Matrix</div>
                            <ul class="poster__subtitle"><li>Action</li><li>1999</li></ul>
                            <div class="poster__label">8.7</div>
                          </a>
                          <a href="/films/page/2/">2</a>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://megakino.test/films/page/2/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <a class="poster" href="/films/inception-2010.html">
                            <img src="/uploads/inception.jpg" alt="Inception" />
                            <div class="poster__title">Inception</div>
                            <ul class="poster__subtitle"><li>Sci-Fi</li><li>2010</li></ul>
                          </a>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://megakino.test/action/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <a class="poster" href="/films/john-wick-2014.html">
                            <div class="poster__title">John Wick</div>
                            <ul class="poster__subtitle"><li>Action</li><li>2014</li></ul>
                          </a>
                        </body></html>
                        """.trimIndent()
                    )
                    url.startsWith("https://megakino.test/?do=search") && url.contains("Matrix") -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <a class="poster" href="/films/the-matrix-1999.html">
                            <div class="poster__title">The Matrix</div>
                            <ul class="poster__subtitle"><li>Action</li><li>1999</li></ul>
                          </a>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://megakino.test/films/the-matrix-1999.html" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <div class="pmovie__year">1999</div>
                          <div class="pmovie__runtime">136 Min</div>
                          <div class="pmovie__desc">Neo entdeckt die Wahrheit der Matrix.</div>
                          <iframe data-src="https://doodstream.com/e/dood123"></iframe>
                          <iframe src="https://voe.sx/e/voe777"></iframe>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://voe.sx/e/voe777" -> htmlResponse(
                        req,
                        200,
                        """<html><script>var hls = atob('$encodedVoeHls');</script></html>"""
                    )
                    url == "https://cdn.voe.invalid/matrix/master.m3u8" -> hlsResponse(req)
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino.test")
        val apiClient = KoolToApiClient(customClient = client, overrideHosts = emptyList(), overridePingUrls = emptyList())
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            val page1 = repository.fetchMovies(VodSortOption.TRENDING_DAY).getOrThrow()
            assertEquals(1, page1.items.size)
            assertEquals("The Matrix", page1.items[0].title)
            assertEquals("https://megakino.test/uploads/matrix.jpg", page1.items[0].posterUrl)
            assertEquals("2", page1.nextCursor)

            val page2 = repository.fetchMovies(VodSortOption.TRENDING_DAY, cursor = page1.nextCursor).getOrThrow()
            assertEquals(1, page2.items.size)
            assertEquals("Inception", page2.items[0].title)

            val genrePage = repository.fetchMovies(VodSortOption.TRENDING_DAY, genreKey = "action").getOrThrow()
            assertEquals(1, genrePage.items.size)
            assertEquals("John Wick", genrePage.items[0].title)

            val searchPage = repository.fetchMovies(VodSortOption.TRENDING_DAY, searchQuery = "Matrix").getOrThrow()
            assertEquals(1, searchPage.items.size)
            assertEquals("The Matrix", searchPage.items[0].title)

            val sources = repository.fetchMovieSources(page1.items[0]).getOrThrow()
            assertEquals(2, sources.size)
            assertTrue("VOE must be prioritized first, was ${sources[0].name}", sources[0].name.contains("VOE", ignoreCase = true))

            val playable = repository.resolveMovieStream(page1.items[0]).getOrThrow()
            assertEquals("https://cdn.voe.invalid/matrix/master.m3u8", playable.streamUrl)
            assertTrue(requestedUrls.any { it.contains("?do=search") })
        }
    }

    @Test
    fun `megakino extracts series episodes and resolves episode VOE stream`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://megakino.test/serials/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <a class="poster" href="/serials/dark-2017.html">
                            <img src="/uploads/dark.jpg" alt="Dark" />
                            <div class="poster__title">Dark</div>
                            <ul class="poster__subtitle"><li>Mystery</li><li>Staffel 1</li></ul>
                          </a>
                        </body></html>
                        """.trimIndent()
                    )
                    "https://megakino.test/serials/dark-2017.html" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <div class="pmovie__desc">Zeitreise in Winden.</div>
                          <select data-player="VOE">
                            <option value="https://voe.sx/e/dark_s1e1">S01E01 Geheimnisse</option>
                            <option value="https://voe.sx/e/dark_s1e2">S01E02 Lügen</option>
                          </select>
                          <div class="episode-btn" data-url="https://dood.re/e/dark_s2e1">S02E01 Anfänge</div>
                        </body></html>
                        """.trimIndent()
                    )
                    "https://voe.sx/e/dark_s1e2" -> htmlResponse(
                        req,
                        200,
                        """<html><script>var stream = "https://cdn.voe.invalid/dark/s01e02.m3u8";</script></html>"""
                    )
                    "https://cdn.voe.invalid/dark/s01e02.m3u8" -> hlsResponse(req)
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino.test")
        val apiClient = KoolToApiClient(customClient = client, overrideHosts = emptyList(), overridePingUrls = emptyList())
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            val seriesPage = repository.fetchSeries(VodSortOption.TRENDING_DAY).getOrThrow()
            assertEquals(1, seriesPage.items.size)
            val detailedSeries = repository.fetchSeriesDetails(seriesPage.items[0]).getOrThrow()
            assertEquals(3, detailedSeries.episodes.size)
            assertEquals(2, detailedSeries.seasonsCount)
            assertEquals(1, detailedSeries.episodes[0].seasonNumber)
            assertEquals(1, detailedSeries.episodes[0].episodeNumber)
            assertEquals(2, detailedSeries.episodes[2].seasonNumber)

            val ep2Sources = repository.fetchEpisodeSources(detailedSeries, season = 1, episode = 2).getOrThrow()
            assertEquals(1, ep2Sources.size)
            assertTrue(ep2Sources[0].name.contains("VOE", ignoreCase = true))

            val playable = repository.resolveEpisodeStream(
                series = detailedSeries,
                season = 1,
                episode = 2,
                episodeTitle = "Lügen"
            ).getOrThrow()
            assertEquals("https://cdn.voe.invalid/dark/s01e02.m3u8", playable.streamUrl)
        }
    }

    @Test
    fun `portal scan clears megakino cache and discovers newly added movies and series`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val updatedCatalogPhase = AtomicBoolean(false)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.endsWith("/ping") -> jsonResponse(req, 200, """{"addonSig":"live_sig_ok"}""")
                    url.contains("mediahubmx-catalog.json") -> jsonResponse(
                        req,
                        200,
                        """{"items":[{"id":"de_das_erste","name":"Das Erste HD","group":"Germany","url":"https://live.invalid/ard.m3u8"}]}"""
                    )
                    url == "https://megakino.test/films/" -> {
                        val extraMovie = if (updatedCatalogPhase.get()) {
                            """
                            <a class="poster" href="/films/new-release-2025.html">
                              <div class="poster__title">Neuer Kinofilm 2025</div>
                            </a>
                            """.trimIndent()
                        } else {
                            ""
                        }
                        htmlResponse(
                            req,
                            200,
                            """
                            <html><body>
                              <a class="poster" href="/films/initial-film-2024.html">
                                <div class="poster__title">Erster Film</div>
                              </a>
                              $extraMovie
                            </body></html>
                            """.trimIndent()
                        )
                    }
                    url == "https://megakino.test/serials/" -> {
                        val extraSeries = if (updatedCatalogPhase.get()) {
                            """
                            <a class="poster" href="/serials/neue-serie-2025.html">
                              <div class="poster__title">Neue Serie 2025</div>
                            </a>
                            """.trimIndent()
                        } else {
                            ""
                        }
                        htmlResponse(
                            req,
                            200,
                            """
                            <html><body>
                              <a class="poster" href="/serials/erste-serie-2024.html">
                                <div class="poster__title">Erste Serie</div>
                              </a>
                              $extraSeries
                            </body></html>
                            """.trimIndent()
                        )
                    }
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino.test")
        val apiClient = KoolToApiClient(
            customClient = client,
            overrideHosts = listOf("https://livehost.invalid"),
            overridePingUrls = listOf("https://ping.invalid/ping")
        )
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            repository.setInstallationPinUnlocked(true)
            val viewModel = KoolTvViewModel(repository = repository)
            var waited = 0
            while ((viewModel.uiState.value.scanReport.isScanning ||
                    viewModel.uiState.value.movies.isEmpty()) && waited < 60
            ) {
                ShadowLooper.idleMainLooper()
                delay(30L)
                ShadowLooper.idleMainLooper()
                waited++
            }
            assertEquals(1, viewModel.uiState.value.movies.size)
            assertEquals("Erster Film", viewModel.uiState.value.movies[0].title)
            assertEquals(1, viewModel.uiState.value.series.size)

            updatedCatalogPhase.set(true)
            // Without scan, cached catalog still returns 1 item
            assertEquals(1, repository.fetchMovies(VodSortOption.TRENDING_DAY).getOrThrow().items.size)

            viewModel.onIntent(KoolTvIntent.TriggerKoolPortalScan)
            ShadowLooper.idleMainLooper()

            var scanWait = 0
            while ((viewModel.uiState.value.scanReport.isScanning ||
                    viewModel.uiState.value.movies.size < 2) && scanWait < 60
            ) {
                ShadowLooper.idleMainLooper()
                delay(30L)
                ShadowLooper.idleMainLooper()
                scanWait++
            }
            assertEquals(2, viewModel.uiState.value.movies.size)
            assertTrue(viewModel.uiState.value.movies.any { it.title == "Neuer Kinofilm 2025" })
            assertEquals(2, viewModel.uiState.value.series.size)
            assertTrue(viewModel.uiState.value.series.any { it.title == "Neue Serie 2025" })
            assertEquals("https://megakino28.com/", viewModel.uiState.value.scanReport.scannedEndpoint)
            assertNotNull(viewModel.uiState.value.allChannels.firstOrNull { it.name == "Das Erste HD" })

            val directScan = repository.scanKoolToPortal(
                liveGroup = "Germany",
                movieSort = VodSortOption.TRENDING_DAY,
                seriesSort = VodSortOption.TRENDING_DAY
            ).getOrThrow()
            assertEquals(2, directScan.moviesDiscovered)
            assertEquals(2, directScan.seriesDiscovered)
            assertEquals("https://megakino.test", directScan.scannedEndpoint)
        }
    }

    private fun encodeVoeDynamicCipher(jsonPayload: String, lut: List<String>): String {
        val stage2B64 = android.util.Base64.encodeToString(
            jsonPayload.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val reversed = stage2B64.reversed()
        val plus3Bytes = ByteArray(reversed.length) { idx ->
            ((reversed[idx].code + 3) and 0xFF).toByte()
        }
        val stage1B64 = android.util.Base64.encodeToString(
            plus3Bytes,
            android.util.Base64.NO_WRAP
        )
        val withNoise = buildString {
            stage1B64.forEachIndexed { idx, ch ->
                append(ch)
                if (lut.isNotEmpty() && idx % 5 == 2) {
                    append(lut[idx % lut.size])
                }
            }
        }
        return buildString(withNoise.length) {
            for (ch in withNoise) {
                append(
                    when (ch) {
                        in 'a'..'z' -> ('a' + (ch - 'a' + 13) % 26)
                        in 'A'..'Z' -> ('A' + (ch - 'A' + 13) % 26)
                        else -> ch
                    }
                )
            }
        }
    }

    @Test
    fun `megakino handles yg token gate scopes dle-content and resolves GXPlayer Stream in HD`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val cookieHeader = req.header("Cookie").orEmpty()
                when {
                    url == "https://megakino28.test/index.php?yg=token" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(204)
                        .message("No Content")
                        .header("Set-Cookie", "yg=verified_session; Path=/")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.startsWith("https://megakino28.test/") && !cookieHeader.contains("yg=verified_session") -> htmlResponse(
                        req,
                        200,
                        """<!doctype html><meta charset="utf-8"><script>fetch("/index.php?yg=token",{credentials:"include"}).then(function(){location.replace("/")})</script>"""
                    )
                    url == "https://megakino28.test/films/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <div class="owl-carousel">
                            <a class="poster" href="/serials/featured-carousel-series.html">
                              <div class="poster__title">Carousel Serie Ignorieren</div>
                            </a>
                          </div>
                          <div id='dle-content'>
                            <a class="poster grid-item" href="/films/6640-other-mommy.html">
                              <img data-src="/uploads/other-mommy.webp" alt="Other Mommy" />
                              <div class="poster__title">Other Mommy</div>
                              <ul class="poster__subtitle"><li>Horror</li><li>2026</li></ul>
                            </a>
                          </div>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://megakino28.test/films/6640-other-mommy.html" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <div class="pmovie__player tabs-block">
                            <div class="pmovie__player-controls d-flex ai-center">
                              <div class="tabs-block__select d-flex flex-grow-1">
                                <span>Voe</span>
                                <span>Stream in HD</span>
                              </div>
                            </div>
                            <div class="tabs-block__content video-inside video-responsive">
                              <iframe id="film_main" src="about:blank" data-src="https://dead-voe.invalid/e/unreach123"></iframe>
                            </div>
                            <div class="tabs-block__content d-none video-inside video-responsive">
                              <iframe src=https://watch.gxplayer.xyz/watch?v=E8W4DKOY width=100% height=420></iframe>
                            </div>
                          </div>
                          <iframe src="https://www.youtube-nocookie.com/embed/trailer123"></iframe>
                          <section class="sect pmovie__related">
                            <a class="poster" href="/films/related.html"><div class="poster__title">Related</div></a>
                          </section>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://watch.gxplayer.xyz/watch?v=E8W4DKOY" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body><script>
                          var video = {"id":"37412","uid":"3","slug":"E8W4DKOY","status":"1","md5":"543f36cbc029e57fb098cead9cec5cb6"};
                        </script></body></html>
                        """.trimIndent()
                    )
                    url == "https://watch.gxplayer.xyz/m3u8/3/543f36cbc029e57fb098cead9cec5cb6/master.txt?s=1&id=37412&cache=1" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/x-mpegURL")
                        .body("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720\n/stream/3/543f/720p/index.txt\n".toResponseBody("application/x-mpegURL".toMediaType()))
                        .build()
                    url == "https://watch.gxplayer.xyz/m3u8/3/encoding000000000000/master.txt?s=1&id=99&cache=3" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/x-mpegURL")
                        .header("Content-Length", "0")
                        .body(ByteArray(0).toResponseBody("application/x-mpegURL".toMediaType()))
                        .build()
                    else -> htmlResponse(req, 403, "<html><head><title>DDoS-Guard</title></head></html>")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino28.test")
        val apiClient = KoolToApiClient(customClient = client, overrideHosts = emptyList(), overridePingUrls = emptyList())
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            val emptyEncodingCheck = apiClient.streamValidator.validateStreamHeaders(
                "https://watch.gxplayer.xyz/m3u8/3/encoding000000000000/master.txt?s=1&id=99&cache=3"
            )
            assertTrue("Unencoded 0-byte GXPlayer master.txt must be rejected", emptyEncodingCheck is StreamValidationResult.Invalid)

            val movies = repository.fetchMovies(VodSortOption.TRENDING_DAY).getOrThrow()
            assertEquals(1, movies.items.size)
            assertEquals("Other Mommy", movies.items[0].title)

            val sources = repository.fetchMovieSources(movies.items[0]).getOrThrow()
            assertEquals(2, sources.size)
            assertEquals("VOE", sources[0].name)
            assertEquals("Stream in HD (GXPlayer)", sources[1].name)

            val resolved = repository.resolveMovieStream(movies.items[0]).getOrThrow()
            assertEquals(
                "https://watch.gxplayer.xyz/m3u8/3/543f36cbc029e57fb098cead9cec5cb6/master.txt?s=1&id=37412&cache=1",
                resolved.streamUrl
            )
            assertEquals(StreamValidator.HLS_MIME_TYPE, resolved.mimeType)
        }
    }

    @Test
    fun `megakino parses se-select and mr-select series episodes and fails over from voe_sx 403 to active VOE mirror with dynamic LUT`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dynamicLut = listOf("~!", "$%", "^*", "&?")
        val voeDecodedJson = """
            {
              "source": "https:\/\/cdn.cloudwindow-route.invalid\/engine\/hls2-c\/hrhfxvdvzker\/master.m3u8?t=ok",
              "fallback": [
                {"file": "https:\/\/cdn.cloudwindow-route.invalid\/engine\/mp4\/hrhfxvdvzker_h.mp4", "type": "mp4", "label": "1080"}
              ],
              "direct_access_url": "https:\/\/cdn.cloudwindow-route.invalid\/engine\/download\/hrhfxvdvzker_l.mp4"
            }
        """.trimIndent()
        val encryptedPayload = encodeVoeDynamicCipher(voeDecodedJson, dynamicLut)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://megakino28.test/serials/" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <div class="top-carousel">
                            <a class="poster" href="/films/6643-how-to-rob-a-bank.html">
                              <div class="poster__title">How to Rob a Bank</div>
                            </a>
                          </div>
                          <div id="dle-content">
                            <a class="poster grid-item" href="/serials/6642-das-institut-2-staffel.html">
                              <img data-src="/uploads/institut.webp" alt="Das Institut - 2 Staffel" />
                              <div class="poster__title">Das Institut - 2 Staffel</div>
                            </a>
                          </div>
                        </body></html>
                        """.trimIndent()
                    )
                    "https://megakino28.test/serials/6642-das-institut-2-staffel.html" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <h1>Das Institut - 2 Staffel</h1>
                          <div class="pmovie__player tabs-block">
                            <div class="pmovie__series-select d-flex ai-center flex-grow-1">
                              <select name="pmovie__select-items" class="flex-grow-1 se-select">
                                <option value="ep1">Episode 1</option>
                                <option value="ep2">Episode 2</option>
                              </select>
                              <select name="pmovie__select-items" class="flex-grow-1 mr-select" style="display: none;" id="ep1">
                                <option value="https://voe.sx/e/pg2sh2kmgynx">Voe</option>
                              </select>
                              <select name="pmovie__select-items" class="flex-grow-1 mr-select" style="display: none;" id="ep2">
                                <option value="https://voe.sx/e/hrhfxvdvzker">Voe</option>
                              </select>
                            </div>
                            <div class="tabs-block__content video-inside video-responsive">
                              <iframe id="film_main" scrolling="no" frameborder="0" allowfullscreen></iframe>
                            </div>
                          </div>
                        </body></html>
                        """.trimIndent()
                    )
                    "https://voe.sx/e/hrhfxvdvzker" -> htmlResponse(
                        req,
                        403,
                        "<html><head><title>DDoS-Guard</title></head><body>403 Forbidden</body></html>"
                    )
                    "https://susanexpectcare.com/e/hrhfxvdvzker" -> htmlResponse(
                        req,
                        200,
                        """
                        <!DOCTYPE html>
                        <html><head><title>Redirecting...</title></head><body><script>
                          const permanentToken = null;
                          if (permanentToken) {
                            const currentUrl = new URL(window.location.href);
                            window.location.href = currentUrl.toString();
                          } else {
                            window.location.href = 'https://arianathankspecial.com/e/hrhfxvdvzker';
                          }
                        </script></body></html>
                        """.trimIndent()
                    )
                    "https://arianathankspecial.com/e/hrhfxvdvzker" -> htmlResponse(
                        req,
                        200,
                        """
                        <html><body>
                          <video src="https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/1080/Big_Buck_Bunny_1080_10s_1MB.mp4"></video>
                          <script type="application/json">["$encryptedPayload"]</script>
                          <script src="/js/loader.a40897e.js"></script>
                        </body></html>
                        """.trimIndent()
                    )
                    "https://arianathankspecial.com/js/loader.a40897e.js" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/javascript")
                        .body("!(function(){const s=['~!','\$%','^*','&?'];})();".toResponseBody("application/javascript".toMediaType()))
                        .build()
                    "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/1080/Big_Buck_Bunny_1080_10s_1MB.mp4" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "video/mp4")
                        .header("Content-Length", "1048576")
                        .body(ByteArray(64).toResponseBody("video/mp4".toMediaType()))
                        .build()
                    "https://cdn.cloudwindow-route.invalid/engine/hls2-c/hrhfxvdvzker/master.m3u8?t=ok" -> hlsResponse(req)
                    else -> jsonResponse(req, 404, "{}")
                }
            }
            .build()

        val megakinoClient = MegakinoClient(customClient = client, rawBaseUrl = "https://megakino28.test")
        val apiClient = KoolToApiClient(customClient = client, overrideHosts = emptyList(), overridePingUrls = emptyList())
        val repository = TvRepositoryImpl(
            context = context,
            apiClient = apiClient,
            megakinoClient = megakinoClient
        )

        runBlocking {
            val seriesCatalog = repository.fetchSeries(VodSortOption.TRENDING_DAY).getOrThrow()
            assertEquals(1, seriesCatalog.items.size)
            assertEquals("Das Institut - 2 Staffel", seriesCatalog.items[0].title)

            val detailed = repository.fetchSeriesDetails(seriesCatalog.items[0]).getOrThrow()
            assertEquals(2, detailed.episodes.size)
            assertEquals(2, detailed.episodes[0].seasonNumber)
            assertEquals(1, detailed.episodes[0].episodeNumber)
            assertEquals(2, detailed.episodes[1].seasonNumber)
            assertEquals(2, detailed.episodes[1].episodeNumber)

            val playable = repository.resolveEpisodeStream(
                series = detailed,
                season = 2,
                episode = 2,
                episodeTitle = detailed.episodes[1].title
            ).getOrThrow()
            assertEquals(
                "https://cdn.cloudwindow-route.invalid/engine/hls2-c/hrhfxvdvzker/master.m3u8?t=ok",
                playable.streamUrl
            )
            assertEquals(StreamValidator.HLS_MIME_TYPE, playable.mimeType)
        }
    }
}
