package com.example.player

import com.example.iptv.data.model.CachingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveBufferConfigTest {

    @Before
    fun setUp() {
        LiveBufferSettings.resetForTesting(LiveBufferMode.STABLE_30S)
    }

    @Test
    fun fromStorageKey_defaultsToStable30s() {
        assertEquals(LiveBufferMode.STABLE_30S, LiveBufferMode.fromStorageKey(null))
        assertEquals(LiveBufferMode.STABLE_30S, LiveBufferMode.fromStorageKey("invalid"))
        assertEquals(LiveBufferMode.FAST_15S, LiveBufferMode.fromStorageKey("FAST_15S"))
        assertEquals(LiveBufferMode.LARGE_60S, LiveBufferMode.fromStorageKey("large_60s"))
        assertEquals(LiveBufferMode.MAX_90S, LiveBufferMode.fromStorageKey("max_90s"))
        assertEquals(30_000L, LiveBufferMode.STABLE_30S.targetOffsetMs)
    }

    @Test
    fun forCacheLimit256Mb_usesSelectedLiveBufferModeTargetOffset() {
        val profile30 = LiveBufferProfile.forCacheLimit(256, 512, LiveBufferMode.STABLE_30S)
        assertEquals(30_000L, profile30.liveTargetOffsetMs)
        assertEquals(105_000, profile30.minBufferMs)
        assertEquals(210_000, profile30.maxBufferMs)
        assertEquals(30_000, profile30.backBufferDurationMs)
        assertTrue(profile30.prioritizeTimeOverSizeThresholds)

        val profile60 = LiveBufferProfile.forCacheLimit(256, 512, LiveBufferMode.LARGE_60S)
        assertEquals(60_000L, profile60.liveTargetOffsetMs)
        assertEquals(135_000, profile60.minBufferMs)
        assertEquals(270_000, profile60.maxBufferMs)
        assertEquals(45_000, profile60.backBufferDurationMs)

        val profileZeroCache = LiveBufferProfile.forCacheLimit(0, 512, LiveBufferMode.STABLE_30S)
        assertEquals(30_000L, profileZeroCache.liveTargetOffsetMs)
        assertTrue(profileZeroCache.prioritizeTimeOverSizeThresholds)
        assertTrue(profileZeroCache.minBufferMs >= 90_000)
    }

    @Test
    fun adaptiveLiveSpeedConstants_allowBufferBuildupWithoutAggressiveCatchup() {
        assertEquals(0.95f, LiveBufferProfile.LIVE_MIN_PLAYBACK_SPEED, 0.001f)
        assertEquals(1.01f, LiveBufferProfile.LIVE_MAX_PLAYBACK_SPEED, 0.001f)
        assertEquals(6_000L, LiveBufferProfile.LIVE_REBUFFER_OFFSET_INCREMENT_MS)
        assertEquals(30_000L, LiveBufferProfile.LIVE_TARGET_OFFSET_MS)
    }

    @Test
    fun resolveIptvBufferDurationsMs_doesNotClampStableOrWeakInternetTo30s60s() {
        val stable = resolveIptvBufferDurationsMs(
            cachingModeMinMs = CachingMode.STABLE.minBufferMs,
            cachingModeMaxMs = CachingMode.STABLE.maxBufferMs,
            cachingModePlaybackMs = CachingMode.STABLE.bufferForPlaybackMs,
            liveBufferMode = LiveBufferMode.STABLE_30S
        )
        assertEquals(90_000, stable.minBufferMs)
        assertEquals(210_000, stable.maxBufferMs)
        assertEquals(5_000, stable.bufferForPlaybackMs)
        assertEquals(10_000, stable.bufferForPlaybackAfterRebufferMs)
        assertEquals(30_000, stable.backBufferDurationMs)

        val weakInternet = resolveIptvBufferDurationsMs(
            cachingModeMinMs = CachingMode.WEAK_INTERNET.minBufferMs,
            cachingModeMaxMs = CachingMode.WEAK_INTERNET.maxBufferMs,
            cachingModePlaybackMs = CachingMode.WEAK_INTERNET.bufferForPlaybackMs,
            liveBufferMode = LiveBufferMode.FAST_15S
        )
        assertEquals(90_000, weakInternet.minBufferMs)
        assertEquals(240_000, weakInternet.maxBufferMs)
        assertTrue(weakInternet.minBufferMs > 30_000)
        assertTrue(weakInternet.maxBufferMs > 60_000)
    }

    @Test
    fun evaluateLiveBufferStatus_detectsServerWindowCapAndHealthyReserve() {
        val capped = evaluateLiveBufferStatus(
            bufferedSecondsAhead = 18,
            targetSeconds = 30,
            isDynamicLiveWindow = true,
            liveWindowDurationMs = 20_000L,
            currentLiveOffsetMs = 19_000L
        )
        assertTrue(capped.isServerWindowLimited)
        assertEquals(LiveBufferHealth.SERVER_LIMITED, capped.health)
        assertEquals("Puffer: 18s (Max)", capped.displayText)

        val healthy = evaluateLiveBufferStatus(
            bufferedSecondsAhead = 28,
            targetSeconds = 30,
            isDynamicLiveWindow = true,
            liveWindowDurationMs = 120_000L,
            currentLiveOffsetMs = 30_000L
        )
        assertFalse(healthy.isServerWindowLimited)
        assertEquals(LiveBufferHealth.HEALTHY, healthy.health)
        assertEquals("Puffer: 28s / 30s", healthy.displayText)

        val building = evaluateLiveBufferStatus(
            bufferedSecondsAhead = 12,
            targetSeconds = 30,
            isDynamicLiveWindow = true,
            liveWindowDurationMs = 120_000L,
            currentLiveOffsetMs = 30_000L
        )
        assertFalse(building.isServerWindowLimited)
        assertEquals(LiveBufferHealth.BUILDING_OR_LOW, building.health)
        assertEquals("Puffer: 12s / 30s", building.displayText)

        val critical = evaluateLiveBufferStatus(
            bufferedSecondsAhead = 2,
            targetSeconds = 30,
            isDynamicLiveWindow = false,
            liveWindowDurationMs = 0L,
            currentLiveOffsetMs = -1L
        )
        assertEquals(LiveBufferHealth.CRITICAL, critical.health)
        assertEquals("Puffer: 2s / 30s", critical.displayText)
    }
}
