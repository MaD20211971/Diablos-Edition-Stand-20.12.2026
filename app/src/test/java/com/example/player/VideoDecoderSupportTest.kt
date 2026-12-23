package com.example.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VideoDecoderSupportTest {

    @Before
    fun setUp() {
        VideoDecoderSupport.resetForTesting(mode = VideoDecoderMode.AUTO, useTextureView = false)
    }

    @Test
    fun fromStorageKey_handlesValidUnknownAndNull() {
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStorageKey("auto"))
        assertEquals(VideoDecoderMode.HARDWARE, VideoDecoderMode.fromStorageKey("HARDWARE"))
        assertEquals(VideoDecoderMode.SOFTWARE, VideoDecoderMode.fromStorageKey("Software"))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStorageKey("unknown_mode"))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStorageKey(null))
    }

    @Test
    fun isSoftwareCodecName_distinguishesSoftwareAndHardwareCodecs() {
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("c2.android.avc.decoder"))
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("OMX.google.hevc.decoder"))
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("c2.vendor.h264.sw.decoder"))
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("ffmpeg.video.avc"))
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("c2.android.av1-dav1d.decoder"))
        assertTrue(VideoDecoderSupport.isSoftwareCodecName("libvpx.vp9"))

        assertFalse(VideoDecoderSupport.isSoftwareCodecName("c2.exynos.h264.decoder"))
        assertFalse(VideoDecoderSupport.isSoftwareCodecName("OMX.qcom.video.decoder.avc"))
        assertFalse(VideoDecoderSupport.isSoftwareCodecName("c2.nvidia.h264.decoder"))
        assertFalse(VideoDecoderSupport.isSoftwareCodecName(""))
        assertFalse(VideoDecoderSupport.isSoftwareCodecName("   "))
    }

    @Test
    fun resolveEffectiveMode_appliesAutoFallbackOnlyForAutoMode() {
        assertEquals(
            VideoDecoderMode.AUTO,
            VideoDecoderSupport.resolveEffectiveMode(VideoDecoderMode.AUTO, false)
        )
        assertEquals(
            VideoDecoderMode.SOFTWARE,
            VideoDecoderSupport.resolveEffectiveMode(VideoDecoderMode.AUTO, true)
        )
        assertEquals(
            VideoDecoderMode.HARDWARE,
            VideoDecoderSupport.resolveEffectiveMode(VideoDecoderMode.HARDWARE, true)
        )
        assertEquals(
            VideoDecoderMode.SOFTWARE,
            VideoDecoderSupport.resolveEffectiveMode(VideoDecoderMode.SOFTWARE, false)
        )
    }

    @Test
    fun handleDecoderFailure_inAutoMode_triggersSoftwareFallbackAndRebuild() {
        assertEquals(0, VideoDecoderSupport.decoderRebuildRevision.value)
        assertFalse(VideoDecoderSupport.autoFallbackActiveInSession.value)

        VideoDecoderSupport.handleDecoderFailure("ERROR_CODE_DECODER_INIT_FAILED: nouveau init error")

        assertTrue(VideoDecoderSupport.autoFallbackActiveInSession.value)
        assertEquals(VideoDecoderMode.SOFTWARE, VideoDecoderSupport.effectiveMode())
        assertTrue(VideoDecoderSupport.isEffectivelySoftware())
        assertEquals(1, VideoDecoderSupport.decoderRebuildRevision.value)
        assertNotNull(VideoDecoderSupport.lastDecoderError.value)
        assertTrue(VideoDecoderSupport.lastDecoderError.value!!.contains("Auto-Fallback"))

        // Second error in software mode must not bump rebuild revision endlessly
        VideoDecoderSupport.handleDecoderFailure("second error")
        assertEquals(1, VideoDecoderSupport.decoderRebuildRevision.value)
        assertEquals("second error", VideoDecoderSupport.lastDecoderError.value)
    }

    @Test
    fun handleDecoderFailure_inHardwareMode_reportsErrorWithoutAutoSwitch() {
        VideoDecoderSupport.resetForTesting(mode = VideoDecoderMode.HARDWARE)

        VideoDecoderSupport.handleDecoderFailure("ERROR_CODE_DECODING_FAILED")

        assertFalse(VideoDecoderSupport.autoFallbackActiveInSession.value)
        assertEquals(VideoDecoderMode.HARDWARE, VideoDecoderSupport.effectiveMode())
        assertEquals(0, VideoDecoderSupport.decoderRebuildRevision.value)
        assertEquals("ERROR_CODE_DECODING_FAILED", VideoDecoderSupport.lastDecoderError.value)
    }

    @Test
    fun reportDecoderInitialized_updatesStateAndClearsLastError() {
        VideoDecoderSupport.handleDecoderFailure("init failed")
        assertNotNull(VideoDecoderSupport.lastDecoderError.value)

        VideoDecoderSupport.reportDecoderInitialized("c2.android.avc.decoder")
        assertEquals("c2.android.avc.decoder", VideoDecoderSupport.activeVideoDecoderName.value)
        assertTrue(VideoDecoderSupport.activeVideoDecoderIsSoftware.value)
        assertNull(VideoDecoderSupport.lastDecoderError.value)

        VideoDecoderSupport.reportDecoderInitialized("c2.qti.avc.decoder")
        assertEquals("c2.qti.avc.decoder", VideoDecoderSupport.activeVideoDecoderName.value)
        assertFalse(VideoDecoderSupport.activeVideoDecoderIsSoftware.value)
    }

    @Test
    fun isDecoderFailure_matchesDecoderCodesAndHeuristics_excludesNetworkErrors() {
        assertTrue(
            VideoDecoderSupport.isDecoderFailure(
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                null,
                null
            )
        )
        assertTrue(
            VideoDecoderSupport.isDecoderFailure(
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                null,
                null
            )
        )
        assertTrue(
            VideoDecoderSupport.isDecoderFailure(
                PlaybackException.ERROR_CODE_UNSPECIFIED,
                "MediaCodecVideoRenderer error: dequeueOutputBuffer failed",
                "IllegalStateException"
            )
        )
        assertFalse(
            VideoDecoderSupport.isDecoderFailure(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                "Unable to resolve host",
                "UnknownHostException"
            )
        )
    }

    @Test
    fun isX86Architecture_detectsX86AndAndroidX86Builds() {
        assertTrue(VideoDecoderSupport.isX86Architecture(listOf("x86_64", "x86")))
        assertTrue(VideoDecoderSupport.isX86Architecture(listOf("arm64-v8a"), hardware = "android_x86_64"))
        assertTrue(VideoDecoderSupport.isX86Architecture(listOf("arm64-v8a"), model = "Bliss OS PC"))
        assertFalse(VideoDecoderSupport.isX86Architecture(listOf("arm64-v8a", "armeabi-v7a"), "tensor", "Pixel 8"))
    }

    @Test
    fun formatDiagnosticLine_formatsActiveCodecAndWaitingState() {
        assertEquals(
            "SW: c2.android.avc.decoder • SurfaceView",
            VideoDecoderSupport.formatDiagnosticLine("c2.android.avc.decoder", true, VideoDecoderMode.SOFTWARE)
        )
        assertEquals(
            "HW: c2.qti.avc.decoder • SurfaceView",
            VideoDecoderSupport.formatDiagnosticLine("c2.qti.avc.decoder", false, VideoDecoderMode.HARDWARE)
        )
        assertEquals(
            "Modus: Auto (wartet auf Video) • CPU-Canvas",
            VideoDecoderSupport.formatDiagnosticLine(
                null,
                false,
                VideoDecoderMode.AUTO,
                VideoRenderSurfaceMode.CPU_CANVAS
            )
        )
    }

    @Test
    fun renderSurfaceMode_fromStorageKey_handlesValidAndUnknownValues() {
        assertEquals(VideoRenderSurfaceMode.SURFACE_VIEW, VideoRenderSurfaceMode.fromStorageKey("surface_view"))
        assertEquals(VideoRenderSurfaceMode.TEXTURE_VIEW, VideoRenderSurfaceMode.fromStorageKey("TEXTURE_VIEW"))
        assertEquals(VideoRenderSurfaceMode.CPU_CANVAS, VideoRenderSurfaceMode.fromStorageKey("cpu_canvas"))
        assertNull(VideoRenderSurfaceMode.fromStorageKey("invalid_surface"))
        assertNull(VideoRenderSurfaceMode.fromStorageKey(null))
    }

    @Test
    fun reportFirstVideoFrameRendered_incrementsFrameCounter() {
        assertEquals(0, VideoDecoderSupport.firstFrameRenderedCount.value)
        VideoDecoderSupport.reportFirstVideoFrameRendered()
        VideoDecoderSupport.reportFirstVideoFrameRendered()
        assertEquals(2, VideoDecoderSupport.firstFrameRenderedCount.value)
    }

    @Test
    fun resetForTesting_syncsLegacyUseTextureViewFlagWithSurfaceMode() {
        VideoDecoderSupport.resetForTesting(renderSurfaceMode = VideoRenderSurfaceMode.TEXTURE_VIEW)
        assertTrue(VideoDecoderSupport.useTextureView.value)
        assertEquals(VideoRenderSurfaceMode.TEXTURE_VIEW, VideoDecoderSupport.renderSurfaceMode.value)

        VideoDecoderSupport.resetForTesting(renderSurfaceMode = VideoRenderSurfaceMode.CPU_CANVAS)
        assertFalse(VideoDecoderSupport.useTextureView.value)
        assertEquals(VideoRenderSurfaceMode.CPU_CANVAS, VideoDecoderSupport.renderSurfaceMode.value)
    }
}
