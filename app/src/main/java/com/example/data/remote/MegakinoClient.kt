package com.example.data.remote

import android.text.Html
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.StreamSource
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

class MegakinoClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    customClient: OkHttpClient? = null,
    rawBaseUrl: String = DEFAULT_MEGAKINO_BASE_URL
) {
    val baseUrl: String = rawBaseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_MEGAKINO_BASE_URL }

    private val client: OkHttpClient = if (customClient != null) {
        if (customClient.cookieJar === okhttp3.CookieJar.NO_COOKIES) {
            customClient.newBuilder()
                .cookieJar(InMemorySessionCookieJar())
                .build()
        } else {
            customClient
        }
    } else {
        com.example.data.network.SharedHttpClients.newBuilder()
            .cache(null)
            .cookieJar(InMemorySessionCookieJar.sharedInstance)
            .dns(MhubNetworkGuard.safePublicDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
            .addInterceptor(NetworkStreamLogger.createDiagnosticInterceptor())
            .build()
    }

    private data class CachedHtml(val html: String, val finalUrl: String, val fetchedAtMs: Long)
    private data class CatalogCard(
        val pageUrl: String,
        val slug: String,
        val title: String,
        val posterUrl: String,
        val releaseYear: Int,
        val rating: String,
        val genres: List<String>,
        val description: String,
        val isSeriesHint: Boolean
    )

    private val htmlCache = ConcurrentHashMap<String, CachedHtml>()
    private val discoveredPaths = ConcurrentHashMap<String, String>()
    private val movieDetailCache = ConcurrentHashMap<String, VodMovie>()
    private val seriesDetailCache = ConcurrentHashMap<String, VodSeries>()
    private val episodeSourcesCache = ConcurrentHashMap<String, List<StreamSource>>()

    fun resetCache() {
        htmlCache.clear()
        movieDetailCache.clear()
        seriesDetailCache.clear()
        episodeSourcesCache.clear()
    }

    fun getMovieGenres(): List<VodGenreFilter> = listOf(
        VodGenreFilter("action", "Action"),
        VodGenreFilter("abenteuer", "Abenteuer"),
        VodGenreFilter("animation", "Animation"),
        VodGenreFilter("komodie", "Komödie"),
        VodGenreFilter("krimi", "Krimi"),
        VodGenreFilter("dokumentarfilm", "Dokumentarfilm"),
        VodGenreFilter("drama", "Drama"),
        VodGenreFilter("familie", "Familie"),
        VodGenreFilter("fantasy", "Fantasy"),
        VodGenreFilter("horror", "Horror"),
        VodGenreFilter("mystery", "Mystery"),
        VodGenreFilter("liebesfilm", "Liebesfilm"),
        VodGenreFilter("science-fiction", "Science Fiction"),
        VodGenreFilter("thriller", "Thriller")
    )

    fun getSeriesGenres(): List<VodGenreFilter> = listOf(
        VodGenreFilter("action", "Action"),
        VodGenreFilter("animation", "Animation"),
        VodGenreFilter("komodie", "Komödie"),
        VodGenreFilter("krimi", "Krimi"),
        VodGenreFilter("dokumentarfilm", "Dokumentarfilm"),
        VodGenreFilter("drama", "Drama"),
        VodGenreFilter("familie", "Familie"),
        VodGenreFilter("fantasy", "Fantasy"),
        VodGenreFilter("horror", "Horror"),
        VodGenreFilter("mystery", "Mystery"),
        VodGenreFilter("science-fiction", "Science Fiction"),
        VodGenreFilter("thriller", "Thriller")
    )

    suspend fun fetchMoviesCatalog(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null,
        forceRefresh: Boolean = false
    ): KoolPagedResult<VodMovie> = withContext(ioDispatcher) {
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val cleanSearch = searchQuery.trim()
        val cleanGenre = genreKey?.trim()?.takeIf { it.isNotEmpty() }

        val (cards, hasNext) = if (cleanSearch.isNotEmpty()) {
            fetchSearchCards(cleanSearch, page, preferSeries = false, forceRefresh = forceRefresh)
        } else {
            val urls = buildMovieListingUrls(sortOption, cleanGenre, page)
            fetchFirstMatchingListing(urls, page, preferSeries = false, forceRefresh = forceRefresh)
        }

        val filtered = if (cleanSearch.isNotEmpty() || cleanGenre != null) {
            cards.filterNot { it.isSeriesHint }.ifEmpty { cards }
        } else {
            cards.filterNot { it.isSeriesHint }.ifEmpty { cards }
        }

        val movies = filtered.map { card ->
            VodMovie(
                id = "mk_movie_${card.slug}",
                ids = mapOf(
                    "megakino_url" to card.pageUrl,
                    "megakino_slug" to card.slug
                ),
                title = card.title,
                originalTitle = card.title,
                releaseDate = if (card.releaseYear > 0) "${card.releaseYear}-01-01" else "",
                releaseYear = card.releaseYear,
                runtimeMinutes = 0,
                rating = card.rating,
                genres = card.genres,
                description = card.description,
                posterUrl = card.posterUrl,
                backdropUrl = card.posterUrl,
                director = "",
                cast = "",
                accentColorHex = accentPalette[kotlin.math.abs(card.title.hashCode()) % accentPalette.size]
            )
        }.distinctBy { it.id }

        KoolPagedResult(
            items = movies,
            nextCursor = if (hasNext && movies.isNotEmpty()) (page + 1).toString() else null
        )
    }

    suspend fun fetchSeriesCatalog(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null,
        forceRefresh: Boolean = false
    ): KoolPagedResult<VodSeries> = withContext(ioDispatcher) {
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val cleanSearch = searchQuery.trim()
        val cleanGenre = genreKey?.trim()?.takeIf { it.isNotEmpty() }

        val (cards, hasNext) = if (cleanSearch.isNotEmpty()) {
            fetchSearchCards(cleanSearch, page, preferSeries = true, forceRefresh = forceRefresh)
        } else {
            val urls = buildSeriesListingUrls(sortOption, cleanGenre, page)
            fetchFirstMatchingListing(urls, page, preferSeries = true, forceRefresh = forceRefresh)
        }

        val filtered = if (cleanGenre == null) {
            cards.filter { it.isSeriesHint }.ifEmpty { cards }
        } else {
            cards.filter { it.isSeriesHint }.ifEmpty { cards }
        }

        val seriesList = filtered.map { card ->
            VodSeries(
                id = "mk_series_${card.slug}",
                ids = mapOf(
                    "megakino_url" to card.pageUrl,
                    "megakino_slug" to card.slug
                ),
                title = card.title,
                originalTitle = card.title,
                releaseDate = if (card.releaseYear > 0) "${card.releaseYear}-01-01" else "",
                rating = card.rating,
                genres = card.genres,
                description = card.description,
                posterUrl = card.posterUrl,
                backdropUrl = card.posterUrl,
                accentColorHex = accentPalette[kotlin.math.abs(card.title.hashCode()) % accentPalette.size],
                episodes = emptyList(),
                isDetailsLoaded = false
            )
        }.distinctBy { it.id }

        KoolPagedResult(
            items = seriesList,
            nextCursor = if (hasNext && seriesList.isNotEmpty()) (page + 1).toString() else null
        )
    }

    suspend fun fetchMovieDetails(movie: VodMovie, forceRefresh: Boolean = false): VodMovie =
        withContext(ioDispatcher) {
            if (!forceRefresh) {
                movieDetailCache[movie.id]?.let { cached ->
                    return@withContext cached.copy(isFavorite = movie.isFavorite)
                }
            }
            val pageUrl = resolveDetailUrl(
                existingUrl = movie.ids["megakino_url"],
                title = movie.title,
                preferSeries = false,
                forceRefresh = forceRefresh
            ) ?: return@withContext movie

            val (html, resolvedPageUrl) = fetchHtmlPage(pageUrl, referer = "$baseUrl/", forceRefresh = forceRefresh)
                ?: return@withContext movie

            val extractedSources = extractEmbedSourcesFromHtml(html = html, pageUrl = resolvedPageUrl)
            val parsedYear = extractDetailYear(html).takeIf { it > 0 } ?: movie.releaseYear
            val runtimeMinutes = extractRuntimeMinutes(html).takeIf { it > 0 } ?: movie.runtimeMinutes
            val rating = extractDetailRating(html).ifBlank { movie.rating }
            val genres = extractDetailGenres(html).ifEmpty { movie.genres }
            val description = extractDetailDescription(html).ifBlank { movie.description }
            val poster = extractDetailPoster(html, resolvedPageUrl).ifBlank { movie.posterUrl }
            val director = extractLabeledMeta(html, listOf("Regie", "Director")).ifBlank { movie.director }
            val cast = extractLabeledMeta(html, listOf("Schauspieler", "Besetzung", "Darsteller", "Cast"))
                .ifBlank { movie.cast }

            val detailed = movie.copy(
                ids = movie.ids + ("megakino_url" to resolvedPageUrl),
                releaseDate = if (parsedYear > 0) "$parsedYear-01-01" else movie.releaseDate,
                releaseYear = parsedYear,
                runtimeMinutes = runtimeMinutes,
                rating = rating,
                genres = genres,
                description = description,
                posterUrl = poster,
                backdropUrl = poster.ifBlank { movie.backdropUrl },
                director = director,
                cast = cast,
                preloadedSources = extractedSources
            )
            movieDetailCache[movie.id] = detailed
            detailed
        }

    suspend fun fetchMovieSources(movie: VodMovie, forceRefresh: Boolean = false): List<StreamSource> {
        if (!forceRefresh && movie.preloadedSources.isNotEmpty()) {
            return prioritizeVoeFirst(movie.preloadedSources)
        }
        val detailed = fetchMovieDetails(movie, forceRefresh = forceRefresh)
        return prioritizeVoeFirst(detailed.preloadedSources)
    }

    suspend fun fetchSeriesDetails(series: VodSeries, forceRefresh: Boolean = false): VodSeries =
        withContext(ioDispatcher) {
            if (!forceRefresh) {
                seriesDetailCache[series.id]?.let { cached ->
                    if (cached.episodes.isNotEmpty()) {
                        return@withContext cached.copy(isFavorite = series.isFavorite)
                    }
                }
            }
            val pageUrl = resolveDetailUrl(
                existingUrl = series.ids["megakino_url"],
                title = series.title,
                preferSeries = true,
                forceRefresh = forceRefresh
            ) ?: return@withContext series

            val (html, resolvedPageUrl) = fetchHtmlPage(pageUrl, referer = "$baseUrl/", forceRefresh = forceRefresh)
                ?: return@withContext series

            val parsedYear = extractDetailYear(html)
            val rating = extractDetailRating(html).ifBlank { series.rating }
            val genres = extractDetailGenres(html).ifEmpty { series.genres }
            val description = extractDetailDescription(html).ifBlank { series.description }
            val poster = extractDetailPoster(html, resolvedPageUrl).ifBlank { series.posterUrl }

            val (episodes, perEpisodeSources) = extractSeriesEpisodesAndSources(
                seriesId = series.id,
                seriesTitle = series.title,
                html = html,
                pageUrl = resolvedPageUrl,
                posterUrl = poster
            )

            perEpisodeSources.forEach { (epKey, sources) ->
                if (sources.isNotEmpty()) {
                    episodeSourcesCache[epKey] = prioritizeVoeFirst(sources)
                }
            }

            val detailed = series.copy(
                ids = series.ids + ("megakino_url" to resolvedPageUrl),
                releaseDate = if (parsedYear > 0) "$parsedYear-01-01" else series.releaseDate,
                rating = rating,
                genres = genres,
                description = description,
                posterUrl = poster,
                backdropUrl = poster.ifBlank { series.backdropUrl },
                episodes = episodes,
                isDetailsLoaded = true
            )
            seriesDetailCache[series.id] = detailed
            detailed
        }

    suspend fun fetchEpisodeSources(
        series: VodSeries,
        season: Int,
        episode: Int,
        forceRefresh: Boolean = false
    ): List<StreamSource> = withContext(ioDispatcher) {
        val key = "${series.id}_s${season}_e$episode"
        if (!forceRefresh) {
            episodeSourcesCache[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val detailed = fetchSeriesDetails(series, forceRefresh = forceRefresh)
        episodeSourcesCache[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val sameEpisodeKey = detailed.episodes.firstOrNull { it.episodeNumber == episode }?.id
        if (sameEpisodeKey != null) {
            episodeSourcesCache[sameEpisodeKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }

        val fallbackKey = detailed.episodes.firstOrNull()?.id
        if (fallbackKey != null) {
            episodeSourcesCache[fallbackKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val pageUrl = detailed.ids["megakino_url"] ?: return@withContext emptyList()
        val (html, resolvedUrl) = fetchHtmlPage(pageUrl, referer = "$baseUrl/", forceRefresh = false)
            ?: return@withContext emptyList()
        extractEmbedSourcesFromHtml(html = html, pageUrl = resolvedUrl)
    }

    private fun buildMovieListingUrls(
        sortOption: VodSortOption,
        genreKey: String?,
        page: Int
    ): List<String> {
        val pageSuffix = if (page > 1) "page/$page/" else ""
        if (!genreKey.isNullOrBlank()) {
            val discovered = discoveredPaths[normalizeSlugKey(genreKey)]
            val candidates = buildList {
                if (!discovered.isNullOrBlank()) {
                    add(appendPageSuffix(discovered, page))
                }
                add("$baseUrl/$genreKey/$pageSuffix")
                add("$baseUrl/films/$genreKey/$pageSuffix")
                add("$baseUrl/xfsearch/genre/$genreKey/$pageSuffix")
            }
            return candidates.distinct()
        }

        val discoveredFilms = discoveredPaths["films"] ?: discoveredPaths["filme"]
        val discoveredCinema = discoveredPaths["kinofilme"]
        return when (sortOption) {
            VodSortOption.TRENDING_DAY, VodSortOption.RELEASE_DATE -> buildList {
                if (!discoveredFilms.isNullOrBlank()) add(appendPageSuffix(discoveredFilms, page))
                add("$baseUrl/films/$pageSuffix")
                if (page == 1) add("$baseUrl/")
                add("$baseUrl/$pageSuffix")
                add("$baseUrl/filme/$pageSuffix")
            }
            VodSortOption.TRENDING_WEEK -> buildList {
                if (!discoveredCinema.isNullOrBlank()) add(appendPageSuffix(discoveredCinema, page))
                add("$baseUrl/kinofilme/$pageSuffix")
                add("$baseUrl/films/$pageSuffix")
                if (page == 1) add("$baseUrl/")
            }
            VodSortOption.POPULARITY -> buildList {
                if (!discoveredFilms.isNullOrBlank()) add(appendPageSuffix(discoveredFilms, page))
                add("$baseUrl/films/$pageSuffix")
                add("$baseUrl/beliebte-filme/$pageSuffix")
                if (page == 1) add("$baseUrl/")
            }
        }.distinct()
    }

    private fun buildSeriesListingUrls(
        sortOption: VodSortOption,
        genreKey: String?,
        page: Int
    ): List<String> {
        val pageSuffix = if (page > 1) "page/$page/" else ""
        if (!genreKey.isNullOrBlank()) {
            val discovered = discoveredPaths[normalizeSlugKey(genreKey)]
            val candidates = buildList {
                add("$baseUrl/serials/$genreKey/$pageSuffix")
                add("$baseUrl/serien/$genreKey/$pageSuffix")
                if (!discovered.isNullOrBlank()) {
                    add(appendPageSuffix(discovered, page))
                }
                add("$baseUrl/$genreKey/$pageSuffix")
            }
            return candidates.distinct()
        }

        val discoveredSerials = discoveredPaths["serials"] ?: discoveredPaths["serien"]
        return buildList {
            if (!discoveredSerials.isNullOrBlank()) add(appendPageSuffix(discoveredSerials, page))
            add("$baseUrl/serials/$pageSuffix")
            add("$baseUrl/serien/$pageSuffix")
            if (sortOption == VodSortOption.TRENDING_WEEK && page == 1) {
                add("$baseUrl/serials/")
            }
        }.distinct()
    }

    private fun appendPageSuffix(rawUrl: String, page: Int): String {
        val normalized = rawUrl.trimEnd('/') + "/"
        return if (page <= 1) normalized else "${normalized}page/$page/"
    }

    private fun fetchFirstMatchingListing(
        urls: List<String>,
        page: Int,
        preferSeries: Boolean,
        forceRefresh: Boolean
    ): Pair<List<CatalogCard>, Boolean> {
        var lastError: Throwable? = null
        for (url in urls) {
            val res = runCatching {
                val fetched = fetchHtmlPageOrThrow(url, referer = "$baseUrl/", forceRefresh = forceRefresh)
                discoverNavigationLinks(fetched.first, fetched.second)
                val parsed = parseCatalogCards(fetched.first, fetched.second, defaultSeriesHint = preferSeries)
                val hasNext = hasNextCatalogPage(fetched.first, page)
                parsed to hasNext
            }.onFailure {
                if (it is CancellationException) throw it
                lastError = it
            }
            val data = res.getOrNull()
            if (data != null && data.first.isNotEmpty()) {
                return data
            }
        }
        if (lastError != null) {
            throw lastError as Throwable
        }
        return emptyList<CatalogCard>() to false
    }

    private fun fetchSearchCards(
        query: String,
        page: Int,
        preferSeries: Boolean,
        forceRefresh: Boolean
    ): Pair<List<CatalogCard>, Boolean> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = if (page > 1) {
            val resultFrom = ((page - 1) * 20) + 1
            "$baseUrl/?do=search&subaction=search&search_start=$page&full_search=0&result_from=$resultFrom&story=$encoded"
        } else {
            "$baseUrl/?do=search&subaction=search&story=$encoded"
        }
        val headers = defaultHtmlHeaders(referer = "$baseUrl/")
        val getHtml = fetchHtmlPage(searchUrl, referer = "$baseUrl/", forceRefresh = forceRefresh)
        val getCards = getHtml?.let { (html, finalUrl) ->
            discoverNavigationLinks(html, finalUrl)
            parseCatalogCards(html, finalUrl, defaultSeriesHint = preferSeries) to hasNextCatalogPage(html, page)
        }
        if (getCards != null && getCards.first.isNotEmpty()) {
            return getCards
        }

        val postHtml = postFormHtmlText(
            url = "$baseUrl/index.php?do=search",
            formFields = mapOf(
                "do" to "search",
                "subaction" to "search",
                "search_start" to page.toString(),
                "full_search" to "0",
                "result_from" to (((page - 1) * 20) + 1).toString(),
                "story" to query
            ),
            headers = headers
        ) ?: return emptyList<CatalogCard>() to false

        discoverNavigationLinks(postHtml, searchUrl)
        val postCards = parseCatalogCards(postHtml, searchUrl, defaultSeriesHint = preferSeries)
        return postCards to hasNextCatalogPage(postHtml, page)
    }

    private fun resolveDetailUrl(
        existingUrl: String?,
        title: String,
        preferSeries: Boolean,
        forceRefresh: Boolean
    ): String? {
        if (!existingUrl.isNullOrBlank()) return existingUrl
        val cleanTitle = cleanTitleForSearch(title)
        if (cleanTitle.isBlank()) return null
        val (cards, _) = fetchSearchCards(cleanTitle, page = 1, preferSeries = preferSeries, forceRefresh = forceRefresh)
        val best = cards.maxByOrNull { card ->
            var score = scoreTitleMatch(cleanTitle, card.title, card.releaseYear, card.pageUrl)
            if (preferSeries && card.isSeriesHint) score += 20
            if (!preferSeries && !card.isSeriesHint) score += 10
            score
        }
        return best?.pageUrl
    }

    private fun parseCatalogCards(
        html: String,
        pageUrl: String,
        defaultSeriesHint: Boolean
    ): List<CatalogCard> {
        val out = mutableListOf<CatalogCard>()
        val seenUrls = HashSet<String>()

        fun tryAddCard(rawHref: String, blockHtml: String) {
            val absUrl = resolveRelativeUrl(pageUrl, rawHref) ?: return
            if (!isArticleHtmlUrl(absUrl) || !seenUrls.add(absUrl)) return

            val imgMatch = IMG_TAG_REGEX.find(blockHtml)
            val imgTag = imgMatch?.value.orEmpty()
            val rawPoster = extractImageUrlFromTag(imgTag).orEmpty()
            val posterUrl = if (rawPoster.isNotBlank()) resolveRelativeUrl(pageUrl, rawPoster).orEmpty() else ""

            val rawTitle = POSTER_TITLE_REGEX.find(blockHtml)?.groupValues?.getOrNull(1)
                ?: HEADING_TITLE_REGEX.find(blockHtml)?.groupValues?.getOrNull(1)
                ?: ATTR_ALT_TITLE_REGEX.find(imgTag)?.groupValues?.getOrNull(1)
                ?: ATTR_ALT_TITLE_REGEX.find(blockHtml)?.groupValues?.getOrNull(1)
                ?: ""
            val cleanedTitle = unescapeHtmlText(rawTitle.replace(HTML_TAG_REGEX, " "))
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            if (cleanedTitle.length < 2) return

            val plainText = unescapeHtmlText(blockHtml.replace(HTML_TAG_REGEX, " "))
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            val year = YEAR_REGEX.find(plainText)?.value?.toIntOrNull()
                ?: YEAR_REGEX.find(absUrl)?.value?.toIntOrNull()
                ?: 0
            val rating = POSTER_RATING_REGEX.find(blockHtml)?.groupValues?.getOrNull(1)
                ?.replace(',', '.')
                ?.trim()
                .orEmpty()
            val desc = POSTER_TEXT_REGEX.find(blockHtml)?.groupValues?.getOrNull(1)
                ?.let { unescapeHtmlText(it.replace(HTML_TAG_REGEX, " ")).trim() }
                .orEmpty()

            val genres = extractGenresFromCardBlock(blockHtml, cleanedTitle)
            val lowerUrl = absUrl.lowercase(Locale.US)
            val isSeries = lowerUrl.contains("/serial") ||
                lowerUrl.contains("/serien/") ||
                plainText.contains("staffel", ignoreCase = true) ||
                (defaultSeriesHint && !lowerUrl.contains("/films/") && !lowerUrl.contains("/filme/"))

            val slug = deriveSlugFromUrl(absUrl)
            out.add(
                CatalogCard(
                    pageUrl = absUrl,
                    slug = slug,
                    title = cleanedTitle,
                    posterUrl = posterUrl,
                    releaseYear = year,
                    rating = rating,
                    genres = genres,
                    description = desc,
                    isSeriesHint = isSeries
                )
            )
        }

        val scopedHtml = extractCatalogScopeHtml(html)

        // Strategy A: DLE poster anchor wrapper (<a class="poster..." href="...html">...</a>)
        POSTER_ANCHOR_CARD_REGEX.findAll(scopedHtml).forEach { match ->
            val attrs = match.groupValues[1]
            val inner = match.groupValues[2]
            val href = HREF_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1) ?: return@forEach
            tryAddCard(href, "$attrs $inner")
        }

        // Strategy B: <article> cards (search / shortstory)
        if (out.isEmpty()) {
            ARTICLE_CARD_REGEX.findAll(scopedHtml).forEach { match ->
                val block = match.groupValues[1]
                val href = HTML_ARTICLE_HREF_REGEX.find(block)?.groupValues?.getOrNull(1) ?: return@forEach
                tryAddCard(href, block)
            }
        }

        // Strategy C: Generic .html article links with nearby poster/title context
        if (out.isEmpty()) {
            val bodyOnly = scopedHtml
                .replace(NAV_BLOCK_REGEX, " ")
                .replace(FOOTER_BLOCK_REGEX, " ")
            HTML_LINK_REGEX.findAll(bodyOnly).forEach { match ->
                val rawHref = match.groupValues[1].trim()
                val linkText = match.groupValues[2]
                val windowStart = (match.range.first - 350).coerceAtLeast(0)
                val windowEnd = (match.range.last + 500).coerceAtMost(bodyOnly.length)
                val contextWindow = bodyOnly.substring(windowStart, windowEnd)
                val enrichedBlock = if (linkText.isNotBlank() && !POSTER_TITLE_REGEX.containsMatchIn(contextWindow)) {
                    """<div class="poster__title">$linkText</div>$contextWindow"""
                } else {
                    contextWindow
                }
                tryAddCard(rawHref, enrichedBlock)
            }
        }

        return out
    }

    private fun extractCatalogScopeHtml(html: String): String {
        val dleStart = DLE_CONTENT_START_REGEX.find(html) ?: return html
        val afterStart = html.substring(dleStart.range.last + 1)
        val cutIndex = listOfNotNull(
            FOOTER_OPEN_REGEX.find(afterStart)?.range?.first,
            RELATED_SECTION_REGEX.find(afterStart)?.range?.first
        ).minOrNull()
        val candidate = if (cutIndex != null && cutIndex > 0) {
            afterStart.substring(0, cutIndex)
        } else {
            afterStart
        }
        return candidate.ifBlank { html }
    }

    private fun hasNextCatalogPage(html: String, currentPage: Int): Boolean {
        val nextPage = currentPage + 1
        return html.contains("/page/$nextPage/", ignoreCase = true) ||
            html.contains("/page/$nextPage\"", ignoreCase = true) ||
            html.contains("search_start=$nextPage", ignoreCase = true) ||
            NEXT_PAGE_REL_REGEX.containsMatchIn(html)
    }

    private fun extractGenresFromCardBlock(blockHtml: String, title: String): List<String> {
        val out = mutableListOf<String>()
        SUBTITLE_LI_REGEX.findAll(blockHtml).forEach { m ->
            val raw = unescapeHtmlText(m.groupValues[1].replace(HTML_TAG_REGEX, " ")).trim()
            if (raw.length in 3..32 &&
                !raw.all(Char::isDigit) &&
                !raw.equals(title, ignoreCase = true) &&
                !raw.contains("min", ignoreCase = true)
            ) {
                raw.split(',').map { it.trim() }.filter { it.length >= 3 }.forEach { out.add(it) }
            }
        }
        return out.distinct().take(3)
    }

    private fun discoverNavigationLinks(html: String, pageUrl: String) {
        NAV_OR_ALL_LINK_REGEX.findAll(html).forEach { match ->
            val href = match.groupValues[1].trim()
            val label = unescapeHtmlText(match.groupValues[2].replace(HTML_TAG_REGEX, " "))
                .trim()
            val abs = resolveRelativeUrl(pageUrl, href) ?: return@forEach
            val parsed = abs.toHttpUrlOrNull() ?: return@forEach
            val baseHost = baseUrl.toHttpUrlOrNull()?.host ?: return@forEach
            if (!parsed.host.equals(baseHost, ignoreCase = true)) return@forEach
            if (abs.endsWith(".html", ignoreCase = true)) return@forEach
            if (abs.contains("?do=", ignoreCase = true)) return@forEach

            val normLabel = normalizeSlugKey(label)
            if (normLabel.isNotEmpty() && !discoveredPaths.containsKey(normLabel)) {
                discoveredPaths[normLabel] = abs
            }
            val lastSeg = parsed.pathSegments.lastOrNull { it.isNotBlank() }
            if (!lastSeg.isNullOrBlank()) {
                val normSeg = normalizeSlugKey(lastSeg)
                if (normSeg.isNotEmpty() && !discoveredPaths.containsKey(normSeg)) {
                    discoveredPaths[normSeg] = abs
                }
            }
        }
    }

    private fun extractSeriesEpisodesAndSources(
        seriesId: String,
        seriesTitle: String,
        html: String,
        pageUrl: String,
        posterUrl: String
    ): Pair<List<SeriesEpisode>, Map<String, List<StreamSource>>> {
        val playerHtml = extractPlayerScopeHtml(html)
        val defaultSeason = extractDefaultSeasonFromPage(html, pageUrl, seriesTitle)
        val episodeSources = linkedMapOf<Pair<Int, Int>, MutableList<StreamSource>>()
        val episodeTitles = linkedMapOf<Pair<Int, Int>, String>()

        fun buildSourceDisplayName(resolvedUrl: String, rawHint: String): String {
            val hoster = VodHosterDiagnostics.deriveHosterLabel(resolvedUrl, rawHint)
            return if (hoster == "GXPlayer" && rawHint.contains("stream in hd", ignoreCase = true)) {
                "Stream in HD (GXPlayer)"
            } else {
                hoster
            }
        }

        fun addEpisodeSource(season: Int, episode: Int, titleHint: String?, source: StreamSource) {
            val s = season.coerceAtLeast(1)
            val e = episode.coerceAtLeast(1)
            val key = s to e
            episodeSources.getOrPut(key) { mutableListOf() }.add(source)
            val cleanedTitle = titleHint?.trim().orEmpty()
            if (cleanedTitle.isNotEmpty() && !episodeTitles.containsKey(key)) {
                episodeTitles[key] = cleanedTitle
            }
        }

        // Pass 1A: Megakino two-stage <select class="... se-select"> + <select class="... mr-select" id="ep1">
        val episodeSelectorMap = LinkedHashMap<String, Pair<Int, String>>()
        val allSelects = SELECT_BLOCK_REGEX.findAll(playerHtml).toList()

        allSelects.forEach { selectMatch ->
            val selectAttrs = selectMatch.groupValues[1]
            val selectBody = selectMatch.groupValues[2]
            val selectClass = CLASS_ATTR_REGEX.find(selectAttrs)?.groupValues?.getOrNull(1).orEmpty()
            if (selectClass.contains("se-select", ignoreCase = true)) {
                var optionIndex = 1
                OPTION_TAG_REGEX.findAll(selectBody).forEach { optMatch ->
                    val optAttrs = optMatch.groupValues[1]
                    val optText = unescapeHtmlText(optMatch.groupValues[2].replace(HTML_TAG_REGEX, " ")).trim()
                    val epKey = PLAIN_VALUE_ATTR_REGEX.find(optAttrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (epKey.isNotEmpty() && !epKey.startsWith("http", ignoreCase = true)) {
                        val parsedEp = parseSeasonAndEpisode("$optText $epKey", defaultSeason)?.second ?: optionIndex
                        episodeSelectorMap[epKey.lowercase(Locale.US)] = parsedEp to optText
                        optionIndex++
                    }
                }
            }
        }

        // Pass 1B: Mirror <select> blocks (both Megakino mr-select with id="ep1" and classic <select data-player="VOE">)
        allSelects.forEach { selectMatch ->
            val selectAttrs = selectMatch.groupValues[1]
            val selectBody = selectMatch.groupValues[2]
            val selectClass = CLASS_ATTR_REGEX.find(selectAttrs)?.groupValues?.getOrNull(1).orEmpty()
            if (selectClass.contains("se-select", ignoreCase = true)) return@forEach

            val selectId = ID_ATTR_REGEX.find(selectAttrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val selectPlayerHint = DATA_PLAYER_ONLY_REGEX.find(selectAttrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val mappedEpisode = if (selectId.isNotEmpty()) {
                episodeSelectorMap[selectId.lowercase(Locale.US)]
            } else {
                null
            }
            val isMirrorSelectForEpisode = mappedEpisode != null ||
                selectClass.contains("mr-select", ignoreCase = true) ||
                EP_ID_KEY_REGEX.matches(selectId)

            OPTION_TAG_REGEX.findAll(selectBody).forEach { optMatch ->
                val optAttrs = optMatch.groupValues[1]
                val optLabel = unescapeHtmlText(optMatch.groupValues[2].replace(HTML_TAG_REGEX, " ")).trim()
                val rawUrl = VALUE_OR_DATA_URL_REGEX.find(optAttrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val resolved = resolveRelativeUrl(pageUrl, rawUrl) ?: return@forEach
                if (isNoiseIframeUrl(resolved)) return@forEach

                if (isMirrorSelectForEpisode) {
                    val seasonAndEp = if (mappedEpisode != null) {
                        val parsedFromTitle = parseSeasonAndEpisode(mappedEpisode.second, defaultSeason)
                        (parsedFromTitle?.first ?: defaultSeason) to mappedEpisode.first
                    } else {
                        parseSeasonAndEpisode(selectId, defaultSeason)
                            ?: parseSeasonAndEpisode(optLabel, defaultSeason)
                            ?: return@forEach
                    }
                    val epTitleHint = mappedEpisode?.second?.ifBlank { null } ?: "Folge ${seasonAndEp.second}"
                    val displayName = buildSourceDisplayName(resolved, optLabel.ifBlank { selectPlayerHint })
                    addEpisodeSource(
                        season = seasonAndEp.first,
                        episode = seasonAndEp.second,
                        titleHint = epTitleHint,
                        source = StreamSource(
                            url = resolved,
                            name = displayName,
                            languages = listOf("de"),
                            tag = "HD",
                            headers = mapOf("Referer" to pageUrl)
                        )
                    )
                } else {
                    val contextHint = listOf(selectPlayerHint, selectId, optLabel)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    val (season, ep) = parseSeasonAndEpisode(contextHint, defaultSeason) ?: return@forEach
                    val displayName = buildSourceDisplayName(resolved, selectPlayerHint.ifBlank { optLabel })
                    addEpisodeSource(
                        season = season,
                        episode = ep,
                        titleHint = optLabel,
                        source = StreamSource(
                            url = resolved,
                            name = displayName,
                            languages = listOf("de"),
                            tag = "HD",
                            headers = mapOf("Referer" to pageUrl)
                        )
                    )
                }
            }
        }

        // 2. Player buttons / tabs / elements with data-url / data-src / value and episode text
        EPISODE_ELEMENT_REGEX.findAll(playerHtml).forEach { m ->
            val attrs = m.groupValues[1]
            val innerText = unescapeHtmlText(m.groupValues[2].replace(HTML_TAG_REGEX, " ")).trim()
            val rawUrl = DATA_EMBED_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val resolved = resolveRelativeUrl(pageUrl, rawUrl) ?: return@forEach
            if (isNoiseIframeUrl(resolved)) return@forEach
            val (season, ep) = parseSeasonAndEpisode(innerText, defaultSeason)
                ?: parseSeasonAndEpisode(attrs.take(200), defaultSeason)
                ?: return@forEach
            val hoster = buildSourceDisplayName(resolved, innerText)
            addEpisodeSource(
                season = season,
                episode = ep,
                titleHint = innerText.takeIf { it.length in 2..48 },
                source = StreamSource(
                    url = resolved,
                    name = hoster,
                    languages = listOf("de"),
                    tag = "HD",
                    headers = mapOf("Referer" to pageUrl)
                )
            )
        }

        // 3. Inline "Ep X ... <iframe src=...>" or JS episode map fallback
        if (episodeSources.isEmpty()) {
            EPISODE_INLINE_BLOCK_REGEX.findAll(playerHtml).forEach { m ->
                val season = m.groupValues[1].toIntOrNull() ?: defaultSeason
                val ep = m.groupValues[2].ifBlank { m.groupValues[3] }.toIntOrNull() ?: return@forEach
                val rawUrl = m.groupValues[4].trim()
                val resolved = resolveRelativeUrl(pageUrl, rawUrl) ?: return@forEach
                if (isNoiseIframeUrl(resolved)) return@forEach
                val hoster = VodHosterDiagnostics.deriveHosterLabel(resolved)
                addEpisodeSource(
                    season = season,
                    episode = ep,
                    titleHint = "Folge $ep",
                    source = StreamSource(
                        url = resolved,
                        name = hoster,
                        languages = listOf("de"),
                        tag = "HD",
                        headers = mapOf("Referer" to pageUrl)
                    )
                )
            }
        }

        // 4. If still empty, expose general embeds on page under Episode 1 so user can always play
        if (episodeSources.isEmpty()) {
            val pageEmbeds = extractEmbedSourcesFromHtml(html, pageUrl)
            if (pageEmbeds.isNotEmpty()) {
                pageEmbeds.forEach { src ->
                    addEpisodeSource(defaultSeason, 1, "Folge 1", src)
                }
            }
        }

        val sortedKeys = episodeSources.keys.sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
        val episodes = sortedKeys.map { (season, ep) ->
            val epId = "${seriesId}_s${season}_e$ep"
            val label = episodeTitles[season to ep]
                ?.takeIf {
                    !it.equals("Ep $ep", true) &&
                        !it.equals("Episode $ep", true) &&
                        !it.equals("Folge $ep", true)
                }
                ?: "Folge $ep"
            SeriesEpisode(
                id = epId,
                seriesId = seriesId,
                seasonNumber = season,
                episodeNumber = ep,
                title = label,
                releaseDate = "",
                posterUrl = posterUrl
            )
        }
        val mapByEpisodeId = sortedKeys.associate { (season, ep) ->
            val epId = "${seriesId}_s${season}_e$ep"
            val list = episodeSources[season to ep].orEmpty().distinctBy { it.url }
            epId to prioritizeVoeFirst(list)
        }
        return episodes to mapByEpisodeId
    }

    internal fun extractEmbedSourcesFromHtml(html: String, pageUrl: String): List<StreamSource> {
        val playerHtml = extractPlayerScopeHtml(html)
        val found = linkedMapOf<String, StreamSource>()
        val pageReferer = pageUrl
        val seenTabs = mutableListOf<String>()

        TABS_SELECT_BLOCK_REGEX.findAll(playerHtml).forEach { blockMatch ->
            val blockInner = blockMatch.groupValues[1]
            SPAN_TAB_REGEX.findAll(blockInner).forEach { spanMatch ->
                val label = unescapeHtmlText(spanMatch.groupValues[1].replace(HTML_TAG_REGEX, " ")).trim()
                if (label.isNotEmpty()) seenTabs.add(label)
            }
        }
        if (seenTabs.isEmpty()) {
            PLAYER_TAB_LABEL_REGEX.findAll(playerHtml).forEach { m ->
                val label = unescapeHtmlText(m.groupValues[1].replace(HTML_TAG_REGEX, " ")).trim()
                if (label.isNotEmpty()) seenTabs.add(label)
            }
        }

        fun registerUrl(rawUrl: String, hintName: String? = null) {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) return
            val resolved = resolveRelativeUrl(pageUrl, trimmed) ?: return
            if (!resolved.startsWith("http://", true) && !resolved.startsWith("https://", true)) return
            if (resolved.equals(pageUrl, ignoreCase = true)) return
            if (isNoiseIframeUrl(resolved)) return
            if (!VodHosterDiagnostics.isKnownHosterUrl(resolved) &&
                !VodHosterDiagnostics.looksLikeHosterEmbedUrl(resolved) &&
                !resolved.contains(".m3u8", ignoreCase = true) &&
                !resolved.contains(".mp4", ignoreCase = true)
            ) {
                return
            }

            val cleanHint = hintName?.trim().orEmpty()
            val baseLabel = VodHosterDiagnostics.deriveHosterLabel(resolved, cleanHint)
            val displayLabel = if (baseLabel == "GXPlayer" && cleanHint.contains("stream in hd", ignoreCase = true)) {
                "Stream in HD (GXPlayer)"
            } else {
                baseLabel
            }
            found.putIfAbsent(
                resolved,
                StreamSource(
                    url = resolved,
                    name = displayLabel,
                    languages = listOf("de"),
                    tag = "HD",
                    headers = mapOf("Referer" to pageReferer)
                )
            )
        }

        var validIframeIdx = 0
        IFRAME_TAG_REGEX.findAll(playerHtml).forEach { match ->
            val attrs = match.groupValues[1]
            val dataSrc = DATA_SRC_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("about:blank", ignoreCase = true) }
            val plainSrc = IFRAME_PLAIN_SRC_REGEX.find(attrs)?.groupValues
                ?.drop(1)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.takeIf { !it.equals("about:blank", ignoreCase = true) }
            val chosen = dataSrc ?: plainSrc
            if (!chosen.isNullOrBlank()) {
                val beforeSize = found.size
                registerUrl(chosen, seenTabs.getOrNull(validIframeIdx))
                if (found.size > beforeSize) {
                    validIframeIdx++
                }
            }
        }

        EMBED_ATTR_URL_REGEX.findAll(playerHtml).forEach { match ->
            val url = match.groupValues[1].trim()
            registerUrl(url)
        }

        HOSTER_URL_IN_SCRIPT_REGEX.findAll(playerHtml).forEach { match ->
            val raw = match.value.replace("\\/", "/").trim()
            registerUrl(raw)
        }

        return prioritizeVoeFirst(found.values.toList())
    }

    private fun extractPlayerScopeHtml(html: String): String {
        val cutPoints = listOfNotNull(
            RELATED_SECTION_REGEX.find(html)?.range?.first,
            COMMENTS_SECTION_REGEX.find(html)?.range?.first,
            FOOTER_OPEN_REGEX.find(html)?.range?.first
        )
        val minCut = cutPoints.minOrNull()
        return if (minCut != null && minCut > 64) html.substring(0, minCut) else html
    }

    private fun extractDefaultSeasonFromPage(html: String, pageUrl: String, seriesTitle: String): Int {
        val h1Text = H1_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let { unescapeHtmlText(it.replace(HTML_TAG_REGEX, " ")).trim() }
            .orEmpty()
        for (candidate in listOf(h1Text, seriesTitle, pageUrl)) {
            if (candidate.isBlank()) continue
            val m = SEASON_FLEXIBLE_REGEX.find(candidate) ?: continue
            val parsed = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull()
            if (parsed != null && parsed in 1..40) {
                return parsed
            }
        }
        return 1
    }

    private fun prioritizeVoeFirst(sources: List<StreamSource>): List<StreamSource> {
        return sources
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<StreamSource> {
                    VodHosterDiagnostics.deriveHosterLabel(it.url, it.name) == "VOE"
                }.thenBy { hosterPriorityRank(VodHosterDiagnostics.deriveHosterLabel(it.url, it.name)) }
                    .thenByDescending {
                        it.languages.any { lang -> lang.equals("de", ignoreCase = true) }
                    }
            )
    }

    private fun hosterPriorityRank(hosterLabel: String): Int = when (hosterLabel) {
        "VOE" -> 0
        "GXPlayer" -> 1
        "DoodStream" -> 2
        "FileMoon" -> 3
        "StreamWish" -> 4
        "VidGuard" -> 5
        "Mixdrop" -> 6
        "Streamtape" -> 7
        else -> 10
    }

    private fun parseSeasonAndEpisode(raw: String, defaultSeason: Int = 1): Pair<Int, Int>? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        val sxe = S_E_PAIR_REGEX.find(cleaned)
        if (sxe != null) {
            val s = (sxe.groupValues[1].ifBlank { sxe.groupValues[3] }).toIntOrNull() ?: defaultSeason
            val e = (sxe.groupValues[2].ifBlank { sxe.groupValues[4] }).toIntOrNull() ?: return null
            return s to e
        }
        val epIdMatch = EP_ID_KEY_REGEX.find(cleaned)
        if (epIdMatch != null) {
            val s = epIdMatch.groupValues[1].toIntOrNull() ?: defaultSeason
            val e = epIdMatch.groupValues[2].toIntOrNull() ?: return null
            return s to e
        }
        val epMatch = EP_ONLY_REGEX.find(cleaned) ?: return null
        val ep = epMatch.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull() ?: return null
        val season = SEASON_FLEXIBLE_REGEX.find(cleaned)?.groupValues
            ?.drop(1)
            ?.firstOrNull { it.isNotBlank() }
            ?.toIntOrNull()
            ?: defaultSeason
        return season to ep
    }

    private fun extractDetailDescription(html: String): String {
        val bodyDesc = PAGE_TEXT_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let { unescapeHtmlText(it.replace(HTML_TAG_REGEX, " ")).replace(Regex("""\s+"""), " ").trim() }
            .orEmpty()
        if (bodyDesc.length >= 20) return bodyDesc
        return META_OG_DESC_REGEX.find(html)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            ?.let(::unescapeHtmlText)
            ?.trim()
            .orEmpty()
    }

    private fun extractDetailPoster(html: String, pageUrl: String): String {
        val ogImg = META_OG_IMAGE_REGEX.find(html)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        val posterBlockImg = DETAIL_POSTER_IMG_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let { extractImageUrlFromTag(it) }
        val chosen = posterBlockImg?.takeIf { it.isNotBlank() } ?: ogImg.orEmpty()
        return if (chosen.isNotBlank()) resolveRelativeUrl(pageUrl, chosen).orEmpty() else ""
    }

    private fun extractDetailYear(html: String): Int {
        val labeled = extractLabeledMeta(html, listOf("Jahr", "Erscheinungsjahr", "Release", "Year"))
        YEAR_REGEX.find(labeled)?.value?.toIntOrNull()?.let { return it }
        return DETAIL_YEAR_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun extractRuntimeMinutes(html: String): Int {
        val match = RUNTIME_REGEX.find(html) ?: return 0
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    private fun extractDetailRating(html: String): String {
        return DETAIL_RATING_REGEX.find(html)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            ?.replace(',', '.')
            ?.trim()
            .orEmpty()
    }

    private fun extractDetailGenres(html: String): List<String> {
        val labeled = extractLabeledMeta(html, listOf("Genre", "Genres", "Kategorie"))
        if (labeled.isNotBlank()) {
            return labeled.split(',', '/', '|')
                .map { it.trim() }
                .filter { it.length in 3..32 }
                .distinct()
                .take(4)
        }
        return emptyList()
    }

    private fun extractLabeledMeta(html: String, labels: List<String>): String {
        val joined = labels.joinToString("|") { Regex.escape(it) }
        val regex = Regex(
            """(?:$joined)\s*:?\s*</(?:span|strong|b|div|th|td)>\s*([\s\S]{1,350}?)(?:</li|</tr|</div|<br\s*/?>)""",
            RegexOption.IGNORE_CASE
        )
        val raw = regex.find(html)?.groupValues?.getOrNull(1)
            ?: Regex(
                """(?:$joined)\s*:\s*([^<\n]{2,180})""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)
            ?: return ""
        return unescapeHtmlText(raw.replace(HTML_TAG_REGEX, " "))
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun fetchHtmlPage(
        url: String,
        referer: String,
        forceRefresh: Boolean
    ): Pair<String, String>? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            htmlCache[url]?.let { cached ->
                if (now - cached.fetchedAtMs < HTML_CACHE_TTL_MS) {
                    return cached.html to cached.finalUrl
                }
            }
        }
        return runCatching {
            fetchHtmlPageOrThrow(url, referer, forceRefresh)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    private fun fetchHtmlPageOrThrow(
        url: String,
        referer: String,
        forceRefresh: Boolean,
        allowTokenRetry: Boolean = true
    ): Pair<String, String> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            htmlCache[url]?.let { cached ->
                if (now - cached.fetchedAtMs < HTML_CACHE_TTL_MS && !isYgTokenGateHtml(cached.html)) {
                    return cached.html to cached.finalUrl
                }
            }
        }
        val reqBuilder = Request.Builder().url(url).get()
        defaultHtmlHeaders(referer).forEach { (k, v) -> reqBuilder.header(k, v) }
        applyJarCookiesToRequest(reqBuilder, url)
        val (raw, finalUrl) = client.newCall(reqBuilder.build()).execute().use { resp ->
            saveResponseCookiesToJar(resp)
            val bodyText = readBoundedUtf8(resp.body, MAX_HTML_BYTES)
            if (!resp.isSuccessful || bodyText.isBlank()) {
                NetworkStreamLogger.logEndpointFailure(
                    stage = "Megakino.GET",
                    endpointUrl = url,
                    statusCode = resp.code,
                    reason = resp.message.ifBlank { "HTTP ${resp.code}" }
                )
                throw IOException("Megakino nicht erreichbar (HTTP ${resp.code})")
            }
            bodyText to resp.request.url.toString()
        }

        if (isYgTokenGateHtml(raw)) {
            if (allowTokenRetry && performYgTokenHandshake(finalUrl)) {
                return fetchHtmlPageOrThrow(
                    url = url,
                    referer = referer,
                    forceRefresh = true,
                    allowTokenRetry = false
                )
            }
            throw IOException("Megakino Sitzungs-Token konnte nicht initialisiert werden")
        }

        htmlCache[url] = CachedHtml(raw, finalUrl, System.currentTimeMillis())
        return raw to finalUrl
    }

    private fun isYgTokenGateHtml(html: String): Boolean {
        return html.length < 4096 && html.contains("yg=token", ignoreCase = true)
    }

    private fun performYgTokenHandshake(targetPageUrl: String): Boolean {
        val parsed = targetPageUrl.toHttpUrlOrNull() ?: baseUrl.toHttpUrlOrNull() ?: return false
        val defaultPort = okhttp3.HttpUrl.defaultPort(parsed.scheme)
        val portSuffix = if (parsed.port != defaultPort) ":${parsed.port}" else ""
        val tokenUrl = "${parsed.scheme}://${parsed.host}$portSuffix/index.php?yg=token"
        val reqBuilder = Request.Builder()
            .url(tokenUrl)
            .get()
            .header("Referer", targetPageUrl)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
        applyJarCookiesToRequest(reqBuilder, tokenUrl)
        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                saveResponseCookiesToJar(resp)
                resp.code in 200..299
            }
        }.getOrDefault(false)
    }

    private fun postFormHtmlText(
        url: String,
        formFields: Map<String, String>,
        headers: Map<String, String>,
        allowTokenRetry: Boolean = true
    ): String? {
        val formBody = FormBody.Builder().apply {
            formFields.forEach { (k, v) -> add(k, v) }
        }.build()
        val builder = Request.Builder()
            .url(url)
            .post(formBody)
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v)
        }
        if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            applyJarCookiesToRequest(builder, url)
        }
        val raw = runCatching {
            client.newCall(builder.build()).execute().use { resp ->
                saveResponseCookiesToJar(resp)
                if (!resp.isSuccessful) return@use null
                readBoundedUtf8(resp.body, MAX_HTML_BYTES)
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull() ?: return null

        if (isYgTokenGateHtml(raw)) {
            if (allowTokenRetry && performYgTokenHandshake(url)) {
                return postFormHtmlText(url, formFields, headers, allowTokenRetry = false)
            }
            return null
        }
        return raw
    }

    private fun applyJarCookiesToRequest(builder: Request.Builder, url: String) {
        val httpUrl = url.toHttpUrlOrNull() ?: return
        val cookies = client.cookieJar.loadForRequest(httpUrl)
        if (cookies.isNotEmpty()) {
            val cookieHeader = cookies.joinToString("; ") { "${it.name}=${it.value}" }
            builder.header("Cookie", cookieHeader)
        }
    }

    private fun saveResponseCookiesToJar(resp: okhttp3.Response) {
        val cookies = okhttp3.Cookie.parseAll(resp.request.url, resp.headers)
        if (cookies.isNotEmpty()) {
            client.cookieJar.saveFromResponse(resp.request.url, cookies)
        }
    }

    private fun defaultHtmlHeaders(referer: String): Map<String, String> = mapOf(
        "Referer" to referer,
        "User-Agent" to BROWSER_USER_AGENT,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "de-DE,de;q=0.9,en;q=0.8"
    )

    private fun extractImageUrlFromTag(imgTag: String): String? {
        if (imgTag.isBlank()) return null
        val candidates = listOf(
            DATA_SRC_ATTR_REGEX.find(imgTag)?.groupValues?.getOrNull(1),
            SRC_ATTR_REGEX.find(imgTag)?.groupValues?.getOrNull(1)
        )
        return candidates
            .mapNotNull { it?.trim() }
            .firstOrNull {
                it.isNotEmpty() &&
                    !it.startsWith("data:image", ignoreCase = true) &&
                    !it.contains("blank.", ignoreCase = true) &&
                    !it.contains("placeholder", ignoreCase = true)
            }
    }

    private fun isArticleHtmlUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (!pathOnly.endsWith(".html")) return false
        return !lower.contains("/xfsearch/") &&
            !lower.contains("/user/") &&
            !lower.contains("/statistics.html") &&
            !lower.contains("/rules.html") &&
            !lower.contains("/dmca.html") &&
            !lower.contains("/feedback")
    }

    private fun deriveSlugFromUrl(url: String): String {
        val seg = url.substringBefore('?').substringBefore('#').trimEnd('/')
            .substringAfterLast('/')
            .removeSuffix(".html")
        return seg.replace(SLUG_SANITIZE_REGEX, "_").ifBlank { url.hashCode().toString() }
    }

    private fun resolveRelativeUrl(baseUrl: String, rawTarget: String): String? {
        val cleaned = rawTarget.trim().replace("&amp;", "&")
        if (cleaned.isEmpty() ||
            cleaned.startsWith("javascript:", ignoreCase = true) ||
            cleaned.startsWith("data:", ignoreCase = true) ||
            cleaned == "#"
        ) {
            return null
        }
        val parsedBase = baseUrl.toHttpUrlOrNull() ?: return null
        return if (cleaned.startsWith("//")) {
            "${parsedBase.scheme}:$cleaned"
        } else {
            parsedBase.resolve(cleaned)?.toString()
        }
    }

    private fun isNoiseIframeUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("google") ||
            lower.contains("doubleclick") ||
            lower.contains("facebook.") ||
            lower.contains("disqus") ||
            lower.contains("yandex") ||
            lower.contains("cloudflare") ||
            lower.contains("youtube.com") ||
            lower.contains("youtube-nocookie.com") ||
            lower.contains("youtu.be") ||
            lower.contains("vimeo.com") ||
            lower.contains("/antibot/")
    }

    private fun cleanTitleForSearch(title: String): String {
        return title.replace(PAREN_YEAR_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun scoreTitleMatch(query: String, candidateTitle: String, year: Int, url: String): Int {
        val normQuery = normalizeSlugKey(query)
        val normCand = normalizeSlugKey(candidateTitle)
        var score = when {
            normCand == normQuery -> 100
            normCand.contains(normQuery) && normQuery.length >= 4 -> 75
            normQuery.contains(normCand) && normCand.length >= 4 -> 60
            else -> 25
        }
        if (year in 1920..2035 && url.contains(year.toString())) score += 10
        return score
    }

    private fun normalizeSlugKey(raw: String): String {
        return raw.lowercase(Locale.GERMAN)
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
            .replace(NON_ALNUM_LOWER_REGEX, "")
    }

    private fun unescapeHtmlText(raw: String): String {
        if (!raw.contains('&')) return raw
        return runCatching {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrElse {
            raw.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
        }
    }

    private fun readBoundedUtf8(body: ResponseBody?, maxBytes: Int): String {
        if (body == null) return ""
        val bytes = body.byteStream().use { input ->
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
        return String(bytes, Charsets.UTF_8)
    }

    companion object {
        const val DEFAULT_MEGAKINO_BASE_URL = "https://megakino28.com"
        private const val HTML_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_HTML_BYTES = 2 * 1024 * 1024
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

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

        private val POSTER_ANCHOR_CARD_REGEX = Regex(
            """<a\b([^>]*class\s*=\s*['"][^'"]*\bposter\b[^'"]*['"][^>]*)>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val ARTICLE_CARD_REGEX = Regex(
            """<article\b[^>]*>([\s\S]*?)</article>""",
            RegexOption.IGNORE_CASE
        )
        private val HTML_LINK_REGEX = Regex(
            """<a\b[^>]*href\s*=\s*['"]([^'"]+\.html[^'"]*)['"][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val HTML_ARTICLE_HREF_REGEX = Regex(
            """href\s*=\s*['"]([^'"]+\.html[^'"]*)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val HREF_ATTR_REGEX = Regex(
            """href\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val NAV_OR_ALL_LINK_REGEX = Regex(
            """<a\b[^>]*href\s*=\s*['"]([^'"#][^'"]*)['"][^>]*>([\s\S]{1,120}?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val NAV_BLOCK_REGEX = Regex("""<nav\b[\s\S]*?</nav>""", RegexOption.IGNORE_CASE)
        private val FOOTER_BLOCK_REGEX = Regex("""<footer\b[\s\S]*?</footer>""", RegexOption.IGNORE_CASE)
        private val IMG_TAG_REGEX = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val DATA_SRC_ATTR_REGEX = Regex(
            """data-(?:src|lazy-src|original)\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val SRC_ATTR_REGEX = Regex("""\bsrc\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
        private val POSTER_TITLE_REGEX = Regex(
            """class\s*=\s*['"][^'"]*poster__title[^'"]*['"][^>]*>([\s\S]*?)</""",
            RegexOption.IGNORE_CASE
        )
        private val HEADING_TITLE_REGEX = Regex(
            """<h[1-4][^>]*>([\s\S]*?)</h[1-4]>""",
            RegexOption.IGNORE_CASE
        )
        private val ATTR_ALT_TITLE_REGEX = Regex(
            """(?:alt|title)\s*=\s*['"]([^'"]{2,140})['"]""",
            RegexOption.IGNORE_CASE
        )
        private val POSTER_RATING_REGEX = Regex(
            """class\s*=\s*['"][^'"]*(?:poster__label|imdb|rating)[^'"]*['"][^>]*>\s*([0-9][.,][0-9])""",
            RegexOption.IGNORE_CASE
        )
        private val POSTER_TEXT_REGEX = Regex(
            """class\s*=\s*['"][^'"]*poster__text[^'"]*['"][^>]*>([\s\S]*?)</""",
            RegexOption.IGNORE_CASE
        )
        private val SUBTITLE_LI_REGEX = Regex(
            """<li[^>]*>([\s\S]*?)</li>""",
            RegexOption.IGNORE_CASE
        )
        private val NEXT_PAGE_REL_REGEX = Regex(
            """rel\s*=\s*['"]next['"]|class\s*=\s*['"][^'"]*page_next[^'"]*['"]""",
            RegexOption.IGNORE_CASE
        )

        private val PAGE_TEXT_REGEX = Regex(
            """class\s*=\s*['"][^'"]*(?:page__text|fdesc|pmovie__text)[^'"]*['"][^>]*>([\s\S]{10,1600}?)</div>""",
            RegexOption.IGNORE_CASE
        )
        private val META_OG_DESC_REGEX = Regex(
            """<meta\b[^>]*(?:property\s*=\s*['"]og:description['"]|name\s*=\s*['"]description['"])[^>]*content\s*=\s*['"]([^'"]+)['"]|<meta\b[^>]*content\s*=\s*['"]([^'"]+)['"][^>]*(?:property\s*=\s*['"]og:description['"]|name\s*=\s*['"]description['"])""",
            RegexOption.IGNORE_CASE
        )
        private val META_OG_IMAGE_REGEX = Regex(
            """<meta\b[^>]*property\s*=\s*['"]og:image['"][^>]*content\s*=\s*['"]([^'"]+)['"]|<meta\b[^>]*content\s*=\s*['"]([^'"]+)['"][^>]*property\s*=\s*['"]og:image['"]""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_POSTER_IMG_REGEX = Regex(
            """class\s*=\s*['"][^'"]*(?:pmovie__poster|page__poster|fposter)[^'"]*['"][\s\S]{0,400}?(<img\b[^>]*>)""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_YEAR_REGEX = Regex("""\b((?:19|20)\d{2})\b""")
        private val YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")
        private val RUNTIME_REGEX = Regex("""\b(\d{2,3})\s*(?:min\.?|minuten)\b""", RegexOption.IGNORE_CASE)
        private val DETAIL_RATING_REGEX = Regex(
            """(?:IMDb|Bewertung|Rating)[^0-9]{0,24}([0-9][.,][0-9])|class\s*=\s*['"][^'"]*(?:imdb|rating)[^'"]*['"][^>]*>\s*([0-9][.,][0-9])""",
            RegexOption.IGNORE_CASE
        )

        private val DLE_CONTENT_START_REGEX = Regex(
            """<div\b[^>]*\bid\s*=\s*['"]dle-content['"][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val FOOTER_OPEN_REGEX = Regex("""<footer\b""", RegexOption.IGNORE_CASE)
        private val RELATED_SECTION_REGEX = Regex(
            """<(?:section|div)\b[^>]*class\s*=\s*['"][^'"]*pmovie__related[^'"]*['"]""",
            RegexOption.IGNORE_CASE
        )
        private val COMMENTS_SECTION_REGEX = Regex(
            """<(?:section|div|form)\b[^>]*(?:id\s*=\s*['"]dle-comments[^'"]*['"]|class\s*=\s*['"][^'"]*page__comments[^'"]*['"])""",
            RegexOption.IGNORE_CASE
        )
        private val H1_TITLE_REGEX = Regex("""<h1\b[^>]*>([\s\S]{1,200}?)</h1>""", RegexOption.IGNORE_CASE)

        private val IFRAME_TAG_REGEX = Regex(
            """<iframe\b([^>]*)>""",
            RegexOption.IGNORE_CASE
        )
        private val IFRAME_PLAIN_SRC_REGEX = Regex(
            """(?<![-\w])src\s*=\s*(?:['"]([^'"]+)['"]|([^\s>'"]+))""",
            RegexOption.IGNORE_CASE
        )
        private val EMBED_ATTR_URL_REGEX = Regex(
            """(?:data-src|data-url|data-player-url|data-link|data-embed|data-href)\s*=\s*['"]((?:https?:)?//[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val HOSTER_URL_IN_SCRIPT_REGEX = Regex(
            """https?:(?:\\/|/)+[A-Za-z0-9.-]*(?:voe\.|gxplayer\.|dood\.|d000d|doodstream|myvidplay|filemoon|streamwish|vidguard|mixdrop|streamtape|vidoza|speedfiles|jilliandescribecompany|thomaswhyfriend|christophertoauto|mikaylaarealike|susanexpectcare|arianathankspecial|shannoncoldalready)[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%\\-]*""",
            RegexOption.IGNORE_CASE
        )
        private val TABS_SELECT_BLOCK_REGEX = Regex(
            """<div\b[^>]*class\s*=\s*['"][^'"]*tabs-block__select[^'"]*['"][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        )
        private val SPAN_TAB_REGEX = Regex(
            """<span\b[^>]*>([\s\S]{1,80}?)</span>""",
            RegexOption.IGNORE_CASE
        )
        private val PLAYER_TAB_LABEL_REGEX = Regex(
            """class\s*=\s*['"][^'"]*(?:tabs-b|player-tab|pm-video__tab)[^'"]*['"][^>]*>([\s\S]*?)</""",
            RegexOption.IGNORE_CASE
        )

        private val SELECT_BLOCK_REGEX = Regex(
            """<select\b([^>]*)>([\s\S]*?)</select>""",
            RegexOption.IGNORE_CASE
        )
        private val CLASS_ATTR_REGEX = Regex(
            """\bclass\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val ID_ATTR_REGEX = Regex(
            """\bid\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val DATA_PLAYER_ONLY_REGEX = Regex(
            """(?:data-player|data-hoster)\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val OPTION_TAG_REGEX = Regex(
            """<option\b([^>]*)>([\s\S]*?)</option>""",
            RegexOption.IGNORE_CASE
        )
        private val PLAIN_VALUE_ATTR_REGEX = Regex(
            """\bvalue\s*=\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val VALUE_OR_DATA_URL_REGEX = Regex(
            """(?:value|data-src|data-url)\s*=\s*['"]((?:https?:)?//[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val EPISODE_ELEMENT_REGEX = Regex(
            """<(?:a|li|button|div|span)\b([^>]*(?:data-src|data-url|data-link|data-embed|data-file)[^>]*)>([\s\S]{0,120}?)</(?:a|li|button|div|span)>""",
            RegexOption.IGNORE_CASE
        )
        private val DATA_EMBED_ATTR_REGEX = Regex(
            """(?:data-src|data-url|data-link|data-embed|data-file)\s*=\s*['"]((?:https?:)?//[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val EPISODE_INLINE_BLOCK_REGEX = Regex(
            """(?:S(\d{1,2})\s*E(\d{1,3})|(?:Ep|Folge|Episode)\s*(\d{1,3}))\b[\s\S]{0,500}?(?:src|data-src|data-url|value)\s*=\s*['"]((?:https?:)?//[^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )
        private val S_E_PAIR_REGEX = Regex(
            """S0?(\d{1,2})\s*E0?(\d{1,3})\b|\b(\d{1,2})\s*x\s*0?(\d{1,3})\b""",
            RegexOption.IGNORE_CASE
        )
        private val EP_ID_KEY_REGEX = Regex(
            """^(?:s0?(\d{1,2})[_-]?)?ep?0?(\d{1,3})$""",
            RegexOption.IGNORE_CASE
        )
        private val EP_ONLY_REGEX = Regex(
            """(?:Ep|Folge|Episode|Teil)\s*\.?\s*0?(\d{1,3})\b|^0?(\d{1,3})$""",
            RegexOption.IGNORE_CASE
        )
        private val SEASON_FLEXIBLE_REGEX = Regex(
            """(?:Staffel|Season)\s*[-:.]?\s*0?(\d{1,2})\b|\b0?(\d{1,2})\.?\s*[- ]?\s*(?:Staffel|Season)\b""",
            RegexOption.IGNORE_CASE
        )
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val SLUG_SANITIZE_REGEX = Regex("[^A-Za-z0-9_-]")
        private val PAREN_YEAR_REGEX = Regex("""\(\s*(19|20)\d{2}\s*\)""")
        private val NON_ALNUM_LOWER_REGEX = Regex("[^a-z0-9]")
    }
}
