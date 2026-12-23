package com.example.iptv

import com.example.iptv.data.category.IptvCategoryPrioritizer
import com.example.iptv.data.category.ProviderCategoryEngine
import com.example.iptv.data.model.ChannelItem
import com.example.iptv.data.model.ContentType
import com.example.iptv.data.model.CountryCount
import com.example.iptv.data.model.CountrySummary
import com.example.iptv.data.parser.ContentClassifier
import com.example.iptv.data.sync.DachSyncPriority
import com.example.iptv.ui.viewmodel.ChannelFilterEngine
import com.example.iptv.ui.viewmodel.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IptvCountrySelectorTest {

    @Before
    fun setUp() {
        ChannelFilterEngine.clearCache()
    }

    private fun defaultDisabledCountries(): Set<String> =
        ContentClassifier.ALL_KNOWN_COUNTRIES
            .map { it.code.trim().uppercase() }
            .filter { it !in DachSyncPriority.DEFAULT_DACH_COUNTRIES }
            .toSet()

    private fun channel(
        id: String,
        name: String,
        groupTitle: String,
        countryCode: String,
        type: ContentType = ContentType.LIVE_TV,
        isDach: Boolean = countryCode.uppercase() in setOf("DE", "AT", "CH"),
        genre: String = "",
        classificationStatus: String = "VERIFIED"
    ): ChannelItem = ChannelItem(
        id = id,
        playlistId = "pl_test",
        name = name,
        streamUrl = "https://stream.example.invalid/$id.m3u8",
        groupTitle = groupTitle,
        type = type,
        countryCode = countryCode,
        isDach = isDach,
        genre = genre,
        classificationStatus = classificationStatus
    )

    @Test
    fun defaultPriorityAndDisabledCountries_strictlyDachOnly_adultDisabled() {
        assertEquals(setOf("DE", "AT", "CH"), DachSyncPriority.DEFAULT_DACH_COUNTRIES)
        assertEquals(listOf("DE", "AT", "CH"), IptvCategoryPrioritizer.PRIORITY_COUNTRY_CODES)
        assertEquals(setOf("DE", "AT", "CH"), ProviderCategoryEngine.PRIORITY_COUNTRIES)

        val disabled = defaultDisabledCountries()
        val enabled = ContentClassifier.ALL_KNOWN_COUNTRIES
            .map { it.code.trim().uppercase() }
            .filter { it !in disabled }
            .toSet()

        assertEquals(setOf("DE", "AT", "CH"), enabled)
        assertTrue("ADULT must be disabled by default", "ADULT" in disabled)
        assertTrue("US must be disabled by default", "US" in disabled)
        assertTrue("UK must be disabled by default", "UK" in disabled)
        assertTrue("TR must be disabled by default", "TR" in disabled)
    }

    @Test
    fun adultChannels_strictlyHiddenWhenAdultDisabled_includingPrefixedGroups() {
        val disabled = defaultDisabledCountries()
        val channels = listOf(
            channel("de_1", "Das Erste HD", "DE: Allgemeines", "DE"),
            channel("at_1", "ORF 1 HD", "AT: Österreich", "AT"),
            channel("ch_1", "SRF 1 HD", "CH: Schweiz", "CH"),
            channel("adult_1", "Hustler HD", "XXX | Adult 18+", "ADULT", isDach = false),
            channel("adult_2", "Beate Uhse TV", "DE: ADULT 18+", "DE", isDach = false),
            channel("adult_3", "Redlight HD", "DE: XXX Erotik", "DE", isDach = false),
            channel("adult_4", "Brazzers TV", "US: ADULT 18+", "US", isDach = false),
            channel("adult_movie", "Late Night Movie", "ADULT | Filme", "ADULT", type = ContentType.MOVIE, isDach = false),
            channel("adult_series", "Late Night Series", "XXX Serien", "ADULT", type = ContentType.SERIES, isDach = false)
        )

        // Verify ContentClassifier classifies prefixed adult groups strictly as ADULT
        assertEquals("ADULT", ContentClassifier.detectNormalizedCountryCode("DE", "Beate Uhse TV", "DE: ADULT 18+"))
        assertEquals("ADULT", ContentClassifier.detectNormalizedCountryCode("DE", "Redlight HD", "DE: XXX Erotik"))
        assertEquals("ADULT", ContentClassifier.detectNormalizedCountryCode("US", "Brazzers TV", "US: ADULT 18+"))
        assertEquals("AT", ContentClassifier.detectNormalizedCountryCode("AT", "ORF 1 HD", "AT: Österreich"))

        // With default DACH-only disabled set (ADULT OFF), ZERO adult channels appear anywhere
        val liveAll = ChannelFilterEngine.filterAndSortLiveChannels(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "ALLE",
            disabledCountries = disabled
        )
        assertEquals(setOf("de_1", "at_1", "ch_1"), liveAll.map { it.id }.toSet())

        val liveDe = ChannelFilterEngine.filterAndSortLiveChannels(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "DE",
            disabledCountries = disabled
        )
        assertEquals(listOf("de_1"), liveDe.map { it.id })

        val moviesAll = ChannelFilterEngine.filterAndSortMovies(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "ALLE",
            disabledCountries = disabled
        )
        assertTrue("Adult movies must be hidden when ADULT is OFF", moviesAll.isEmpty())

        val seriesAll = ChannelFilterEngine.filterAndSortSeries(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "ALLE",
            disabledCountries = disabled
        )
        assertTrue("Adult series must be hidden when ADULT is OFF", seriesAll.isEmpty())

        val liveCategories = ChannelFilterEngine.extractCategories(channels, MainTab.LIVE_TV, disabled)
        assertFalse(
            "No ADULT category may appear while ADULT is disabled",
            liveCategories.any { it.contains("ADULT", ignoreCase = true) || it.contains("XXX", ignoreCase = true) }
        )

        // When user explicitly enables ADULT, selecting ADULT shows all adult live channels (excluding AT)
        val disabledWithAdultOn = disabled - "ADULT"
        val liveAdult = ChannelFilterEngine.filterAndSortLiveChannels(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "ADULT",
            disabledCountries = disabledWithAdultOn
        )
        assertTrue(liveAdult.map { it.id }.containsAll(listOf("adult_1", "adult_2", "adult_3")))
        assertFalse(liveAdult.any { it.id == "at_1" || it.id == "de_1" })
    }

    @Test
    fun allKnownCountrySelectors_selectMatchingChannelsAccurately() {
        val sampleByCode = linkedMapOf(
            "DE" to channel("c_de", "ARD Das Erste", "DE: Allgemeines", "DE"),
            "AT" to channel("c_at", "ORF 1", "AT: Österreich", "AT"),
            "CH" to channel("c_ch", "SRF 1", "CH: Schweiz", "CH"),
            "US" to channel("c_us", "CNN US", "US: News", "US"),
            "UK" to channel("c_uk", "BBC One", "UK: Entertainment", "GB"),
            "TR" to channel("c_tr", "TRT 1", "TR: Ulusal", "TR"),
            "IT" to channel("c_it", "Rai 1", "IT: Generale", "IT"),
            "FR" to channel("c_fr", "TF1", "FR: General", "FR"),
            "ES" to channel("c_es", "TVE 1", "ES: General", "ES"),
            "NL" to channel("c_nl", "NPO 1", "NL: Algemeen", "NL"),
            "PL" to channel("c_pl", "TVP 1", "PL: Ogolne", "PL"),
            "EXYU" to channel("c_exyu", "RTS 1", "EX-YU: Srbija", "SRB"),
            "ALB" to channel("c_alb", "Top Channel", "AL: Shqip", "AL"),
            "PT" to channel("c_pt", "RTP 1", "PT: Geral", "PT"),
            "RO" to channel("c_ro", "Pro TV", "RO: General", "RO"),
            "RU" to channel("c_ru", "Pervy Kanal", "RU: General", "RU"),
            "AR" to channel("c_ar", "Al Jazeera", "AR: News", "AR"),
            "GR" to channel("c_gr", "ERT 1", "GR: General", "GR"),
            "BE" to channel("c_be", "VRT 1", "BE: General", "BE"),
            "CZ" to channel("c_cz", "CT 1", "CZ: General", "SK"),
            "BG" to channel("c_bg", "BNT 1", "BG: General", "BG"),
            "SE" to channel("c_se", "SVT 1", "SE: General", "NO"),
            "IN" to channel("c_in", "Star Plus", "IN: Hindi", "IN"),
            "CA" to channel("c_ca", "CBC News", "CA: Canada", "CA"),
            "AF" to channel("c_af", "Tolo TV", "AF: Afghanistan", "AF"),
            "VIP" to channel("c_vip", "VIP Cinema 4K", "VIP: Specials", "VIP"),
            "SPORT" to channel("c_sport", "ESPN Live", "SPORT: Live", "SPORT", genre = "SPORT"),
            "ADULT" to channel("c_adult", "Dorcel TV", "ADULT: 18+", "ADULT"),
            "CONFLICT" to channel("c_conflict", "Ambiguous TV", "", "CONFLICT", classificationStatus = "CONFLICT"),
            "OTHER" to channel("c_other", "World News", "International", "INT"),
            "UNKNOWN" to channel("c_unknown", "Mystery Stream", "", "UNKNOWN", classificationStatus = "UNKNOWN")
        )

        // Ensure every single entry in ContentClassifier.ALL_KNOWN_COUNTRIES is covered
        val allKnownCodes = ContentClassifier.ALL_KNOWN_COUNTRIES.map { it.code.trim().uppercase() }.toSet()
        assertEquals("Test must cover every single country in ALL_KNOWN_COUNTRIES", allKnownCodes, sampleByCode.keys)

        val allChannels = sampleByCode.values.toList()

        for ((code, expectedChannel) in sampleByCode) {
            val result = ChannelFilterEngine.filterAndSortLiveChannels(
                allChannels = allChannels,
                searchQuery = "",
                selectedCategory = code,
                disabledCountries = emptySet()
            )
            assertTrue(
                "Selector '$code' failed to return expected channel '${expectedChannel.id}' (got: ${result.map { it.id }})",
                result.any { it.id == expectedChannel.id }
            )
            if (code != "ADULT") {
                assertFalse(
                    "Selector '$code' must NEVER leak ADULT channel",
                    result.any { it.id == "c_adult" }
                )
            }
            if (code !in setOf("OTHER", "SPORT")) {
                assertEquals(
                    "Selector '$code' returned unexpected extra channels: ${result.map { it.id }}",
                    listOf(expectedChannel.id),
                    result.map { it.id }
                )
            }
        }
    }

    @Test
    fun prefixCollisionProtection_noFalseCountryMatches() {
        val channels = listOf(
            channel("de_real", "ZDF HD", "DE: Allgemeines", "DE"),
            channel("dk_trap", "DR 1", "DENMARK TV", "DK"),
            channel("ch_real", "SRF 2", "CH: Schweiz", "CH"),
            channel("cn_trap", "CCTV 1", "CHINA TV", "OTHER"),
            channel("cl_trap", "TVN", "CHILE TV", "OTHER"),
            channel("at_real", "Servus TV AT", "AT: Österreich", "AT"),
            channel("at_trap", "Atlas News", "ATLAS TV", "OTHER"),
            channel("uk_real", "ITV 1", "UK: Entertainment", "UK"),
            channel("ua_trap", "1+1", "UKRAINE TV", "OTHER"),
            channel("us_real", "NBC", "US: Networks", "US"),
            channel("us_trap", "Custom Feed", "USER STREAMS", "OTHER")
        )

        assertEquals(
            listOf("de_real"),
            ChannelFilterEngine.filterAndSortLiveChannels(channels, "", "DE").map { it.id }
        )
        assertEquals(
            listOf("ch_real"),
            ChannelFilterEngine.filterAndSortLiveChannels(channels, "", "CH").map { it.id }
        )
        assertEquals(
            listOf("at_real"),
            ChannelFilterEngine.filterAndSortLiveChannels(channels, "", "AT").map { it.id }
        )
        assertEquals(
            listOf("uk_real"),
            ChannelFilterEngine.filterAndSortLiveChannels(channels, "", "UK").map { it.id }
        )
        assertEquals(
            listOf("us_real"),
            ChannelFilterEngine.filterAndSortLiveChannels(channels, "", "US").map { it.id }
        )
    }

    @Test
    fun countrySelection_worksConsistentlyForMoviesSeriesAndRadio() {
        val disabled = defaultDisabledCountries()
        val media = listOf(
            channel("m_de", "Der Schuh des Manitu", "DE: Kino", "DE", type = ContentType.MOVIE),
            channel("m_at", "Kommissar Rex Film", "AT: Filme", "AT", type = ContentType.MOVIE),
            channel("m_us", "Inception", "US: Movies", "US", type = ContentType.MOVIE),
            channel("m_adult", "Adult Film", "DE: ADULT 18+", "DE", type = ContentType.MOVIE, isDach = false),
            channel("s_de", "Dark S01E01", "DE: Serien", "DE", type = ContentType.SERIES),
            channel("s_ch", "Der Bestatter S01E01", "CH: Serien", "CH", type = ContentType.SERIES),
            channel("r_de", "WDR 2", "DE: Radio", "DE", type = ContentType.RADIO),
            channel("r_at", "Ö3 Hitradio", "AT: Radio", "AT", type = ContentType.RADIO)
        )

        assertEquals(
            listOf("m_de"),
            ChannelFilterEngine.filterAndSortMovies(media, "", "DE", disabledCountries = disabled).map { it.id }
        )
        assertEquals(
            listOf("m_at"),
            ChannelFilterEngine.filterAndSortMovies(media, "", "AT", disabledCountries = disabled).map { it.id }
        )
        assertEquals(
            listOf("m_us"),
            ChannelFilterEngine.filterAndSortMovies(media, "", "US", disabledCountries = emptySet()).map { it.id }
        )
        assertEquals(
            listOf("s_ch"),
            ChannelFilterEngine.filterAndSortSeries(media, "", "CH", disabledCountries = disabled).map { it.id }
        )
        assertEquals(
            listOf("r_at"),
            ChannelFilterEngine.filterAndSortRadio(media, "", "AT", disabledCountries = disabled).map { it.id }
        )
    }

    @Test
    fun sportSelector_includesActiveDachSportChannelsAndExcludesDisabledCountries() {
        val disabled = defaultDisabledCountries()
        val channels = listOf(
            channel("de_sport", "Sky Sport Bundesliga 1", "DE: Sport", "DE", genre = "SPORT"),
            channel("de_news", "Tagesschau24", "DE: Nachrichten", "DE", genre = "NEWS"),
            channel("uk_sport", "Sky Sports Premier League", "UK: Sport", "UK", genre = "SPORT")
        )

        val sportDachOnly = ChannelFilterEngine.filterAndSortLiveChannels(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "SPORT",
            disabledCountries = disabled
        )
        assertEquals(listOf("de_sport"), sportDachOnly.map { it.id })

        val sportAll = ChannelFilterEngine.filterAndSortLiveChannels(
            allChannels = channels,
            searchQuery = "",
            selectedCategory = "SPORT",
            disabledCountries = emptySet()
        )
        assertEquals(setOf("de_sport", "uk_sport"), sportAll.map { it.id }.toSet())
    }

    @Test
    fun countrySummary_separatesAdultAndOtherAccurately() {
        val summary = CountrySummary.fromCounts(
            listOf(
                CountryCount("DE", 120),
                CountryCount("AT", 25),
                CountryCount("CH", 20),
                CountryCount("ADULT", 40),
                CountryCount("US", 80),
                CountryCount("GB", 50),
                CountryCount("AL", 15),
                CountryCount("INT", 10),
                CountryCount("OTHER", 5)
            )
        )

        assertEquals(120, summary.getCountForCode("DE"))
        assertEquals(25, summary.getCountForCode("AT"))
        assertEquals(20, summary.getCountForCode("CH"))
        assertEquals(40, summary.getCountForCode("ADULT"))
        assertEquals(80, summary.getCountForCode("US"))
        assertEquals(50, summary.getCountForCode("UK"))
        assertEquals(15, summary.getCountForCode("ALB"))
        assertEquals("OTHER must only count OTHER/INT, not US/UK/ADULT", 15, summary.getCountForCode("OTHER"))
        assertEquals(365, summary.totalCount)
    }

    @Test
    fun buildCountryFolders_prioritizesStrictlyDachFirst() {
        val channels = listOf(
            channel("us_1", "CNN", "US: News", "US"),
            channel("tr_1", "TRT 1", "TR: TV", "TR"),
            channel("ch_1", "SRF 1", "CH: Schweiz", "CH"),
            channel("at_1", "ORF 1", "AT: Österreich", "AT"),
            channel("de_1", "ARD", "DE: Allgemeines", "DE")
        )
        val folders = ContentClassifier.buildCountryFolders(
            rawGroups = listOf("US: News", "TR: TV", "CH: Schweiz", "AT: Österreich", "DE: Allgemeines"),
            channels = channels
        )
        assertEquals(listOf("DE", "AT", "CH"), folders.take(3).map { it.code })
    }
}
