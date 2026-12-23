package com.example

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.LocalStreamProxyServer
import com.example.data.remote.MhubNetworkGuard
import com.example.data.remote.StreamValidator
import com.example.domain.model.PlayableStream
import com.example.ui.components.ExternalPlayerLauncher
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcHandoverRobolectricTest {

    @Test
    fun `proxy falls back from HEAD 405 to GET and drops Range on live TV streams while preserving cookies`() {
        val capturedMethods = CopyOnWriteArrayList<String>()
        val capturedHeaders = CopyOnWriteArrayList<Map<String, String>>()
        val upstreamServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val upstreamPort = upstreamServer.localPort

        val serverThread = Thread {
            repeat(3) {
                runCatching {
                    upstreamServer.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val reqLine = reader.readLine().orEmpty()
                        val method = reqLine.substringBefore(' ').uppercase()
                        capturedMethods.add(method)
                        val hdrs = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                hdrs[line.substring(0, colon).trim().lowercase()] =
                                    line.substring(colon + 1).trim()
                            }
                        }
                        capturedHeaders.add(hdrs)

                        val out = sock.getOutputStream()
                        when {
                            method == "HEAD" -> {
                                out.write("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            }
                            hdrs.containsKey("range") -> {
                                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            }
                            else -> {
                                val playlist = "\uFEFF#EXTM3U\n#EXTINF:4.0,\nseg1.ts\n"
                                val body = playlist.toByteArray(StandardCharsets.UTF_8)
                                val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                                out.write(resp.toByteArray(StandardCharsets.US_ASCII))
                                out.write(body)
                            }
                        }
                        out.flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val stream = PlayableStream(
                id = "live_1",
                title = "ARD Live",
                subtitle = "Germany",
                streamUrl = "http://127.0.0.1:$upstreamPort/live/stream.m3u8",
                headers = mapOf(
                    "User-Agent" to "MediaHubMX/2",
                    "Cookie" to "session=abc123"
                ),
                mimeType = StreamValidator.HLS_MIME_TYPE,
                badgeText = "CH 001",
                resolution = "1080p",
                isLive = true,
                accentColorHex = 0xFF00E5FF
            )
            assertEquals("session=abc123", MhubNetworkGuard.sanitizeStreamHeaders(stream.headers)["Cookie"])

            val proxiedUrl = LocalStreamProxyServer.registerStream(stream)
            assertTrue(proxiedUrl.endsWith(".m3u8"))

            val headConn = (URL(proxiedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 5000
                readTimeout = 5000
            }
            assertEquals(200, headConn.responseCode)
            headConn.disconnect()

            val getConn = (URL(proxiedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-")
                connectTimeout = 5000
                readTimeout = 5000
            }
            assertEquals(200, getConn.responseCode)
            val bodyText = getConn.inputStream.bufferedReader().readText()
            getConn.disconnect()

            assertTrue(bodyText.startsWith("#EXTM3U"))
            assertTrue(bodyText.contains("http://127.0.0.1:"))
            assertFalse(capturedHeaders.any { it.containsKey("range") })
            assertTrue(capturedHeaders.all { it["cookie"] == "session=abc123" })
            assertEquals(listOf("HEAD", "GET", "GET"), capturedMethods.toList())
        } finally {
            runCatching { upstreamServer.close() }
            serverThread.join(1000)
        }
    }

    @Test
    fun `inferStreamExtension avoids mislabeling raw continuous MPEG-TS live streams as m3u8`() {
        assertEquals(
            ".ts",
            LocalStreamProxyServer.inferStreamExtension(
                streamUrl = "https://cdn.example.invalid/live/123",
                isLive = true,
                mimeType = "video/mp2t"
            )
        )
        assertEquals(
            "",
            LocalStreamProxyServer.inferStreamExtension(
                streamUrl = "https://cdn.example.invalid/play/123",
                isLive = true,
                mimeType = null
            )
        )
        assertEquals(
            ".m3u8",
            LocalStreamProxyServer.inferStreamExtension(
                streamUrl = "https://cdn.example.invalid/play/123",
                isLive = true,
                mimeType = StreamValidator.HLS_MIME_TYPE
            )
        )
    }

    @Test
    fun `launchInVlcOrExternal launches org videolan vlc with HLS mime type for LiveTV`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = shadowOf(context.packageManager)

        val pkg = "org.videolan.vlc"
        val activityName = "$pkg.StartActivity"
        val pkgInfo = android.content.pm.PackageInfo().apply {
            packageName = pkg
            applicationInfo = android.content.pm.ApplicationInfo().apply {
                packageName = pkg
            }
        }
        @Suppress("DEPRECATION")
        shadowPm.installPackage(pkgInfo)

        val component = android.content.ComponentName(pkg, activityName)
        shadowPm.addActivityIfNotPresent(component)
        val filter = IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("http")
            addDataType("application/x-mpegURL")
        }
        shadowPm.addIntentFilterForActivity(component, filter)

        val stream = PlayableStream(
            id = "de_zdf",
            title = "ZDF HD",
            subtitle = "Germany",
            streamUrl = "https://cdn.example.invalid/zdf/index.m3u8",
            headers = mapOf("User-Agent" to "MediaHubMX/2"),
            mimeType = StreamValidator.HLS_MIME_TYPE,
            badgeText = "CH 002",
            resolution = "LIVE HLS",
            isLive = true,
            accentColorHex = 0xFF00E5FF
        )

        val result = ExternalPlayerLauncher.launchInVlcOrExternal(context, stream)
        assertTrue("Expected VLC launch to succeed: ${result.exceptionOrNull()}", result.isSuccess)

        val startedIntent = shadowOf(context).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals(pkg, startedIntent.`package`)
        assertEquals("application/x-mpegURL", startedIntent.type)
        assertEquals("ZDF HD", startedIntent.getStringExtra("title"))
        assertTrue(startedIntent.dataString.orEmpty().startsWith("http://127.0.0.1:"))
        assertTrue(startedIntent.dataString.orEmpty().endsWith(".m3u8"))
    }

    @Test
    fun `startVlcProxyBridge promotes foreground bridge service and stopVlcProxyBridge tears it down`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        com.example.player.KoolTvPlaybackEngine.startVlcProxyBridge(context, "Das Erste HD")
        assertTrue(com.example.player.KoolTvPlaybackEngine.isVlcProxyBridgeActive)

        val startedService = shadowOf(context).nextStartedService
        assertNotNull(startedService)
        assertEquals(com.example.player.VlcProxyBridgeService.ACTION_START, startedService.action)
        assertEquals(
            "Das Erste HD",
            startedService.getStringExtra(com.example.player.VlcProxyBridgeService.EXTRA_STREAM_TITLE)
        )

        com.example.player.KoolTvPlaybackEngine.stopVlcProxyBridge(context)
        assertFalse(com.example.player.KoolTvPlaybackEngine.isVlcProxyBridgeActive)
    }
}
