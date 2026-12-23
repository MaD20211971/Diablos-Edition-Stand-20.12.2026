package com.example.iptv.data.sync

import com.example.iptv.data.model.ContentType
import com.example.iptv.data.parser.ContentClassifier

/**
 * Defines which content scope an IPTV synchronization pass targets.
 * Separating Live-TV from Movies and Series allows DE/AT/CH Live-TV to load
 * and become playable in seconds while Movies & Series are synced independently on demand.
 */
enum class SyncContentScope {
    LIVE_ONLY,
    MOVIES_ONLY,
    SERIES_ONLY,
    ALL;

    val includesLive: Boolean
        get() = this == LIVE_ONLY || this == ALL

    val includesMovies: Boolean
        get() = this == MOVIES_ONLY || this == ALL

    val includesSeries: Boolean
        get() = this == SERIES_ONLY || this == ALL

    fun matchesContentType(type: ContentType): Boolean = when (this) {
        LIVE_ONLY -> type == ContentType.LIVE_TV || type == ContentType.RADIO
        MOVIES_ONLY -> type == ContentType.MOVIE
        SERIES_ONLY -> type == ContentType.SERIES
        ALL -> true
    }
}

object DachSyncPriority {
    /** Strictly DACH countries loaded by default; all other countries (incl. ADULT/INT) are loaded on-demand via Country Selector. */
    val DEFAULT_DACH_COUNTRIES: Set<String> = setOf("DE", "AT", "CH")

    private val DE_PRIMARY_REGEX = Regex(
        """(?i)(^|[\s|\[\(\-_/:•])(DE|GER|DEU|GERMANY|DEUTSCH|DEUTSCHLAND)(\s*[:|\-\])/\s]|$)"""
    )
    private val AT_REGEX = Regex(
        """(?i)(^|[\s|\[\(\-_/:•])(AT|AUT|AUSTRIA|ÖSTERREICH|OESTERREICH)(\s*[:|\-\])/\s]|$)"""
    )
    private val CH_REGEX = Regex(
        """(?i)(^|[\s|\[\(\-_/:•])(CH|CHE|SWISS|SCHWEIZ|SUISSE)(\s*[:|\-\])/\s]|$)"""
    )

    /**
     * Wave priority for category scheduling:
     * 0 = Germany (DE / (DE) / DE:) — Wave 1 (loaded, sorted, and persisted FIRST)
     * 1 = Austria (AT) — Wave 2
     * 2 = Switzerland (CH) — Wave 2
     * 3 = Other / on-demand requested countries — Wave 3
     */
    fun getWavePriority(categoryName: String, resolvedCountryCode: String? = null): Int {
        val code = resolvedCountryCode?.trim()?.uppercase()
        if (code == "DE") return 0
        if (code == "AT") return 1
        if (code == "CH") return 2

        val trimmed = categoryName.trim()
        if (trimmed.isNotEmpty()) {
            val upper = trimmed.uppercase()
            if (upper.startsWith("DE:") || upper.startsWith("DE ") || upper.startsWith("(DE)") ||
                upper.startsWith("[DE]") || upper.startsWith("DE|") || upper.startsWith("DE-") ||
                upper.contains("(DE)") || upper.contains("DE:") || DE_PRIMARY_REGEX.containsMatchIn(trimmed)
            ) {
                return 0
            }
            if (upper.startsWith("AT:") || upper.startsWith("(AT)") || AT_REGEX.containsMatchIn(trimmed)) {
                return 1
            }
            if (upper.startsWith("CH:") || upper.startsWith("(CH)") || CH_REGEX.containsMatchIn(trimmed)) {
                return 2
            }
        }

        val detected = ContentClassifier.detectCountryForGroup(categoryName)
        return when (detected.uppercase()) {
            "DE" -> 0
            "AT" -> 1
            "CH" -> 2
            else -> 3
        }
    }

    /**
     * Fast check whether a category belongs strictly to Wave 1 (Germany DE / (DE) / DE:).
     */
    fun isGermanWave1(categoryName: String, resolvedCountryCode: String? = null): Boolean {
        return getWavePriority(categoryName, resolvedCountryCode) == 0
    }
}
