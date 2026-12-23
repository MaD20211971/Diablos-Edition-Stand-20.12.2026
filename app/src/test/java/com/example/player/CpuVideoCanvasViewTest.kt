package com.example.player

import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuVideoCanvasViewTest {

    private fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    private fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    private fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    private fun blue(argb: Int): Int = argb and 0xFF

    @Test
    fun computeDownscaleStep_keepsHdAndDownscales1080pAnd4k() {
        assertEquals(1, CpuVideoCanvasView.computeDownscaleStep(1280, 720, 1280))
        assertEquals(1, CpuVideoCanvasView.computeDownscaleStep(854, 480, 1280))
        assertEquals(2, CpuVideoCanvasView.computeDownscaleStep(1920, 1080, 1280))
        assertEquals(3, CpuVideoCanvasView.computeDownscaleStep(3840, 2160, 1280))
    }

    @Test
    fun computeDestinationBounds_handlesFitFillAndZoom() {
        val out = FloatArray(4)

        // FIT: 16:9 content inside 4:3 view -> letterbox vertically
        CpuVideoCanvasView.computeDestinationBounds(
            viewWidth = 800f,
            viewHeight = 600f,
            contentWidth = 1600f,
            contentHeight = 900f,
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
            outBounds = out
        )
        assertEquals(0f, out[0], 0.5f)
        assertEquals(75f, out[1], 0.5f)
        assertEquals(800f, out[2], 0.5f)
        assertEquals(525f, out[3], 0.5f)

        // FILL: stretches to exact view bounds
        CpuVideoCanvasView.computeDestinationBounds(
            viewWidth = 800f,
            viewHeight = 600f,
            contentWidth = 1600f,
            contentHeight = 900f,
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL,
            outBounds = out
        )
        assertEquals(0f, out[0], 0.5f)
        assertEquals(0f, out[1], 0.5f)
        assertEquals(800f, out[2], 0.5f)
        assertEquals(600f, out[3], 0.5f)

        // ZOOM: fills height and crops width horizontally
        CpuVideoCanvasView.computeDestinationBounds(
            viewWidth = 800f,
            viewHeight = 600f,
            contentWidth = 1600f,
            contentHeight = 900f,
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            outBounds = out
        )
        assertEquals(0f, out[1], 0.5f)
        assertEquals(600f, out[3], 0.5f)
        assertTrue((out[2] - out[0]) > 800f)
    }

    @Test
    fun convertYuv420ToArgb_convertsPlanarI420NeutralGrayAndPureRed() {
        val w = 4
        val h = 4
        // Neutral mid-gray: Y=128, U=128, V=128
        val y = ByteArray(w * h) { 128.toByte() }
        val u = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val v = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val argb = IntArray(w * h)

        CpuVideoCanvasView.convertYuv420ToArgb(
            yData = y,
            uData = u,
            vData = v,
            srcWidth = w,
            srcHeight = h,
            yRowStride = w,
            yPixelStride = 1,
            uRowStride = w / 2,
            uPixelStride = 1,
            vRowStride = w / 2,
            vPixelStride = 1,
            scaleStep = 1,
            outWidth = w,
            outHeight = h,
            outArgb = argb
        )

        val grayPixel = argb[0]
        assertEquals(255, alpha(grayPixel))
        assertEquals(red(grayPixel), green(grayPixel))
        assertEquals(green(grayPixel), blue(grayPixel))
        assertTrue(red(grayPixel) in 120..140)

        // Saturated red: Y=81, U=90, V=240
        y.fill(81.toByte())
        u.fill(90.toByte())
        v.fill(240.toByte())
        CpuVideoCanvasView.convertYuv420ToArgb(
            yData = y,
            uData = u,
            vData = v,
            srcWidth = w,
            srcHeight = h,
            yRowStride = w,
            yPixelStride = 1,
            uRowStride = w / 2,
            uPixelStride = 1,
            vRowStride = w / 2,
            vPixelStride = 1,
            scaleStep = 1,
            outWidth = w,
            outHeight = h,
            outArgb = argb
        )
        val redPixel = argb[0]
        assertTrue(
            "Expected dominant red, got R=${red(redPixel)} G=${green(redPixel)} B=${blue(redPixel)}",
            red(redPixel) > 220 && green(redPixel) < 35 && blue(redPixel) < 35
        )
    }

    @Test
    fun convertYuv420ToArgb_convertsSemiPlanarNv12WithRowPadding() {
        val w = 4
        val h = 2
        val yStride = 6 // 2 bytes padding per row
        val y = ByteArray(yStride * h) { 41.toByte() } // Blue luma approx
        // Semi-planar interleaved UV (pixelStride=2, rowStride=4)
        val uv = byteArrayOf(
            240.toByte(), 110.toByte(), // pixel pair 0: U=240, V=110 (blue-ish)
            240.toByte(), 110.toByte()  // pixel pair 1
        )
        val uView = uv
        val vView = uv.copyOfRange(1, uv.size)
        val argb = IntArray(w * h)

        CpuVideoCanvasView.convertYuv420ToArgb(
            yData = y,
            uData = uView,
            vData = vView,
            srcWidth = w,
            srcHeight = h,
            yRowStride = yStride,
            yPixelStride = 1,
            uRowStride = 4,
            uPixelStride = 2,
            vRowStride = 4,
            vPixelStride = 2,
            scaleStep = 1,
            outWidth = w,
            outHeight = h,
            outArgb = argb
        )

        val bluePixel = argb[w + 3] // bottom-right pixel tests rowStride & chroma clamping
        assertEquals(255, alpha(bluePixel))
        assertTrue(
            "Expected dominant blue, got R=${red(bluePixel)} G=${green(bluePixel)} B=${blue(bluePixel)}",
            blue(bluePixel) > 200 && red(bluePixel) < 40
        )
    }
}
