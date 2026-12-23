package com.example.domain.repository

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface TvRepository {
    val favoriteChannelIds: Flow<Set<String>>
    val favoriteMovieIds: Flow<Set<String>>
    val favoriteSeriesIds: Flow<Set<String>>
    val activeChannelId: Flow<String>
    val preferredPlayerEngine: Flow<PlayerEngine>
    val selectedLiveGroup: Flow<String>
    val customLiveGroups: Flow<Set<String>>
    val backgroundPlaybackEnabled: Flow<Boolean>
    val installationPinUnlocked: Flow<Boolean>
    val cacheSizeLimitMb: Flow<Int>
    val storageCacheTreeUri: Flow<String?>
    val storagePermissionPromptSeen: Flow<Boolean>
    val lastPlayedLiveChannel: Flow<TvChannel?>
    val recentlyWatchedItems: Flow<List<RecentlyWatchedItem>>
    val vodWatchProgress: Flow<List<VodWatchProgress>>
        get() = flowOf(emptyList())
    val liveTvBaseUrl: Flow<String>
        get() = flowOf("https://www.kool.to")

    suspend fun getMovieGenres(): List<VodGenreFilter>
    suspend fun getSeriesGenres(): List<VodGenreFilter>

    suspend fun fetchLiveChannels(
        group: String?,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<TvChannel>>

    suspend fun fetchMovies(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<VodMovie>>

    suspend fun fetchSeries(
        sortOption: VodSortOption,
        genreKey: String? = null,
        searchQuery: String = "",
        cursor: String? = null
    ): Result<KoolPagedResult<VodSeries>>

    suspend fun fetchMovieDetails(movie: VodMovie): Result<VodMovie>
    suspend fun fetchSeriesDetails(series: VodSeries): Result<VodSeries>

    suspend fun fetchMovieSources(movie: VodMovie): Result<List<StreamSource>>
    suspend fun fetchEpisodeSources(series: VodSeries, season: Int, episode: Int): Result<List<StreamSource>>

    suspend fun resolveLiveChannelStream(channel: TvChannel): Result<PlayableStream>
    suspend fun resolveMovieStream(
        movie: VodMovie,
        preferredSourceUrl: String? = null,
        preloadedSources: List<StreamSource>? = null,
        excludedSourceUrls: Set<String> = emptySet()
    ): Result<PlayableStream>
    suspend fun resolveEpisodeStream(
        series: VodSeries,
        season: Int,
        episode: Int,
        episodeTitle: String,
        preferredSourceUrl: String? = null,
        preloadedSources: List<StreamSource>? = null,
        excludedSourceUrls: Set<String> = emptySet()
    ): Result<PlayableStream>

    suspend fun scanKoolToPortal(
        liveGroup: String?,
        movieSort: VodSortOption,
        seriesSort: VodSortOption
    ): Result<KoolScanReport>

    suspend fun clearVodCatalogCache() {}

    suspend fun toggleFavoriteChannel(channelId: String): Result<Boolean>
    suspend fun toggleFavoriteMovie(movieId: String): Result<Boolean>
    suspend fun toggleFavoriteSeries(seriesId: String): Result<Boolean>
    suspend fun setActiveChannel(channelId: String): Result<Unit>
    suspend fun setPreferredPlayerEngine(engine: PlayerEngine): Result<Unit>
    suspend fun setSelectedLiveGroup(group: String): Result<Unit>
    suspend fun addCustomLiveGroup(group: String): Result<Unit>
    suspend fun removeCustomLiveGroup(group: String): Result<Unit>
    suspend fun setBackgroundPlaybackEnabled(enabled: Boolean): Result<Unit>
    suspend fun setInstallationPinUnlocked(unlocked: Boolean): Result<Unit>
    suspend fun setCacheSizeLimitMb(limitMb: Int): Result<Unit>
    suspend fun setStorageCacheTreeUri(uriString: String?): Result<Unit>
    suspend fun setStoragePermissionPromptSeen(seen: Boolean): Result<Unit>
    suspend fun saveLastPlayedLiveChannel(channel: TvChannel): Result<Unit>
    suspend fun recordRecentlyWatchedItem(item: RecentlyWatchedItem): Result<Unit>
    suspend fun saveVodWatchProgress(progress: VodWatchProgress): Result<Unit> = Result.success(Unit)
    suspend fun removeVodWatchProgress(progressKey: String): Result<Unit> = Result.success(Unit)
    suspend fun setLiveTvBaseUrl(url: String?): Result<String> =
        Result.success(url?.trim()?.takeIf { it.isNotEmpty() } ?: "https://www.kool.to")
}
