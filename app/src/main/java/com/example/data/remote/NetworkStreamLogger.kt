package com.example.data.remote

import android.util.Log
import java.util.concurrent.CopyOnWriteArraySet
import okhttp3.Interceptor
import okhttp3.Response

object NetworkStreamLogger {
    const val TAG = "KoolTvNetwork"
    private const val MAX_BUFFER_SIZE = 200

    enum class LogLevel {
        DEBUG,
        INFO,
        WARN,
        ERROR
    }

    data class LogEntry(
        val timestampMs: Long,
        val level: LogLevel,
        val tag: String,
        val message: String,
        val url: String? = null,
        val statusCode: Int? = null
    )

    fun interface Sink {
        fun onLog(entry: LogEntry)
    }

    private val bufferLock = Any()
    private val recentBuffer = ArrayDeque<LogEntry>(MAX_BUFFER_SIZE)
    private val listeners = CopyOnWriteArraySet<Sink>()

    @Volatile
    var isEnabled: Boolean = true

    fun addSink(sink: Sink) {
        listeners.add(sink)
    }

    fun removeSink(sink: Sink) {
        listeners.remove(sink)
    }

    fun recentEntries(limit: Int = MAX_BUFFER_SIZE): List<LogEntry> {
        val capped = limit.coerceIn(1, MAX_BUFFER_SIZE)
        synchronized(bufferLock) {
            val size = recentBuffer.size
            if (size <= capped) return recentBuffer.toList()
            return recentBuffer.drop(size - capped)
        }
    }

    fun clear() {
        synchronized(bufferLock) {
            recentBuffer.clear()
        }
    }

    fun logResolvedUrlBeforeValidation(
        stage: String,
        finalResolvedUrl: String,
        sourceUrl: String? = null,
        headers: Map<String, String> = emptyMap(),
        allowHtmlBody: Boolean = false
    ) {
        if (!isEnabled) return
        val msg = buildString {
            append("[PRE-VALIDATE][")
            append(stage)
            append("] resolvedUrl=")
            append(finalResolvedUrl)
            if (!sourceUrl.isNullOrBlank() && sourceUrl != finalResolvedUrl) {
                append(" sourceUrl=")
                append(sourceUrl)
            }
            append(" allowHtml=")
            append(allowHtmlBody)
            val summary = summarizeHeaders(headers)
            if (summary.isNotEmpty()) {
                append(" headers={")
                append(summary)
                append("}")
            }
        }
        emit(LogLevel.INFO, msg, url = finalResolvedUrl)
    }

    fun logValidatorRequestAttempt(
        method: String,
        targetUrl: String,
        useRange: Boolean = false
    ) {
        if (!isEnabled) return
        val rangeSuffix = if (useRange) " [Range: bytes=0-4095]" else ""
        emit(
            level = LogLevel.DEBUG,
            message = "[VALIDATE-FETCH] $method$rangeSuffix -> $targetUrl",
            url = targetUrl
        )
    }

    fun logValidationOutcome(
        method: String,
        requestedUrl: String,
        finalUrl: String?,
        statusCode: Int,
        contentType: String = "",
        detail: String = "",
        durationMs: Long = 0L
    ) {
        if (!isEnabled) return
        val level = when {
            statusCode == 404 || statusCode >= 500 || statusCode == 0 -> LogLevel.ERROR
            statusCode in 400..499 -> LogLevel.WARN
            else -> LogLevel.INFO
        }
        val msg = buildString {
            append("[VALIDATE-RESULT] HTTP ")
            append(statusCode)
            append(" (")
            append(method)
            append(") url=")
            append(requestedUrl)
            if (!finalUrl.isNullOrBlank() && finalUrl != requestedUrl) {
                append(" -> finalUrl=")
                append(finalUrl)
            }
            if (contentType.isNotBlank()) {
                append(" ct=")
                append(contentType)
            }
            if (detail.isNotBlank()) {
                append(" detail=")
                append(detail)
            }
            if (durationMs > 0L) {
                append(" (")
                append(durationMs)
                append("ms)")
            }
        }
        emit(level, msg, url = finalUrl ?: requestedUrl, statusCode = statusCode)
    }

    fun logUrlResolution(stage: String, rawUrl: String, resolvedUrl: String) {
        if (!isEnabled) return
        emit(
            level = LogLevel.INFO,
            message = "[URL-RESOLVE][$stage] raw=$rawUrl -> resolved=$resolvedUrl",
            url = resolvedUrl
        )
    }

    fun logEndpointFailure(
        stage: String,
        endpointUrl: String,
        statusCode: Int? = null,
        reason: String
    ) {
        if (!isEnabled) return
        val codeText = statusCode?.let { " HTTP $it" }.orEmpty()
        emit(
            level = LogLevel.WARN,
            message = "[ENDPOINT-FAIL][$stage]$codeText url=$endpointUrl reason=$reason",
            url = endpointUrl,
            statusCode = statusCode
        )
    }

    fun logReachabilityChange(isOnline: Boolean, detail: String) {
        if (!isEnabled) return
        val status = if (isOnline) "CONNECTED" else "DISCONNECTED"
        emit(
            level = if (isOnline) LogLevel.INFO else LogLevel.WARN,
            message = "[REACHABILITY] state=$status detail=$detail"
        )
    }

    fun createDiagnosticInterceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val requestUrl = request.url.toString()
        val startNs = System.nanoTime()
        try {
            val response: Response = chain.proceed(request)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val finalUrl = response.request.url.toString()
            if (response.code >= 400 || finalUrl != requestUrl) {
                val level = if (response.code == 404 || response.code >= 500) LogLevel.ERROR else LogLevel.WARN
                val redirectInfo = if (finalUrl != requestUrl) " -> $finalUrl" else ""
                emit(
                    level = level,
                    message = "[HTTP ${response.code}] ${request.method} $requestUrl$redirectInfo (${elapsedMs}ms)",
                    url = finalUrl,
                    statusCode = response.code
                )
            }
            response
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            emit(
                level = LogLevel.ERROR,
                message = "[HTTP-IO-FAIL] ${request.method} $requestUrl (${elapsedMs}ms): ${t.javaClass.simpleName}: ${t.localizedMessage}",
                url = requestUrl,
                statusCode = 0
            )
            throw t
        }
    }

    private fun summarizeHeaders(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        return headers.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString(", ") { (k, v) ->
                val lower = k.lowercase()
                val safeVal = if (lower == "authorization" ||
                    lower == "cookie" ||
                    lower == "mediahubmx-signature"
                ) {
                    "<redacted>"
                } else {
                    v
                }
                "$k=$safeVal"
            }
    }

    private fun emit(level: LogLevel, message: String, url: String? = null, statusCode: Int? = null) {
        val entry = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = TAG,
            message = message,
            url = url,
            statusCode = statusCode
        )
        synchronized(bufferLock) {
            if (recentBuffer.size >= MAX_BUFFER_SIZE) {
                recentBuffer.removeFirst()
            }
            recentBuffer.addLast(entry)
        }
        for (sink in listeners) {
            runCatching { sink.onLog(entry) }
        }
        val loggedToAndroid = runCatching {
            when (level) {
                LogLevel.DEBUG -> Log.d(TAG, message)
                LogLevel.INFO -> Log.i(TAG, message)
                LogLevel.WARN -> Log.w(TAG, message)
                LogLevel.ERROR -> Log.e(TAG, message)
            }
            true
        }.getOrDefault(false)
        if (!loggedToAndroid) {
            println("[$TAG/${level.name}] $message")
        }
    }
}
