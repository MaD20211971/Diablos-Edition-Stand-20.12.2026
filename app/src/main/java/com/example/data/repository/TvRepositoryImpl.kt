package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.remote.HosterBrowserSniffer
import com.example.data.remote.KoolToApiClient
import com.example.data.remote.MegakinoClient
import com.example.data.remote.MhubBrowserChallengeCoordinator
import com.example.data.remote.NetworkStreamLogger
import com.example.data.remote.ResolvedPlayTarget
import com.example.data.remote.StreamValidationResult
import com.example.data.remote.StreamValidator
import com.example.data.remote.VodHosterDiagnostics
import com.example.data.remote.WebViewHosterSniffer
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.RecentlyWatchedItem
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.model.VodWatchProgress
import com.example.domain.repository.TvRepository
import com.example.player.KoolTvPlaybackEngine
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

private val Context.koolTvDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kool_tv_preferences_v2"
)

class TvRepositoryImpl(
    private val context: Context,
    apiClient: KoolToApiClient? = null,
    megakinoClient: MegakinoClient? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val hosterBrowserSniffer: HosterBrowserSniffer? = null,
    private val challengeCoordinator: MhubBrowserChallengeCoordinator = MhubBrowserChallengeCoordinator.sharedInstance
) : TvRepository {

    private val effectiveSniffer: HosterBrowserSniffer = hosterBrowserSniffer ?: WebViewHosterSniffer(
        context = context.applicationContext,
        challengeCoordinator = challengeCoordinator
    )

    private val apiClient: KoolToApiClient = apiClient ?: KoolToApiClient(
        ioDispatcher = ioDispatcher,
        hosterBrowserSniffer = effectiveSniffer
    )

    private val megakinoClient: MegakinoClient = megakinoClient ?: MegakinoClient(
        ioDispatcher = ioDispatcher
    )

    init {
        KoolTvPlaybackEngine.vodCandidateUnwrapper = { candidate ->
            this.apiClient.probeOrUnwrapStream(candidate)
        }
    }

    private object Keys {
        val FAVORITE_CHANNELS = stringSetPreferencesKey("favorite_channel_ids")
        val FAVORITE_MOVIES = stringSetPreferencesKey("favorite_movie_ids")
        val FAVORITE_SERIES = stringSetPreferencesKey("favorite_series_ids")
        val ACTIVE_CHANNEL = stringPreferencesKey("active_channel_id")
        val PREFERRED_PLAYER = stringPreferencesKey("preferred_player_engine")
        val SELECTED_LIVE_GROUP = stringPreferencesKey("selected_live_group")
        val CUSTOM_LIVE_GROUPS = stringSetPreferencesKey("custom_live_groups")
        val BACKGROUND_PLAYBACK_ENABLED = booleanPreferencesKey("background_playback_enabled")
        val INSTALLATION_PIN_UNLOCKED = booleanPreferencesKey("installation_pin_unlocked")
        val CACHE_SIZE_LIMIT_MB = intPreferencesKey("cache_size_limit_mb")
        val STORAGE_CACHE_TREE_URI = stringPreferencesKey("storage_cache_tree_uri")
        val STORAGE_PERMISSION_PROMPT_SEEN = booleanPreferencesKey("storage_permission_prompt_seen")
        val LAST_PLAYED_CHANNEL_JSON = stringPreferencesKey("last_played_channel_json")
        val RECENTLY_WATCHED_JSON = stringPreferencesKey("recently_watched_items_json")
        val VOD_WATCH_PROGRESS_JSON = stringPreferencesKey("vod_watch_progress_json")
        val LIVE_TV_BASE_URL = stringPreferencesKey("live_tv_base_url")
    }

    private val safePreferencesFlow: Flow<Preferences> = context.koolTvDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    @Volatile
    private var liveTvBaseUrlSynced: Boolean = false

    private val hosterLatencyScoreMs = ConcurrentHashMap<String, Long>()

    override val favoriteChannelIds: Flow<Set<String>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.FAVORITE_CHANNELS] ?: emptySet() }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val favoriteMovieIds: Flow<Set<String>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.FAVORITE_MOVIES] ?: emptySet() }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val favoriteSeriesIds: Flow<Set<String>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.FAVORITE_SERIES] ?: emptySet() }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val activeChannelId: Flow<String> = safePreferencesFlow
        .map { prefs -> prefs[Keys.ACTIVE_CHANNEL] ?: "" }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val preferredPlayerEngine: Flow<PlayerEngine> = safePreferencesFlow
        .map { prefs -> prefs[Keys.PREFERRED_PLAYER] }
        .distinctUntilChanged()
        .map { raw ->
            PlayerEngine.entries.firstOrNull { it.name == raw } ?: PlayerEngine.NEXUS_PLAYER
        }
        .flowOn(ioDispatcher)

    override val selectedLiveGroup: Flow<String> = safePreferencesFlow
        .map { prefs -> prefs[Keys.SELECTED_LIVE_GROUP] ?: "Germany" }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val customLiveGroups: Flow<Set<String>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.CUSTOM_LIVE_GROUPS] ?: emptySet() }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val backgroundPlaybackEnabled: Flow<Boolean> = safePreferencesFlow
        .map { prefs -> prefs[Keys.BACKGROUND_PLAYBACK_ENABLED] ?: true }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val installationPinUnlocked: Flow<Boolean> = safePreferencesFlow
        .map { prefs -> prefs[Keys.INSTALLATION_PIN_UNLOCKED] ?: false }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val cacheSizeLimitMb: Flow<Int> = safePreferencesFlow
        .map { prefs -> prefs[Keys.CACHE_SIZE_LIMIT_MB] ?: com.example.player.LiveBufferProfile.DEFAULT_CACHE_LIMIT_MB }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val storageCacheTreeUri: Flow<String?> = safePreferencesFlow
        .map { prefs -> prefs[Keys.STORAGE_CACHE_TREE_URI]?.takeIf { it.isNotBlank() } }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val storagePermissionPromptSeen: Flow<Boolean> = safePreferencesFlow
        .map { prefs -> prefs[Keys.STORAGE_PERMISSION_PROMPT_SEEN] ?: false }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override val lastPlayedLiveChannel: Flow<TvChannel?> = safePreferencesFlow
        .map { prefs -> prefs[Keys.LAST_PLAYED_CHANNEL_JSON] }
        .distinctUntilChanged()
        .map { raw -> raw?.let(::deserializeTvChannel) }
        .flowOn(ioDispatcher)

    override val recentlyWatchedItems: Flow<List<RecentlyWatchedItem>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.RECENTLY_WATCHED_JSON] }
        .distinctUntilChanged()
        .map { raw -> raw?.let(::deserializeRecentlyWatchedList) ?: emptyList() }
        .flowOn(ioDispatcher)

    override val vodWatchProgress: Flow<List<VodWatchProgress>> = safePreferencesFlow
        .map { prefs -> prefs[Keys.VOD_WATCH_PROGRESS_JSON] }
        .distinctUntilChanged()
        .map { raw -> raw?.let(::deserializeVodWatchProgressList) ?: emptyList() }
        .flowOn(ioDispatcher)

    override val liveTvBaseUrl: Flow<String> = safePreferencesFlow
        .map { prefs -> prefs[Keys.LIVE_TV_BASE_URL] }
        .distinctUntilChanged()
        .map { raw ->
            val stored = raw?.let(KoolToApiClient::normalizeLiveTvBaseUrl)
            val customOverride = stored?.takeUnless {
                it.equals(KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL, ignoreCase = true)
            }
            this.apiClient.setCustomPrimaryLiveHost(customOverride, resetPreferredHost = false)
            liveTvBaseUrlSynced = true
            stored ?: KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL
        }
        .flowOn(ioDispatcher)

    private suspend fun syncLiveTvBaseUrlFromStore() {
        if (liveTvBaseUrlSynced) return
        val stored = runCatching {
            safePreferencesFlow
                .first()[Keys.LIVE_TV_BASE_URL]
                ?.let(KoolToApiClient::normalizeLiveTvBaseUrl)
        }.getOrNull()
        val customOverride = stored?.takeUnless {
            it.equals(KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL, ignoreCase = true)
        }
        apiClient.setCustomPrimaryLiveHost(customOverride, resetPreferredHost = false)
        liveTvBaseUrlSynced = true
    }

    override suspend fun getMovieGenres(): List<VodGenreFilter> = withContext(defaultDispatcher) {
        megakinoClient.getMovieGenres()
    }

    override suspend fun getSeriesGenres(): List<VodGenreFilter> = withContext(defaultDispatcher) {
        megakinoClient.getSeriesGenres()
    }

    override suspend fun fetchLiveChannels(
        group: String?,
        searchQuery: String,
        cursor: String?
    ): Result<KoolPagedResult<TvChannel>> = withContext(ioDispatcher) {
        runCatching {
            syncLiveTvBaseUrlFromStore()
            apiClient.fetchLiveTvCatalog(
                group = group?.takeIf { it.isNotBlank() },
                searchQuery = searchQuery,
                cursor = cursor
            )
        }
    }

    override suspend fun fetchMovies(
        sortOption: VodSortOption,
        genreKey: String?,
        searchQuery: String,
        cursor: String?
    ): Result<KoolPagedResult<VodMovie>> = withContext(ioDispatcher) {
        runCatching {
            megakinoClient.fetchMoviesCatalog(
                sortOption = sortOption,
                genreKey = genreKey,
                searchQuery = searchQuery,
                cursor = cursor
            )
        }
    }

    override suspend fun fetchSeries(
        sortOption: VodSortOption,
        genreKey: String?,
        searchQuery: String,
        cursor: String?
    ): Result<KoolPagedResult<VodSeries>> = withContext(ioDispatcher) {
        runCatching {
            megakinoClient.fetchSeriesCatalog(
                sortOption = sortOption,
                genreKey = genreKey,
                searchQuery = searchQuery,
                cursor = cursor
            )
        }
    }

    override suspend fun fetchMovieDetails(movie: VodMovie): Result<VodMovie> = withContext(ioDispatcher) {
        runCatching {
            megakinoClient.fetchMovieDetails(movie)
        }
    }

    override suspend fun fetchSeriesDetails(series: VodSeries): Result<VodSeries> = withContext(ioDispatcher) {
        runCatching {
            megakinoClient.fetchSeriesDetails(series)
        }
    }

    override suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>> = withContext(ioDispatcher) {
        runCatching {
            if (movie.preloadedSources.isNotEmpty()) {
                movie.preloadedSources
            } else {
                megakinoClient.fetchMovieSources(movie)
            }
        }
    }

    override suspend fun fetchEpisodeSources(
        series: VodSeries,
        season: Int,
        episode: Int
    ): Result<List<StreamSource>> = withContext(ioDispatcher) {
        runCatching {
            megakinoClient.fetchEpisodeSources(series, season, episode)
        }
    }

    override suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream> =
        withContext(ioDispatcher) {
            runCatching {
                syncLiveTvBaseUrlFromStore()
                val target = apiClient.resolvePlayUrl(channel.playUrl)
                val headers = target.headers.ifEmpty {
                    mapOf("User-Agent" to "MediaHubMX/2")
                }
                NetworkStreamLogger.logResolvedUrlBeforeValidation(
                    stage = "TvRepository.LiveChannel",
                    finalResolvedUrl = target.url,
                    sourceUrl = channel.playUrl,
                    headers = headers
                )
                val validation = apiClient.streamValidator.validateStreamHeaders(
                    url = target.url,
                    headers = headers,
                    allowHtmlBody = false,
                    useRecentCache = true
                )
                val (validatedUrl, validatedIsHls, validatedContentType) = when (validation) {
                    is StreamValidationResult.Valid -> Triple(
                        validation.finalUrl,
                        validation.isHls,
                        validation.contentType
                    )
                    is StreamValidationResult.Invalid -> {
                        throw IOException("Live-Stream nicht abspielbar (${validation.reason})")
                    }
                }
                PlayableStream(
                    id = channel.id,
                    title = channel.name,
                    subtitle = channel.group.ifBlank { "LiveTV" },
                    streamUrl = validatedUrl,
                    headers = headers,
                    mimeType = if (validatedIsHls) {
                        StreamValidator.HLS_MIME_TYPE
                    } else {
                        StreamValidator.inferMimeType(validatedUrl, validatedContentType)
                    },
                    badgeText = channel.formattedChannelNumber,
                    resolution = target.quality ?: if (validatedIsHls) "LIVE HLS" else "LIVE HD",
                    isLive = true,
                    accentColorHex = channel.accentColorHex
                )
            }
        }

    override suspend fun resolveMovieStream(
        movie: VodMovie,
        preferredSourceUrl: String?,
        preloadedSources: List<StreamSource>?,
        excludedSourceUrls: Set<String>
    ): Result<PlayableStream> = withContext(ioDispatcher) {
        runCatching {
            val suppliedSources = (preloadedSources.orEmpty() + movie.preloadedSources)
                .distinctBy { it.url }
            val enriched = if (suppliedSources.isEmpty()) {
                megakinoClient.fetchMovieDetails(movie)
            } else {
                movie
            }
            val rawSources = if (suppliedSources.isNotEmpty()) {
                suppliedSources
            } else {
                enriched.preloadedSources.ifEmpty { megakinoClient.fetchMovieSources(enriched) }
            }
            if (rawSources.isEmpty()) {
                throw IOException("Keine abspielbaren Streams für \"${enriched.title}\" gefunden")
            }

            val remaining = if (excludedSourceUrls.isEmpty()) {
                rawSources
            } else {
                rawSources.filterNot { excludedSourceUrls.contains(it.url) }.ifEmpty {
                    throw IOException("Alle gefundenen Stream-Server für \"${enriched.title}\" schlugen fehl")
                }
            }

            val orderedCandidates = prioritizeSources(remaining, preferredSourceUrl)
            val (chosenSource, resolvedTarget) = resolveFirstWorkingSource(
                candidates = orderedCandidates,
                hasExplicitPreferredSource = !preferredSourceUrl.isNullOrBlank()
            )

            val mergedSubtitles = (resolvedTarget.subtitles + chosenSource.subtitles)
                .filter { it.url.isNotBlank() }
                .distinctBy { it.url }

            val subtitle = buildString {
                if (enriched.releaseYear > 0) append("${enriched.releaseYear}")
                if (enriched.genres.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append(enriched.genres.take(2).joinToString(", "))
                }
                if (chosenSource.name.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(chosenSource.name)
                }
            }.ifBlank { "Film" }

            val resolvedMime = if (resolvedTarget.isHls) {
                StreamValidator.HLS_MIME_TYPE
            } else {
                StreamValidator.inferMimeType(resolvedTarget.url)
            }

            PlayableStream(
                id = enriched.id,
                title = enriched.title,
                subtitle = subtitle,
                streamUrl = resolvedTarget.url,
                headers = resolvedTarget.headers,
                mimeType = resolvedMime,
                badgeText = "FILM",
                resolution = resolvedTarget.quality ?: chosenSource.tag ?: "HD",
                isLive = false,
                accentColorHex = enriched.accentColorHex,
                sources = rawSources,
                activeSourceUrl = chosenSource.url,
                subtitles = mergedSubtitles
            )
        }
    }

    override suspend fun resolveEpisodeStream(
        series: VodSeries,
        season: Int,
        episode: Int,
        episodeTitle: String,
        preferredSourceUrl: String?,
        preloadedSources: List<StreamSource>?,
        excludedSourceUrls: Set<String>
    ): Result<PlayableStream> = withContext(ioDispatcher) {
        runCatching {
            val rawSources = if (!preloadedSources.isNullOrEmpty()) {
                preloadedSources
            } else {
                megakinoClient.fetchEpisodeSources(series, season, episode)
            }
            val code = String.format(Locale.GERMAN, "S%02dE%02d", season, episode)
            if (rawSources.isEmpty()) {
                throw IOException("Keine abspielbaren Streams für ${series.title} ($code) gefunden")
            }

            val remaining = if (excludedSourceUrls.isEmpty()) {
                rawSources
            } else {
                rawSources.filterNot { excludedSourceUrls.contains(it.url) }.ifEmpty {
                    throw IOException("Alle gefundenen Stream-Server für ${series.title} ($code) schlugen fehl")
                }
            }

            val orderedCandidates = prioritizeSources(remaining, preferredSourceUrl)
            val (chosenSource, resolvedTarget) = resolveFirstWorkingSource(
                candidates = orderedCandidates,
                hasExplicitPreferredSource = !preferredSourceUrl.isNullOrBlank()
            )

            val mergedSubtitles = (resolvedTarget.subtitles + chosenSource.subtitles)
                .filter { it.url.isNotBlank() }
                .distinctBy { it.url }

            val resolvedMime = if (resolvedTarget.isHls) {
                StreamValidator.HLS_MIME_TYPE
            } else {
                StreamValidator.inferMimeType(resolvedTarget.url)
            }

            PlayableStream(
                id = "${series.id}_s${season}_e$episode",
                title = "${series.title} ($code)",
                subtitle = "$episodeTitle • ${chosenSource.name}",
                streamUrl = resolvedTarget.url,
                headers = resolvedTarget.headers,
                mimeType = resolvedMime,
                badgeText = "SERIE",
                resolution = resolvedTarget.quality ?: chosenSource.tag ?: "HD",
                isLive = false,
                accentColorHex = series.accentColorHex,
                sources = rawSources,
                activeSourceUrl = chosenSource.url,
                subtitles = mergedSubtitles
            )
        }
    }

    private fun prioritizeSources(
        sources: List<StreamSource>,
        preferredSourceUrl: String?
    ): List<StreamSource> {
        if (preferredSourceUrl.isNullOrBlank()) return sources
        val preferred = sources.firstOrNull { it.url == preferredSourceUrl } ?: return sources
        return listOf(preferred) + sources.filterNot { it.url == preferredSourceUrl }
    }

    private suspend fun resolveFirstWorkingSource(
        candidates: List<StreamSource>,
        hasExplicitPreferredSource: Boolean = false
    ): Pair<StreamSource, ResolvedPlayTarget> {
        var lastError: Throwable? = null
        val boundedCandidates = candidates.distinctBy { it.url }.take(24)
        val remainingRaw = if (hasExplicitPreferredSource && boundedCandidates.isNotEmpty()) {
            val preferred = boundedCandidates.first()
            val preferredOutcome = withTimeoutOrNull(14_000L) {
                probeSingleCandidate(preferred)
            } ?: (null to IOException("Zeitüberschreitung beim Stream-Check (${VodHosterDiagnostics.deriveHosterLabel(preferred.url, preferred.name)})"))
            preferredOutcome.first?.let { return it }
            preferredOutcome.second?.let { lastError = it }
            boundedCandidates.drop(1)
        } else {
            boundedCandidates
        }

        // Prioritize hosters that already succeeded fast during this session
        val remainingCandidates = remainingRaw.sortedBy { source ->
            val key = VodHosterDiagnostics.deriveHosterLabel(source.url, source.name)
            hosterLatencyScoreMs[key] ?: 5_000L
        }

        for (batch in remainingCandidates.chunked(4)) {
            val winner = raceBatchForFirstWorkingSource(batch)
            if (winner.first != null) {
                return winner.first!!
            }
            winner.second?.let { err -> lastError = err }
        }
        val triedHosters = boundedCandidates
            .map { VodHosterDiagnostics.deriveHosterLabel(it.url, it.name) }
            .distinct()
            .take(5)
            .joinToString(", ")
        val suffix = if (triedHosters.isNotEmpty()) " [$triedHosters]" else ""
        throw lastError ?: IOException("Keiner der ${boundedCandidates.size} gefundenen Stream-Server$suffix lieferte einen abspielbaren Stream")
    }

    /**
     * Races a batch of mirror sources concurrently and returns IMMEDIATELY as soon as the
     * first valid playable target resolves, cancelling all remaining slow/hanging probes.
     */
    private suspend fun raceBatchForFirstWorkingSource(
        batch: List<StreamSource>
    ): Pair<Pair<StreamSource, ResolvedPlayTarget>?, Throwable?> = coroutineScope {
        if (batch.isEmpty()) return@coroutineScope null to null
        val resultsChannel = Channel<Pair<Pair<StreamSource, ResolvedPlayTarget>?, Throwable?>>(batch.size)
        for (source in batch) {
            launch {
                val outcome = withTimeoutOrNull(14_000L) {
                    probeSingleCandidate(source)
                } ?: (null to IOException("Zeitüberschreitung beim Stream-Check (${VodHosterDiagnostics.deriveHosterLabel(source.url, source.name)})"))
                resultsChannel.trySend(outcome)
            }
        }
        var firstError: Throwable? = null
        var resolved: Pair<StreamSource, ResolvedPlayTarget>? = null
        repeat(batch.size) {
            val outcome = resultsChannel.receive()
            if (outcome.first != null) {
                resolved = outcome.first
                coroutineContext.cancelChildren()
                resultsChannel.close()
                return@coroutineScope resolved to null
            }
            if (firstError == null && outcome.second != null) {
                firstError = outcome.second
            }
        }
        resultsChannel.close()
        null to firstError
    }

    private suspend fun probeSingleCandidate(
        source: StreamSource
    ): Pair<Pair<StreamSource, ResolvedPlayTarget>?, Throwable?> {
        val hosterKey = VodHosterDiagnostics.deriveHosterLabel(source.url, source.name)
        val startedAt = System.currentTimeMillis()
        return runCatching {
            NetworkStreamLogger.logResolvedUrlBeforeValidation(
                stage = "TvRepository.MegakinoHoster",
                finalResolvedUrl = source.url,
                headers = source.headers
            )
            val verified = apiClient.probeOrUnwrapStream(source)
            if (verified != null && verified.url.isNotBlank()) {
                val elapsed = (System.currentTimeMillis() - startedAt).coerceIn(50L, 12_000L)
                hosterLatencyScoreMs[hosterKey] = elapsed
                val combinedSubs = (verified.subtitles + source.subtitles).distinctBy { it.url }
                source to verified.copy(subtitles = combinedSubs)
            } else {
                hosterLatencyScoreMs[hosterKey] = 20_000L
                null
            }
        }.fold(
            onSuccess = { it to null },
            onFailure = { err ->
                if (err is CancellationException) throw err
                hosterLatencyScoreMs[hosterKey] = 25_000L
                null to err
            }
        )
    }

    override suspend fun clearVodCatalogCache() {
        megakinoClient.resetCache()
    }

    override suspend fun scanKoolToPortal(
        liveGroup: String?,
        movieSort: VodSortOption,
        seriesSort: VodSortOption
    ): Result<KoolScanReport> = withContext(ioDispatcher) {
        runCatching {
            syncLiveTvBaseUrlFromStore()
            megakinoClient.resetCache()
            val startNs = System.nanoTime()
            coroutineScope {
                val liveDeferred = async {
                    val normalizedGroup = liveGroup?.takeIf { it.isNotBlank() }
                    val allLive = ArrayList<TvChannel>(512)
                    val seenIds = HashSet<String>(512)
                    val visitedCursors = HashSet<String>()
                    var cursor: String? = null
                    var pages = 0
                    while (pages < 100) {
                        val page = apiClient.fetchLiveTvCatalog(group = normalizedGroup, cursor = cursor)
                        var added = 0
                        for (ch in page.items) {
                            if (seenIds.add(ch.id)) {
                                allLive.add(ch.copy(number = allLive.size + 1))
                                added++
                            }
                        }
                        pages++
                        val next = page.nextCursor?.takeIf { it.isNotBlank() } ?: break
                        if (added == 0 || !visitedCursors.add(next)) break
                        cursor = next
                    }
                    allLive
                }
                val movieDeferred = async {
                    megakinoClient.fetchMoviesCatalog(sortOption = movieSort, forceRefresh = true)
                }
                val seriesDeferred = async {
                    megakinoClient.fetchSeriesCatalog(sortOption = seriesSort, forceRefresh = true)
                }

                val allLiveChannels = liveDeferred.await()
                val movieRes = movieDeferred.await()
                val seriesRes = seriesDeferred.await()
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

                KoolScanReport(
                    scannedEndpoint = megakinoClient.baseUrl,
                    httpStatusCode = 200,
                    responseTimeMs = elapsedMs,
                    liveTvDiscovered = allLiveChannels.size,
                    moviesDiscovered = movieRes.items.size,
                    seriesDiscovered = seriesRes.items.size,
                    statusDetail = "LiveTV & megakino28.com aktiv • ${liveGroup?.ifBlank { "Alle Länder" } ?: "Alle Länder"}",
                    isScanning = false,
                    errorMessage = null
                )
            }
        }
    }

    override suspend fun toggleFavoriteChannel(channelId: String): Result<Boolean> =
        toggleSetPreference(Keys.FAVORITE_CHANNELS, channelId)

    override suspend fun toggleFavoriteMovie(movieId: String): Result<Boolean> =
        toggleSetPreference(Keys.FAVORITE_MOVIES, movieId)

    override suspend fun toggleFavoriteSeries(seriesId: String): Result<Boolean> =
        toggleSetPreference(Keys.FAVORITE_SERIES, seriesId)

    private suspend fun toggleSetPreference(
        key: Preferences.Key<Set<String>>,
        itemId: String
    ): Result<Boolean> = withContext(ioDispatcher) {
        runCatching {
            var isNowIncluded = false
            context.koolTvDataStore.edit { prefs ->
                val current = prefs[key] ?: emptySet()
                val updated = current.toMutableSet()
                isNowIncluded = if (updated.contains(itemId)) {
                    updated.remove(itemId)
                    false
                } else {
                    updated.add(itemId)
                    true
                }
                prefs[key] = updated
            }
            isNowIncluded
        }
    }

    override suspend fun setActiveChannel(channelId: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.ACTIVE_CHANNEL] = channelId
                }
                Unit
            }
        }

    override suspend fun setPreferredPlayerEngine(engine: PlayerEngine): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.PREFERRED_PLAYER] = engine.name
                }
                Unit
            }
        }

    override suspend fun setSelectedLiveGroup(group: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.SELECTED_LIVE_GROUP] = group
                }
                Unit
            }
        }

    override suspend fun addCustomLiveGroup(group: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val cleaned = group.trim()
                if (cleaned.isNotEmpty()) {
                    context.koolTvDataStore.edit { prefs ->
                        val current = prefs[Keys.CUSTOM_LIVE_GROUPS] ?: emptySet()
                        if (current.none { it.equals(cleaned, ignoreCase = true) }) {
                            prefs[Keys.CUSTOM_LIVE_GROUPS] = current + cleaned
                        }
                    }
                }
                Unit
            }
        }

    override suspend fun removeCustomLiveGroup(group: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    val current = prefs[Keys.CUSTOM_LIVE_GROUPS] ?: emptySet()
                    prefs[Keys.CUSTOM_LIVE_GROUPS] = current.filterNot { it.equals(group, ignoreCase = true) }.toSet()
                    if (prefs[Keys.SELECTED_LIVE_GROUP].equals(group, ignoreCase = true)) {
                        prefs[Keys.SELECTED_LIVE_GROUP] = "Germany"
                    }
                }
                Unit
            }
        }

    override suspend fun setBackgroundPlaybackEnabled(enabled: Boolean): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.BACKGROUND_PLAYBACK_ENABLED] = enabled
                }
                Unit
            }
        }

    override suspend fun setInstallationPinUnlocked(unlocked: Boolean): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.INSTALLATION_PIN_UNLOCKED] = unlocked
                }
                Unit
            }
        }

    override suspend fun setCacheSizeLimitMb(limitMb: Int): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.CACHE_SIZE_LIMIT_MB] = limitMb.coerceIn(0, 512)
                }
                Unit
            }
        }

    override suspend fun setStorageCacheTreeUri(uriString: String?): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    if (uriString.isNullOrBlank()) {
                        prefs.remove(Keys.STORAGE_CACHE_TREE_URI)
                    } else {
                        prefs[Keys.STORAGE_CACHE_TREE_URI] = uriString
                    }
                }
                Unit
            }
        }

    override suspend fun setStoragePermissionPromptSeen(seen: Boolean): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.STORAGE_PERMISSION_PROMPT_SEEN] = seen
                }
                Unit
            }
        }

    override suspend fun saveLastPlayedLiveChannel(channel: TvChannel): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val encoded = serializeTvChannel(channel)
                context.koolTvDataStore.edit { prefs ->
                    prefs[Keys.ACTIVE_CHANNEL] = channel.id
                    prefs[Keys.LAST_PLAYED_CHANNEL_JSON] = encoded
                }
                Unit
            }
        }

    override suspend fun recordRecentlyWatchedItem(item: RecentlyWatchedItem): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    val existing = prefs[Keys.RECENTLY_WATCHED_JSON]
                        ?.let(::deserializeRecentlyWatchedList)
                        .orEmpty()
                    val updated = buildList {
                        add(item)
                        for (entry in existing) {
                            if (entry.historyKey != item.historyKey) {
                                add(entry)
                            }
                            if (size >= RecentlyWatchedItem.MAX_HISTORY_ITEMS) break
                        }
                    }
                    prefs[Keys.RECENTLY_WATCHED_JSON] = serializeRecentlyWatchedList(updated)
                }
                Unit
            }
        }

    override suspend fun saveVodWatchProgress(progress: VodWatchProgress): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    val existing = prefs[Keys.VOD_WATCH_PROGRESS_JSON]
                        ?.let(::deserializeVodWatchProgressList)
                        .orEmpty()
                    val updated = buildList {
                        add(progress)
                        for (entry in existing) {
                            if (entry.progressKey != progress.progressKey) {
                                add(entry)
                            }
                            if (size >= VodWatchProgress.MAX_STORED_ENTRIES) break
                        }
                    }
                    prefs[Keys.VOD_WATCH_PROGRESS_JSON] = serializeVodWatchProgressList(updated)
                }
                Unit
            }
        }

    override suspend fun removeVodWatchProgress(progressKey: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                context.koolTvDataStore.edit { prefs ->
                    val existing = prefs[Keys.VOD_WATCH_PROGRESS_JSON]
                        ?.let(::deserializeVodWatchProgressList)
                        .orEmpty()
                    val updated = existing.filterNot { it.progressKey == progressKey }
                    prefs[Keys.VOD_WATCH_PROGRESS_JSON] = serializeVodWatchProgressList(updated)
                }
                Unit
            }
        }

    override suspend fun setLiveTvBaseUrl(url: String?): Result<String> =
        withContext(ioDispatcher) {
            runCatching {
                val trimmed = url?.trim().orEmpty()
                if (trimmed.isEmpty()) {
                    context.koolTvDataStore.edit { prefs ->
                        prefs.remove(Keys.LIVE_TV_BASE_URL)
                    }
                    apiClient.setCustomPrimaryLiveHost(null, resetPreferredHost = true)
                    return@runCatching KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL
                }
                val normalized = KoolToApiClient.normalizeLiveTvBaseUrl(trimmed)
                    ?: throw IllegalArgumentException(
                        "Ungültige LiveTV-URL. Bitte gib eine gültige http:// oder https:// Adresse ein."
                    )
                val isDefault = normalized.equals(
                    KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL,
                    ignoreCase = true
                )
                context.koolTvDataStore.edit { prefs ->
                    if (isDefault) {
                        prefs.remove(Keys.LIVE_TV_BASE_URL)
                    } else {
                        prefs[Keys.LIVE_TV_BASE_URL] = normalized
                    }
                }
                apiClient.setCustomPrimaryLiveHost(
                    rawUrl = if (isDefault) null else normalized,
                    resetPreferredHost = true
                )
                liveTvBaseUrlSynced = true
                if (isDefault) KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL else normalized
            }
        }

    internal companion object {
        internal fun serializeTvChannel(channel: TvChannel): String {
            return serializeTvChannelObject(channel).toString()
        }

        private fun serializeTvChannelObject(channel: TvChannel): JSONObject {
            return JSONObject().apply {
                put("id", channel.id)
                put("number", channel.number)
                put("name", channel.name)
                put("shortCode", channel.shortCode)
                put("group", channel.group)
                put("logoUrl", channel.logoUrl)
                put("playUrl", channel.playUrl)
                put("accentColorHex", channel.accentColorHex)
            }
        }

        internal fun deserializeTvChannel(raw: String): TvChannel? {
            if (raw.isBlank()) return null
            return runCatching {
                deserializeTvChannelObject(JSONObject(raw))
            }.getOrNull()
        }

        private fun deserializeTvChannelObject(obj: JSONObject): TvChannel? {
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            val playUrl = obj.optString("playUrl", "").trim()
            if (id.isEmpty() || name.isEmpty() || playUrl.isEmpty()) return null
            return TvChannel(
                id = id,
                number = obj.optInt("number", 1),
                name = name,
                shortCode = obj.optString("shortCode", "TV"),
                group = obj.optString("group", "LiveTV"),
                logoUrl = obj.optString("logoUrl", ""),
                playUrl = playUrl,
                accentColorHex = obj.optLong("accentColorHex", 0xFF00E5FFL),
                programs = emptyList()
            )
        }

        private fun serializeVodMovieObject(movie: VodMovie): JSONObject {
            val idsObj = JSONObject()
            for ((k, v) in movie.ids) {
                if (k.isNotBlank() && v.isNotBlank()) idsObj.put(k, v)
            }
            val genresArr = JSONArray()
            for (g in movie.genres) {
                genresArr.put(g)
            }
            return JSONObject().apply {
                put("id", movie.id)
                put("ids", idsObj)
                put("title", movie.title)
                put("originalTitle", movie.originalTitle)
                put("releaseDate", movie.releaseDate)
                put("releaseYear", movie.releaseYear)
                put("runtimeMinutes", movie.runtimeMinutes)
                put("rating", movie.rating)
                put("genres", genresArr)
                put("description", movie.description)
                put("posterUrl", movie.posterUrl)
                put("backdropUrl", movie.backdropUrl)
                put("director", movie.director)
                put("cast", movie.cast)
                put("accentColorHex", movie.accentColorHex)
                put("isFavorite", movie.isFavorite)
            }
        }

        private fun deserializeVodMovieObject(obj: JSONObject): VodMovie? {
            val id = obj.optString("id", "").trim()
            val title = obj.optString("title", "").trim()
            if (id.isEmpty() || title.isEmpty()) return null
            val idsObj = obj.optJSONObject("ids")
            val ids = buildMap {
                if (idsObj != null) {
                    val keys = idsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = idsObj.optString(key, "").trim()
                        if (key.isNotBlank() && value.isNotBlank()) put(key, value)
                    }
                }
            }
            val genresArr = obj.optJSONArray("genres")
            val genres = buildList {
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        val g = genresArr.optString(i, "").trim()
                        if (g.isNotEmpty()) add(g)
                    }
                }
            }
            return VodMovie(
                id = id,
                ids = ids,
                title = title,
                originalTitle = obj.optString("originalTitle", title),
                releaseDate = obj.optString("releaseDate", ""),
                releaseYear = obj.optInt("releaseYear", 0),
                runtimeMinutes = obj.optInt("runtimeMinutes", 0),
                rating = obj.optString("rating", ""),
                genres = genres,
                description = obj.optString("description", ""),
                posterUrl = obj.optString("posterUrl", ""),
                backdropUrl = obj.optString("backdropUrl", ""),
                director = obj.optString("director", ""),
                cast = obj.optString("cast", ""),
                accentColorHex = obj.optLong("accentColorHex", 0xFF00E5FFL),
                isFavorite = obj.optBoolean("isFavorite", false)
            )
        }

        internal fun serializeRecentlyWatchedList(items: List<RecentlyWatchedItem>): String {
            val arr = JSONArray()
            for (item in items.take(RecentlyWatchedItem.MAX_HISTORY_ITEMS)) {
                val entryObj = JSONObject().apply {
                    put("watchedAtEpochMs", item.watchedAtEpochMs)
                    when (item) {
                        is RecentlyWatchedItem.LiveChannelEntry -> {
                            put("type", "channel")
                            put("channel", serializeTvChannelObject(item.channel))
                        }
                        is RecentlyWatchedItem.MovieEntry -> {
                            put("type", "movie")
                            put("preferredSourceUrl", item.preferredSourceUrl ?: "")
                            put("movie", serializeVodMovieObject(item.movie))
                        }
                    }
                }
                arr.put(entryObj)
            }
            return arr.toString()
        }

        internal fun deserializeRecentlyWatchedList(raw: String): List<RecentlyWatchedItem> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                val out = ArrayList<RecentlyWatchedItem>(arr.length().coerceAtMost(RecentlyWatchedItem.MAX_HISTORY_ITEMS))
                val seenKeys = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val watchedAt = obj.optLong("watchedAtEpochMs", 0L)
                    val parsed: RecentlyWatchedItem? = when (obj.optString("type", "")) {
                        "channel" -> obj.optJSONObject("channel")
                            ?.let(::deserializeTvChannelObject)
                            ?.let { ch -> RecentlyWatchedItem.LiveChannelEntry(ch, watchedAt) }
                        "movie" -> obj.optJSONObject("movie")
                            ?.let(::deserializeVodMovieObject)
                            ?.let { mov ->
                                RecentlyWatchedItem.MovieEntry(
                                    movie = mov,
                                    preferredSourceUrl = obj.optString("preferredSourceUrl", "").ifBlank { null },
                                    watchedAtEpochMs = watchedAt
                                )
                            }
                        else -> null
                    }
                    if (parsed != null && seenKeys.add(parsed.historyKey)) {
                        out.add(parsed)
                        if (out.size >= RecentlyWatchedItem.MAX_HISTORY_ITEMS) break
                    }
                }
                out
            }.getOrDefault(emptyList())
        }

        private fun serializeVodSeriesObject(series: VodSeries): JSONObject {
            val idsObj = JSONObject()
            for ((k, v) in series.ids) {
                if (k.isNotBlank() && v.isNotBlank()) idsObj.put(k, v)
            }
            val genresArr = JSONArray()
            for (g in series.genres) {
                genresArr.put(g)
            }
            return JSONObject().apply {
                put("id", series.id)
                put("ids", idsObj)
                put("title", series.title)
                put("originalTitle", series.originalTitle)
                put("releaseDate", series.releaseDate)
                put("rating", series.rating)
                put("genres", genresArr)
                put("description", series.description)
                put("posterUrl", series.posterUrl)
                put("backdropUrl", series.backdropUrl)
                put("accentColorHex", series.accentColorHex)
                put("isFavorite", series.isFavorite)
            }
        }

        private fun deserializeVodSeriesObject(obj: JSONObject): VodSeries? {
            val id = obj.optString("id", "").trim()
            val title = obj.optString("title", "").trim()
            if (id.isEmpty() || title.isEmpty()) return null
            val idsObj = obj.optJSONObject("ids")
            val ids = buildMap {
                if (idsObj != null) {
                    val keys = idsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = idsObj.optString(key, "").trim()
                        if (key.isNotBlank() && value.isNotBlank()) put(key, value)
                    }
                }
            }
            val genresArr = obj.optJSONArray("genres")
            val genres = buildList {
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        val g = genresArr.optString(i, "").trim()
                        if (g.isNotEmpty()) add(g)
                    }
                }
            }
            return VodSeries(
                id = id,
                ids = ids,
                title = title,
                originalTitle = obj.optString("originalTitle", title),
                releaseDate = obj.optString("releaseDate", ""),
                rating = obj.optString("rating", ""),
                genres = genres,
                description = obj.optString("description", ""),
                posterUrl = obj.optString("posterUrl", ""),
                backdropUrl = obj.optString("backdropUrl", ""),
                accentColorHex = obj.optLong("accentColorHex", 0xFFFFD000L),
                episodes = emptyList(),
                isDetailsLoaded = false,
                isFavorite = obj.optBoolean("isFavorite", false)
            )
        }

        internal fun serializeVodWatchProgressList(items: List<VodWatchProgress>): String {
            val arr = JSONArray()
            for (item in items.take(VodWatchProgress.MAX_STORED_ENTRIES)) {
                val obj = JSONObject().apply {
                    put("progressKey", item.progressKey)
                    put("isSeries", item.isSeries)
                    put("seasonNumber", item.seasonNumber)
                    put("episodeNumber", item.episodeNumber)
                    put("episodeId", item.episodeId)
                    put("episodeTitle", item.episodeTitle)
                    put("preferredSourceUrl", item.preferredSourceUrl ?: "")
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("updatedAtEpochMs", item.updatedAtEpochMs)
                    put("isCompleted", item.isCompleted)
                    item.movie?.let { put("movie", serializeVodMovieObject(it)) }
                    item.series?.let { put("series", serializeVodSeriesObject(it)) }
                }
                arr.put(obj)
            }
            return arr.toString()
        }

        internal fun deserializeVodWatchProgressList(raw: String): List<VodWatchProgress> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                val out = ArrayList<VodWatchProgress>(
                    arr.length().coerceAtMost(VodWatchProgress.MAX_STORED_ENTRIES)
                )
                val seenKeys = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val progressKey = obj.optString("progressKey", "").trim()
                    if (progressKey.isEmpty() || !seenKeys.add(progressKey)) continue
                    val isSeries = obj.optBoolean("isSeries", false)
                    val movie = obj.optJSONObject("movie")?.let(::deserializeVodMovieObject)
                    val series = obj.optJSONObject("series")?.let(::deserializeVodSeriesObject)
                    if (isSeries && series == null) continue
                    if (!isSeries && movie == null) continue
                    out.add(
                        VodWatchProgress(
                            progressKey = progressKey,
                            isSeries = isSeries,
                            movie = movie,
                            series = series,
                            seasonNumber = obj.optInt("seasonNumber", 0),
                            episodeNumber = obj.optInt("episodeNumber", 0),
                            episodeId = obj.optString("episodeId", ""),
                            episodeTitle = obj.optString("episodeTitle", ""),
                            preferredSourceUrl = obj.optString("preferredSourceUrl", "").ifBlank { null },
                            positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
                            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                            updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L),
                            isCompleted = obj.optBoolean("isCompleted", false)
                        )
                    )
                    if (out.size >= VodWatchProgress.MAX_STORED_ENTRIES) break
                }
                out.sortedByDescending { it.updatedAtEpochMs }
            }.getOrDefault(emptyList())
        }

        internal fun isDirectMediaUrl(url: String): Boolean {
            val lower = url.lowercase(Locale.US)
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            val pathPart = lower.substringBefore('?').substringBefore('#')
            return pathPart.endsWith(".m3u8") ||
                pathPart.endsWith(".mp4") ||
                pathPart.endsWith(".mkv") ||
                pathPart.endsWith(".webm") ||
                pathPart.endsWith(".ts") ||
                lower.contains(".m3u8?")
        }
    }
}
