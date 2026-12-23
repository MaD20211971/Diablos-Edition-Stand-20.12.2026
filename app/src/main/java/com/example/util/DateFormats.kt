package com.example.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, lock-free [SimpleDateFormat] cache backed by [ThreadLocal] per
 * `(pattern, locale, timeZone)` tuple. Avoids repeated allocations and removes
 * `synchronized` contention during heavy XMLTV/EPG parsing and Compose rendering.
 */
object DateFormats {

    private data class FormatKey(
        val pattern: String,
        val localeTag: String,
        val timeZoneId: String?
    )

    private val cache = ConcurrentHashMap<FormatKey, ThreadLocal<SimpleDateFormat>>()

    fun get(
        pattern: String,
        locale: Locale = Locale.US,
        timeZone: TimeZone? = null
    ): SimpleDateFormat {
        val tzId = timeZone?.id
        val key = FormatKey(pattern = pattern, localeTag = locale.toLanguageTag(), timeZoneId = tzId)
        val threadLocal = cache.getOrPut(key) {
            object : ThreadLocal<SimpleDateFormat>() {
                override fun initialValue(): SimpleDateFormat {
                    return SimpleDateFormat(pattern, locale).apply {
                        if (timeZone != null) {
                            this.timeZone = timeZone
                        }
                    }
                }
            }
        }
        val formatter = threadLocal.get() ?: SimpleDateFormat(pattern, locale).also { threadLocal.set(it) }
        // Guard against SimpleDateFormat.parse() mutating timeZone when input carries an offset
        formatter.timeZone = timeZone ?: TimeZone.getDefault()
        return formatter
    }

    fun format(
        timestampMs: Long,
        pattern: String,
        locale: Locale = Locale.GERMANY,
        timeZone: TimeZone? = null
    ): String {
        return get(pattern = pattern, locale = locale, timeZone = timeZone).format(Date(timestampMs))
    }

    fun parseMillis(
        input: String,
        pattern: String,
        locale: Locale = Locale.US,
        timeZone: TimeZone? = null
    ): Long? {
        return get(pattern = pattern, locale = locale, timeZone = timeZone).parse(input)?.time
    }
}
