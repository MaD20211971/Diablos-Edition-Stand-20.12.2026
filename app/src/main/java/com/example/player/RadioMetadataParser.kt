package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment

/**
 * Extracts, combines, and cleans live radio song titles and show names
 * from Media3 [MediaMetadata] and raw stream [Metadata] frames
 * (ICY Shoutcast/Icecast, HLS/AAC ID3 frames, Vorbis comments).
 */
@OptIn(UnstableApi::class)
object RadioMetadataParser {

    private val whitespaceRegex = Regex("\\s+")
    private val controlCharsRegex = Regex("[\\p{Cc}\\p{Cf}]")
    private val rawIcyTitleRegex = Regex("StreamTitle\\s*=\\s*['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)
    private val urlOnlyRegex = Regex(
        "^(https?://\\S+|www\\.\\S+|\\S+\\.(mp3|aac|m3u8|m3u|pls|ogg|opus|flac|stream|de|com|net|org|fm|at|ch)(/\\S*)?)$",
        RegexOption.IGNORE_CASE
    )
    private val alphanumericRegex = Regex("[\\p{L}\\p{N}]")

    private val placeholderTokens = setOf(
        "n/a",
        "na",
        "null",
        "none",
        "unknown",
        "undefined",
        "untitled",
        "no title",
        "no artist",
        "unknown artist",
        "unknown title",
        "live",
        "live stream",
        "livestream",
        "radio",
        "web radio",
        "webradio",
        "internet radio",
        "stream",
        "audio",
        "audio stream",
        "on air",
        "on-air",
        "track",
        "music",
        "werbung",
        "commercial",
        "commercial break",
        "adbreak",
        "ad break",
        "jingle",
        "station id"
    )

    private val leadingTrailingGarbageChars = charArrayOf(
        ' ', '\t', '\r', '\n', '-', '–', '—', '|', '/', '\\', '•', '·', ':', ';', '*', '"', '\''
    )

    fun extractFromMediaMetadata(
        mediaMetadata: MediaMetadata,
        stationTitle: String
    ): String? {
        val artist = firstNonBlank(
            mediaMetadata.artist?.toString(),
            mediaMetadata.albumArtist?.toString()
        )
        val title = firstNonBlank(
            mediaMetadata.title?.toString(),
            mediaMetadata.displayTitle?.toString()
        )
        val combined = combineArtistAndTitle(artist = artist, title = title, stationTitle = stationTitle)
        if (combined != null) return combined

        val fallbacks = listOf(
            mediaMetadata.subtitle?.toString(),
            mediaMetadata.description?.toString(),
            mediaMetadata.albumTitle?.toString(),
            mediaMetadata.station?.toString()
        )
        for (candidate in fallbacks) {
            val cleaned = sanitizeRadioDisplayTitle(candidate, stationTitle)
            if (cleaned != null) return cleaned
        }
        return null
    }

    fun extractFromStreamMetadata(
        metadata: Metadata,
        stationTitle: String
    ): String? {
        var icyTitle: String? = null
        var icyStationName: String? = null
        var artist: String? = null
        var title: String? = null
        var showOrSubtitle: String? = null
        var commentText: String? = null

        for (index in 0 until metadata.length()) {
            when (val entry = metadata.get(index)) {
                is IcyInfo -> {
                    if (icyTitle.isNullOrBlank() && !entry.title.isNullOrBlank()) {
                        icyTitle = entry.title
                    }
                }
                is IcyHeaders -> {
                    if (icyStationName.isNullOrBlank() && !entry.name.isNullOrBlank()) {
                        icyStationName = entry.name
                    }
                }
                is TextInformationFrame -> {
                    val frameValue = entry.values.firstOrNull { it.isNotBlank() }?.trim()
                    if (frameValue.isNullOrBlank()) continue
                    when (entry.id.uppercase()) {
                        "TIT2" -> if (title.isNullOrBlank()) title = frameValue
                        "TPE1", "TPE2" -> if (artist.isNullOrBlank()) artist = frameValue
                        "TIT3", "TRSN", "TALB" -> if (showOrSubtitle.isNullOrBlank()) showOrSubtitle = frameValue
                        "TXXX" -> {
                            val desc = entry.description?.trim()?.uppercase().orEmpty()
                            when {
                                desc.contains("STREAMTITLE") || desc.contains("NOWPLAYING") || desc == "TITLE" -> {
                                    if (title.isNullOrBlank()) title = frameValue
                                }
                                desc == "ARTIST" || desc.contains("PERFORMER") -> {
                                    if (artist.isNullOrBlank()) artist = frameValue
                                }
                                desc.contains("SHOW") || desc.contains("PROGRAM") || desc.contains("SENDUNG") -> {
                                    if (showOrSubtitle.isNullOrBlank()) showOrSubtitle = frameValue
                                }
                                desc.isBlank() && title.isNullOrBlank() -> {
                                    title = frameValue
                                }
                            }
                        }
                    }
                }
                is VorbisComment -> {
                    val value = entry.value.trim()
                    if (value.isBlank()) continue
                    when (entry.key.trim().uppercase()) {
                        "TITLE", "STREAMTITLE", "NOWPLAYING" -> if (title.isNullOrBlank()) title = value
                        "ARTIST", "ALBUMARTIST", "PERFORMER" -> if (artist.isNullOrBlank()) artist = value
                        "SHOW", "PROGRAM", "DESCRIPTION", "ALBUM" -> {
                            if (showOrSubtitle.isNullOrBlank()) showOrSubtitle = value
                        }
                    }
                }
                is CommentFrame -> {
                    val text = entry.text.trim()
                    if (commentText.isNullOrBlank() && text.isNotBlank()) {
                        commentText = text
                    }
                }
            }
        }

        // Priority 1: Artist + Title (ID3/Vorbis/TXXX)
        combineArtistAndTitle(artist = artist, title = title, stationTitle = stationTitle)?.let { return it }

        // Priority 2: Direct ICY StreamTitle (Shoutcast / Icecast)
        sanitizeRadioDisplayTitle(icyTitle, stationTitle)?.let { return it }

        // Priority 3: Show name / Subtitle / Comment / ICY Station header (only if distinct from station name)
        sanitizeRadioDisplayTitle(showOrSubtitle, stationTitle)?.let { return it }
        sanitizeRadioDisplayTitle(commentText, stationTitle)?.let { return it }
        sanitizeRadioDisplayTitle(icyStationName, stationTitle)?.let { return it }

        return null
    }

    internal fun combineArtistAndTitle(
        artist: String?,
        title: String?,
        stationTitle: String
    ): String? {
        val cleanArtist = sanitizeComponent(artist)
        val cleanTitle = sanitizeComponent(title)

        val merged = when {
            !cleanArtist.isNullOrBlank() && !cleanTitle.isNullOrBlank() -> {
                if (cleanTitle.contains(cleanArtist, ignoreCase = true)) {
                    cleanTitle
                } else if (cleanArtist.contains(cleanTitle, ignoreCase = true)) {
                    cleanArtist
                } else {
                    "$cleanArtist – $cleanTitle"
                }
            }
            !cleanTitle.isNullOrBlank() -> cleanTitle
            !cleanArtist.isNullOrBlank() -> cleanArtist
            else -> null
        }

        return sanitizeRadioDisplayTitle(merged, stationTitle)
    }

    internal fun sanitizeRadioDisplayTitle(
        raw: String?,
        stationTitle: String
    ): String? {
        var value = sanitizeComponent(raw) ?: return null

        // Strip redundant leading or trailing station title prefix/suffix (e.g. "SWR3 - Coldplay - Yellow")
        val trimmedStation = stationTitle.trim()
        if (trimmedStation.length >= 3) {
            value = stripStationAffix(value, trimmedStation)
            value = value.trim(*leadingTrailingGarbageChars)
        }

        if (value.length < 2) return null
        if (!alphanumericRegex.containsMatchIn(value)) return null
        if (urlOnlyRegex.matches(value)) return null

        val normalized = normalizeForComparison(value)
        if (normalized.isEmpty()) return null
        if (normalized in placeholderTokens) return null

        val normalizedStation = normalizeForComparison(trimmedStation)
        if (normalizedStation.isNotEmpty() && normalized == normalizedStation) {
            return null
        }

        return value
    }

    private fun sanitizeComponent(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var text = controlCharsRegex.replace(raw, " ")
        rawIcyTitleRegex.find(text)?.groupValues?.getOrNull(1)?.let { extracted ->
            text = extracted
        }
        text = whitespaceRegex.replace(text, " ").trim(*leadingTrailingGarbageChars)
        if (text.length < 2) return null
        if (!alphanumericRegex.containsMatchIn(text)) return null
        if (urlOnlyRegex.matches(text)) return null
        val lower = text.lowercase()
        if (lower in placeholderTokens) return null
        return text
    }

    private fun stripStationAffix(text: String, stationTitle: String): String {
        val separators = listOf(" - ", " – ", " — ", " | ", " : ", ": ", " • ")
        for (sep in separators) {
            val prefix = "$stationTitle$sep"
            if (text.startsWith(prefix, ignoreCase = true) && text.length > prefix.length + 2) {
                return text.substring(prefix.length).trim()
            }
            val suffix = "$sep$stationTitle"
            if (text.endsWith(suffix, ignoreCase = true) && text.length > suffix.length + 2) {
                return text.substring(0, text.length - suffix.length).trim()
            }
        }
        return text
    }

    private fun normalizeForComparison(text: String): String {
        return text
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s/]"), " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    private fun firstNonBlank(vararg candidates: String?): String? {
        return candidates.firstOrNull { !it.isNullOrBlank() }?.trim()
    }
}
