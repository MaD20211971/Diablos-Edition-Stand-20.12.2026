package com.example.player

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Globaler Video-Decoder-Modus für alle 3 Player-Module
 * (KoolTV Haupt-App, IPTV-Suite, Android TV Light).
 */
enum class VideoDecoderMode(
    val storageKey: String,
    val labelDe: String,
    val shortBadge: String,
    val descriptionDe: String
) {
    AUTO(
        storageKey = "auto",
        labelDe = "Auto",
        shortBadge = "AUTO",
        descriptionDe = "Hardware zuerst, automatischer Wechsel auf Software bei Decoder-Fehler."
    ),
    HARDWARE(
        storageKey = "hardware",
        labelDe = "Hardware",
        shortBadge = "HW",
        descriptionDe = "Nutzt bevorzugt die Grafik-/Chipsatz-Beschleunigung (stromsparend)."
    ),
    SOFTWARE(
        storageKey = "software",
        labelDe = "Software",
        shortBadge = "SW",
        descriptionDe = "System-Software-Decoder (c2.android.* / OMX.google.*) für inkompatible GPUs & Android-x86."
    );

    companion object {
        fun fromStorageKey(key: String?): VideoDecoderMode {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: AUTO
        }
    }
}

/**
 * Video-Ausgabe-Pfad für alle 3 Player-Module.
 * - [SURFACE_VIEW]: Standard-Android-Surface (Hardware-Overlay).
 * - [TEXTURE_VIEW]: TextureView (GPU/EGLImage) mit automatischem Absturzschutz.
 * - [CPU_CANVAS]: Reiner Software-Bildpfad (`ImageReader` YUV → ARGB `Bitmap` → `Canvas` mit `LAYER_TYPE_SOFTWARE`).
 *   Umgeht fehlerhafte HWC-Overlays UND defekte EGLImage/mesa/nouveau-Treiber auf Android-x86 13 + RTX 3080.
 */
enum class VideoRenderSurfaceMode(
    val storageKey: String,
    val labelDe: String,
    val shortBadge: String,
    val descriptionDe: String
) {
    SURFACE_VIEW(
        storageKey = "surface_view",
        labelDe = "SurfaceView",
        shortBadge = "SV",
        descriptionDe = "Standard-Ausgabe (Overlay). Schnell auf mobilen Geräten & Smart-TVs."
    ),
    TEXTURE_VIEW(
        storageKey = "texture_view",
        labelDe = "TextureView",
        shortBadge = "TV",
        descriptionDe = "GPU-Textur-Ausgabe (mit automatischem Absturzschutz)."
    ),
    CPU_CANVAS(
        storageKey = "cpu_canvas",
        labelDe = "CPU-Canvas",
        shortBadge = "CPU",
        descriptionDe = "Sicherer Modus ohne GPU-Overlay/EGL – behebt Black Screen & Abstürze unter Android-x86 / RTX."
    );

    companion object {
        fun fromStorageKey(key: String?): VideoRenderSurfaceMode? {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) }
        }
    }
}

/**
 * Zentraler, prozessweiter Konfigurations- und Diagnose-Store für Video-Decoding
 * und Ausgabe-Oberfläche (`SurfaceView` / `TextureView` / `CPU-Canvas`).
 */
object VideoDecoderSupport {
    private const val TAG = "VideoDecoderSupport"
    private const val PREFS_NAME = "video_decoder_prefs"
    private const val KEY_DECODER_MODE = "video_decoder_mode"
    private const val KEY_USE_TEXTURE_VIEW = "use_texture_view_compat"
    private const val KEY_RENDER_SURFACE_MODE = "video_render_surface_mode"
    private const val KEY_PENDING_TEXTURE_VIEW_INIT = "pending_texture_view_init"

    @Volatile
    private var initialized: Boolean = false

    private val _decoderMode = MutableStateFlow(VideoDecoderMode.AUTO)
    val decoderMode: StateFlow<VideoDecoderMode> = _decoderMode.asStateFlow()

    private val _renderSurfaceMode = MutableStateFlow(VideoRenderSurfaceMode.SURFACE_VIEW)
    val renderSurfaceMode: StateFlow<VideoRenderSurfaceMode> = _renderSurfaceMode.asStateFlow()

    private val _useTextureView = MutableStateFlow(false)
    val useTextureView: StateFlow<Boolean> = _useTextureView.asStateFlow()

    private val _activeVideoDecoderName = MutableStateFlow<String?>(null)
    val activeVideoDecoderName: StateFlow<String?> = _activeVideoDecoderName.asStateFlow()

    private val _activeVideoDecoderIsSoftware = MutableStateFlow(false)
    val activeVideoDecoderIsSoftware: StateFlow<Boolean> = _activeVideoDecoderIsSoftware.asStateFlow()

    private val _autoFallbackActiveInSession = MutableStateFlow(false)
    val autoFallbackActiveInSession: StateFlow<Boolean> = _autoFallbackActiveInSession.asStateFlow()

    private val _lastDecoderError = MutableStateFlow<String?>(null)
    val lastDecoderError: StateFlow<String?> = _lastDecoderError.asStateFlow()

    private val _decoderRebuildRevision = MutableStateFlow(0)
    val decoderRebuildRevision: StateFlow<Int> = _decoderRebuildRevision.asStateFlow()

    private val _firstFrameRenderedCount = MutableStateFlow(0)
    val firstFrameRenderedCount: StateFlow<Int> = _firstFrameRenderedCount.asStateFlow()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var textureViewSentinelArmed: Boolean = false

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val appCtx = context.applicationContext
        appContextRef = appCtx
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDecoder = VideoDecoderMode.fromStorageKey(prefs.getString(KEY_DECODER_MODE, null))
        val savedLegacyTexture = prefs.getBoolean(KEY_USE_TEXTURE_VIEW, false)
        val savedSurfaceRaw = prefs.getString(KEY_RENDER_SURFACE_MODE, null)
        val pendingTextureCrash = prefs.getBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, false)

        val isX86 = isX86DeviceSafe()
        var resolvedDecoder = savedDecoder
        var resolvedSurface = VideoRenderSurfaceMode.fromStorageKey(savedSurfaceRaw)
            ?: if (savedLegacyTexture) {
                VideoRenderSurfaceMode.TEXTURE_VIEW
            } else {
                VideoRenderSurfaceMode.SURFACE_VIEW
            }

        // Crash-Loop-Schutz: Wenn der letzte Start im TextureView-Modus nativ abgestürzt ist,
        // automatisch auf Software-Decoding + CPU-Canvas wechseln.
        if (pendingTextureCrash) {
            resolvedDecoder = VideoDecoderMode.SOFTWARE
            resolvedSurface = VideoRenderSurfaceMode.CPU_CANVAS
            _lastDecoderError.value = "Absturz im TextureView-Modus erkannt – automatisch auf CPU-Canvas (sicherer Modus) gewechselt."
            prefs.edit()
                .putString(KEY_DECODER_MODE, resolvedDecoder.storageKey)
                .putString(KEY_RENDER_SURFACE_MODE, resolvedSurface.storageKey)
                .putBoolean(KEY_USE_TEXTURE_VIEW, false)
                .putBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, false)
                .commit()
            safeLogWarn("Recovered from previous TextureView crash -> SOFTWARE + CPU_CANVAS")
        } else if (savedSurfaceRaw == null && isX86 && savedLegacyTexture) {
            // Legacy-Migration für bestehende Android-x86-Installationen, die bereits
            // Software + TextureView aktiviert hatten und dadurch sofort abstürzen.
            resolvedDecoder = VideoDecoderMode.SOFTWARE
            resolvedSurface = VideoRenderSurfaceMode.CPU_CANVAS
            _lastDecoderError.value = "Android-x86 Schutz: TextureView wurde automatisch auf absturzsicheres CPU-Canvas umgestellt."
            prefs.edit()
                .putString(KEY_DECODER_MODE, resolvedDecoder.storageKey)
                .putString(KEY_RENDER_SURFACE_MODE, resolvedSurface.storageKey)
                .putBoolean(KEY_USE_TEXTURE_VIEW, false)
                .apply()
            safeLogWarn("Migrated legacy x86 TextureView preference -> CPU_CANVAS")
        }

        _decoderMode.value = resolvedDecoder
        _renderSurfaceMode.value = resolvedSurface
        _useTextureView.value = (resolvedSurface == VideoRenderSurfaceMode.TEXTURE_VIEW)
        initialized = true
    }

    /**
     * Liefert den tatsächlich anzuwendenden Decoder-Modus unter Berücksichtigung eines
     * aktiven Auto-Fallbacks innerhalb der laufenden Sitzung.
     */
    fun effectiveMode(): VideoDecoderMode {
        return resolveEffectiveMode(_decoderMode.value, _autoFallbackActiveInSession.value)
    }

    internal fun resolveEffectiveMode(
        configuredMode: VideoDecoderMode,
        autoFallbackInSession: Boolean
    ): VideoDecoderMode {
        return if (configuredMode == VideoDecoderMode.AUTO && autoFallbackInSession) {
            VideoDecoderMode.SOFTWARE
        } else {
            configuredMode
        }
    }

    fun isEffectivelySoftware(): Boolean = effectiveMode() == VideoDecoderMode.SOFTWARE

    @Synchronized
    fun setDecoderMode(context: Context, mode: VideoDecoderMode) {
        ensureInitialized(context)
        val previousEffective = effectiveMode()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_DECODER_MODE, mode.storageKey).apply()

        _decoderMode.value = mode
        _autoFallbackActiveInSession.value = false
        _lastDecoderError.value = null
        _activeVideoDecoderName.value = null
        _activeVideoDecoderIsSoftware.value = (mode == VideoDecoderMode.SOFTWARE)

        if (previousEffective != effectiveMode() || mode == VideoDecoderMode.HARDWARE || mode == VideoDecoderMode.SOFTWARE) {
            _decoderRebuildRevision.value = _decoderRebuildRevision.value + 1
        }
        safeLogInfo("Video decoder mode set to $mode (effective=${effectiveMode()})")
    }

    fun enableSoftwareDecoding(context: Context) {
        setDecoderMode(context, VideoDecoderMode.SOFTWARE)
    }

    fun reenableHardwareDecoding(context: Context) {
        ensureInitialized(context)
        // Wenn CPU-Canvas aktiv war und der Nutzer bewusst zurück zu Hardware möchte,
        // auf SurfaceView zurückschalten, da Hardware-Decoder selten CPU-YUV-Canvas mögen.
        if (_renderSurfaceMode.value == VideoRenderSurfaceMode.CPU_CANVAS) {
            setRenderSurfaceMode(context, VideoRenderSurfaceMode.SURFACE_VIEW)
        }
        setDecoderMode(context, VideoDecoderMode.HARDWARE)
    }

    /**
     * 1-Klick-Rettungsmodus für Android-x86 / RTX 3080 / inkompatible GPUs:
     * Software-Decoding + CPU-Canvas (0% Hardware-Overlay, 0% EGLImage/TextureView).
     */
    @Synchronized
    fun enableSafeCpuCanvasMode(context: Context) {
        ensureInitialized(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_DECODER_MODE, VideoDecoderMode.SOFTWARE.storageKey)
            .putString(KEY_RENDER_SURFACE_MODE, VideoRenderSurfaceMode.CPU_CANVAS.storageKey)
            .putBoolean(KEY_USE_TEXTURE_VIEW, false)
            .putBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, false)
            .apply()
        textureViewSentinelArmed = false
        _decoderMode.value = VideoDecoderMode.SOFTWARE
        _renderSurfaceMode.value = VideoRenderSurfaceMode.CPU_CANVAS
        _useTextureView.value = false
        _autoFallbackActiveInSession.value = false
        _lastDecoderError.value = null
        _activeVideoDecoderName.value = null
        _activeVideoDecoderIsSoftware.value = true
        _decoderRebuildRevision.value = _decoderRebuildRevision.value + 1
        safeLogInfo("Enabled safe CPU-Canvas mode (SOFTWARE + CPU_CANVAS)")
    }

    @Synchronized
    fun setRenderSurfaceMode(context: Context, mode: VideoRenderSurfaceMode) {
        ensureInitialized(context)
        if (_renderSurfaceMode.value == mode) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_RENDER_SURFACE_MODE, mode.storageKey)
            .putBoolean(KEY_USE_TEXTURE_VIEW, mode == VideoRenderSurfaceMode.TEXTURE_VIEW)
            .apply {
                if (mode != VideoRenderSurfaceMode.TEXTURE_VIEW) {
                    putBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, false)
                }
            }
            .apply()
        if (mode != VideoRenderSurfaceMode.TEXTURE_VIEW) {
            textureViewSentinelArmed = false
        }
        _renderSurfaceMode.value = mode
        _useTextureView.value = (mode == VideoRenderSurfaceMode.TEXTURE_VIEW)
        safeLogInfo("Video render surface mode set to $mode")
    }

    @Synchronized
    fun setUseTextureView(context: Context, enabled: Boolean) {
        setRenderSurfaceMode(
            context,
            if (enabled) VideoRenderSurfaceMode.TEXTURE_VIEW else VideoRenderSurfaceMode.SURFACE_VIEW
        )
    }

    /**
     * Synchron vor dem Anhängen einer TextureView setzen: stürzt der Prozess nativ
     * in `libhwui`/`EGL`/`mesa` ab, stellt [ensureInitialized] beim nächsten Start
     * automatisch auf `SOFTWARE + CPU_CANVAS` um.
     */
    fun markTextureViewInitStarted(context: Context) {
        runCatching {
            appContextRef = context.applicationContext
            textureViewSentinelArmed = true
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, true)
                .commit()
        }
    }

    fun markTextureViewInitHealthy(context: Context? = appContextRef) {
        if (!textureViewSentinelArmed) return
        textureViewSentinelArmed = false
        val ctx = context?.applicationContext ?: return
        runCatching {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PENDING_TEXTURE_VIEW_INIT, false)
                .apply()
        }
    }

    fun reportFirstVideoFrameRendered() {
        _firstFrameRenderedCount.value = _firstFrameRenderedCount.value + 1
        markTextureViewInitHealthy()
    }

    fun reportDecoderInitialized(decoderName: String?) {
        val clean = decoderName?.trim().orEmpty()
        if (clean.isEmpty()) return
        _activeVideoDecoderName.value = clean
        _activeVideoDecoderIsSoftware.value = isSoftwareCodecName(clean)
        _lastDecoderError.value = null
    }

    fun reportPlaybackError(error: PlaybackException) {
        val causeName = error.cause?.javaClass?.simpleName
        val isDecoderErr = isDecoderFailure(
            errorCode = error.errorCode,
            message = error.message ?: error.cause?.message,
            causeName = causeName
        )
        if (!isDecoderErr) return

        val summary = buildString {
            append(error.errorCodeName)
            val detail = error.cause?.message ?: error.message
            if (!detail.isNullOrBlank()) {
                append(": ")
                append(detail.take(120))
            }
        }
        handleDecoderFailure(summary)
    }

    @Synchronized
    internal fun handleDecoderFailure(summary: String) {
        val configured = _decoderMode.value
        val alreadySw = effectiveMode() == VideoDecoderMode.SOFTWARE
        if (configured == VideoDecoderMode.AUTO && !alreadySw) {
            _autoFallbackActiveInSession.value = true
            _lastDecoderError.value = "Auto-Fallback auf Software aktiv ($summary)"
            _decoderRebuildRevision.value = _decoderRebuildRevision.value + 1
            safeLogWarn("Auto-switching to software decoding after error: $summary")
        } else if (!alreadySw) {
            _lastDecoderError.value = summary
            safeLogWarn("Hardware decoder error reported: $summary")
        } else {
            _lastDecoderError.value = summary
        }
    }

    private fun safeLogInfo(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
            // Plain JVM unit test environment without mocked android.util.Log
        }
    }

    private fun safeLogWarn(message: String) {
        try {
            Log.w(TAG, message)
        } catch (_: Throwable) {
            // Plain JVM unit test environment without mocked android.util.Log
        }
    }

    fun clearDecoderError() {
        _lastDecoderError.value = null
    }

    /**
     * Reset helper for isolated JVM unit tests.
     */
    internal fun resetForTesting(
        mode: VideoDecoderMode = VideoDecoderMode.AUTO,
        useTextureView: Boolean = false,
        renderSurfaceMode: VideoRenderSurfaceMode = if (useTextureView) {
            VideoRenderSurfaceMode.TEXTURE_VIEW
        } else {
            VideoRenderSurfaceMode.SURFACE_VIEW
        }
    ) {
        initialized = true
        textureViewSentinelArmed = false
        _decoderMode.value = mode
        _renderSurfaceMode.value = renderSurfaceMode
        _useTextureView.value = (renderSurfaceMode == VideoRenderSurfaceMode.TEXTURE_VIEW)
        _activeVideoDecoderName.value = null
        _activeVideoDecoderIsSoftware.value = false
        _autoFallbackActiveInSession.value = false
        _lastDecoderError.value = null
        _decoderRebuildRevision.value = 0
        _firstFrameRenderedCount.value = 0
    }

    fun isSoftwareCodecName(name: String): Boolean {
        val lower = name.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower.startsWith("c2.android.") ||
            lower.startsWith("omx.google.") ||
            lower.contains(".sw.") ||
            lower.contains("_sw_") ||
            lower.endsWith(".sw") ||
            lower.contains("ffmpeg") ||
            lower.contains("libvpx") ||
            lower.contains("dav1d") ||
            lower.contains("soft")
    }

    fun isDecoderFailure(errorCode: Int, message: String?, causeName: String?): Boolean {
        if (errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
        ) {
            return true
        }
        val combined = "${message.orEmpty()} ${causeName.orEmpty()}".lowercase()
        return combined.contains("mediacodec") ||
            combined.contains("decoder") ||
            combined.contains("codec2") ||
            combined.contains("omx") ||
            combined.contains("graphics buffer") ||
            combined.contains("dequeueoutputbuffer")
    }

    fun isX86Architecture(
        abis: List<String>,
        hardware: String = "",
        model: String = ""
    ): Boolean {
        val hasX86Abi = abis.any { it.contains("x86", ignoreCase = true) }
        val hwLower = "$hardware $model".lowercase()
        return hasX86Abi ||
            hwLower.contains("android_x86") ||
            hwLower.contains("bliss") ||
            hwLower.contains("generic_x86")
    }

    private fun isX86DeviceSafe(): Boolean {
        return try {
            val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
            val hw = Build.HARDWARE.orEmpty()
            val model = Build.MODEL.orEmpty()
            isX86Architecture(abis, hw, model)
        } catch (_: Throwable) {
            false
        }
    }

    fun detectEnvironmentHint(): String? {
        return try {
            val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
            val hw = Build.HARDWARE.orEmpty()
            val model = Build.MODEL.orEmpty()
            if (isX86Architecture(abis, hw, model)) {
                "Android-x86 erkannt (${abis.firstOrNull() ?: "x86"}): Bei Black Screen oder TextureView-Absturz „Sicherer Modus (SW + CPU-Canvas)“ aktivieren."
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun formatDiagnosticLine(
        decoderName: String?,
        isSoftware: Boolean,
        effectiveMode: VideoDecoderMode,
        surfaceMode: VideoRenderSurfaceMode = _renderSurfaceMode.value
    ): String {
        val base = if (!decoderName.isNullOrBlank()) {
            val prefix = if (isSoftware) "SW" else "HW"
            "$prefix: $decoderName"
        } else {
            "Modus: ${effectiveMode.labelDe} (wartet auf Video)"
        }
        return "$base • ${surfaceMode.labelDe}"
    }
}
