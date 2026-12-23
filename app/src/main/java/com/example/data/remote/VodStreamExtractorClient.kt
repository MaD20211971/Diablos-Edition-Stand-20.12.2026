package com.example.data.remote

import com.example.domain.model.StreamSource
import com.example.domain.model.SubtitleTrack
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject

class VodStreamExtractorClient(
    private val client: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val streamValidator: StreamValidator = StreamValidator(client = client, ioDispatcher = ioDispatcher),
    private val hosterBrowserSniffer: HosterBrowserSniffer? = null
) {

    @Volatile
    private var preferredVoeMirrorHost: String? = null

    private val voeLutCache = ConcurrentHashMap<String, List<String>>()

    suspend fun probeOrUnwrapStream(
        source: StreamSource,
        depth: Int = 0,
        visitedUrls: Set<String> = emptySet(),
        allowVoeMirrorFailover: Boolean = true
    ): ResolvedPlayTarget? = withContext(ioDispatcher) {
        val rawUrl = source.url.trim()
        if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext null
        }
        if (visitedUrls.contains(rawUrl)) {
            return@withContext null
        }

        val voeMediaCode = if (allowVoeMirrorFailover && depth <= 1) {
            VodHosterDiagnostics.extractVoeMediaCode(rawUrl, source.name)
        } else {
            null
        }
        val cachedVoeHost = preferredVoeMirrorHost
        val rawHost = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US).orEmpty()
        if (voeMediaCode != null &&
            cachedVoeHost != null &&
            !rawHost.equals(cachedVoeHost, ignoreCase = true)
        ) {
            val fastMirrorUrl = "https://$cachedVoeHost/e/$voeMediaCode"
            if (!visitedUrls.contains(fastMirrorUrl)) {
                val fastResolved = probeOrUnwrapStream(
                    source = source.copy(url = fastMirrorUrl),
                    depth = depth,
                    visitedUrls = visitedUrls + rawUrl,
                    allowVoeMirrorFailover = false
                )
                if (fastResolved != null) {
                    return@withContext fastResolved
                }
            }
        }

        val effectiveHeaders = buildEffectivePlaybackHeaders(source.headers)
        NetworkStreamLogger.logResolvedUrlBeforeValidation(
            stage = "Extractor.Depth$depth",
            finalResolvedUrl = rawUrl,
            headers = effectiveHeaders,
            allowHtmlBody = (depth < MAX_UNWRAP_DEPTH)
        )
        val validation = streamValidator.validateStreamHeaders(
            url = rawUrl,
            headers = effectiveHeaders,
            allowHtmlBody = (depth < MAX_UNWRAP_DEPTH),
            useRecentCache = true
        )

        val valid = validation as? StreamValidationResult.Valid
        if (valid == null) {
            if (voeMediaCode != null) {
                val mirrorResolved = tryVoeMirrorFailover(
                    originalSource = source,
                    mediaCode = voeMediaCode,
                    failedUrl = rawUrl,
                    depth = depth,
                    visitedUrls = visitedUrls
                )
                if (mirrorResolved != null) {
                    return@withContext mirrorResolved
                }
            }
            if (!allowVoeMirrorFailover) {
                return@withContext null
            }
            return@withContext tryWebViewSnifferFallback(
                targetUrl = rawUrl,
                depth = depth,
                headers = effectiveHeaders,
                quality = source.tag
            )
        }

        val htmlBody = valid.fullHtmlBody
        if (htmlBody != null) {
            if (depth >= MAX_UNWRAP_DEPTH) {
                if (!allowVoeMirrorFailover) {
                    return@withContext null
                }
                return@withContext tryWebViewSnifferFallback(
                    targetUrl = valid.finalUrl,
                    depth = depth,
                    headers = effectiveHeaders,
                    quality = source.tag
                )
            }
            val nextVisited = visitedUrls + rawUrl + valid.finalUrl

            val doodResolved = tryResolveDoodStreamPassMd5(
                pageUrl = valid.finalUrl,
                html = htmlBody,
                baseHeaders = effectiveHeaders
            )
            if (doodResolved != null) {
                NetworkStreamLogger.logUrlResolution(
                    stage = "Extractor.DoodPassMd5",
                    rawUrl = valid.finalUrl,
                    resolvedUrl = doodResolved.url
                )
                val verifiedDood = probeOrUnwrapStream(
                    source = doodResolved,
                    depth = depth + 1,
                    visitedUrls = nextVisited,
                    allowVoeMirrorFailover = allowVoeMirrorFailover
                )
                if (verifiedDood != null) return@withContext verifiedDood
            }

            val trimmedPayload = htmlBody.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (trimmedPayload.startsWith("{") || trimmedPayload.startsWith("[")) {
                val jsonCandidates = tryExtractUrlsFromJsonPayload(
                    pageUrl = valid.finalUrl,
                    jsonText = trimmedPayload,
                    sourceName = source.name,
                    sourceLanguages = source.languages,
                    sourceTag = source.tag,
                    baseHeaders = effectiveHeaders
                )
                for (candidate in jsonCandidates.take(8)) {
                    NetworkStreamLogger.logUrlResolution(
                        stage = "Extractor.JsonUnwrap$depth",
                        rawUrl = valid.finalUrl,
                        resolvedUrl = candidate.url
                    )
                    val verified = probeOrUnwrapStream(
                        source = candidate,
                        depth = depth + 1,
                        visitedUrls = nextVisited,
                        allowVoeMirrorFailover = allowVoeMirrorFailover
                    )
                    if (verified != null) return@withContext verified
                }
            }

            val unwrapped = unwrapHosterHtml(
                pageUrl = valid.finalUrl,
                html = htmlBody,
                sourceName = source.name,
                sourceLanguages = source.languages,
                sourceTag = source.tag,
                baseHeaders = effectiveHeaders
            )
            for (candidate in unwrapped.take(8)) {
                NetworkStreamLogger.logUrlResolution(
                    stage = "Extractor.Unwrap$depth",
                    rawUrl = valid.finalUrl,
                    resolvedUrl = candidate.url
                )
                val verified = probeOrUnwrapStream(
                    source = candidate,
                    depth = depth + 1,
                    visitedUrls = nextVisited,
                    allowVoeMirrorFailover = allowVoeMirrorFailover
                )
                if (verified != null) return@withContext verified
            }

            if (voeMediaCode != null) {
                val mirrorResolved = tryVoeMirrorFailover(
                    originalSource = source,
                    mediaCode = voeMediaCode,
                    failedUrl = valid.finalUrl,
                    depth = depth,
                    visitedUrls = nextVisited
                )
                if (mirrorResolved != null) {
                    return@withContext mirrorResolved
                }
            }

            if (!allowVoeMirrorFailover) {
                return@withContext null
            }

            return@withContext tryWebViewSnifferFallback(
                targetUrl = valid.finalUrl,
                depth = depth,
                headers = effectiveHeaders,
                quality = source.tag
            )
        }

        val finalHeaders = mergeJarCookiesIntoHeaders(valid.finalUrl, effectiveHeaders)
        ResolvedPlayTarget(
            url = valid.finalUrl,
            headers = finalHeaders,
            quality = source.tag,
            isHls = valid.isHls,
            subtitles = source.subtitles
        )
    }

    private suspend fun tryVoeMirrorFailover(
        originalSource: StreamSource,
        mediaCode: String,
        failedUrl: String,
        depth: Int,
        visitedUrls: Set<String>
    ): ResolvedPlayTarget? {
        val failedHost = failedUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US).orEmpty()
        val orderedMirrors = buildList {
            preferredVoeMirrorHost?.let { add(it) }
            addAll(VodHosterDiagnostics.ACTIVE_VOE_MIRROR_HOSTS)
        }.distinct()
            .filterNot { it.equals(failedHost, ignoreCase = true) }
            .take(6)

        val baseVisited = visitedUrls + originalSource.url + failedUrl
        for (mirrorHost in orderedMirrors) {
            val mirrorUrl = "https://$mirrorHost/e/$mediaCode"
            if (baseVisited.contains(mirrorUrl)) continue
            NetworkStreamLogger.logUrlResolution(
                stage = "Extractor.VoeMirrorFailover",
                rawUrl = failedUrl,
                resolvedUrl = mirrorUrl
            )
            val resolved = probeOrUnwrapStream(
                source = originalSource.copy(url = mirrorUrl),
                depth = depth,
                visitedUrls = baseVisited,
                allowVoeMirrorFailover = false
            )
            if (resolved != null) {
                preferredVoeMirrorHost = mirrorHost
                return resolved
            }
        }
        return null
    }

    private suspend fun tryWebViewSnifferFallback(
        targetUrl: String,
        depth: Int,
        headers: Map<String, String>,
        quality: String?
    ): ResolvedPlayTarget? {
        val sniffer = hosterBrowserSniffer ?: return null
        val eligible = depth == 0 ||
            VodHosterDiagnostics.isKnownHosterUrl(targetUrl) ||
            VodHosterDiagnostics.looksLikeHosterEmbedUrl(targetUrl)
        if (!eligible) return null

        NetworkStreamLogger.logUrlResolution(
            stage = "Extractor.WebViewSniff.Start",
            rawUrl = targetUrl,
            resolvedUrl = targetUrl
        )
        val sniffed = runCatching {
            sniffer.sniffStream(
                embedUrl = targetUrl,
                headers = headers
            )
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull() ?: return null

        if (sniffed.url.isBlank()) return null
        val merged = LinkedHashMap<String, String>(headers).apply {
            putAll(sniffed.headers)
        }
        val finalHeaders = mergeJarCookiesIntoHeaders(sniffed.url, merged)
        return sniffed.copy(
            headers = finalHeaders,
            quality = sniffed.quality ?: quality
        )
    }

    private fun tryResolveDoodStreamPassMd5(
        pageUrl: String,
        html: String,
        baseHeaders: Map<String, String>
    ): StreamSource? {
        val passPath = extractDoodPassMd5Path(html) ?: return null
        val token = DOOD_TOKEN_REGEX.find(html)?.groupValues
            ?.drop(1)
            ?.firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
        val passUrl = resolveRelativeUrl(pageUrl, passPath) ?: return null
        val parsedPage = pageUrl.toHttpUrlOrNull()
        val pageOrigin = if (parsedPage != null) "${parsedPage.scheme}://${parsedPage.host}" else pageUrl
        val xhrHeaders = LinkedHashMap(baseHeaders).apply {
            put("Referer", pageUrl)
            put("Origin", pageOrigin)
            put("X-Requested-With", "XMLHttpRequest")
            put("Accept", "*/*")
            putIfAbsent("User-Agent", BROWSER_USER_AGENT)
        }
        val prefix = fetchHtmlText(passUrl, xhrHeaders)?.trim().orEmpty()
        if (!prefix.startsWith("http://", true) && !prefix.startsWith("https://", true)) {
            return null
        }
        val suffix = buildString {
            val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
            repeat(10) { idx ->
                append(chars[(System.nanoTime().toInt().ushr(idx) and 0x3F) % chars.length])
            }
        }
        val finalUrl = when {
            prefix.contains("token=", ignoreCase = true) -> prefix
            token.isNotEmpty() -> "$prefix$suffix?token=$token&expiry=${System.currentTimeMillis()}"
            else -> "$prefix$suffix"
        }
        val playbackHeaders = mergeJarCookiesIntoHeaders(
            finalUrl,
            LinkedHashMap(baseHeaders).apply {
                put("Referer", pageUrl)
                put("Origin", pageOrigin)
                putIfAbsent("User-Agent", BROWSER_USER_AGENT)
            }
        )
        return StreamSource(
            url = finalUrl,
            name = "DoodStream",
            languages = listOf("de"),
            tag = "HD",
            headers = playbackHeaders
        )
    }

    private fun extractDoodPassMd5Path(html: String): String? {
        val concatMatch = DOOD_PASS_MD5_CONCAT_REGEX.find(html)
        if (concatMatch != null) {
            val combined = (concatMatch.groupValues[1] + concatMatch.groupValues[2]).trim()
            if (combined.contains("/pass_md5/")) return combined
        }
        val directMatch = DOOD_PASS_MD5_REGEX.find(html)
        val directPath = directMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (directPath.isNotEmpty()) return directPath
        return null
    }

    private fun fetchHtmlText(url: String, headers: Map<String, String>): String? {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                builder.header(k, v)
            }
        }
        return runCatching {
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    NetworkStreamLogger.logEndpointFailure(
                        stage = "VodExtractor.GET",
                        endpointUrl = url,
                        statusCode = resp.code,
                        reason = resp.message.ifBlank { "HTTP ${resp.code}" }
                    )
                    return@use null
                }
                readBoundedUtf8(resp.body, maxBytes = MAX_HTML_BYTES)
            }
        }.onFailure {
            if (it is CancellationException) throw it
            NetworkStreamLogger.logEndpointFailure(
                stage = "VodExtractor.GET",
                endpointUrl = url,
                reason = it.localizedMessage ?: it.javaClass.simpleName
            )
        }.getOrNull()
    }

    internal fun unwrapHosterHtml(
        pageUrl: String,
        html: String,
        sourceName: String,
        sourceLanguages: List<String>,
        sourceTag: String?,
        baseHeaders: Map<String, String>
    ): List<StreamSource> {
        val originUrl = pageUrl.toHttpUrlOrNull()
        val refererOrigin = if (originUrl != null) "${originUrl.scheme}://${originUrl.host}" else pageUrl
        val mergedHeaders = LinkedHashMap<String, String>(baseHeaders).apply {
            put("Referer", pageUrl)
            put("Origin", refererOrigin)
            putIfAbsent("User-Agent", BROWSER_USER_AGENT)
        }

        val extractedUrls = LinkedHashSet<String>()
        val extractedSubtitles = mutableListOf<SubtitleTrack>()

        if (isPureJsRedirectStub(html)) {
            JS_REDIRECT_REGEX.findAll(html).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (rawTarget.isNotEmpty() && !rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
            META_REFRESH_REGEX.findAll(html).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (rawTarget.isNotEmpty() && !rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
            extractJsVariableRedirectUrls(html).forEach { rawTarget ->
                if (!rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
            if (extractedUrls.isNotEmpty()) {
                return extractedUrls.map { redirectUrl ->
                    StreamSource(
                        url = redirectUrl,
                        name = sourceName,
                        languages = sourceLanguages,
                        tag = sourceTag,
                        headers = mergedHeaders,
                        subtitles = sourceSubtitlesOrEmpty(extractedSubtitles)
                    )
                }
            }
        }

        val unpackedHtml = unpackAllDeanEdwards(html)
        val combinedText = buildString(html.length + unpackedHtml.length + 128) {
            append(normalizeEscapedMediaText(html))
            if (unpackedHtml.isNotEmpty()) {
                append('\n')
                append(normalizeEscapedMediaText(unpackedHtml))
            }
        }

        extractGxPlayerUrls(pageUrl, html, combinedText).forEach {
            addResolvedHttpUrl(extractedUrls, pageUrl, it)
        }

        val voeDynamicResult = extractVoeUrlsWithDynamicLut(
            pageUrl = pageUrl,
            html = html,
            headers = mergedHeaders
        )
        voeDynamicResult.first.forEach { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        extractedSubtitles.addAll(voeDynamicResult.second)

        if (voeDynamicResult.first.isEmpty()) {
            extractVoeRot13Urls(combinedText).forEach { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }

        VOE_HLS_REGEX.findAll(combinedText).forEach { match ->
            match.groupValues.getOrNull(1)?.trim()?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        ATOB_REGEX.findAll(combinedText).forEach { match ->
            val b64 = match.groupValues.getOrNull(1)?.trim().orEmpty()
            decodeBase64Url(b64)?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        BASE64_HTTP_URL_REGEX.findAll(combinedText).forEach { match ->
            decodeBase64Url(match.value)?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        extractStreamtapeUrls(combinedText).forEach { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        VIDOZA_MP4_REGEX.findAll(combinedText).forEach { match ->
            match.groupValues.getOrNull(1)?.trim()?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        STREAMTAPE_REGEX.findAll(combinedText).forEach { match ->
            match.groupValues.getOrNull(1)?.trim()?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        PLAYER_SOURCE_FIELD_REGEX.findAll(combinedText).forEach { match ->
            match.groupValues.getOrNull(1)?.trim()?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }
        GENERIC_MEDIA_URL_REGEX.findAll(combinedText).forEach { match ->
            match.groupValues.getOrNull(1)?.trim()?.let { addResolvedHttpUrl(extractedUrls, pageUrl, it) }
        }

        if (extractedUrls.isEmpty()) {
            PRORCP_REGEX.findAll(combinedText).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (rawTarget.isNotEmpty() && !rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
        }

        if (extractedUrls.isEmpty()) {
            META_REFRESH_REGEX.findAll(combinedText).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (rawTarget.isNotEmpty() && !rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
        }

        if (extractedUrls.isEmpty()) {
            JS_REDIRECT_REGEX.findAll(combinedText).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (rawTarget.isNotEmpty() && !rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
        }

        if (extractedUrls.isEmpty()) {
            extractJsVariableRedirectUrls(combinedText).forEach { rawTarget ->
                if (!rawTarget.equals(pageUrl, ignoreCase = true)) {
                    addResolvedHttpUrl(extractedUrls, pageUrl, rawTarget)
                }
            }
        }

        if (extractedUrls.isEmpty()) {
            GENERIC_IFRAME_REGEX.findAll(combinedText).forEach { match ->
                val rawTarget = match.groupValues.getOrNull(1)?.trim().orEmpty()
                val resolved = resolveRelativeUrl(pageUrl, rawTarget)
                if (!resolved.isNullOrBlank() &&
                    !resolved.equals(pageUrl, ignoreCase = true) &&
                    !VodHosterDiagnostics.isNoiseUrl(resolved) &&
                    !VodHosterDiagnostics.isDecoyMediaUrl(resolved)
                ) {
                    extractedUrls.add(resolved)
                }
            }
        }

        val dedupedSubtitles = sourceSubtitlesOrEmpty(extractedSubtitles)
        return extractedUrls.map { mediaUrl ->
            StreamSource(
                url = mediaUrl,
                name = sourceName,
                languages = sourceLanguages,
                tag = sourceTag,
                headers = mergedHeaders,
                subtitles = dedupedSubtitles
            )
        }
    }

    private fun sourceSubtitlesOrEmpty(raw: List<SubtitleTrack>): List<SubtitleTrack> {
        if (raw.isEmpty()) return emptyList()
        return raw.filter { it.url.isNotBlank() }.distinctBy { it.url }
    }

    private fun isPureJsRedirectStub(html: String): Boolean {
        if (html.length > 8192) return false
        if (VOE_JSON_SCRIPT_REGEX.containsMatchIn(html)) return false
        if (GXPLAYER_VIDEO_JSON_REGEX.containsMatchIn(html)) return false
        if (html.contains(".m3u8", ignoreCase = true) || html.contains("/m3u8/", ignoreCase = true)) return false
        return html.contains("<title>Redirecting", ignoreCase = true) ||
            html.contains("const permanentToken", ignoreCase = true) ||
            JS_REDIRECT_REGEX.containsMatchIn(html) ||
            META_REFRESH_REGEX.containsMatchIn(html)
    }

    private fun extractGxPlayerUrls(
        pageUrl: String,
        rawHtml: String,
        combinedText: String
    ): List<String> {
        val out = LinkedHashSet<String>()
        GXPLAYER_VIDEO_JSON_REGEX.findAll(rawHtml).forEach { match ->
            val jsonCandidate = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val obj = runCatching { JSONObject(jsonCandidate) }.getOrNull() ?: return@forEach
            val uid = obj.optString("uid", "").trim()
            val md5 = obj.optString("md5", "").trim()
            val id = obj.optString("id", "").trim()
            val status = obj.optString("status", "1").trim().ifEmpty { "1" }
            if (uid.isNotEmpty() && md5.length >= 16) {
                val querySuffix = buildString {
                    append("?s=1")
                    if (id.isNotEmpty()) append("&id=").append(id)
                    append("&cache=").append(status)
                }
                resolveRelativeUrl(pageUrl, "/m3u8/$uid/$md5/master.txt$querySuffix")?.let(out::add)
                resolveRelativeUrl(pageUrl, "/alternative_stream/$uid/$md5/master.m3u8")?.let(out::add)
            }
        }
        GXPLAYER_DIRECT_M3U8_TXT_REGEX.findAll(combinedText).forEach { match ->
            val rawPath = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (!rawPath.contains("\${")) {
                resolveRelativeUrl(pageUrl, rawPath)?.let(out::add)
            }
        }
        return out.toList()
    }

    private fun tryExtractUrlsFromJsonPayload(
        pageUrl: String,
        jsonText: String,
        sourceName: String,
        sourceLanguages: List<String>,
        sourceTag: String?,
        baseHeaders: Map<String, String>
    ): List<StreamSource> {
        val originUrl = pageUrl.toHttpUrlOrNull()
        val refererOrigin = if (originUrl != null) "${originUrl.scheme}://${originUrl.host}" else pageUrl
        val mergedHeaders = LinkedHashMap<String, String>(baseHeaders).apply {
            put("Referer", pageUrl)
            put("Origin", refererOrigin)
            putIfAbsent("User-Agent", BROWSER_USER_AGENT)
        }
        val urls = LinkedHashSet<String>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = node.opt(key)
                        if (value is String && key.lowercase(Locale.US) in JSON_STREAM_KEYS) {
                            addResolvedHttpUrl(urls, pageUrl, normalizeEscapedMediaText(value))
                        } else if (value is JSONObject || value is JSONArray) {
                            walk(value)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walk(node.opt(i))
                    }
                }
                is String -> {
                    val norm = normalizeEscapedMediaText(node).trim()
                    if (norm.startsWith("http://", true) || norm.startsWith("https://", true)) {
                        addResolvedHttpUrl(urls, pageUrl, norm)
                    }
                }
            }
        }
        runCatching {
            val trimmed = jsonText.trim()
            if (trimmed.startsWith("{")) walk(JSONObject(trimmed))
            else if (trimmed.startsWith("[")) walk(JSONArray(trimmed))
        }
        return urls
            .filterNot { it.equals(pageUrl, ignoreCase = true) || VodHosterDiagnostics.isNoiseUrl(it) }
            .map { mediaUrl ->
                StreamSource(
                    url = mediaUrl,
                    name = sourceName,
                    languages = sourceLanguages,
                    tag = sourceTag,
                    headers = mergedHeaders
                )
            }
    }

    private fun extractJsVariableRedirectUrls(html: String): List<String> {
        val out = LinkedHashSet<String>()
        val vars = LinkedHashMap<String, String>()
        JS_VAR_URL_REGEX.findAll(html).forEach { match ->
            val name = match.groupValues[1].trim()
            val urlVal = match.groupValues[2].trim()
            if (name.isNotEmpty() && urlVal.isNotEmpty()) {
                vars[name] = urlVal
            }
        }
        if (vars.isEmpty()) return emptyList()
        JS_LOCATION_VAR_REGEX.findAll(html).forEach { match ->
            val varName = match.groupValues[1].trim()
            vars[varName]?.let(out::add)
        }
        return out.toList()
    }

    private fun normalizeEscapedMediaText(raw: String): String {
        return raw
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .replace("\\u0026", "&")
            .replace("\\u003A", ":")
            .replace("\\u003a", ":")
            .replace("\\u003F", "?")
            .replace("\\u003f", "?")
            .replace("\\u003D", "=")
            .replace("\\u003d", "=")
            .replace("\\/", "/")
            .replace("&amp;", "&")
    }

    private fun resolveRelativeUrl(baseUrl: String, rawTarget: String): String? {
        val cleaned = rawTarget.trim().trim('"', '\'', ' ')
        if (cleaned.isEmpty()) return null
        val resolved = when {
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) -> cleaned
            else -> baseUrl.toHttpUrlOrNull()?.resolve(cleaned)?.toString()
        } ?: return null
        return resolved.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private fun addResolvedHttpUrl(target: MutableSet<String>, baseUrl: String, rawUrl: String) {
        val parts = rawUrl.split(MULTI_URL_SPLIT_REGEX)
        for (part in parts) {
            val cleaned = part.trim()
                .trim('"', '\'', ' ')
                .replace(QUALITY_PREFIX_REGEX, "")
                .trim()
            if (cleaned.isEmpty()) continue
            val normalized = when {
                cleaned.startsWith("//") -> "https:$cleaned"
                cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) -> cleaned
                cleaned.startsWith("/") -> resolveRelativeUrl(baseUrl, cleaned).orEmpty()
                else -> ""
            }
            if ((normalized.startsWith("http://", ignoreCase = true) ||
                    normalized.startsWith("https://", ignoreCase = true)) &&
                !normalized.contains(' ') &&
                !VodHosterDiagnostics.isDecoyMediaUrl(normalized)
            ) {
                target.add(normalized)
            }
        }
    }

    private fun decodeBase64Url(encoded: String): String? {
        if (encoded.length < 12) return null
        return runCatching {
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            val decoded = String(bytes, Charsets.UTF_8).trim()
            if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true)) {
                decoded
            } else {
                null
            }
        }.getOrNull()
    }

    private fun extractStreamtapeUrls(html: String): List<String> {
        val out = mutableListOf<String>()
        STREAMTAPE_DYNAMIC_REGEX.findAll(html).forEach { match ->
            val prefix = match.groupValues[1].trim()
            val tailLiteral = match.groupValues[2]
            val subStart1 = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
            val subStart2 = match.groupValues.getOrNull(4)?.toIntOrNull() ?: 0
            val dropCount = subStart1 + subStart2
            if (prefix.isNotEmpty() && tailLiteral.length > dropCount) {
                val suffix = tailLiteral.substring(dropCount)
                val full = (if (prefix.startsWith("//")) "https:$prefix" else prefix) + suffix
                out.add(full)
            }
        }
        return out
    }

    private fun extractVoeUrlsWithDynamicLut(
        pageUrl: String,
        html: String,
        headers: Map<String, String>
    ): Pair<List<String>, List<SubtitleTrack>> {
        val cipherTokens = LinkedHashSet<String>()
        val loaderUrls = LinkedHashSet<String>()

        VOE_SCRIPT_PAIR_REGEX.findAll(html).forEach { match ->
            extractJsonCipherTokens(match.groupValues[1], cipherTokens)
            resolveRelativeUrl(pageUrl, match.groupValues[2])?.let(loaderUrls::add)
        }

        if (cipherTokens.isEmpty()) {
            VOE_JSON_SCRIPT_REGEX.findAll(html).forEach { match ->
                extractJsonCipherTokens(match.groupValues[1], cipherTokens)
            }
        }
        if (cipherTokens.isEmpty()) {
            return emptyList<String>() to emptyList()
        }

        if (loaderUrls.isEmpty()) {
            VOE_LOADER_SCRIPT_REGEX.findAll(html).forEach { match ->
                resolveRelativeUrl(pageUrl, match.groupValues[1])?.let(loaderUrls::add)
            }
        }

        val candidateLuts = mutableListOf<List<String>>()
        for (loaderUrl in loaderUrls.take(3)) {
            val luts = resolveVoeLutsFromScript(loaderUrl, headers)
            if (luts.isNotEmpty()) {
                candidateLuts.addAll(luts)
            }
        }
        if (candidateLuts.isEmpty()) {
            return emptyList<String>() to emptyList()
        }

        val urls = LinkedHashSet<String>()
        val subtitles = mutableListOf<SubtitleTrack>()
        for (ct in cipherTokens) {
            for (lut in candidateLuts) {
                val decoded = decodeVoeCiphertextWithLut(ct, lut) ?: continue
                collectVoeMediaFromText(decoded, urls, subtitles, pageUrl)
                if (urls.isNotEmpty()) break
            }
        }
        return urls.toList() to subtitles
    }

    private fun extractJsonCipherTokens(rawInner: String, sink: MutableSet<String>) {
        val trimmed = rawInner.trim()
        val parsedArray = runCatching { JSONArray(trimmed) }.getOrNull()
        if (parsedArray != null) {
            for (i in 0 until parsedArray.length()) {
                val tok = parsedArray.optString(i, "").trim()
                if (tok.length >= 16) sink.add(tok)
            }
        } else {
            val cleaned = trimmed.trim('"', '\'', '[', ']', ' ')
            if (cleaned.length >= 16) sink.add(cleaned)
        }
    }

    private fun resolveVoeLutsFromScript(
        loaderUrl: String,
        headers: Map<String, String>
    ): List<List<String>> {
        voeLutCache[loaderUrl]?.let { cached ->
            return listOf(cached)
        }
        val jsHeaders = LinkedHashMap(headers).apply {
            put("Accept", "*/*")
        }
        val scriptBody = fetchHtmlText(loaderUrl, jsHeaders) ?: return emptyList()
        val extractedArrays = mutableListOf<List<String>>()
        VOE_LUT_ARRAY_REGEX.findAll(scriptBody).forEach { match ->
            val symbols = VOE_LUT_SYMBOL_REGEX.findAll(match.value)
                .map { it.groupValues[1] }
                .filter { it.length == 2 }
                .toList()
            if (symbols.isNotEmpty()) {
                extractedArrays.add(symbols)
            }
        }
        val primary = extractedArrays.firstOrNull()
        if (primary != null) {
            if (voeLutCache.size >= 32) {
                voeLutCache.clear()
            }
            voeLutCache[loaderUrl] = primary
        }
        return extractedArrays
    }

    internal fun decodeVoeCiphertextWithLut(ct: String, lut: List<String>): String? {
        if (ct.length < 16) return null
        var txt = applyRot13(ct)
        for (sym in lut) {
            if (sym.isNotEmpty()) {
                txt = txt.replace(sym, "_")
            }
        }
        txt = txt.replace("_", "")
        val stage1Bytes = decodeFlexibleBase64Bytes(txt) ?: return null
        val shiftedChars = CharArray(stage1Bytes.size) { idx ->
            ((stage1Bytes[idx].toInt() and 0xFF) - 3).toChar()
        }
        val reversedStage2 = String(shiftedChars).reversed()
        val stage2Bytes = decodeFlexibleBase64Bytes(reversedStage2) ?: return null
        return String(stage2Bytes, Charsets.UTF_8).takeIf { it.isNotBlank() }
    }

    internal fun extractVoeRot13Urls(html: String): List<String> {
        val out = LinkedHashSet<String>()
        val rawTokens = LinkedHashSet<String>()

        VOE_JSON_SCRIPT_REGEX.findAll(html).forEach { match ->
            extractJsonCipherTokens(match.groupValues[1], rawTokens)
        }

        VOE_INLINE_CIPHER_REGEX.findAll(html).forEach { match ->
            val tok = match.groupValues[1].trim()
            if (tok.length >= 40) rawTokens.add(tok)
        }

        for (inner in rawTokens) {
            decodeVoeCiphertextWithLut(inner, DEFAULT_STATIC_VOE_LUT)?.let { decoded ->
                collectVoeMediaFromText(decoded, out)
            }
            val rot13 = applyRot13(inner)
            val stripped = rot13.replace(VOE_NOISE_REGEX, "")
            val underscored = rot13.replace(VOE_NOISE_REGEX, "_")
            val stage1Candidates = listOf(
                rot13,
                stripped,
                stripped.reversed(),
                underscored,
                underscored.reversed()
            ).distinct()

            for (cand in stage1Candidates) {
                val stage1Bytes = decodeFlexibleBase64Bytes(cand) ?: continue
                val decodedIso = String(stage1Bytes, Charsets.ISO_8859_1)
                collectVoeMediaFromText(decodedIso, out)
                collectVoeMediaFromText(decodedIso.reversed(), out)

                val shiftMinus3 = shiftCharacters(decodedIso, -3)
                val shiftCandidates = listOf(
                    shiftMinus3.reversed(),
                    shiftMinus3,
                    decodedIso,
                    decodedIso.reversed()
                ).distinct()

                for (stage2Raw in shiftCandidates) {
                    val stage2Decoded = decodeFlexibleBase64Utf8(stage2Raw)
                    if (!stage2Decoded.isNullOrBlank()) {
                        collectVoeMediaFromText(stage2Decoded, out)
                        collectVoeMediaFromText(stage2Decoded.reversed(), out)
                    }
                    collectVoeMediaFromText(stage2Raw, out)
                }
            }
        }
        return out.toList()
    }

    private fun applyRot13(input: String): String {
        return buildString(input.length) {
            for (ch in input) {
                append(
                    when (ch) {
                        in 'a'..'z' -> ('a' + (ch - 'a' + 13) % 26)
                        in 'A'..'Z' -> ('A' + (ch - 'A' + 13) % 26)
                        else -> ch
                    }
                )
            }
        }
    }

    private fun shiftCharacters(input: String, delta: Int): String {
        return buildString(input.length) {
            for (ch in input) {
                append((ch.code + delta).toChar())
            }
        }
    }

    private fun decodeFlexibleBase64Bytes(raw: String): ByteArray? {
        val cleaned = raw.replace(WHITESPACE_REGEX, "")
        if (cleaned.length < 12) return null
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        val flagsToTry = intArrayOf(
            android.util.Base64.DEFAULT,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
        )
        for (flags in flagsToTry) {
            val decoded = runCatching {
                android.util.Base64.decode(padded, flags)
            }.getOrNull()
            if (decoded != null && decoded.isNotEmpty()) return decoded
        }
        return null
    }

    private fun decodeFlexibleBase64Utf8(raw: String): String? {
        val bytes = decodeFlexibleBase64Bytes(raw) ?: return null
        return String(bytes, Charsets.UTF_8).takeIf { it.isNotEmpty() }
    }

    private fun collectVoeMediaFromText(
        text: String,
        out: MutableSet<String>,
        subtitlesSink: MutableList<SubtitleTrack>? = null,
        baseUrl: String? = null
    ) {
        val normalized = normalizeEscapedMediaText(text)
        val trimmed = normalized.trim()
        if (trimmed.startsWith("{")) {
            runCatching {
                val obj = JSONObject(trimmed)
                for (key in listOf("source", "hls", "hls2", "file", "mp4", "url")) {
                    val value = normalizeEscapedMediaText(obj.optString(key, "")).trim()
                    if ((value.startsWith("http://", true) || value.startsWith("https://", true)) &&
                        !VodHosterDiagnostics.isDecoyMediaUrl(value)
                    ) {
                        out.add(value)
                    }
                }
                val fallbackArray = obj.optJSONArray("fallback")
                if (fallbackArray != null) {
                    val rankedMp4 = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until fallbackArray.length()) {
                        val item = fallbackArray.optJSONObject(i) ?: continue
                        val fileUrl = normalizeEscapedMediaText(item.optString("file", "")).trim()
                        val qualityRank = item.optString("label", "").filter(Char::isDigit).toIntOrNull() ?: 0
                        if ((fileUrl.startsWith("http://", true) || fileUrl.startsWith("https://", true)) &&
                            !VodHosterDiagnostics.isDecoyMediaUrl(fileUrl)
                        ) {
                            rankedMp4.add(qualityRank to fileUrl)
                        }
                    }
                    rankedMp4.sortedByDescending { it.first }.forEach { (_, url) -> out.add(url) }
                }
                val directAccess = normalizeEscapedMediaText(obj.optString("direct_access_url", "")).trim()
                if ((directAccess.startsWith("http://", true) || directAccess.startsWith("https://", true)) &&
                    !VodHosterDiagnostics.isDecoyMediaUrl(directAccess)
                ) {
                    out.add(directAccess)
                }
                val captionsArray = obj.optJSONArray("captions")
                if (captionsArray != null && subtitlesSink != null) {
                    for (i in 0 until captionsArray.length()) {
                        val cap = captionsArray.optJSONObject(i) ?: continue
                        val rawFile = cap.optString("file", "").ifBlank { cap.optString("src", "") }.trim()
                        val resolvedSub = if (baseUrl != null) {
                            resolveRelativeUrl(baseUrl, rawFile)
                        } else {
                            rawFile.takeIf { it.startsWith("http", true) }
                        }
                        if (!resolvedSub.isNullOrBlank()) {
                            val label = cap.optString("label", "").ifBlank { "Untertitel" }
                            val lang = cap.optString("language", "").ifBlank { cap.optString("srclang", "") }
                            subtitlesSink.add(
                                SubtitleTrack(
                                    url = resolvedSub,
                                    label = label,
                                    language = lang
                                )
                            )
                        }
                    }
                }
            }
        }
        VOE_HLS_REGEX.findAll(normalized).forEach { m ->
            val cand = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (cand.isNotEmpty() && !VodHosterDiagnostics.isDecoyMediaUrl(cand)) {
                out.add(cand)
            }
        }
        GENERIC_MEDIA_URL_REGEX.findAll(normalized).forEach { m ->
            val cand = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (cand.isNotEmpty() && !VodHosterDiagnostics.isDecoyMediaUrl(cand)) {
                out.add(cand)
            }
        }
    }

    private fun unpackAllDeanEdwards(html: String): String {
        val sb = StringBuilder()
        var found = 0
        val regexes = listOf(PACKER_REGEX_SINGLE, PACKER_REGEX_DOUBLE)
        for (regex in regexes) {
            regex.findAll(html).forEach { match ->
                if (found >= 6) return@forEach
                val payload = match.groupValues[1]
                val radix = match.groupValues[2].toIntOrNull() ?: return@forEach
                val count = match.groupValues[3].toIntOrNull() ?: return@forEach
                val symtabRaw = match.groupValues[4]
                if (radix !in 2..62 || count <= 0 || count > 10_000) return@forEach
                val symtab = symtabRaw.split('|')
                val unpacked = unpackDeanEdwards(payload, radix, count, symtab)
                if (unpacked.isNotEmpty()) {
                    sb.append(unpacked).append('\n')
                    found++
                }
            }
        }
        return sb.toString()
    }

    private fun unpackDeanEdwards(
        payload: String,
        radix: Int,
        count: Int,
        symtab: List<String>
    ): String {
        val unescapedPayload = decodeJsHexAndUnicodeEscapes(
            payload
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        )
        return PACKER_TOKEN_REGEX.replace(unescapedPayload) { tokenMatch ->
            val word = tokenMatch.value
            val index = parsePackerBase(word, radix)
            if (index in 0 until count && index < symtab.size && symtab[index].isNotEmpty()) {
                decodeJsHexAndUnicodeEscapes(symtab[index])
            } else {
                word
            }
        }
    }

    private fun decodeJsHexAndUnicodeEscapes(input: String): String {
        if (!input.contains("\\x", ignoreCase = true) && !input.contains("\\u", ignoreCase = true)) {
            return input
        }
        val hexReplaced = JS_HEX_ESCAPE_REGEX.replace(input) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 0x20..0x7E) code.toChar().toString() else match.value
        }
        return JS_UNICODE_ESCAPE_REGEX.replace(hexReplaced) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 0x20..0xFFFF) code.toChar().toString() else match.value
        }
    }

    private fun parsePackerBase(token: String, radix: Int): Int {
        var value = 0
        for (ch in token) {
            val digit = when (ch) {
                in '0'..'9' -> ch - '0'
                in 'a'..'z' -> ch - 'a' + 10
                in 'A'..'Z' -> ch - 'A' + 36
                else -> return -1
            }
            if (digit >= radix) return -1
            value = value * radix + digit
        }
        return value
    }

    private fun buildEffectivePlaybackHeaders(sourceHeaders: Map<String, String>): Map<String, String> {
        val cleaned = LinkedHashMap<String, String>(sourceHeaders.size + 2)
        var hasUa = false
        var hasAcceptLang = false
        for ((key, value) in sourceHeaders) {
            val cleanKey = key.trim()
            val cleanVal = value.trim()
            if (cleanKey.isEmpty() || cleanVal.isEmpty()) continue
            when {
                cleanKey.equals("user-agent", ignoreCase = true) -> {
                    hasUa = true
                    cleaned["User-Agent"] = cleanVal
                }
                cleanKey.equals("accept-language", ignoreCase = true) -> {
                    hasAcceptLang = true
                    cleaned["Accept-Language"] = cleanVal
                }
                else -> cleaned[cleanKey] = cleanVal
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

    private fun mergeJarCookiesIntoHeaders(
        targetUrl: String,
        headers: Map<String, String>
    ): Map<String, String> {
        val jar = client.cookieJar as? InMemorySessionCookieJar ?: return headers
        val cookieHeader = jar.buildCookieHeader(targetUrl) ?: return headers
        val hasExistingCookie = headers.keys.any { it.equals("cookie", ignoreCase = true) }
        if (hasExistingCookie) return headers
        return LinkedHashMap(headers).apply {
            put("Cookie", cookieHeader)
        }
    }

    private fun readBoundedUtf8(body: ResponseBody?, maxBytes: Int): String {
        return String(readBoundedBytes(body, maxBytes), Charsets.UTF_8)
    }

    private fun readBoundedBytes(body: ResponseBody?, maxBytes: Int): ByteArray {
        if (body == null) return ByteArray(0)
        return body.byteStream().use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            out.toByteArray()
        }
    }

    companion object {
        private const val MAX_HTML_BYTES = 2 * 1024 * 1024
        private const val MAX_UNWRAP_DEPTH = 6
        private const val DEFAULT_ACCEPT_LANGUAGE = "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7"

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        private val JSON_STREAM_KEYS = setOf(
            "source", "direct_access_url", "hls", "hls2", "hls3", "mp4",
            "file", "url", "src", "link", "stream", "streamurl", "fallback"
        )

        private val DEFAULT_STATIC_VOE_LUT = listOf(
            "@$", "^^", "~@", "%?", "*~", "!!", "#&", "@^", "#%", "_?", "%%", "$$", "~#", "**", "%@", "#_"
        )

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val MULTI_URL_SPLIT_REGEX = Regex("""\s+or\s+|,""", RegexOption.IGNORE_CASE)
        private val QUALITY_PREFIX_REGEX = Regex("""^\[[^\]]+\]\s*""")
        private val VOE_NOISE_REGEX = Regex("""@\^|@\$|\^\^|~@|#%|%\?|\*~|!!|#&|_\?|%%|\$\$|~#|\*\*|%@|#_""")
        private val GXPLAYER_VIDEO_JSON_REGEX = Regex(
            """\b(?:var|let|const)\s+video\s*=\s*(\{[^\n;]{10,4000}\})"""
        )
        private val GXPLAYER_DIRECT_M3U8_TXT_REGEX = Regex(
            """['"`]((?:/|(?:https?:)?//)[^'"`\s\\]*/m3u8/[^'"`\s\\]+/master\.txt(?:\?[^'"`\s\\]*)?)['"`]""",
            RegexOption.IGNORE_CASE
        )
        private val DOOD_PASS_MD5_REGEX = Regex(
            """['"]((?:https?:)?(?://[^'"]+)?/pass_md5/[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val DOOD_PASS_MD5_CONCAT_REGEX = Regex(
            """['"](/pass_md5/[^'"]*)['"]\s*\+\s*['"]([A-Za-z0-9_/-]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val DOOD_TOKEN_REGEX = Regex(
            """(?:token=([A-Za-z0-9_-]{4,})|['"]token['"]\s*[:=]\s*['"]([A-Za-z0-9_-]{4,})['"])""",
            RegexOption.IGNORE_CASE
        )
        private val GENERIC_IFRAME_REGEX = Regex(
            """<iframe[^>]+(?:src|data-src)\s*=\s*['"]((?:https?:)?//[^'"]+|/[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val PRORCP_REGEX = Regex(
            """['"]((?:/|(?:https?:)?//)[^'"\s]*(?:prorcp|srcrcp)/[^'"\s]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val VOE_HLS_REGEX = Regex(
            """['"]?(?:hls|hls2|hls3|hls4|mp4|file|source|direct_access_url|fallback|wurl|video_url|streamUrl|fileUrl)['"]?\s*:\s*['"]((?:\[[^\]]+\]\s*)?(?:/|(?:https?:)?//)[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val PLAYER_SOURCE_FIELD_REGEX = Regex(
            """(?:file|hls|src|source|wurl|streamUrl)\s*[:=]\s*['"]((?:\[[^\]]+\]\s*)?(?:/|(?:https?:)?//)[^'"]+\.(?:m3u8|mp4|mkv|webm)(?:\?[^'"]*)?)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val VIDOZA_MP4_REGEX = Regex(
            """(?:src\s*[:=]|<source[^>]+src\s*=)\s*['"]((?:/|(?:https?:)?//)[^'"]+\.(?:mp4|m3u8)[^'"]*)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val STREAMTAPE_REGEX = Regex(
            """['"]((?:https?:)?//streamtape\.com/get_video\?[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val STREAMTAPE_DYNAMIC_REGEX = Regex(
            """['"]((?:https?:)?//streamtape\.com/get_video\?[^'"]+)['"]\s*\+\s*\(\s*['"]([A-Za-z0-9_=&?/-]+)['"]\s*\)\.substring\((\d+)\)(?:\.substring\((\d+)\))?""",
            RegexOption.IGNORE_CASE
        )
        private val GENERIC_MEDIA_URL_REGEX = Regex(
            """(https?://[^\s'"<>\\,\]]+(?:\.(?:m3u8|mp4|mkv|webm)|/playlist/[^\s'"<>\\,\]]+)(?:\?[^\s'"<>\\,\]]*)?)""",
            RegexOption.IGNORE_CASE
        )
        private val ATOB_REGEX = Regex(
            """atob\(\s*['"]([A-Za-z0-9+/=]{12,})['"]\s*\)""",
            RegexOption.IGNORE_CASE
        )
        private val BASE64_HTTP_URL_REGEX = Regex(
            """(?:aHR0cHM6Ly|aHR0cDovLw)[A-Za-z0-9+/=]{8,}"""
        )
        private val META_REFRESH_REGEX = Regex(
            """<meta[^>]+http-equiv\s*=\s*['"]?refresh['"]?[^>]*content\s*=\s*['"][^'"]*url\s*=\s*([^'"\s>]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val JS_REDIRECT_REGEX = Regex(
            """(?:(?:window|top|self|parent|document)\.)?location(?:\.href)?\s*(?:=|\.\s*(?:replace|assign)\()\s*['"]((?:https?:)?//[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val JS_VAR_URL_REGEX = Regex(
            """(?:var|let|const)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*['"]((?:https?:)?//[^'"]+)['"]"""
        )
        private val JS_LOCATION_VAR_REGEX = Regex(
            """(?:(?:window|top|self|document)\.)?location(?:\.href)?\s*(?:=|\.\s*(?:replace|assign)\()\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*\)?"""
        )
        private val VOE_SCRIPT_PAIR_REGEX = Regex(
            """<script[^>]+type\s*=\s*['"]application/json['"][^>]*>([\s\S]*?)</script>\s*<script[^>]+src\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val VOE_LOADER_SCRIPT_REGEX = Regex(
            """<script[^>]+src\s*=\s*['"]([^'"]*loader[^'"]*\.js[^'"]*)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val VOE_LUT_ARRAY_REGEX = Regex(
            """\[(?:['"][^'"A-Za-z0-9\s]{2}['"]\s*,\s*){1,14}['"][^'"A-Za-z0-9\s]{2}['"]\]"""
        )
        private val VOE_LUT_SYMBOL_REGEX = Regex(
            """['"]([^'"A-Za-z0-9\s]{2})['"]"""
        )
        private val VOE_JSON_SCRIPT_REGEX = Regex(
            """<script[^>]+type\s*=\s*['"]application/json['"][^>]*>([\s\S]*?)</script>""",
            RegexOption.IGNORE_CASE
        )
        private val VOE_INLINE_CIPHER_REGEX = Regex(
            """['"]([A-Za-z0-9+/=@#^~$%!*?_-]{48,})['"]"""
        )
        private val PACKER_REGEX_SINGLE = Regex(
            """eval\(\s*function\(\s*p\s*,\s*a\s*,\s*c\s*,\s*k\s*,\s*e\s*,\s*[dr]\s*\)\s*\{[\s\S]*?return\s+p\s*\}\(\s*'([\s\S]*?)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'([^']+)'\.split\(\s*'\|'\s*\)""",
            RegexOption.IGNORE_CASE
        )
        private val PACKER_REGEX_DOUBLE = Regex(
            """eval\(\s*function\(\s*p\s*,\s*a\s*,\s*c\s*,\s*k\s*,\s*e\s*,\s*[dr]\s*\)\s*\{[\s\S]*?return\s+p\s*\}\(\s*"([\s\S]*?)"\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*['"]([^'"]+)['"]\.split\(\s*['"]\|['"]\s*\)""",
            RegexOption.IGNORE_CASE
        )
        private val PACKER_TOKEN_REGEX = Regex("""\b[0-9A-Za-z]+\b""")
        private val JS_HEX_ESCAPE_REGEX = Regex("""\\x([0-9A-Fa-f]{2})""")
        private val JS_UNICODE_ESCAPE_REGEX = Regex("""\\u([0-9A-Fa-f]{4})""")
    }
}
