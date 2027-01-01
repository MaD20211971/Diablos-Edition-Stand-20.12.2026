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

    @Test
    fun `live tv stream quality sort orders hd fhd hd_plus 4k then rest`() {
        val rank = com.example.domain.usecase.BuildProgramGuideUseCase.Companion::streamQualityRank
        assertEquals(0, rank("Das Erste HD"))
        assertEquals(0, rank("Sky Sport 1 HD HEVC"))
        assertEquals(0, rank("ZDF HD_DE"))
        assertEquals(1, rank("Das Erste FHD"))
        assertEquals(1, rank("RTL FULL HD"))
        assertEquals(2, rank("RTL HD+"))
        assertEquals(2, rank("VOX HD Plus"))
        assertEquals(3, rank("Sky Sport 4K"))
        assertEquals(3, rank("ZDF UHD 4K"))
        assertEquals(4, rank("ProSieben HEVC"))
        assertEquals(4, rank("SAT.1 SD"))
        assertEquals(4, rank("WDR"))

        val input = listOf("WDR", "Sky Sport 4K", "RTL HD+", "ProSieben HEVC", "ZDF FHD", "Das Erste HD", "ARTE HD")
        val sorted = input.sortedBy { rank(it) }
        assertEquals(
            listOf("Das Erste HD", "ARTE HD", "ZDF FHD", "RTL HD+", "Sky Sport 4K", "WDR", "ProSieben HEVC"),
            sorted
        )
    }

    @Test
    fun `channel logo resolver maps all requested brands without collisions`() {
        val resolve = com.example.ui.components.ChannelLogoResolver::resolveBrand
        val B = com.example.ui.components.ChannelBrand.values()
        assertTrue(B.isNotEmpty())

        assertEquals(com.example.ui.components.ChannelBrand.SKY, resolve("Sky Sport Bundesliga 1 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.KABEL_1_DOKU, resolve("CH 002 Kabel 1 Doku HD"))
        assertEquals(com.example.ui.components.ChannelBrand.KABEL_EINS, resolve("CH 003 Kabel eins FHD"))
        assertEquals(com.example.ui.components.ChannelBrand.KABEL_EINS, resolve("CH 004 Kabel 1 .c"))
        assertEquals(com.example.ui.components.ChannelBrand.N24, resolve("N24 Doku HD"))
        assertEquals(com.example.ui.components.ChannelBrand.N24, resolve("DE: N24 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SERVUS_TV, resolve("Servus TV HD"))
        assertEquals(com.example.ui.components.ChannelBrand.NAT_GEO, resolve("NATGEO HD"))
        assertEquals(com.example.ui.components.ChannelBrand.NAT_GEO, resolve("GEO TV HD"))
        assertEquals(com.example.ui.components.ChannelBrand.NAT_GEO, resolve("GEO"))
        assertEquals(com.example.ui.components.ChannelBrand.NAT_GEO_WILD, resolve("Nat Geo Wild HD"))
        assertEquals(com.example.ui.components.ChannelBrand.WARNER, resolve("Warner Brothers TV"))
        assertEquals(com.example.ui.components.ChannelBrand.MAGENTA, resolve("DB Liga 1 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.MAGENTA, resolve("Magenta Sport"))
        assertEquals(com.example.ui.components.ChannelBrand.MAGENTA, resolve("Telekom Basketball"))
        assertEquals(com.example.ui.components.ChannelBrand.WELT, resolve("WELT TV HD"))
        assertEquals(com.example.ui.components.ChannelBrand.KINOWELT, resolve("Kinowelt TV HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SAT_3, resolve("3 SAT HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SAT_3, resolve("3SAT"))
        assertEquals(com.example.ui.components.ChannelBrand.ANIMAL_PLANET, resolve("Animal Planet HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ANIXE, resolve("Axixe HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ANIXE, resolve("Anixe+ HD"))
        assertEquals(com.example.ui.components.ChannelBrand.DISNEY_CHANNEL, resolve("Disney Channel HD"))
        assertEquals(com.example.ui.components.ChannelBrand.DMAX, resolve("DMAX HD"))
        assertEquals(com.example.ui.components.ChannelBrand.DYN_SPORTS, resolve("DYN Sports 1"))
        assertEquals(com.example.ui.components.ChannelBrand.FC_BAYERN, resolve("FC Bayern TV"))
        assertEquals(com.example.ui.components.ChannelBrand.ESPORTS, resolve("ESports 1"))
        assertEquals(com.example.ui.components.ChannelBrand.FOX, resolve("Fox HD"))
        assertEquals(com.example.ui.components.ChannelBrand.KIKA, resolve("KIKA HD"))
        assertEquals(com.example.ui.components.ChannelBrand.NICKELODEON, resolve("Nic HD"))
        assertEquals(com.example.ui.components.ChannelBrand.NICKELODEON, resolve("Nick"))
        assertEquals(com.example.ui.components.ChannelBrand.SPORTDIGITAL, resolve("Sport Digital HD"))
        assertEquals(com.example.ui.components.ChannelBrand.TELE5, resolve("Tele5 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.TNT_COMEDY, resolve("TNT Comedy HD"))
        assertEquals(com.example.ui.components.ChannelBrand.DISCOVERY, resolve("Discovery Channel"))
        assertEquals(com.example.ui.components.ChannelBrand.EUROSPORT, resolve("Eurosport 1 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ORF, resolve("ORF 1 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ORF_2, resolve("ORF 2 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ROMANCE_TV, resolve("Romance TV"))
        assertEquals(com.example.ui.components.ChannelBrand.STREET_13, resolve("13TH Street HD"))
        assertEquals(com.example.ui.components.ChannelBrand.AUTO_MOTOR_SPORT, resolve("Auto Motor Sport HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SONY_AXN, resolve("AXN HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SONY_AXN, resolve("Sony AXN"))
        assertEquals(com.example.ui.components.ChannelBrand.SONY_AXN, resolve("Sony Channel"))
        assertEquals(com.example.ui.components.ChannelBrand.BIBEL_TV, resolve("Bibel TV"))
        assertEquals(com.example.ui.components.ChannelBrand.CRIME_INVESTIGATION, resolve("C+ HD"))
        assertEquals(com.example.ui.components.ChannelBrand.CRIME_INVESTIGATION, resolve("CRIME + INVESTIGATION"))
        assertEquals(com.example.ui.components.ChannelBrand.DF1, resolve("Classica HD"))
        assertEquals(com.example.ui.components.ChannelBrand.ARD, resolve("DAS ERSTE HD"))
        assertEquals(com.example.ui.components.ChannelBrand.EAGLE_TV, resolve("EAGLE TV"))
        assertEquals(com.example.ui.components.ChannelBrand.EURONEWS, resolve("EURONEWS"))
        assertEquals(com.example.ui.components.ChannelBrand.AMAZON, resolve("Germany Box"))
        assertEquals(com.example.ui.components.ChannelBrand.NTV, resolve("N-TV HD"))
        assertEquals(com.example.ui.components.ChannelBrand.RTL_NITRO, resolve("Nitro HD"))
        assertEquals(com.example.ui.components.ChannelBrand.PHOENIX, resolve("PHOENIX HD"))
        assertEquals(com.example.ui.components.ChannelBrand.PRO7_FUN, resolve("Pro7 Fun HD"))
        assertEquals(com.example.ui.components.ChannelBrand.PRO7, resolve("Prosieben HD"))
        assertEquals(com.example.ui.components.ChannelBrand.S_SPORT_FOOTBALL, resolve("S.Sport 1 HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SIXX, resolve("Sixx HD"))
        assertEquals(com.example.ui.components.ChannelBrand.UNIVERSAL_TV, resolve("Universal TV"))
        assertEquals(com.example.ui.components.ChannelBrand.ARTE, resolve("ARTE HD"))
        assertEquals(com.example.ui.components.ChannelBrand.CARTOON_NETWORK, resolve("Cartoon Network"))
        assertEquals(com.example.ui.components.ChannelBrand.HISTORY, resolve("History Channel"))
        assertEquals(com.example.ui.components.ChannelBrand.SYFY, resolve("SYFY HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SUPER_RTL, resolve("Super RTL HD"))
        assertEquals(com.example.ui.components.ChannelBrand.TLC, resolve("TLC HD"))
        assertEquals(com.example.ui.components.ChannelBrand.SPORTDEUTSCHLAND, resolve("Sportdeutschland.tv"))
        assertEquals(com.example.ui.components.ChannelBrand.CINEDOME, resolve("Cinedome 1 HD"))
    }
}
