package com.example.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TimeshiftRingBufferTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun profileDefaults_matchStandard5GbAndTvLight1Gb() {
        val fiveGb = 5L * 1024L * 1024L * 1024L
        val oneGb = 1L * 1024L * 1024L * 1024L

        assertEquals(fiveGb, TimeshiftProfile.STANDARD.ringBufferLimitBytes)
        assertEquals(oneGb, TimeshiftProfile.ANDROID_TV_LIGHT.ringBufferLimitBytes)
        assertTrue(TimeshiftProfile.ANDROID_TV_LIGHT.targetRamBufferBytes < TimeshiftProfile.STANDARD.targetRamBufferBytes)
        assertTrue(TimeshiftProfile.ANDROID_TV_LIGHT.maxBufferMs < TimeshiftProfile.STANDARD.maxBufferMs)
        assertEquals(TimeshiftProfile.STANDARD, TimeshiftProfile.fromStorageKey("unknown"))
        assertEquals(TimeshiftProfile.ANDROID_TV_LIGHT, TimeshiftProfile.fromStorageKey("tv_light_1gb"))
    }

    @Test
    fun hlsRingBuffer_evictsOldestSegmentsByFifoWhenLimitExceeded() {
        val dir = tempFolder.newFolder("timeshift_hls")
        val store = TimeshiftRingBufferStore(
            rootDir = dir,
            limitBytes = 250L,
            minFreeDiskReserveBytes = 0L,
            chunkTargetBytes = 64L,
            availableSpaceProvider = { Long.MAX_VALUE }
        )

        val seg1 = store.writeHlsSegment("1", ByteArray(100) { 1 }, 4.0, "ts")
        val seg2 = store.writeHlsSegment("2", ByteArray(100) { 2 }, 4.0, "ts")
        val seg3 = store.writeHlsSegment("3", ByteArray(100) { 3 }, 4.0, "ts")

        assertNotNull(seg1)
        assertNotNull(seg2)
        assertNotNull(seg3)

        val stats = store.getStats()
        assertEquals(2, stats.segmentCount)
        assertEquals(200L, stats.usedBytes)
        assertEquals(1, stats.evictedCount)
        assertEquals(8_000L, stats.bufferedDurationMs)
        assertEquals(1L, stats.firstMediaSequence)
        assertFalse(seg1!!.file.exists())
        assertTrue(seg2!!.file.exists())
        assertTrue(seg3!!.file.exists())
    }

    @Test
    fun chunkRingBuffer_evictsOldestChunksAndClampsReadOffset() {
        val dir = tempFolder.newFolder("timeshift_chunks")
        val store = TimeshiftRingBufferStore(
            rootDir = dir,
            limitBytes = 25L,
            minFreeDiskReserveBytes = 0L,
            chunkTargetBytes = 10L,
            availableSpaceProvider = { Long.MAX_VALUE }
        )

        // Write 40 bytes across 4 chunks of 10 bytes each -> oldest chunks evicted
        val payload = ByteArray(40) { idx -> idx.toByte() }
        store.appendStreamBytes(payload, 0, 10)
        store.appendStreamBytes(payload, 10, 10)
        store.appendStreamBytes(payload, 20, 10)
        store.appendStreamBytes(payload, 30, 10)

        val stats = store.getStats()
        assertTrue(stats.usedBytes <= 25L)
        assertTrue(stats.evictedCount >= 1)
        assertEquals(40L, stats.totalStreamBytesWritten)
        assertTrue(stats.oldestAvailableByteOffset > 0L)

        val readBuf = ByteArray(10)
        val (bytesRead, actualByteOffset) = store.readStreamAtOffset(requestedByteOffset = 0L, outBuffer = readBuf)
        assertEquals(stats.oldestAvailableByteOffset, actualByteOffset)
        assertTrue(bytesRead > 0)
        assertEquals(payload[actualByteOffset.toInt()], readBuf[0])
    }

    @Test
    fun ringBuffer_respectsMinFreeDiskReserveGuard() {
        val dir = tempFolder.newFolder("timeshift_reserve")
        var simulatedFreeSpace = 5_000L
        val store = TimeshiftRingBufferStore(
            rootDir = dir,
            limitBytes = 10_000L,
            minFreeDiskReserveBytes = 1_000L,
            chunkTargetBytes = 100L,
            availableSpaceProvider = { simulatedFreeSpace }
        )

        store.writeHlsSegment("a", ByteArray(300) { 10 }, 2.0, "ts")
        store.writeHlsSegment("b", ByteArray(300) { 20 }, 2.0, "ts")
        // Simulate low free disk space below reserve
        simulatedFreeSpace = 500L
        store.writeHlsSegment("c", ByteArray(300) { 30 }, 2.0, "ts")

        val stats = store.getStats()
        assertTrue(stats.evictedCount >= 1)
        assertTrue(stats.segmentCount <= 2)
    }

    @Test
    fun deleteDirectoryContentsSafely_removesNestedFilesAndReturnsCount() {
        val dir = tempFolder.newFolder("timeshift_cleanup")
        val f1 = File(dir, "seg_1.ts").apply { writeBytes(ByteArray(32)) }
        val nestedDir = File(dir, "sub").apply { mkdirs() }
        val f2 = File(nestedDir, "seg_2.ts").apply { writeBytes(ByteArray(32)) }
        assertTrue(f1.exists() && f2.exists())

        val deleted = TimeshiftRingBufferStore.deleteDirectoryContentsSafely(dir)
        assertTrue(deleted >= 2)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun sanitizeSegmentId_blocksPathTraversal() {
        assertEquals("secret", TimeshiftRingBufferStore.sanitizeSegmentId("../secret"))
        assertEquals("ab", TimeshiftRingBufferStore.sanitizeSegmentId("a/b"))
        assertEquals("ab", TimeshiftRingBufferStore.sanitizeSegmentId("a\\b"))
        assertNull(TimeshiftRingBufferStore.sanitizeSegmentId(""))
        assertNull(TimeshiftRingBufferStore.sanitizeSegmentId("../../../"))
        assertNull(TimeshiftRingBufferStore.sanitizeSegmentId("a".repeat(65)))
        assertEquals("seg_001-a", TimeshiftRingBufferStore.sanitizeSegmentId("seg_001-a"))
    }

    @Test
    fun statusFormatting_matchesExpectedHudStrings() {
        val live = TimeshiftStatus(
            mode = TimeshiftPlaybackMode.LIVE,
            profile = TimeshiftProfile.STANDARD,
            isActive = true,
            isProxySupported = true,
            bufferUsedBytes = 128L * 1024L * 1024L,
            bufferLimitBytes = TimeshiftProfile.STANDARD.ringBufferLimitBytes
        )
        assertEquals("LIVE", live.formatPrimaryBadgeText())
        assertFalse(live.isDelayedFromLive)
        assertTrue(live.formatCompactStatusLine().contains("STD 5GB"))

        val paused = live.copy(
            mode = TimeshiftPlaybackMode.PAUSED,
            behindLiveMs = 83_000L,
            profile = TimeshiftProfile.ANDROID_TV_LIGHT
        )
        assertEquals("PAUSIERT -01:23", paused.formatPrimaryBadgeText())
        assertTrue(paused.isDelayedFromLive)
        assertTrue(paused.formatCompactStatusLine().contains("LIGHT 1GB"))

        val timeshift = live.copy(
            mode = TimeshiftPlaybackMode.TIMESHIFT,
            behindLiveMs = 45_000L
        )
        assertEquals("TIMESHIFT -00:45", timeshift.formatPrimaryBadgeText())
        assertTrue(timeshift.isDelayedFromLive)
    }

    @Test
    fun streamProxyGuards_rejectNonHttpAndUnsupportedDrm() {
        assertTrue(TimeshiftStreamProxy.isProxyableScheme("https://example.com/live.m3u8"))
        assertTrue(TimeshiftStreamProxy.isProxyableScheme("http://192.0.2.1/stream.ts"))
        assertFalse(TimeshiftStreamProxy.isProxyableScheme("file:///sdcard/video.mp4"))
        assertFalse(TimeshiftStreamProxy.isProxyableScheme("content://media/external/video/1"))
        assertFalse(TimeshiftStreamProxy.isProxyableScheme("rtsp://example.com/stream"))

        assertFalse(TimeshiftStreamProxy.hasUnsupportedDrm("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\""))
        assertTrue(TimeshiftStreamProxy.hasUnsupportedDrm("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://drm\""))
        assertTrue(TimeshiftStreamProxy.hasUnsupportedDrm("#EXTM3U\n#EXT-X-SESSION-KEY:KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\""))
    }

    @Test
    fun isLocalLoopbackUrl_matchesOnlyLoopbackHttpUrls() {
        assertTrue(TimeshiftStreamProxy.isLocalLoopbackUrl("http://127.0.0.1:45678/ts/abc/index.m3u8"))
        assertTrue(TimeshiftStreamProxy.isLocalLoopbackUrl("http://localhost:8080/ts/abc/stream.ts"))
        assertTrue(TimeshiftStreamProxy.isLocalLoopbackUrl("http://[::1]:8080/ts/abc/stream.ts"))
        assertFalse(TimeshiftStreamProxy.isLocalLoopbackUrl("https://example.com/live.m3u8"))
        assertFalse(TimeshiftStreamProxy.isLocalLoopbackUrl("http://192.168.1.10:8080/live.ts"))
    }

    @Test
    fun isHlsManifestBytes_detectsBomAndWhitespaceAndRejectsTsBytes() {
        val plain = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray(Charsets.UTF_8)
        assertTrue(TimeshiftStreamProxy.isHlsManifestBytes(plain, plain.size))

        val withBomAndSpace = "\uFEFF  \n#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n".toByteArray(Charsets.UTF_8)
        assertTrue(TimeshiftStreamProxy.isHlsManifestBytes(withBomAndSpace, withBomAndSpace.size))

        val tsPacket = ByteArray(188) { idx -> if (idx == 0) 0x47 else 0x00 }
        assertFalse(TimeshiftStreamProxy.isHlsManifestBytes(tsPacket, tsPacket.size))
        assertFalse(TimeshiftStreamProxy.isHlsManifestBytes(plain, 0))
    }

    @Test
    fun selectNextHlsSegmentIndices_enforcesForwardOnlyOrderingAndRolloverDiscontinuity() {
        // Initial poll picks last 3 segments without discontinuity
        assertEquals(
            Triple(5, 8, false),
            TimeshiftStreamProxy.selectNextHlsSegmentIndices(
                segmentCount = 8,
                lastSeenIndex = -1,
                initialStartSelected = false
            )
        )
        // Subsequent poll picks strictly segments after lastSeenIndex
        assertEquals(
            Triple(6, 8, false),
            TimeshiftStreamProxy.selectNextHlsSegmentIndices(
                segmentCount = 8,
                lastSeenIndex = 5,
                initialStartSelected = true
            )
        )
        // No new segments when already at tail
        assertEquals(
            Triple(8, 8, false),
            TimeshiftStreamProxy.selectNextHlsSegmentIndices(
                segmentCount = 8,
                lastSeenIndex = 7,
                initialStartSelected = true
            )
        )
        // Full playlist rollover picks last 3 and marks discontinuity on first segment
        assertEquals(
            Triple(5, 8, true),
            TimeshiftStreamProxy.selectNextHlsSegmentIndices(
                segmentCount = 8,
                lastSeenIndex = -1,
                initialStartSelected = true
            )
        )
        // Empty playlist
        assertEquals(
            Triple(0, 0, false),
            TimeshiftStreamProxy.selectNextHlsSegmentIndices(
                segmentCount = 0,
                lastSeenIndex = -1,
                initialStartSelected = false
            )
        )
    }
}
