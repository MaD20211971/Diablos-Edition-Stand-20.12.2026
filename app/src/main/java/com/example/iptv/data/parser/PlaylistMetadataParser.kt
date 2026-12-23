package com.example.iptv.data.parser

import com.example.util.DateFormats
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

enum class PlaylistExpiryStatus {
    VALID,
    EXPIRING_SOON,
    EXPIRED,
    UNLIMITED,
    UNKNOWN
}

data class ParsedPlaylistMetadata(
    val expiresAtMs: Long? = null,
    val isUnlimitedExpiry: Boolean = false,
    val explicitlyExpired: Boolean = false,
    val expiryRawText: String = "",
    val accountStatus: String = "",
    val maxConnections: Int = 0,
    val activeConnections: Int = 0
) {
    fun hasAnyMetadata(): Boolean =
        expiresAtMs != null ||
            isUnlimitedExpiry ||
            explicitlyExpired ||
            expiryRawText.isNotBlank() ||
            accountStatus.isNotBlank() ||
            maxConnections > 0 ||
            activeConnections > 0

    fun mergeWith(other: ParsedPlaylistMetadata): ParsedPlaylistMetadata {
        return ParsedPlaylistMetadata(
            expiresAtMs = other.expiresAtMs ?: this.expiresAtMs,
            isUnlimitedExpiry = other.isUnlimitedExpiry || (other.expiresAtMs == null && this.isUnlimitedExpiry),
            explicitlyExpired = other.explicitlyExpired || (other.expiresAtMs == null && !other.isUnlimitedExpiry && this.explicitlyExpired),
            expiryRawText = other.expiryRawText.ifBlank { this.expiryRawText },
            accountStatus = other.accountStatus.ifBlank { this.accountStatus },
            maxConnections = if (other.maxConnections > 0) other.maxConnections else this.maxConnections,
            activeConnections = if (other.activeConnections > 0) other.activeConnections else this.activeConnections
        )
    }

    fun resolveStatus(nowMs: Long = System.currentTimeMillis()): PlaylistExpiryStatus =
        PlaylistMetadataParser.evaluateExpiryStatus(
            expiresAtMs = expiresAtMs,
            isUnlimitedExpiry = isUnlimitedExpiry,
            accountStatus = if (explicitlyExpired && accountStatus.isBlank()) "Expired" else accountStatus,
            nowMs = nowMs
        )
}

/**
 * Pure JVM parser for IPTV account metadata (expiration dates in EN/DE/ISO/Unix formats,
 * unlimited/expired markers, account status, and connection limits) with light OCR error repair.
 */
object PlaylistMetadataParser {

    const val EXPIRING_SOON_WINDOW_MS: Long = 7L * 24L * 60L * 60L * 1000L

    private val UNLIMITED_KEYWORDS = setOf(
        "unlimited", "lifetime", "unbegrenzt", "never", "forever", "no expiry",
        "no expiration", "none", "null", "n/a", "permanent", "dauerhaft", "lebenslang"
    )

    private val EXPIRED_STATUS_KEYWORDS = listOf(
        "expired", "abgelaufen", "banned", "gesperrt", "disabled", "deaktiviert", "inactive", "suspended"
    )

    private val EXPIRY_LABEL_REGEX = Pattern.compile(
        "(?:^|[|;,\\s(])(exp(?:iry|iration|ired)?\\s*(?:date|time|on)?|valid\\s*(?:until|till|thru|through)|ablauf(?:datum)?|gültig\\s*bis|gueltig\\s*bis|end\\s*(?:date|time)|expires?|abl\\.|until|exp)\\s*[:=]\\s*([^|;\\r\\n]+)",
        Pattern.CASE_INSENSITIVE
    )

    private val EXPIRY_LABEL_SPACE_REGEX = Pattern.compile(
        "(?:^|[|;,\\r\\n])\\s*(exp(?:iry|iration)?\\s*date|expires\\s*on|valid\\s*until|ablaufdatum|gültig\\s*bis|gueltig\\s*bis|end\\s*date)\\s+([^|;\\r\\n]+)",
        Pattern.CASE_INSENSITIVE
    )

    private val STATUS_LABEL_REGEX = Pattern.compile(
        "(?:^|[|;,\\s])(account\\s*status|status|state|zustand)\\s*[:=]\\s*([^|;,\\r\\n]+)",
        Pattern.CASE_INSENSITIVE
    )

    private val MAX_CONS_REGEX = Pattern.compile(
        "(?:^|[|;,\\s(])(max\\.?\\s*(?:connections?|conns?|cons|user|users|online|verbindungen)|connections?\\s*limit|allowed\\s*(?:connections?|conns?|cons|verbindungen)|max_connections|max_conn|max_cons|gleichzeitige\\s*verbindungen)\\s*(?:[:=]\\s*|\\s+)(\\d{1,5})",
        Pattern.CASE_INSENSITIVE
    )

    private val ACTIVE_CONS_REGEX = Pattern.compile(
        "(?:^|[|;,\\s(])(active\\s*(?:connections?|conns?|cons|verbindungen)|online\\s*(?:connections?|users?|cons)|aktive\\s*verbindungen|active_cons|active_connections|curr(?:ent)?\\s*cons)\\s*(?:[:=]\\s*|\\s+)(\\d{1,5})",
        Pattern.CASE_INSENSITIVE
    )

    private val CONS_SLASH_REGEX = Pattern.compile(
        "(?:^|[|;,\\s(])(connections?|conns?|conn|cons|verbindungen|max\\.?\\s*cons)\\s*(?:[:=]\\s*|\\s+)(\\d{1,5})\\s*/\\s*(\\d{1,5})",
        Pattern.CASE_INSENSITIVE
    )

    private val UNIX_TS_REGEX = Regex("""^\d{9,13}$""")
    private val TIME_PART_REGEX = Regex("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)
    private val ORDINAL_DAY_REGEX = Regex("""\b(\d{1,2})(st|nd|rd|th)\b""", RegexOption.IGNORE_CASE)

    private val MONTH_MAP: Map<String, Int> = mapOf(
        // English
        "jan" to Calendar.JANUARY, "january" to Calendar.JANUARY,
        "feb" to Calendar.FEBRUARY, "february" to Calendar.FEBRUARY,
        "mar" to Calendar.MARCH, "march" to Calendar.MARCH,
        "apr" to Calendar.APRIL, "april" to Calendar.APRIL,
        "may" to Calendar.MAY,
        "jun" to Calendar.JUNE, "june" to Calendar.JUNE,
        "jul" to Calendar.JULY, "july" to Calendar.JULY,
        "aug" to Calendar.AUGUST, "august" to Calendar.AUGUST,
        "sep" to Calendar.SEPTEMBER, "sept" to Calendar.SEPTEMBER, "september" to Calendar.SEPTEMBER,
        "oct" to Calendar.OCTOBER, "october" to Calendar.OCTOBER,
        "nov" to Calendar.NOVEMBER, "november" to Calendar.NOVEMBER,
        "dec" to Calendar.DECEMBER, "december" to Calendar.DECEMBER,
        // German
        "januar" to Calendar.JANUARY, "jänner" to Calendar.JANUARY, "jaenner" to Calendar.JANUARY,
        "februar" to Calendar.FEBRUARY,
        "mär" to Calendar.MARCH, "märz" to Calendar.MARCH, "maerz" to Calendar.MARCH, "mrz" to Calendar.MARCH,
        "mai" to Calendar.MAY,
        "juni" to Calendar.JUNE,
        "juli" to Calendar.JULY,
        "okt" to Calendar.OCTOBER, "oktober" to Calendar.OCTOBER,
        "dez" to Calendar.DECEMBER, "dezember" to Calendar.DECEMBER
    )

    private val EN_MONTH_DAY_YEAR_REGEX = Regex(
        """\b([A-Za-zäöüÄÖÜ]{3,12})\.?\s+(\d{1,2}),?\s+(\d{4})(?:[\s,at-]+(\d{1,2}:\d{2}(?::\d{2})?(?:\s*[ap]m)?))?\b""",
        RegexOption.IGNORE_CASE
    )

    private val DAY_MONTH_YEAR_REGEX = Regex(
        """\b(\d{1,2})\.?\s+([A-Za-zäöüÄÖÜ]{3,12})\.?,?\s+(\d{4})(?:[\s,at-]+(\d{1,2}:\d{2}(?::\d{2})?(?:\s*[ap]m)?))?\b""",
        RegexOption.IGNORE_CASE
    )

    private val YEAR_MONTH_DAY_ALPHA_REGEX = Regex(
        """\b(\d{4})[-.\s]([A-Za-zäöüÄÖÜ]{3,12})\.?[-.\s](\d{1,2})(?:[\s,T-]+(\d{1,2}:\d{2}(?::\d{2})?(?:\s*[ap]m)?))?\b""",
        RegexOption.IGNORE_CASE
    )

    private val ISO_DATE_TIME_REGEX = Regex(
        """\b(\d{4})-(\d{1,2})-(\d{1,2})(?:[T\s]+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*(am|pm))?(?:\s*(Z|[+-]\d{2}:?\d{2}))?)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val DOT_DATE_TIME_REGEX = Regex(
        """\b(\d{1,2})\.(\d{1,2})\.(\d{4}|\d{2})(?:[\s,]+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*(am|pm))?)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val SLASH_DATE_TIME_REGEX = Regex(
        """\b(\d{1,2})[/-](\d{1,2})[/-](\d{4})(?:[\s,]+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*(am|pm))?)?\b""",
        RegexOption.IGNORE_CASE
    )

    fun extractFromLine(rawLine: String): ParsedPlaylistMetadata {
        if (rawLine.isBlank()) return ParsedPlaylistMetadata()
        val line = normalizeOcrPunctuation(rawLine)
        var meta = ParsedPlaylistMetadata()

        // 1. Expiration field (label with : or =, fallback space-separated label)
        val expMatcher = EXPIRY_LABEL_REGEX.matcher(line)
        val expValueCandidate = if (expMatcher.find()) {
            expMatcher.group(2)?.trim()
        } else {
            val spaceMatcher = EXPIRY_LABEL_SPACE_REGEX.matcher(line)
            if (spaceMatcher.find()) spaceMatcher.group(2)?.trim() else null
        }

        if (!expValueCandidate.isNullOrBlank()) {
            val trimmedValue = expValueCandidate
                .replace(Regex("""\s+(?:status|max|active|connections|cons|user|pass|mac|url|host|portal|server)\b.*$""", RegexOption.IGNORE_CASE), "")
                .trim()
                .trimEnd(',', ';', '|', ')')

            val parsedDate = parseExpirationValue(trimmedValue)
            meta = meta.mergeWith(parsedDate)
        }

        // 2. Account Status
        val statusMatcher = STATUS_LABEL_REGEX.matcher(line)
        if (statusMatcher.find()) {
            val rawStatus = statusMatcher.group(2)
                ?.replace(Regex("""\s+(?:exp|expires|valid|max|active|cons|connections)\b.*$""", RegexOption.IGNORE_CASE), "")
                ?.trim()
                ?.trimEnd(',', ';', '|')
                .orEmpty()
            if (rawStatus.isNotBlank() && rawStatus.length <= 32) {
                val lowerStatus = rawStatus.lowercase(Locale.ROOT)
                val normalized = normalizeAccountStatus(rawStatus)
                val expFlag = EXPIRED_STATUS_KEYWORDS.any { lowerStatus.contains(it) }
                meta = meta.copy(
                    accountStatus = normalized,
                    explicitlyExpired = meta.explicitlyExpired || expFlag
                )
            }
        }

        // 3. Connections (e.g. Connections: 1/3, Max connections: 5, Active connections: 2)
        val slashMatcher = CONS_SLASH_REGEX.matcher(line)
        if (slashMatcher.find()) {
            val active = slashMatcher.group(2)?.toIntOrNull() ?: 0
            val max = slashMatcher.group(3)?.toIntOrNull() ?: 0
            if (max > 0) meta = meta.copy(maxConnections = max)
            if (active >= 0 && slashMatcher.group(2) != null) meta = meta.copy(activeConnections = active)
        }

        val maxMatcher = MAX_CONS_REGEX.matcher(line)
        if (maxMatcher.find()) {
            val max = maxMatcher.group(2)?.toIntOrNull() ?: 0
            if (max > 0) meta = meta.copy(maxConnections = max)
        }

        val activeMatcher = ACTIVE_CONS_REGEX.matcher(line)
        if (activeMatcher.find()) {
            val active = activeMatcher.group(2)?.toIntOrNull() ?: 0
            if (active > 0) meta = meta.copy(activeConnections = active)
        }

        return meta
    }

    /**
     * Parses a raw expiration string (e.g. from text, OCR, Edit dialog, or Xtream API).
     */
    fun parseExpirationValue(rawValue: String, timeZone: TimeZone = TimeZone.getDefault()): ParsedPlaylistMetadata {
        val cleaned = repairOcrDateText(rawValue)
        if (cleaned.isBlank()) return ParsedPlaylistMetadata()

        val lower = cleaned.lowercase(Locale.ROOT).trim().trimEnd('.', ',', ';')

        // Explicit unlimited / lifetime
        if (lower in UNLIMITED_KEYWORDS ||
            lower.contains("unlimited") ||
            lower.contains("lifetime") ||
            lower.contains("unbegrenzt") ||
            lower.contains("lebenslang")
        ) {
            return ParsedPlaylistMetadata(
                expiresAtMs = null,
                isUnlimitedExpiry = true,
                explicitlyExpired = false,
                expiryRawText = cleaned
            )
        }

        // Pure text marker without date (e.g. "Expired" / "Abgelaufen")
        val parsedTs = parseDateToMillis(cleaned, timeZone)
        if (parsedTs != null) {
            return ParsedPlaylistMetadata(
                expiresAtMs = parsedTs,
                isUnlimitedExpiry = false,
                explicitlyExpired = false,
                expiryRawText = cleaned
            )
        }

        if (EXPIRED_STATUS_KEYWORDS.any { lower.contains(it) }) {
            return ParsedPlaylistMetadata(
                expiresAtMs = null,
                isUnlimitedExpiry = false,
                explicitlyExpired = true,
                expiryRawText = cleaned
            )
        }

        return ParsedPlaylistMetadata(expiryRawText = cleaned)
    }

    /**
     * Parses an API expiration value (such as Xtream user_info.exp_date or Stalker expire_billing_date).
     */
    fun parseApiExpiration(rawExpDate: String?, accountStatus: String = ""): ParsedPlaylistMetadata {
        val value = rawExpDate?.trim().orEmpty()
        if (value.isEmpty() || value == "0" || value.equals("null", ignoreCase = true) || value.equals("none", ignoreCase = true)) {
            val isActive = accountStatus.equals("Active", ignoreCase = true)
            return ParsedPlaylistMetadata(
                expiresAtMs = null,
                isUnlimitedExpiry = isActive && (value == "0" || value.equals("null", ignoreCase = true)),
                accountStatus = normalizeAccountStatus(accountStatus),
                expiryRawText = if (isActive) "Unlimited" else ""
            )
        }
        val parsed = parseExpirationValue(value)
        val normStatus = normalizeAccountStatus(accountStatus)
        val expFlag = EXPIRED_STATUS_KEYWORDS.any { normStatus.lowercase(Locale.ROOT).contains(it) }
        return parsed.copy(
            accountStatus = normStatus,
            explicitlyExpired = parsed.explicitlyExpired || expFlag
        )
    }

    /**
     * Parses EN/DE/ISO/EU/Unix date strings into epoch milliseconds.
     * Date-only strings resolve to 23:59:59.999 in [timeZone] so today's date stays valid until midnight.
     */
    fun parseDateToMillis(rawInput: String, timeZone: TimeZone = TimeZone.getDefault()): Long? {
        val text = repairOcrDateText(rawInput)
        if (text.isBlank()) return null

        // 1. Unix timestamp (seconds or milliseconds)
        if (UNIX_TS_REGEX.matches(text)) {
            val rawNum = text.toLongOrNull() ?: return null
            if (rawNum <= 0L) return null
            val millis = if (rawNum < 10_000_000_000L) rawNum * 1000L else rawNum
            return millis.takeIf { it in 946_684_800_000L..4_102_444_800_000L } // 2000..2100
        }

        // 2. English Month Day, Year [Time] -> e.g. "January 29, 2028, 3:02 pm" or "Jan 29 2028"
        EN_MONTH_DAY_YEAR_REGEX.find(text)?.let { m ->
            val month = lookupMonth(m.groupValues[1])
            val day = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            val timePart = m.groupValues[4].takeIf { it.isNotBlank() }
            if (month != null && day != null && year != null) {
                return buildMillis(year, month, day, timePart, timeZone)
            }
        }

        // 3. Day Month Year [Time] -> e.g. "29 Jan 2028, 15:02" or "29. Januar 2028"
        DAY_MONTH_YEAR_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull()
            val month = lookupMonth(m.groupValues[2])
            val year = m.groupValues[3].toIntOrNull()
            val timePart = m.groupValues[4].takeIf { it.isNotBlank() }
            if (month != null && day != null && year != null) {
                return buildMillis(year, month, day, timePart, timeZone)
            }
        }

        // 4. Year-Month-Day alpha -> e.g. "2028-Jan-29"
        YEAR_MONTH_DAY_ALPHA_REGEX.find(text)?.let { m ->
            val year = m.groupValues[1].toIntOrNull()
            val month = lookupMonth(m.groupValues[2])
            val day = m.groupValues[3].toIntOrNull()
            val timePart = m.groupValues[4].takeIf { it.isNotBlank() }
            if (month != null && day != null && year != null) {
                return buildMillis(year, month, day, timePart, timeZone)
            }
        }

        // 5. ISO 8601 -> e.g. "2028-01-29" or "2028-01-29 15:02:00" or "2028-01-29T15:02:00Z"
        ISO_DATE_TIME_REGEX.find(text)?.let { m ->
            val year = m.groupValues[1].toIntOrNull()
            val monthNum = m.groupValues[2].toIntOrNull()
            val day = m.groupValues[3].toIntOrNull()
            if (year != null && monthNum != null && day != null && monthNum in 1..12 && day in 1..31) {
                val hasTime = m.groupValues[4].isNotBlank()
                val tz = m.groupValues[8].takeIf { it.isNotBlank() }?.let { rawTz ->
                    if (rawTz.equals("Z", ignoreCase = true)) TimeZone.getTimeZone("UTC")
                    else TimeZone.getTimeZone("GMT$rawTz")
                } ?: timeZone
                val timeStr = if (hasTime) {
                    buildString {
                        append(m.groupValues[4]).append(':').append(m.groupValues[5])
                        if (m.groupValues[6].isNotBlank()) append(':').append(m.groupValues[6])
                        if (m.groupValues[7].isNotBlank()) append(' ').append(m.groupValues[7])
                    }
                } else null
                return buildMillis(year, monthNum - 1, day, timeStr, tz)
            }
        }

        // 6. German/EU dotted -> e.g. "29.01.2028", "29.01.28", "29.01.2028 15:02"
        DOT_DATE_TIME_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull()
            val monthNum = m.groupValues[2].toIntOrNull()
            val rawYear = m.groupValues[3].toIntOrNull()
            val year = if (rawYear != null && rawYear < 100) 2000 + rawYear else rawYear
            if (year != null && monthNum != null && day != null && monthNum in 1..12 && day in 1..31) {
                val timeStr = if (m.groupValues[4].isNotBlank()) {
                    buildString {
                        append(m.groupValues[4]).append(':').append(m.groupValues[5])
                        if (m.groupValues[6].isNotBlank()) append(':').append(m.groupValues[6])
                        if (m.groupValues[7].isNotBlank()) append(' ').append(m.groupValues[7])
                    }
                } else null
                return buildMillis(year, monthNum - 1, day, timeStr, timeZone)
            }
        }

        // 7. Slash/dash numeric -> e.g. "29/01/2028" (EU) or "01/29/2028" (US when second > 12)
        SLASH_DATE_TIME_REGEX.find(text)?.let { m ->
            val p1 = m.groupValues[1].toIntOrNull()
            val p2 = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            if (p1 != null && p2 != null && year != null) {
                val (day, monthNum) = if (p1 <= 12 && p2 > 12) {
                    p2 to p1
                } else {
                    p1 to p2
                }
                if (monthNum in 1..12 && day in 1..31) {
                    val timeStr = if (m.groupValues[4].isNotBlank()) {
                        buildString {
                            append(m.groupValues[4]).append(':').append(m.groupValues[5])
                            if (m.groupValues[6].isNotBlank()) append(':').append(m.groupValues[6])
                            if (m.groupValues[7].isNotBlank()) append(' ').append(m.groupValues[7])
                        }
                    } else null
                    return buildMillis(year, monthNum - 1, day, timeStr, timeZone)
                }
            }
        }

        return null
    }

    fun evaluateExpiryStatus(
        expiresAtMs: Long?,
        isUnlimitedExpiry: Boolean,
        accountStatus: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): PlaylistExpiryStatus {
        val lowerStatus = accountStatus.trim().lowercase(Locale.ROOT)
        if (lowerStatus.isNotEmpty() && EXPIRED_STATUS_KEYWORDS.any { lowerStatus.contains(it) }) {
            return PlaylistExpiryStatus.EXPIRED
        }
        if (isUnlimitedExpiry) return PlaylistExpiryStatus.UNLIMITED
        if (expiresAtMs == null) return PlaylistExpiryStatus.UNKNOWN
        return when {
            expiresAtMs <= nowMs -> PlaylistExpiryStatus.EXPIRED
            expiresAtMs - nowMs <= EXPIRING_SOON_WINDOW_MS -> PlaylistExpiryStatus.EXPIRING_SOON
            else -> PlaylistExpiryStatus.VALID
        }
    }

    fun formatExpiryDate(expiresAtMs: Long, includeTime: Boolean = true, isEnglish: Boolean = false): String {
        val pattern = when {
            isEnglish && includeTime -> "MMM d, yyyy, h:mm a"
            isEnglish -> "MMM d, yyyy"
            includeTime -> "dd.MM.yyyy, HH:mm"
            else -> "dd.MM.yyyy"
        }
        val locale = if (isEnglish) Locale.US else Locale.GERMANY
        val cal = Calendar.getInstance().apply { timeInMillis = expiresAtMs }
        val isEndOfDayPlaceholder = cal.get(Calendar.HOUR_OF_DAY) == 23 &&
            cal.get(Calendar.MINUTE) == 59 &&
            cal.get(Calendar.SECOND) == 59
        val effectivePattern = if (includeTime && isEndOfDayPlaceholder) {
            if (isEnglish) "MMM d, yyyy" else "dd.MM.yyyy"
        } else {
            pattern
        }
        return DateFormats.format(expiresAtMs, effectivePattern, locale)
    }

    fun formatExpiryInput(expiresAtMs: Long?, isUnlimitedExpiry: Boolean): String {
        if (isUnlimitedExpiry) return "Unbegrenzt"
        if (expiresAtMs == null) return ""
        return formatExpiryDate(expiresAtMs, includeTime = true, isEnglish = false)
    }

    fun formatExpiryBadge(
        expiresAtMs: Long?,
        isUnlimitedExpiry: Boolean,
        accountStatus: String = "",
        nowMs: Long = System.currentTimeMillis(),
        isEnglish: Boolean = false
    ): String? {
        val status = evaluateExpiryStatus(expiresAtMs, isUnlimitedExpiry, accountStatus, nowMs)
        return when (status) {
            PlaylistExpiryStatus.UNLIMITED -> if (isEnglish) "Unlimited" else "Unbegrenzt"
            PlaylistExpiryStatus.EXPIRED -> {
                if (expiresAtMs != null) {
                    val d = formatExpiryDate(expiresAtMs, includeTime = false, isEnglish = isEnglish)
                    if (isEnglish) "EXPIRED ($d)" else "ABGELAUFEN ($d)"
                } else {
                    if (isEnglish) "EXPIRED" else "ABGELAUFEN"
                }
            }
            PlaylistExpiryStatus.EXPIRING_SOON -> {
                val remainingMs = ((expiresAtMs ?: nowMs) - nowMs).coerceAtLeast(0L)
                val dayMs = 24L * 60L * 60L * 1000L
                val days = if (remainingMs < dayMs) 0L else kotlin.math.ceil(remainingMs.toDouble() / dayMs.toDouble()).toLong()
                val label = when {
                    days <= 0L -> if (isEnglish) "Expires today" else "Läuft heute ab"
                    days == 1L -> if (isEnglish) "Expires in 1d" else "Läuft in 1 T. ab"
                    else -> if (isEnglish) "Expires in ${days}d" else "Läuft in $days T. ab"
                }
                label
            }
            PlaylistExpiryStatus.VALID -> {
                val d = formatExpiryDate(expiresAtMs ?: return null, includeTime = false, isEnglish = isEnglish)
                if (isEnglish) "Valid until $d" else "Gültig bis $d"
            }
            PlaylistExpiryStatus.UNKNOWN -> null
        }
    }

    fun normalizeAccountStatus(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return when (trimmed.lowercase(Locale.ROOT)) {
            "active", "aktiv", "ok", "valid" -> "Active"
            "expired", "abgelaufen" -> "Expired"
            "banned", "gesperrt" -> "Banned"
            "disabled", "deaktiviert" -> "Disabled"
            "trial", "test" -> "Trial"
            "inactive", "inaktiv" -> "Inactive"
            else -> trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }

    private fun lookupMonth(rawMonth: String): Int? {
        val lower = rawMonth.trim().trimEnd('.').lowercase(Locale.ROOT)
        MONTH_MAP[lower]?.let { return it }
        // Light OCR tolerance for common trailing/inner character substitutions
        val repaired = lower
            .replace("v", "y")
            .replace("0", "o")
            .replace("1", "l")
            .replace("rn", "m")
        return MONTH_MAP[repaired]
    }

    private fun buildMillis(
        year: Int,
        monthZeroBased: Int,
        day: Int,
        timePart: String?,
        timeZone: TimeZone
    ): Long? {
        if (year !in 2000..2100 || monthZeroBased !in 0..11 || day !in 1..31) return null
        val cal = Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
        }

        if (!timePart.isNullOrBlank()) {
            val tm = TIME_PART_REGEX.find(timePart)
            if (tm != null) {
                var hour = tm.groupValues[1].toIntOrNull() ?: 0
                val minute = tm.groupValues[2].toIntOrNull() ?: 0
                val second = tm.groupValues[3].toIntOrNull() ?: 0
                val ampm = tm.groupValues[4].lowercase(Locale.ROOT)
                if (ampm == "pm" && hour in 1..11) hour += 12
                if (ampm == "am" && hour == 12) hour = 0
                if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
                cal.set(Calendar.HOUR_OF_DAY, hour)
                cal.set(Calendar.MINUTE, minute)
                cal.set(Calendar.SECOND, second)
                cal.set(Calendar.MILLISECOND, 0)
            } else {
                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                cal.set(Calendar.MILLISECOND, 999)
            }
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
        }

        return runCatching { cal.timeInMillis }.getOrNull()
    }

    private fun normalizeOcrPunctuation(raw: String): String {
        return raw
            .replace('\u00A0', ' ')
            .replace('–', '-')
            .replace('—', '-')
            .replace('：', ':')
            .replace("  ", " ")
            .trim()
    }

    private fun repairOcrDateText(raw: String): String {
        var s = normalizeOcrPunctuation(raw)
        s = s.replace(ORDINAL_DAY_REGEX) { it.groupValues[1] }
        // Repair OCR letter O/I only inside numeric year/date sequences
        s = s.replace(Regex("""(?<=\d)[oO](?=\d)"""), "0")
        s = s.replace(Regex("""(?<=\d)[lI](?=\d)"""), "1")
        s = s.replace("Januarv", "January", ignoreCase = true)
        s = s.replace("Februarv", "February", ignoreCase = true)
        s = s.replace("Julv", "July", ignoreCase = true)
        s = s.replace("Mav ", "May ", ignoreCase = true)
        s = s.replace("p.m.", "pm", ignoreCase = true)
        s = s.replace("a.m.", "am", ignoreCase = true)
        s = s.replace(Regex("""\s+"""), " ")
        return s.trim()
    }
}
