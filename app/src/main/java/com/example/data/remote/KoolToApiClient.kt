package com.example.data.remote

import android.util.Base64
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.StreamSource
import com.example.domain.model.SubtitleTrack
import com.example.domain.model.TvChannel
import com.example.domain.model.TvProgram
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class ResolvedPlayTarget(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: String? = null,
    val isHls: Boolean = false,
    val subtitles: List<SubtitleTrack> = emptyList()
)

class KoolToApiClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    customClient: OkHttpClient? = null,
    private val overrideHosts: List<String>? = null,
    private val overridePingUrls: List<String>? = null,
    private val hosterBrowserSniffer: HosterBrowserSniffer? = null
) {
    private val client: OkHttpClient = customClient ?: com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .dns(MhubNetworkGuard.safePublicDns)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
        .addInterceptor(NetworkStreamLogger.createDiagnosticInterceptor())
        .build()

    private val vodExtractorClient = VodStreamExtractorClient(
        client = client,
        ioDispatcher = ioDispatcher,
        streamValidator = if (customClient == null && ioDispatcher == Dispatchers.IO) {
            StreamValidator.defaultInstance
        } else {
            StreamValidator(client = client, ioDispatcher = ioDispatcher)
        },
        hosterBrowserSniffer = hosterBrowserSniffer
    )

    val streamValidator: StreamValidator
        get() = vodExtractorClient.streamValidator

    suspend fun probeOrUnwrapStream(source: StreamSource): ResolvedPlayTarget? =
        vodExtractorClient.probeOrUnwrapStream(source)

    private val sigMutex = Mutex()

    @Volatile
    private var cachedSignature: String? = null

    @Volatile
    private var signatureValidUntilMs: Long = 0L

    @Volatile
    private var preferredLiveHost: String? = null

    @Volatile
    private var customPrimaryLiveHost: String? = null

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val defaultHosts = listOf(
        DEFAULT_LIVE_TV_BASE_URL,
        "https://oha.to",
        "https://huhu.to",
        "https://vavoo.to",
        "https://www.kool.ws",
        "https://www.kool.ninja"
    )

    fun setCustomPrimaryLiveHost(rawUrl: String?, resetPreferredHost: Boolean = false) {
        val normalized = rawUrl?.let(::normalizeLiveTvBaseUrl)
        val changed = !customPrimaryLiveHost.equals(normalized, ignoreCase = true)
        customPrimaryLiveHost = normalized
        if (changed || resetPreferredHost) {
            preferredLiveHost = null
        }
    }

    fun getEffectivePrimaryLiveHost(): String {
        return customPrimaryLiveHost ?: (overrideHosts?.firstOrNull()?.trim()?.trimEnd('/') ?: DEFAULT_LIVE_TV_BASE_URL)
    }

    private val defaultPingUrls = listOf(
        "https://www.vavoo.tv/api/app/ping",
        "https://vavoo.tv/api/app/ping"
    )

    private val accentPalette = longArrayOf(
        0xFF00E5FF,
        0xFF2979FF,
        0xFF00E676,
        0xFFFF9100,
        0xFFE040FB,
        0xFFFF4081,
        0xFFFFB300,
        0xFF1DE9B6
    )

    suspend fun getAddonSignature(forceRefresh: Boolean = false): String = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        val existing = cachedSignature
        if (!forceRefresh && !existing.isNullOrBlank() && now < signatureValidUntilMs - 60_000L) {
            return@withContext existing
        }

        sigMutex.withLock {
            val recheck = cachedSignature
            val currentNow = System.currentTimeMillis()
            if (!forceRefresh && !recheck.isNullOrBlank() && currentNow < signatureValidUntilMs - 60_000L) {
                return@withLock recheck
            }

            val pingBody = JSONObject().apply {
                put("token", "")
                put("reason", "app-start")
                put("locale", "de")
                put("theme", "dark")
                put("metadata", JSONObject().apply {
                    put("device", JSONObject().apply {
                        put("type", "Handset")
                        put("brand", "google")
                        put("model", "Pixel 7")
                        put("name", "panther")
                        put("uniqueId", "kooltv55androidclient")
                    })
                    put("os", JSONObject().apply {
                        put("name", "android")
                        put("version", "13")
                        put("abis", JSONArray().put("arm64-v8a").put("armeabi-v7a"))
                        put("host", "android")
                    })
                    put("app", JSONObject().apply {
                        put("platform", "android")
                        put("version", "3.1.20")
                        put("buildId", "289515000")
                        put("engine", "hbc85")
                        put("signatures", JSONArray())
                        put("installer", "")
                    })
                    put("version", JSONObject().apply {
                        put("package", "tv.vavoo.app")
                        put("binary", "3.1.20")
                        put("js", "3.1.20")
                    })
                })
                put("appFocusTime", 0)
                put("playerActive", false)
                put("playDuration", 0)
                put("devMode", false)
                put("hasAddon", true)
                put("castConnected", false)
                put("package", "tv.vavoo.app")
                put("version", "3.1.20")
                put("process", "app")
                put("firstAppStart", currentNow)
                put("lastAppStart", currentNow)
                put("ipLocation", "")
                put("adblockEnabled", true)
                put("proxy", JSONObject().apply {
                    put("supported", JSONArray().put("ss").put("openvpn"))
                    put("engine", "ss")
                    put("ssVersion", 1)
                    put("enabled", false)
                    put("autoServer", true)
                    put("id", "de-fra")
                })
                put("iap", JSONObject().apply {
                    put("supported", false)
                })
            }.toString()

            val pingUrls = overridePingUrls ?: defaultPingUrls
            var lastPingError: Throwable? = null
            for (pingUrl in pingUrls) {
                try {
                    val request = Request.Builder()
                        .url(pingUrl)
                        .header("Content-Type", "application/json; charset=utf-8")
                        .header("User-Agent", "okhttp/4.11.0")
                        .post(pingBody.toRequestBody(jsonMediaType))
                        .build()

                    val sig = client.newCall(request).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful || raw.isBlank()) {
                            throw IOException("Signatur-Handshake fehlgeschlagen (HTTP ${response.code})")
                        }
                        val json = JSONObject(raw)
                        val receivedSig = json.optString("addonSig", "")
                        if (receivedSig.isBlank()) {
                            throw IOException("Keine gültige Signatur erhalten")
                        }
                        receivedSig
                    }
                    val validUntil = extractValidUntil(sig) ?: (currentNow + 12 * 60_000L)
                    cachedSignature = sig
                    signatureValidUntilMs = validUntil
                    return@withLock sig
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    lastPingError = e
                }
            }
            throw lastPingError ?: IOException("Signatur-Server nicht erreichbar")
        }
    }

    private fun extractValidUntil(addonSig: String): Long? {
        return runCatching {
            val decodedOuter = String(Base64.decode(addonSig, Base64.DEFAULT), Charsets.UTF_8)
            val dataStr = JSONObject(decodedOuter).optString("data", "")
            if (dataStr.isBlank()) return@runCatching null
            val validUntil = JSONObject(dataStr).optLong("validUntil", 0L)
            if (validUntil > 0L) validUntil else null
        }.getOrNull()
    }

    private fun orderedLiveHosts(): List<String> {
        val base = (overrideHosts ?: defaultHosts)
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .distinct()
        val custom = customPrimaryLiveHost?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
        return (listOfNotNull(custom, preferredLiveHost) + base).distinct()
    }

    private fun isFirstCatalogPage(payload: JSONObject): Boolean {
        return !payload.has("cursor") || payload.isNull("cursor")
    }

    private suspend fun postMediaHub(
        action: String,
        payload: JSONObject
    ): Any? = withContext(ioDispatcher) {
        val bodyBase = JSONObject(payload.toString()).apply {
            if (!has("language")) put("language", "de")
            if (!has("region")) put("region", "DE")
            if (!has("clientVersion")) put("clientVersion", "3.1.0")
        }

        val firstCatalogPage = action == "catalog" && isFirstCatalogPage(bodyBase)
        val hosts = orderedLiveHosts()

        var lastError: Throwable? = null
        var refreshedSignatureOnce = false
        var lastEmptyResult: Any? = null

        for (host in hosts) {
            val url = "$host/mediahubmx-$action.json"
            var attempt = 0
            while (attempt < 2) {
                attempt++
                try {
                    val forceRefresh = refreshedSignatureOnce && attempt == 2
                    val signature = getAddonSignature(forceRefresh = forceRefresh)
                    val result = executeWithTaskChain(url, bodyBase.toString(), signature)

                    val apiErr = extractApiError(result)
                    if (apiErr != null) {
                        lastError = IOException(apiErr)
                        break
                    }

                    val isEmptyCatalog = action == "catalog" && isEmptyCatalogResponse(result)
                    if (firstCatalogPage && isEmptyCatalog) {
                        lastEmptyResult = result
                        break
                    }

                    if (!isEmptyCatalog) {
                        preferredLiveHost = host
                    }
                    return@withContext result
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: HttpStatusException) {
                    lastError = e
                    if ((e.code == 401 || e.code == 403 || e.code == 500) && !refreshedSignatureOnce) {
                        refreshedSignatureOnce = true
                        cachedSignature = null
                        continue
                    }
                    break
                } catch (e: Exception) {
                    lastError = e
                    break
                }
            }
        }

        if (lastEmptyResult != null) {
            return@withContext lastEmptyResult
        }

        throw lastError ?: IOException("Server-Endpunkt nicht erreichbar")
    }

    private fun extractApiError(response: Any?): String? {
        val obj = response as? JSONObject ?: return null
        val err = obj.optString("error", "").trim()
        if (err.isEmpty() || err == "null") return null
        val hasItems = (obj.optJSONArray("items")?.length() ?: 0) > 0
        val hasSources = (obj.optJSONArray("sources")?.length() ?: 0) > 0
        val hasUrl = extractSourceUrl(obj).isNotEmpty()
        return if (!hasItems && !hasSources && !hasUrl) err else null
    }

    private fun isEmptyCatalogResponse(response: Any?): Boolean {
        val obj = response as? JSONObject ?: return true
        val arr = obj.optJSONArray("items")
            ?: obj.optJSONArray("results")
            ?: obj.optJSONArray("data")
        return arr == null || arr.length() == 0
    }

    private suspend fun executeWithTaskChain(
        endpointUrl: String,
        initialJsonBody: String,
        signature: String
    ): Any? {
        var currentBody = initialJsonBody
        for (step in 0 until 32) {
            val req = Request.Builder()
                .url(endpointUrl)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", "MediaHubMX/2")
                .header("Accept", "application/json")
                .header("mediahubmx-signature", signature)
                .post(currentBody.toRequestBody(jsonMediaType))
                .build()

            val responseText = client.newCall(req).execute().use { resp ->
                val raw = readBoundedString(resp.body, maxBytes = 8 * 1024 * 1024)
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(raw).optString("error", "") }.getOrDefault("")
                    val reason = msg.ifBlank { "HTTP ${resp.code}" }
                    NetworkStreamLogger.logEndpointFailure(
                        stage = "MediaHubTaskChain",
                        endpointUrl = endpointUrl,
                        statusCode = resp.code,
                        reason = reason
                    )
                    throw HttpStatusException(resp.code, reason)
                }
                raw.trim()
            }

            if (responseText.isEmpty() || responseText == "null") {
                return null
            }

            val parsed = JSONTokener(responseText).nextValue()
            if (parsed is JSONObject && parsed.optString("kind") == "taskRequest") {
                val taskId = parsed.optString("id", "")
                val taskData = parsed.optJSONObject("data") ?: JSONObject()
                val taskResult = executeTaskRequest(taskData)
                currentBody = JSONObject().apply {
                    put("kind", "taskResponse")
                    put("id", taskId)
                    put("data", taskResult)
                }.toString()
                continue
            }
            return parsed
        }
        throw IOException("Aufgabenkette überschritten")
    }

    private suspend fun executeTaskRequest(taskData: JSONObject): JSONObject {
        val rawTaskType = taskData.optString("type", "").trim()
        val normalizedTaskType = rawTaskType.lowercase(Locale.US)
        if (normalizedTaskType in BROWSER_POWER_TASK_TYPES) {
            return executeBrowserPowerTask(rawTaskType, taskData)
        }
        if (normalizedTaskType != "fetch" &&
            normalizedTaskType != "http" &&
            normalizedTaskType != "client-fetch"
        ) {
            return JSONObject().apply {
                put("type", rawTaskType)
                put("error", "Task type \"$rawTaskType\" not supported")
            }
        }

        return try {
            val targetUrl = taskData.optString("url", "").trim()
            val urlValidation = MhubNetworkGuard.validatePublicHttpUrl(targetUrl)
            if (urlValidation is UrlValidationResult.Denied) {
                return JSONObject().apply {
                    put("type", "fetch")
                    put("error", "permission_denied: ${urlValidation.code}")
                }
            }

            val params = taskData.optJSONObject("params") ?: taskData.optJSONObject("options") ?: taskData
            val method = params.optString("method", "GET").uppercase(Locale.US).ifBlank { "GET" }
            if (!MhubNetworkGuard.isAllowedFetchMethod(method)) {
                return JSONObject().apply {
                    put("type", "fetch")
                    put("error", "permission_denied: method_not_allowed")
                }
            }
            val bodyStr = params.optString("body", "").takeIf { params.has("body") && !params.isNull("body") }
            val redirectPolicy = params.optString("redirect", "follow").lowercase(Locale.US)

            val reqBuilder = Request.Builder().url(targetUrl)
            val rawHeaders = LinkedHashMap<String, String>()
            val headersObj = params.optJSONObject("headers") ?: taskData.optJSONObject("headers")
            if (headersObj != null) {
                val keys = headersObj.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next()
                    val value = headersObj.optString(rawKey, "")
                    if (rawKey.isNotBlank() && value.isNotBlank()) {
                        rawHeaders[rawKey] = value
                    }
                }
            }
            val safeHeaders = MhubNetworkGuard.sanitizeFetchHeaders(rawHeaders)
            var hasUserAgent = false
            var explicitContentType: String? = null
            safeHeaders.forEach { (key, value) ->
                val lowerKey = key.lowercase(Locale.US)
                if (lowerKey == "user-agent") hasUserAgent = true
                if (lowerKey == "content-type") explicitContentType = value
                reqBuilder.header(key, value)
            }
            if (!hasUserAgent) {
                reqBuilder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )
            }

            if (method != "GET" && method != "HEAD") {
                val contentType = explicitContentType?.ifBlank { null } ?: "application/x-www-form-urlencoded"
                val mediaType = contentType.toMediaTypeOrNull() ?: "application/x-www-form-urlencoded".toMediaType()
                reqBuilder.method(method, (bodyStr ?: "").toRequestBody(mediaType))
            } else {
                reqBuilder.method(method, null)
            }

            val callClient = if (redirectPolicy == "manual") {
                client.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
            } else {
                client
            }

            callClient.newCall(reqBuilder.build()).execute().use { resp ->
                val rawBytes = readBoundedBytes(resp.body, maxBytes = 6 * 1024 * 1024)
                val respHeaders = JSONObject()
                for (i in 0 until resp.headers.size) {
                    val hName = resp.headers.name(i).lowercase(Locale.US)
                    if (hName == "set-cookie" || hName == "set-cookie2") continue
                    val hVal = resp.headers.value(i)
                    val existing = respHeaders.optString(hName, "")
                    if (existing.isEmpty()) {
                        respHeaders.put(hName, hVal)
                    } else if (!existing.contains(hVal)) {
                        respHeaders.put(hName, "$existing, $hVal")
                    }
                }
                val contentType = respHeaders.optString("content-type", "").lowercase(Locale.US)
                val isText = contentType.isEmpty() ||
                    contentType.contains("text") ||
                    contentType.contains("json") ||
                    contentType.contains("xml") ||
                    contentType.contains("javascript") ||
                    contentType.contains("html") ||
                    contentType.contains("svg") ||
                    contentType.contains("mpegurl") ||
                    contentType.contains("m3u") ||
                    contentType.contains("urlencoded") ||
                    contentType.contains("csv")

                JSONObject().apply {
                    put("type", "fetch")
                    put("status", resp.code)
                    put("url", resp.request.url.toString())
                    put("headers", respHeaders)
                    if (isText) {
                        put("text", String(rawBytes, Charsets.UTF_8))
                    } else {
                        put("data", Base64.encodeToString(rawBytes, Base64.NO_WRAP))
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Throwable) {
            JSONObject().apply {
                put("type", rawTaskType.ifBlank { "fetch" })
                put("error", ex.message ?: "fetch_failed")
            }
        }
    }

    private suspend fun executeBrowserPowerTask(
        rawTaskType: String,
        taskData: JSONObject
    ): JSONObject {
        val sniffer = hosterBrowserSniffer ?: return JSONObject().apply {
            put("type", rawTaskType)
            put("error", "browser_engine_unavailable")
        }
        val params = taskData.optJSONObject("params") ?: taskData.optJSONObject("options") ?: taskData
        val targetUrl = taskData.optString("url", params.optString("url", "")).trim()
        if (!targetUrl.startsWith("http://", ignoreCase = true) &&
            !targetUrl.startsWith("https://", ignoreCase = true)
        ) {
            return JSONObject().apply {
                put("type", rawTaskType)
                put("error", "invalid_url")
            }
        }

        val headersMap = LinkedHashMap<String, String>()
        val hdrObj = params.optJSONObject("headers") ?: taskData.optJSONObject("headers")
        var uaOverride: String? = null
        if (hdrObj != null) {
            val keys = hdrObj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val key = rawKey.replace("\r", "").replace("\n", "").trim()
                val valClean = hdrObj.optString(rawKey, "").replace("\r", "").replace("\n", "").trim()
                if (key.isEmpty() || valClean.isEmpty()) continue
                if (key.equals("user-agent", ignoreCase = true)) {
                    uaOverride = valClean
                }
                headersMap[key] = valClean
            }
        }
        val lowerType = rawTaskType.lowercase(Locale.US)
        val forceInteractive = params.optBoolean("interactive", false) ||
            taskData.optBoolean("interactive", false) ||
            lowerType == "captcha" ||
            lowerType == "recaptcha" ||
            lowerType == "turnstile" ||
            lowerType == "challenge"
        val timeoutMs = params.optLong("timeoutMs", params.optLong("timeout", 15_000L))
            .coerceIn(5_000L, 120_000L)
        val outcome = sniffer.executeBrowserTask(
            BrowserTaskRequest(
                url = targetUrl,
                taskType = rawTaskType,
                headers = headersMap,
                userAgent = uaOverride,
                interactive = forceInteractive,
                timeoutMs = timeoutMs,
                title = taskData.optString("title", params.optString("title", "")).trim(),
                subtitle = taskData.optString("subtitle", params.optString("subtitle", "")).trim()
            )
        )

        return JSONObject().apply {
            put("type", rawTaskType)
            put("solved", outcome.completed)
            put("url", outcome.finalUrl.ifBlank { targetUrl })
            put("finalUrl", outcome.finalUrl.ifBlank { targetUrl })
            val captured = outcome.capturedTarget
            if (captured != null) {
                put("streamUrl", captured.url)
                put("mediaUrl", captured.url)
                val outHeaders = JSONObject()
                captured.headers.forEach { (k, v) -> outHeaders.put(k, v) }
                put("headers", outHeaders)
            }
            if (!outcome.cookies.isNullOrBlank()) {
                put("cookies", outcome.cookies)
            }
            if (!outcome.completed && !outcome.error.isNullOrBlank()) {
                put("error", outcome.error)
            }
        }
    }

    private fun readBoundedString(body: ResponseBody?, maxBytes: Int): String {
        val bytes = readBoundedBytes(body, maxBytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readBoundedBytes(body: ResponseBody?, maxBytes: Int): ByteArray {
        if (body == null) return ByteArray(0)
        return body.byteStream().use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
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

    suspend fun fetchLiveTvCatalog(
        group: String?,
        searchQuery: String = "",
        cursor: String? = null
    ): KoolPagedResult<TvChannel> {
        val filterObj = JSONObject()
        if (!group.isNullOrBlank()) {
            filterObj.put("group", group)
        }

        val payload = JSONObject().apply {
            put("catalogId", "iptv")
            put("id", "")
            put("adult", false)
            put("search", searchQuery.trim())
            put("sort", if (searchQuery.isBlank()) "trending-region" else "name")
            put("cursor", parseCursorValue(cursor))
            put("filter", filterObj)
        }

        val root = postMediaHub("catalog", payload) as? JSONObject
            ?: return KoolPagedResult(emptyList(), null)

        val groups = mutableListOf<String>()
        val filterFeatures = root.optJSONObject("features")?.optJSONArray("filter")
        if (filterFeatures != null) {
            for (i in 0 until filterFeatures.length()) {
                val f = filterFeatures.optJSONObject(i) ?: continue
                if (f.optString("id") == "group") {
                    val values = f.optJSONArray("values") ?: continue
                    for (j in 0 until values.length()) {
                        val gVal = values.optString(j, "").trim()
                        if (gVal.isNotEmpty()) groups.add(gVal)
                    }
                }
            }
        }

        val itemsArray = root.optJSONArray("items") ?: JSONArray()
        val cursorOffset = cursor?.toIntOrNull() ?: 0
        val channels = ArrayList<TvChannel>(itemsArray.length())
        val seenChannelIds = HashSet<String>(itemsArray.length())

        for (i in 0 until itemsArray.length()) {
            val item = itemsArray.optJSONObject(i) ?: continue
            val idsObj = item.optJSONObject("ids")
            val channelId = idsObj?.optString("id")?.ifBlank { null }
                ?: item.optString("url", "ch_${cursorOffset + i}")
            val name = item.optString("name", "").trim()
            val playUrl = item.optString("url", "").trim()
            if (name.isEmpty() || playUrl.isEmpty() || !seenChannelIds.add(channelId)) continue

            val chGroup = item.optString("group", group ?: "LiveTV").trim()
            val logoUrl = item.optString("logo", "").trim()
            val epgArray = item.optJSONArray("epg")
            val programs = mutableListOf<TvProgram>()
            val seenProgramIds = HashSet<String>()
            if (epgArray != null) {
                for (j in 0 until epgArray.length()) {
                    val ep = epgArray.optJSONObject(j) ?: continue
                    val startSec = ep.optLong("start", 0L)
                    val stopSec = ep.optLong("stop", ep.optLong("end", 0L))
                    val epTitle = ep.optString("name", ep.optString("title", "")).trim()
                    if (startSec > 0L && epTitle.isNotEmpty()) {
                        val progId = "${channelId}_$startSec"
                        if (!seenProgramIds.add(progId)) continue
                        val resolvedStop = if (stopSec > startSec) stopSec else startSec + 3600L
                        val epDescription = extractFirstNonBlankString(
                            ep,
                            "longDescription", "long_desc", "description", "synopsis",
                            "plot", "summary", "overview", "shortDescription", "short_desc", "desc"
                        )
                        val epCategory = extractJsonListOrString(ep, "category", "genre", "genres")
                            .ifBlank { chGroup }
                        val epSubtitle = extractFirstNonBlankString(
                            ep,
                            "subtitle", "subTitle", "sub_title", "episodeTitle",
                            "episode_title", "episodeName", "episode_name", "sub"
                        ).takeIf { !it.equals(epTitle, ignoreCase = true) }.orEmpty()
                        val epEpisodeInfo = extractEpisodeInfo(ep)
                        val epYear = extractFirstNonBlankString(
                            ep,
                            "year", "releaseYear", "release_year", "airDate", "air_date",
                            "originalAirDate", "date"
                        )
                        val epCountry = extractJsonListOrString(ep, "country", "countries")
                        val epRating = extractFirstNonBlankString(
                            ep,
                            "rating", "ageRating", "age_rating", "parentalRating",
                            "parental_rating", "fsk", "starRating", "star_rating"
                        )
                        val creditsObj = ep.optJSONObject("credits")
                        val epDirectors = extractJsonListOrString(ep, "director", "directors")
                            .ifBlank {
                                if (creditsObj != null) extractJsonListOrString(creditsObj, "director", "directors") else ""
                            }
                        val epCast = extractJsonListOrString(
                            ep, "actors", "actor", "cast", "starCast", "star_cast", "performers", "presenter", "host"
                        ).ifBlank {
                            if (creditsObj != null) {
                                extractJsonListOrString(creditsObj, "actor", "actors", "cast", "presenter", "host")
                            } else ""
                        }
                        val epImageUrl = extractEpgImageUrl(ep)
                        val epExtraDetails = extractExtraEpgDetails(
                            ep = ep,
                            title = epTitle,
                            description = epDescription,
                            subtitle = epSubtitle
                        )
                        programs.add(
                            TvProgram(
                                id = progId,
                                channelId = channelId,
                                title = epTitle,
                                description = epDescription,
                                category = epCategory,
                                startEpochSec = startSec,
                                stopEpochSec = resolvedStop,
                                subtitle = epSubtitle,
                                episodeInfo = epEpisodeInfo,
                                year = epYear,
                                country = epCountry,
                                rating = epRating,
                                directors = epDirectors,
                                cast = epCast,
                                imageUrl = epImageUrl,
                                extraDetails = epExtraDetails
                            )
                        )
                    }
                }
            }

            channels.add(
                TvChannel(
                    id = channelId,
                    number = cursorOffset + i + 1,
                    name = name,
                    shortCode = deriveShortCode(name),
                    group = chGroup,
                    logoUrl = logoUrl,
                    playUrl = playUrl,
                    accentColorHex = accentPalette[(kotlin.math.abs(name.hashCode())) % accentPalette.size],
                    programs = programs.sortedBy { it.startEpochSec }
                )
            )
        }

        val nextCursor = extractNextCursor(root)
        return KoolPagedResult(
            items = channels,
            nextCursor = nextCursor,
            availableGroups = groups.distinct()
        )
    }

    suspend fun resolvePlayUrl(rawUrl: String): ResolvedPlayTarget {
        val payload = JSONObject().apply {
            put("url", rawUrl)
        }
        val response = postMediaHub("resolve", payload)
            ?: throw IOException("Stream konnte nicht aufgelöst werden")

        val obj = when (response) {
            is JSONArray -> {
                if (response.length() == 0) {
                    throw IOException("Kein abspielbarer Stream-Link in der Antwort")
                }
                response.optJSONObject(0)
            }
            is JSONObject -> response
            is String -> return ResolvedPlayTarget(url = response)
            else -> null
        } ?: throw IOException("Unerwartete Resolve-Antwort")

        val resolvedUrl = extractSourceUrl(obj)
        if (resolvedUrl.isEmpty()) {
            throw IOException("Aufgelöste Stream-URL ist leer")
        }

        val headersMap = mutableMapOf<String, String>()
        val headersObj = obj.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headersObj.optString(key, "").trim()
                if (value.isNotEmpty()) {
                    headersMap[normalizeHeaderName(key)] = value
                }
            }
        }

        NetworkStreamLogger.logUrlResolution(
            stage = "KoolToApiClient.resolvePlayUrl",
            rawUrl = rawUrl,
            resolvedUrl = resolvedUrl
        )

        return ResolvedPlayTarget(
            url = resolvedUrl,
            headers = headersMap,
            quality = obj.optString("quality", obj.optString("label", "")).trim().ifEmpty { null }
        )
    }

    companion object {
        const val DEFAULT_LIVE_TV_BASE_URL: String = "https://www.kool.to"

        private val BROWSER_POWER_TASK_TYPES = setOf(
            "webview", "browser", "open", "openstream",
            "captcha", "recaptcha", "turnstile", "challenge"
        )

        private val EXPLICIT_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
        private val MEDIAHUB_ENDPOINT_SUFFIX_REGEX = Regex("/mediahubmx-[^/]+\\.json$", RegexOption.IGNORE_CASE)
        private val SHORT_CODE_EXT_REGEX = Regex("\\s*\\.[a-zA-Z0-9]+$")
        private val SHORT_CODE_NON_ALNUM_REGEX = Regex("[^A-Za-z0-9 ]")
        private val WHITESPACE_SPLIT_REGEX = Regex("\\s+")

        fun normalizeLiveTvBaseUrl(rawInput: String): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return null

            val withScheme = when {
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                EXPLICIT_SCHEME_REGEX.matches(trimmed) -> return null
                else -> "https://$trimmed"
            }

            val parsed = withScheme.toHttpUrlOrNull() ?: return null
            val scheme = parsed.scheme.lowercase(Locale.US)
            if (scheme != "http" && scheme != "https") return null
            val host = parsed.host.trim()
            if (host.isEmpty()) return null
            val isValidHost = host.contains('.') || host.equals("localhost", ignoreCase = true) || host.contains(':')
            if (!isValidHost) return null

            val rawPath = parsed.encodedPath
                .replace(MEDIAHUB_ENDPOINT_SUFFIX_REGEX, "")
                .trimEnd('/')
            val isDefaultPort = (scheme == "http" && parsed.port == 80) ||
                (scheme == "https" && parsed.port == 443)
            val portPart = if (isDefaultPort) "" else ":${parsed.port}"
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$hostPart$portPart$rawPath"
        }

        internal fun extractSourceUrl(obj: JSONObject): String {
            return listOf("url", "file", "src", "stream", "link")
                .asSequence()
                .map { obj.optString(it, "").trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
        }
    }

    private fun parseCursorValue(cursor: String?): Any {
        if (cursor.isNullOrBlank()) return JSONObject.NULL
        return cursor.toIntOrNull() ?: cursor
    }

    private fun extractNextCursor(root: JSONObject): String? {
        if (!root.has("nextCursor") || root.isNull("nextCursor")) return null
        val rawObj = root.opt("nextCursor") ?: return null
        if (rawObj is Boolean) return null
        val raw = rawObj.toString().trim()
        return raw.takeIf { it.isNotEmpty() && it != "null" && !it.equals("false", ignoreCase = true) }
    }

    private fun deriveShortCode(name: String): String {
        val cleaned = name.replace(SHORT_CODE_EXT_REGEX, "")
            .replace(SHORT_CODE_NON_ALNUM_REGEX, "")
            .trim()
        val words = cleaned.split(WHITESPACE_SPLIT_REGEX).filter { it.isNotEmpty() }
        return when {
            words.size >= 2 -> "${words[0].take(2)}${words[1].take(2)}".uppercase(Locale.GERMAN)
            words.size == 1 -> words[0].take(4).uppercase(Locale.GERMAN)
            else -> "TV"
        }
    }

    private fun normalizeHeaderName(key: String): String {
        return when (key.lowercase(Locale.US)) {
            "user-agent" -> "User-Agent"
            "referer" -> "Referer"
            "origin" -> "Origin"
            else -> key
        }
    }

    private fun extractFirstNonBlankString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key) ?: continue
            if (value is JSONObject || value is JSONArray || value is Boolean) continue
            val text = value.toString().trim()
            if (text.isNotEmpty() && !text.equals("null", ignoreCase = true)) {
                return text
            }
        }
        return ""
    }

    private fun extractJsonListOrString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key) ?: continue
            when (raw) {
                is JSONArray -> {
                    val items = mutableListOf<String>()
                    for (i in 0 until raw.length()) {
                        val entry = raw.opt(i) ?: continue
                        val text = when (entry) {
                            is JSONObject -> extractFirstNonBlankString(entry, "name", "title", "value", "label")
                            is Boolean -> ""
                            else -> entry.toString().trim()
                        }
                        if (text.isNotEmpty() && !text.equals("null", ignoreCase = true) && text !in items) {
                            items.add(text)
                        }
                    }
                    if (items.isNotEmpty()) return items.joinToString(", ")
                }
                is JSONObject -> {
                    val text = extractFirstNonBlankString(raw, "name", "title", "value", "label")
                    if (text.isNotEmpty()) return text
                }
                is Boolean -> Unit
                else -> {
                    val text = raw.toString().trim()
                    if (text.isNotEmpty() && !text.equals("null", ignoreCase = true)) {
                        return text
                    }
                }
            }
        }
        return ""
    }

    private fun extractEpisodeInfo(ep: JSONObject): String {
        val seasonRaw = extractFirstNonBlankString(ep, "season", "seasonNumber", "season_number", "season_num", "staffel")
        val episodeRaw = extractFirstNonBlankString(ep, "episode", "episodeNumber", "episode_number", "episode_num", "folge")
        val seasonNum = seasonRaw.toIntOrNull()?.takeIf { it > 0 }
        val episodeNum = episodeRaw.toIntOrNull()?.takeIf { it > 0 }
        if (seasonNum != null && episodeNum != null) {
            return String.format(Locale.GERMAN, "S%02dE%02d", seasonNum, episodeNum)
        }
        if (seasonNum != null) return "Staffel $seasonNum"
        if (episodeNum != null) return "Folge $episodeNum"
        val label = extractFirstNonBlankString(ep, "episodeInfo", "episode_info", "episodeLabel", "episode_label", "part")
        if (label.isNotEmpty()) return label
        return listOf(seasonRaw, episodeRaw).filter { it.isNotEmpty() && it != "0" }.joinToString(" / ")
    }

    private fun extractEpgImageUrl(ep: JSONObject): String {
        val imageKeys = arrayOf("image", "poster", "cover", "thumbnail", "thumb", "backdrop", "logo", "icon", "pic", "img")
        for (key in imageKeys) {
            if (!ep.has(key) || ep.isNull(key)) continue
            val raw = ep.opt(key) ?: continue
            val candidate = when (raw) {
                is JSONObject -> extractFirstNonBlankString(raw, "src", "url", "href", "path")
                is Boolean, is JSONArray -> ""
                else -> raw.toString().trim()
            }
            if (candidate.startsWith("http://", ignoreCase = true) || candidate.startsWith("https://", ignoreCase = true)) {
                return candidate
            }
        }
        return ""
    }

    private fun extractExtraEpgDetails(
        ep: JSONObject,
        title: String,
        description: String,
        subtitle: String
    ): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        val keys = ep.keys()
        while (keys.hasNext() && result.size < 8) {
            val key = keys.next()
            val normalizedKey = key.lowercase(Locale.US)
            if (normalizedKey in IGNORED_EPG_KEYS) continue
            if (ep.isNull(key)) continue
            val raw = ep.opt(key) ?: continue
            if (raw is Boolean) continue
            val text = when (raw) {
                is JSONArray -> extractJsonListOrString(ep, key)
                is JSONObject -> continue
                else -> raw.toString().trim()
            }
            if (text.isEmpty() || text.length > 300 || text == "0") continue
            if (text.equals("null", ignoreCase = true) || text.equals("false", ignoreCase = true)) continue
            if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) continue
            if (text.equals(title, ignoreCase = true) ||
                text.equals(description, ignoreCase = true) ||
                (subtitle.isNotEmpty() && text.equals(subtitle, ignoreCase = true))
            ) continue
            result.add(formatEpgDetailLabel(key) to text)
        }
        return result
    }

    private fun formatEpgDetailLabel(rawKey: String): String {
        return when (rawKey.lowercase(Locale.US)) {
            "language", "lang", "sprache" -> "Sprache"
            "audio" -> "Ton"
            "video", "quality", "resolution" -> "Qualität"
            "originaltitle", "original_title", "orig_title" -> "Originaltitel"
            "writer", "writers", "author" -> "Autor"
            "producer", "producers" -> "Produzent"
            "composer", "music" -> "Musik"
            "network", "channelname", "channel_name" -> "Sender"
            "duration", "runtime", "length" -> "Laufzeit"
            "tags", "keywords" -> "Stichwörter"
            else -> rawKey
                .replace('_', ' ')
                .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                .trim()
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.GERMAN) else it.toString() }
        }
    }

    private val IGNORED_EPG_KEYS = setOf(
        "id", "ids", "start", "stop", "end", "name", "title", "url", "channel", "channelid", "channel_id",
        "description", "longdescription", "long_desc", "synopsis", "plot", "summary", "overview",
        "shortdescription", "short_desc", "desc",
        "category", "genre", "genres",
        "subtitle", "sub_title", "episodetitle", "episode_title", "episodename", "episode_name", "sub",
        "season", "seasonnumber", "season_number", "season_num", "staffel",
        "episode", "episodenumber", "episode_number", "episode_num", "folge",
        "episodeinfo", "episode_info", "episodelabel", "episode_label", "part",
        "year", "releaseyear", "release_year", "airdate", "air_date", "originalairdate", "date",
        "country", "countries",
        "rating", "agerating", "age_rating", "parentalrating", "parental_rating", "fsk", "starrating", "star_rating",
        "credits", "director", "directors", "actors", "actor", "cast", "starcast", "star_cast", "performers", "presenter", "host",
        "image", "poster", "cover", "thumbnail", "thumb", "backdrop", "logo", "icon", "pic", "img",
        "islive", "is_live", "live", "progress", "timestamp", "ts", "utc", "duration_sec", "durationsec"
    )

    private class HttpStatusException(val code: Int, message: String) : IOException(message)
}
