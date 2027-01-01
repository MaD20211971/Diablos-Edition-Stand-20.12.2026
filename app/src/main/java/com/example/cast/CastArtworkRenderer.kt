package com.example.cast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.R
import com.example.data.remote.MhubNetworkGuard
import com.example.data.remote.StreamValidator
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Renders local LAN HTTP JPEG artwork cards (960x540, DLNA JPEG_MED) for cast radio streams
 * and serves the bundled Badgers emblem PNG for the Web Cast receiver.
 *
 * Smart TVs (Samsung Tizen, LG webOS, Sony Bravia, Philips, Panasonic) frequently fail to load
 * external HTTPS/WebP/redirected favicons from <upnp:albumArtURI>, whereas a plain LAN HTTP
 * JPEG with DLNA.ORG_PN=JPEG_MED headers displays reliably across renderers.
 */
object CastArtworkRenderer {

    private const val WIDTH = 960
    private const val HEIGHT = 540
    private const val MAX_REMOTE_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_CACHE_ENTRIES = 16

    private val cacheLock = Any()
    private val jpegCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    @Volatile
    private var cachedBadgePngBytes: ByteArray? = null

    private val artHttpClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .dns(MhubNetworkGuard.safePublicDns)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
        .build()

    fun loadBadgePngBytes(context: Context?): ByteArray? {
        cachedBadgePngBytes?.let { return it }
        val ctx = context?.applicationContext ?: return null
        return runCatching {
            val bytes = ctx.resources.openRawResource(R.drawable.radio_badgers_logo).use { it.readBytes() }
            if (bytes.isNotEmpty()) {
                cachedBadgePngBytes = bytes
                bytes
            } else {
                null
            }
        }.getOrNull()
    }

    fun renderRadioArtworkJpeg(
        context: Context?,
        token: String,
        title: String,
        subtitle: String,
        posterUrl: String
    ): ByteArray? {
        val cleanTitle = title.ifBlank { "Live Radio" }
        val cleanSubtitle = subtitle.ifBlank { "Diablos Edition • Radio Stream" }
        val cacheKey = "$token|$cleanTitle|$cleanSubtitle|$posterUrl"

        synchronized(cacheLock) {
            jpegCache[cacheKey]?.let { return it }
        }

        val rendered = runCatching {
            val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            drawDiablosBackground(canvas)

            val stationBitmap = fetchRemoteLogoBitmap(posterUrl)
            val badgeBitmap = loadBadgeBitmap(context)
            try {
                drawArtworkCard(canvas, stationBitmap, badgeBitmap)
                drawTextBlock(canvas, cleanTitle, cleanSubtitle)
                drawBottomEqualizer(canvas)
                drawTopAccentAndWatermark(canvas, if (stationBitmap != null) badgeBitmap else null)

                val out = ByteArrayOutputStream(64 * 1024)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
                out.toByteArray()
            } finally {
                stationBitmap?.recycle()
                badgeBitmap?.recycle()
                bitmap.recycle()
            }
        }.getOrNull() ?: return null

        synchronized(cacheLock) {
            jpegCache[cacheKey] = rendered
        }
        return rendered
    }

    fun evictToken(token: String) {
        synchronized(cacheLock) {
            val prefix = "$token|"
            jpegCache.keys.removeAll { it.startsWith(prefix) }
        }
    }

    private fun drawDiablosBackground(canvas: Canvas) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf(
                    Color.rgb(5, 5, 5),
                    Color.rgb(22, 7, 10),
                    Color.rgb(8, 8, 8)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                235f, HEIGHT / 2f, 340f,
                intArrayOf(
                    Color.argb(120, 212, 17, 34),
                    Color.argb(35, 212, 17, 34),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(235f, HEIGHT / 2f, 340f, glowPaint)

        val topGoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(212, 17, 34)
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), 6f, topGoldPaint)

        val bottomBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), 0f,
                intArrayOf(
                    Color.rgb(212, 17, 34),
                    Color.rgb(255, 208, 0),
                    Color.rgb(212, 17, 34)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, (HEIGHT - 5).toFloat(), WIDTH.toFloat(), HEIGHT.toFloat(), bottomBarPaint)
    }

    private fun drawArtworkCard(canvas: Canvas, stationLogo: Bitmap?, badge: Bitmap?) {
        val cardLeft = 72f
        val cardTop = 122f
        val cardSize = 296f
        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardSize, cardTop + cardSize)
        val radius = 28f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 0, 0, 0)
        }
        val shadowRect = RectF(cardLeft + 6f, cardTop + 10f, cardLeft + cardSize + 6f, cardTop + cardSize + 10f)
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(18, 18, 20)
        }
        canvas.drawRoundRect(cardRect, radius, radius, cardFillPaint)

        val contentToDraw = stationLogo ?: badge
        if (contentToDraw != null && contentToDraw.width > 0 && contentToDraw.height > 0) {
            val pad = if (stationLogo != null) 22f else 28f
            val innerLeft = cardLeft + pad
            val innerTop = cardTop + pad
            val innerSize = cardSize - pad * 2f

            val clipPath = Path().apply {
                addRoundRect(
                    RectF(innerLeft, innerTop, innerLeft + innerSize, innerTop + innerSize),
                    18f,
                    18f,
                    Path.Direction.CW
                )
            }
            canvas.save()
            canvas.clipPath(clipPath)

            val scale = minOf(
                innerSize / contentToDraw.width.toFloat(),
                innerSize / contentToDraw.height.toFloat()
            )
            val drawW = contentToDraw.width * scale
            val drawH = contentToDraw.height * scale
            val dst = RectF(
                innerLeft + (innerSize - drawW) / 2f,
                innerTop + (innerSize - drawH) / 2f,
                innerLeft + (innerSize + drawW) / 2f,
                innerTop + (innerSize + drawH) / 2f
            )
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(contentToDraw, null, dst, imgPaint)
            canvas.restore()
        }

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.rgb(255, 208, 0)
        }
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint)
    }

    private fun drawTextBlock(canvas: Canvas, title: String, subtitle: String) {
        val textLeft = 414f
        val maxTextWidth = WIDTH - textLeft - 56f

        // Pill badge: LIVE RADIO
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(212, 17, 34)
        }
        val pillRect = RectF(textLeft, 134f, textLeft + 158f, 174f)
        canvas.drawRoundRect(pillRect, 10f, 10f, pillPaint)

        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("LIVE RADIO", textLeft + 18f, 161f, pillTextPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 208, 0)
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("Diablos Edition", textLeft + 178f, 162f, brandPaint)

        // Station title (up to 2 lines)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val titleLines = wrapText(title, titlePaint, maxTextWidth, maxLines = 2)
        var cursorY = 238f
        for (line in titleLines) {
            canvas.drawText(line, textLeft, cursorY, titlePaint)
            cursorY += 54f
        }

        // Subtitle / live song title (up to 2 lines)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 226, 226)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val subLines = wrapText(subtitle, subPaint, maxTextWidth, maxLines = 2)
        cursorY += 12f
        for (line in subLines) {
            canvas.drawText(line, textLeft, cursorY, subPaint)
            cursorY += 35f
        }
    }

    private fun drawBottomEqualizer(canvas: Canvas) {
        val barLeft = 414f
        val barBottom = 418f
        val barWidth = 10f
        val gap = 8f
        val heights = floatArrayOf(
            24f, 44f, 32f, 64f, 48f, 28f, 56f, 70f, 36f, 50f,
            30f, 62f, 42f, 26f, 54f, 38f, 66f, 44f, 24f, 48f,
            34f, 58f, 28f, 40f, 22f
        )
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in heights.indices) {
            val h = heights[i]
            val x = barLeft + i * (barWidth + gap)
            barPaint.color = if (i % 3 == 0) {
                Color.rgb(255, 208, 0)
            } else {
                Color.rgb(229, 25, 38)
            }
            val rect = RectF(x, barBottom - h, x + barWidth, barBottom)
            canvas.drawRoundRect(rect, 4f, 4f, barPaint)
        }
    }

    private fun drawTopAccentAndWatermark(canvas: Canvas, watermark: Bitmap?) {
        if (watermark == null || watermark.width <= 0 || watermark.height <= 0) return
        val size = 56f
        val dst = RectF(WIDTH - size - 36f, 30f, WIDTH - 36f, 30f + size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 215
        }
        canvas.drawBitmap(watermark, null, dst, paint)
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return emptyList()
        val words = clean.split(' ')
        val lines = mutableListOf<String>()
        var current = ""

        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) {
                    lines += current
                    if (lines.size == maxLines) {
                        lines[maxLines - 1] = ellipsize(lines[maxLines - 1], paint, maxWidth)
                        return lines
                    }
                }
                current = word
            }
        }
        if (current.isNotEmpty()) {
            lines += if (paint.measureText(current) > maxWidth) {
                ellipsize(current, paint, maxWidth)
            } else {
                current
            }
        }
        return lines.take(maxLines)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        val suffix = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + suffix) > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + suffix
    }

    private fun fetchRemoteLogoBitmap(posterUrl: String): Bitmap? {
        val trimmed = posterUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(trimmed)) return null

        return runCatching {
            val req = Request.Builder()
                .url(trimmed)
                .header("User-Agent", StreamValidator.BROWSER_USER_AGENT)
                .get()
                .build()
            artHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.isNotBlank() && !ct.startsWith("image/") && !ct.contains("octet-stream")) {
                    return@use null
                }
                val stream = resp.body?.byteStream() ?: return@use null
                val bytes = readBoundedBytes(stream, MAX_REMOTE_IMAGE_BYTES) ?: return@use null
                decodeScaledBitmap(bytes, 360)
            }
        }.getOrNull()
    }

    private fun loadBadgeBitmap(context: Context?): Bitmap? {
        val bytes = loadBadgePngBytes(context) ?: return null
        return runCatching { decodeScaledBitmap(bytes, 360) }.getOrNull()
    }

    private fun decodeScaledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(32 * 1024)
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }
}
