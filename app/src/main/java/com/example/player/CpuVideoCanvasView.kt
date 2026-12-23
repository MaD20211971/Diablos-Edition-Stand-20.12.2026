package com.example.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reiner Software-Video-Ausgabe-View ohne GPU-Overlays (`SurfaceView`/`HWC`) und ohne
 * `TextureView`/`EGLImage` (`RenderThread`-Crash-Quelle unter Android-x86 13 + RTX/nouveau).
 *
 * Pipeline: `MediaCodec (c2.android.*)` -> `ImageReader (YUV_420_888, CPU_READ_OFTEN)`
 *           -> schneller Fixed-Point YUV->ARGB Konverter (ohne GC-Druck)
 *           -> double-buffered [Bitmap] -> [View.onDraw] mit `LAYER_TYPE_SOFTWARE`.
 */
@OptIn(UnstableApi::class)
class CpuVideoCanvasView(context: Context) : View(context) {

    private val lock = Any()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val srcRect = Rect()
    private val dstRect = RectF()

    @Volatile
    private var displayBitmap: Bitmap? = null
    private var workBitmap: Bitmap? = null
    private var pixelBuffer: IntArray = IntArray(0)
    private var yPlaneCopy: ByteArray = ByteArray(0)
    private var uPlaneCopy: ByteArray = ByteArray(0)
    private var vPlaneCopy: ByteArray = ByteArray(0)

    @Volatile
    private var currentResizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT

    @Volatile
    private var videoWidth: Int = 0

    @Volatile
    private var videoHeight: Int = 0

    @Volatile
    private var attachedPlayer: ExoPlayer? = null

    @Volatile
    private var released: Boolean = false

    private var handlerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var outputSurface: Surface? = null
    private var firstFrameReported: Boolean = false

    init {
        // Garantierte reine CPU-Rasterisierung: verhindert libhwui/mesa/nouveau EGL-Abstürze!
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        setBackgroundColor(Color.BLACK)
        isFocusable = false
        isClickable = false
        ensureReaderInitialized()
    }

    fun setResizeMode(mode: Int) {
        if (currentResizeMode != mode) {
            currentResizeMode = mode
            postInvalidate()
        }
    }

    fun surfaceOrNull(): Surface? = synchronized(lock) {
        if (released) null else outputSurface?.takeIf { it.isValid }
    }

    fun attachPlayer(player: ExoPlayer?) {
        val prev = attachedPlayer
        if (prev === player && player != null) {
            val s = surfaceOrNull()
            if (s != null) {
                runCatching { player.setVideoSurface(s) }
            }
            return
        }
        if (prev != null) {
            val oldSurface = synchronized(lock) { outputSurface }
            if (oldSurface != null) {
                runCatching { prev.clearVideoSurface(oldSurface) }
            } else {
                runCatching { prev.clearVideoSurface() }
            }
        }
        attachedPlayer = player
        if (player != null) {
            val s = ensureReaderInitialized()
            if (s != null && s.isValid) {
                runCatching { player.setVideoSurface(s) }
            }
        }
    }

    private fun ensureReaderInitialized(): Surface? = synchronized(lock) {
        if (released) return null
        val existing = outputSurface
        if (existing != null && existing.isValid && imageReader != null) {
            return existing
        }
        closeReaderUnsafe()
        return try {
            val thread = HandlerThread("CpuVideoCanvas").apply { start() }
            val handler = Handler(thread.looper)
            val reader = createCpuReadableImageReader(INITIAL_READER_WIDTH, INITIAL_READER_HEIGHT)
            reader.setOnImageAvailableListener({ r -> handleImageAvailable(r) }, handler)
            val surface = reader.surface
            handlerThread = thread
            workerHandler = handler
            imageReader = reader
            outputSurface = surface
            firstFrameReported = false
            surface
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize CpuVideoCanvas ImageReader", t)
            closeReaderUnsafe()
            null
        }
    }

    private fun createCpuReadableImageReader(width: Int, height: Int): ImageReader {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                return ImageReader.newInstance(
                    width,
                    height,
                    android.graphics.ImageFormat.YUV_420_888,
                    3,
                    HardwareBuffer.USAGE_CPU_READ_OFTEN
                )
            }
        }
        return ImageReader.newInstance(
            width,
            height,
            android.graphics.ImageFormat.YUV_420_888,
            3
        )
    }

    private fun handleImageAvailable(reader: ImageReader) {
        if (released) return
        val image: Image = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            return
        } ?: return

        try {
            if (image.planes.size < 3 || image.width <= 0 || image.height <= 0) return
            val srcW = image.width
            val srcH = image.height
            val scale = computeDownscaleStep(srcW, srcH, MAX_CANVAS_WIDTH)
            val outW = (srcW / scale).coerceAtLeast(2)
            val outH = (srcH / scale).coerceAtLeast(2)

            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]

            val yBytes = copyPlaneToByteArray(yPlane.buffer, yPlaneCopy).also { yPlaneCopy = it }
            val uBytes = copyPlaneToByteArray(uPlane.buffer, uPlaneCopy).also { uPlaneCopy = it }
            val vBytes = copyPlaneToByteArray(vPlane.buffer, vPlaneCopy).also { vPlaneCopy = it }

            val requiredPixels = outW * outH
            if (pixelBuffer.size < requiredPixels) {
                pixelBuffer = IntArray(requiredPixels)
            }

            convertYuv420ToArgb(
                yData = yBytes,
                uData = uBytes,
                vData = vBytes,
                srcWidth = srcW,
                srcHeight = srcH,
                yRowStride = yPlane.rowStride,
                yPixelStride = yPlane.pixelStride,
                uRowStride = uPlane.rowStride,
                uPixelStride = uPlane.pixelStride,
                vRowStride = vPlane.rowStride,
                vPixelStride = vPlane.pixelStride,
                scaleStep = scale,
                outWidth = outW,
                outHeight = outH,
                outArgb = pixelBuffer
            )

            val targetBitmap = synchronized(lock) {
                if (released) return
                val existingWork = workBitmap
                val bmp = if (existingWork != null && existingWork.width == outW && existingWork.height == outH) {
                    existingWork
                } else {
                    Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                }
                bmp.setPixels(pixelBuffer, 0, outW, 0, 0, outW, outH)
                val previousDisplay = displayBitmap
                displayBitmap = bmp
                workBitmap = previousDisplay
                videoWidth = srcW
                videoHeight = srcH
                bmp
            }

            if (!firstFrameReported) {
                firstFrameReported = true
                VideoDecoderSupport.reportFirstVideoFrameRendered()
            }

            // Redraw on UI thread only when a fresh frame is ready.
            if (!released) {
                postInvalidateOnAnimation()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Frame conversion warning in CpuVideoCanvasView", t)
        } finally {
            runCatching { image.close() }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val bmp = synchronized(lock) { displayBitmap } ?: return
        if (bmp.isRecycled || width <= 0 || height <= 0) return

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val frameW = if (videoWidth > 0) videoWidth.toFloat() else bmp.width.toFloat()
        val frameH = if (videoHeight > 0) videoHeight.toFloat() else bmp.height.toFloat()
        if (frameW <= 0f || frameH <= 0f) return

        srcRect.set(0, 0, bmp.width, bmp.height)
        computeDestinationRect(
            viewWidth = viewW,
            viewHeight = viewH,
            contentWidth = frameW,
            contentHeight = frameH,
            resizeMode = currentResizeMode,
            outRect = dstRect
        )
        canvas.drawBitmap(bmp, srcRect, dstRect, paint)
    }

    fun detachAndRelease() {
        val playerToClear = attachedPlayer
        attachedPlayer = null
        val surfaceToClear: Surface?
        synchronized(lock) {
            if (released) return
            released = true
            surfaceToClear = outputSurface
        }
        if (playerToClear != null) {
            if (surfaceToClear != null) {
                runCatching { playerToClear.clearVideoSurface(surfaceToClear) }
            } else {
                runCatching { playerToClear.clearVideoSurface() }
            }
        }
        synchronized(lock) {
            closeReaderUnsafe()
            // Nicht sofort recycle(), damit ein laufendes onDraw() nie crasht.
            displayBitmap = null
            workBitmap = null
        }
    }

    private fun closeReaderUnsafe() {
        val reader = imageReader
        val surface = outputSurface
        val handler = workerHandler
        val thread = handlerThread
        imageReader = null
        outputSurface = null
        workerHandler = null
        handlerThread = null

        runCatching { reader?.setOnImageAvailableListener(null, null) }
        if (handler != null && thread != null && thread !== Thread.currentThread()) {
            val latch = CountDownLatch(1)
            val posted = handler.post {
                runCatching { reader?.close() }
                latch.countDown()
            }
            if (posted) {
                runCatching { latch.await(150L, TimeUnit.MILLISECONDS) }
            } else {
                runCatching { reader?.close() }
            }
            runCatching { thread.quitSafely() }
        } else {
            runCatching { reader?.close() }
            runCatching { thread?.quitSafely() }
        }
        runCatching { surface?.release() }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "CpuVideoCanvasView"
        private const val INITIAL_READER_WIDTH = 1280
        private const val INITIAL_READER_HEIGHT = 720
        private const val MAX_CANVAS_WIDTH = 1280

        private fun copyPlaneToByteArray(buffer: ByteBuffer, reusable: ByteArray): ByteArray {
            val dup = buffer.duplicate()
            dup.rewind()
            val needed = dup.remaining()
            val target = if (reusable.size >= needed) reusable else ByteArray(needed)
            dup.get(target, 0, needed)
            return target
        }

        internal fun computeDownscaleStep(
            srcWidth: Int,
            srcHeight: Int,
            maxOutputWidth: Int = MAX_CANVAS_WIDTH
        ): Int {
            if (srcWidth <= maxOutputWidth || maxOutputWidth <= 0) return 1
            return ((srcWidth + maxOutputWidth - 1) / maxOutputWidth).coerceIn(1, 4)
        }

        internal fun computeDestinationBounds(
            viewWidth: Float,
            viewHeight: Float,
            contentWidth: Float,
            contentHeight: Float,
            resizeMode: Int,
            outBounds: FloatArray
        ) {
            if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
                outBounds[0] = 0f
                outBounds[1] = 0f
                outBounds[2] = viewWidth
                outBounds[3] = viewHeight
                return
            }
            val viewAspect = viewWidth / viewHeight
            val contentAspect = contentWidth / contentHeight
            val useCrop = resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            val targetW: Float
            val targetH: Float
            if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH) {
                targetW = viewWidth
                targetH = viewWidth / contentAspect
            } else if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT) {
                targetH = viewHeight
                targetW = viewHeight * contentAspect
            } else if ((contentAspect > viewAspect) xor useCrop) {
                targetW = viewWidth
                targetH = viewWidth / contentAspect
            } else {
                targetH = viewHeight
                targetW = viewHeight * contentAspect
            }
            val left = (viewWidth - targetW) / 2f
            val top = (viewHeight - targetH) / 2f
            outBounds[0] = left
            outBounds[1] = top
            outBounds[2] = left + targetW
            outBounds[3] = top + targetH
        }

        internal fun computeDestinationRect(
            viewWidth: Float,
            viewHeight: Float,
            contentWidth: Float,
            contentHeight: Float,
            resizeMode: Int,
            outRect: RectF
        ) {
            val bounds = FloatArray(4)
            computeDestinationBounds(viewWidth, viewHeight, contentWidth, contentHeight, resizeMode, bounds)
            outRect.set(bounds[0], bounds[1], bounds[2], bounds[3])
        }

        /**
         * Schnelle Integer-Fixed-Point YUV_420_888 -> ARGB_8888 Konvertierung.
         * Unterstützt sowohl planares I420/YV12 (`pixelStride == 1`) als auch
         * semi-planares NV12/NV21 (`pixelStride == 2`) und beliebige `rowStride`-Werte.
         */
        internal fun convertYuv420ToArgb(
            yData: ByteArray,
            uData: ByteArray,
            vData: ByteArray,
            srcWidth: Int,
            srcHeight: Int,
            yRowStride: Int,
            yPixelStride: Int,
            uRowStride: Int,
            uPixelStride: Int,
            vRowStride: Int,
            vPixelStride: Int,
            scaleStep: Int,
            outWidth: Int,
            outHeight: Int,
            outArgb: IntArray
        ) {
            val step = max(1, scaleStep)
            val maxSrcX = (srcWidth - 1).coerceAtLeast(0)
            val maxSrcY = (srcHeight - 1).coerceAtLeast(0)
            val maxChromaX = ((srcWidth / 2) - 1).coerceAtLeast(0)
            val maxChromaY = ((srcHeight / 2) - 1).coerceAtLeast(0)

            var outIndex = 0
            for (oy in 0 until outHeight) {
                val sy = (oy * step).coerceAtMost(maxSrcY)
                val cy = (sy shr 1).coerceAtMost(maxChromaY)
                val yRowOffset = sy * yRowStride
                val uRowOffset = cy * uRowStride
                val vRowOffset = cy * vRowStride

                for (ox in 0 until outWidth) {
                    val sx = (ox * step).coerceAtMost(maxSrcX)
                    val cx = (sx shr 1).coerceAtMost(maxChromaX)

                    val yIdx = yRowOffset + sx * yPixelStride
                    val uIdx = uRowOffset + cx * uPixelStride
                    val vIdx = vRowOffset + cx * vPixelStride

                    val yVal = if (yIdx in yData.indices) (yData[yIdx].toInt() and 0xFF) else 0
                    val uVal = if (uIdx in uData.indices) (uData[uIdx].toInt() and 0xFF) - 128 else 0
                    val vVal = if (vIdx in vData.indices) (vData[vIdx].toInt() and 0xFF) - 128 else 0

                    // BT.601 studio-range fixed point (scaled by 256)
                    val yAdj = (yVal - 16).coerceAtLeast(0) * 298
                    val r = ((yAdj + 409 * vVal + 128) shr 8).coerceIn(0, 255)
                    val g = ((yAdj - 100 * uVal - 208 * vVal + 128) shr 8).coerceIn(0, 255)
                    val b = ((yAdj + 516 * uVal + 128) shr 8).coerceIn(0, 255)

                    outArgb[outIndex++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }
}
