package com.example

import android.app.Application
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.cast.AirPlayCastController
import com.example.cast.CastConnectionState
import com.example.cast.CastDevice
import com.example.cast.CastLanHttp
import com.example.cast.CastLanMediaServer
import com.example.cast.CastMediaEndpoint
import com.example.cast.CastProtocol
import com.example.cast.CastUiState
import com.example.cast.CastV2DirectController
import com.example.cast.DlnaCastController
import com.example.cast.KodiCastController
import com.example.cast.MiracastSystemBridge
import com.example.cast.RokuCastController
import com.example.cast.SsdpDiscoveryScanner
import com.example.cast.UniversalCastManager
import com.example.domain.model.NavigationTab
import com.example.domain.model.PlayableStream
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvEffect
import com.example.presentation.KoolTvUiState
import com.example.ui.components.UniversalCastSheet
import com.example.ui.theme.KoolTVTheme
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalCastRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleLiveStream = PlayableStream(
        id = "live_ard_1",
        title = "Das Erste HD",
        subtitle = "Tagesschau",
        streamUrl = "https://example.invalid/live/ard.m3u8",
        badgeText = "LIVE",
        resolution = "1080p",
        isLive = true,
        accentColorHex = 0xFF00E5FFL
    )

    @Before
    fun setup() {
        KoolTvPlaybackEngine.networkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor
        UniversalCastManager.resetForTesting()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        UniversalCastManager.resetForTesting()
        CastLanMediaServer.shutdown()
        KoolTvPlaybackEngine.shutdown(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = null
    }

    @Test
    fun lanHttpGuard_allowsPrivateNetworksAndRejectsPublicIps() {
        assertTrue(CastLanHttp.isAllowedLanHost("192.168.1.42"))
        assertTrue(CastLanHttp.isAllowedLanHost("10.0.0.15"))
        assertTrue(CastLanHttp.isAllowedLanHost("172.16.4.10"))
        assertTrue(CastLanHttp.isAllowedLanHost("127.0.0.1"))
        assertTrue(CastLanHttp.isAllowedLanHost("appletv.local"))
        assertFalse(CastLanHttp.isAllowedLanHost("8.8.8.8"))
        assertFalse(CastLanHttp.isAllowedLanHost("1.1.1.1"))
        assertFalse(CastLanHttp.isAllowedLanHost(""))
    }

    @Test
    fun castLanMediaServer_servesWebReceiverStatusAndLocalOfflineRanges() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File(context.cacheDir, "cast_sample.mp4")
        tempFile.writeBytes("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray())

        val offlineStream = PlayableStream(
            id = "offline_1",
            title = "Offline Demo",
            subtitle = "HD",
            streamUrl = "file://${tempFile.absolutePath}",
            badgeText = "VOD",
            resolution = "1080p",
            isLive = false,
            accentColorHex = 0xFF00E5FFL,
            mimeType = "video/mp4"
        )

        val endpoint = CastLanMediaServer.registerCastStream(offlineStream, context)
        assertTrue(endpoint.port > 0)

        // 1. HTML5 Web Receiver page
        val webConn = URL("http://127.0.0.1:${endpoint.port}/").openConnection() as HttpURLConnection
        assertEquals(200, webConn.responseCode)
        val html = webConn.inputStream.bufferedReader().readText()
        assertTrue(html.contains("Diablos Edition"))
        assertTrue(html.contains("hls.min.js"))
        webConn.disconnect()

        // 2. JSON Status endpoint
        val statusConn = URL("http://127.0.0.1:${endpoint.port}/api/cast/status").openConnection() as HttpURLConnection
        assertEquals(200, statusConn.responseCode)
        val statusJson = JSONObject(statusConn.inputStream.bufferedReader().readText())
        assertTrue(statusJson.getBoolean("active"))
        assertTrue(statusJson.getBoolean("playing"))
        assertEquals("Offline Demo", statusJson.getString("title"))
        val rev1 = statusJson.getInt("revision")
        statusConn.disconnect()

        CastLanMediaServer.setWebPlaybackPlaying(false)
        val statusConn2 = URL("http://127.0.0.1:${endpoint.port}/api/cast/status").openConnection() as HttpURLConnection
        val statusJson2 = JSONObject(statusConn2.inputStream.bufferedReader().readText())
        assertFalse(statusJson2.getBoolean("playing"))
        assertTrue(statusJson2.getInt("revision") > rev1)
        statusConn2.disconnect()

        // 3. Partial Range request for local file + CORS & DLNA headers
        val streamPath = endpoint.streamUrl.substringAfter(":${endpoint.port}")
        val rangeConn = URL("http://127.0.0.1:${endpoint.port}$streamPath").openConnection() as HttpURLConnection
        rangeConn.setRequestProperty("Range", "bytes=10-15")
        assertEquals(206, rangeConn.responseCode)
        assertEquals("*", rangeConn.getHeaderField("Access-Control-Allow-Origin"))
        assertEquals("Streaming", rangeConn.getHeaderField("transferMode.dlna.org"))
        val chunk = rangeConn.inputStream.bufferedReader().readText()
        assertEquals("ABCDEF", chunk)
        rangeConn.disconnect()
        tempFile.delete()
    }

    @Test
    fun protocolPayloadBuildersAndSsdpParsers_supportAllSevenCastTechnologies() {
        val endpoint = CastMediaEndpoint(
            token = "abc123",
            lanIp = "192.168.1.20",
            port = 45678,
            streamUrl = "http://192.168.1.20:45678/cast/stream/abc123.m3u8",
            webReceiverUrl = "http://192.168.1.20:45678/",
            mimeType = "application/vnd.apple.mpegurl",
            title = "Sport & News <HD>",
            subtitle = "Live",
            isLive = true,
            posterUrl = ""
        )

        // DLNA DIDL-Lite + SOAP (Live uses DLNA.ORG_OP=00; VOD uses DLNA.ORG_OP=01)
        val didl = DlnaCastController.buildDidlLiteMetadata(endpoint)
        assertTrue(didl.contains("Sport &amp; News &lt;HD&gt;"))
        assertTrue(didl.contains("DLNA.ORG_OP=00"))
        val vodDidl = DlnaCastController.buildDidlLiteMetadata(endpoint.copy(isLive = false, mimeType = "video/mp4"))
        assertTrue(vodDidl.contains("DLNA.ORG_OP=01"))
        val soap = DlnaCastController.buildSoapEnvelope(
            serviceType = "urn:schemas-upnp-org:service:AVTransport:1",
            action = "SetAVTransportURI",
            innerXml = "<InstanceID>0</InstanceID>"
        )
        assertTrue(soap.contains("u:SetAVTransportURI"))

        // SSDP UPnP MediaRenderer (DLNA TV)
        val dlnaXml = """
            <root><device>
              <friendlyName>Samsung QLED 65</friendlyName>
              <modelName>QN65Q80</modelName>
              <UDN>uuid:samsung-tv-1</UDN>
              <serviceList>
                <service>
                  <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                  <controlURL>/upnp/control/AVTransport1</controlURL>
                </service>
                <service>
                  <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                  <controlURL>/upnp/control/RenderingControl1</controlURL>
                </service>
              </serviceList>
            </device></root>
        """.trimIndent()
        val parsedDlna = SsdpDiscoveryScanner.parseUpnpDeviceDescriptionXml(
            xml = dlnaXml,
            locationUrl = "http://192.168.1.55:9197/dmr",
            fallbackHost = "192.168.1.55"
        )
        assertNotNull(parsedDlna)
        assertEquals(CastProtocol.DLNA, parsedDlna?.protocol)
        assertEquals("Samsung QLED 65", parsedDlna?.name)
        assertEquals("http://192.168.1.55:9197/upnp/control/AVTransport1", parsedDlna?.controlUrl)

        // SSDP UPnP Kodi detection
        val kodiXml = dlnaXml.replace("Samsung QLED 65", "Kodi (Wohnzimmer)")
        val parsedKodi = SsdpDiscoveryScanner.parseUpnpDeviceDescriptionXml(
            xml = kodiXml,
            locationUrl = "http://192.168.1.60:1423/description.xml",
            fallbackHost = "192.168.1.60"
        )
        assertEquals(CastProtocol.KODI, parsedKodi?.protocol)
        assertEquals("http://192.168.1.60:8080/jsonrpc", parsedKodi?.controlUrl)

        // Roku XML + Play on Roku URL
        val rokuXml = """
            <device-info>
              <user-device-name>Roku Ultra</user-device-name>
              <model-name>4800X</model-name>
              <serial-number>RK12345</serial-number>
            </device-info>
        """.trimIndent()
        val rokuDev = SsdpDiscoveryScanner.parseRokuDeviceInfoXml(rokuXml, "192.168.1.70", 8060)
        assertEquals(CastProtocol.ROKU, rokuDev.protocol)
        assertEquals("Roku Ultra", rokuDev.name)
        val rokuPath = RokuCastController.buildPlayOnRokuPath(endpoint, useLaunch = false)
        assertTrue(rokuPath.startsWith("/input/15985?t=v&u="))
        assertTrue(rokuPath.contains("videoFormat=hls"))

        // AirPlay payload
        val airplayBody = AirPlayCastController.buildPlayPayload(endpoint.streamUrl, 0.0)
        assertTrue(airplayBody.contains("Content-Location: ${endpoint.streamUrl}"))
        assertTrue(airplayBody.contains("Start-Position: 0.000000"))

        // Kodi JSON-RPC
        val kodiJson = JSONObject(KodiCastController.buildPlayerOpenJson(endpoint.streamUrl))
        assertEquals("2.0", kodiJson.getString("jsonrpc"))
        assertEquals("Player.Open", kodiJson.getString("method"))
        assertEquals(endpoint.streamUrl, kodiJson.getJSONObject("params").getJSONObject("item").getString("file"))

        // Direct CastV2 protobuf framing
        val castBytes = CastV2DirectController.encodeCastMessageProtobuf(
            sourceId = "sender-0",
            destinationId = "receiver-0",
            namespace = "urn:x-cast:com.google.cast.tp.connection",
            payloadUtf8 = """{"type":"CONNECT"}"""
        )
        assertTrue(castBytes.isNotEmpty())
        assertTrue(String(castBytes).contains("urn:x-cast:com.google.cast.tp.connection"))

        // Miracast intents
        val miracastIntents = MiracastSystemBridge.buildCastSettingsIntents()
        assertTrue(miracastIntents.any { it.action == Settings.ACTION_CAST_SETTINGS })
    }

    @Test
    fun universalCastManager_mergesMediaRouterAndNsdGoogleCastEntries() {
        UniversalCastManager.upsertDiscoveredDevice(
            CastDevice(
                id = "gcast_route_1",
                name = "Wohnzimmer TV",
                protocol = CastProtocol.GOOGLE_CAST,
                host = "",
                port = 8009,
                routeId = "route-1"
            )
        )
        UniversalCastManager.upsertDiscoveredDevice(
            CastDevice(
                id = "google_cast_192.168.1.99_8009",
                name = "Wohnzimmer TV",
                protocol = CastProtocol.GOOGLE_CAST,
                host = "192.168.1.99",
                port = 8009
            )
        )

        val devices = UniversalCastManager.uiState.value.discoveredDevices
        assertEquals(1, devices.size)
        assertEquals("route-1", devices.first().routeId)
        assertEquals("192.168.1.99", devices.first().host)
    }

    @Test
    fun uiConstraint_castIconOnlyAppearsInPlayerAndNeverInAppChrome() {
        val effects = MutableSharedFlow<KoolTvEffect>()
        composeRule.setContent {
            KoolTVTheme {
                KoolTvRootScreen(
                    uiState = KoolTvUiState(
                        isInstallationPinUnlocked = true,
                        storagePermissionPromptSeen = true,
                        selectedTab = NavigationTab.LIVE_TV,
                        activeStream = null
                    ),
                    effects = effects,
                    onIntent = {},
                    isTvDevice = false
                )
            }
        }
        composeRule.waitForIdle()
        // Without an active player, ZERO Cast buttons exist anywhere in the app chrome
        composeRule.onAllNodesWithTag("nexus_cast_button").assertCountEquals(0)
    }

    @Test
    fun uiConstraint_playerShowsSingleCastIconWhichOpensUniversalCastSheet() {
        val effects = MutableSharedFlow<KoolTvEffect>()
        composeRule.setContent {
            KoolTVTheme {
                KoolTvRootScreen(
                    uiState = KoolTvUiState(
                        isInstallationPinUnlocked = true,
                        storagePermissionPromptSeen = true,
                        selectedTab = NavigationTab.LIVE_TV,
                        activeStream = sampleLiveStream,
                        isPlayerFullscreen = false
                    ),
                    effects = effects,
                    onIntent = {},
                    isTvDevice = false
                )
            }
        }
        composeRule.waitForIdle()

        // Exactly ONE Cast icon button inside the player
        composeRule.onAllNodesWithTag("nexus_cast_button").assertCountEquals(1)
        composeRule.onNodeWithTag("nexus_cast_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Unified sheet opens with all 7 technologies accessible
        composeRule.onNodeWithTag("universal_cast_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("cast_sheet_list").performScrollToNode(hasTestTag("cast_web_option_button"))
        composeRule.onNodeWithTag("cast_web_option_button").assertIsDisplayed()
        composeRule.onNodeWithTag("cast_sheet_list").performScrollToNode(hasTestTag("cast_miracast_option_button"))
        composeRule.onNodeWithTag("cast_miracast_option_button").assertIsDisplayed()
        composeRule.onNodeWithTag("cast_sheet_list").performScrollToNode(hasTestTag("cast_manual_toggle_button"))
        composeRule.onNodeWithTag("cast_manual_toggle_button").assertIsDisplayed()
    }

    @Test
    fun universalCastSheet_rendersActiveSessionWebUrlAndDiscoveredDevices() {
        val activeWebDevice = CastDevice(
            id = "web_cast_local",
            name = "Web Browser",
            protocol = CastProtocol.WEB_CAST,
            host = "192.168.1.44",
            port = 49152
        )
        val dlnaDevice = CastDevice(
            id = "dlna_living_room",
            name = "LG OLED TV",
            protocol = CastProtocol.DLNA,
            host = "192.168.1.88",
            port = 1900,
            modelName = "OLED65C3"
        )
        var disconnectClicked = false

        composeRule.setContent {
            KoolTVTheme {
                UniversalCastSheet(
                    castState = CastUiState(
                        isSheetOpen = true,
                        isScanning = false,
                        discoveredDevices = listOf(dlnaDevice),
                        activeDevice = activeWebDevice,
                        connectionState = CastConnectionState.PLAYING,
                        isRemotePlaying = true,
                        webCastUrl = "http://192.168.1.44:49152/",
                        activeStreamTitle = "Das Erste HD"
                    ),
                    activeStream = sampleLiveStream,
                    onRefreshScan = {},
                    onSelectDevice = {},
                    onStartWebCast = {},
                    onLaunchMiracast = {},
                    onConnectManual = { _, _, _ -> },
                    onToggleRemotePlayPause = {},
                    onSeekRemoteBy = {},
                    onSetRemoteVolume = {},
                    onDisconnect = { disconnectClicked = true },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("cast_active_session_card").assertIsDisplayed()
        composeRule.onNodeWithTag("cast_web_url_card").assertIsDisplayed()
        composeRule.onNodeWithText("http://192.168.1.44:49152/").assertIsDisplayed()
        composeRule.onNodeWithTag("cast_disconnect_button").performClick()
        assertTrue(disconnectClicked)
        composeRule.onNodeWithTag("cast_sheet_list").performScrollToNode(hasTestTag("cast_device_item_dlna_living_room"))
        composeRule.onNodeWithTag("cast_device_item_dlna_living_room").assertIsDisplayed()
    }
}
