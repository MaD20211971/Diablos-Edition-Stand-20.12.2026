package com.example.iptv.data.parser

import android.util.JsonReader
import android.util.JsonToken
import com.example.iptv.data.model.ChannelItem
import com.example.iptv.data.model.ContentType
import com.example.iptv.data.model.EpgProgram
import com.example.iptv.data.sync.DachSyncPriority
import com.example.iptv.data.sync.SyncContentScope
import com.example.iptv.ui.viewmodel.ChannelFilterEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit

import okhttp3.ConnectionPool
import okhttp3.Dispatcher

class XtreamCodesClient {

    private val client = com.example.data.network.SharedHttpClients.newSyncBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    companion object {
        private const val USER_AGENT = "IPTVSmartersPro/3.1.5.1"
    }

    private suspend fun executeWithBackoff(
        request: Request,
        maxRetries: Int = 2,
        initialDelayMs: Long = 250L
    ): okhttp3.Response {
        var currentDelay = initialDelayMs
        var lastException: Exception? = null
        for (attempt in 1..maxRetries) {
            try {
                val response = client.newCall(request).execute()
                if (response.code == 429 || response.code == 503) {
                    response.close()
                    if (attempt < maxRetries) {
                        kotlinx.coroutines.delay(currentDelay)
                        currentDelay *= 2
                        continue
                    }
                }
                return response
            } catch (e: Exception) {
                lastException = e
                if (attempt < maxRetries) {
                    kotlinx.coroutines.delay(currentDelay)
                    currentDelay *= 2
                }
            }
        }
        throw lastException ?: java.io.IOException("Verbindung fehlgeschlagen nach $maxRetries Versuchen")
    }

    private data class CachedXtreamCategoryMeta(
        val fastDach: Boolean,
        val fastCountry: String,
        val parsedHierarchy: com.example.iptv.data.category.ParsedProviderCategory,
        val providerCatCountry: String?,
        val categoryCountryResult: com.example.iptv.data.country.CountryResolutionResult
    )

    suspend fun fetchXtreamContent(
        serverUrl: String,
        username: String,
        password: String,
        playlistId: String,
        syncOnlyGerman: Boolean = false,
        allowedCountries: Set<String> = if (syncOnlyGerman) DachSyncPriority.DEFAULT_DACH_COUNTRIES else emptySet(),
        includeVodAndSeries: Boolean = true,
        contentScope: SyncContentScope = if (includeVodAndSeries) SyncContentScope.ALL else SyncContentScope.LIVE_ONLY,
        onProgress: ((step: String, detail: String, liveCount: Int, movieCount: Int, seriesCount: Int) -> Unit)? = null,
        onBatchParsed: (suspend (batch: List<ChannelItem>, isDachBatch: Boolean) -> Unit)? = null,
        onCategoriesDiscovered: (suspend (List<com.example.iptv.data.model.ProviderCategoryEntity>) -> Unit)? = null
    ): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = cleanServerUrl(serverUrl)
            val effectiveAllowedCountries: Set<String> = when {
                allowedCountries.isNotEmpty() && "ALL" !in allowedCountries && "ALLE" !in allowedCountries ->
                    allowedCountries.map { it.trim().uppercase() }.toSet()
                syncOnlyGerman -> DachSyncPriority.DEFAULT_DACH_COUNTRIES
                else -> emptySet()
            }
            val filterByCountry = effectiveAllowedCountries.isNotEmpty()
            val wantsDach = !filterByCountry || effectiveAllowedCountries.any { it in DachSyncPriority.DEFAULT_DACH_COUNTRIES }

            val channels = java.util.Collections.synchronizedList(mutableListOf<ChannelItem>())
            val deWaveBuffer = mutableListOf<ChannelItem>()
            val dachBuffer = mutableListOf<ChannelItem>()
            val nonDachBuffer = mutableListOf<ChannelItem>()
            val bufferMutex = kotlinx.coroutines.sync.Mutex()
            val totalParsedCount = java.util.concurrent.atomic.AtomicInteger(0)
            val liveCount = java.util.concurrent.atomic.AtomicInteger(0)
            val movieCount = java.util.concurrent.atomic.AtomicInteger(0)
            val seriesCount = java.util.concurrent.atomic.AtomicInteger(0)
            val categoryMetaCache = ConcurrentHashMap<String, CachedXtreamCategoryMeta>(256)

            fun getCachedCategoryMeta(category: String): CachedXtreamCategoryMeta {
                return categoryMetaCache.computeIfAbsent(category) { cat ->
                    val (fastDach, fastCountry) = ContentClassifier.detectCountryAndDach("", cat)
                    val parsedHierarchy = com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(
                        rawGroup = cat,
                        providerType = com.example.iptv.data.country.ProviderType.XTREAM,
                        fallbackName = ""
                    )
                    val providerCatCountry = com.example.iptv.data.country.CountryNormalizer.extractCountryFromCategory(cat)
                        ?: parsedHierarchy.countryCode.takeIf { it !in listOf("UNKNOWN", "CONFLICT", "OTHER", "INT", "SPORT", "VIP") }
                    val countryRes = com.example.iptv.data.country.CountryResolver.resolve(
                        title = "",
                        groupTitle = cat,
                        providerCategory = cat,
                        streamUrl = "",
                        providerType = com.example.iptv.data.country.ProviderType.XTREAM,
                        ignoreChannelName = true
                    )
                    CachedXtreamCategoryMeta(
                        fastDach = fastDach,
                        fastCountry = fastCountry,
                        parsedHierarchy = parsedHierarchy,
                        providerCatCountry = providerCatCountry,
                        categoryCountryResult = countryRes
                    )
                }
            }

            // Pipelined async DB writer: decouples SQLite batch inserts from HTTP download workers
            val dbWriteChannel = if (onBatchParsed != null) {
                Channel<Pair<List<ChannelItem>, Boolean>>(capacity = 24)
            } else {
                null
            }

            suspend fun emitParsedChannel(ch: ChannelItem, isDach: Boolean, isGermanPrimary: Boolean = false) {
                var batchToSend: Pair<List<ChannelItem>, Boolean>? = null
                bufferMutex.lock()
                try {
                    totalParsedCount.incrementAndGet()
                    if (dbWriteChannel != null) {
                        if (isGermanPrimary) {
                            deWaveBuffer.add(ch)
                            if (channels.size < 5000) channels.add(ch)
                            if (deWaveBuffer.size >= 400) {
                                val snapshot = ArrayList(deWaveBuffer)
                                deWaveBuffer.clear()
                                batchToSend = Pair(snapshot, true)
                            }
                        } else if (isDach) {
                            dachBuffer.add(ch)
                            if (channels.size < 5000) channels.add(ch)
                            if (dachBuffer.size >= 600) {
                                val snapshot = ArrayList(dachBuffer)
                                dachBuffer.clear()
                                batchToSend = Pair(snapshot, true)
                            }
                        } else {
                            nonDachBuffer.add(ch)
                            if (channels.size < 3000 && dachBuffer.isEmpty() && deWaveBuffer.isEmpty()) channels.add(ch)
                            if (nonDachBuffer.size >= 2000) {
                                val snapshot = ArrayList(nonDachBuffer)
                                nonDachBuffer.clear()
                                batchToSend = Pair(snapshot, false)
                            }
                        }
                    } else {
                        if (channels.size < 25000) {
                            channels.add(ch)
                        }
                    }
                } finally {
                    bufferMutex.unlock()
                }
                if (batchToSend != null && dbWriteChannel != null) {
                    val (rawBatch, isDachFlag) = batchToSend!!
                    val dedupBatch = rawBatch.distinctBy { it.id }
                    // Sorting runs once inside flushBuffers(sortGermanLive = true) after Wave 1 finishes
                    runCatching { dbWriteChannel.send(Pair(dedupBatch, isDachFlag)) }
                }
            }

            suspend fun flushBuffers(sortGermanLive: Boolean = false) {
                var deSnap: List<ChannelItem>? = null
                var dachSnap: List<ChannelItem>? = null
                var nonDachSnap: List<ChannelItem>? = null
                bufferMutex.lock()
                try {
                    if (dbWriteChannel != null) {
                        if (deWaveBuffer.isNotEmpty()) {
                            deSnap = ArrayList(deWaveBuffer)
                            deWaveBuffer.clear()
                        }
                        if (dachBuffer.isNotEmpty()) {
                            dachSnap = ArrayList(dachBuffer)
                            dachBuffer.clear()
                        }
                        if (nonDachBuffer.isNotEmpty()) {
                            nonDachSnap = ArrayList(nonDachBuffer)
                            nonDachBuffer.clear()
                        }
                    }
                } finally {
                    bufferMutex.unlock()
                }
                if (dbWriteChannel != null) {
                    deSnap?.let { raw ->
                        val dedupRaw = raw.distinctBy { it.id }
                        val sorted = if (sortGermanLive && dedupRaw.any { it.type == ContentType.LIVE_TV }) {
                            ChannelFilterEngine.filterAndSortLiveChannels(
                                allChannels = dedupRaw,
                                searchQuery = "",
                                selectedCategory = "ALLE",
                                sortMode = com.example.iptv.data.model.ChannelSortMode.DACH_CANONICAL
                            )
                        } else dedupRaw
                        runCatching { dbWriteChannel.send(Pair(sorted, true)) }
                    }
                    dachSnap?.let { runCatching { dbWriteChannel.send(Pair(it.distinctBy { ch -> ch.id }, true)) } }
                    nonDachSnap?.let { runCatching { dbWriteChannel.send(Pair(it.distinctBy { ch -> ch.id }, false)) } }
                }
            }

            fun classifyCategories(
                categories: Map<String, String>,
                isVodOrSeries: Boolean
            ): Pair<Set<String>, Set<String>> {
                if (!filterByCountry) return Pair(emptySet(), emptySet())
                val matchingIds = mutableSetOf<String>()
                val excludedForeignIds = mutableSetOf<String>()
                for ((catId, catName) in categories) {
                    if (ContentClassifier.isCategoryMatchingCountries(catName, effectiveAllowedCountries, isVodOrSeries)) {
                        matchingIds.add(catId)
                    } else {
                        val detected = com.example.iptv.data.country.CountryNormalizer.extractCountryFromCategory(catName)
                            ?: ContentClassifier.detectCountryForGroup(catName).takeIf { it != "INT" && it != "SPORT" && it != "OTHER" }
                        if (detected != null && detected !in effectiveAllowedCountries) {
                            val isUkMatch = (detected == "GB" && "UK" in effectiveAllowedCountries) || (detected == "UK" && "GB" in effectiveAllowedCountries)
                            val isAlbMatch = (detected == "AL" && "ALB" in effectiveAllowedCountries) || (detected == "ALB" && "AL" in effectiveAllowedCountries)
                            if (!isUkMatch && !isAlbMatch) {
                                excludedForeignIds.add(catId)
                            }
                        } else if (isVodOrSeries && wantsDach && !ContentClassifier.isGermanOrDachVodCategory(catName)) {
                            val isAdultMatched = "ADULT" in effectiveAllowedCountries && ContentClassifier.isAdultContent("", catName)
                            if (!isAdultMatched && ContentClassifier.hasExplicitForeignVodMarker(catName)) {
                                excludedForeignIds.add(catId)
                            }
                        }
                    }
                }
                return Pair(matchingIds, excludedForeignIds)
            }

            fun isCountryMatch(countryCode: String, isDach: Boolean): Boolean {
                if (!filterByCountry) return true
                val upper = countryCode.uppercase()
                if (upper in effectiveAllowedCountries) return true
                if (isDach && wantsDach && upper in DachSyncPriority.DEFAULT_DACH_COUNTRIES) return true
                if (upper == "GB" && "UK" in effectiveAllowedCountries) return true
                if (upper == "UK" && "GB" in effectiveAllowedCountries) return true
                if (upper == "AL" && "ALB" in effectiveAllowedCountries) return true
                if (upper == "ALB" && "AL" in effectiveAllowedCountries) return true
                return false
            }

            onProgress?.invoke("Verbindung herstellen", "Verbinde mit Xtream Server...", 0, 0, 0)

            // 1. Fetch only the requested Category maps concurrently (Live / VOD / Series strictly scoped)
            val (liveCategories, vodCategories, seriesCategories) = kotlinx.coroutines.coroutineScope {
                val liveCatsDeferred = async {
                    if (contentScope.includesLive) fetchCategories(baseUrl, username, password, "get_live_categories") else emptyMap()
                }
                val vodCatsDeferred = async {
                    if (contentScope.includesMovies) fetchCategories(baseUrl, username, password, "get_vod_categories") else emptyMap()
                }
                val seriesCatsDeferred = async {
                    if (contentScope.includesSeries) fetchCategories(baseUrl, username, password, "get_series_categories") else emptyMap()
                }
                Triple(liveCatsDeferred.await(), vodCatsDeferred.await(), seriesCatsDeferred.await())
            }

            val (matchingLiveCatIds, excludedLiveCatIds) = classifyCategories(liveCategories, isVodOrSeries = false)
            val (matchingVodCatIds, excludedVodCatIds) = classifyCategories(vodCategories, isVodOrSeries = true)
            val (matchingSeriesCatIds, excludedSeriesCatIds) = classifyCategories(seriesCategories, isVodOrSeries = true)

            if (onCategoriesDiscovered != null) {
                val discovered = ArrayList<com.example.iptv.data.model.ProviderCategoryEntity>(
                    liveCategories.size + vodCategories.size + seriesCategories.size
                )
                var liveOrder = 0
                for ((catId, catName) in liveCategories) {
                    val parsed = com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(
                        rawGroup = catName,
                        providerType = com.example.iptv.data.country.ProviderType.XTREAM
                    )
                    val isSynced = !filterByCountry || catId in matchingLiveCatIds || parsed.countryCode in effectiveAllowedCountries
                    discovered.add(
                        com.example.iptv.data.model.ProviderCategoryEntity(
                            id = "${playlistId}_LIVE_TV_${catId}",
                            playlistId = playlistId,
                            contentType = ContentType.LIVE_TV,
                            categoryId = catId,
                            rawCategoryName = catName,
                            countryCode = parsed.countryCode,
                            parentCategory = parsed.parentCategory,
                            subCategory = parsed.subCategory,
                            sortOrder = liveOrder++,
                            isSynced = isSynced
                        )
                    )
                }
                var vodOrder = 0
                for ((catId, catName) in vodCategories) {
                    val parsed = com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(
                        rawGroup = catName,
                        providerType = com.example.iptv.data.country.ProviderType.XTREAM
                    )
                    val isSynced = !filterByCountry || catId in matchingVodCatIds || parsed.countryCode in effectiveAllowedCountries
                    discovered.add(
                        com.example.iptv.data.model.ProviderCategoryEntity(
                            id = "${playlistId}_MOVIE_${catId}",
                            playlistId = playlistId,
                            contentType = ContentType.MOVIE,
                            categoryId = catId,
                            rawCategoryName = catName,
                            countryCode = parsed.countryCode,
                            parentCategory = parsed.parentCategory,
                            subCategory = parsed.subCategory,
                            sortOrder = vodOrder++,
                            isSynced = isSynced
                        )
                    )
                }
                var seriesOrder = 0
                for ((catId, catName) in seriesCategories) {
                    val parsed = com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(
                        rawGroup = catName,
                        providerType = com.example.iptv.data.country.ProviderType.XTREAM
                    )
                    val isSynced = !filterByCountry || catId in matchingSeriesCatIds || parsed.countryCode in effectiveAllowedCountries
                    discovered.add(
                        com.example.iptv.data.model.ProviderCategoryEntity(
                            id = "${playlistId}_SERIES_${catId}",
                            playlistId = playlistId,
                            contentType = ContentType.SERIES,
                            categoryId = catId,
                            rawCategoryName = catName,
                            countryCode = parsed.countryCode,
                            parentCategory = parsed.parentCategory,
                            subCategory = parsed.subCategory,
                            sortOrder = seriesOrder++,
                            isSynced = isSynced
                        )
                    )
                }
                if (discovered.isNotEmpty()) {
                    onCategoriesDiscovered(discovered)
                }
            }

            suspend fun parseLiveStreamFromUrl(url: String, enforceFilter: Boolean): Int {
                var parsedInCall = 0
                val liveRequest = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
                val liveResponse = executeWithBackoff(liveRequest)
                liveResponse.use { resp ->
                    val bodyStream = resp.body?.byteStream() ?: return 0
                    val reader = JsonReader(java.io.BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8), 65536))
                    val peekToken = try { reader.peek() } catch (e: Exception) { null }
                    if (peekToken == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            try {
                                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                    reader.skipValue()
                                    continue
                                }
                                reader.beginObject()
                                var streamId = ""
                                var name = ""
                                var icon: String? = null
                                var catId = ""
                                var catName = ""
                                var epgId: String? = null
                                var numOrder = 0

                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "stream_id" -> streamId = nextStringSafe(reader)
                                        "name" -> name = nextStringSafe(reader)
                                        "stream_icon" -> icon = nextStringSafe(reader).takeIf { it.isNotBlank() }
                                        "category_id" -> catId = nextStringSafe(reader)
                                        "category_name" -> catName = nextStringSafe(reader)
                                        "epg_channel_id" -> epgId = nextStringSafe(reader)
                                        "num" -> numOrder = nextStringSafe(reader).toIntOrNull() ?: 0
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()

                                if (streamId.isBlank()) continue
                                if (enforceFilter && catId.isNotBlank() && catId in excludedLiveCatIds) continue

                                val displayName = name.ifBlank { "Live Channel $streamId" }
                                val category = catName.ifBlank { liveCategories[catId] ?: "Live TV" }
                                val isCatMatched = catId.isNotBlank() && catId in matchingLiveCatIds

                                val cachedMeta = getCachedCategoryMeta(category)
                                val fastDach = cachedMeta.fastDach
                                val fastCountry = cachedMeta.fastCountry
                                if (enforceFilter && !isCatMatched && !isCountryMatch(fastCountry, fastDach)) {
                                    continue
                                }

                                val streamUrl = "$baseUrl/live/$username/$password/$streamId.m3u8"
                                val effectiveGroup = category.ifBlank { ContentClassifier.resolveLiveGroupTitle(displayName, category, fastCountry, fastDach) }
                                if (ContentClassifier.isHeaderOrDividerChannel(displayName, streamUrl, effectiveGroup)) continue

                                val tvgId = if (!epgId.isNullOrBlank()) epgId else streamId
                                val isRadio = category.contains("RADIO", ignoreCase = true) || displayName.contains("RADIO", ignoreCase = true)
                                val isVip = ContentClassifier.detectVip(displayName, category)
                                val is24_7 = ContentClassifier.detect24_7(displayName, category)

                                val parsedHierarchy = cachedMeta.parsedHierarchy
                                val providerCatCountry = cachedMeta.providerCatCountry
                                val countryResult = cachedMeta.categoryCountryResult

                                val resolvedCountry = com.example.iptv.data.country.CountryConstants.normalizeCountryCode(
                                    when {
                                        !providerCatCountry.isNullOrBlank() -> providerCatCountry
                                        countryResult.countryCode !in listOf("UNKNOWN", "CONFLICT", "INT") -> countryResult.countryCode
                                        fastCountry != "INT" -> fastCountry
                                        isCatMatched && effectiveAllowedCountries.size == 1 -> effectiveAllowedCountries.first()
                                        isCatMatched && wantsDach -> "DE"
                                        else -> "OTHER"
                                    }
                                )
                                val resolvedDach = countryResult.isDach || fastDach || resolvedCountry in DachSyncPriority.DEFAULT_DACH_COUNTRIES

                                if (enforceFilter && !isCatMatched && !isCountryMatch(resolvedCountry, resolvedDach)) {
                                    continue
                                }

                                val isGermanPrimary = resolvedCountry == "DE" || DachSyncPriority.isGermanWave1(category, resolvedCountry)
                                val curLive = liveCount.incrementAndGet()

                                emitParsedChannel(
                                    ChannelItem(
                                        id = "xt_live_${playlistId}_${streamId}",
                                        playlistId = playlistId,
                                        name = displayName,
                                        streamUrl = streamUrl,
                                        logoUrl = icon,
                                        groupTitle = effectiveGroup,
                                        providerCategory = category,
                                        parentCategory = parsedHierarchy.parentCategory,
                                        subCategory = parsedHierarchy.subCategory,
                                        providerSortOrder = if (numOrder > 0) numOrder else curLive,
                                        type = if (isRadio) ContentType.RADIO else ContentType.LIVE_TV,
                                        tvgId = tvgId,
                                        tvgName = displayName,
                                        isDach = resolvedDach,
                                        countryCode = resolvedCountry,
                                        is24_7 = is24_7,
                                        isVip = isVip,
                                        countryConfidence = countryResult.confidence.coerceAtLeast(if (isCatMatched || !providerCatCountry.isNullOrBlank()) 90 else 0),
                                        classificationStatus = if (!providerCatCountry.isNullOrBlank()) "CONFIRMED" else countryResult.status.name,
                                        countryEvidenceJson = countryResult.evidenceDescriptions.joinToString("; "),
                                        normalizedChannelId = countryResult.normalizedChannelId,
                                        normalizedTitle = com.example.iptv.data.country.CountryNormalizer.cleanText(displayName),
                                        sourceId = playlistId,
                                        providerId = streamId
                                    ),
                                    isDach = resolvedDach,
                                    isGermanPrimary = isGermanPrimary
                                )
                                parsedInCall++
                                if (curLive % 250 == 0) {
                                    kotlinx.coroutines.yield()
                                    onProgress?.invoke("Live-TV (DE/AT/CH) laden", "Lade TV-Sender: $curLive...", curLive, movieCount.get(), seriesCount.get())
                                }
                            } catch (itemErr: Exception) {
                                skipToEndOfObject(reader)
                                continue
                            }
                        }
                        reader.endArray()
                    }
                    reader.close()
                }
                return parsedInCall
            }

            kotlinx.coroutines.coroutineScope {
                val writerJob = if (dbWriteChannel != null && onBatchParsed != null) {
                    launch(Dispatchers.IO) {
                        for ((batch, isDachFlag) in dbWriteChannel) {
                            try {
                                onBatchParsed(batch, isDachFlag)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                android.util.Log.e("XtreamCodesClient", "Batch write failed: ${e.message}", e)
                            }
                        }
                    }
                } else null

                try {
                    // 2. Fetch Live Streams (ONLY when contentScope includes Live-TV)
                    // Strict 2-Wave priority: Wave 1 = DE / (DE) / DE: first (sorted & flushed immediately) -> Wave 2 = AT / CH
                    if (contentScope.includesLive) {
                        try {
                            var liveLoadedByCategory = false
                            if (filterByCountry && matchingLiveCatIds.isNotEmpty() && matchingLiveCatIds.size <= 15 && liveCategories.size > matchingLiveCatIds.size) {
                                val (deWaveIds, otherWaveIds) = matchingLiveCatIds
                                    .sortedBy { catId -> DachSyncPriority.getWavePriority(liveCategories[catId] ?: "") }
                                    .partition { catId -> DachSyncPriority.isGermanWave1(liveCategories[catId] ?: "") }

                                val semaphore = kotlinx.coroutines.sync.Semaphore(10)
                                var totalCatItems = 0

                                // WAVE 1: Strictly German (DE / (DE) / DE:) Live-TV first
                                if (deWaveIds.isNotEmpty()) {
                                    onProgress?.invoke("DE Live-TV laden", "Lade deutsche (DE:) Live-TV Kategorien zuerst...", liveCount.get(), 0, 0)
                                    totalCatItems += kotlinx.coroutines.coroutineScope {
                                        deWaveIds.map { catId ->
                                            async {
                                                semaphore.acquire()
                                                try {
                                                    val catUrl = buildLiveStreamsUrl(baseUrl, username, password, catId)
                                                    parseLiveStreamFromUrl(catUrl, enforceFilter = false)
                                                } catch (_: Throwable) {
                                                    0
                                                } finally {
                                                    semaphore.release()
                                                }
                                            }
                                        }.sumOf { it.await() }
                                    }
                                    // Flush & sort DE channels immediately into SQLite so UI is ready before AT/CH starts!
                                    flushBuffers(sortGermanLive = true)
                                }

                                // WAVE 2: AT / CH (or on-demand requested countries)
                                if (otherWaveIds.isNotEmpty()) {
                                    onProgress?.invoke("AT/CH Live-TV laden", "DE bereit (${liveCount.get()}) • Lade AT/CH Live-TV...", liveCount.get(), 0, 0)
                                    totalCatItems += kotlinx.coroutines.coroutineScope {
                                        otherWaveIds.map { catId ->
                                            async {
                                                semaphore.acquire()
                                                try {
                                                    val catUrl = buildLiveStreamsUrl(baseUrl, username, password, catId)
                                                    parseLiveStreamFromUrl(catUrl, enforceFilter = false)
                                                } catch (_: Throwable) {
                                                    0
                                                } finally {
                                                    semaphore.release()
                                                }
                                            }
                                        }.sumOf { it.await() }
                                    }
                                    flushBuffers(sortGermanLive = false)
                                }

                                if (totalCatItems > 0) {
                                    liveLoadedByCategory = true
                                }
                            }

                            if (!liveLoadedByCategory) {
                                val liveUrl = buildLiveStreamsUrl(baseUrl, username, password)
                                parseLiveStreamFromUrl(liveUrl, enforceFilter = filterByCountry)
                                flushBuffers(sortGermanLive = true)
                            }
                        } catch (e: Throwable) {
                            android.util.Log.w("XtreamCodesClient", "Live fetch warning: ${e.message}")
                        }
                    }

                    if (contentScope.includesMovies || contentScope.includesSeries) {
                        val scopeLabel = when {
                            contentScope.includesMovies && contentScope.includesSeries -> "Filme & Serien laden"
                            contentScope.includesMovies -> "Filme laden"
                            else -> "Serien laden"
                        }
                        onProgress?.invoke(scopeLabel, "Starte DE/AT/CH Synchronisation ($scopeLabel)...", liveCount.get(), 0, 0)

                suspend fun parseVodFromUrl(url: String, enforceFilter: Boolean): Int {
                    var parsedInCall = 0
                    val vodRequest = Request.Builder()
                        .url(url)
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val vodResponse = executeWithBackoff(vodRequest)
                    vodResponse.use { resp ->
                        val vodStream = resp.body?.byteStream() ?: return 0
                        val reader = JsonReader(java.io.BufferedReader(InputStreamReader(vodStream, Charsets.UTF_8), 65536))
                        val peekToken = try { reader.peek() } catch (e: Exception) { null }
                        if (peekToken == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                try {
                                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                        reader.skipValue()
                                        continue
                                    }
                                    reader.beginObject()
                                    var streamId = ""
                                    var name = ""
                                    var icon: String? = null
                                    var catId = ""
                                    var catName = ""
                                    var ext = "mp4"
                                    var numOrder = 0

                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "stream_id" -> streamId = nextStringSafe(reader)
                                            "name" -> name = nextStringSafe(reader)
                                            "stream_icon" -> icon = nextStringSafe(reader).takeIf { it.isNotBlank() }
                                            "category_id" -> catId = nextStringSafe(reader)
                                            "category_name" -> catName = nextStringSafe(reader)
                                            "container_extension" -> ext = nextStringSafe(reader).ifBlank { "mp4" }
                                            "num" -> numOrder = nextStringSafe(reader).toIntOrNull() ?: 0
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()

                                    if (streamId.isBlank()) continue
                                    if (enforceFilter && catId.isNotBlank() && catId in excludedVodCatIds) continue

                                    val movieName = name.ifBlank { "Movie $streamId" }
                                    val category = catName.ifBlank { vodCategories[catId] ?: "Filme" }
                                    val isCatMatched = catId.isNotBlank() && catId in matchingVodCatIds
                                    val cachedMeta = getCachedCategoryMeta(category)
                                    val isGermanVod = wantsDach && (isCatMatched || cachedMeta.fastCountry == "DE" || ContentClassifier.isGermanOrDachVodItem(movieName, category))
                                    val fastDach = cachedMeta.fastDach
                                    val fastCountry = cachedMeta.fastCountry

                                    if (enforceFilter && !isCatMatched && !isGermanVod && !isCountryMatch(fastCountry, fastDach)) {
                                        continue
                                    }

                                    val streamUrl = "$baseUrl/movie/$username/$password/$streamId.$ext"
                                    val isVip = ContentClassifier.detectVip(movieName, category)
                                    val effectiveGroup = category.ifBlank { ContentClassifier.resolveMovieGroupTitle(movieName, category, fastCountry, fastDach || isGermanVod) }

                                    val parsedHierarchy = cachedMeta.parsedHierarchy
                                    val providerCatCountry = cachedMeta.providerCatCountry
                                    val countryResult = cachedMeta.categoryCountryResult
                                    val effectiveCountry = com.example.iptv.data.country.CountryConstants.normalizeCountryCode(
                                        when {
                                            !providerCatCountry.isNullOrBlank() -> providerCatCountry
                                            countryResult.countryCode !in listOf("UNKNOWN", "CONFLICT", "INT", "OTHER", "SPORT", "VIP") -> countryResult.countryCode
                                            fastCountry !in listOf("INT", "OTHER", "UNKNOWN", "SPORT", "VIP") -> fastCountry
                                            isGermanVod -> "DE"
                                            isCatMatched && effectiveAllowedCountries.size == 1 -> effectiveAllowedCountries.first()
                                            isCatMatched && wantsDach -> "DE"
                                            wantsDach -> "DE"
                                            else -> countryResult.countryCode
                                        }
                                    )
                                    val effectiveDach = countryResult.isDach || fastDach || isGermanVod || effectiveCountry in DachSyncPriority.DEFAULT_DACH_COUNTRIES
                                    val isGermanPrimary = effectiveCountry == "DE" || DachSyncPriority.isGermanWave1(category, effectiveCountry)

                                    val curMovies = movieCount.incrementAndGet()

                                    emitParsedChannel(
                                        ChannelItem(
                                            id = "xt_vod_${playlistId}_${streamId}",
                                            playlistId = playlistId,
                                            name = movieName,
                                            streamUrl = streamUrl,
                                            logoUrl = icon,
                                            groupTitle = effectiveGroup,
                                            providerCategory = category,
                                            parentCategory = parsedHierarchy.parentCategory,
                                            subCategory = parsedHierarchy.subCategory,
                                            providerSortOrder = if (numOrder > 0) numOrder else curMovies,
                                            type = ContentType.MOVIE,
                                            isDach = effectiveDach,
                                            countryCode = effectiveCountry,
                                            isVip = isVip,
                                            countryConfidence = countryResult.confidence.coerceAtLeast(if (effectiveDach || !providerCatCountry.isNullOrBlank()) 90 else 0),
                                            classificationStatus = if (!providerCatCountry.isNullOrBlank() || effectiveDach) "CONFIRMED" else countryResult.status.name,
                                            countryEvidenceJson = countryResult.evidenceDescriptions.joinToString("; "),
                                            normalizedChannelId = countryResult.normalizedChannelId,
                                            normalizedTitle = com.example.iptv.data.country.CountryNormalizer.cleanText(movieName),
                                            sourceId = playlistId,
                                            providerId = streamId
                                        ),
                                        isDach = effectiveDach,
                                        isGermanPrimary = isGermanPrimary
                                    )
                                    parsedInCall++
                                    if (curMovies % 250 == 0) {
                                        kotlinx.coroutines.yield()
                                        onProgress?.invoke("VOD & Serien laden", "TV Channels: ${liveCount.get()} • Filme: $curMovies • Serien: ${seriesCount.get()}...", liveCount.get(), curMovies, seriesCount.get())
                                    }
                                } catch (itemErr: Exception) {
                                    skipToEndOfObject(reader)
                                    continue
                                }
                            }
                            reader.endArray()
                        }
                        reader.close()
                    }
                    return parsedInCall
                }

                suspend fun parseSeriesFromUrl(url: String, enforceFilter: Boolean): Int {
                    var parsedInCall = 0
                    val seriesRequest = Request.Builder()
                        .url(url)
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val seriesResponse = executeWithBackoff(seriesRequest)
                    seriesResponse.use { resp ->
                        val seriesStream = resp.body?.byteStream() ?: return 0
                        val reader = JsonReader(java.io.BufferedReader(InputStreamReader(seriesStream, Charsets.UTF_8), 65536))
                        val peekToken = try { reader.peek() } catch (e: Exception) { null }
                        if (peekToken == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                try {
                                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                        reader.skipValue()
                                        continue
                                    }
                                    reader.beginObject()
                                    var seriesId = ""
                                    var title = ""
                                    var cover: String? = null
                                    var catId = ""
                                    var catName = ""
                                    var plot: String? = null
                                    var numOrder = 0

                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "series_id" -> seriesId = nextStringSafe(reader)
                                            "name" -> title = nextStringSafe(reader)
                                            "cover" -> cover = nextStringSafe(reader).takeIf { it.isNotBlank() }
                                            "category_id" -> catId = nextStringSafe(reader)
                                            "category_name" -> catName = nextStringSafe(reader)
                                            "plot" -> plot = nextStringSafe(reader).takeIf { it.isNotBlank() }
                                            "num" -> numOrder = nextStringSafe(reader).toIntOrNull() ?: 0
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()

                                    if (seriesId.isBlank()) continue
                                    if (enforceFilter && catId.isNotBlank() && catId in excludedSeriesCatIds) continue

                                    val sTitle = title.ifBlank { "Series $seriesId" }
                                    val category = catName.ifBlank { seriesCategories[catId] ?: "Serien" }
                                    val isCatMatched = catId.isNotBlank() && catId in matchingSeriesCatIds
                                    val cachedMeta = getCachedCategoryMeta(category)
                                    val isGermanSeries = wantsDach && (isCatMatched || cachedMeta.fastCountry == "DE" || ContentClassifier.isGermanOrDachVodItem(sTitle, category))
                                    val fastDach = cachedMeta.fastDach
                                    val fastCountry = cachedMeta.fastCountry

                                    if (enforceFilter && !isCatMatched && !isGermanSeries && !isCountryMatch(fastCountry, fastDach)) {
                                        continue
                                    }

                                    val streamUrl = "$baseUrl/series/$username/$password/$seriesId.mp4"
                                    val parsedHierarchy = cachedMeta.parsedHierarchy
                                    val providerCatCountry = cachedMeta.providerCatCountry
                                    val countryResult = cachedMeta.categoryCountryResult
                                    val effectiveCountry = com.example.iptv.data.country.CountryConstants.normalizeCountryCode(
                                        when {
                                            !providerCatCountry.isNullOrBlank() -> providerCatCountry
                                            countryResult.countryCode !in listOf("UNKNOWN", "CONFLICT", "INT", "OTHER", "SPORT", "VIP") -> countryResult.countryCode
                                            fastCountry !in listOf("INT", "OTHER", "UNKNOWN", "SPORT", "VIP") -> fastCountry
                                            isGermanSeries -> "DE"
                                            isCatMatched && effectiveAllowedCountries.size == 1 -> effectiveAllowedCountries.first()
                                            isCatMatched && wantsDach -> "DE"
                                            wantsDach -> "DE"
                                            else -> countryResult.countryCode
                                        }
                                    )
                                    val effectiveDach = countryResult.isDach || fastDach || isGermanSeries || effectiveCountry in DachSyncPriority.DEFAULT_DACH_COUNTRIES
                                    val isGermanPrimary = effectiveCountry == "DE" || DachSyncPriority.isGermanWave1(category, effectiveCountry)

                                    val curSeries = seriesCount.incrementAndGet()

                                    emitParsedChannel(
                                        ChannelItem(
                                            id = "xt_ser_${playlistId}_${seriesId}",
                                            playlistId = playlistId,
                                            name = sTitle,
                                            streamUrl = streamUrl,
                                            logoUrl = cover,
                                            groupTitle = category,
                                            providerCategory = category,
                                            parentCategory = parsedHierarchy.parentCategory,
                                            subCategory = parsedHierarchy.subCategory,
                                            providerSortOrder = if (numOrder > 0) numOrder else curSeries,
                                            type = ContentType.SERIES,
                                            seriesTitle = sTitle,
                                            seasonNumber = 1,
                                            episodeNumber = 1,
                                            plot = plot,
                                            isDach = effectiveDach,
                                            countryCode = effectiveCountry,
                                            countryConfidence = countryResult.confidence.coerceAtLeast(if (effectiveDach || !providerCatCountry.isNullOrBlank()) 90 else 0),
                                            classificationStatus = if (!providerCatCountry.isNullOrBlank() || effectiveDach) "CONFIRMED" else countryResult.status.name,
                                            countryEvidenceJson = countryResult.evidenceDescriptions.joinToString("; "),
                                            normalizedChannelId = countryResult.normalizedChannelId,
                                            normalizedTitle = com.example.iptv.data.country.CountryNormalizer.cleanText(sTitle),
                                            providerId = seriesId,
                                            sourceId = playlistId
                                        ),
                                        isDach = effectiveDach,
                                        isGermanPrimary = isGermanPrimary
                                    )
                                    parsedInCall++
                                    if (curSeries % 250 == 0) {
                                        kotlinx.coroutines.yield()
                                        onProgress?.invoke("Serien laden", "Lade Serien: $curSeries...", liveCount.get(), movieCount.get(), curSeries)
                                    }
                                } catch (itemErr: Exception) {
                                    skipToEndOfObject(reader)
                                    continue
                                }
                            }
                            reader.endArray()
                        }
                        reader.close()
                    }
                    return parsedInCall
                }

                // 3 & 4. Fetch Movies and/or Series strictly scoped — DE-First category-targeted fast path before bulk fallback
                kotlinx.coroutines.coroutineScope {
                    val vodJob = if (contentScope.includesMovies) {
                        async {
                            kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                                try {
                                    var vodLoadedByCategory = false
                                    if (filterByCountry && matchingVodCatIds.isNotEmpty() && matchingVodCatIds.size <= 140 && vodCategories.size > matchingVodCatIds.size) {
                                        val (deVodIds, otherVodIds) = matchingVodCatIds
                                            .sortedBy { catId -> DachSyncPriority.getWavePriority(vodCategories[catId] ?: "") }
                                            .partition { catId -> DachSyncPriority.isGermanWave1(vodCategories[catId] ?: "") }
                                        val semaphore = kotlinx.coroutines.sync.Semaphore(6)
                                        var catVodCount = 0
                                        if (deVodIds.isNotEmpty()) {
                                            catVodCount += kotlinx.coroutines.coroutineScope {
                                                deVodIds.map { catId ->
                                                    async {
                                                        semaphore.acquire()
                                                        try {
                                                            val catUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_vod_streams&category_id=$catId"
                                                            parseVodFromUrl(catUrl, enforceFilter = false)
                                                        } catch (_: Throwable) { 0 } finally { semaphore.release() }
                                                    }
                                                }.sumOf { it.await() }
                                            }
                                            flushBuffers()
                                        }
                                        if (otherVodIds.isNotEmpty()) {
                                            catVodCount += kotlinx.coroutines.coroutineScope {
                                                otherVodIds.map { catId ->
                                                    async {
                                                        semaphore.acquire()
                                                        try {
                                                            val catUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_vod_streams&category_id=$catId"
                                                            parseVodFromUrl(catUrl, enforceFilter = false)
                                                        } catch (_: Throwable) { 0 } finally { semaphore.release() }
                                                    }
                                                }.sumOf { it.await() }
                                            }
                                            flushBuffers()
                                        }
                                        vodLoadedByCategory = catVodCount > 0
                                    }

                                    if (!vodLoadedByCategory) {
                                        val vodUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_vod_streams"
                                        parseVodFromUrl(vodUrl, enforceFilter = filterByCountry)
                                        flushBuffers()
                                    }
                                } catch (e: Throwable) {
                                    android.util.Log.w("XtreamCodesClient", "VOD fetch warning: ${e.message}")
                                }
                            }
                        }
                    } else null

                    val seriesJob = if (contentScope.includesSeries) {
                        async {
                            kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                                try {
                                    var seriesLoadedByCategory = false
                                    if (filterByCountry && matchingSeriesCatIds.isNotEmpty() && matchingSeriesCatIds.size <= 140 && seriesCategories.size > matchingSeriesCatIds.size) {
                                        val (deSeriesIds, otherSeriesIds) = matchingSeriesCatIds
                                            .sortedBy { catId -> DachSyncPriority.getWavePriority(seriesCategories[catId] ?: "") }
                                            .partition { catId -> DachSyncPriority.isGermanWave1(seriesCategories[catId] ?: "") }
                                        val semaphore = kotlinx.coroutines.sync.Semaphore(6)
                                        var catSeriesCount = 0
                                        if (deSeriesIds.isNotEmpty()) {
                                            catSeriesCount += kotlinx.coroutines.coroutineScope {
                                                deSeriesIds.map { catId ->
                                                    async {
                                                        semaphore.acquire()
                                                        try {
                                                            val catUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_series&category_id=$catId"
                                                            parseSeriesFromUrl(catUrl, enforceFilter = false)
                                                        } catch (_: Throwable) { 0 } finally { semaphore.release() }
                                                    }
                                                }.sumOf { it.await() }
                                            }
                                            flushBuffers()
                                        }
                                        if (otherSeriesIds.isNotEmpty()) {
                                            catSeriesCount += kotlinx.coroutines.coroutineScope {
                                                otherSeriesIds.map { catId ->
                                                    async {
                                                        semaphore.acquire()
                                                        try {
                                                            val catUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_series&category_id=$catId"
                                                            parseSeriesFromUrl(catUrl, enforceFilter = false)
                                                        } catch (_: Throwable) { 0 } finally { semaphore.release() }
                                                    }
                                                }.sumOf { it.await() }
                                            }
                                            flushBuffers()
                                        }
                                        seriesLoadedByCategory = catSeriesCount > 0
                                    }

                                    if (!seriesLoadedByCategory) {
                                        val seriesUrl = "$baseUrl/player_api.php?username=$username&password=$password&action=get_series"
                                        parseSeriesFromUrl(seriesUrl, enforceFilter = filterByCountry)
                                        flushBuffers()
                                    }
                                } catch (e: Throwable) {
                                    android.util.Log.w("XtreamCodesClient", "Series fetch warning: ${e.message}")
                                }
                            }
                        }
                    } else null

                    vodJob?.await()
                    seriesJob?.await()
                }
            }

                    flushBuffers(sortGermanLive = contentScope.includesLive)
                } finally {
                    dbWriteChannel?.close()
                }
                writerJob?.join()
            }
            val finalLive = liveCount.get()
            val finalMovies = movieCount.get()
            val finalSeries = seriesCount.get()
            onProgress?.invoke("Import abgeschlossen", "TV Channels: $finalLive • Filme: $finalMovies • Serien: $finalSeries", finalLive, finalMovies, finalSeries)

            if (channels.isEmpty() && totalParsedCount.get() == 0) {
                Result.failure(Exception("Keine passenden Kanäle auf dem Server gefunden."))
            } else {
                Result.success(channels.distinctBy { it.id })
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(Exception(e.message ?: "Unbekannter Fehler bei Xtream Verbindung", e))
        }
    }

    private fun skipToEndOfObject(reader: JsonReader) {
        try {
            while (reader.hasNext()) {
                when (reader.peek()) {
                    JsonToken.END_OBJECT -> {
                        reader.endObject()
                        return
                    }
                    JsonToken.END_ARRAY -> return
                    JsonToken.NAME -> {
                        reader.nextName()
                        reader.skipValue()
                    }
                    else -> reader.skipValue()
                }
            }
        } catch (_: Exception) {
            // best effort recovery
        }
    }

    private fun nextStringSafe(reader: JsonReader): String {
        return try {
            when (reader.peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
                JsonToken.BOOLEAN -> reader.nextBoolean().toString()
                JsonToken.NULL -> {
                    reader.nextNull()
                    ""
                }
                else -> {
                    reader.skipValue()
                    ""
                }
            }
        } catch (e: Exception) {
            ""
        }
    }

    private suspend fun fetchCategories(baseUrl: String, user: String, pass: String, action: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        try {
            val encodedAction = java.net.URLEncoder.encode(action, "UTF-8")
            val url = "${buildPlayerApiUrl(baseUrl, user, pass)}&action=$encodedAction"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            val body = executeWithBackoff(req).use { resp ->
                resp.body?.string() ?: ""
            }
            if (body.startsWith("[")) {
                val arr = JSONArray(body)
                val rawCategories = mutableListOf<com.example.iptv.data.model.Category>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val id = item.optString("category_id")
                    val name = item.optString("category_name")
                    if (id.isNotBlank() && name.isNotBlank()) {
                        rawCategories.add(com.example.iptv.data.model.Category(id = id, name = name))
                    }
                }
                // Sort IPTV provider categories according to DACH priorities with stable sort
                val prioritized = com.example.iptv.data.category.prioritizeIptvCategories(rawCategories)
                for (cat in prioritized) {
                    map[cat.id] = cat.name
                }
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // fallback
        }
        return map
    }

    private fun cleanServerUrl(url: String): String {
        var clean = url.trim().removeSuffix("/")
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            clean = "http://$clean"
        }
        return clean
    }

    internal fun buildPlayerApiUrl(serverUrl: String, username: String, password: String): String {
        val baseUrl = cleanServerUrl(serverUrl)
        val encodedUser = java.net.URLEncoder.encode(username, "UTF-8")
        val encodedPass = java.net.URLEncoder.encode(password, "UTF-8")
        return "$baseUrl/player_api.php?username=$encodedUser&password=$encodedPass"
    }

    internal fun buildLiveStreamsUrl(
        serverUrl: String,
        username: String,
        password: String,
        categoryId: String? = null
    ): String {
        val base = "${buildPlayerApiUrl(serverUrl, username, password)}&action=get_live_streams"
        return if (!categoryId.isNullOrBlank()) {
            "$base&category_id=${java.net.URLEncoder.encode(categoryId, "UTF-8")}"
        } else {
            base
        }
    }

    suspend fun checkAccountConnections(serverUrl: String, username: String, password: String): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        try {
            val url = buildPlayerApiUrl(serverUrl, username, password)
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            val body = client.newCall(req).execute().use { resp ->
                resp.body?.string() ?: ""
            }
            if (body.contains("\"user_info\"")) {
                val json = JSONObject(body)
                val userInfo = json.optJSONObject("user_info")
                if (userInfo != null) {
                    val activeCons = userInfo.optString("active_cons", "0").toIntOrNull() ?: 0
                    val maxCons = userInfo.optString("max_connections", "1").toIntOrNull() ?: 1
                    if (maxCons > 0 && activeCons >= maxCons) {
                        return@withContext Pair(true, "Portal belegt: Verbindungslimit erreicht ($activeCons von maximal $maxCons Verbindung(en) aktiv).")
                    }
                }
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // ignore network issues during check
        }
        Pair(false, null)
    }

    suspend fun fetchAccountMetadata(
        serverUrl: String,
        username: String,
        password: String
    ): ParsedPlaylistMetadata? = withContext(Dispatchers.IO) {
        try {
            val url = buildPlayerApiUrl(serverUrl, username, password)
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                resp.body?.string() ?: ""
            }
            if (!body.contains("\"user_info\"")) return@withContext null
            val json = JSONObject(body)
            val userInfo = json.optJSONObject("user_info") ?: return@withContext null

            val rawExp = userInfo.optString("exp_date", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val rawStatus = userInfo.optString("status", "").takeIf { !it.equals("null", ignoreCase = true) }.orEmpty()
            val maxCons = listOf("max_connections", "max_conn", "allowed_connections", "max_online")
                .firstNotNullOfOrNull { key ->
                    userInfo.optString(key, "").trim().toIntOrNull()?.takeIf { it > 0 }
                        ?: userInfo.optInt(key, 0).takeIf { it > 0 }
                } ?: 0
            val activeCons = listOf("active_cons", "active_connections", "online_cons")
                .firstNotNullOfOrNull { key ->
                    userInfo.optString(key, "").trim().toIntOrNull()?.takeIf { it >= 0 }
                } ?: 0

            val parsedExp = PlaylistMetadataParser.parseApiExpiration(rawExp, rawStatus)
            val result = parsedExp.copy(
                maxConnections = maxCons.coerceAtLeast(0),
                activeConnections = activeCons.coerceAtLeast(0)
            )
            result.takeIf { it.hasAnyMetadata() }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    suspend fun fetchXtreamEpg(
        serverUrl: String,
        username: String,
        password: String,
        streamId: String,
        channelName: String = ""
    ): List<EpgProgram> = withContext(Dispatchers.IO) {
        val programs = mutableListOf<EpgProgram>()
        try {
            val baseUrl = cleanServerUrl(serverUrl)
            val url = "$baseUrl/player_api.php?username=$username&password=$password&action=get_simple_data_table&stream_id=$streamId"
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            val body = client.newCall(req).execute().use { resp ->
                resp.body?.string() ?: ""
            }

            if (body.contains("\"epg_listings\"")) {
                val json = JSONObject(body)
                val listings = json.optJSONArray("epg_listings")
                if (listings != null) {
                    for (i in 0 until listings.length()) {
                        val item = listings.optJSONObject(i) ?: continue
                        val title = item.optString("title", "").trim()
                        val desc = item.optString("description", "").trim()
                        val startSec = item.optLong("start_timestamp", 0L)
                        val endSec = item.optLong("stop_timestamp", 0L)
                        val epgId = item.optString("epg_id", streamId).ifBlank { streamId }

                        if (startSec > 0 && endSec > startSec && title.isNotBlank()) {
                            val startMs = startSec * 1000L
                            val endMs = endSec * 1000L
                            programs.add(
                                EpgProgram(
                                    id = "xtream_${streamId}_${startMs}",
                                    channelTvgId = epgId,
                                    channelName = channelName,
                                    title = title,
                                    description = desc,
                                    startTime = startMs,
                                    endTime = endMs,
                                    category = "Unterhaltung",
                                    genre = "Unterhaltung",
                                    sourceUrl = "$baseUrl/player_api.php?action=get_simple_data_table"
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Handle error safely without failing
        }
        programs
    }

    suspend fun fetchSeriesInfo(
        baseUrl: String,
        username: String,
        password: String,
        seriesId: String
    ): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = cleanServerUrl(baseUrl)
            val url = "$cleanUrl/player_api.php?username=$username&password=$password&action=get_series_info&series_id=$seriesId"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            val body = client.newCall(req).execute().use { resp ->
                resp.body?.string() ?: ""
            }
            if (body.isBlank() || body == "[]" || body == "{}") {
                return@withContext Result.failure(Exception("Empty series info"))
            }

            val json = JSONObject(body)
            val info = json.optJSONObject("info")
            val seriesTitle = info?.optString("name")?.takeIf { it.isNotBlank() } ?: "Series $seriesId"
            val seriesPlot = info?.optString("plot")?.takeIf { it.isNotBlank() }
            val seriesCover = info?.optString("cover")?.takeIf { it.isNotBlank() }
            var seriesBackdrop: String? = null
            val backdropArr = info?.optJSONArray("backdrop_path")
            if (backdropArr != null && backdropArr.length() > 0) {
                seriesBackdrop = backdropArr.optString(0).takeIf { it.isNotBlank() }
            }

            val (isDach, countryCode) = ContentClassifier.detectCountryAndDach(seriesTitle, "Serien")
            val items = mutableListOf<ChannelItem>()

            // 1. Parse season mapping if 'seasons' array is provided by server
            val seasonIdToNumber = mutableMapOf<String, Int>()
            val seasonsArr = json.optJSONArray("seasons")
            if (seasonsArr != null) {
                for (s in 0 until seasonsArr.length()) {
                    val sObj = seasonsArr.optJSONObject(s) ?: continue
                    val sId = sObj.optString("id", sObj.optString("season_id", "")).trim()
                    val sNum = sObj.optInt("season_number", sObj.optInt("season", s + 1))
                    if (sId.isNotBlank()) {
                        seasonIdToNumber[sId] = sNum
                    }
                }
            }

            fun parseEpisodeObj(epObj: JSONObject, fallbackSeason: Int, fallbackIdx: Int): ChannelItem? {
                val epId = epObj.optString("id").ifBlank {
                    epObj.optString("stream_id").ifBlank {
                        epObj.optString("episode_id").ifBlank {
                            val idInt = epObj.optInt("id", epObj.optInt("stream_id", epObj.optInt("episode_id", 0)))
                            if (idInt > 0) idInt.toString() else ""
                        }
                    }
                }.trim()
                if (epId.isBlank()) return null

                // Detect season from episode object first, then fallback
                val epSeasonInObj = epObj.optInt("season", epObj.optInt("season_num", epObj.optInt("season_number", 0)))
                val finalSeason = if (epSeasonInObj > 0) epSeasonInObj else fallbackSeason

                val epNum = epObj.optInt(
                    "episode_num",
                    epObj.optInt("episode", epObj.optInt("num", epObj.optInt("episode_number", fallbackIdx + 1)))
                )
                val rawTitle = epObj.optString("title").ifBlank {
                    epObj.optString("name").ifBlank { "Episode $epNum" }
                }
                val epTitle = rawTitle.trim()

                val rawExt = epObj.optString("container_extension").ifBlank {
                    epObj.optString("extension", "mp4")
                }.trim().removePrefix(".")
                val containerExt = if (rawExt.isNotBlank()) rawExt else "mp4"

                val streamUrl = "$cleanUrl/series/$username/$password/$epId.$containerExt"
                val epInfo = epObj.optJSONObject("info")
                val epDuration = epInfo?.optInt("duration_secs", 0) ?: epObj.optInt("duration_secs", 0)
                val epPlot = epInfo?.optString("plot")?.takeIf { it.isNotBlank() }
                    ?: epObj.optString("plot")?.takeIf { it.isNotBlank() }
                    ?: seriesPlot
                val epThumb = epInfo?.optString("movie_image")?.takeIf { it.isNotBlank() }
                    ?: epObj.optString("movie_image")?.takeIf { it.isNotBlank() }
                    ?: seriesCover

                return ChannelItem(
                    id = UUID.randomUUID().toString(),
                    playlistId = "",
                    name = epTitle,
                    streamUrl = streamUrl,
                    logoUrl = epThumb,
                    groupTitle = "Serien",
                    type = ContentType.SERIES,
                    seriesTitle = seriesTitle,
                    seasonNumber = finalSeason,
                    episodeNumber = epNum,
                    plot = epPlot,
                    durationSeconds = epDuration,
                    backdropUrl = seriesBackdrop,
                    posterUrl = seriesCover,
                    isDach = isDach,
                    countryCode = countryCode,
                    providerId = seriesId
                )
            }

            val episodesObj = json.optJSONObject("episodes")
            if (episodesObj != null) {
                val seasonKeys = episodesObj.keys()
                while (seasonKeys.hasNext()) {
                    val sKey = seasonKeys.next()
                    val sNum = seasonIdToNumber[sKey]
                        ?: sKey.toIntOrNull()
                        ?: Regex("""\d+""").find(sKey)?.value?.toIntOrNull()
                        ?: 1

                    val epArr = episodesObj.optJSONArray(sKey)
                    if (epArr != null) {
                        for (i in 0 until epArr.length()) {
                            val epObj = epArr.optJSONObject(i) ?: continue
                            val parsedItem = parseEpisodeObj(epObj, sNum, i)
                            if (parsedItem != null) {
                                items.add(parsedItem)
                            }
                        }
                    } else {
                        // In case episodesObj[sKey] is a single JSONObject
                        val singleEp = episodesObj.optJSONObject(sKey)
                        if (singleEp != null) {
                            val parsedItem = parseEpisodeObj(singleEp, sNum, 0)
                            if (parsedItem != null) {
                                items.add(parsedItem)
                            }
                        }
                    }
                }
            } else {
                // Some servers return episodes as a direct JSONArray
                val epArr = json.optJSONArray("episodes")
                if (epArr != null) {
                    for (i in 0 until epArr.length()) {
                        val nestedArr = epArr.optJSONArray(i)
                        if (nestedArr != null) {
                            val sNum = i + 1
                            for (j in 0 until nestedArr.length()) {
                                val epObj = nestedArr.optJSONObject(j) ?: continue
                                val parsedItem = parseEpisodeObj(epObj, sNum, j)
                                if (parsedItem != null) {
                                    items.add(parsedItem)
                                }
                            }
                        } else {
                            val epObj = epArr.optJSONObject(i) ?: continue
                            val parsedItem = parseEpisodeObj(epObj, 1, i)
                            if (parsedItem != null) {
                                items.add(parsedItem)
                            }
                        }
                    }
                }
            }

            Result.success(items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
