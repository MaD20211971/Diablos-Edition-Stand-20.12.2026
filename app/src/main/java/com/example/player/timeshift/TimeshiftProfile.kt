package com.example.player.timeshift

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Modul-Eigentümer der aktiven Timeshift-Sitzung, damit Haupt-App und
 * Android TV Light sich den Ringbuffer unter `cacheDir/timeshift/` niemals teilen
 * oder gegenseitig überschreiben.
 */
enum class TimeshiftOwner {
    MAIN_APP,
    TV_LIGHT
}

/**
 * Umschaltbare Puffer- und Ringbuffer-Profile für schwaches Internet & Timeshift.
 *
 * - [STANDARD]: Ausgelegt auf ~30 GB freien Gerätespeicher (5 GB Ringbuffer, FIFO).
 * - [ANDROID_TV_LIGHT]: Reduziertes Limit (1 GB Ringbuffer) und geringerer RAM-Bedarf
 *   für den bestehenden Android-TV-Light-Pfad sowie schwächere TV-Boxen.
 */
enum class TimeshiftProfile(
    val storageKey: String,
    val labelDe: String,
    val shortLabel: String,
    val badgeProfileTag: String,
    val ringBufferLimitBytes: Long,
    val minFreeDiskReserveBytes: Long,
    val chunkTargetBytes: Long,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferMs: Int,
    val targetRamBufferBytes: Int,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val reconnectMaxRetries: Int,
    val reconnectBaseDelayMs: Long,
    val reconnectMaxDelayMs: Long,
    val descriptionDe: String
) {
    STANDARD(
        storageKey = "standard_5gb",
        labelDe = "Standard (5 GB · Schwaches Netz)",
        shortLabel = "5 GB",
        badgeProfileTag = "STD 5GB",
        ringBufferLimitBytes = 5L * 1024L * 1024L * 1024L,
        minFreeDiskReserveBytes = 512L * 1024L * 1024L,
        chunkTargetBytes = 2L * 1024L * 1024L,
        minBufferMs = 150_000,
        maxBufferMs = 360_000,
        bufferForPlaybackMs = 2_000,
        bufferForPlaybackAfterRebufferMs = 4_500,
        backBufferMs = 120_000,
        targetRamBufferBytes = 192 * 1024 * 1024,
        connectTimeoutMs = 18_000,
        readTimeoutMs = 45_000,
        reconnectMaxRetries = 12,
        reconnectBaseDelayMs = 500L,
        reconnectMaxDelayMs = 4_000L,
        descriptionDe = "5 GB FIFO-Ringbuffer in cacheDir/timeshift/ mit großzügigem Puffer für schwaches Internet."
    ),
    ANDROID_TV_LIGHT(
        storageKey = "tv_light_1gb",
        labelDe = "Android TV Light (1 GB)",
        shortLabel = "TV Light 1 GB",
        badgeProfileTag = "LIGHT 1GB",
        ringBufferLimitBytes = 1L * 1024L * 1024L * 1024L,
        minFreeDiskReserveBytes = 384L * 1024L * 1024L,
        chunkTargetBytes = 1L * 1024L * 1024L,
        minBufferMs = 90_000,
        maxBufferMs = 210_000,
        bufferForPlaybackMs = 1_500,
        bufferForPlaybackAfterRebufferMs = 3_000,
        backBufferMs = 60_000,
        targetRamBufferBytes = 96 * 1024 * 1024,
        connectTimeoutMs = 15_000,
        readTimeoutMs = 35_000,
        reconnectMaxRetries = 10,
        reconnectBaseDelayMs = 500L,
        reconnectMaxDelayMs = 3_500L,
        descriptionDe = "Reduziertes 1 GB FIFO-Limit und schonender RAM-Puffer für den Android-TV-Light-Modus."
    );

    val limitGbLabel: String
        get() = formatBytesCompact(ringBufferLimitBytes)

    companion object {
        fun fromStorageKey(key: String?): TimeshiftProfile {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: STANDARD
        }
    }
}

/**
 * Aktueller Wiedergabezustand der Live-Timeshift-Sitzung.
 */
enum class TimeshiftPlaybackMode {
    LIVE,
    PAUSED,
    TIMESHIFT,
    FALLBACK
}

/**
 * Unveränderlicher Laufzeitstatus für die minimale Player-Anzeige (`LIVE`, `PAUSIERT -mm:ss`,
 * Buffer-Belegung & aktives Profil).
 */
data class TimeshiftStatus(
    val mode: TimeshiftPlaybackMode = TimeshiftPlaybackMode.LIVE,
    val profile: TimeshiftProfile = TimeshiftProfile.STANDARD,
    val owner: TimeshiftOwner = TimeshiftOwner.MAIN_APP,
    val isActive: Boolean = false,
    val isEnabled: Boolean = true,
    val isProxySupported: Boolean = false,
    val isHlsStream: Boolean = false,
    val behindLiveMs: Long = 0L,
    val bufferUsedBytes: Long = 0L,
    val bufferLimitBytes: Long = TimeshiftProfile.STANDARD.ringBufferLimitBytes,
    val bufferedDurationMs: Long = 0L,
    val segmentCount: Int = 0,
    val evictedSegmentCount: Int = 0,
    val reconnectCount: Int = 0,
    val canSeekInBuffer: Boolean = false,
    val fallbackReason: String? = null,
    val channelKey: String? = null
) {
    val usageFraction: Float
        get() = if (bufferLimitBytes <= 0L) 0f else (bufferUsedBytes.toFloat() / bufferLimitBytes.toFloat()).coerceIn(0f, 1f)

    val isDelayedFromLive: Boolean
        get() = mode == TimeshiftPlaybackMode.PAUSED || (mode == TimeshiftPlaybackMode.TIMESHIFT && behindLiveMs >= 2_000L)

    fun formatPrimaryBadgeText(): String = when (mode) {
        TimeshiftPlaybackMode.PAUSED -> "PAUSIERT -${formatTimeshiftDuration(behindLiveMs)}"
        TimeshiftPlaybackMode.TIMESHIFT -> "TIMESHIFT -${formatTimeshiftDuration(behindLiveMs)}"
        TimeshiftPlaybackMode.FALLBACK -> "LIVE"
        TimeshiftPlaybackMode.LIVE -> "LIVE"
    }

    fun formatBufferUsageText(): String {
        return "${formatBytesCompact(bufferUsedBytes)} / ${formatBytesCompact(bufferLimitBytes)}"
    }

    fun formatCompactStatusLine(): String {
        val stateText = formatPrimaryBadgeText()
        return if (isProxySupported && isActive) {
            "$stateText • ${formatBufferUsageText()} • ${profile.badgeProfileTag}"
        } else {
            "$stateText • ${profile.badgeProfileTag}"
        }
    }
}

/**
 * Ergebnis der Timeshift-Vorbereitung für einen Live-Stream.
 */
sealed class TimeshiftPrepareResult {
    data class Proxied(
        val localUrl: String,
        val isHls: Boolean,
        val mimeType: String,
        val profile: TimeshiftProfile
    ) : TimeshiftPrepareResult()

    data class Fallback(
        val directUrl: String,
        val reason: String,
        val profile: TimeshiftProfile
    ) : TimeshiftPrepareResult()
}

/**
 * Persistenter Konfigurations-Store für Timeshift und Profilwahl.
 */
object TimeshiftSettings {
    private const val TAG = "TimeshiftSettings"
    private const val PREFS_NAME = "timeshift_prefs"
    private const val KEY_ENABLED = "timeshift_enabled"
    private const val KEY_MAIN_PROFILE = "timeshift_main_profile"
    private const val KEY_TV_LIGHT_PROFILE = "timeshift_tv_light_profile"

    @Volatile
    private var initialized: Boolean = false

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _mainProfile = MutableStateFlow(TimeshiftProfile.STANDARD)
    val mainProfile: StateFlow<TimeshiftProfile> = _mainProfile.asStateFlow()

    private val _tvLightProfile = MutableStateFlow(TimeshiftProfile.ANDROID_TV_LIGHT)
    val tvLightProfile: StateFlow<TimeshiftProfile> = _tvLightProfile.asStateFlow()

    private val _configRevision = MutableStateFlow(0)
    val configRevision: StateFlow<Int> = _configRevision.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            _mainProfile.value = TimeshiftProfile.fromStorageKey(
                prefs.getString(KEY_MAIN_PROFILE, TimeshiftProfile.STANDARD.storageKey)
            )
            _tvLightProfile.value = TimeshiftProfile.fromStorageKey(
                prefs.getString(KEY_TV_LIGHT_PROFILE, TimeshiftProfile.ANDROID_TV_LIGHT.storageKey)
            )
        }
        initialized = true
    }

    fun isEnabled(): Boolean = _enabled.value

    fun currentProfile(owner: TimeshiftOwner): TimeshiftProfile {
        return when (owner) {
            TimeshiftOwner.MAIN_APP -> _mainProfile.value
            TimeshiftOwner.TV_LIGHT -> _tvLightProfile.value
        }
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        if (_enabled.value == enabled) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
        }
        _enabled.value = enabled
        _configRevision.value += 1
        safeLog("Timeshift enabled=$enabled")
    }

    @Synchronized
    fun setProfile(context: Context, owner: TimeshiftOwner, profile: TimeshiftProfile) {
        ensureInitialized(context)
        val current = currentProfile(owner)
        if (current == profile) return
        val key = when (owner) {
            TimeshiftOwner.MAIN_APP -> KEY_MAIN_PROFILE
            TimeshiftOwner.TV_LIGHT -> KEY_TV_LIGHT_PROFILE
        }
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(key, profile.storageKey)
                .apply()
        }
        when (owner) {
            TimeshiftOwner.MAIN_APP -> _mainProfile.value = profile
            TimeshiftOwner.TV_LIGHT -> _tvLightProfile.value = profile
        }
        _configRevision.value += 1
        safeLog("Timeshift profile[$owner]=$profile")
    }

    fun toggleProfile(context: Context, owner: TimeshiftOwner): TimeshiftProfile {
        ensureInitialized(context)
        val next = if (currentProfile(owner) == TimeshiftProfile.STANDARD) {
            TimeshiftProfile.ANDROID_TV_LIGHT
        } else {
            TimeshiftProfile.STANDARD
        }
        setProfile(context, owner, next)
        return next
    }

    internal fun resetForTesting(
        enabled: Boolean = true,
        mainProfile: TimeshiftProfile = TimeshiftProfile.STANDARD,
        tvLightProfile: TimeshiftProfile = TimeshiftProfile.ANDROID_TV_LIGHT
    ) {
        initialized = true
        _enabled.value = enabled
        _mainProfile.value = mainProfile
        _tvLightProfile.value = tvLightProfile
        _configRevision.value = 0
    }

    private fun safeLog(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
            // JVM Unit-Test-Umgebung
        }
    }
}

/**
 * Formatiert eine Dauer kompakt als `mm:ss` bzw. `h:mm:ss` ab 60 Minuten.
 */
fun formatTimeshiftDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.GERMAN, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.GERMAN, "%02d:%02d", minutes, seconds)
    }
}

/**
 * Formatiert Byte-Größen lesbar für das deutsche UI (`0 MB`, `42 MB`, `1,2 GB`, `5,0 GB`).
 */
fun formatBytesCompact(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        safe >= gb.toLong() -> String.format(Locale.GERMAN, "%.1f GB", safe / gb)
        safe >= mb.toLong() -> String.format(Locale.GERMAN, "%.0f MB", safe / mb)
        safe >= kb.toLong() -> String.format(Locale.GERMAN, "%.0f KB", safe / kb)
        else -> "0 MB"
    }
}
