package com.example.iptv.data.player

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

data class WatchProgress(
    val streamUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
) {
    val progressPercent: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

object WatchProgressHelper {
    private const val PREFS_NAME = "iptv_watch_progress"
    private const val KEY_PREFIX = "pos_"
    private const val DUR_PREFIX = "dur_"
    private const val TIME_PREFIX = "time_"
    private const val MAX_ENTRIES = 200

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun sanitizeKey(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(24)
        for (i in 0 until 12) {
            val b = digest[i].toInt() and 0xFF
            sb.append(HEX_CHARS[b ushr 4])
            sb.append(HEX_CHARS[b and 0x0F])
        }
        return sb.toString()
    }

    private fun legacyKey(key: String): String = key.hashCode().toString()

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    )

    fun saveProgress(context: Context, streamUrl: String, positionMs: Long, durationMs: Long) {
        if (streamUrl.isBlank()) return
        val key = sanitizeKey(streamUrl)
        val prefs = getPrefs(context)
        // Only save if watched for more than 10s and not within the last 25s of the video
        if (positionMs > 10_000L && (durationMs <= 0L || positionMs < durationMs - 25_000L)) {
            val now = System.currentTimeMillis()
            val editor = prefs.edit()
                .putLong(KEY_PREFIX + key, positionMs)
                .putLong(DUR_PREFIX + key, durationMs)
                .putLong(TIME_PREFIX + key, now)
            pruneIfNeeded(prefs, editor, key)
            editor.apply()
        } else if (durationMs > 0L && positionMs >= durationMs - 25_000L) {
            // Reached near the end of the movie / episode -> mark as finished
            clearProgress(context, streamUrl)
        }
    }

    private fun pruneIfNeeded(
        prefs: SharedPreferences,
        editor: SharedPreferences.Editor,
        keepKey: String
    ) {
        val all = prefs.all
        val timeEntries = ArrayList<Pair<String, Long>>()
        for ((k, v) in all) {
            if (k.startsWith(TIME_PREFIX) && v is Long) {
                timeEntries.add(k.removePrefix(TIME_PREFIX) to v)
            }
        }
        if (timeEntries.size <= MAX_ENTRIES) return
        timeEntries.sortBy { it.second }
        val toRemove = timeEntries.size - MAX_ENTRIES
        var removed = 0
        for ((entryKey, _) in timeEntries) {
            if (removed >= toRemove) break
            if (entryKey == keepKey) continue
            editor.remove(KEY_PREFIX + entryKey)
            editor.remove(DUR_PREFIX + entryKey)
            editor.remove(TIME_PREFIX + entryKey)
            removed++
        }
    }

    fun getSavedPosition(context: Context, streamUrl: String): Long {
        if (streamUrl.isBlank()) return 0L
        val prefs = getPrefs(context)
        val key = sanitizeKey(streamUrl)
        val pos = prefs.getLong(KEY_PREFIX + key, -1L)
        if (pos >= 0L) return pos
        return prefs.getLong(KEY_PREFIX + legacyKey(streamUrl), 0L)
    }

    fun getSavedProgress(context: Context, streamUrl: String): WatchProgress? {
        if (streamUrl.isBlank()) return null
        val prefs = getPrefs(context)
        val key = sanitizeKey(streamUrl)
        var effectiveKey = key
        var pos = prefs.getLong(KEY_PREFIX + key, 0L)
        if (pos <= 0L) {
            val leg = legacyKey(streamUrl)
            pos = prefs.getLong(KEY_PREFIX + leg, 0L)
            if (pos <= 0L) return null
            effectiveKey = leg
        }
        val dur = prefs.getLong(DUR_PREFIX + effectiveKey, 0L)
        val time = prefs.getLong(TIME_PREFIX + effectiveKey, 0L)
        return WatchProgress(streamUrl, pos, dur, time)
    }

    fun clearProgress(context: Context, streamUrl: String) {
        if (streamUrl.isBlank()) return
        val key = sanitizeKey(streamUrl)
        val leg = legacyKey(streamUrl)
        getPrefs(context).edit()
            .remove(KEY_PREFIX + key)
            .remove(DUR_PREFIX + key)
            .remove(TIME_PREFIX + key)
            .remove(KEY_PREFIX + leg)
            .remove(DUR_PREFIX + leg)
            .remove(TIME_PREFIX + leg)
            .apply()
    }
}
