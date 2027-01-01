package com.example.domain.usecase

import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.repository.TvRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BuildProgramGuideUseCase(
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    suspend operator fun invoke(
        channels: List<TvChannel>,
        favoriteIds: Set<String>,
        searchQuery: String,
        nowEpochSec: Long,
        sortByStreamQuality: Boolean = false
    ): List<ChannelWithSchedule> {
        if (channels.isEmpty()) return emptyList()
        if (channels.size < OFFLOAD_THRESHOLD) {
            return buildGuide(channels, favoriteIds, searchQuery, nowEpochSec, sortByStreamQuality)
        }
        return withContext(defaultDispatcher) {
            buildGuide(channels, favoriteIds, searchQuery, nowEpochSec, sortByStreamQuality)
        }
    }

    private fun buildGuide(
        channels: List<TvChannel>,
        favoriteIds: Set<String>,
        searchQuery: String,
        nowEpochSec: Long,
        sortByStreamQuality: Boolean
    ): List<ChannelWithSchedule> {
        val trimmedQuery = searchQuery.trim().lowercase()
        val hasQuery = trimmedQuery.isNotEmpty()
        val result = ArrayList<ChannelWithSchedule>(channels.size)

        for (channel in channels) {
            if (hasQuery) {
                val matchesChannel = channel.name.contains(trimmedQuery, ignoreCase = true) ||
                    channel.group.contains(trimmedQuery, ignoreCase = true) ||
                    channel.programs.any { it.title.contains(trimmedQuery, ignoreCase = true) }
                if (!matchesChannel) continue
            }

            val programs = channel.programs
            val liveIdx = programs.indexOfFirst { it.isRunningAt(nowEpochSec) }
            val currentProgram = if (liveIdx >= 0) programs[liveIdx] else programs.firstOrNull()
            val nextProgram = if (liveIdx >= 0 && liveIdx + 1 < programs.size) {
                programs[liveIdx + 1]
            } else if (liveIdx < 0 && programs.size > 1) {
                programs[1]
            } else {
                null
            }

            result.add(
                ChannelWithSchedule(
                    channel = channel,
                    currentProgram = currentProgram,
                    nextProgram = nextProgram,
                    liveProgress = currentProgram?.progressAt(nowEpochSec) ?: 0f,
                    remainingLiveMinutes = currentProgram?.remainingMinutesAt(nowEpochSec) ?: 0,
                    isFavorite = favoriteIds.contains(channel.id)
                )
            )
        }
        return if (sortByStreamQuality && result.size > 1) {
            result.sortedBy { streamQualityRank(it.channel.name) }
        } else {
            result
        }
    }

    companion object {
        private const val OFFLOAD_THRESHOLD = 200
        private val HD_PLUS_REGEX = Regex("(?i)(?:(?<![a-z0-9])hd\\s*\\+(?![a-z0-9])|(?<![a-z0-9])hd\\s*plus(?![a-z0-9]))")
        private val FHD_REGEX = Regex("(?i)(?:(?<![a-z0-9])fhd(?![a-z0-9])|(?<![a-z0-9])full\\s*-?\\s*hd(?![a-z0-9+]))")
        private val HD_REGEX = Regex("(?i)(?<![a-z0-9])hd(?![a-z0-9+])")
        private val FOUR_K_REGEX = Regex("(?i)(?<![a-z0-9])4k(?![a-z0-9])")

        /**
         * Returns sort rank by stream quality label in the channel title:
         * 0 = HD, 1 = FHD, 2 = HD+, 3 = 4K, 4 = Rest (incl. HEVC/SD/unlabelled).
         */
        fun streamQualityRank(channelName: String): Int = when {
            HD_PLUS_REGEX.containsMatchIn(channelName) -> 2
            FHD_REGEX.containsMatchIn(channelName) -> 1
            HD_REGEX.containsMatchIn(channelName) -> 0
            FOUR_K_REGEX.containsMatchIn(channelName) -> 3
            else -> 4
        }
    }
}

class VerifyInstallationPinUseCase {
    operator fun invoke(pin: String): Boolean {
        val sanitized = pin.trim()
        return sanitized.length <= MAX_PIN_FIELD_LENGTH && sanitized == VALID_INSTALLATION_PIN
    }

    companion object {
        const val MAX_PIN_FIELD_LENGTH = 12
        private const val VALID_INSTALLATION_PIN = "197119711971"
    }
}

class UnlockInstallationPinUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(): Result<Unit> = repository.setInstallationPinUnlocked(true)
}

class FetchLiveChannelsUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        group: String?,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<TvChannel>> = repository.fetchLiveChannels(group, searchQuery, cursor)
}

class FetchMoviesUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<VodMovie>> = repository.fetchMovies(sortOption, genreKey, searchQuery, cursor)
}

class FetchSeriesUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<VodSeries>> = repository.fetchSeries(sortOption, genreKey, searchQuery, cursor)
}

class FetchMovieDetailsUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(movie: VodMovie): Result<VodMovie> = repository.fetchMovieDetails(movie)
}

class FetchSeriesDetailsUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(series: VodSeries): Result<VodSeries> = repository.fetchSeriesDetails(series)
}

class FetchMovieSourcesUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(movie: VodMovie): Result<List<StreamSource>> =
        repository.fetchMovieSources(movie)
}

class FetchEpisodeSourcesUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(series: VodSeries, season: Int, episode: Int): Result<List<StreamSource>> =
        repository.fetchEpisodeSources(series, season, episode)
}

class ResolveLiveChannelStreamUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(channel: TvChannel): Result<PlayableStream> =
        repository.resolveLiveChannelStream(channel)
}

class ResolveMovieStreamUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        movie: VodMovie,
        preferredSourceUrl: String? = null,
        preloadedSources: List<StreamSource>? = null,
        excludedSourceUrls: Set<String> = emptySet()
    ): Result<PlayableStream> =
        repository.resolveMovieStream(movie, preferredSourceUrl, preloadedSources, excludedSourceUrls)
}

class ResolveEpisodeStreamUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        series: VodSeries,
        season: Int,
        episode: Int,
        episodeTitle: String,
        preferredSourceUrl: String? = null,
        preloadedSources: List<StreamSource>? = null,
        excludedSourceUrls: Set<String> = emptySet()
    ): Result<PlayableStream> =
        repository.resolveEpisodeStream(
            series = series,
            season = season,
            episode = episode,
            episodeTitle = episodeTitle,
            preferredSourceUrl = preferredSourceUrl,
            preloadedSources = preloadedSources,
            excludedSourceUrls = excludedSourceUrls
        )
}

class GetVodGenresUseCase(private val repository: TvRepository) {
    suspend fun movies(): List<VodGenreFilter> = repository.getMovieGenres()
    suspend fun series(): List<VodGenreFilter> = repository.getSeriesGenres()
}

class ScanKoolPortalUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(
        liveGroup: String?,
        movieSort: VodSortOption,
        seriesSort: VodSortOption
    ): Result<KoolScanReport> = repository.scanKoolToPortal(liveGroup, movieSort, seriesSort)
}

class ToggleFavoriteChannelUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(channelId: String): Result<Boolean> =
        repository.toggleFavoriteChannel(channelId)
}

class ToggleFavoriteMovieUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(movieId: String): Result<Boolean> =
        repository.toggleFavoriteMovie(movieId)
}

class ToggleFavoriteSeriesUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(seriesId: String): Result<Boolean> =
        repository.toggleFavoriteSeries(seriesId)
}

class SelectActiveChannelUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(channelId: String): Result<Unit> =
        repository.setActiveChannel(channelId)
}

class SetPreferredPlayerEngineUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(engine: PlayerEngine): Result<Unit> =
        repository.setPreferredPlayerEngine(engine)
}

class SetSelectedLiveGroupUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(group: String): Result<Unit> =
        repository.setSelectedLiveGroup(group)
}

class AddCustomLiveGroupUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(group: String): Result<Unit> =
        repository.addCustomLiveGroup(group)
}

class RemoveCustomLiveGroupUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(group: String): Result<Unit> =
        repository.removeCustomLiveGroup(group)
}

class SetBackgroundPlaybackUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(enabled: Boolean): Result<Unit> =
        repository.setBackgroundPlaybackEnabled(enabled)
}

class SetCacheSizeLimitUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(limitMb: Int): Result<Unit> =
        repository.setCacheSizeLimitMb(limitMb)
}

class SetStorageCacheTreeUriUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(uriString: String?): Result<Unit> =
        repository.setStorageCacheTreeUri(uriString)
}

class MarkStoragePermissionPromptSeenUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(seen: Boolean = true): Result<Unit> =
        repository.setStoragePermissionPromptSeen(seen)
}

class SaveLastPlayedLiveChannelUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(channel: TvChannel): Result<Unit> =
        repository.saveLastPlayedLiveChannel(channel)
}

class RecordRecentlyWatchedUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(item: com.example.domain.model.RecentlyWatchedItem): Result<Unit> =
        repository.recordRecentlyWatchedItem(item)
}

class SaveVodWatchProgressUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(progress: com.example.domain.model.VodWatchProgress): Result<Unit> =
        repository.saveVodWatchProgress(progress)
}

class RemoveVodWatchProgressUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(progressKey: String): Result<Unit> =
        repository.removeVodWatchProgress(progressKey)
}

class SetLiveTvBaseUrlUseCase(private val repository: TvRepository) {
    suspend operator fun invoke(url: String?): Result<String> =
        repository.setLiveTvBaseUrl(url)
}


