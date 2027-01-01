package com.example.domain.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Stable
enum class NavigationTab(@StringRes val labelResId: Int) {
    LIVE_TV(R.string.nav_live_tv),
    MOVIES(R.string.nav_movies),
    SERIES(R.string.nav_series),
    EPG_TIMELINE(R.string.nav_epg_grid),
    RADIO(R.string.nav_radio),
    FAVORITES(R.string.nav_favorites),
    SETTINGS(R.string.nav_settings)
}

@Stable
enum class PlayerEngine(val displayName: String) {
    NEXUS_PLAYER("NexusPlayer"),
    VLC_PLAYER("VLC Player")
}

@Stable
enum class VodSortOption(
    val id: String,
    val subIdMovie: String,
    val subIdSeries: String,
    @StringRes val labelResId: Int
) {
    TRENDING_DAY("trendingDay", "movie/trendingDay", "series/trendingDay", R.string.sort_trending_day),
    POPULARITY("popularity", "movie/popularity", "series/popularity", R.string.sort_popularity),
    TRENDING_WEEK("trendingWeek", "", "", R.string.sort_trending_week),
    RELEASE_DATE("releaseDate", "", "", R.string.sort_release_date)
}

@Immutable
data class VodGenreFilter(
    val key: String,
    val name: String
)

@Immutable
data class StreamSource(
    val url: String,
    val name: String,
    val languages: List<String> = emptyList(),
    val tag: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val notWebReady: Boolean = false
) {
    val displayLabel: String
        get() = buildString {
            append(name.ifBlank { "Server" })
            if (!tag.isNullOrBlank()) append(" • $tag")
            if (languages.isNotEmpty()) append(" (${languages.joinToString("/").uppercase(Locale.GERMAN)})")
        }
}

@Immutable
data class PlayableStream(
    val id: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val badgeText: String,
    val resolution: String,
    val isLive: Boolean,
    val accentColorHex: Long,
    val sources: List<StreamSource> = emptyList(),
    val activeSourceUrl: String? = null,
    val mimeType: String? = null,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val isRadio: Boolean = false,
    val logoUrl: String = "",
    val radioStationUuid: String? = null,
    val radioCodecHint: String? = null,
    val radioBitrateKbps: Int = 0,
    val startPositionMs: Long = 0L
)

@Immutable
data class TvProgram(
    val id: String,
    val channelId: String,
    val title: String,
    val description: String,
    val category: String,
    val startEpochSec: Long,
    val stopEpochSec: Long,
    val subtitle: String = "",
    val episodeInfo: String = "",
    val year: String = "",
    val country: String = "",
    val rating: String = "",
    val directors: String = "",
    val cast: String = "",
    val imageUrl: String = "",
    val extraDetails: List<Pair<String, String>> = emptyList()
) {
    val formattedSubtitleOrEpisode: String
        get() = listOf(episodeInfo.trim(), subtitle.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" • ")

    val hasMetaBadges: Boolean
        get() = year.isNotBlank() || country.isNotBlank() || rating.isNotBlank()

    val durationMinutes: Int
        get() = ((stopEpochSec - startEpochSec) / 60L).toInt().coerceAtLeast(1)

    val formattedTimeRange: String
        get() = "${formatEpochTime(startEpochSec)} – ${formatEpochTime(stopEpochSec)}"

    val formattedStartTime: String
        get() = formatEpochTime(startEpochSec)

    fun isRunningAt(epochSec: Long): Boolean {
        return epochSec in startEpochSec until stopEpochSec
    }

    fun progressAt(epochSec: Long): Float {
        if (epochSec <= startEpochSec) return 0f
        if (epochSec >= stopEpochSec) return 1f
        val total = (stopEpochSec - startEpochSec).coerceAtLeast(1L).toFloat()
        return ((epochSec - startEpochSec).toFloat() / total).coerceIn(0f, 1f)
    }

    fun remainingMinutesAt(epochSec: Long): Int {
        return ((stopEpochSec - epochSec) / 60L).toInt().coerceAtLeast(0)
    }

    companion object {
        private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.GERMAN)
        }

        fun formatEpochTime(epochSec: Long): String {
            val formatter = timeFormat.get() ?: SimpleDateFormat("HH:mm", Locale.GERMAN)
            return formatter.format(Date(epochSec * 1000L))
        }
    }
}

@Immutable
data class TvChannel(
    val id: String,
    val number: Int,
    val name: String,
    val shortCode: String,
    val group: String,
    val logoUrl: String,
    val playUrl: String,
    val accentColorHex: Long,
    val programs: List<TvProgram>
) {
    val formattedChannelNumber: String
        get() = String.format(Locale.GERMAN, "CH %03d", number)
}

@Immutable
data class ChannelWithSchedule(
    val channel: TvChannel,
    val currentProgram: TvProgram?,
    val nextProgram: TvProgram?,
    val liveProgress: Float,
    val remainingLiveMinutes: Int,
    val isFavorite: Boolean
)

@Immutable
data class VodMovie(
    val id: String,
    val ids: Map<String, String>,
    val title: String,
    val originalTitle: String,
    val releaseDate: String,
    val releaseYear: Int,
    val runtimeMinutes: Int,
    val rating: String,
    val genres: List<String>,
    val description: String,
    val posterUrl: String,
    val backdropUrl: String,
    val director: String,
    val cast: String,
    val accentColorHex: Long,
    val isFavorite: Boolean = false,
    val preloadedSources: List<StreamSource> = emptyList()
)

@Immutable
data class SeriesEpisode(
    val id: String,
    val seriesId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val releaseDate: String,
    val posterUrl: String
) {
    val codeLabel: String
        get() = String.format(Locale.GERMAN, "S%02dE%02d", seasonNumber, episodeNumber)
}

@Immutable
data class VodSeries(
    val id: String,
    val ids: Map<String, String>,
    val title: String,
    val originalTitle: String,
    val releaseDate: String,
    val rating: String,
    val genres: List<String>,
    val description: String,
    val posterUrl: String,
    val backdropUrl: String,
    val accentColorHex: Long,
    val episodes: List<SeriesEpisode> = emptyList(),
    val isDetailsLoaded: Boolean = false,
    val isFavorite: Boolean = false
) {
    val seasonsCount: Int
        get() = episodes.map { it.seasonNumber }.distinct().size
}

@Immutable
data class KoolPagedResult<T>(
    val items: List<T>,
    val nextCursor: String?,
    val availableGroups: List<String> = emptyList()
)

@Immutable
data class KoolScanReport(
    val scannedEndpoint: String = "",
    val httpStatusCode: Int = 0,
    val responseTimeMs: Long = 0L,
    val liveTvDiscovered: Int = 0,
    val moviesDiscovered: Int = 0,
    val seriesDiscovered: Int = 0,
    val statusDetail: String = "Verbinde…",
    val isScanning: Boolean = false,
    val errorMessage: String? = null
)

@Immutable
sealed interface RecentlyWatchedItem {
    val historyKey: String
    val title: String
    val subtitle: String
    val badgeText: String
    val imageUrl: String
    val accentColorHex: Long
    val watchedAtEpochMs: Long

    @Immutable
    data class LiveChannelEntry(
        val channel: TvChannel,
        override val watchedAtEpochMs: Long
    ) : RecentlyWatchedItem {
        override val historyKey: String get() = "channel:${channel.id}"
        override val title: String get() = channel.name
        override val subtitle: String
            get() = channel.programs.firstOrNull()?.title?.takeIf { it.isNotBlank() }
                ?: channel.group.ifBlank { "LiveTV" }
        override val badgeText: String get() = "LIVE"
        override val imageUrl: String get() = channel.logoUrl
        override val accentColorHex: Long get() = channel.accentColorHex
    }

    @Immutable
    data class MovieEntry(
        val movie: VodMovie,
        val preferredSourceUrl: String? = null,
        override val watchedAtEpochMs: Long
    ) : RecentlyWatchedItem {
        override val historyKey: String get() = "movie:${movie.id}"
        override val title: String get() = movie.title
        override val subtitle: String
            get() = buildString {
                if (movie.releaseYear > 0) append(movie.releaseYear)
                if (movie.genres.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append(movie.genres.first())
                }
            }.ifBlank { "Film" }
        override val badgeText: String get() = "FILM"
        override val imageUrl: String get() = movie.posterUrl.ifBlank { movie.backdropUrl }
        override val accentColorHex: Long get() = movie.accentColorHex
    }

    companion object {
        const val MAX_HISTORY_ITEMS = 5
    }
}

@Immutable
data class VodWatchProgress(
    val progressKey: String,
    val isSeries: Boolean,
    val movie: VodMovie? = null,
    val series: VodSeries? = null,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val episodeId: String = "",
    val episodeTitle: String = "",
    val preferredSourceUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
    val isCompleted: Boolean = false
) {
    val title: String
        get() = if (isSeries) {
            series?.title.orEmpty()
        } else {
            movie?.title.orEmpty()
        }

    val posterUrl: String
        get() = if (isSeries) {
            series?.posterUrl?.ifBlank { series.backdropUrl }.orEmpty()
        } else {
            movie?.posterUrl?.ifBlank { movie.backdropUrl }.orEmpty()
        }

    val episodeCodeLabel: String
        get() = if (isSeries && seasonNumber > 0 && episodeNumber > 0) {
            String.format(Locale.GERMAN, "S%02dE%02d", seasonNumber, episodeNumber)
        } else {
            ""
        }

    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingMs: Long
        get() = if (durationMs > 0L) (durationMs - positionMs).coerceAtLeast(0L) else 0L

    val remainingMinutes: Int
        get() = if (durationMs > 0L) {
            ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
        } else {
            0
        }

    val isUnfinished: Boolean
        get() = !isCompleted &&
            positionMs >= MIN_RESUME_POSITION_MS &&
            !isNearEnd(positionMs, durationMs)

    val formattedPosition: String
        get() = formatPlaybackTime(positionMs)

    val formattedDuration: String
        get() = formatPlaybackTime(durationMs)

    companion object {
        const val MIN_RESUME_POSITION_MS = 5_000L
        const val COMPLETED_FRACTION_THRESHOLD = 0.92f
        const val COMPLETED_REMAINING_THRESHOLD_MS = 45_000L
        const val MAX_STORED_ENTRIES = 60

        fun movieKey(movieId: String): String = "movie:$movieId"

        fun episodeKey(seriesId: String, seasonNumber: Int, episodeNumber: Int): String =
            "series:$seriesId:s$seasonNumber:e$episodeNumber"

        fun isNearEnd(positionMs: Long, durationMs: Long): Boolean {
            if (durationMs <= 0L) return false
            val fraction = positionMs.toFloat() / durationMs.toFloat()
            val remaining = (durationMs - positionMs).coerceAtLeast(0L)
            return fraction >= COMPLETED_FRACTION_THRESHOLD ||
                (fraction >= 0.80f && remaining <= COMPLETED_REMAINING_THRESHOLD_MS)
        }

        fun formatPlaybackTime(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) / 1_000L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.GERMAN, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.GERMAN, "%02d:%02d", minutes, seconds)
            }
        }
    }
}

