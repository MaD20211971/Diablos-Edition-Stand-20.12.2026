package com.example

import com.example.cast.CastDevice
import com.example.cast.CastDiagnosticAction
import com.example.cast.CastLanMediaServer
import com.example.cast.CastMediaEndpoint
import com.example.cast.CastProtocol
import com.example.cast.DlnaCompatibilityEngine
import com.example.cast.DlnaDeviceProfile
import com.example.cast.SsdpDiscoveryScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastCompatibilityUnitTest {

    @Test
    fun dlnaProfileDetection_identifiesMajorTvAndAudioManufacturers() {
        assertEquals(
            DlnaDeviceProfile.SAMSUNG_TIZEN,
            DlnaDeviceProfile.detect("Samsung Electronics", "QE65S95C", "[TV] Samsung QLED")
        )
        assertEquals(
            DlnaDeviceProfile.LG_WEBOS,
            DlnaDeviceProfile.detect("LG Electronics", "OLED65C3", "LG WebOS TV")
        )
        assertEquals(
            DlnaDeviceProfile.SONY_BRAVIA,
            DlnaDeviceProfile.detect("Sony Corporation", "KD-65A95L", "BRAVIA 4K")
        )
        assertEquals(
            DlnaDeviceProfile.PHILIPS,
            DlnaDeviceProfile.detect("TP Vision", "55OLED808", "Philips Ambilight TV")
        )
        assertEquals(
            DlnaDeviceProfile.PANASONIC,
            DlnaDeviceProfile.detect("Panasonic", "TX-55LZW2004", "VIERA TV")
        )
        assertEquals(
            DlnaDeviceProfile.HISENSE_VIDAA,
            DlnaDeviceProfile.detect("Hisense", "65U8KQ", "VIDAA Smart TV")
        )
        assertEquals(
            DlnaDeviceProfile.ANDROID_FIRE_TV,
            DlnaDeviceProfile.detect("NVIDIA", "SHIELD Android TV", "Wohnzimmer Shield")
        )
        assertEquals(
            DlnaDeviceProfile.AV_RECEIVER,
            DlnaDeviceProfile.detect("Denon", "AVR-X3800H", "Wohnzimmer AVR")
        )
        assertEquals(
            DlnaDeviceProfile.XBOX_CONSOLE,
            DlnaDeviceProfile.detect("Microsoft Corporation", "Xbox Series X", "Xbox")
        )
    }

    @Test
    fun upnpXmlParser_handlesUrlBaseNestedDeviceListAndAvTransportV2() {
        val xml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <URLBase>http://192.168.178.42:52323/dmr/</URLBase>
              <device>
                <deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType>
                <friendlyName>Sony Bravia Root</friendlyName>
                <manufacturer>Sony Corporation</manufacturer>
                <modelName>XR-65A80L</modelName>
                <UDN>uuid:sony-root-1</UDN>
                <deviceList>
                  <device>
                    <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
                    <friendlyName>Sony MediaServer</friendlyName>
                    <UDN>uuid:sony-ms-1</UDN>
                    <serviceList>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                        <controlURL>cds_control</controlURL>
                      </service>
                    </serviceList>
                  </device>
                  <device>
                    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:2</deviceType>
                    <friendlyName>BRAVIA Wohnzimmer</friendlyName>
                    <manufacturer>Sony Corporation</manufacturer>
                    <modelName>XR-65A80L</modelName>
                    <UDN>uuid:sony-dmr-2</UDN>
                    <serviceList>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType>
                        <controlURL>avt_control</controlURL>
                      </service>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:RenderingControl:2</serviceType>
                        <controlURL>/upnp/control/rcs2</controlURL>
                      </service>
                    </serviceList>
                  </device>
                </deviceList>
              </device>
            </root>
        """.trimIndent()

        val parsed = SsdpDiscoveryScanner.parseUpnpDeviceDescriptionXml(
            xml = xml,
            locationUrl = "http://192.168.178.42:52323/dmr.xml",
            fallbackHost = "192.168.178.42"
        )
        assertNotNull(parsed)
        assertEquals(CastProtocol.DLNA, parsed?.protocol)
        assertEquals("BRAVIA Wohnzimmer", parsed?.name)
        assertEquals(DlnaDeviceProfile.SONY_BRAVIA, parsed?.dlnaProfile)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:2", parsed?.avTransportServiceType)
        assertEquals("urn:schemas-upnp-org:service:RenderingControl:2", parsed?.renderingControlServiceType)
        assertEquals("http://192.168.178.42:52323/dmr/avt_control", parsed?.controlUrl)
        assertEquals("http://192.168.178.42:52323/upnp/control/rcs2", parsed?.renderingControlUrl)
    }

    @Test
    fun dlnaAttemptMatrix_prioritizesTsBridgeForSamsungLiveAndHlsForLgWebOs() {
        val liveEndpoint = CastMediaEndpoint(
            token = "tok1",
            lanIp = "192.168.1.10",
            port = 40000,
            streamUrl = "http://192.168.1.10:40000/cast/stream/tok1.m3u8",
            tsBridgeStreamUrl = "http://192.168.1.10:40000/cast/ts/tok1.ts",
            webReceiverUrl = "http://192.168.1.10:40000/",
            mimeType = "application/vnd.apple.mpegurl",
            title = "Das Erste HD",
            subtitle = "Live",
            isLive = true,
            posterUrl = ""
        )

        val samsungTv = CastDevice(
            id = "dlna_samsung",
            name = "[TV] Samsung QLED",
            protocol = CastProtocol.DLNA,
            host = "192.168.1.50",
            port = 9197,
            controlUrl = "http://192.168.1.50:9197/upnp/control/AVTransport1",
            dlnaProfile = DlnaDeviceProfile.SAMSUNG_TIZEN
        )
        val samsungAttempts = DlnaCompatibilityEngine.buildCompatibilityAttempts(
            device = samsungTv,
            endpoint = liveEndpoint,
            preferTsBridge = true
        )
        assertTrue(samsungAttempts.size >= 3)
        assertTrue(samsungAttempts.first().usesTsBridge)
        assertEquals("video/mp2t", samsungAttempts.first().mimeType)
        assertEquals(liveEndpoint.tsBridgeStreamUrl, samsungAttempts.first().mediaUrl)
        assertTrue(samsungAttempts.first().didlLiteXml.orEmpty().contains("object.item.videoItem.videoBroadcast"))

        val lgTv = samsungTv.copy(
            id = "dlna_lg",
            name = "LG OLED65C3",
            dlnaProfile = DlnaDeviceProfile.LG_WEBOS
        )
        val lgAttempts = DlnaCompatibilityEngine.buildCompatibilityAttempts(
            device = lgTv,
            endpoint = liveEndpoint,
            preferTsBridge = true
        )
        assertFalse(lgAttempts.first().usesTsBridge)
        assertEquals("application/vnd.apple.mpegurl", lgAttempts.first().mimeType)
        assertTrue(lgAttempts.any { it.usesTsBridge && it.mimeType == "video/mp2t" })

        val radioEndpoint = liveEndpoint.copy(
            streamUrl = "http://192.168.1.10:40000/cast/stream/tok1.mp3",
            mimeType = "audio/mpeg",
            isAudioOnly = true,
            title = "ROCK ANTENNE"
        )
        val audioAttempts = DlnaCompatibilityEngine.buildCompatibilityAttempts(
            device = samsungTv,
            endpoint = radioEndpoint,
            preferTsBridge = true
        )
        assertTrue(audioAttempts.first().didlLiteXml.orEmpty().contains("object.item.audioItem.audioBroadcast"))
    }

    @Test
    fun hlsPlaylistParser_extractsSegmentsSequenceAndAes128Key() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:420
            #EXT-X-KEY:METHOD=AES-128,URI="keys/live.key",IV=0x000000000000000000000000000001A4
            #EXTINF:6.0,
            seg_420.ts
            #EXTINF:6.0,
            https://cdn.example.invalid/live/seg_421.ts
        """.trimIndent()

        val parsed = CastLanMediaServer.parseHlsMediaPlaylist(
            playlistText = m3u8,
            baseUrl = "https://stream.example.invalid/hls/playlist.m3u8"
        )
        assertEquals(6, parsed.targetDurationSec)
        assertFalse(parsed.isEndList)
        assertEquals(2, parsed.segments.size)
        assertEquals(420L, parsed.segments[0].mediaSequence)
        assertEquals("https://stream.example.invalid/hls/seg_420.ts", parsed.segments[0].url)
        assertEquals("AES-128", parsed.segments[0].keySpec?.method)
        assertEquals("https://stream.example.invalid/hls/keys/live.key", parsed.segments[0].keySpec?.keyUri)
        assertEquals(16, parsed.segments[0].keySpec?.explicitIv?.size)
        assertEquals(421L, parsed.segments[1].mediaSequence)
        assertEquals("https://cdn.example.invalid/live/seg_421.ts", parsed.segments[1].url)
    }

    @Test
    fun dlnaHeadersTimeFormattingAndDiagnostics_matchUpnpSpec() {
        val liveTsFeatures = CastLanMediaServer.buildDlnaContentFeaturesHeader("video/mp2t", isLive = true)
        assertTrue(liveTsFeatures.contains("DLNA.ORG_PN=MPEG_TS_HD_EU_ISO"))
        assertTrue(liveTsFeatures.contains("DLNA.ORG_OP=00"))

        val vodMp4Features = CastLanMediaServer.buildDlnaContentFeaturesHeader("video/mp4", isLive = false)
        assertTrue(vodMp4Features.contains("DLNA.ORG_PN=AVC_MP4_HP_HD_AAC"))
        assertTrue(vodMp4Features.contains("DLNA.ORG_OP=01"))

        assertEquals(3_723_000L, DlnaCompatibilityEngine.parseUpnpTimeToMs("01:02:03"))
        assertEquals(0L, DlnaCompatibilityEngine.parseUpnpTimeToMs("NOT_IMPLEMENTED"))
        assertEquals("01:02:03", DlnaCompatibilityEngine.formatUpnpTime(3_723L))

        val tv = CastDevice(
            id = "dlna_1",
            name = "Samsung QLED",
            protocol = CastProtocol.DLNA,
            host = "192.168.1.50"
        )
        val diag714 = DlnaCompatibilityEngine.buildDiagnosticForError(
            tv,
            DlnaCompatibilityEngine.DlnaSoapException("SetAVTransportURI", 500, 714, "Illegal MIME-Type")
        )
        assertEquals(CastDiagnosticAction.OPEN_WEB_CAST, diag714.suggestedAction)
        assertTrue(diag714.title.contains("714"))

        val diag716 = DlnaCompatibilityEngine.buildDiagnosticForError(
            tv,
            DlnaCompatibilityEngine.DlnaSoapException("SetAVTransportURI", 500, 716, "Resource not found")
        )
        assertEquals(CastDiagnosticAction.RESCAN_DEVICES, diag716.suggestedAction)
        assertTrue(diag716.title.contains("716"))
    }

    @Test
    fun castV2Reader_handlesEofOversizedLengthAndValidFrame() {
        val eofStream = java.io.DataInputStream(java.io.ByteArrayInputStream(ByteArray(0)))
        assertTrue(
            com.example.cast.CastV2DirectController.readCastFrameResult(eofStream)
                is com.example.cast.CastV2DirectController.CastFrameReadResult.Closed
        )

        val zeroLenOut = java.io.ByteArrayOutputStream().apply {
            java.io.DataOutputStream(this).writeInt(0)
        }
        val zeroLenIn = java.io.DataInputStream(java.io.ByteArrayInputStream(zeroLenOut.toByteArray()))
        assertTrue(
            com.example.cast.CastV2DirectController.readCastFrameResult(zeroLenIn)
                is com.example.cast.CastV2DirectController.CastFrameReadResult.Closed
        )

        val hugeLenOut = java.io.ByteArrayOutputStream().apply {
            java.io.DataOutputStream(this).writeInt(1024 * 1024)
        }
        val hugeLenIn = java.io.DataInputStream(java.io.ByteArrayInputStream(hugeLenOut.toByteArray()))
        assertTrue(
            com.example.cast.CastV2DirectController.readCastFrameResult(hugeLenIn)
                is com.example.cast.CastV2DirectController.CastFrameReadResult.Closed
        )

        val encoded = com.example.cast.CastV2DirectController.encodeCastMessageProtobuf(
            sourceId = "sender-0",
            destinationId = "receiver-0",
            namespace = "urn:x-cast:com.google.cast.tp.heartbeat",
            payloadUtf8 = "{\"type\":\"PONG\"}"
        )
        val validOut = java.io.ByteArrayOutputStream().apply {
            val dos = java.io.DataOutputStream(this)
            dos.writeInt(encoded.size)
            dos.write(encoded)
        }
        val validIn = java.io.DataInputStream(java.io.ByteArrayInputStream(validOut.toByteArray()))
        val frameResult = com.example.cast.CastV2DirectController.readCastFrameResult(validIn)
        assertTrue(frameResult is com.example.cast.CastV2DirectController.CastFrameReadResult.Frame)
        val frame = frameResult as com.example.cast.CastV2DirectController.CastFrameReadResult.Frame
        assertEquals("urn:x-cast:com.google.cast.tp.heartbeat", frame.namespace)
        assertEquals("{\"type\":\"PONG\"}", frame.payload)
    }
}

