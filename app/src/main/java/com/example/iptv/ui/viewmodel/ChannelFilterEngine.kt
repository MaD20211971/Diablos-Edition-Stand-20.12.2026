package com.example.iptv.ui.viewmodel

import com.example.iptv.data.country.CountryResolver
import com.example.iptv.data.country.DachMasterDatabase
import com.example.iptv.data.country.DachMatchResult
import com.example.iptv.data.country.NaturalOrderComparator
import com.example.iptv.data.country.StreamQualityRanker
import com.example.iptv.data.model.ChannelItem
import com.example.iptv.data.model.ChannelSortMode
import com.example.iptv.data.model.ContentType
import com.example.iptv.data.parser.ContentClassifier
import com.example.iptv.util.FastLruCache

data class ChannelBadgeCounts(
    val liveCount: Int = 0,
    val favoriteCount: Int = 0,
    val sportCount: Int = 0,
    val adultCount: Int = 0,
    val internationalCount: Int = 0,
    val radioCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val docCount: Int = 0
)

/**
 * Background-threaded high-performance filter & sort engine.
 * Moves all expensive linear iterations, regular expressions, and sorting
 * off the Android Main/UI Thread onto background dispatchers to prevent
 * UI freezes, jank, and Android ANR ("Application Not Responding") dialogs.
 */
object ChannelFilterEngine {

    private val NON_DE_COUNTRIES = setOf(
        "EXYU", "TR", "UK", "US", "IT", "FR", "ES", "CA", "IN", "AF", "PL", "NL", "AL", "ALB", "AR", "RU", "PT", "BR", "GR", "RO", "SE", "BE", "CZ", "BG", "LATAM"
    )

    private val COUNTRY_DELIMITERS = charArrayOf(':', ' ', '|', '-', '/', '*', '•', '┃', '║', ']', ')', '.')
    private val DACH_CODES = setOf("DE", "AT", "CH")
    private val UK_CODES = setOf("UK", "GB")
    private val OTHER_RAW_CODES = setOf("OTHER", "INT")
    private val DACH_AND_META_CODES = setOf("DE", "AT", "CH", "ADULT", "UNKNOWN", "CONFLICT")
    private val EXPLICIT_FOREIGN_SKIP_CODES = setOf("OTHER", "SPORT", "VIP", "UNKNOWN", "DE", "AT", "CH")
    private val EXYU_RAW_CODES = setOf("EXYU", "YU", "SRB", "HRV", "BIH", "MK", "SLO", "MNE", "CRO")
    private val EXYU_NORM_CODES = setOf("EXYU", "YU")
    private val ALB_CODES = setOf("ALB", "AL")
    private val PT_CODES = setOf("PT", "BR")
    private val SE_CODES = setOf("SE", "NO", "DK", "FI")
    private val CZ_CODES = setOf("CZ", "SK")

    private val KNOWN_COUNTRY_CODE_SET: Set<String> by lazy {
        ContentClassifier.ALL_KNOWN_COUNTRIES.map { it.code.trim().uppercase() }.toSet()
    }

    /**
     * Checks if a group title starts with a delimited country token (e.g. "DE:", "DE |", "(DE)", "[DE]", "EU DE ")
     * without false-positive substring matches like "DE" matching "DENMARK" or "CH" matching "CHINA" / "CHILE".
     */
    internal fun hasCountryPrefixToken(groupUpper: String, code: String): Boolean {
        val g = groupUpper.trim()
        if (g.isEmpty()) return false
        if (g == code) return true
        if (g.startsWith(code) && g.length > code.length && g[code.length] in COUNTRY_DELIMITERS) {
            return true
        }
        return matchesWrappedPrefix(g, "($code)") ||
            matchesWrappedPrefix(g, "[$code]") ||
            matchesWrappedPrefix(g, "|$code|") ||
            matchesWrappedPrefix(g, "EU $code") ||
            matchesWrappedPrefix(g, "EU|$code") ||
            matchesWrappedPrefix(g, "EU-$code") ||
            matchesWrappedPrefix(g, "EU | $code")
    }

    private fun matchesWrappedPrefix(g: String, prefix: String): Boolean {
        return g == prefix || (g.startsWith(prefix) && (g.length == prefix.length || g[prefix.length] in COUNTRY_DELIMITERS))
    }

    /**
     * Strict disabled-country check with guaranteed ADULT isolation when "ADULT" is disabled.
     */
    fun isChannelDisabled(item: ChannelItem, disabledCountries: Set<String>): Boolean {
        if (disabledCountries.isEmpty()) return false
        val norm = item.normalizedCountryCode.trim().uppercase()
        if (norm in disabledCountries) return true
        val raw = item.countryCode.trim().uppercase()
        if (raw.isNotBlank() && raw in disabledCountries) return true
        if ("ADULT" in disabledCountries) {
            val isAt = ContentClassifier.isAtOrAustriaContent("", item.groupTitle) || raw == "AT" || norm == "AT"
            if (!isAt && (raw == "ADULT" || norm == "ADULT" || ContentClassifier.isAdultGroup(item.groupTitle))) {
                return true
            }
        }
        return false
    }

    /**
     * Unified country matcher used consistently by CountrySelector, selectCountry(), Live-TV, Movies, Series & Radio.
     */
    fun matchesCountrySelection(item: ChannelItem, targetCountryRaw: String): Boolean {
        val target = targetCountryRaw.trim().uppercase().replace("-", "")
        if (target.isBlank() || target == "ALLE" || target == "ALL") return true

        val rawCode = item.countryCode.trim().uppercase()
        val normCode = item.normalizedCountryCode.trim().uppercase()
        val groupUpper = item.groupTitle.trim().uppercase()
        val detectedGroupCountry = ContentClassifier.detectCountryForGroup(item.groupTitle)
        val isAtGroup = ContentClassifier.isAtOrAustriaContent("", item.groupTitle)
        val isAdult = !isAtGroup && rawCode != "AT" && normCode != "AT" &&
            (rawCode == "ADULT" || normCode == "ADULT" || ContentClassifier.isAdultGroup(item.groupTitle))

        return when (target) {
            "ADULT" -> isAdult
            "DE" -> !isAdult && (
                extractSortKey(item).effectiveCountry == "DE" ||
                rawCode == "DE" || normCode == "DE" ||
                detectedGroupCountry == "DE" ||
                hasCountryPrefixToken(groupUpper, "DE") ||
                hasCountryPrefixToken(groupUpper, "GER") ||
                hasCountryPrefixToken(groupUpper, "DEU")
            )
            "AT" -> !isAdult && (
                extractSortKey(item).effectiveCountry == "AT" ||
                isAtGroup ||
                rawCode == "AT" || normCode == "AT" ||
                detectedGroupCountry == "AT" ||
                hasCountryPrefixToken(groupUpper, "AT") ||
                hasCountryPrefixToken(groupUpper, "AUT") ||
                groupUpper.contains("AUSTRIA") ||
                groupUpper.contains("ÖSTERREICH") ||
                groupUpper.contains("OESTERREICH")
            )
            "CH" -> !isAdult && (
                extractSortKey(item).effectiveCountry == "CH" ||
                rawCode == "CH" || normCode == "CH" ||
                detectedGroupCountry == "CH" ||
                hasCountryPrefixToken(groupUpper, "CH") ||
                hasCountryPrefixToken(groupUpper, "SUI") ||
                groupUpper.contains("SCHWEIZ") ||
                groupUpper.contains("SWISS") ||
                groupUpper.contains("SWITZERLAND")
            )
            "US" -> !isAdult && (
                rawCode == "US" || normCode == "US" ||
                detectedGroupCountry == "US" ||
                hasCountryPrefixToken(groupUpper, "US") ||
                hasCountryPrefixToken(groupUpper, "USA") ||
                groupUpper.contains("UNITED STATES")
            )
            "UK", "GB" -> !isAdult && (
                rawCode in UK_CODES ||
                normCode in UK_CODES ||
                detectedGroupCountry == "UK" ||
                hasCountryPrefixToken(groupUpper, "UK") ||
                hasCountryPrefixToken(groupUpper, "GB") ||
                groupUpper.contains("UNITED KINGDOM") ||
                groupUpper.contains("BRITISH")
            )
            "SPORT" -> !isAdult && (
                item.genre == "SPORT" ||
                rawCode == "SPORT" || normCode == "SPORT" ||
                com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(item.groupTitle).normalizedGenre == com.example.iptv.data.category.NormalizedGenre.SPORT ||
                ContentClassifier.isSportContent(item.name, item.groupTitle) ||
                groupUpper.contains("SPORT")
            )
            "UNKNOWN" -> !isAdult && (normCode == "UNKNOWN" || item.classificationStatus == "UNKNOWN" || rawCode == "UNKNOWN")
            "CONFLICT" -> normCode == "CONFLICT" || item.classificationStatus == "CONFLICT" || rawCode == "CONFLICT"
            "OTHER", "INT", "INTERNATIONAL" -> !isAdult && (
                normCode == "OTHER" || rawCode in OTHER_RAW_CODES ||
                rawCode in NON_DE_COUNTRIES ||
                (!item.isDach && normCode !in DACH_AND_META_CODES)
            )
            "EXYU" -> !isAdult && (
                rawCode in EXYU_RAW_CODES ||
                normCode in EXYU_NORM_CODES ||
                detectedGroupCountry == "EXYU"
            )
            "ALB", "AL" -> !isAdult && (
                rawCode in ALB_CODES ||
                normCode in ALB_CODES ||
                detectedGroupCountry in ALB_CODES
            )
            "PT" -> !isAdult && (
                rawCode in PT_CODES ||
                normCode in PT_CODES ||
                detectedGroupCountry in PT_CODES
            )
            "SE" -> !isAdult && (
                rawCode in SE_CODES ||
                normCode in SE_CODES ||
                detectedGroupCountry in SE_CODES
            )
            "CZ" -> !isAdult && (
                rawCode in CZ_CODES ||
                normCode in CZ_CODES ||
                detectedGroupCountry in CZ_CODES
            )
            else -> !isAdult && (
                rawCode == target ||
                normCode == target ||
                detectedGroupCountry == target ||
                hasCountryPrefixToken(groupUpper, target)
            )
        }
    }

    fun calculateBadgeCounts(channels: List<ChannelItem>): ChannelBadgeCounts {
        var live = 0
        var fav = 0
        var sport = 0
        var adult = 0
        var intl = 0
        var radio = 0
        var movie = 0
        var series = 0
        var doc = 0

        for (ch in channels) {
            if (ContentClassifier.isDocumentaryContent(ch.name, ch.groupTitle)) {
                doc++
            }
            when (ch.type) {
                ContentType.LIVE_TV -> {
                    val isSport = ContentClassifier.isSportContent(ch.name, ch.groupTitle)
                    val isAt = ContentClassifier.isAtOrAustriaContent("", ch.groupTitle) || ch.countryCode.uppercase() == "AT" || ch.normalizedCountryCode == "AT"
                    val isAdult = !isAt && (ContentClassifier.isAdultGroup(ch.groupTitle) || ch.countryCode.equals("ADULT", ignoreCase = true))
                    if (ch.isFavorite) fav++
                    if (isSport) sport++
                    if (isAdult) adult++
                    live++
                    if (!isSport && !isAdult && (ch.countryCode in NON_DE_COUNTRIES || (!ch.isDach && ch.countryCode != "DE" && ch.countryCode != "AT" && ch.countryCode != "CH"))) {
                        intl++
                    }
                }
                ContentType.RADIO -> radio++
                ContentType.MOVIE -> movie++
                ContentType.SERIES -> series++
                ContentType.UNKNOWN -> live++
            }
        }

        return ChannelBadgeCounts(
            liveCount = live,
            favoriteCount = fav,
            sportCount = sport,
            adultCount = adult,
            internationalCount = intl,
            radioCount = radio,
            movieCount = movie,
            seriesCount = series,
            docCount = doc
        )
    }

    fun extractCategories(
        channels: List<ChannelItem>,
        selectedTab: MainTab,
        disabledCountries: Set<String> = emptySet()
    ): List<String> {
        val visibleChannels = if (disabledCountries.isEmpty()) {
            channels
        } else {
            channels.filter { !isChannelDisabled(it, disabledCountries) }
        }
        val targetChannels = when (selectedTab) {
            MainTab.LIVE_TV -> visibleChannels.filter { it.type == ContentType.LIVE_TV }
            MainTab.MOVIES -> visibleChannels.filter { it.type == ContentType.MOVIE }
            MainTab.SERIES -> visibleChannels.filter { it.type == ContentType.SERIES }
            MainTab.RADIO -> visibleChannels.filter { it.type == ContentType.RADIO }
            else -> visibleChannels
        }
        val rawCategories = targetChannels.map { it.groupTitle }.filter { it.isNotBlank() }.toMutableList()
        if ("ADULT" !in disabledCountries) {
            val hasAdult = targetChannels.any {
                !ContentClassifier.isAtOrAustriaContent("", it.groupTitle) && it.countryCode.uppercase() != "AT" &&
                (it.countryCode.equals("ADULT", ignoreCase = true) || ContentClassifier.isAdultGroup(it.groupTitle))
            }
            if (hasAdult && rawCategories.none { ContentClassifier.detectCountryForGroup(it) == "ADULT" || it.contains("ADULT", ignoreCase = true) || it.contains("XXX", ignoreCase = true) }) {
                rawCategories.add(if (selectedTab == MainTab.MOVIES) "ADULT | Filme" else "ADULT | Live TV")
            }
        }
        return ContentClassifier.sortCategoriesWithDachPriority(rawCategories.distinct())
    }

    /**
     * Builds structured provider category hierarchy.
     * Preserves provider category naming 1:1, organizing parent and child sub-groups.
     */
    fun extractProviderCategoryHierarchy(channels: List<ChannelItem>, selectedTab: MainTab): List<com.example.iptv.data.category.ProviderCategoryGroup> {
        val targetChannels = when (selectedTab) {
            MainTab.LIVE_TV -> channels.filter { it.type == ContentType.LIVE_TV }
            MainTab.MOVIES -> channels.filter { it.type == ContentType.MOVIE }
            MainTab.SERIES -> channels.filter { it.type == ContentType.SERIES }
            MainTab.RADIO -> channels.filter { it.type == ContentType.RADIO }
            else -> channels
        }
        return com.example.iptv.data.category.ProviderCategoryEngine.buildCategoryHierarchy(targetChannels)
    }

    fun filterAndSortLiveChannels(
        allChannels: List<ChannelItem>,
        searchQuery: String,
        selectedCategory: String,
        hiddenChannelIds: Set<String> = emptySet(),
        disabledCountries: Set<String> = emptySet(),
        sortMode: ChannelSortMode = ChannelSortMode.DACH_CANONICAL
    ): List<ChannelItem> {
        val nonHeaderChannels = allChannels.filter {
            !ContentClassifier.isHeaderOrDividerChannel(it.name, it.streamUrl, it.groupTitle) &&
            (hiddenChannelIds.isEmpty() || it.id !in hiddenChannelIds) &&
            !isChannelDisabled(it, disabledCountries)
        }
        val candidates = if (selectedCategory == "ADULT" || selectedCategory.contains("ADULT", ignoreCase = true) || selectedCategory.contains("XXX", ignoreCase = true) || selectedCategory == "18+ / Adult") {
            nonHeaderChannels
        } else if (nonHeaderChannels.any { it.type == ContentType.LIVE_TV }) {
            nonHeaderChannels.filter { it.type == ContentType.LIVE_TV }
        } else {
            nonHeaderChannels
        }

        val exactMatches = candidates.filter {
            it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
            (it.providerCategory != null && it.providerCategory.equals(selectedCategory, ignoreCase = true)) ||
            (it.subCategory.isNotBlank() && it.subCategory.equals(selectedCategory, ignoreCase = true))
        }
        val parentMatches = if (exactMatches.isEmpty()) {
            candidates.filter {
                it.parentCategory.equals(selectedCategory, ignoreCase = true) ||
                com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).parentCategory.equals(selectedCategory, ignoreCase = true)
            }
        } else {
            emptyList()
        }

        val list = when {
            // 1. Exact match against raw group title, provider category, or subCategory (1:1 preservation)
            exactMatches.isNotEmpty() -> exactMatches
            // 2. Hierarchical parent category match (e.g. user selected root "DE: Deutschland", "AT: Österreich", etc.)
            parentMatches.isNotEmpty() -> parentMatches
            selectedCategory == "FAVORITEN" || selectedCategory == "FAVORITES" -> {
                candidates.filter { it.isFavorite }
            }
            selectedCategory == "ALLE" || selectedCategory.isBlank() -> {
                candidates
            }
            selectedCategory == "SPORT" || selectedCategory == "SPORTS" -> {
                candidates.filter {
                    it.genre == "SPORT" ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).normalizedGenre == com.example.iptv.data.category.NormalizedGenre.SPORT ||
                    ContentClassifier.isSportContent(it.name, it.groupTitle) ||
                    it.groupTitle.contains("SPORT", ignoreCase = true) ||
                    it.countryCode.uppercase() == "SPORT"
                }
            }
            selectedCategory == "CINEMA" || selectedCategory == "KINO" || selectedCategory == "MOVIES" || selectedCategory == "FILME" -> {
                candidates.filter {
                    it.genre == "CINEMA" ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).normalizedGenre == com.example.iptv.data.category.NormalizedGenre.CINEMA ||
                    it.groupTitle.contains("CINEMA", ignoreCase = true) ||
                    it.groupTitle.contains("KINO", ignoreCase = true) ||
                    it.groupTitle.contains("MOVIES", ignoreCase = true) ||
                    it.groupTitle.contains("FILME", ignoreCase = true)
                }
            }
            selectedCategory == "NEWS" || selectedCategory == "NACHRICHTEN" -> {
                candidates.filter {
                    it.genre == "NEWS" ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).normalizedGenre == com.example.iptv.data.category.NormalizedGenre.NEWS ||
                    it.groupTitle.contains("NEWS", ignoreCase = true) ||
                    it.groupTitle.contains("NACHRICHTEN", ignoreCase = true) ||
                    it.groupTitle.contains("INFO", ignoreCase = true)
                }
            }
            selectedCategory == "ENTERTAINMENT" || selectedCategory == "UNTERHALTUNG" -> {
                candidates.filter {
                    it.genre == "ENTERTAINMENT" ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).normalizedGenre == com.example.iptv.data.category.NormalizedGenre.ENTERTAINMENT ||
                    it.groupTitle.contains("ENTERTAINMENT", ignoreCase = true) ||
                    it.groupTitle.contains("UNTERHALTUNG", ignoreCase = true)
                }
            }
            selectedCategory == "ADULT" || selectedCategory.startsWith("ADULT", ignoreCase = true) || selectedCategory.contains("ADULT", ignoreCase = true) || selectedCategory == "18+ / Adult" || selectedCategory.contains("XXX", ignoreCase = true) || selectedCategory.contains("18+", ignoreCase = true) -> {
                candidates.filter {
                    !ContentClassifier.isAtOrAustriaContent("", it.groupTitle) &&
                    it.countryCode.uppercase() != "AT" && it.normalizedCountryCode != "AT" &&
                    (it.countryCode.uppercase() == "ADULT" ||
                     it.normalizedCountryCode == "ADULT" ||
                     ContentClassifier.isAdultGroup(it.groupTitle))
                }
            }
            // Country: US (USA)
            selectedCategory == "US" || selectedCategory in listOf("US:", "US :", "US: USA", "USA", "UNITED STATES") -> {
                candidates.filter { matchesCountrySelection(it, "US") }
            }
            // Country: UK (GB / Great Britain)
            selectedCategory == "UK" || selectedCategory in listOf("UK:", "UK :", "UK: GB", "GB", "UNITED KINGDOM", "ENGLAND") -> {
                candidates.filter { matchesCountrySelection(it, "UK") }
            }
            // Country: Deutschland (Priority #1: DE:)
            selectedCategory == "DE" || selectedCategory in listOf("DE:", "DE :", "DE: DEUTSCHLAND", "DEUTSCHLAND", "DE: GERMANY", "GERMANY") -> {
                candidates.filter { matchesCountrySelection(it, "DE") }
            }
            // Country: Österreich (Priority #2: AT:)
            selectedCategory == "AT" || selectedCategory in listOf("AT:", "AT :", "AT: ÖSTERREICH", "ÖSTERREICH", "AUSTRIA", "AT: AUSTRIA") ||
            selectedCategory.contains("AUSTRIA", ignoreCase = true) || selectedCategory.contains("ÖSTERREICH", ignoreCase = true) -> {
                candidates.filter { matchesCountrySelection(it, "AT") }
            }
            // Country: Schweiz (Priority #3: CH:)
            selectedCategory == "CH" || selectedCategory in listOf("CH:", "CH :", "CH: SCHWEIZ", "SCHWEIZ", "CH: SWITZERLAND", "SWITZERLAND") -> {
                candidates.filter { matchesCountrySelection(it, "CH") }
            }
            // Country: UNKNOWN (Nicht zugeordnet)
            selectedCategory in listOf("UNKNOWN", "NICHT ZUGEORDNET", "❓ NICHT ZUGEORDNET", "?") -> {
                candidates.filter { matchesCountrySelection(it, "UNKNOWN") }
            }
            // Country: CONFLICT (Widersprüchliche Metadaten)
            selectedCategory in listOf("CONFLICT", "KONFLIKTE", "⚠️ KONFLIKTE") -> {
                candidates.filter { matchesCountrySelection(it, "CONFLICT") }
            }
            // Country: OTHER / INTERNATIONAL
            selectedCategory in listOf("OTHER", "INTERNATIONAL", "INT", "INT: ALL", "🌍 INTERNATIONAL / ANDERE", "WEITERE LÄNDER") -> {
                candidates.filter { matchesCountrySelection(it, "OTHER") }
            }
            selectedCategory.length in 2..6 && selectedCategory.all { it.isLetter() || it == '-' } -> {
                val target = selectedCategory.uppercase().replace("-", "")
                candidates.filter { matchesCountrySelection(it, target) }
            }
            selectedCategory.startsWith("INT:") -> {
                val targetCountry = selectedCategory.removePrefix("INT:").trim().uppercase().replace("-", "")
                candidates.filter { matchesCountrySelection(it, targetCountry) }
            }
            selectedCategory in listOf("RADIO", "FILME", "SERIEN") -> {
                candidates.filter { !ContentClassifier.isAdultGroup(it.groupTitle) }
            }
            else -> {
                candidates.filter {
                    it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
                    it.groupTitle.contains(selectedCategory, ignoreCase = true) ||
                    it.subCategory.equals(selectedCategory, ignoreCase = true) ||
                    it.parentCategory.equals(selectedCategory, ignoreCase = true)
                }
            }
        }

        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            val scoredList = list.mapNotNull { item ->
                val key = extractSortKey(item)
                val score = ContentClassifier.calculateSearchRelevance(
                    name = key.item.name,
                    groupTitle = key.item.groupTitle,
                    cleanSortTitle = key.item.cleanSortTitle,
                    isFavorite = key.item.isFavorite,
                    contentType = key.item.type,
                    countryCode = key.effectiveCountry,
                    isDach = key.item.isDach,
                    liveTvSortRank = key.liveTvSortRank,
                    vodLanguageRank = key.item.vodLanguageRank,
                    query = q
                )
                if (score > -50000) Pair(key, score) else null
            }
            return scoredList.sortedWith(
                compareByDescending<Pair<LiveChannelSortKey, Int>> { it.second }
                    .thenBy { it.first.dachCountryRank }
                    .thenBy { it.first.liveTvSortRank }
                    .thenBy(NaturalOrderComparator) { it.first.canonicalChannelId }
                    .thenBy { it.first.qualityRank }
                    .thenBy(NaturalOrderComparator) { it.first.cleanTitle }
            ).map { it.first.item }
        }

        val isFavoritesOnly = selectedCategory == "FAVORITEN" || selectedCategory == "FAVORITES"
        val keys = list.map { extractSortKey(it) }

        val comparator: Comparator<LiveChannelSortKey> = when (sortMode) {
            ChannelSortMode.DACH_CANONICAL -> {
                compareBy<LiveChannelSortKey> { if (isFavoritesOnly) 0 else if (it.item.isFavorite) 0 else 1 }
                    .thenBy { it.dachCountryRank }
                    .thenBy { it.liveTvSortRank }
                    .thenBy(NaturalOrderComparator) { it.canonicalChannelId }
                    .thenBy { it.qualityRank }
                    .thenBy(NaturalOrderComparator) { it.cleanTitle }
            }
            ChannelSortMode.POPULARITY -> {
                compareBy<LiveChannelSortKey> { if (isFavoritesOnly) 0 else if (it.item.isFavorite) 0 else 1 }
                    .thenBy { it.dachCountryRank }
                    .thenBy { it.popularityRank }
                    .thenBy { it.liveTvSortRank }
                    .thenBy(NaturalOrderComparator) { it.canonicalChannelId }
                    .thenBy { it.qualityRank }
                    .thenBy(NaturalOrderComparator) { it.cleanTitle }
            }
            ChannelSortMode.ALPHABETICAL -> {
                compareBy<LiveChannelSortKey> { if (isFavoritesOnly) 0 else if (it.item.isFavorite) 0 else 1 }
                    .thenBy { it.dachCountryRank }
                    .thenBy(NaturalOrderComparator) { it.cleanTitle }
                    .thenBy { it.qualityRank }
            }
            ChannelSortMode.QUALITY -> {
                compareBy<LiveChannelSortKey> { if (isFavoritesOnly) 0 else if (it.item.isFavorite) 0 else 1 }
                    .thenBy { it.dachCountryRank }
                    .thenBy { it.qualityRank }
                    .thenBy { it.liveTvSortRank }
                    .thenBy(NaturalOrderComparator) { it.canonicalChannelId }
                    .thenBy(NaturalOrderComparator) { it.cleanTitle }
            }
            ChannelSortMode.PROVIDER_GROUPS -> {
                compareBy<LiveChannelSortKey> { if (isFavoritesOnly) 0 else if (it.item.isFavorite) 0 else 1 }
                    .thenBy { it.dachCountryRank }
                    .thenBy { it.categoryPriority }
                    .thenBy { if (it.item.providerSortOrder > 0) it.item.providerSortOrder else Int.MAX_VALUE }
                    .thenBy { it.categorySubRank }
                    .thenBy { it.groupTitle }
                    .thenBy { it.liveTvSortRank }
                    .thenBy(NaturalOrderComparator) { it.canonicalChannelId }
                    .thenBy { it.qualityRank }
                    .thenBy(NaturalOrderComparator) { it.cleanTitle }
            }
        }

        return keys.sortedWith(comparator).map { it.item }
    }

    private data class LiveChannelSortKey(
        val item: ChannelItem,
        val effectiveCountry: String,
        val dachCountryRank: Int,
        val canonicalChannelId: String,
        val popularityRank: Int,
        val liveTvSortRank: Int,
        val qualityRank: Int,
        val cleanTitle: String,
        val categoryPriority: Int,
        val categorySubRank: Int,
        val groupTitle: String
    )

    private val sortKeyCache = FastLruCache<String, LiveChannelSortKey>(16384)

    fun clearCache() {
        sortKeyCache.evictAll()
    }

    /**
     * Resolves the accurate country code for DACH sorting & grouping.
     * Preserves 100% foreign category isolation when a channel is inside an explicit foreign category
     * (e.g., TR, EXYU, US, UK, IT, FR, International), while accurately distinguishing DE (1), AT (2),
     * and CH (3) stations when playlists use generic categories ("Vollprogramm", "Sport", "DE: Allgemein").
     */
    private fun resolveEffectiveCountryCode(item: ChannelItem, dachMatch: DachMatchResult): String {
        if (item.manualCountryOverride && !item.manualCountry.isNullOrBlank()) {
            return item.manualCountry.uppercase().trim()
        }

        val rawGroup = (item.providerCategory ?: item.groupTitle).trim()
        val groupUpper = rawGroup.uppercase()
        if (ContentClassifier.isAdultGroup(rawGroup) && !ContentClassifier.isAtOrAustriaContent("", rawGroup)) {
            return "ADULT"
        }

        val groupCountry = ContentClassifier.detectCountryForGroup(groupUpper)
        val isExplicitForeignGroup = (groupCountry !in EXPLICIT_FOREIGN_SKIP_CODES) ||
            groupUpper.contains("INTERNATIONAL")
        if (isExplicitForeignGroup) {
            return item.normalizedCountryCode
        }

        if (groupCountry == "AT" || item.normalizedCountryCode == "AT") return "AT"
        if (groupCountry == "CH" || item.normalizedCountryCode == "CH") return "CH"

        if (dachMatch.isMatch && dachMatch.channel != null) {
            val masterCountry = dachMatch.channel.countryCode.uppercase()
            if (masterCountry in DACH_CODES) {
                return masterCountry
            }
        }

        if (ContentClassifier.isAtOrAustriaContent(item.name, rawGroup)) {
            return "AT"
        }

        val resolved = CountryResolver.resolve(
            title = item.name,
            groupTitle = rawGroup,
            tvgCountry = item.tvgCountry,
            tvgId = item.tvgId ?: item.epgId,
            tvgName = item.tvgName,
            ignoreChannelName = false
        )
        if (resolved.countryCode in DACH_CODES && resolved.confidence >= 80) {
            return resolved.countryCode
        }

        return item.normalizedCountryCode
    }

    private fun extractSortKey(item: ChannelItem): LiveChannelSortKey {
        val cacheKey = "${item.id}:${item.name}:${item.groupTitle}:${item.isFavorite}:${item.type}:${item.providerSortOrder}:${item.manualCountryOverride}:${item.manualCountry}"
        val cached = sortKeyCache.get(cacheKey)
        if (cached != null) return cached

        val dachMatch = DachMasterDatabase.findMatch(
            title = item.name,
            tvgName = item.tvgName,
            tvgId = item.tvgId ?: item.epgId
        )
        val canonicalId = if (dachMatch.isMatch && dachMatch.channel != null) {
            dachMatch.channel.channelId
        } else if (item.normalizedChannelId.isNotBlank()) {
            item.normalizedChannelId
        } else {
            item.cleanSortTitle
        }

        val popRank = if (dachMatch.isMatch && dachMatch.channel != null) {
            dachMatch.channel.popularityRank
        } else {
            999
        }

        val effectiveCountry = resolveEffectiveCountryCode(item, dachMatch)
        val dachCountryRank = when (effectiveCountry) {
            "DE" -> 1
            "AT" -> 2
            "CH" -> 3
            "ADULT" -> 4
            else -> 5 + ContentClassifier.getCountrySortRank(effectiveCountry)
        }

        val enrichedItem = if (effectiveCountry in DACH_CODES && (item.countryCode != effectiveCountry || !item.isDach)) {
            item.copy(countryCode = effectiveCountry, isDach = true)
        } else {
            item
        }

        val qRank = StreamQualityRanker.getQualityRank(item.name, item.resolutionBadge)

        val key = LiveChannelSortKey(
            item = enrichedItem,
            effectiveCountry = effectiveCountry,
            dachCountryRank = dachCountryRank,
            canonicalChannelId = canonicalId,
            popularityRank = popRank,
            liveTvSortRank = item.liveTvSortRank,
            qualityRank = qRank,
            cleanTitle = item.cleanSortTitle,
            categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
            categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
            groupTitle = item.groupTitle
        )
        sortKeyCache.put(cacheKey, key)
        return key
    }

    fun filterAndSortMovies(
        allChannels: List<ChannelItem>,
        searchQuery: String,
        selectedCategory: String,
        hiddenChannelIds: Set<String> = emptySet(),
        disabledCountries: Set<String> = emptySet()
    ): List<ChannelItem> {
        var list = allChannels.filter {
            it.type == ContentType.MOVIE &&
            (hiddenChannelIds.isEmpty() || it.id !in hiddenChannelIds) &&
            !isChannelDisabled(it, disabledCountries)
        }
        val selUpper = selectedCategory.trim().uppercase()
        if (selUpper != "ALLE" && selUpper != "FILME" && selUpper != "MOVIES" && selUpper.isNotBlank()) {
            if (selUpper == "FAVORITEN" || selUpper == "FAVORITES") {
                list = list.filter { it.isFavorite }
            } else if (selUpper == "ADULT" || selUpper.contains("ADULT") || selectedCategory == "18+ / Adult" || selUpper.contains("XXX")) {
                list = list.filter { matchesCountrySelection(it, "ADULT") }
            } else if (selUpper in KNOWN_COUNTRY_CODE_SET) {
                list = list.filter { matchesCountrySelection(it, selUpper) }
            } else if (list.any {
                it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
                (it.providerCategory != null && it.providerCategory.equals(selectedCategory, ignoreCase = true)) ||
                (it.subCategory.isNotBlank() && it.subCategory.equals(selectedCategory, ignoreCase = true))
            }) {
                list = list.filter {
                    it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
                    (it.providerCategory != null && it.providerCategory.equals(selectedCategory, ignoreCase = true)) ||
                    (it.subCategory.isNotBlank() && it.subCategory.equals(selectedCategory, ignoreCase = true))
                }
            } else if (list.any {
                it.parentCategory.equals(selectedCategory, ignoreCase = true) ||
                com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).parentCategory.equals(selectedCategory, ignoreCase = true)
            }) {
                list = list.filter {
                    it.parentCategory.equals(selectedCategory, ignoreCase = true) ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).parentCategory.equals(selectedCategory, ignoreCase = true)
                }
            }
        }
        return if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            val scored = list.mapNotNull { item ->
                val cleanTitle = item.cleanSortTitle
                val vodRank = item.vodLanguageRank
                val score = ContentClassifier.calculateSearchRelevance(
                    name = item.name,
                    groupTitle = item.groupTitle,
                    cleanSortTitle = cleanTitle,
                    isFavorite = item.isFavorite,
                    contentType = item.type,
                    countryCode = item.countryCode,
                    isDach = item.isDach,
                    liveTvSortRank = item.liveTvSortRank,
                    vodLanguageRank = vodRank,
                    query = q
                )
                if (score > -50000 || item.plot?.contains(q, ignoreCase = true) == true) {
                    VodSortKey(
                        item = item,
                        score = score,
                        isFavorite = item.isFavorite,
                        vodLanguageRank = vodRank,
                        categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
                        providerSortOrder = if (item.providerSortOrder > 0) item.providerSortOrder else Int.MAX_VALUE,
                        categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
                        groupTitle = item.groupTitle,
                        cleanSortTitle = cleanTitle
                    )
                } else null
            }
            scored.sortedWith(
                compareByDescending<VodSortKey> { it.score }
                    .thenBy { it.vodLanguageRank }
                    .thenBy { it.categoryPriority }
                    .thenBy { it.providerSortOrder }
                    .thenBy { it.categorySubRank }
                    .thenBy { it.groupTitle }
                    .thenBy(NaturalOrderComparator) { it.cleanSortTitle }
            ).map { it.item }
        } else {
            list.map { item ->
                VodSortKey(
                    item = item,
                    score = 0,
                    isFavorite = item.isFavorite,
                    vodLanguageRank = item.vodLanguageRank,
                    categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
                    providerSortOrder = if (item.providerSortOrder > 0) item.providerSortOrder else Int.MAX_VALUE,
                    categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
                    groupTitle = item.groupTitle,
                    cleanSortTitle = item.cleanSortTitle
                )
            }.sortedWith(
                compareByDescending<VodSortKey> { it.isFavorite }
                    .thenBy { it.vodLanguageRank }
                    .thenBy { it.categoryPriority }
                    .thenBy { it.providerSortOrder }
                    .thenBy { it.categorySubRank }
                    .thenBy { it.groupTitle }
                    .thenBy(NaturalOrderComparator) { it.cleanSortTitle }
            ).map { it.item }
        }
    }

    fun filterAndSortSeries(
        allChannels: List<ChannelItem>,
        searchQuery: String,
        selectedCategory: String,
        hiddenChannelIds: Set<String> = emptySet(),
        disabledCountries: Set<String> = emptySet()
    ): List<ChannelItem> {
        var list = allChannels.filter {
            it.type == ContentType.SERIES &&
            (hiddenChannelIds.isEmpty() || it.id !in hiddenChannelIds) &&
            !isChannelDisabled(it, disabledCountries)
        }
        val selUpper = selectedCategory.trim().uppercase()
        if (selUpper != "ALLE" && selUpper != "SERIEN" && selUpper != "SERIES" && selUpper.isNotBlank()) {
            if (selUpper == "FAVORITEN" || selUpper == "FAVORITES") {
                list = list.filter { it.isFavorite }
            } else if (selUpper in KNOWN_COUNTRY_CODE_SET) {
                list = list.filter { matchesCountrySelection(it, selUpper) }
            } else if (list.any {
                it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
                (it.providerCategory != null && it.providerCategory.equals(selectedCategory, ignoreCase = true)) ||
                (it.subCategory.isNotBlank() && it.subCategory.equals(selectedCategory, ignoreCase = true))
            }) {
                list = list.filter {
                    it.groupTitle.equals(selectedCategory, ignoreCase = true) ||
                    (it.providerCategory != null && it.providerCategory.equals(selectedCategory, ignoreCase = true)) ||
                    (it.subCategory.isNotBlank() && it.subCategory.equals(selectedCategory, ignoreCase = true))
                }
            } else if (list.any {
                it.parentCategory.equals(selectedCategory, ignoreCase = true) ||
                com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).parentCategory.equals(selectedCategory, ignoreCase = true)
            }) {
                list = list.filter {
                    it.parentCategory.equals(selectedCategory, ignoreCase = true) ||
                    com.example.iptv.data.category.ProviderCategoryEngine.parseCategory(it.groupTitle).parentCategory.equals(selectedCategory, ignoreCase = true)
                }
            }
        }
        return if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            val scored = list.mapNotNull { item ->
                val cleanTitle = item.cleanSortTitle
                val vodRank = item.vodLanguageRank
                val score = ContentClassifier.calculateSearchRelevance(
                    name = item.name,
                    groupTitle = item.groupTitle,
                    cleanSortTitle = cleanTitle,
                    isFavorite = item.isFavorite,
                    contentType = item.type,
                    countryCode = item.countryCode,
                    isDach = item.isDach,
                    liveTvSortRank = item.liveTvSortRank,
                    vodLanguageRank = vodRank,
                    query = q
                )
                if (score > -50000 || item.seriesTitle?.contains(q, ignoreCase = true) == true) {
                    VodSortKey(
                        item = item,
                        score = score,
                        isFavorite = item.isFavorite,
                        vodLanguageRank = vodRank,
                        categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
                        providerSortOrder = if (item.providerSortOrder > 0) item.providerSortOrder else Int.MAX_VALUE,
                        categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
                        groupTitle = item.groupTitle,
                        cleanSortTitle = cleanTitle
                    )
                } else null
            }
            scored.sortedWith(
                compareByDescending<VodSortKey> { it.score }
                    .thenBy { it.vodLanguageRank }
                    .thenBy { it.categoryPriority }
                    .thenBy { it.providerSortOrder }
                    .thenBy { it.categorySubRank }
                    .thenBy { it.groupTitle }
                    .thenBy(NaturalOrderComparator) { it.cleanSortTitle }
            ).map { it.item }
        } else {
            list.map { item ->
                VodSortKey(
                    item = item,
                    score = 0,
                    isFavorite = item.isFavorite,
                    vodLanguageRank = item.vodLanguageRank,
                    categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
                    providerSortOrder = if (item.providerSortOrder > 0) item.providerSortOrder else Int.MAX_VALUE,
                    categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
                    groupTitle = item.groupTitle,
                    cleanSortTitle = item.cleanSortTitle
                )
            }.sortedWith(
                compareByDescending<VodSortKey> { it.isFavorite }
                    .thenBy { it.vodLanguageRank }
                    .thenBy { it.categoryPriority }
                    .thenBy { it.providerSortOrder }
                    .thenBy { it.categorySubRank }
                    .thenBy { it.groupTitle }
                    .thenBy(NaturalOrderComparator) { it.cleanSortTitle }
            ).map { it.item }
        }
    }

    private data class VodSortKey(
        val item: ChannelItem,
        val score: Int,
        val isFavorite: Boolean,
        val vodLanguageRank: Int,
        val categoryPriority: Int,
        val providerSortOrder: Int,
        val categorySubRank: Int,
        val groupTitle: String,
        val cleanSortTitle: String
    )

    fun filterAndSortRadio(
        allChannels: List<ChannelItem>,
        searchQuery: String,
        selectedCategory: String,
        hiddenChannelIds: Set<String> = emptySet(),
        disabledCountries: Set<String> = emptySet()
    ): List<ChannelItem> {
        var list = allChannels.filter {
            it.type == ContentType.RADIO &&
            (hiddenChannelIds.isEmpty() || it.id !in hiddenChannelIds) &&
            !isChannelDisabled(it, disabledCountries)
        }
        val selUpper = selectedCategory.trim().uppercase()
        if (selUpper != "ALLE" && selUpper != "RADIO" && selUpper.isNotBlank()) {
            if (selUpper == "FAVORITEN" || selUpper == "FAVORITES") {
                list = list.filter { it.isFavorite }
            } else if (selUpper in KNOWN_COUNTRY_CODE_SET) {
                list = list.filter { matchesCountrySelection(it, selUpper) }
            } else if (list.any { it.groupTitle.equals(selectedCategory, ignoreCase = true) }) {
                list = list.filter { it.groupTitle.equals(selectedCategory, ignoreCase = true) }
            }
        }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            list = list.filter {
                it.name.contains(q, ignoreCase = true) ||
                it.groupTitle.contains(q, ignoreCase = true)
            }
        }
        return list.map { item ->
            VodSortKey(
                item = item,
                score = 0,
                isFavorite = item.isFavorite,
                vodLanguageRank = item.dachSortRank,
                categoryPriority = ContentClassifier.getCategoryPriority(item.groupTitle),
                providerSortOrder = if (item.providerSortOrder > 0) item.providerSortOrder else Int.MAX_VALUE,
                categorySubRank = ContentClassifier.getCategorySubRank(item.groupTitle),
                groupTitle = item.groupTitle,
                cleanSortTitle = item.cleanSortTitle
            )
        }.sortedWith(
            compareByDescending<VodSortKey> { it.isFavorite }
                .thenBy { it.vodLanguageRank }
                .thenBy { it.categoryPriority }
                .thenBy { it.categorySubRank }
                .thenBy { it.groupTitle }
                .thenBy(NaturalOrderComparator) { it.cleanSortTitle }
        ).map { it.item }
    }
}
