package com.example.ui.components

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.network.SharedHttpClients
import com.example.domain.model.TvChannel
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object ChannelLogoResolver {

    private const val CACHE_FILE_NAME = "channel_logo_index_v1.json"
    private const val CACHE_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    private const val IPTV_ORG_CHANNELS_URL = "https://iptv-org.github.io/api/channels.json"
    private const val IPTV_ORG_LOGOS_URL = "https://iptv-org.github.io/api/logos.json"
    private const val USER_AGENT = "KoolTV-Android/7.0 (https://github.com/iptv-org/api)"

    private const val TV_LOGO_DE = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/germany/"
    private const val TV_LOGO_AT = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/austria/"
    private const val TV_LOGO_CH = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/switzerland/"
    private const val TV_LOGO_UK = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-kingdom/"
    private const val TV_LOGO_US = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-states/"
    private const val TV_LOGO_FR = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/france/"
    private const val TV_LOGO_IT = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/italy/"
    private const val TV_LOGO_TR = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/turkey/"
    private const val CYTEC_DE = "https://raw.githubusercontent.com/cytec/tvlogos/master/png/"
    private const val WIKI = "https://upload.wikimedia.org/wikipedia/commons/"

    private val SKY_WORD_REGEX = Regex("(?i)(?<![a-z0-9])sky(?![a-z0-9])")
    private val CHANNEL_NUM_PREFIX_REGEX = Regex("^\\s*ch\\s*\\d+\\s*[:|\\-]?\\s*", RegexOption.IGNORE_CASE)
    private val COUNTRY_PREFIX_REGEX = Regex("^\\s*(?:\\[?[A-Za-z]{2,3}\\]?\\s*[:|\\-/]\\s*)+")
    private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*]|\\([^)]*\\)")
    private val MIRROR_SUFFIX_REGEX = Regex("\\s+\\.[a-z0-9]{1,2}\\s*$", RegexOption.IGNORE_CASE)
    private val QUALITY_SUFFIX_REGEX = Regex(
        "(?i)(?<![a-z0-9])(?:fhd|uhd|hd\\+|hd|sd|4k|8k|hevc|h\\.?265|h\\.?264|raw|backup|bak|multi|ger|deu|de|aut|at|che|ch|austria|schweiz|deutschland)(?![a-z0-9])"
    )
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9äöüß+]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val WORD_BOUNDARY_C_PLUS = Regex("(?i)(?:^|[\\s:|\\-/(\\[])c\\s*\\+(?:$|[\\s:|\\-/\\])0-9])")
    private val WORD_BOUNDARY_ARD = Regex("(?i)(?<![a-z0-9])ard(?![a-z0-9])")
    private val WORD_BOUNDARY_GEO = Regex("(?i)(?<![a-z0-9])geo(?![a-z0-9])")
    private val WORD_BOUNDARY_NIC = Regex("(?i)(?<![a-z0-9])(?:nick|nic)(?![a-z0-9])")
    private val WORD_BOUNDARY_AXN = Regex("(?i)(?<![a-z0-9])axn(?![a-z0-9])")
    private val WORD_BOUNDARY_FOX = Regex("(?i)(?<![a-z0-9])fox(?![a-z0-9])")
    private val WORD_BOUNDARY_TNT = Regex("(?i)(?<![a-z0-9])tnt(?![a-z0-9])")
    private val WORD_BOUNDARY_ORF = Regex("(?i)(?<![a-z0-9])orf(?![a-z0-9])")
    private val WORD_BOUNDARY_ORF2 = Regex("(?i)(?<![a-z0-9])orf\\s*2(?![a-z0-9])")
    private val WORD_BOUNDARY_DYN = Regex("(?i)(?<![a-z0-9])dyn(?![a-z0-9])")
    private val WORD_BOUNDARY_ZDF = Regex("(?i)(?<![a-z0-9])zdf(?![a-z0-9])")
    private val WORD_BOUNDARY_RTL = Regex("(?i)(?<![a-z0-9])rtl(?![a-z0-9])")
    private val WORD_BOUNDARY_VOX = Regex("(?i)(?<![a-z0-9])vox(?![a-z0-9])")
    private val WORD_BOUNDARY_MTV = Regex("(?i)(?<![a-z0-9])mtv(?![a-z0-9])")
    private val WORD_BOUNDARY_TLC = Regex("(?i)(?<![a-z0-9])tlc(?![a-z0-9])")
    private val WORD_BOUNDARY_ONE = Regex("(?i)(?<![a-z0-9])one(?![a-z0-9])")
    private val WORD_BOUNDARY_SRF = Regex("(?i)(?<![a-z0-9])srf(?![a-z0-9])")
    private val WORD_BOUNDARY_N24 = Regex("(?i)n\\s*24")
    private val WORD_BOUNDARY_KABEL1 = Regex("(?i)kabel\\s*(?:1|eins)")
    private val WORD_BOUNDARY_3SAT = Regex("(?i)3\\s*sat")
    private val WORD_BOUNDARY_TELE5 = Regex("(?i)tele\\s*5")
    private val WORD_BOUNDARY_PRO7 = Regex("(?i)pro\\s*(?:7|sieben)")
    private val WORD_BOUNDARY_SAT1 = Regex("(?i)sat\\s*\\.?\\s*1")
    private val WORD_BOUNDARY_NTV = Regex("(?i)(?<![a-z0-9])n\\s*-?\\s*tv(?![a-z0-9])")
    private val WORD_BOUNDARY_S_SPORT = Regex("(?i)(?<![a-z0-9])s\\s*[.\\-]?\\s*sport(?![a-z0-9])")
    private val WORD_BOUNDARY_DB_LIGA = Regex("(?i)db\\s*liga")
    private val WORD_BOUNDARY_FC_BAYERN = Regex("(?i)fc\\s*bayern|\\bfcb\\b")
    private val WORD_BOUNDARY_13TH = Regex("(?i)13\\s*(?:th)?\\s*street|\\b13th\\b")
    private val WORD_BOUNDARY_DF1 = Regex("(?i)(?<![a-z0-9])df\\s*1(?![a-z0-9])")
    private val WORD_BOUNDARY_AMS = Regex("(?i)auto\\s*motor\\s*(?:&|und)?\\s*sport")

    private val loadMutex = Mutex()
    @Volatile
    private var indexLoaded = false
    private val remoteLogoByKey = ConcurrentHashMap<String, String>()
    private val _indexRevision = MutableStateFlow(0)
    val indexRevision: StateFlow<Int> = _indexRevision.asStateFlow()

    private val httpClient by lazy {
        SharedHttpClients.newSyncBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun isSkyChannel(name: String): Boolean = SKY_WORD_REGEX.containsMatchIn(name)

    /**
     * Specificity-ordered brand matcher implementing all explicit user logo rules.
     */
    fun resolveBrand(rawName: String): ChannelBrand? {
        val name = rawName.trim()
        if (name.isEmpty()) return null
        val lower = name.lowercase(Locale.GERMAN)

        return when {
            // 1. Explicit Sky umbrella rule
            isSkyChannel(name) -> ChannelBrand.SKY

            // 2. Kabel 1 / Kabel eins (Doku first so it never collapses into Kabel 1)
            WORD_BOUNDARY_KABEL1.containsMatchIn(lower) && lower.contains("doku") -> ChannelBrand.KABEL_1_DOKU
            WORD_BOUNDARY_KABEL1.containsMatchIn(lower) -> ChannelBrand.KABEL_EINS

            // 3. N24 everywhere
            WORD_BOUNDARY_N24.containsMatchIn(lower) -> ChannelBrand.N24

            // 4. Explicit special overrides requested by user
            lower.contains("classica") || WORD_BOUNDARY_DF1.containsMatchIn(lower) -> ChannelBrand.DF1
            lower.contains("germany box") || lower.contains("amazon") -> ChannelBrand.AMAZON
            lower.contains("magenta") || lower.contains("telekom") || WORD_BOUNDARY_DB_LIGA.containsMatchIn(lower) -> ChannelBrand.MAGENTA
            lower.contains("crime") && lower.contains("investigation") -> ChannelBrand.CRIME_INVESTIGATION
            WORD_BOUNDARY_C_PLUS.containsMatchIn(name) -> ChannelBrand.CRIME_INVESTIGATION
            lower.contains("sony axn") || lower.contains("sony channel") || WORD_BOUNDARY_AXN.containsMatchIn(lower) -> ChannelBrand.SONY_AXN
            WORD_BOUNDARY_S_SPORT.containsMatchIn(lower) -> ChannelBrand.S_SPORT_FOOTBALL

            // 5. Specific channels BEFORE shorter substrings (e.g. Kinowelt before WELT, Pro7 Fun before Pro7)
            lower.contains("kinowelt") -> ChannelBrand.KINOWELT
            lower.contains("nat geo wild") || lower.contains("natgeo wild") -> ChannelBrand.NAT_GEO_WILD
            lower.contains("natgeo") || lower.contains("nat geo") || lower.contains("national geographic") -> ChannelBrand.NAT_GEO
            lower.contains("geo tv") || WORD_BOUNDARY_GEO.containsMatchIn(lower) -> ChannelBrand.NAT_GEO
            lower.contains("pro7 fun") || lower.contains("prosieben fun") || lower.contains("pro 7 fun") -> ChannelBrand.PRO7_FUN
            lower.contains("super rtl") || lower.contains("srtl") -> ChannelBrand.SUPER_RTL
            lower.contains("rtl zwei") || lower.contains("rtl 2") || lower.contains("rtl2") -> ChannelBrand.RTL_ZWEI
            lower.contains("rtlup") || lower.contains("rtl up") || lower.contains("rtl plus") -> ChannelBrand.RTL_UP
            lower.contains("nitro") -> ChannelBrand.RTL_NITRO
            lower.contains("zdfneo") || lower.contains("zdf neo") -> ChannelBrand.ZDF_NEO
            lower.contains("zdfinfo") || lower.contains("zdf info") -> ChannelBrand.ZDF_INFO
            lower.contains("tagesschau24") || lower.contains("tagesschau 24") -> ChannelBrand.TAGESSCHAU24
            lower.contains("ard alpha") || lower.contains("ard-alpha") -> ChannelBrand.ARD_ALPHA
            WORD_BOUNDARY_ORF2.containsMatchIn(lower) -> ChannelBrand.ORF_2
            WORD_BOUNDARY_ORF.containsMatchIn(lower) -> ChannelBrand.ORF

            // 6. All requested channels & major DACH brands
            lower.contains("servus") -> ChannelBrand.SERVUS_TV
            lower.contains("warner") -> ChannelBrand.WARNER
            WORD_BOUNDARY_MTV.containsMatchIn(lower) -> ChannelBrand.MTV
            lower.contains("welt") -> ChannelBrand.WELT
            WORD_BOUNDARY_3SAT.containsMatchIn(lower) -> ChannelBrand.SAT_3
            lower.contains("animal planet") -> ChannelBrand.ANIMAL_PLANET
            lower.contains("anixe") || lower.contains("axixe") -> ChannelBrand.ANIXE
            lower.contains("disney") -> ChannelBrand.DISNEY_CHANNEL
            lower.contains("dmax") -> ChannelBrand.DMAX
            WORD_BOUNDARY_DYN.containsMatchIn(lower) -> ChannelBrand.DYN_SPORTS
            WORD_BOUNDARY_FC_BAYERN.containsMatchIn(lower) -> ChannelBrand.FC_BAYERN
            lower.contains("esports") || lower.contains("esport") || lower.contains("e-sport") -> ChannelBrand.ESPORTS
            WORD_BOUNDARY_FOX.containsMatchIn(lower) -> ChannelBrand.FOX
            lower.contains("kika") || lower.contains("kinderkanal") -> ChannelBrand.KIKA
            lower.contains("nickelodeon") || WORD_BOUNDARY_NIC.containsMatchIn(lower) -> ChannelBrand.NICKELODEON
            lower.contains("sportdeutschland") || lower.contains("sport deutschland") -> ChannelBrand.SPORTDEUTSCHLAND
            lower.contains("sportdigital") || lower.contains("sport digital") -> ChannelBrand.SPORTDIGITAL
            WORD_BOUNDARY_TELE5.containsMatchIn(lower) -> ChannelBrand.TELE5
            WORD_BOUNDARY_TNT.containsMatchIn(lower) -> ChannelBrand.TNT_COMEDY
            lower.contains("discovery") -> ChannelBrand.DISCOVERY
            lower.contains("eurosport") -> ChannelBrand.EUROSPORT
            lower.contains("romance") -> ChannelBrand.ROMANCE_TV
            WORD_BOUNDARY_13TH.containsMatchIn(lower) -> ChannelBrand.STREET_13
            WORD_BOUNDARY_AMS.containsMatchIn(lower) -> ChannelBrand.AUTO_MOTOR_SPORT
            lower.contains("bibel") -> ChannelBrand.BIBEL_TV
            lower.contains("das erste") || WORD_BOUNDARY_ARD.containsMatchIn(lower) -> ChannelBrand.ARD
            lower.contains("eagle") -> ChannelBrand.EAGLE_TV
            lower.contains("euronews") -> ChannelBrand.EURONEWS
            WORD_BOUNDARY_NTV.containsMatchIn(lower) -> ChannelBrand.NTV
            lower.contains("phoenix") -> ChannelBrand.PHOENIX
            WORD_BOUNDARY_PRO7.containsMatchIn(lower) -> ChannelBrand.PRO7
            lower.contains("sixx") -> ChannelBrand.SIXX
            lower.contains("universal") -> ChannelBrand.UNIVERSAL_TV
            lower.contains("arte") -> ChannelBrand.ARTE
            lower.contains("cartoon") -> ChannelBrand.CARTOON_NETWORK
            lower.contains("history") -> ChannelBrand.HISTORY
            lower.contains("syfy") -> ChannelBrand.SYFY
            WORD_BOUNDARY_TLC.containsMatchIn(lower) -> ChannelBrand.TLC
            lower.contains("cinedome") || lower.contains("cinedom") -> ChannelBrand.CINEDOME
            WORD_BOUNDARY_ZDF.containsMatchIn(lower) -> ChannelBrand.ZDF
            WORD_BOUNDARY_RTL.containsMatchIn(lower) -> ChannelBrand.RTL
            WORD_BOUNDARY_VOX.containsMatchIn(lower) -> ChannelBrand.VOX
            WORD_BOUNDARY_SAT1.containsMatchIn(lower) -> ChannelBrand.SAT_1
            lower.contains("sport1") || lower.contains("sport 1") -> ChannelBrand.SPORT1
            lower.contains("dazn") -> ChannelBrand.DAZN
            WORD_BOUNDARY_SRF.containsMatchIn(lower) -> ChannelBrand.SRF
            lower.contains("comedy central") -> ChannelBrand.COMEDY_CENTRAL
            WORD_BOUNDARY_ONE.containsMatchIn(lower) -> ChannelBrand.ONE
            else -> null
        }
    }

    private fun isExplicitOverrideBrand(brand: ChannelBrand): Boolean = when (brand) {
        ChannelBrand.SKY,
        ChannelBrand.KABEL_1_DOKU,
        ChannelBrand.KABEL_EINS,
        ChannelBrand.N24,
        ChannelBrand.MAGENTA,
        ChannelBrand.DF1,
        ChannelBrand.AMAZON,
        ChannelBrand.NAT_GEO,
        ChannelBrand.NAT_GEO_WILD,
        ChannelBrand.CRIME_INVESTIGATION,
        ChannelBrand.SONY_AXN,
        ChannelBrand.S_SPORT_FOOTBALL,
        ChannelBrand.EAGLE_TV,
        ChannelBrand.CINEDOME -> true
        else -> false
    }

    fun resolveCandidateUrls(channel: TvChannel): List<String> {
        val name = channel.name.trim()
        if (name.isEmpty()) return emptyList()

        val brand = resolveBrand(name)
        val candidates = LinkedHashSet<String>()

        if (brand != null && isExplicitOverrideBrand(brand)) {
            BRAND_LOGO_URLS[brand]?.forEach { candidates.add(it) }
            if (brand != ChannelBrand.SKY) {
                val serverLogo = channel.logoUrl.trim()
                if (isHttpUrl(serverLogo)) candidates.add(serverLogo)
            }
            return candidates.toList()
        }

        val serverLogo = channel.logoUrl.trim()
        if (isHttpUrl(serverLogo)) {
            candidates.add(serverLogo)
        }

        // Dynamic iptv-org official PNG/JPG/WEBP index (10,000+ global channels).
        val keys = buildLookupKeys(name)
        for (key in keys) {
            val remote = remoteLogoByKey[key]
            if (!remote.isNullOrBlank()) {
                candidates.add(remote)
            }
        }

        if (brand != null) {
            BRAND_LOGO_URLS[brand]?.forEach { candidates.add(it) }
        }

        for (key in keys) {
            BUILTIN_OTHER_LOGOS[key]?.forEach { candidates.add(it) }
        }

        return candidates.toList()
    }

    suspend fun ensureRemoteIndexLoaded(context: Context) {
        if (indexLoaded) return
        val appContext = context.applicationContext
        loadMutex.withLock {
            if (indexLoaded) return
            withContext(Dispatchers.IO) {
                val cacheFile = File(appContext.cacheDir, CACHE_FILE_NAME)
                val cacheFresh = cacheFile.exists() &&
                    cacheFile.length() > 100L &&
                    (System.currentTimeMillis() - cacheFile.lastModified()) < CACHE_MAX_AGE_MS

                if (cacheFresh && readCacheFile(cacheFile)) {
                    indexLoaded = true
                    _indexRevision.value += 1
                    return@withContext
                }

                val fetched = runCatching { fetchAndCacheIptvOrgIndex(cacheFile) }.getOrDefault(false)
                if (fetched) {
                    indexLoaded = true
                    _indexRevision.value += 1
                } else if (cacheFile.exists() && readCacheFile(cacheFile)) {
                    indexLoaded = true
                    _indexRevision.value += 1
                }
            }
        }
    }

    private fun readCacheFile(file: File): Boolean {
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val keys = json.keys()
            var count = 0
            while (keys.hasNext()) {
                val key = keys.next()
                val url = json.optString(key, "")
                if (isHttpUrl(url)) {
                    remoteLogoByKey[key] = url
                    count++
                }
            }
            count > 0
        }.getOrDefault(false)
    }

    private fun fetchAndCacheIptvOrgIndex(cacheFile: File): Boolean {
        val logoByChannelId = HashMap<String, ScoredLogo>(8192)
        val logoReq = Request.Builder()
            .url(IPTV_ORG_LOGOS_URL)
            .header("User-Agent", USER_AGENT)
            .build()

        httpClient.newCall(logoReq).execute().use { response ->
            if (!response.isSuccessful) return false
            val body = response.body ?: return false
            JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    var channelId = ""
                    var url = ""
                    var format = ""
                    var inUse = true
                    var score = 0

                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = reader.nextStringOrEmpty()
                            "url" -> url = reader.nextStringOrEmpty()
                            "format" -> format = reader.nextStringOrEmpty()
                            "in_use" -> inUse = reader.nextBooleanOrDefault(true)
                            "tags" -> {
                                val tags = reader.nextStringList()
                                if ("horizontal" in tags) score += 2
                                if ("white" in tags || "dark" in tags) score += 2
                                if ("vertical" in tags) score -= 1
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()

                    val effectiveFormat = format.uppercase(Locale.US)
                    val isSupportedRaster = effectiveFormat in SUPPORTED_FORMATS ||
                        (effectiveFormat.isEmpty() && isRasterUrl(url))
                    if (channelId.isNotEmpty() && isHttpUrl(url) && isSupportedRaster) {
                        var finalScore = score
                        if (inUse) finalScore += 10
                        if (effectiveFormat == "PNG" || url.endsWith(".png", ignoreCase = true)) finalScore += 4
                        if (effectiveFormat == "WEBP" || url.endsWith(".webp", ignoreCase = true)) finalScore += 3
                        val existing = logoByChannelId[channelId]
                        if (existing == null || finalScore > existing.score) {
                            logoByChannelId[channelId] = ScoredLogo(url = url, score = finalScore)
                        }
                    }
                }
                reader.endArray()
            }
        }

        if (logoByChannelId.isEmpty()) return false

        val channelsReq = Request.Builder()
            .url(IPTV_ORG_CHANNELS_URL)
            .header("User-Agent", USER_AGENT)
            .build()

        val builtIndex = JSONObject()
        val builtScore = HashMap<String, Int>(logoByChannelId.size * 2)
        httpClient.newCall(channelsReq).execute().use { response ->
            if (!response.isSuccessful) return false
            val body = response.body ?: return false
            JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    var id = ""
                    var name = ""
                    var country = ""
                    val altNames = mutableListOf<String>()

                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = reader.nextStringOrEmpty()
                            "name" -> name = reader.nextStringOrEmpty()
                            "country" -> country = reader.nextStringOrEmpty()
                            "alt_names" -> altNames.addAll(reader.nextStringList())
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()

                    val scoredLogo = logoByChannelId[id] ?: continue
                    val countryBonus = when (country.uppercase(Locale.US)) {
                        "DE" -> 8
                        "AT" -> 6
                        "CH" -> 5
                        "GB", "US" -> 2
                        else -> 0
                    }
                    val totalScore = scoredLogo.score + countryBonus

                    val allNames = mutableListOf<String>()
                    if (name.isNotBlank()) allNames.add(name)
                    allNames.addAll(altNames)

                    for (candidateName in allNames) {
                        for (key in buildLookupKeys(candidateName)) {
                            if (key.length < 2) continue
                            val prev = builtScore[key]
                            if (prev == null || totalScore > prev) {
                                builtScore[key] = totalScore
                                builtIndex.put(key, scoredLogo.url)
                                remoteLogoByKey[key] = scoredLogo.url
                            }
                        }
                    }
                }
                reader.endArray()
            }
        }

        if (builtIndex.length() == 0) return false
        runCatching {
            val tmpFile = File(cacheFile.parentFile, "${CACHE_FILE_NAME}.tmp")
            tmpFile.writeText(builtIndex.toString(), Charsets.UTF_8)
            tmpFile.renameTo(cacheFile)
        }
        return true
    }

    private fun JsonReader.nextStringOrEmpty(): String = when (peek()) {
        JsonToken.STRING -> nextString().trim()
        JsonToken.NULL -> {
            nextNull()
            ""
        }
        else -> {
            skipValue()
            ""
        }
    }

    private fun JsonReader.nextBooleanOrDefault(default: Boolean): Boolean = when (peek()) {
        JsonToken.BOOLEAN -> nextBoolean()
        else -> {
            skipValue()
            default
        }
    }

    private fun JsonReader.nextStringList(): List<String> {
        if (peek() != JsonToken.BEGIN_ARRAY) {
            skipValue()
            return emptyList()
        }
        val list = mutableListOf<String>()
        beginArray()
        while (hasNext()) {
            val value = nextStringOrEmpty()
            if (value.isNotEmpty()) list.add(value)
        }
        endArray()
        return list
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    private fun isRasterUrl(url: String): Boolean {
        val clean = url.substringBefore('?').lowercase(Locale.US)
        return clean.endsWith(".png") || clean.endsWith(".jpg") || clean.endsWith(".jpeg") || clean.endsWith(".webp")
    }

    internal fun normalizeChannelKey(raw: String): String {
        var cleaned = raw.trim()
        cleaned = CHANNEL_NUM_PREFIX_REGEX.replace(cleaned, "")
        cleaned = COUNTRY_PREFIX_REGEX.replace(cleaned, "")
        cleaned = BRACKET_TAG_REGEX.replace(cleaned, " ")
        cleaned = MIRROR_SUFFIX_REGEX.replace(cleaned, "")
        cleaned = cleaned.lowercase(Locale.GERMAN)
            .replace("sat.1", "sat1")
            .replace("sat 1", "sat1")
            .replace("pro 7", "prosieben")
            .replace("pro7", "prosieben")
            .replace("kabel 1", "kabel eins")
            .replace("kabel1", "kabel eins")
            .replace("rtl 2", "rtl zwei")
            .replace("rtl2", "rtl zwei")
            .replace("n-tv", "ntv")
            .replace("tele5", "tele 5")
            .replace("3 sat", "3sat")
            .replace("orf eins", "orf 1")
            .replace("orf1", "orf 1")
            .replace("orf2", "orf 2")
            .replace("orf iii", "orf 3")
            .replace("srf 2", "srf zwei")
            .replace("srf2", "srf zwei")
        cleaned = QUALITY_SUFFIX_REGEX.replace(cleaned, " ")
        cleaned = NON_ALNUM_REGEX.replace(cleaned, " ")
        cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
        return cleaned
    }

    private fun buildLookupKeys(raw: String): List<String> {
        val normalized = normalizeChannelKey(raw)
        if (normalized.isEmpty()) return emptyList()
        val compact = normalized.replace(" ", "")
        return if (compact != normalized) listOf(normalized, compact) else listOf(normalized)
    }

    private data class ScoredLogo(val url: String, val score: Int)

    private val SUPPORTED_FORMATS = setOf("PNG", "WEBP", "JPEG", "JPG")

    // Verified official PNG logo URLs per brand (Wikimedia Commons PNG/thumbs, tv-logo/tv-logos & cytec/tvlogos).
    private val BRAND_LOGO_URLS: Map<ChannelBrand, List<String>> = mapOf(
        ChannelBrand.SKY to listOf(
            "${WIKI}f/f4/Sky_Deutschland.png",
            "${WIKI}thumb/a/a6/Sky_Group_logo_2020.svg/512px-Sky_Group_logo_2020.svg.png"
        ),
        ChannelBrand.KABEL_1_DOKU to listOf(
            "${TV_LOGO_DE}kabel-eins-doku-de.png",
            "${CYTEC_DE}kabeleinsdoku.png"
        ),
        ChannelBrand.KABEL_EINS to listOf(
            "${CYTEC_DE}kabel-eins.png",
            "${TV_LOGO_DE}kabel-eins-de.png",
            "${CYTEC_DE}kabel1.png"
        ),
        ChannelBrand.N24 to listOf(
            "${CYTEC_DE}n24.png",
            "${TV_LOGO_DE}n24-doku-de.png"
        ),
        ChannelBrand.SERVUS_TV to listOf(
            "${TV_LOGO_AT}servustv-at.png",
            "${TV_LOGO_DE}servustv-de.png",
            "${CYTEC_DE}servustv.png"
        ),
        ChannelBrand.NAT_GEO to listOf(
            "${TV_LOGO_DE}national-geographic-de.png"
        ),
        ChannelBrand.NAT_GEO_WILD to listOf(
            "${TV_LOGO_DE}nat-geo-wild-de.png"
        ),
        ChannelBrand.WARNER to listOf(
            "${TV_LOGO_DE}warner-tv-film-de.png",
            "${TV_LOGO_DE}warner-tv-serie-de.png"
        ),
        ChannelBrand.MAGENTA to listOf(
            "${WIKI}8/86/Magenta_Sport.png",
            "${WIKI}6/62/Magenta_Logo.png",
            "${WIKI}thumb/1/10/Telekom_Logo_2013.svg/512px-Telekom_Logo_2013.svg.png"
        ),
        ChannelBrand.MTV to listOf("${TV_LOGO_DE}mtv-de.png", "${CYTEC_DE}mtv.png"),
        ChannelBrand.WELT to listOf("${TV_LOGO_DE}welt-de.png", "${CYTEC_DE}n24.png"),
        ChannelBrand.SAT_3 to listOf("${CYTEC_DE}3sat.png", "${TV_LOGO_DE}3sat-de.png"),
        ChannelBrand.ANIMAL_PLANET to listOf(
            "${TV_LOGO_DE}animal-planet-de.png",
            "${WIKI}thumb/2/20/2018_Animal_Planet_logo.svg/512px-2018_Animal_Planet_logo.svg.png"
        ),
        ChannelBrand.ANIXE to listOf("${TV_LOGO_DE}anixe-de.png", "${CYTEC_DE}anixe.png"),
        ChannelBrand.DISNEY_CHANNEL to listOf("${TV_LOGO_DE}disney-channel-de.png", "${CYTEC_DE}disneychannel.png"),
        ChannelBrand.DMAX to listOf("${CYTEC_DE}dmax.png", "${TV_LOGO_DE}dmax-de.png"),
        ChannelBrand.DYN_SPORTS to listOf("${TV_LOGO_DE}dyn-de.png"),
        ChannelBrand.FC_BAYERN to listOf(
            "${WIKI}thumb/8/8d/FC_Bayern_M%C3%BCnchen_logo_%282024%29.svg/512px-FC_Bayern_M%C3%BCnchen_logo_%282024%29.svg.png"
        ),
        ChannelBrand.ESPORTS to listOf("${TV_LOGO_DE}esports1-de.png"),
        ChannelBrand.FOX to listOf("${TV_LOGO_US}fox-us.png"),
        ChannelBrand.KIKA to listOf("${CYTEC_DE}kika.png", "${TV_LOGO_DE}kika-de.png"),
        ChannelBrand.NICKELODEON to listOf("${CYTEC_DE}nickelodeon.png", "${TV_LOGO_DE}nickelodeon-de.png"),
        ChannelBrand.SPORTDIGITAL to listOf("${TV_LOGO_DE}sportdigital-fussball-de.png"),
        ChannelBrand.TELE5 to listOf("${CYTEC_DE}tele-5.png", "${TV_LOGO_DE}tele-5-de.png"),
        ChannelBrand.TNT_COMEDY to listOf("${TV_LOGO_DE}warner-tv-comedy-de.png"),
        ChannelBrand.DISCOVERY to listOf("${TV_LOGO_DE}discovery-channel-de.png"),
        ChannelBrand.EUROSPORT to listOf("${TV_LOGO_DE}eurosport-1-de.png", "${CYTEC_DE}eurosport.png"),
        ChannelBrand.ORF_2 to listOf("${TV_LOGO_AT}orf-2-at.png"),
        ChannelBrand.ORF to listOf("${TV_LOGO_AT}orf-1-at.png", "${TV_LOGO_AT}orf-eins-at.png"),
        ChannelBrand.ROMANCE_TV to listOf("${TV_LOGO_DE}romance-tv-de.png"),
        ChannelBrand.STREET_13 to listOf("${TV_LOGO_DE}13th-street-de.png"),
        ChannelBrand.AUTO_MOTOR_SPORT to listOf("${TV_LOGO_DE}auto-motor-und-sport-channel-de.png"),
        ChannelBrand.SONY_AXN to listOf("${TV_LOGO_DE}axn-de.png"),
        ChannelBrand.BIBEL_TV to listOf("${TV_LOGO_DE}bibel-tv-de.png"),
        ChannelBrand.CRIME_INVESTIGATION to listOf("${TV_LOGO_DE}crime-and-investigation-de.png"),
        ChannelBrand.DF1 to listOf("${TV_LOGO_DE}df1-de.png"),
        ChannelBrand.ARD to listOf(
            "${TV_LOGO_DE}das-erste-de.png",
            "${WIKI}d/d4/DasErsteHD_Logo_2015.png",
            "${CYTEC_DE}ard.png"
        ),
        ChannelBrand.EURONEWS to listOf("${TV_LOGO_DE}euronews-de.png", "${TV_LOGO_UK}euronews-uk.png"),
        ChannelBrand.AMAZON to listOf(
            "${WIKI}thumb/a/a9/Amazon_logo.svg/512px-Amazon_logo.svg.png"
        ),
        ChannelBrand.NTV to listOf("${TV_LOGO_DE}n-tv-de.png", "${CYTEC_DE}ntv.png"),
        ChannelBrand.RTL_NITRO to listOf("${TV_LOGO_DE}nitro-de.png", "${CYTEC_DE}rtlnitro.png"),
        ChannelBrand.PHOENIX to listOf("${CYTEC_DE}phoenix.png", "${TV_LOGO_DE}phoenix-de.png"),
        ChannelBrand.PRO7_FUN to listOf("${TV_LOGO_DE}prosieben-fun-de.png"),
        ChannelBrand.PRO7 to listOf("${TV_LOGO_DE}prosieben-de.png", "${CYTEC_DE}pro7.png"),
        ChannelBrand.SIXX to listOf("${TV_LOGO_DE}sixx-de.png", "${CYTEC_DE}sixx.png"),
        ChannelBrand.UNIVERSAL_TV to listOf("${TV_LOGO_DE}universal-tv-de.png"),
        ChannelBrand.ARTE to listOf("${CYTEC_DE}arte.png", "${TV_LOGO_DE}arte-de.png"),
        ChannelBrand.CARTOON_NETWORK to listOf("${TV_LOGO_DE}cartoon-network-de.png", "${TV_LOGO_US}cartoon-network-us.png"),
        ChannelBrand.HISTORY to listOf("${TV_LOGO_DE}history-de.png"),
        ChannelBrand.KINOWELT to listOf("${TV_LOGO_DE}kinowelt-tv-de.png"),
        ChannelBrand.SYFY to listOf("${TV_LOGO_DE}syfy-de.png"),
        ChannelBrand.SUPER_RTL to listOf("${TV_LOGO_DE}super-rtl-de.png", "${CYTEC_DE}superrtl.png"),
        ChannelBrand.TLC to listOf("${TV_LOGO_DE}tlc-de.png", "${CYTEC_DE}tlc.png"),
        ChannelBrand.ZDF to listOf(
            "${TV_LOGO_DE}zdf-de.png",
            "${WIKI}thumb/c/c1/ZDF_logo.svg/512px-ZDF_logo.svg.png",
            "${CYTEC_DE}zdf.png"
        ),
        ChannelBrand.ZDF_NEO to listOf("${TV_LOGO_DE}zdf-neo-de.png", "${CYTEC_DE}zdf-neo.png"),
        ChannelBrand.ZDF_INFO to listOf("${TV_LOGO_DE}zdf-info-de.png", "${CYTEC_DE}zdf-info.png"),
        ChannelBrand.RTL to listOf("${TV_LOGO_DE}rtl-de.png", "${TV_LOGO_DE}rtl-germany-de.png", "${CYTEC_DE}rtl.png"),
        ChannelBrand.RTL_ZWEI to listOf("${TV_LOGO_DE}rtl-zwei-de.png", "${CYTEC_DE}rtl2.png"),
        ChannelBrand.RTL_UP to listOf("${TV_LOGO_DE}rtl-up-de.png", "${TV_LOGO_DE}rtlup-de.png"),
        ChannelBrand.VOX to listOf("${TV_LOGO_DE}vox-de.png", "${CYTEC_DE}vox.png"),
        ChannelBrand.SAT_1 to listOf("${TV_LOGO_DE}sat-1-de.png", "${CYTEC_DE}sat1.png"),
        ChannelBrand.SPORT1 to listOf("${TV_LOGO_DE}sport1-de.png", "${CYTEC_DE}sport1.png"),
        ChannelBrand.DAZN to listOf("${TV_LOGO_DE}dazn-de.png"),
        ChannelBrand.SRF to listOf("${TV_LOGO_CH}srf-1-ch.png"),
        ChannelBrand.COMEDY_CENTRAL to listOf("${TV_LOGO_DE}comedy-central-de.png"),
        ChannelBrand.ONE to listOf("${TV_LOGO_DE}one-de.png"),
        ChannelBrand.TAGESSCHAU24 to listOf("${TV_LOGO_DE}tagesschau24-de.png"),
        ChannelBrand.ARD_ALPHA to listOf("${TV_LOGO_DE}ard-alpha-de.png")
    )

    private val BUILTIN_OTHER_LOGOS: Map<String, List<String>> = mapOf(
        "br" to listOf("${TV_LOGO_DE}br-de.png", "${CYTEC_DE}br.png"),
        "br fernsehen" to listOf("${TV_LOGO_DE}br-de.png", "${CYTEC_DE}br.png"),
        "hr" to listOf("${TV_LOGO_DE}hr-de.png", "${CYTEC_DE}hr.png"),
        "hr fernsehen" to listOf("${TV_LOGO_DE}hr-de.png", "${CYTEC_DE}hr.png"),
        "mdr" to listOf("${TV_LOGO_DE}mdr-de.png", "${CYTEC_DE}mdr.png"),
        "mdr fernsehen" to listOf("${TV_LOGO_DE}mdr-de.png", "${CYTEC_DE}mdr.png"),
        "ndr" to listOf("${TV_LOGO_DE}ndr-de.png", "${CYTEC_DE}ndr.png"),
        "ndr fernsehen" to listOf("${TV_LOGO_DE}ndr-de.png", "${CYTEC_DE}ndr.png"),
        "radio bremen tv" to listOf("${TV_LOGO_DE}radio-bremen-tv-de.png"),
        "rbb" to listOf("${TV_LOGO_DE}rbb-de.png", "${CYTEC_DE}rbb.png"),
        "rbb fernsehen" to listOf("${TV_LOGO_DE}rbb-de.png", "${CYTEC_DE}rbb.png"),
        "sr" to listOf("${TV_LOGO_DE}sr-de.png", "${CYTEC_DE}sr.png"),
        "sr fernsehen" to listOf("${TV_LOGO_DE}sr-de.png", "${CYTEC_DE}sr.png"),
        "swr" to listOf("${TV_LOGO_DE}swr-de.png", "${CYTEC_DE}swr.png"),
        "swr fernsehen" to listOf("${TV_LOGO_DE}swr-de.png", "${CYTEC_DE}swr.png"),
        "wdr" to listOf("${TV_LOGO_DE}wdr-de.png", "${CYTEC_DE}wdr.png"),
        "wdr fernsehen" to listOf("${TV_LOGO_DE}wdr-de.png", "${CYTEC_DE}wdr.png"),
        "deluxe music" to listOf("${TV_LOGO_DE}deluxe-music-de.png"),
        "hgtv" to listOf("${TV_LOGO_DE}hgtv-de.png"),
        "toggo plus" to listOf("${TV_LOGO_DE}toggo-plus-de.png"),
        "voxup" to listOf("${TV_LOGO_DE}voxup-de.png", "${TV_LOGO_DE}vox-up-de.png"),
        "bild" to listOf("${TV_LOGO_DE}bild-de.png"),
        "puls 4" to listOf("${TV_LOGO_AT}puls-4-at.png"),
        "puls 24" to listOf("${TV_LOGO_AT}puls-24-at.png"),
        "atv" to listOf("${TV_LOGO_AT}atv-at.png"),
        "atv 2" to listOf("${TV_LOGO_AT}atv-2-at.png"),
        "atv ii" to listOf("${TV_LOGO_AT}atv-2-at.png"),
        "oe24" to listOf("${TV_LOGO_AT}oe24-tv-at.png"),
        "oe24 tv" to listOf("${TV_LOGO_AT}oe24-tv-at.png"),
        "kurier tv" to listOf("${TV_LOGO_AT}kurier-tv-at.png"),
        "w24" to listOf("${TV_LOGO_AT}w24-at.png"),
        "laola1" to listOf("${TV_LOGO_AT}laola1-at.png"),
        "lt1" to listOf("${TV_LOGO_AT}lt1-at.png"),
        "krone tv" to listOf("${TV_LOGO_AT}krone-tv-at.png"),
        "red bull tv" to listOf("${TV_LOGO_AT}red-bull-tv-at.png"),
        "3+" to listOf("${TV_LOGO_CH}3-plus-ch.png"),
        "4+" to listOf("${TV_LOGO_CH}4-plus-ch.png"),
        "5+" to listOf("${TV_LOGO_CH}5-plus-ch.png"),
        "6+" to listOf("${TV_LOGO_CH}6-plus-ch.png"),
        "7+" to listOf("${TV_LOGO_CH}7-plus-ch.png"),
        "puls 8" to listOf("${TV_LOGO_CH}puls-8-ch.png"),
        "tv24" to listOf("${TV_LOGO_CH}tv24-ch.png"),
        "tv25" to listOf("${TV_LOGO_CH}tv25-ch.png"),
        "star tv" to listOf("${TV_LOGO_CH}star-tv-ch.png"),
        "s1" to listOf("${TV_LOGO_CH}s1-ch.png"),
        "telezüri" to listOf("${TV_LOGO_CH}tele-zueri-ch.png"),
        "telebärn" to listOf("${TV_LOGO_CH}tele-baern-ch.png"),
        "tele m1" to listOf("${TV_LOGO_CH}tele-m1-ch.png"),
        "telebasel" to listOf("${TV_LOGO_CH}telebasel-ch.png"),
        "tele top" to listOf("${TV_LOGO_CH}tele-top-ch.png"),
        "rts 1" to listOf("${TV_LOGO_CH}rts-1-ch.png"),
        "rts 2" to listOf("${TV_LOGO_CH}rts-2-ch.png"),
        "rts info" to listOf("${TV_LOGO_CH}rts-info-ch.png"),
        "léman bleu" to listOf("${TV_LOGO_CH}leman-bleu-ch.png"),
        "rsi la 1" to listOf("${TV_LOGO_CH}rsi-la-1-ch.png"),
        "rsi la 2" to listOf("${TV_LOGO_CH}rsi-la-2-ch.png"),
        "rtr" to listOf("${TV_LOGO_CH}rtr-ch.png"),
        "bbc one" to listOf("${TV_LOGO_UK}bbc-one-uk.png"),
        "bbc two" to listOf("${TV_LOGO_UK}bbc-two-uk.png"),
        "bbc news" to listOf("${TV_LOGO_UK}bbc-news-uk.png"),
        "cnn" to listOf("${TV_LOGO_US}cnn-us.png"),
        "tf1" to listOf("${TV_LOGO_FR}tf1-fr.png"),
        "france 2" to listOf("${TV_LOGO_FR}france-2-fr.png"),
        "france 24" to listOf("${TV_LOGO_FR}france-24-fr.png"),
        "rai 1" to listOf("${TV_LOGO_IT}rai-1-it.png"),
        "rai 2" to listOf("${TV_LOGO_IT}rai-2-it.png"),
        "trt" to listOf("${TV_LOGO_TR}trt-1-tr.png"),
        "kanal d" to listOf("${TV_LOGO_TR}kanal-d-tr.png")
    )
}

@Composable
fun LiveTvChannelLogo(
    channel: TvChannel,
    isTuned: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val indexRevision by ChannelLogoResolver.indexRevision.collectAsState()

    LaunchedEffect(Unit) {
        ChannelLogoResolver.ensureRemoteIndexLoaded(context)
    }

    val brand = remember(channel.name) {
        ChannelLogoResolver.resolveBrand(channel.name)
    }

    val candidates = remember(channel.id, channel.name, channel.logoUrl, indexRevision) {
        ChannelLogoResolver.resolveCandidateUrls(channel)
    }

    var attemptIndex by remember(candidates) { mutableIntStateOf(0) }
    var imageLoaded by remember(candidates) { mutableIntStateOf(0) }
    val activeUrl = candidates.getOrNull(attemptIndex)

    val logoShape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(48.dp)
            .height(32.dp)
            .clip(logoShape)
    ) {
        if (imageLoaded == 0) {
            if (brand != null) {
                BrandLogoBadge(brand = brand, modifier = Modifier.fillMaxSize())
            } else {
                FallbackChannelShortBadge(
                    channel = channel,
                    isTuned = isTuned,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (activeUrl != null) {
            val request = remember(activeUrl, context) {
                ImageRequest.Builder(context)
                    .data(activeUrl)
                    .setHeader("User-Agent", "KoolTV-Android/7.0 (https://github.com/iptv-org/api)")
                    .crossfade(true)
                    .build()
            }
            val lightBackdrop = brand?.usesLightBackdrop() == true
            AsyncImage(
                model = request,
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                onSuccess = { imageLoaded = 1 },
                onError = {
                    if (attemptIndex < candidates.lastIndex) {
                        attemptIndex += 1
                    } else {
                        imageLoaded = 0
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (lightBackdrop && imageLoaded == 1) Color.White.copy(alpha = 0.95f) else Color.Transparent
                    )
                    .padding(horizontal = 2.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun FallbackChannelShortBadge(
    channel: TvChannel,
    isTuned: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = remember(channel.accentColorHex) {
        if (channel.accentColorHex != 0L) Color(channel.accentColorHex) else CinemaCrimsonBright
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = if (isTuned) 0.42f else 0.26f),
                    accent.copy(alpha = 0.08f)
                )
            )
        )
    ) {
        Text(
            text = channel.shortCode,
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp,
                lineHeight = 14.sp
            ),
            color = if (isTuned) TextIvory else CinemaCrimsonBright,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}
