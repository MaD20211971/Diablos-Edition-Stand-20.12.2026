package com.example

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.remote.HosterBrowserSniffer
import com.example.data.remote.InMemorySessionCookieJar
import com.example.data.remote.ResolvedPlayTarget
import com.example.data.remote.StreamValidationResult
import com.example.data.remote.StreamValidator
import com.example.data.remote.VodHosterDiagnostics
import com.example.data.remote.VodStreamExtractorClient
import com.example.domain.model.PlayerEngine
import com.example.domain.model.StreamSource
import com.example.domain.model.VodMovie
import com.example.ui.components.MovieDetailBottomSheet
import com.example.ui.theme.KoolTVTheme
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodHosterExtractorRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun encodeModernVoePayload(jsonPayload: String): String {
        val b64Inner = android.util.Base64.encodeToString(
            jsonPayload.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val reversedInner = b64Inner.reversed()
        val shiftedPlus3 = buildString(reversedInner.length) {
            for (ch in reversedInner) {
                append((ch.code + 3).toChar())
            }
        }
        val b64Outer = android.util.Base64.encodeToString(
            shiftedPlus3.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val withNoise = if (b64Outer.length > 12) {
            b64Outer.substring(0, 6) + "@$" + b64Outer.substring(6, 12) + "^^" + b64Outer.substring(12)
        } else {
            "$b64Outer~@"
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

    private fun response(
        req: Request,
        code: Int,
        contentType: String,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .header("Content-Type", contentType)
            .body(body.toResponseBody(contentType.toMediaType()))
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        return builder.build()
    }

    @Test
    fun `modern voe multi-step cipher and meta refresh redirect unwrap cleanly to hls`() {
        val expectedHls = "https://cdn.voe-test.invalid/stream/master.m3u8?t=99"
        val encodedCipher = encodeModernVoePayload("""{"source":"$expectedHls"}""")

        val client = OkHttpClient.Builder()
            .cookieJar(InMemorySessionCookieJar())
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://voe.sx/e/abc123" -> response(
                        req,
                        200,
                        "text/html; charset=utf-8",
                        """<html><head><meta http-equiv="refresh" content="0;url=https://jilliandescribecompany.com/e/abc123"></head></html>"""
                    )
                    "https://jilliandescribecompany.com/e/abc123" -> response(
                        req,
                        200,
                        "text/html; charset=utf-8",
                        """<html><body><script type="application/json">["$encodedCipher"]</script></body></html>"""
                    )
                    expectedHls -> response(
                        req,
                        200,
                        "application/vnd.apple.mpegurl",
                        "#EXTM3U\n#EXT-X-VERSION:3\n"
                    )
                    else -> response(req, 404, "text/plain", "not found")
                }
            }
            .build()

        val extractor = VodStreamExtractorClient(client = client)
        val resolved = runBlocking {
            extractor.probeOrUnwrapStream(StreamSource(url = "https://voe.sx/e/abc123", name = "VOE"))
        }

        assertNotNull(resolved)
        assertEquals(expectedHls, resolved?.url)
        assertTrue(resolved?.isHls == true)
    }

    @Test
    fun `doodstream pass_md5 uses CookieJar session cookie and XHR headers`() {
        val cookieJar = InMemorySessionCookieJar()
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val baseUrl = "http://127.0.0.1:${server.localPort}"
        val executor = Executors.newSingleThreadExecutor()
        val running = AtomicBoolean(true)
        executor.execute {
            while (running.get() && !server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        val requestLine = reader.readLine().orEmpty()
                        val parts = requestLine.split(" ")
                        val method = parts.getOrNull(0).orEmpty()
                        val path = parts.getOrNull(1).orEmpty()
                        val reqHeaders = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                reqHeaders[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }

                        fun writeHttp(
                            status: String,
                            contentType: String,
                            body: String,
                            extraHeaders: List<String> = emptyList()
                        ) {
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            val head = buildString {
                                append("HTTP/1.1 $status\r\n")
                                append("Content-Type: $contentType\r\n")
                                append("Content-Length: ${bytes.size}\r\n")
                                append("Connection: close\r\n")
                                extraHeaders.forEach { append("$it\r\n") }
                                append("\r\n")
                            }
                            val out = s.getOutputStream()
                            out.write(head.toByteArray(Charsets.US_ASCII))
                            if (method != "HEAD") {
                                out.write(bytes)
                            }
                            out.flush()
                        }

                        when {
                            path == "/e/xyz987" -> {
                                val html = """
                                    <html><script>
                                    $.get('/pass_md5/12345-' + 'tok99', function(data) {
                                        var url = data + makePlay() + '?token=dtok42&expiry=123';
                                    });
                                    </script></html>
                                """.trimIndent()
                                writeHttp(
                                    status = "200 OK",
                                    contentType = "text/html; charset=utf-8",
                                    body = html,
                                    extraHeaders = listOf("Set-Cookie: dood_sess=secret123; Path=/")
                                )
                            }
                            path == "/pass_md5/12345-tok99" -> {
                                val hasCookie = reqHeaders["cookie"]?.contains("dood_sess=secret123") == true
                                val hasXhr = reqHeaders["x-requested-with"] == "XMLHttpRequest"
                                val hasReferer = reqHeaders["referer"] == "$baseUrl/e/xyz987"
                                if (!hasCookie || !hasXhr || !hasReferer) {
                                    writeHttp("403 Forbidden", "text/plain", "missing cookie or xhr")
                                } else {
                                    writeHttp("200 OK", "text/plain", "$baseUrl/u/video_")
                                }
                            }
                            path.startsWith("/u/video_") -> {
                                val hasCookie = reqHeaders["cookie"]?.contains("dood_sess=secret123") == true
                                val hasReferer = reqHeaders["referer"] == "$baseUrl/e/xyz987"
                                if (hasCookie && hasReferer && path.contains("token=dtok42")) {
                                    writeHttp("200 OK", "video/mp4", "MP4DATA")
                                } else {
                                    writeHttp("403 Forbidden", "text/plain", "forbidden")
                                }
                            }
                            else -> writeHttp("404 Not Found", "text/plain", "not found")
                        }
                    }
                }
            }
        }

        try {
            val client = OkHttpClient.Builder()
                .cookieJar(cookieJar)
                .build()
            val extractor = VodStreamExtractorClient(client = client)
            val resolved = runBlocking {
                extractor.probeOrUnwrapStream(StreamSource(url = "$baseUrl/e/xyz987", name = "DoodStream"))
            }

            assertNotNull(resolved)
            assertTrue(resolved?.url?.startsWith("$baseUrl/u/video_") == true)
            assertTrue(resolved?.url?.contains("token=dtok42") == true)
            assertEquals("$baseUrl/e/xyz987", resolved?.headers?.get("Referer"))
            assertEquals("dood_sess=secret123", resolved?.headers?.get("Cookie"))
        } finally {
            running.set(false)
            runCatching { server.close() }
            executor.shutdownNow()
        }
    }

    @Test
    fun `stream validator falls back from HEAD 503 to GET JSON and extractor unwraps JSON payload`() {
        val targetMp4 = "https://media.example.invalid/movie.mp4"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://api.hoster.invalid/resolve/1" -> {
                        if (req.method == "HEAD") {
                            response(req, 503, "text/html", "anti-bot head block")
                        } else {
                            response(
                                req,
                                200,
                                "application/json",
                                """{"status":"ok","data":{"direct_access_url":"$targetMp4"}}"""
                            )
                        }
                    }
                    targetMp4 -> response(req, 200, "video/mp4", "FTYPMP4")
                    else -> response(req, 404, "text/plain", "not found")
                }
            }
            .build()

        val validator = StreamValidator(client = client)
        runBlocking {
            val strictResult = validator.validateStreamHeaders(
                url = "https://api.hoster.invalid/resolve/1",
                allowHtmlBody = false
            )
            assertTrue(strictResult is StreamValidationResult.Invalid)

            val extractor = VodStreamExtractorClient(client = client, streamValidator = validator)
            val resolved = extractor.probeOrUnwrapStream(
                StreamSource(url = "https://api.hoster.invalid/resolve/1", name = "HosterAPI")
            )
            assertNotNull(resolved)
            assertEquals(targetMp4, resolved?.url)
        }
    }

    @Test
    fun `double-quoted dean edwards packer with hex escapes and js var redirect resolves cleanly`() {
        val finalHls = "https://cdn.packer-test.invalid/hls/index.m3u8"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://streamwish.to/e/pack1" -> response(
                        req,
                        200,
                        "text/html",
                        """
                        <html><script>
                        var nextUrl = "https://streamwish.to/e/step2";
                        top.location.replace(nextUrl);
                        </script></html>
                        """.trimIndent()
                    )
                    "https://streamwish.to/e/step2" -> response(
                        req,
                        200,
                        "text/html",
                        """
                        <html><script>
                        eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\b'+c.toString(a)+'\\b','g'),k[c]);return p}("0(\"\\x68\\x74\\x74\\x70\\x73://1.2.3/4/5.6\");",10,7,'file:cdn|cdn|packer-test|invalid|hls|index|m3u8'.split('|'),0,{}))
                        </script></html>
                        """.trimIndent()
                    )
                    finalHls -> response(req, 200, "application/vnd.apple.mpegurl", "#EXTM3U\n#EXTINF:6,\nseg.ts\n")
                    else -> response(req, 404, "text/plain", "not found")
                }
            }
            .build()

        val extractor = VodStreamExtractorClient(client = client)
        val resolved = runBlocking {
            extractor.probeOrUnwrapStream(StreamSource(url = "https://streamwish.to/e/pack1", name = "StreamWish"))
        }
        assertNotNull(resolved)
        assertEquals(finalHls, resolved?.url)
        assertTrue(resolved?.isHls == true)
    }

    @Test
    fun `browser sniffer fallback rescues HTTP 403 cloudflare hoster embed and preserves cookies`() {
        val blockedEmbed = "https://voe.sx/e/cfchallenge"
        val sniffedStream = "https://cf-edge.voe-test.invalid/hls/master.m3u8"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                response(req, 403, "text/html", "<html>Just a moment... Cloudflare</html>")
            }
            .build()

        var snifferCalledWith: String? = null
        val fakeSniffer = object : HosterBrowserSniffer {
            override suspend fun sniffStream(
                embedUrl: String,
                headers: Map<String, String>,
                timeoutMs: Long
            ): ResolvedPlayTarget? {
                snifferCalledWith = embedUrl
                return ResolvedPlayTarget(
                    url = sniffedStream,
                    headers = mapOf(
                        "Referer" to "https://voe.sx/e/cfchallenge",
                        "Cookie" to "cf_clearance=token_xyz"
                    ),
                    isHls = true
                )
            }
        }

        val extractor = VodStreamExtractorClient(
            client = client,
            hosterBrowserSniffer = fakeSniffer
        )
        val resolved = runBlocking {
            extractor.probeOrUnwrapStream(StreamSource(url = blockedEmbed, name = "VOE", tag = "1080P"))
        }

        assertEquals(blockedEmbed, snifferCalledWith)
        assertNotNull(resolved)
        assertEquals(sniffedStream, resolved?.url)
        assertEquals("token_xyz", resolved?.headers?.get("Cookie")?.substringAfter("cf_clearance="))
        assertEquals("1080P", resolved?.quality)
        assertTrue(resolved?.isHls == true)
    }

    @Test
    fun `deriveHosterLabel and detail sheet display VOE and DoodStream mirror badges cleanly`() {
        assertEquals("VOE", VodHosterDiagnostics.deriveHosterLabel("http://voe.sx/e/abc123"))
        assertEquals("VOE", VodHosterDiagnostics.deriveHosterLabel("https://jilliandescribecompany.com/e/abc123"))
        assertEquals("DoodStream", VodHosterDiagnostics.deriveHosterLabel("http://dood.to/e/xyz987"))
        assertEquals("DoodStream", VodHosterDiagnostics.deriveHosterLabel("https://myvidplay.com/e/xyz987"))

        val movie = VodMovie(
            id = "tmdb_movie_1",
            ids = mapOf("imdb" to "tt0133093"),
            title = "The Matrix",
            originalTitle = "The Matrix",
            releaseDate = "1999-03-31",
            releaseYear = 1999,
            runtimeMinutes = 136,
            rating = "8.7",
            genres = listOf("Sci-Fi"),
            description = "Test",
            posterUrl = "",
            backdropUrl = "",
            director = "Wachowski",
            cast = "Keanu Reeves",
            accentColorHex = 0xFF00E5FF
        )
        val sources = listOf(
            StreamSource(
                url = "http://voe.sx/e/abc123",
                name = "Mirror 1",
                languages = listOf("de"),
                tag = "1080P"
            ),
            StreamSource(
                url = "http://dood.to/e/xyz987",
                name = "Mirror 2",
                languages = listOf("en"),
                tag = "HD"
            )
        )

        composeRule.setContent {
            KoolTVTheme {
                MovieDetailBottomSheet(
                    movie = movie,
                    sources = sources,
                    isLoadingDetails = false,
                    onPlayMovie = { _, _, _ -> },
                    onToggleFavorite = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("source_mirror_row_VOE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("source_mirror_row_DoodStream").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("VOE", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("DoodStream", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `clicking VOE source row in MovieDetailBottomSheet starts playback and dismisses sheet`() {
        val movie = VodMovie(
            id = "tmdb_movie_voe",
            ids = mapOf("imdb" to "tt0133093"),
            title = "Inception",
            originalTitle = "Inception",
            releaseDate = "2010-07-16",
            releaseYear = 2010,
            runtimeMinutes = 148,
            rating = "8.8",
            genres = listOf("Sci-Fi"),
            description = "Long description that must not push sources offscreen.",
            posterUrl = "",
            backdropUrl = "",
            director = "Christopher Nolan",
            cast = "Leonardo DiCaprio",
            accentColorHex = 0xFF00E5FF
        )
        val doodUrl = "https://dood.to/e/other123"
        val voeUrl = "https://voe.sx/e/preferred99"
        val sources = listOf(
            StreamSource(url = doodUrl, name = "DoodStream", languages = listOf("de"), tag = "1080P"),
            StreamSource(url = voeUrl, name = "VOE", languages = listOf("de"), tag = "720P")
        )

        var playedUrl: String? = null
        var playedEngine: PlayerEngine? = null
        var dismissed = false

        composeRule.setContent {
            KoolTVTheme {
                MovieDetailBottomSheet(
                    movie = movie,
                    sources = sources,
                    isLoadingDetails = false,
                    onPlayMovie = { _, sourceUrl, engine ->
                        playedUrl = sourceUrl
                        playedEngine = engine
                    },
                    onToggleFavorite = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Quellen auswählen (2)", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Empfohlen", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("source_mirror_row_VOE").assertIsDisplayed().performClick()

        assertEquals(voeUrl, playedUrl)
        assertEquals(PlayerEngine.NEXUS_PLAYER, playedEngine)
        assertTrue(dismissed)
    }
}
