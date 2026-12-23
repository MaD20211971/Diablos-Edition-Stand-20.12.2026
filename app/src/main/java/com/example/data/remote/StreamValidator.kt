package com.example.data.remote

import com.example.domain.model.PlayableStream
import com.example.domain.model.StreamSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

sealed class StreamValidationResult {
    data class Valid(
        val finalUrl: String,
        val statusCode: Int,
        val contentType: String,
        val contentLength: Long,
        val isHls: Boolean,
        val fullHtmlBody: String? = null
    ) : StreamValidationResult()

    data class Invalid(
        val reason: String,
        val statusCode: Int = 0
    ) : StreamValidationResult()
}

class StreamValidator(
    private val client: OkHttpClient = sharedClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    private val recentValidLock = Any()
    private val recentValidEntries = object : LinkedHashMap<String, CachedValidation>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedValidation>?): Boolean {
            return size > MAX_RECENT_CACHE_SIZE
        }
    }

    private data class CachedValidation(
        val result: StreamValidationResult.Valid,
        val validatedAtMs: Long
    )

    suspend fun validateStreamHeaders(
        url: String,
        headers: Map<String, String> = emptyMap(),
        allowHtmlBody: Boolean = false,
        useRecentCache: Boolean = false
    ): StreamValidationResult = withContext(ioDispatcher) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) {
            return@withContext StreamValidationResult.Invalid("Stream-URL ist leer")
        }
        val lower = cleanUrl.lowercase(Locale.US)
        if (lower.startsWith("file://") || lower.startsWith("content://")) {
            return@withContext StreamValidationResult.Valid(
                finalUrl = cleanUrl,
                statusCode = 200,
                contentType = "video/mp4",
                contentLength = -1L,
                isHls = false
            )
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return@withContext StreamValidationResult.Invalid("Nicht unterstütztes Stream-Protokoll")
        }

        val effectiveHeaders = normalizeHeaders(headers)
        NetworkStreamLogger.logResolvedUrlBeforeValidation(
            stage = if (allowHtmlBody) "StreamValidator.Unwrap" else "StreamValidator.HeaderCheck",
            finalResolvedUrl = cleanUrl,
            headers = effectiveHeaders,
            allowHtmlBody = allowHtmlBody
        )
        val cacheKey = if (useRecentCache && !allowHtmlBody) {
            "$cleanUrl|${effectiveHeaders.hashCode()}"
        } else {
            null
        }
        if (cacheKey != null) {
            val now = System.currentTimeMillis()
            synchronized(recentValidLock) {
                val cached = recentValidEntries[cacheKey]
                if (cached != null && now - cached.validatedAtMs <= RECENT_VALIDATION_TTL_MS) {
                    return@withContext cached.result
                }
            }
        }

        val outcome = performHeaderValidation(
            url = cleanUrl,
            headers = effectiveHeaders,
            allowHtmlBody = allowHtmlBody
        )
        if (cacheKey != null && outcome is StreamValidationResult.Valid) {
            synchronized(recentValidLock) {
                recentValidEntries[cacheKey] = CachedValidation(
                    result = outcome,
                    validatedAtMs = System.currentTimeMillis()
                )
            }
        }
        outcome
    }

    suspend fun validatePlayableStreamOrFallback(
        stream: PlayableStream,
        useRecentCache: Boolean = true,
        unwrapCandidate: (suspend (StreamSource) -> ResolvedPlayTarget?)? = null
    ): Result<PlayableStream> = withContext(ioDispatcher) {
        val primary = validateStreamHeaders(
            url = stream.streamUrl,
            headers = stream.headers,
            allowHtmlBody = false,
            useRecentCache = useRecentCache
        )
        if (primary is StreamValidationResult.Valid) {
            val effectiveMime = if (primary.isHls) {
                HLS_MIME_TYPE
            } else {
                stream.mimeType ?: inferMimeType(primary.finalUrl, primary.contentType)
            }
            return@withContext Result.success(
                stream.copy(
                    streamUrl = primary.finalUrl,
                    mimeType = effectiveMime
                )
            )
        }

        var lastReason = (primary as? StreamValidationResult.Invalid)?.reason
            ?: "HTTP-Header-Prüfung fehlgeschlagen"

        val backupCandidates = stream.sources
            .distinctBy { it.url }
            .filter { it.url.isNotBlank() && it.url != stream.activeSourceUrl && it.url != stream.streamUrl }
            .take(8)

        for (candidate in backupCandidates) {
            if (unwrapCandidate != null) {
                val resolved = runCatching { unwrapCandidate(candidate) }.getOrNull()
                if (resolved != null && resolved.url.isNotBlank()) {
                    return@withContext Result.success(
                        stream.copy(
                            streamUrl = resolved.url,
                            headers = resolved.headers,
                            resolution = resolved.quality ?: candidate.tag ?: stream.resolution,
                            activeSourceUrl = candidate.url,
                            mimeType = if (resolved.isHls) HLS_MIME_TYPE else inferMimeType(resolved.url)
                        )
                    )
                }
            }
            val check = validateSourceDirect(candidate)
            if (check is StreamValidationResult.Valid) {
                val mergedHeaders = normalizeHeaders(candidate.headers)
                return@withContext Result.success(
                    stream.copy(
                        streamUrl = check.finalUrl,
                        headers = mergedHeaders,
                        resolution = candidate.tag ?: stream.resolution,
                        activeSourceUrl = candidate.url,
                        mimeType = if (check.isHls) HLS_MIME_TYPE else inferMimeType(check.finalUrl)
                    )
                )
            } else if (check is StreamValidationResult.Invalid) {
                lastReason = check.reason
            }
        }

        Result.failure(IOException("Kein abspielbarer Stream gefunden ($lastReason)"))
    }

    private suspend fun validateSourceDirect(source: StreamSource): StreamValidationResult {
        val url = source.url.trim()
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return StreamValidationResult.Invalid("Keine direkte Stream-URL")
        }
        return validateStreamHeaders(
            url = url,
            headers = source.headers,
            allowHtmlBody = false,
            useRecentCache = false
        )
    }

    private fun performHeaderValidation(
        url: String,
        headers: Map<String, String>,
        allowHtmlBody: Boolean
    ): StreamValidationResult {
        val headResult = executeHeadCheck(url, headers, allowHtmlBody)
        when (headResult) {
            is HeadOutcome.Accepted -> {
                if (headResult.needsBodyPeek) {
                    return executeGetPeekCheck(
                        url = headResult.finalUrl,
                        headers = headers,
                        allowHtmlBody = allowHtmlBody
                    )
                }
                return headResult.valid
            }
            is HeadOutcome.Rejected -> {
                return headResult.invalid
            }
            HeadOutcome.NeedsGetFallback -> {
                return executeGetPeekCheck(
                    url = url,
                    headers = headers,
                    allowHtmlBody = allowHtmlBody
                )
            }
        }
    }

    private sealed class HeadOutcome {
        data class Accepted(
            val valid: StreamValidationResult.Valid,
            val finalUrl: String,
            val needsBodyPeek: Boolean
        ) : HeadOutcome()

        data class Rejected(val invalid: StreamValidationResult.Invalid) : HeadOutcome()
        data object NeedsGetFallback : HeadOutcome()
    }

    private fun executeHeadCheck(
        url: String,
        headers: Map<String, String>,
        allowHtmlBody: Boolean
    ): HeadOutcome {
        val reqBuilder = Request.Builder().url(url).head()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }

        NetworkStreamLogger.logValidatorRequestAttempt(method = "HEAD", targetUrl = url)
        val startNs = System.nanoTime()
        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                val code = resp.code
                val contentType = (resp.header("Content-Type") ?: resp.body?.contentType()?.toString())
                    .orEmpty()
                    .trim()
                val finalUrl = resp.request.url.toString()
                if (code == 400 || code == 403 || code == 404 || code == 405 || code == 406 ||
                    code == 429 || code == 500 || code == 501 || code == 503
                ) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "HEAD",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "needs_get_fallback",
                        durationMs = durationMs
                    )
                    return@use HeadOutcome.NeedsGetFallback
                }
                if (!resp.isSuccessful) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "HEAD",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "head_rejected",
                        durationMs = durationMs
                    )
                    return@use HeadOutcome.Rejected(
                        StreamValidationResult.Invalid("HTTP $code", code)
                    )
                }

                val lowerCt = contentType.lowercase(Locale.US)
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val isHls = isHlsSignature(finalUrl, lowerCt, sampleText = "")

                if (isExplicitlyNonPlayableType(lowerCt)) {
                    if (lowerCt.contains("text/html") ||
                        lowerCt.contains("application/xhtml") ||
                        (allowHtmlBody && lowerCt.contains("application/json"))
                    ) {
                        NetworkStreamLogger.logValidationOutcome(
                            method = "HEAD",
                            requestedUrl = url,
                            finalUrl = finalUrl,
                            statusCode = code,
                            contentType = contentType,
                            detail = "html_or_json_needs_get",
                            durationMs = durationMs
                        )
                        return@use HeadOutcome.NeedsGetFallback
                    }
                    NetworkStreamLogger.logValidationOutcome(
                        method = "HEAD",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "non_playable_content_type",
                        durationMs = durationMs
                    )
                    return@use HeadOutcome.Rejected(
                        StreamValidationResult.Invalid("Ungültiger Inhaltstyp ($contentType)", code)
                    )
                }

                if (contentLength == 0L) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "HEAD",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "content_length_0_needs_get",
                        durationMs = durationMs
                    )
                    return@use HeadOutcome.NeedsGetFallback
                }

                val cleanHeadPath = finalUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
                val clearlyPlayableType = isClearlyMediaContentType(lowerCt)
                val needsBodyPeek = !clearlyPlayableType ||
                    cleanHeadPath.endsWith("master.txt") ||
                    cleanHeadPath.endsWith("index.txt")
                NetworkStreamLogger.logValidationOutcome(
                    method = "HEAD",
                    requestedUrl = url,
                    finalUrl = finalUrl,
                    statusCode = code,
                    contentType = contentType,
                    detail = if (needsBodyPeek) "needs_body_peek" else "accepted_head",
                    durationMs = durationMs
                )
                HeadOutcome.Accepted(
                    valid = StreamValidationResult.Valid(
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        contentLength = contentLength,
                        isHls = isHls
                    ),
                    finalUrl = finalUrl,
                    needsBodyPeek = needsBodyPeek
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            NetworkStreamLogger.logValidationOutcome(
                method = "HEAD",
                requestedUrl = url,
                finalUrl = null,
                statusCode = 0,
                detail = "io_fallback: ${e.localizedMessage.orEmpty()}",
                durationMs = durationMs
            )
            HeadOutcome.NeedsGetFallback
        } catch (e: Throwable) {
            val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            NetworkStreamLogger.logValidationOutcome(
                method = "HEAD",
                requestedUrl = url,
                finalUrl = null,
                statusCode = 0,
                detail = e.localizedMessage ?: "Verbindungsfehler",
                durationMs = durationMs
            )
            HeadOutcome.Rejected(
                StreamValidationResult.Invalid(e.localizedMessage ?: "Verbindungsfehler")
            )
        }
    }

    private fun executeGetPeekCheck(
        url: String,
        headers: Map<String, String>,
        allowHtmlBody: Boolean
    ): StreamValidationResult {
        if (allowHtmlBody) {
            return when (val fullAttempt = performSingleGetPeek(url, headers, useRange = false, allowHtmlBody = true)) {
                is GetPeekOutcome.Done -> fullAttempt.result
                GetPeekOutcome.RetryWithoutRange -> StreamValidationResult.Invalid("Stream-Endpunkt nicht erreichbar")
            }
        }
        val rangeAttempt = performSingleGetPeek(url, headers, useRange = true, allowHtmlBody = false)
        if (rangeAttempt is GetPeekOutcome.RetryWithoutRange) {
            return when (val plainAttempt = performSingleGetPeek(url, headers, useRange = false, allowHtmlBody = false)) {
                is GetPeekOutcome.Done -> plainAttempt.result
                GetPeekOutcome.RetryWithoutRange -> StreamValidationResult.Invalid("HTTP Range nicht unterstützt")
            }
        }
        return (rangeAttempt as GetPeekOutcome.Done).result
    }

    private sealed class GetPeekOutcome {
        data class Done(val result: StreamValidationResult) : GetPeekOutcome()
        data object RetryWithoutRange : GetPeekOutcome()
    }

    private fun performSingleGetPeek(
        url: String,
        headers: Map<String, String>,
        useRange: Boolean,
        allowHtmlBody: Boolean
    ): GetPeekOutcome {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }
        if (useRange) {
            reqBuilder.header("Range", "bytes=0-4095")
        }

        NetworkStreamLogger.logValidatorRequestAttempt(method = "GET", targetUrl = url, useRange = useRange)
        val startNs = System.nanoTime()
        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                val code = resp.code
                val contentType = (resp.header("Content-Type") ?: resp.body?.contentType()?.toString())
                    .orEmpty()
                    .trim()
                val finalUrl = resp.request.url.toString()
                if (useRange && (code == 400 || code == 403 || code == 405 || code == 412 || code == 416 || code == 501)) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "retry_without_range",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.RetryWithoutRange
                }
                if (!resp.isSuccessful) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "get_failed",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("HTTP $code", code)
                    )
                }

                val lowerCt = contentType.lowercase(Locale.US)
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val isHtmlHeader = lowerCt.contains("text/html") || lowerCt.contains("application/xhtml")

                val body = resp.body
                val bytes = if (body == null) {
                    ByteArray(0)
                } else {
                    body.byteStream().use { input ->
                        val initial = readStreamUpTo(input, MAX_PEEK_BYTES)
                        val initialText = String(initial, Charsets.UTF_8)
                        val initialSample = initialText.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(2048)
                        val initialLooksHtml = isHtmlHeader ||
                            initialSample.startsWith("<html", ignoreCase = true) ||
                            initialSample.startsWith("<!doctype", ignoreCase = true) ||
                            initialSample.startsWith("<script", ignoreCase = true) ||
                            initialSample.startsWith("<head", ignoreCase = true) ||
                            initialSample.startsWith("<body", ignoreCase = true) ||
                            initialSample.startsWith("<!--") ||
                            initialSample.contains("<html", ignoreCase = true) ||
                            initialSample.contains("<script", ignoreCase = true) ||
                            initialSample.contains("<iframe", ignoreCase = true)

                        val initialLooksJson = lowerCt.contains("application/json") ||
                            initialSample.startsWith("{") ||
                            initialSample.startsWith("[")

                        if (allowHtmlBody &&
                            (initialLooksHtml || initialLooksJson) &&
                            !initialSample.startsWith("#EXTM3U") &&
                            initial.size >= MAX_PEEK_BYTES
                        ) {
                            val rest = readStreamUpTo(input, MAX_HTML_BYTES - initial.size)
                            initial + rest
                        } else {
                            initial
                        }
                    }
                }
                val text = String(bytes, Charsets.UTF_8)
                val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')

                if (trimmed.startsWith("#EXTM3U")) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType.ifBlank { "application/vnd.apple.mpegurl" },
                        detail = "hls_manifest_ok",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Valid(
                            finalUrl = finalUrl,
                            statusCode = code,
                            contentType = contentType.ifBlank { "application/vnd.apple.mpegurl" },
                            contentLength = contentLength,
                            isHls = true
                        )
                    )
                }

                val peekSample = trimmed.take(2048)
                val looksLikeHtml = isHtmlHeader ||
                    peekSample.startsWith("<html", ignoreCase = true) ||
                    peekSample.startsWith("<!doctype", ignoreCase = true) ||
                    peekSample.startsWith("<script", ignoreCase = true) ||
                    peekSample.startsWith("<head", ignoreCase = true) ||
                    peekSample.startsWith("<body", ignoreCase = true) ||
                    peekSample.startsWith("<!--") ||
                    peekSample.contains("<html", ignoreCase = true) ||
                    peekSample.contains("<script", ignoreCase = true) ||
                    peekSample.contains("<iframe", ignoreCase = true)

                if (looksLikeHtml) {
                    if (allowHtmlBody) {
                        NetworkStreamLogger.logValidationOutcome(
                            method = "GET",
                            requestedUrl = url,
                            finalUrl = finalUrl,
                            statusCode = code,
                            contentType = contentType.ifBlank { "text/html" },
                            detail = "html_body_for_unwrap",
                            durationMs = durationMs
                        )
                        return@use GetPeekOutcome.Done(
                            StreamValidationResult.Valid(
                                finalUrl = finalUrl,
                                statusCode = code,
                                contentType = contentType.ifBlank { "text/html" },
                                contentLength = contentLength,
                                isHls = false,
                                fullHtmlBody = text
                            )
                        )
                    }
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "unexpected_html_rejected",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("Server lieferte Webseite statt Videostream", code)
                    )
                }

                val looksLikeJsonPayload = lowerCt.contains("application/json") ||
                    trimmed.startsWith("{") ||
                    trimmed.startsWith("[")
                if (looksLikeJsonPayload) {
                    if (allowHtmlBody) {
                        NetworkStreamLogger.logValidationOutcome(
                            method = "GET",
                            requestedUrl = url,
                            finalUrl = finalUrl,
                            statusCode = code,
                            contentType = contentType.ifBlank { "application/json" },
                            detail = "json_body_for_unwrap",
                            durationMs = durationMs
                        )
                        return@use GetPeekOutcome.Done(
                            StreamValidationResult.Valid(
                                finalUrl = finalUrl,
                                statusCode = code,
                                contentType = contentType.ifBlank { "application/json" },
                                contentLength = contentLength,
                                isHls = false,
                                fullHtmlBody = text
                            )
                        )
                    }
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "unexpected_json_rejected",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("Server lieferte JSON statt Videostream", code)
                    )
                }

                if (isExplicitlyNonPlayableType(lowerCt)) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "non_playable_type",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("Ungültiger Inhaltstyp ($contentType)", code)
                    )
                }

                val isHls = isHlsSignature(finalUrl, lowerCt, trimmed)
                if (bytes.isEmpty()) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "empty_body_rejected",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("Leerer Stream-Inhalt", code)
                    )
                }
                if ((lowerCt.contains("mpegurl") || lowerCt.contains("m3u8")) &&
                    !trimmed.startsWith("#EXTM3U")
                ) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "invalid_hls_manifest_rejected",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Invalid("Ungültige oder noch nicht fertige HLS-Playlist", code)
                    )
                }

                val cleanFinalUrl = finalUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
                val hasMediaExt = cleanFinalUrl.endsWith(".m3u8") ||
                    cleanFinalUrl.endsWith(".mp4") ||
                    cleanFinalUrl.endsWith(".mkv") ||
                    cleanFinalUrl.endsWith(".webm") ||
                    cleanFinalUrl.endsWith(".ts")

                if (isClearlyMediaContentType(lowerCt) || hasMediaExt || lowerCt.isBlank() || bytes.isNotEmpty()) {
                    NetworkStreamLogger.logValidationOutcome(
                        method = "GET",
                        requestedUrl = url,
                        finalUrl = finalUrl,
                        statusCode = code,
                        contentType = contentType,
                        detail = "media_peek_ok",
                        durationMs = durationMs
                    )
                    return@use GetPeekOutcome.Done(
                        StreamValidationResult.Valid(
                            finalUrl = finalUrl,
                            statusCode = code,
                            contentType = contentType,
                            contentLength = contentLength,
                            isHls = isHls
                        )
                    )
                }

                NetworkStreamLogger.logValidationOutcome(
                    method = "GET",
                    requestedUrl = url,
                    finalUrl = finalUrl,
                    statusCode = code,
                    contentType = contentType,
                    detail = "unplayable_content_type",
                    durationMs = durationMs
                )
                GetPeekOutcome.Done(
                    StreamValidationResult.Invalid("Nicht abspielbarer Inhaltstyp ($contentType)", code)
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            NetworkStreamLogger.logValidationOutcome(
                method = "GET",
                requestedUrl = url,
                finalUrl = null,
                statusCode = 0,
                detail = if (useRange) "io_retry_without_range: ${e.localizedMessage.orEmpty()}" else e.localizedMessage.orEmpty(),
                durationMs = durationMs
            )
            if (useRange) {
                GetPeekOutcome.RetryWithoutRange
            } else {
                GetPeekOutcome.Done(
                    StreamValidationResult.Invalid(e.localizedMessage ?: "Stream-Endpunkt nicht erreichbar")
                )
            }
        } catch (e: Throwable) {
            val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            NetworkStreamLogger.logValidationOutcome(
                method = "GET",
                requestedUrl = url,
                finalUrl = null,
                statusCode = 0,
                detail = e.localizedMessage ?: "Stream-Endpunkt nicht erreichbar",
                durationMs = durationMs
            )
            GetPeekOutcome.Done(
                StreamValidationResult.Invalid(e.localizedMessage ?: "Stream-Endpunkt nicht erreichbar")
            )
        }
    }

    private fun isClearlyMediaContentType(lowerCt: String): Boolean {
        return lowerCt.contains("video/") ||
            lowerCt.contains("audio/") ||
            lowerCt.contains("mpegurl") ||
            lowerCt.contains("m3u8") ||
            lowerCt.contains("mp2t") ||
            lowerCt.contains("application/mp4") ||
            lowerCt.contains("matroska")
    }

    private fun isExplicitlyNonPlayableType(lowerCt: String): Boolean {
        if (lowerCt.isBlank()) return false
        return lowerCt.contains("text/html") ||
            lowerCt.contains("application/xhtml") ||
            lowerCt.contains("application/json") ||
            lowerCt.contains("text/xml") ||
            lowerCt.contains("application/xml") ||
            lowerCt.contains("image/")
    }

    private fun isHlsSignature(url: String, lowerCt: String, sampleText: String): Boolean {
        if (sampleText.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")) return true
        if (lowerCt.contains("mpegurl") || lowerCt.contains("m3u8")) return true
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return clean.endsWith(".m3u8") ||
            (clean.endsWith("master.txt") && clean.contains("/m3u8/")) ||
            (url.contains("vixcloud.", ignoreCase = true) && clean.contains("/playlist/"))
    }

    private fun normalizeHeaders(headers: Map<String, String>): Map<String, String> {
        val cleaned = LinkedHashMap<String, String>(headers.size + 2)
        var hasUa = false
        var hasAcceptLang = false
        for ((k, v) in headers) {
            val key = k.trim()
            val value = v.trim()
            if (key.isEmpty() || value.isEmpty()) continue
            when {
                key.equals("user-agent", ignoreCase = true) -> {
                    hasUa = true
                    cleaned["User-Agent"] = value
                }
                key.equals("accept-language", ignoreCase = true) -> {
                    hasAcceptLang = true
                    cleaned["Accept-Language"] = value
                }
                else -> cleaned[key] = value
            }
        }
        if (!hasUa) {
            cleaned["User-Agent"] = BROWSER_USER_AGENT
        }
        if (!hasAcceptLang) {
            cleaned["Accept-Language"] = DEFAULT_ACCEPT_LANGUAGE
        }
        return cleaned
    }

    private fun readStreamUpTo(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    companion object {
        const val HLS_MIME_TYPE = "application/x-mpegURL"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        private const val MAX_PEEK_BYTES = 4096
        private const val MAX_HTML_BYTES = 2 * 1024 * 1024
        private const val MAX_RECENT_CACHE_SIZE = 48
        private const val RECENT_VALIDATION_TTL_MS = 25_000L

        fun inferMimeType(url: String, contentType: String? = null): String? {
            val lower = url.lowercase(Locale.US)
            val clean = lower.substringBefore('?').substringBefore('#')
            val lowerCt = contentType.orEmpty().lowercase(Locale.US)
            return when {
                clean.endsWith(".m3u8") ||
                    lower.contains(".m3u8?") ||
                    lowerCt.contains("mpegurl") ||
                    lowerCt.contains("m3u8") ||
                    (clean.endsWith("master.txt") && clean.contains("/m3u8/")) ||
                    (lower.contains("vixcloud.") && clean.contains("/playlist/")) -> HLS_MIME_TYPE
                clean.endsWith(".mpd") || lowerCt.contains("dash+xml") -> "application/dash+xml"
                clean.endsWith(".ts") || lowerCt.contains("video/mp2t") || lowerCt.contains("mp2t") -> "video/mp2t"
                clean.endsWith(".mp4") || lowerCt.contains("video/mp4") -> "video/mp4"
                else -> null
            }
        }

        private const val DEFAULT_ACCEPT_LANGUAGE = "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7"

        private val sharedClient: OkHttpClient by lazy {
            com.example.data.network.SharedHttpClients.newBuilder()
                .cache(null)
                .cookieJar(InMemorySessionCookieJar.sharedInstance)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor(NetworkStreamLogger.createDiagnosticInterceptor())
                .build()
        }

        val defaultInstance: StreamValidator by lazy {
            StreamValidator(client = sharedClient)
        }
    }
}
