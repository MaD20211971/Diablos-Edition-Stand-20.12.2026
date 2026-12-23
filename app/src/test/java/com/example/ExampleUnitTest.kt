package com.example

import com.example.data.remote.LocalStreamProxyServer
import com.example.domain.model.PlayableStream
import com.example.domain.model.TvChannel
import com.example.domain.model.TvProgram
import com.example.domain.usecase.BuildProgramGuideUseCase
import com.example.domain.usecase.VerifyInstallationPinUseCase
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `tv program progress and running checks follow unix epochs`() {
        val program = TvProgram(
            id = "prog_1",
            channelId = "ch_1",
            title = "Abendnachrichten",
            description = "Aktuelle Meldungen",
            category = "News",
            startEpochSec = 1_700_000_000L,
            stopEpochSec = 1_700_003_600L
        )

        assertEquals(60, program.durationMinutes)
        assertTrue(program.isRunningAt(1_700_001_800L))
        assertFalse(program.isRunningAt(1_700_003_600L))
        assertEquals(0.5f, program.progressAt(1_700_001_800L), 0.01f)
        assertEquals(30, program.remainingMinutesAt(1_700_001_800L))
    }

    @Test
    fun `build program guide filters by query and marks favorites`() = runTest {
        val now = 1_700_001_000L
        val channels = listOf(
            TvChannel(
                id = "de_1",
                number = 1,
                name = "Das Erste HD",
                shortCode = "DAER",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://kool.to/kool-iptv/play/1",
                accentColorHex = 0xFF00E5FF,
                programs = listOf(
                    TvProgram("p1", "de_1", "Tagesschau", "", "Germany", now - 600, now + 600),
                    TvProgram("p2", "de_1", "Brennpunkt", "", "Germany", now + 600, now + 1800)
                )
            ),
            TvChannel(
                id = "uk_1",
                number = 2,
                name = "BBC One",
                shortCode = "BBCO",
                group = "United Kingdom",
                logoUrl = "",
                playUrl = "https://kool.to/kool-iptv/play/2",
                accentColorHex = 0xFF2979FF,
                programs = emptyList()
            )
        )

        val useCase = BuildProgramGuideUseCase()
        val allItems = useCase(channels, favoriteIds = setOf("de_1"), searchQuery = "", nowEpochSec = now)
        assertEquals(2, allItems.size)
        assertTrue(allItems[0].isFavorite)
        assertEquals("Tagesschau", allItems[0].currentProgram?.title)
        assertEquals("Brennpunkt", allItems[0].nextProgram?.title)
        assertNull(allItems[1].currentProgram)

        val filtered = useCase(channels, favoriteIds = emptySet(), searchQuery = "bbc", nowEpochSec = now)
        assertEquals(1, filtered.size)
        assertEquals("uk_1", filtered[0].channel.id)
    }

    @Test
    fun `installation pin validates 197119711971 within 12 digit field`() {
        val verifyPin = VerifyInstallationPinUseCase()
        assertEquals(12, VerifyInstallationPinUseCase.MAX_PIN_FIELD_LENGTH)
        assertTrue(verifyPin("197119711971"))
        assertTrue(verifyPin(" 197119711971 "))
        assertFalse(verifyPin("1971"))
        assertFalse(verifyPin(""))
        assertFalse(verifyPin("0000"))
        assertFalse(verifyPin("197100000000"))
        assertFalse(verifyPin("1971197119711"))
    }

    @Test
    fun `local proxy rewrites hls playlist relative urls and key uris`() {
        val rawPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="keys/enc.key"
            #EXT-X-MAP:URI="/init/seg0.mp4"
            #EXTINF:6.0,
            seg_001.ts?auth=abc
            https://cdn.example.net/other/seg_002.ts
        """.trimIndent()

        val rewritten = LocalStreamProxyServer.rewritePlaylistContent(
            playlist = rawPlaylist,
            baseUrl = "https://edge.kool.to/live/ch1/index.m3u8",
            token = "tok123",
            proxyBaseUrl = "http://127.0.0.1:45678"
        )

        val lines = rewritten.lines()
        val keyLine = lines.first { it.startsWith("#EXT-X-KEY:") }
        assertTrue(keyLine.contains("http://127.0.0.1:45678/chunk/tok123?u="))
        val decodedKeyUrl = URLDecoder.decode(
            keyLine.substringAfter("u=").substringBefore("\""),
            StandardCharsets.UTF_8.name()
        )
        assertEquals("https://edge.kool.to/live/ch1/keys/enc.key", decodedKeyUrl)

        val mapLine = lines.first { it.startsWith("#EXT-X-MAP:") }
        val decodedMapUrl = URLDecoder.decode(
            mapLine.substringAfter("u=").substringBefore("\""),
            StandardCharsets.UTF_8.name()
        )
        assertEquals("https://edge.kool.to/init/seg0.mp4", decodedMapUrl)

        val seg1Line = lines[lines.size - 2]
        assertTrue(seg1Line.startsWith("http://127.0.0.1:45678/chunk/tok123?u="))
        assertEquals(
            "https://edge.kool.to/live/ch1/seg_001.ts?auth=abc",
            URLDecoder.decode(seg1Line.substringAfter("u="), StandardCharsets.UTF_8.name())
        )
    }

    @Test
    fun `local proxy injects protected headers when vlc fetches stream and segment`() {
        val capturedHeaders = CopyOnWriteArrayList<Map<String, String>>()
        val upstreamServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val upstreamPort = upstreamServer.localPort

        val serverThread = Thread {
            repeat(2) {
                runCatching {
                    upstreamServer.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val reqLine = reader.readLine().orEmpty()
                        val hdrs = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                hdrs[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }
                        capturedHeaders.add(hdrs)

                        val out = sock.getOutputStream()
                        if (reqLine.contains("/live.m3u8")) {
                            val m3u8 = "#EXTM3U\n#EXTINF:4.0,\nchunk_1.ts\n"
                            val body = m3u8.toByteArray(StandardCharsets.UTF_8)
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(resp.toByteArray(StandardCharsets.US_ASCII))
                            out.write(body)
                        } else {
                            val segment = byteArrayOf(0x47, 0x40, 0x11, 0x10)
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: ${segment.size}\r\nConnection: close\r\n\r\n"
                            out.write(resp.toByteArray(StandardCharsets.US_ASCII))
                            out.write(segment)
                        }
                        out.flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val stream = PlayableStream(
                id = "test_1",
                title = "Test Channel",
                subtitle = "Live",
                streamUrl = "http://127.0.0.1:$upstreamPort/live.m3u8",
                headers = mapOf(
                    "User-Agent" to "MediaHubMX/2",
                    "Referer" to "https://www.kool.to/"
                ),
                badgeText = "CH 001",
                resolution = "HD",
                isLive = true,
                accentColorHex = 0xFF00E5FF
            )

            val proxiedUrl = LocalStreamProxyServer.registerStream(stream)
            val conn = (URL(proxiedUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            assertEquals(200, conn.responseCode)
            val rewrittenPlaylist = conn.inputStream.bufferedReader().readText()
            conn.disconnect()

            val chunkLine = rewrittenPlaylist.lines().first { it.startsWith("http://127.0.0.1:") }
            val chunkConn = (URL(chunkLine).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            assertEquals(200, chunkConn.responseCode)
            val bytes = chunkConn.inputStream.readBytes()
            chunkConn.disconnect()

            assertEquals(4, bytes.size)
            assertEquals(2, capturedHeaders.size)
            assertEquals("MediaHubMX/2", capturedHeaders[0]["user-agent"])
            assertEquals("https://www.kool.to/", capturedHeaders[0]["referer"])
            assertEquals("MediaHubMX/2", capturedHeaders[1]["user-agent"])
            assertEquals("https://www.kool.to/", capturedHeaders[1]["referer"])
        } finally {
            runCatching { upstreamServer.close() }
            serverThread.join(1000)
        }
    }

    @Test
    fun `local proxy handles short non playlist body without eof crash`() {
        val upstreamServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val upstreamPort = upstreamServer.localPort
        val serverThread = Thread {
            runCatching {
                upstreamServer.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val payload = byteArrayOf(0x01, 0x02, 0x03)
                    val out = sock.getOutputStream()
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                    out.write(resp.toByteArray(StandardCharsets.US_ASCII))
                    out.write(payload)
                    out.flush()
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val stream = PlayableStream(
                id = "short_1",
                title = "Short Segment",
                subtitle = "Test",
                streamUrl = "http://127.0.0.1:$upstreamPort/seg.ts",
                badgeText = "CH",
                resolution = "SD",
                isLive = false,
                accentColorHex = 0xFF00E5FF
            )
            val proxiedUrl = LocalStreamProxyServer.registerStream(stream)
            val conn = (URL(proxiedUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            assertEquals(200, conn.responseCode)
            val bytes = conn.inputStream.readBytes()
            conn.disconnect()
            assertEquals(3, bytes.size)
        } finally {
            runCatching { upstreamServer.close() }
            serverThread.join(1000)
        }
    }

    @Test
    fun `direct media url detection matches m3u8 and mp4 links`() {
        assertTrue(com.example.data.repository.TvRepositoryImpl.isDirectMediaUrl("https://cdn.example.invalid/stream/master.m3u8?token=abc"))
        assertTrue(com.example.data.repository.TvRepositoryImpl.isDirectMediaUrl("https://cdn.example.invalid/video/film.mp4"))
        assertFalse(com.example.data.repository.TvRepositoryImpl.isDirectMediaUrl("https://www.kool.to/kool-iptv/play/123"))
        assertFalse(com.example.data.repository.TvRepositoryImpl.isDirectMediaUrl("not-a-url"))
    }

    @Test
    fun `dach master database initializes cleanly and resolves built-in channels`() {
        val db = com.example.iptv.data.country.DachMasterDatabase
        assertTrue("Built-in DACH seed must be loaded", db.totalCount > 0)
        val match = db.findMatch("DE: Das Erste HD")
        assertTrue("Das Erste should match DE_ARD_DAS_ERSTE", match.isMatch)
        assertEquals("DE", match.channel?.countryCode)
        assertFalse(db.findMatch("UK: BBC One").isMatch)
    }
}
