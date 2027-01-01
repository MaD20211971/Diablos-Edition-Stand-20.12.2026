package com.example.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.radio.RadioBrowserRepository
import com.example.data.radio.RadioStationEntity
import com.example.data.radio.RadioSyncState
import com.example.data.remote.KoolToApiClient
import com.example.data.remote.MhubBrowserChallengeCoordinator
import com.example.data.remote.VodHosterDiagnostics
import com.example.domain.model.BrowserChallengeRequest
import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadMediaType
import com.example.domain.model.KoolPagedResult
import com.example.domain.model.KoolScanReport
import com.example.domain.model.NavigationTab
import com.example.domain.model.PlayableStream
import com.example.domain.model.PlayerEngine
import com.example.domain.model.RecentlyWatchedItem
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.TvProgram
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.model.VodWatchProgress
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.domain.network.NetworkReachabilityMonitor
import com.example.domain.network.NetworkReachabilityState
import com.example.domain.network.NetworkUiState
import com.example.domain.network.isLocalOfflineMedia
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.TvRepository
import com.example.domain.usecase.AddCustomLiveGroupUseCase
import com.example.domain.usecase.BuildProgramGuideUseCase
import com.example.domain.usecase.CancelOrRemoveDownloadUseCase
import com.example.domain.usecase.ClearCompletedDownloadsUseCase
import com.example.domain.usecase.EnqueueEpisodeDownloadUseCase
import com.example.domain.usecase.EnqueueMovieDownloadUseCase
import com.example.domain.usecase.EnqueueSeasonDownloadsUseCase
import com.example.domain.usecase.FetchEpisodeSourcesUseCase
import com.example.domain.usecase.FetchLiveChannelsUseCase
import com.example.domain.usecase.FetchMovieDetailsUseCase
import com.example.domain.usecase.FetchMovieSourcesUseCase
import com.example.domain.usecase.FetchMoviesUseCase
import com.example.domain.usecase.FetchSeriesDetailsUseCase
import com.example.domain.usecase.FetchSeriesUseCase
import com.example.domain.usecase.GetVodGenresUseCase
import com.example.domain.usecase.MarkStoragePermissionPromptSeenUseCase
import com.example.domain.usecase.RecordRecentlyWatchedUseCase
import com.example.domain.usecase.RemoveCustomLiveGroupUseCase
import com.example.domain.usecase.RemoveVodWatchProgressUseCase
import com.example.domain.usecase.ResolveEpisodeStreamUseCase
import com.example.domain.usecase.ResolveLiveChannelStreamUseCase
import com.example.domain.usecase.ResolveMovieStreamUseCase
import com.example.domain.usecase.RetryDownloadUseCase
import com.example.domain.usecase.SaveLastPlayedLiveChannelUseCase
import com.example.domain.usecase.SaveVodWatchProgressUseCase
import com.example.domain.usecase.SelectActiveChannelUseCase
import com.example.domain.usecase.SetBackgroundPlaybackUseCase
import com.example.domain.usecase.SetCacheSizeLimitUseCase
import com.example.domain.usecase.SetLiveTvBaseUrlUseCase
import com.example.domain.usecase.SetPreferredPlayerEngineUseCase
import com.example.domain.usecase.SetSelectedLiveGroupUseCase
import com.example.domain.usecase.SetStorageCacheTreeUriUseCase
import com.example.domain.usecase.StopLiveRecordingUseCase
import com.example.domain.usecase.ToggleFavoriteChannelUseCase
import com.example.domain.usecase.ToggleFavoriteMovieUseCase
import com.example.domain.usecase.ToggleFavoriteSeriesUseCase
import com.example.domain.usecase.ToggleLiveRecordingUseCase
import com.example.domain.usecase.UnlockInstallationPinUseCase
import com.example.domain.usecase.VerifyInstallationPinUseCase
import com.example.player.KoolTvPlaybackEngine
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface KoolTvEffect {
    data class LaunchVlcPlayer(val stream: PlayableStream) : KoolTvEffect
    data object PausePlaybackForNetworkLoss : KoolTvEffect
}

@Immutable
private data class CatalogState(
    val liveChannels: List<TvChannel> = emptyList(),
    val liveNextCursor: String? = null,
    val availableLiveGroups: List<String> = emptyList(),
    val movies: List<VodMovie> = emptyList(),
    val moviesNextCursor: String? = null,
    val series: List<VodSeries> = emptyList(),
    val seriesNextCursor: String? = null,
    val movieGenres: List<VodGenreFilter> = emptyList(),
    val seriesGenres: List<VodGenreFilter> = emptyList(),
    val scanReport: KoolScanReport = KoolScanReport()
)

@Immutable
private data class InteractionState(
    val selectedTab: NavigationTab = NavigationTab.LIVE_TV,
    val liveSearchQuery: String = "",
    val moviesSearchQuery: String = "",
    val seriesSearchQuery: String = "",
    val movieSortOption: VodSortOption = VodSortOption.TRENDING_DAY,
    val seriesSortOption: VodSortOption = VodSortOption.TRENDING_DAY,
    val selectedMovieGenreKey: String? = null,
    val selectedSeriesGenreKey: String? = null,
    val isLoadingLive: Boolean = true,
    val isLoadingMovies: Boolean = true,
    val isLoadingSeries: Boolean = true,
    val isLoadingMoreLive: Boolean = false,
    val isLoadingMoreMovies: Boolean = false,
    val isLoadingMoreSeries: Boolean = false,
    val isResolvingStream: Boolean = false,
    val resolvingStreamLabel: String? = null,
    val liveError: String? = null,
    val moviesError: String? = null,
    val seriesError: String? = null,
    val activeStream: PlayableStream? = null,
    val activeVodPlaybackContext: ActiveVodPlaybackContext? = null,
    val isPlayerFullscreen: Boolean = false,
    val browseOverlayTab: NavigationTab? = null,
    val playerStatusBanner: String? = null,
    val inspectedChannelId: String? = null,
    val inspectedProgramId: String? = null,
    val inspectedMovie: VodMovie? = null,
    val inspectedMovieSources: List<StreamSource> = emptyList(),
    val isLoadingMovieDetails: Boolean = false,
    val inspectedSeries: VodSeries? = null,
    val inspectedEpisodeSources: Map<String, List<StreamSource>> = emptyMap(),
    val isLoadingSeriesDetails: Boolean = false,
    val loadingEpisodeSourcesId: String? = null,
    val currentLiveChannel: TvChannel? = null,
    val previousLiveChannel: TvChannel? = null,
    val pinErrorMessage: String? = null,
    val isDownloadManagerOpen: Boolean = false,
    val failedVodSourceUrls: Set<String> = emptySet(),
    val vodAutoFallbackCount: Int = 0,
    val blockedPlaybackTitle: String? = null,
    val liveRadioSongTitle: String? = null,
    val liveTvUrlStatusMessage: String? = null,
    val liveTvUrlIsError: Boolean = false
)

private sealed interface ActiveVodPlaybackContext {
    data class MovieContext(val movie: VodMovie) : ActiveVodPlaybackContext
    data class EpisodeContext(
        val series: VodSeries,
        val season: Int,
        val episode: Int,
        val episodeTitle: String
    ) : ActiveVodPlaybackContext
}

@Immutable
data class KoolTvUiState(
    val selectedTab: NavigationTab = NavigationTab.LIVE_TV,
    val selectedLiveGroup: String = "Germany",
    val availableLiveGroups: List<String> = emptyList(),
    val customLiveGroups: Set<String> = emptySet(),
    val liveSearchQuery: String = "",
    val moviesSearchQuery: String = "",
    val seriesSearchQuery: String = "",
    val movieSortOption: VodSortOption = VodSortOption.TRENDING_DAY,
    val seriesSortOption: VodSortOption = VodSortOption.TRENDING_DAY,
    val movieGenres: List<VodGenreFilter> = emptyList(),
    val seriesGenres: List<VodGenreFilter> = emptyList(),
    val selectedMovieGenreKey: String? = null,
    val selectedSeriesGenreKey: String? = null,
    val isLoadingLive: Boolean = true,
    val isLoadingMovies: Boolean = true,
    val isLoadingSeries: Boolean = true,
    val isLoadingMoreLive: Boolean = false,
    val isLoadingMoreMovies: Boolean = false,
    val isLoadingMoreSeries: Boolean = false,
    val canLoadMoreLive: Boolean = false,
    val canLoadMoreMovies: Boolean = false,
    val canLoadMoreSeries: Boolean = false,
    val isResolvingStream: Boolean = false,
    val resolvingStreamLabel: String? = null,
    val liveError: String? = null,
    val moviesError: String? = null,
    val seriesError: String? = null,
    val currentEpochSec: Long = System.currentTimeMillis() / 1000L,
    val allChannels: List<TvChannel> = emptyList(),
    val guideItems: List<ChannelWithSchedule> = emptyList(),
    val movies: List<VodMovie> = emptyList(),
    val series: List<VodSeries> = emptyList(),
    val favoriteChannels: List<ChannelWithSchedule> = emptyList(),
    val favoriteMovies: List<VodMovie> = emptyList(),
    val favoriteSeries: List<VodSeries> = emptyList(),
    val activeChannelSchedule: ChannelWithSchedule? = null,
    val inspectedChannel: TvChannel? = null,
    val inspectedProgram: TvProgram? = null,
    val inspectedMovie: VodMovie? = null,
    val inspectedMovieSources: List<StreamSource> = emptyList(),
    val isLoadingMovieDetails: Boolean = false,
    val inspectedSeries: VodSeries? = null,
    val inspectedEpisodeSources: Map<String, List<StreamSource>> = emptyMap(),
    val isLoadingSeriesDetails: Boolean = false,
    val loadingEpisodeSourcesId: String? = null,
    val scanReport: KoolScanReport = KoolScanReport(),
    val activeStream: PlayableStream? = null,
    val isPlayerFullscreen: Boolean = false,
    val browseOverlayTab: NavigationTab? = null,
    val preferredPlayerEngine: PlayerEngine = PlayerEngine.NEXUS_PLAYER,
    val backgroundPlaybackEnabled: Boolean = true,
    val isInstallationPinUnlocked: Boolean? = null,
    val cacheSizeLimitMb: Int = com.example.player.LiveBufferProfile.DEFAULT_CACHE_LIMIT_MB,
    val storageCacheTreeUri: String? = null,
    val storagePermissionPromptSeen: Boolean = false,
    val lastPlayedLiveChannel: TvChannel? = null,
    val previousLiveChannel: TvChannel? = null,
    val pinErrorMessage: String? = null,
    val playerStatusBanner: String? = null,
    val downloadItems: List<DownloadItem> = emptyList(),
    val isRecordingLive: Boolean = false,
    val recordingElapsedSeconds: Long = 0L,
    val isDownloadManagerOpen: Boolean = false,
    val networkUiState: NetworkUiState = NetworkUiState.Available,
    val recentlyWatchedItems: List<RecentlyWatchedItem> = emptyList(),
    val vodWatchProgress: List<VodWatchProgress> = emptyList(),
    val activeBrowserChallenge: BrowserChallengeRequest? = null,
    val localRadioStations: List<RadioStationEntity> = emptyList(),
    val radioSyncState: RadioSyncState = RadioSyncState(),
    val radioOnlineResults: List<RadioStationEntity> = emptyList(),
    val isSearchingRadioOnline: Boolean = false,
    val radioOnlineError: String? = null,
    val activeRadioRecordingInfo: String? = null,
    val activeRadioSongTitle: String? = null,
    val radioAutostartEnabled: Boolean = true,
    val liveTvBaseUrl: String = KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL,
    val liveTvUrlStatusMessage: String? = null,
    val liveTvUrlIsError: Boolean = false
) {
    val isNetworkError: Boolean
        get() = networkUiState is NetworkUiState.NetworkError
    val formattedClock: String
        get() = TvProgram.formatEpochTime(currentEpochSec)

    val unfinishedMovieProgress: List<VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        vodWatchProgress
            .filter { !it.isSeries && it.isUnfinished && it.movie != null }
            .sortedByDescending { it.updatedAtEpochMs }
    }

    val unfinishedSeriesProgress: List<VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        vodWatchProgress
            .filter { it.isSeries && it.isUnfinished && it.series != null }
            .sortedByDescending { it.updatedAtEpochMs }
            .distinctBy { it.series?.id ?: it.progressKey }
    }

    val allUnfinishedVodProgress: List<VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        (unfinishedMovieProgress + unfinishedSeriesProgress)
            .sortedByDescending { it.updatedAtEpochMs }
    }

    val movieProgressById: Map<String, VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        unfinishedMovieProgress
            .mapNotNull { entry -> entry.movie?.id?.let { it to entry } }
            .toMap()
    }

    val latestSeriesProgressBySeriesId: Map<String, VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        unfinishedSeriesProgress
            .mapNotNull { entry -> entry.series?.id?.let { it to entry } }
            .toMap()
    }

    val episodeProgressByKey: Map<String, VodWatchProgress> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        vodWatchProgress
            .filter { it.isSeries && it.isUnfinished }
            .associateBy { it.progressKey }
    }

    val favoriteRadioStations: List<RadioStationEntity> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        localRadioStations.filter { it.isFavorite }
    }

    val totalFavoritesCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        favoriteChannels.size + favoriteMovies.size + favoriteSeries.size + favoriteRadioStations.size
    }

    val queuedDownloadCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        downloadItems.count { it.isPendingOrActive }
    }

    val downloadBadgeCount: Int
        get() = queuedDownloadCount + if (isRecordingLive) 1 else 0

    val currentSearchQuery: String
        get() = when (selectedTab) {
            NavigationTab.MOVIES -> moviesSearchQuery
            NavigationTab.SERIES -> seriesSearchQuery
            else -> liveSearchQuery
        }
}

sealed interface KoolTvIntent {
    data class SelectTab(val tab: NavigationTab) : KoolTvIntent
    data object DismissBrowseOverlay : KoolTvIntent
    data class SelectLiveGroup(val group: String) : KoolTvIntent
    data class AddCustomLiveGroup(val group: String) : KoolTvIntent
    data class RemoveCustomLiveGroup(val group: String) : KoolTvIntent
    data class SetLiveTvBaseUrl(val url: String) : KoolTvIntent
    data object ResetLiveTvBaseUrl : KoolTvIntent
    data class UpdateSearchQuery(val query: String) : KoolTvIntent
    data class SelectMovieSort(val sortOption: VodSortOption) : KoolTvIntent
    data class SelectSeriesSort(val sortOption: VodSortOption) : KoolTvIntent
    data class SelectMovieGenre(val genreKey: String?) : KoolTvIntent
    data class SelectSeriesGenre(val genreKey: String?) : KoolTvIntent
    data object LoadMoreLive : KoolTvIntent
    data object LoadMoreMovies : KoolTvIntent
    data object LoadMoreSeries : KoolTvIntent
    data object RetryActiveTab : KoolTvIntent
    data object RetryNetworkCheck : KoolTvIntent
    data object TriggerKoolPortalScan : KoolTvIntent

    data class PlayChannel(val channel: TvChannel, val targetEngine: PlayerEngine? = null) : KoolTvIntent
    data class PlayLastTvChannel(val targetEngine: PlayerEngine? = null) : KoolTvIntent
    data class PlayRecentlyWatched(
        val item: RecentlyWatchedItem,
        val targetEngine: PlayerEngine? = null
    ) : KoolTvIntent
    data class PlayMovie(
        val movie: VodMovie,
        val preferredSourceUrl: String? = null,
        val targetEngine: PlayerEngine? = null,
        val startFromBeginning: Boolean = false
    ) : KoolTvIntent
    data class PlayEpisode(
        val series: VodSeries,
        val episode: SeriesEpisode,
        val preferredSourceUrl: String? = null,
        val targetEngine: PlayerEngine? = null,
        val startFromBeginning: Boolean = false
    ) : KoolTvIntent
    data class ResumeVodProgress(
        val progress: VodWatchProgress,
        val targetEngine: PlayerEngine? = null
    ) : KoolTvIntent
    data class ReportVodProgress(
        val stream: PlayableStream,
        val positionMs: Long,
        val durationMs: Long,
        val isEnded: Boolean = false
    ) : KoolTvIntent
    data class RemoveVodProgress(val progressKey: String) : KoolTvIntent
    data object RestartActiveVodFromBeginning : KoolTvIntent
    data class SwitchStreamMirror(val source: StreamSource) : KoolTvIntent
    data class HandleVodPlaybackFailure(val stream: PlayableStream) : KoolTvIntent

    data object ZapNextChannel : KoolTvIntent
    data object ZapPreviousChannel : KoolTvIntent
    data object CloseNexusPlayer : KoolTvIntent
    data object ReloadActiveStream : KoolTvIntent
    data class HandoverActiveStreamToVlc(val stream: PlayableStream) : KoolTvIntent
    data object TogglePlayerFullscreen : KoolTvIntent
    data class SetPlayerFullscreen(val fullscreen: Boolean) : KoolTvIntent
    data class SetPlayerStatusMessage(val message: String?) : KoolTvIntent
    data object TogglePreferredPlayerEngine : KoolTvIntent
    data class SelectPlayerEngine(val engine: PlayerEngine) : KoolTvIntent
    data class SetBackgroundPlayback(val enabled: Boolean) : KoolTvIntent
    data class SetCacheSizeLimit(val limitMb: Int) : KoolTvIntent
    data class SetStorageCacheTreeUri(val uriString: String?) : KoolTvIntent
    data object DismissStoragePermissionPrompt : KoolTvIntent
    data class SubmitInstallationPin(val pin: String) : KoolTvIntent
    data object ClearPinError : KoolTvIntent

    data class ToggleFavoriteChannel(val channelId: String) : KoolTvIntent
    data class ToggleFavoriteMovie(val movieId: String) : KoolTvIntent
    data class ToggleFavoriteSeries(val seriesId: String) : KoolTvIntent

    data class OpenChannelProgramSheet(val channelId: String, val programId: String? = null) : KoolTvIntent
    data class OpenMovieDetailSheet(val movie: VodMovie) : KoolTvIntent
    data class RetryMovieSources(val movie: VodMovie) : KoolTvIntent
    data class OpenSeriesDetailSheet(val series: VodSeries) : KoolTvIntent
    data class LoadEpisodeSources(val series: VodSeries, val episode: SeriesEpisode) : KoolTvIntent
    data object DismissSheet : KoolTvIntent

    data object ToggleLiveRecording : KoolTvIntent
    data object StopLiveRecording : KoolTvIntent
    data class EnqueueMovieDownload(
        val movie: VodMovie,
        val preferredSourceUrl: String? = null
    ) : KoolTvIntent
    data class EnqueueEpisodeDownload(
        val series: VodSeries,
        val episode: SeriesEpisode,
        val preferredSourceUrl: String? = null
    ) : KoolTvIntent
    data class EnqueueSeasonDownloads(
        val series: VodSeries,
        val episodes: List<SeriesEpisode>
    ) : KoolTvIntent
    data class CancelOrRemoveDownload(val id: String) : KoolTvIntent
    data class RetryDownload(val id: String) : KoolTvIntent
    data object ClearCompletedDownloads : KoolTvIntent
    data class PlayDownloadedMedia(val item: DownloadItem) : KoolTvIntent
    data class SetDownloadManagerOpen(val open: Boolean) : KoolTvIntent

    data class CompleteBrowserChallenge(
        val challengeId: String,
        val capturedMediaUrl: String? = null,
        val headers: Map<String, String> = emptyMap(),
        val finalPageUrl: String? = null,
        val cookies: String? = null
    ) : KoolTvIntent
    data class CancelBrowserChallenge(val challengeId: String) : KoolTvIntent

    data object SyncRadioBrowserStations : KoolTvIntent
    data class SetRadioAutostartEnabled(val enabled: Boolean) : KoolTvIntent
    data class SearchRadioBrowserOnline(val query: String, val onlyMp3: Boolean = false) : KoolTvIntent
    data object ClearRadioOnlineSearch : KoolTvIntent
    data class SaveRadioStationLocally(val station: RadioStationEntity) : KoolTvIntent
    data class ToggleFavoriteRadioStation(val station: RadioStationEntity) : KoolTvIntent
    data class PlayRadioStation(
        val station: RadioStationEntity,
        val targetEngine: PlayerEngine? = null
    ) : KoolTvIntent
    data class UpdateActiveRadioSongTitle(val songTitle: String?) : KoolTvIntent
}

class KoolTvViewModel(
    private val repository: TvRepository,
    private val downloadRepository: DownloadRepository? = null,
    private val radioRepository: RadioBrowserRepository? = null,
    private val networkReachabilityMonitor: NetworkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor,
    private val challengeCoordinator: MhubBrowserChallengeCoordinator = MhubBrowserChallengeCoordinator.sharedInstance,
    private val isTvDevice: Boolean = false,
    private val buildProgramGuideUseCase: BuildProgramGuideUseCase = BuildProgramGuideUseCase(),
    private val fetchLiveChannelsUseCase: FetchLiveChannelsUseCase = FetchLiveChannelsUseCase(repository),
    private val fetchMoviesUseCase: FetchMoviesUseCase = FetchMoviesUseCase(repository),
    private val fetchSeriesUseCase: FetchSeriesUseCase = FetchSeriesUseCase(repository),
    private val fetchMovieDetailsUseCase: FetchMovieDetailsUseCase = FetchMovieDetailsUseCase(repository),
    private val fetchSeriesDetailsUseCase: FetchSeriesDetailsUseCase = FetchSeriesDetailsUseCase(repository),
    private val fetchMovieSourcesUseCase: FetchMovieSourcesUseCase = FetchMovieSourcesUseCase(repository),
    private val fetchEpisodeSourcesUseCase: FetchEpisodeSourcesUseCase = FetchEpisodeSourcesUseCase(repository),
    private val resolveLiveChannelStreamUseCase: ResolveLiveChannelStreamUseCase = ResolveLiveChannelStreamUseCase(repository),
    private val resolveMovieStreamUseCase: ResolveMovieStreamUseCase = ResolveMovieStreamUseCase(repository),
    private val resolveEpisodeStreamUseCase: ResolveEpisodeStreamUseCase = ResolveEpisodeStreamUseCase(repository),
    private val getVodGenresUseCase: GetVodGenresUseCase = GetVodGenresUseCase(repository),
    private val toggleFavoriteChannelUseCase: ToggleFavoriteChannelUseCase = ToggleFavoriteChannelUseCase(repository),
    private val toggleFavoriteMovieUseCase: ToggleFavoriteMovieUseCase = ToggleFavoriteMovieUseCase(repository),
    private val toggleFavoriteSeriesUseCase: ToggleFavoriteSeriesUseCase = ToggleFavoriteSeriesUseCase(repository),
    private val selectActiveChannelUseCase: SelectActiveChannelUseCase = SelectActiveChannelUseCase(repository),
    private val saveLastPlayedLiveChannelUseCase: SaveLastPlayedLiveChannelUseCase = SaveLastPlayedLiveChannelUseCase(repository),
    private val recordRecentlyWatchedUseCase: RecordRecentlyWatchedUseCase = RecordRecentlyWatchedUseCase(repository),
    private val saveVodWatchProgressUseCase: SaveVodWatchProgressUseCase = SaveVodWatchProgressUseCase(repository),
    private val removeVodWatchProgressUseCase: RemoveVodWatchProgressUseCase = RemoveVodWatchProgressUseCase(repository),
    private val setPreferredPlayerEngineUseCase: SetPreferredPlayerEngineUseCase = SetPreferredPlayerEngineUseCase(repository),
    private val setSelectedLiveGroupUseCase: SetSelectedLiveGroupUseCase = SetSelectedLiveGroupUseCase(repository),
    private val addCustomLiveGroupUseCase: AddCustomLiveGroupUseCase = AddCustomLiveGroupUseCase(repository),
    private val removeCustomLiveGroupUseCase: RemoveCustomLiveGroupUseCase = RemoveCustomLiveGroupUseCase(repository),
    private val setLiveTvBaseUrlUseCase: SetLiveTvBaseUrlUseCase = SetLiveTvBaseUrlUseCase(repository),
    private val setBackgroundPlaybackUseCase: SetBackgroundPlaybackUseCase = SetBackgroundPlaybackUseCase(repository),
    private val setCacheSizeLimitUseCase: SetCacheSizeLimitUseCase = SetCacheSizeLimitUseCase(repository),
    private val setStorageCacheTreeUriUseCase: SetStorageCacheTreeUriUseCase = SetStorageCacheTreeUriUseCase(repository),
    private val markStoragePermissionPromptSeenUseCase: MarkStoragePermissionPromptSeenUseCase = MarkStoragePermissionPromptSeenUseCase(repository),
    private val verifyInstallationPinUseCase: VerifyInstallationPinUseCase = VerifyInstallationPinUseCase(),
    private val unlockInstallationPinUseCase: UnlockInstallationPinUseCase = UnlockInstallationPinUseCase(repository),
    private val enqueueMovieDownloadUseCase: EnqueueMovieDownloadUseCase? = downloadRepository?.let(::EnqueueMovieDownloadUseCase),
    private val enqueueEpisodeDownloadUseCase: EnqueueEpisodeDownloadUseCase? = downloadRepository?.let(::EnqueueEpisodeDownloadUseCase),
    private val enqueueSeasonDownloadsUseCase: EnqueueSeasonDownloadsUseCase? = downloadRepository?.let(::EnqueueSeasonDownloadsUseCase),
    private val toggleLiveRecordingUseCase: ToggleLiveRecordingUseCase? = downloadRepository?.let(::ToggleLiveRecordingUseCase),
    private val stopLiveRecordingUseCase: StopLiveRecordingUseCase? = downloadRepository?.let(::StopLiveRecordingUseCase),
    private val cancelOrRemoveDownloadUseCase: CancelOrRemoveDownloadUseCase? = downloadRepository?.let(::CancelOrRemoveDownloadUseCase),
    private val retryDownloadUseCase: RetryDownloadUseCase? = downloadRepository?.let(::RetryDownloadUseCase),
    private val clearCompletedDownloadsUseCase: ClearCompletedDownloadsUseCase? = downloadRepository?.let(::ClearCompletedDownloadsUseCase)
) : ViewModel() {

    private val catalogState = MutableStateFlow(CatalogState())
    private val interactionState = MutableStateFlow(InteractionState())
    private val currentEpochState = MutableStateFlow(System.currentTimeMillis() / 1000L)

    private val _effects = MutableSharedFlow<KoolTvEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<KoolTvEffect> = _effects.asSharedFlow()

    // Session registries so favorites stay accessible across filter/country switches
    private val knownChannelsById = ConcurrentHashMap<String, TvChannel>()
    private val knownMoviesById = ConcurrentHashMap<String, VodMovie>()
    private val knownSeriesById = ConcurrentHashMap<String, VodSeries>()

    private var liveSearchJob: Job? = null
    private var moviesSearchJob: Job? = null
    private var seriesSearchJob: Job? = null
    private var liveLoadJob: Job? = null
    private var moviesLoadJob: Job? = null
    private var seriesLoadJob: Job? = null
    private var resolveJob: Job? = null
    private var radioOnlineSearchJob: Job? = null
    private var radioAutostartJob: Job? = null
    private var hasTriggeredInitialSync: Boolean = false
    private var hasAttemptedRadioAutostart: Boolean = false
    private var pendingOfflineRadioAutostart: Boolean = false
    private var userInteractedWithPlayback: Boolean = false
    private var lastSavedProgressKey: String? = null
    private var lastSavedProgressPositionMs: Long = -1L
    private var lastActiveVodPositionMs: Long = 0L

    private data class PrefsSnapshot(
        val favChannels: Set<String>,
        val favMovies: Set<String>,
        val favSeries: Set<String>,
        val activeChannelId: String,
        val preferredEngine: PlayerEngine,
        val selectedLiveGroup: String,
        val customLiveGroups: Set<String>,
        val backgroundPlaybackEnabled: Boolean,
        val isInstallationPinUnlocked: Boolean?,
        val cacheSizeLimitMb: Int,
        val storageCacheTreeUri: String?,
        val storagePermissionPromptSeen: Boolean,
        val lastPlayedLiveChannel: TvChannel?,
        val recentlyWatchedItems: List<RecentlyWatchedItem>,
        val vodWatchProgress: List<VodWatchProgress>,
        val liveTvBaseUrl: String
    )

    private val prefsFlow = combine(
        repository.favoriteChannelIds,
        repository.favoriteMovieIds,
        repository.favoriteSeriesIds,
        repository.activeChannelId,
        repository.preferredPlayerEngine
    ) { favCh, favMov, favSer, activeCh, engine ->
        PrefsTemp(favCh, favMov, favSer, activeCh, engine)
    }.combine(
        combine(
            repository.selectedLiveGroup,
            repository.customLiveGroups,
            repository.backgroundPlaybackEnabled,
            repository.installationPinUnlocked
        ) { group, customGroups, bgPlayback, pinUnlocked ->
            PrefsTail(group, customGroups, bgPlayback, pinUnlocked)
        }
    ) { temp, tail ->
        temp to tail
    }.combine(
        combine(
            repository.cacheSizeLimitMb,
            repository.storageCacheTreeUri,
            repository.storagePermissionPromptSeen,
            repository.lastPlayedLiveChannel,
            repository.recentlyWatchedItems
        ) { cacheLimit, storageUri, promptSeen, lastChannel, recentlyWatched ->
            PrefsCacheTail(cacheLimit, storageUri, promptSeen, lastChannel, recentlyWatched)
        }
    ) { (temp, tail), cacheTail ->
        Triple(temp, tail, cacheTail)
    }.combine(
        combine(
            repository.vodWatchProgress,
            repository.liveTvBaseUrl
        ) { watchProgress, liveTvUrl ->
            watchProgress to liveTvUrl
        }
    ) { (temp, tail, cacheTail), (watchProgress, liveTvUrl) ->
        PrefsSnapshot(
            favChannels = temp.favChannels,
            favMovies = temp.favMovies,
            favSeries = temp.favSeries,
            activeChannelId = temp.activeChannelId,
            preferredEngine = temp.preferredEngine,
            selectedLiveGroup = tail.selectedLiveGroup,
            customLiveGroups = tail.customLiveGroups,
            backgroundPlaybackEnabled = tail.backgroundPlaybackEnabled,
            isInstallationPinUnlocked = tail.isInstallationPinUnlocked,
            cacheSizeLimitMb = cacheTail.cacheSizeLimitMb,
            storageCacheTreeUri = cacheTail.storageCacheTreeUri,
            storagePermissionPromptSeen = cacheTail.storagePermissionPromptSeen,
            lastPlayedLiveChannel = cacheTail.lastPlayedLiveChannel,
            recentlyWatchedItems = cacheTail.recentlyWatchedItems,
            vodWatchProgress = watchProgress,
            liveTvBaseUrl = liveTvUrl
        )
    }

    private data class PrefsCacheTail(
        val cacheSizeLimitMb: Int,
        val storageCacheTreeUri: String?,
        val storagePermissionPromptSeen: Boolean,
        val lastPlayedLiveChannel: TvChannel?,
        val recentlyWatchedItems: List<RecentlyWatchedItem>
    )

    private data class PrefsTail(
        val selectedLiveGroup: String,
        val customLiveGroups: Set<String>,
        val backgroundPlaybackEnabled: Boolean,
        val isInstallationPinUnlocked: Boolean?
    )

    private data class PrefsTemp(
        val favChannels: Set<String>,
        val favMovies: Set<String>,
        val favSeries: Set<String>,
        val activeChannelId: String,
        val preferredEngine: PlayerEngine
    )

    private data class DownloadSnapshot(
        val items: List<DownloadItem> = emptyList(),
        val activeRecordingId: String? = null,
        val elapsedSec: Long = 0L,
        val radioRecordingInfo: String? = null,
        val radioRecordingSongTitle: String? = null
    )

    private data class RadioSnapshot(
        val localStations: List<RadioStationEntity> = emptyList(),
        val syncState: RadioSyncState = RadioSyncState(),
        val onlineResults: List<RadioStationEntity> = emptyList(),
        val isSearchingOnline: Boolean = false,
        val onlineError: String? = null,
        val autostartEnabled: Boolean = true
    )

    private val downloadSnapshotFlow = if (downloadRepository != null) {
        combine(
            downloadRepository.downloadItems,
            downloadRepository.activeLiveRecordingId,
            downloadRepository.recordingElapsedSeconds,
            downloadRepository.activeRadioRecordingInfo,
            downloadRepository.activeRadioSongTitle
        ) { items, recId, elapsed, radioRecInfo, radioSong ->
            DownloadSnapshot(items, recId, elapsed, radioRecInfo, radioSong)
        }
    } else {
        MutableStateFlow(DownloadSnapshot())
    }

    private val radioSnapshotFlow = if (radioRepository != null) {
        val coreRadioFlow = combine(
            radioRepository.localStations,
            radioRepository.syncState,
            radioRepository.onlineSearchResults,
            radioRepository.isSearchingOnline,
            radioRepository.onlineSearchError
        ) { local, sync, online, searching, err ->
            RadioSnapshot(local, sync, online, searching, err)
        }
        combine(
            coreRadioFlow,
            radioRepository.radioAutostartEnabled
        ) { snapshot, autostartEnabled ->
            snapshot.copy(autostartEnabled = autostartEnabled)
        }
    } else {
        MutableStateFlow(RadioSnapshot())
    }

    private val downloadsAndRadioFlow = combine(
        downloadSnapshotFlow,
        radioSnapshotFlow
    ) { downloads, radio ->
        downloads to radio
    }

    private val interactionWithNetworkFlow = combine(
        interactionState,
        networkReachabilityMonitor.reachability,
        challengeCoordinator.activeChallenge
    ) { ui, reachability, challenge ->
        Triple(ui, reachability, challenge)
    }

    val uiState: StateFlow<KoolTvUiState> = combine(
        catalogState,
        prefsFlow,
        interactionWithNetworkFlow,
        currentEpochState,
        downloadsAndRadioFlow
    ) { catalog, prefs, (ui, reachability, challenge), epochSec, (downloads, radio) ->
        val guideItems = buildProgramGuideUseCase(
            channels = catalog.liveChannels,
            favoriteIds = prefs.favChannels,
            searchQuery = ui.liveSearchQuery,
            nowEpochSec = epochSec,
            sortByStreamQuality = true
        )

        val moviesWithFav = catalog.movies.map { movie ->
            movie.copy(isFavorite = prefs.favMovies.contains(movie.id))
        }
        val seriesWithFav = catalog.series.map { ser ->
            ser.copy(isFavorite = prefs.favSeries.contains(ser.id))
        }

        val favChannelList = prefs.favChannels.mapNotNull { id -> knownChannelsById[id] }
        val favoriteScheduleItems = buildProgramGuideUseCase(
            channels = favChannelList,
            favoriteIds = prefs.favChannels,
            searchQuery = "",
            nowEpochSec = epochSec
        )
        val favoriteMovieItems = prefs.favMovies.mapNotNull { id ->
            knownMoviesById[id]?.copy(isFavorite = true)
        }
        val favoriteSeriesItems = prefs.favSeries.mapNotNull { id ->
            knownSeriesById[id]?.copy(isFavorite = true)
        }

        val activeSchedule = guideItems.firstOrNull { it.channel.id == prefs.activeChannelId }
            ?: guideItems.firstOrNull()

        val inspectedChannel = ui.inspectedChannelId?.let { id ->
            knownChannelsById[id] ?: catalog.liveChannels.firstOrNull { it.id == id }
        }
        val inspectedProgram = inspectedChannel?.let { ch ->
            ui.inspectedProgramId?.let { pid -> ch.programs.firstOrNull { it.id == pid } }
                ?: ch.programs.firstOrNull { it.isRunningAt(epochSec) }
                ?: ch.programs.firstOrNull()
        }

        val inspectedMovieUpdated = ui.inspectedMovie?.let { m ->
            m.copy(isFavorite = prefs.favMovies.contains(m.id))
        }
        val inspectedSeriesUpdated = ui.inspectedSeries?.let { s ->
            s.copy(isFavorite = prefs.favSeries.contains(s.id))
        }

        KoolTvUiState(
            selectedTab = ui.selectedTab,
            selectedLiveGroup = prefs.selectedLiveGroup,
            availableLiveGroups = catalog.availableLiveGroups,
            customLiveGroups = prefs.customLiveGroups,
            liveSearchQuery = ui.liveSearchQuery,
            moviesSearchQuery = ui.moviesSearchQuery,
            seriesSearchQuery = ui.seriesSearchQuery,
            movieSortOption = ui.movieSortOption,
            seriesSortOption = ui.seriesSortOption,
            movieGenres = catalog.movieGenres,
            seriesGenres = catalog.seriesGenres,
            selectedMovieGenreKey = ui.selectedMovieGenreKey,
            selectedSeriesGenreKey = ui.selectedSeriesGenreKey,
            isLoadingLive = ui.isLoadingLive,
            isLoadingMovies = ui.isLoadingMovies,
            isLoadingSeries = ui.isLoadingSeries,
            isLoadingMoreLive = ui.isLoadingMoreLive,
            isLoadingMoreMovies = ui.isLoadingMoreMovies,
            isLoadingMoreSeries = ui.isLoadingMoreSeries,
            canLoadMoreLive = !catalog.liveNextCursor.isNullOrBlank(),
            canLoadMoreMovies = !catalog.moviesNextCursor.isNullOrBlank(),
            canLoadMoreSeries = !catalog.seriesNextCursor.isNullOrBlank(),
            isResolvingStream = ui.isResolvingStream,
            resolvingStreamLabel = ui.resolvingStreamLabel,
            liveError = ui.liveError,
            moviesError = ui.moviesError,
            seriesError = ui.seriesError,
            currentEpochSec = epochSec,
            allChannels = catalog.liveChannels,
            guideItems = guideItems,
            movies = moviesWithFav,
            series = seriesWithFav,
            favoriteChannels = favoriteScheduleItems,
            favoriteMovies = favoriteMovieItems,
            favoriteSeries = favoriteSeriesItems,
            activeChannelSchedule = activeSchedule,
            inspectedChannel = inspectedChannel,
            inspectedProgram = inspectedProgram,
            inspectedMovie = inspectedMovieUpdated,
            inspectedMovieSources = ui.inspectedMovieSources,
            isLoadingMovieDetails = ui.isLoadingMovieDetails,
            inspectedSeries = inspectedSeriesUpdated,
            inspectedEpisodeSources = ui.inspectedEpisodeSources,
            isLoadingSeriesDetails = ui.isLoadingSeriesDetails,
            loadingEpisodeSourcesId = ui.loadingEpisodeSourcesId,
            scanReport = catalog.scanReport,
            activeStream = ui.activeStream,
            isPlayerFullscreen = ui.isPlayerFullscreen,
            browseOverlayTab = ui.browseOverlayTab,
            preferredPlayerEngine = prefs.preferredEngine,
            backgroundPlaybackEnabled = prefs.backgroundPlaybackEnabled,
            isInstallationPinUnlocked = prefs.isInstallationPinUnlocked,
            cacheSizeLimitMb = prefs.cacheSizeLimitMb,
            storageCacheTreeUri = prefs.storageCacheTreeUri,
            storagePermissionPromptSeen = prefs.storagePermissionPromptSeen,
            lastPlayedLiveChannel = (prefs.lastPlayedLiveChannel?.let { saved ->
                knownChannelsById[saved.id] ?: saved
            } ?: catalog.liveChannels.firstOrNull { it.id == prefs.activeChannelId }),
            previousLiveChannel = ui.previousLiveChannel?.let { prev ->
                knownChannelsById[prev.id] ?: prev
            },
            pinErrorMessage = ui.pinErrorMessage,
            playerStatusBanner = ui.playerStatusBanner,
            downloadItems = downloads.items,
            isRecordingLive = downloads.activeRecordingId != null,
            recordingElapsedSeconds = downloads.elapsedSec,
            isDownloadManagerOpen = ui.isDownloadManagerOpen,
            networkUiState = when (reachability) {
                is NetworkReachabilityState.Connected -> NetworkUiState.Available
                is NetworkReachabilityState.Disconnected -> NetworkUiState.NetworkError(
                    title = "Netzwerkfehler",
                    message = reachability.reason,
                    blockedAttemptLabel = ui.blockedPlaybackTitle
                )
            },
            recentlyWatchedItems = prefs.recentlyWatchedItems.take(RecentlyWatchedItem.MAX_HISTORY_ITEMS).map { entry ->
                when (entry) {
                    is RecentlyWatchedItem.LiveChannelEntry -> {
                        val freshChannel = knownChannelsById[entry.channel.id] ?: entry.channel
                        entry.copy(channel = freshChannel)
                    }
                    is RecentlyWatchedItem.MovieEntry -> {
                        val freshMovie = knownMoviesById[entry.movie.id]
                            ?.copy(isFavorite = prefs.favMovies.contains(entry.movie.id))
                            ?: entry.movie.copy(isFavorite = prefs.favMovies.contains(entry.movie.id))
                        entry.copy(movie = freshMovie)
                    }
                }
            },
            vodWatchProgress = prefs.vodWatchProgress.map { entry ->
                if (!entry.isSeries && entry.movie != null) {
                    val freshMovie = knownMoviesById[entry.movie.id]
                        ?.copy(isFavorite = prefs.favMovies.contains(entry.movie.id))
                        ?: entry.movie.copy(isFavorite = prefs.favMovies.contains(entry.movie.id))
                    entry.copy(movie = freshMovie)
                } else if (entry.isSeries && entry.series != null) {
                    val freshSeries = knownSeriesById[entry.series.id]
                        ?.copy(isFavorite = prefs.favSeries.contains(entry.series.id))
                        ?: entry.series.copy(isFavorite = prefs.favSeries.contains(entry.series.id))
                    entry.copy(series = freshSeries)
                } else {
                    entry
                }
            },
            activeBrowserChallenge = challenge,
            localRadioStations = radio.localStations,
            radioSyncState = radio.syncState,
            radioOnlineResults = radio.onlineResults,
            isSearchingRadioOnline = radio.isSearchingOnline,
            radioOnlineError = radio.onlineError,
            activeRadioRecordingInfo = downloads.radioRecordingInfo,
            activeRadioSongTitle = ui.liveRadioSongTitle?.takeIf { it.isNotBlank() }
                ?: downloads.radioRecordingSongTitle?.takeIf { it.isNotBlank() },
            radioAutostartEnabled = radio.autostartEnabled,
            liveTvBaseUrl = prefs.liveTvBaseUrl,
            liveTvUrlStatusMessage = ui.liveTvUrlStatusMessage,
            liveTvUrlIsError = ui.liveTvUrlIsError
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = KoolTvUiState()
        )

    init {
        networkReachabilityMonitor.start()
        observeNetworkReachability()
        observePinUnlockAndSync()
        startClockTicker()
    }

    private fun observeNetworkReachability() {
        viewModelScope.launch {
            var wasOnline = networkReachabilityMonitor.reachability.value.isOnline
            networkReachabilityMonitor.reachability.collect { next ->
                if (!next.isOnline && wasOnline) {
                    resolveJob?.cancel()
                    val active = interactionState.value.activeStream
                    val isRemoteActive = active != null && !active.isLocalOfflineMedia()
                    interactionState.update { current ->
                        current.copy(
                            isLoadingLive = false,
                            isLoadingMovies = false,
                            isLoadingSeries = false,
                            isLoadingMoreLive = false,
                            isLoadingMoreMovies = false,
                            isLoadingMoreSeries = false,
                            isLoadingMovieDetails = false,
                            isLoadingSeriesDetails = false,
                            loadingEpisodeSourcesId = null,
                            isResolvingStream = false,
                            resolvingStreamLabel = null,
                            blockedPlaybackTitle = current.blockedPlaybackTitle
                                ?: if (isRemoteActive) active?.title else null
                        )
                    }
                    if (isRemoteActive) {
                        _effects.emit(KoolTvEffect.PausePlaybackForNetworkLoss)
                    }
                } else if (next.isOnline && !wasOnline) {
                    interactionState.update {
                        it.copy(
                            blockedPlaybackTitle = null,
                            liveError = null,
                            moviesError = null,
                            seriesError = null
                        )
                    }
                    val needsSync = hasTriggeredInitialSync && (
                        catalogState.value.liveChannels.isEmpty() ||
                            catalogState.value.movies.isEmpty() ||
                            catalogState.value.series.isEmpty()
                        )
                    if (needsSync) {
                        syncAllCatalogs(liveGroup = uiState.value.selectedLiveGroup)
                    }
                    if (pendingOfflineRadioAutostart &&
                        !userInteractedWithPlayback &&
                        interactionState.value.activeStream == null
                    ) {
                        triggerRadioAutostartIfEnabled()
                    }
                }
                wasOnline = next.isOnline
            }
        }
    }

    private fun observePinUnlockAndSync() {
        viewModelScope.launch {
            repository.installationPinUnlocked.first { it }
            if (!hasTriggeredInitialSync) {
                hasTriggeredInitialSync = true
                initialSync()
            }
            triggerRadioAutostartIfEnabled()
        }
    }

    private fun markUserInteractedWithPlayback() {
        userInteractedWithPlayback = true
        pendingOfflineRadioAutostart = false
        radioAutostartJob?.cancel()
    }

    private fun triggerRadioAutostartIfEnabled() {
        val repo = radioRepository ?: return
        if (hasAttemptedRadioAutostart || userInteractedWithPlayback) return
        if (!repo.radioAutostartEnabled.value) return
        if (interactionState.value.activeStream != null) return
        if (!networkReachabilityMonitor.checkReachabilityNow().isOnline) {
            pendingOfflineRadioAutostart = true
            return
        }
        hasAttemptedRadioAutostart = true
        pendingOfflineRadioAutostart = false
        radioAutostartJob?.cancel()
        radioAutostartJob = viewModelScope.launch {
            // Lokalen Radio-Katalog parallel im Hintergrund auffüllen, falls noch leer
            launch(Dispatchers.IO) {
                runCatching { repo.ensureInitialSyncIfEmpty() }
            }
            val station = runCatching { repo.resolveAutostartDeutschrockStation() }.getOrNull()
                ?: return@launch
            if (userInteractedWithPlayback || interactionState.value.activeStream != null) {
                return@launch
            }
            if (!networkReachabilityMonitor.checkReachabilityNow().isOnline) {
                hasAttemptedRadioAutostart = false
                pendingOfflineRadioAutostart = true
                return@launch
            }
            interactionState.update {
                it.copy(
                    selectedTab = NavigationTab.RADIO,
                    browseOverlayTab = null
                )
            }
            playRadioStation(
                station = station,
                targetEngine = PlayerEngine.NEXUS_PLAYER
            )
        }
    }

    private fun startClockTicker() {
        viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                currentEpochState.value = System.currentTimeMillis() / 1000L
                delay(60_000L)
            }
        }
    }

    private fun initialSync() {
        viewModelScope.launch {
            val movieGenres = getVodGenresUseCase.movies()
            val seriesGenres = getVodGenresUseCase.series()
            catalogState.update {
                it.copy(
                    movieGenres = movieGenres,
                    seriesGenres = seriesGenres
                )
            }
            val initialGroup = repository.selectedLiveGroup.first()
            syncAllCatalogs(liveGroup = initialGroup)
        }
    }

    private fun syncAllCatalogs(
        liveGroup: String,
        clearVodCacheFirst: Boolean = false
    ) {
        if (!ensureOnlineOrTriggerNetworkError()) {
            interactionState.update {
                it.copy(
                    isLoadingLive = false,
                    isLoadingMovies = false,
                    isLoadingSeries = false
                )
            }
            catalogState.update {
                it.copy(
                    scanReport = it.scanReport.copy(
                        isScanning = false,
                        errorMessage = "Netzwerkfehler: Keine Internetverbindung"
                    )
                )
            }
            return
        }
        liveLoadJob?.cancel()
        liveLoadJob = viewModelScope.launch {
            val startNs = System.nanoTime()
            catalogState.update {
                it.copy(
                    scanReport = it.scanReport.copy(
                        isScanning = true,
                        errorMessage = null,
                        statusDetail = "Synchronisiere LiveTV & megakino28.com…"
                    )
                )
            }
            interactionState.update {
                it.copy(
                    isLoadingLive = true,
                    isLoadingMovies = true,
                    isLoadingSeries = true,
                    isLoadingMoreLive = false,
                    liveError = null,
                    moviesError = null,
                    seriesError = null
                )
            }

            if (clearVodCacheFirst) {
                repository.clearVodCatalogCache()
            }

            val uiSnap = interactionState.value
            coroutineScope {
                val liveDeferred = async {
                    scanAllLiveChannelPages(
                        group = liveGroup,
                        searchQuery = uiSnap.liveSearchQuery
                    )
                }
                val movieDeferred = async {
                    fetchMoviesUseCase(
                        sortOption = uiSnap.movieSortOption,
                        genreKey = uiSnap.selectedMovieGenreKey,
                        searchQuery = uiSnap.moviesSearchQuery
                    )
                }
                val seriesDeferred = async {
                    fetchSeriesUseCase(
                        sortOption = uiSnap.seriesSortOption,
                        genreKey = uiSnap.selectedSeriesGenreKey,
                        searchQuery = uiSnap.seriesSearchQuery
                    )
                }

                val movieRes = movieDeferred.await()
                movieRes.onSuccess { page ->
                    val uniqueMovies = page.items.distinctBy { it.id }
                    uniqueMovies.forEach { knownMoviesById[it.id] = it }
                    catalogState.update { prev ->
                        prev.copy(movies = uniqueMovies, moviesNextCursor = page.nextCursor)
                    }
                    interactionState.update { it.copy(isLoadingMovies = false, moviesError = null) }
                }.onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isLoadingMovies = false,
                            moviesError = err.localizedMessage ?: "Filme konnten nicht geladen werden"
                        )
                    }
                }

                val seriesRes = seriesDeferred.await()
                seriesRes.onSuccess { page ->
                    val uniqueSeries = page.items.distinctBy { it.id }
                    uniqueSeries.forEach { knownSeriesById[it.id] = it }
                    catalogState.update { prev ->
                        prev.copy(series = uniqueSeries, seriesNextCursor = page.nextCursor)
                    }
                    interactionState.update { it.copy(isLoadingSeries = false, seriesError = null) }
                }.onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isLoadingSeries = false,
                            seriesError = err.localizedMessage ?: "Serien konnten nicht geladen werden"
                        )
                    }
                }

                val liveRes = liveDeferred.await()
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

                liveRes.onSuccess { page ->
                    catalogState.update { prev ->
                        prev.copy(
                            liveChannels = page.items,
                            liveNextCursor = page.nextCursor,
                            availableLiveGroups = page.availableGroups.ifEmpty { prev.availableLiveGroups }.distinct()
                        )
                    }
                    interactionState.update {
                        it.copy(isLoadingLive = false, isLoadingMoreLive = false, liveError = null)
                    }
                }.onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isLoadingLive = false,
                            isLoadingMoreLive = false,
                            liveError = err.localizedMessage ?: "LiveTV konnte nicht geladen werden"
                        )
                    }
                }

                val firstError = liveRes.exceptionOrNull()?.localizedMessage
                    ?: movieRes.exceptionOrNull()?.localizedMessage
                    ?: seriesRes.exceptionOrNull()?.localizedMessage

                val catSnap = catalogState.value
                catalogState.update {
                    it.copy(
                        scanReport = KoolScanReport(
                            scannedEndpoint = "https://megakino28.com/",
                            httpStatusCode = if (firstError == null) 200 else 503,
                            responseTimeMs = elapsedMs,
                            liveTvDiscovered = catSnap.liveChannels.size,
                            moviesDiscovered = catSnap.movies.size,
                            seriesDiscovered = catSnap.series.size,
                            statusDetail = if (firstError == null) {
                                "LiveTV & megakino28.com aktiv • ${liveGroup.ifBlank { "Alle Länder" }}"
                            } else {
                                "Verbindungsfehler: $firstError"
                            },
                            isScanning = false,
                            errorMessage = firstError
                        )
                    )
                }
            }
        }
    }

    fun onIntent(intent: KoolTvIntent) {
        when (intent) {
            is KoolTvIntent.SelectTab -> {
                val isPlayerRunningInWindow = interactionState.value.activeStream != null &&
                    !interactionState.value.isPlayerFullscreen
                interactionState.update {
                    it.copy(
                        selectedTab = intent.tab,
                        browseOverlayTab = if (isPlayerRunningInWindow) intent.tab else null,
                        inspectedChannelId = null,
                        inspectedProgramId = null,
                        inspectedMovie = null,
                        inspectedMovieSources = emptyList(),
                        isLoadingMovieDetails = false,
                        inspectedSeries = null,
                        inspectedEpisodeSources = emptyMap(),
                        isLoadingSeriesDetails = false,
                        loadingEpisodeSourcesId = null
                    )
                }
                when (intent.tab) {
                    NavigationTab.MOVIES -> {
                        if (catalogState.value.movies.isEmpty() && !interactionState.value.isLoadingMovies &&
                            networkReachabilityMonitor.checkReachabilityNow().isOnline
                        ) {
                            reloadMovies()
                        }
                    }
                    NavigationTab.SERIES -> {
                        if (catalogState.value.series.isEmpty() && !interactionState.value.isLoadingSeries &&
                            networkReachabilityMonitor.checkReachabilityNow().isOnline
                        ) {
                            reloadSeries()
                        }
                    }
                    NavigationTab.RADIO -> {
                        if (networkReachabilityMonitor.checkReachabilityNow().isOnline) {
                            viewModelScope.launch {
                                radioRepository?.ensureInitialSyncIfEmpty()
                            }
                        }
                    }
                    else -> Unit
                }
            }
            KoolTvIntent.DismissBrowseOverlay -> {
                interactionState.update { it.copy(browseOverlayTab = null) }
            }
            is KoolTvIntent.SelectLiveGroup -> {
                viewModelScope.launch {
                    setSelectedLiveGroupUseCase(intent.group)
                    reloadLiveChannels(group = intent.group, searchQuery = interactionState.value.liveSearchQuery)
                }
            }
            is KoolTvIntent.AddCustomLiveGroup -> {
                val cleaned = intent.group.trim()
                if (cleaned.isNotEmpty()) {
                    viewModelScope.launch {
                        addCustomLiveGroupUseCase(cleaned)
                        setSelectedLiveGroupUseCase(cleaned)
                        reloadLiveChannels(group = cleaned, searchQuery = interactionState.value.liveSearchQuery)
                    }
                }
            }
            is KoolTvIntent.RemoveCustomLiveGroup -> {
                viewModelScope.launch {
                    val wasActive = uiState.value.selectedLiveGroup.equals(intent.group, ignoreCase = true)
                    removeCustomLiveGroupUseCase(intent.group)
                    if (wasActive) {
                        reloadLiveChannels(group = "Germany", searchQuery = interactionState.value.liveSearchQuery)
                    }
                }
            }
            is KoolTvIntent.SetLiveTvBaseUrl -> {
                viewModelScope.launch {
                    setLiveTvBaseUrlUseCase(intent.url)
                        .onSuccess { savedUrl ->
                            interactionState.update {
                                it.copy(
                                    liveTvUrlStatusMessage = "Gespeichert ($savedUrl) – LiveTV wird aktualisiert",
                                    liveTvUrlIsError = false
                                )
                            }
                            reloadLiveChannels(
                                group = uiState.value.selectedLiveGroup,
                                searchQuery = interactionState.value.liveSearchQuery
                            )
                        }
                        .onFailure { err ->
                            interactionState.update {
                                it.copy(
                                    liveTvUrlStatusMessage = err.localizedMessage
                                        ?: "Ungültige LiveTV-URL. Bitte gültige http:// oder https:// Adresse eingeben.",
                                    liveTvUrlIsError = true
                                )
                            }
                        }
                }
            }
            KoolTvIntent.ResetLiveTvBaseUrl -> {
                viewModelScope.launch {
                    setLiveTvBaseUrlUseCase(null)
                        .onSuccess { defaultUrl ->
                            interactionState.update {
                                it.copy(
                                    liveTvUrlStatusMessage = "Auf Standard zurückgesetzt ($defaultUrl) – LiveTV wird aktualisiert",
                                    liveTvUrlIsError = false
                                )
                            }
                            reloadLiveChannels(
                                group = uiState.value.selectedLiveGroup,
                                searchQuery = interactionState.value.liveSearchQuery
                            )
                        }
                }
            }
            is KoolTvIntent.UpdateSearchQuery -> handleSearchUpdate(intent.query)
            is KoolTvIntent.SelectMovieSort -> {
                interactionState.update { it.copy(movieSortOption = intent.sortOption) }
                reloadMovies()
            }
            is KoolTvIntent.SelectSeriesSort -> {
                interactionState.update { it.copy(seriesSortOption = intent.sortOption) }
                reloadSeries()
            }
            is KoolTvIntent.SelectMovieGenre -> {
                interactionState.update { it.copy(selectedMovieGenreKey = intent.genreKey) }
                reloadMovies()
            }
            is KoolTvIntent.SelectSeriesGenre -> {
                interactionState.update { it.copy(selectedSeriesGenreKey = intent.genreKey) }
                reloadSeries()
            }
            KoolTvIntent.LoadMoreLive -> loadMoreLiveChannels()
            KoolTvIntent.LoadMoreMovies -> loadMoreMovies()
            KoolTvIntent.LoadMoreSeries -> loadMoreSeries()
            KoolTvIntent.RetryActiveTab -> retryActiveTab()
            KoolTvIntent.RetryNetworkCheck -> handleRetryNetworkCheck()
            KoolTvIntent.TriggerKoolPortalScan -> {
                syncAllCatalogs(
                    liveGroup = uiState.value.selectedLiveGroup,
                    clearVodCacheFirst = true
                )
            }
            is KoolTvIntent.PlayChannel -> {
                markUserInteractedWithPlayback()
                playChannel(intent.channel, intent.targetEngine)
            }
            is KoolTvIntent.PlayLastTvChannel -> {
                markUserInteractedWithPlayback()
                playLastTvChannel(intent.targetEngine)
            }
            is KoolTvIntent.PlayRecentlyWatched -> {
                markUserInteractedWithPlayback()
                playRecentlyWatched(intent.item, intent.targetEngine)
            }
            is KoolTvIntent.PlayMovie -> {
                markUserInteractedWithPlayback()
                playMovie(
                    movie = intent.movie,
                    preferredSourceUrl = intent.preferredSourceUrl,
                    targetEngine = intent.targetEngine,
                    startFromBeginning = intent.startFromBeginning
                )
            }
            is KoolTvIntent.PlayEpisode -> {
                markUserInteractedWithPlayback()
                playEpisode(
                    series = intent.series,
                    episode = intent.episode,
                    preferredSourceUrl = intent.preferredSourceUrl,
                    targetEngine = intent.targetEngine,
                    startFromBeginning = intent.startFromBeginning
                )
            }
            is KoolTvIntent.ResumeVodProgress -> {
                markUserInteractedWithPlayback()
                resumeVodProgress(intent.progress, intent.targetEngine)
            }
            is KoolTvIntent.ReportVodProgress -> {
                reportVodProgress(
                    stream = intent.stream,
                    positionMs = intent.positionMs,
                    durationMs = intent.durationMs,
                    isEnded = intent.isEnded
                )
            }
            is KoolTvIntent.RemoveVodProgress -> {
                removeVodProgress(intent.progressKey)
            }
            KoolTvIntent.RestartActiveVodFromBeginning -> {
                restartActiveVodFromBeginning()
            }
            is KoolTvIntent.SwitchStreamMirror -> switchMirror(intent.source)
            is KoolTvIntent.HandleVodPlaybackFailure -> handleVodPlaybackFailure(intent.stream)
            KoolTvIntent.ZapNextChannel -> zapChannel(1)
            KoolTvIntent.ZapPreviousChannel -> zapChannel(-1)
            KoolTvIntent.CloseNexusPlayer -> {
                markUserInteractedWithPlayback()
                resolveJob?.cancel()
                interactionState.update {
                    it.copy(
                        activeStream = null,
                        activeVodPlaybackContext = null,
                        isPlayerFullscreen = false,
                        browseOverlayTab = null,
                        playerStatusBanner = null,
                        isResolvingStream = false,
                        resolvingStreamLabel = null,
                        failedVodSourceUrls = emptySet(),
                        vodAutoFallbackCount = 0,
                        liveRadioSongTitle = null
                    )
                }
            }
            KoolTvIntent.ReloadActiveStream -> reloadActiveStream()
            is KoolTvIntent.HandoverActiveStreamToVlc -> {
                markUserInteractedWithPlayback()
                resolveJob?.cancel()
                interactionState.update {
                    it.copy(
                        activeStream = null,
                        isPlayerFullscreen = false,
                        browseOverlayTab = null,
                        playerStatusBanner = null,
                        isResolvingStream = false,
                        resolvingStreamLabel = null
                    )
                }
                viewModelScope.launch {
                    _effects.emit(KoolTvEffect.LaunchVlcPlayer(intent.stream))
                }
            }
            KoolTvIntent.TogglePlayerFullscreen -> {
                interactionState.update {
                    val nextFullscreen = !it.isPlayerFullscreen
                    it.copy(
                        isPlayerFullscreen = nextFullscreen,
                        browseOverlayTab = if (nextFullscreen) null else it.browseOverlayTab
                    )
                }
            }
            is KoolTvIntent.SetPlayerFullscreen -> {
                interactionState.update {
                    it.copy(
                        isPlayerFullscreen = intent.fullscreen,
                        browseOverlayTab = if (intent.fullscreen) null else it.browseOverlayTab
                    )
                }
            }
            is KoolTvIntent.SetPlayerStatusMessage -> {
                interactionState.update { it.copy(playerStatusBanner = intent.message) }
            }
            KoolTvIntent.TogglePreferredPlayerEngine -> {
                val next = if (uiState.value.preferredPlayerEngine == PlayerEngine.NEXUS_PLAYER) {
                    PlayerEngine.VLC_PLAYER
                } else {
                    PlayerEngine.NEXUS_PLAYER
                }
                viewModelScope.launch { setPreferredPlayerEngineUseCase(next) }
            }
            is KoolTvIntent.SelectPlayerEngine -> {
                viewModelScope.launch { setPreferredPlayerEngineUseCase(intent.engine) }
            }
            is KoolTvIntent.SetBackgroundPlayback -> {
                viewModelScope.launch { setBackgroundPlaybackUseCase(intent.enabled) }
            }
            is KoolTvIntent.SetCacheSizeLimit -> {
                KoolTvPlaybackEngine.onCacheLimitChanged(intent.limitMb)
                viewModelScope.launch { setCacheSizeLimitUseCase(intent.limitMb) }
            }
            is KoolTvIntent.SetStorageCacheTreeUri -> {
                viewModelScope.launch {
                    setStorageCacheTreeUriUseCase(intent.uriString)
                    markStoragePermissionPromptSeenUseCase(true)
                }
            }
            KoolTvIntent.DismissStoragePermissionPrompt -> {
                viewModelScope.launch { markStoragePermissionPromptSeenUseCase(true) }
            }
            is KoolTvIntent.SubmitInstallationPin -> {
                if (verifyInstallationPinUseCase(intent.pin)) {
                    interactionState.update { it.copy(pinErrorMessage = null) }
                    viewModelScope.launch { unlockInstallationPinUseCase() }
                } else {
                    interactionState.update { it.copy(pinErrorMessage = "Ungültiger PIN.") }
                }
            }
            KoolTvIntent.ClearPinError -> {
                interactionState.update { it.copy(pinErrorMessage = null) }
            }
            is KoolTvIntent.ToggleFavoriteChannel -> {
                viewModelScope.launch { toggleFavoriteChannelUseCase(intent.channelId) }
            }
            is KoolTvIntent.ToggleFavoriteMovie -> {
                viewModelScope.launch { toggleFavoriteMovieUseCase(intent.movieId) }
            }
            is KoolTvIntent.ToggleFavoriteSeries -> {
                viewModelScope.launch { toggleFavoriteSeriesUseCase(intent.seriesId) }
            }
            is KoolTvIntent.OpenChannelProgramSheet -> {
                interactionState.update {
                    it.copy(
                        inspectedChannelId = intent.channelId,
                        inspectedProgramId = intent.programId,
                        inspectedMovie = null,
                        inspectedSeries = null
                    )
                }
            }
            is KoolTvIntent.OpenMovieDetailSheet -> openMovieDetails(intent.movie)
            is KoolTvIntent.RetryMovieSources -> openMovieDetails(intent.movie)
            is KoolTvIntent.OpenSeriesDetailSheet -> openSeriesDetails(intent.series)
            is KoolTvIntent.LoadEpisodeSources -> loadEpisodeSources(intent.series, intent.episode)
            KoolTvIntent.DismissSheet -> {
                interactionState.update {
                    it.copy(
                        inspectedChannelId = null,
                        inspectedProgramId = null,
                        inspectedMovie = null,
                        inspectedMovieSources = emptyList(),
                        isLoadingMovieDetails = false,
                        inspectedSeries = null,
                        inspectedEpisodeSources = emptyMap(),
                        isLoadingSeriesDetails = false,
                        loadingEpisodeSourcesId = null
                    )
                }
            }
            KoolTvIntent.ToggleLiveRecording -> handleToggleLiveRecording()
            KoolTvIntent.StopLiveRecording -> {
                viewModelScope.launch {
                    stopLiveRecordingUseCase?.invoke()
                    interactionState.update {
                        it.copy(playerStatusBanner = "LiveTV-Aufnahme gestoppt und gespeichert")
                    }
                }
            }
            is KoolTvIntent.EnqueueMovieDownload -> handleEnqueueMovie(intent.movie, intent.preferredSourceUrl)
            is KoolTvIntent.EnqueueEpisodeDownload -> handleEnqueueEpisode(
                intent.series,
                intent.episode,
                intent.preferredSourceUrl
            )
            is KoolTvIntent.EnqueueSeasonDownloads -> handleEnqueueSeason(intent.series, intent.episodes)
            is KoolTvIntent.CancelOrRemoveDownload -> {
                viewModelScope.launch { cancelOrRemoveDownloadUseCase?.invoke(intent.id) }
            }
            is KoolTvIntent.RetryDownload -> {
                viewModelScope.launch {
                    retryDownloadUseCase?.invoke(intent.id)?.onFailure { err ->
                        interactionState.update { it.copy(playerStatusBanner = err.localizedMessage) }
                    }
                }
            }
            KoolTvIntent.ClearCompletedDownloads -> {
                viewModelScope.launch { clearCompletedDownloadsUseCase?.invoke() }
            }
            is KoolTvIntent.PlayDownloadedMedia -> {
                markUserInteractedWithPlayback()
                playDownloadedMedia(intent.item)
            }
            is KoolTvIntent.SetDownloadManagerOpen -> {
                interactionState.update { it.copy(isDownloadManagerOpen = intent.open) }
            }
            is KoolTvIntent.CompleteBrowserChallenge -> {
                challengeCoordinator.submitChallengeSuccess(
                    challengeId = intent.challengeId,
                    capturedMediaUrl = intent.capturedMediaUrl,
                    headers = intent.headers,
                    finalPageUrl = intent.finalPageUrl,
                    cookies = intent.cookies
                )
            }
            is KoolTvIntent.CancelBrowserChallenge -> {
                challengeCoordinator.cancelChallenge(intent.challengeId)
            }
            KoolTvIntent.SyncRadioBrowserStations -> syncRadioBrowserStations()
            is KoolTvIntent.SetRadioAutostartEnabled -> {
                radioRepository?.setRadioAutostartEnabled(intent.enabled)
                if (!intent.enabled) {
                    pendingOfflineRadioAutostart = false
                    radioAutostartJob?.cancel()
                }
            }
            is KoolTvIntent.SearchRadioBrowserOnline -> searchRadioBrowserOnline(intent.query, intent.onlyMp3)
            KoolTvIntent.ClearRadioOnlineSearch -> clearRadioOnlineSearch()
            is KoolTvIntent.SaveRadioStationLocally -> saveRadioStationLocally(intent.station)
            is KoolTvIntent.ToggleFavoriteRadioStation -> toggleFavoriteRadioStation(intent.station)
            is KoolTvIntent.PlayRadioStation -> {
                markUserInteractedWithPlayback()
                playRadioStation(intent.station, intent.targetEngine)
            }
            is KoolTvIntent.UpdateActiveRadioSongTitle -> {
                val cleaned = intent.songTitle?.trim()?.takeIf { it.isNotBlank() }
                if (cleaned != interactionState.value.liveRadioSongTitle) {
                    interactionState.update { it.copy(liveRadioSongTitle = cleaned) }
                }
            }
        }
    }

    private fun handleSearchUpdate(query: String) {
        when (interactionState.value.selectedTab) {
            NavigationTab.MOVIES -> {
                interactionState.update { it.copy(moviesSearchQuery = query) }
                moviesSearchJob?.cancel()
                moviesSearchJob = viewModelScope.launch {
                    delay(350L)
                    reloadMovies()
                }
            }
            NavigationTab.SERIES -> {
                interactionState.update { it.copy(seriesSearchQuery = query) }
                seriesSearchJob?.cancel()
                seriesSearchJob = viewModelScope.launch {
                    delay(350L)
                    reloadSeries()
                }
            }
            else -> {
                interactionState.update { it.copy(liveSearchQuery = query) }
                liveSearchJob?.cancel()
                liveSearchJob = viewModelScope.launch {
                    delay(350L)
                    reloadLiveChannels(group = uiState.value.selectedLiveGroup, searchQuery = query)
                }
            }
        }
    }

    private fun reloadLiveChannels(group: String, searchQuery: String) {
        if (!ensureOnlineOrTriggerNetworkError()) {
            interactionState.update { it.copy(isLoadingLive = false, isLoadingMoreLive = false) }
            return
        }
        liveLoadJob?.cancel()
        liveLoadJob = viewModelScope.launch {
            interactionState.update {
                it.copy(isLoadingLive = true, isLoadingMoreLive = false, liveError = null)
            }
            scanAllLiveChannelPages(group = group, searchQuery = searchQuery)
                .onSuccess { page ->
                    catalogState.update { prev ->
                        prev.copy(
                            liveChannels = page.items,
                            liveNextCursor = page.nextCursor,
                            availableLiveGroups = page.availableGroups.ifEmpty { prev.availableLiveGroups }.distinct(),
                            scanReport = prev.scanReport.copy(
                                liveTvDiscovered = page.items.size,
                                statusDetail = "LiveTV • ${group.ifBlank { "Alle Länder" }} (${page.items.size} Sender)",
                                errorMessage = null
                            )
                        )
                    }
                    interactionState.update { it.copy(isLoadingLive = false, isLoadingMoreLive = false) }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isLoadingLive = false,
                            isLoadingMoreLive = false,
                            liveError = err.localizedMessage ?: "LiveTV konnte nicht geladen werden"
                        )
                    }
                }
        }
    }

    private suspend fun scanAllLiveChannelPages(
        group: String,
        searchQuery: String
    ): Result<KoolPagedResult<TvChannel>> {
        val firstRes = fetchLiveChannelsUseCase(group = group, searchQuery = searchQuery, cursor = null)
        val firstPage = firstRes.getOrElse { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            return Result.failure(err)
        }

        val allChannels = ArrayList<TvChannel>(maxOf(firstPage.items.size, 512))
        val seenIds = HashSet<String>(maxOf(firstPage.items.size, 512))
        val discoveredGroups = LinkedHashSet<String>(firstPage.availableGroups)

        for (ch in firstPage.items) {
            if (seenIds.add(ch.id)) {
                val numbered = ch.copy(number = allChannels.size + 1)
                allChannels.add(numbered)
                knownChannelsById[numbered.id] = numbered
            }
        }

        val initialSnapshot = allChannels.toList()
        catalogState.update { prev ->
            prev.copy(
                liveChannels = initialSnapshot,
                liveNextCursor = firstPage.nextCursor,
                availableLiveGroups = discoveredGroups.toList().ifEmpty { prev.availableLiveGroups }.distinct(),
                scanReport = prev.scanReport.copy(liveTvDiscovered = initialSnapshot.size)
            )
        }
        interactionState.update { it.copy(isLoadingLive = false, liveError = null) }

        var nextCursor = firstPage.nextCursor?.takeIf { it.isNotBlank() }
        if (nextCursor == null) {
            return Result.success(
                KoolPagedResult(
                    items = initialSnapshot,
                    nextCursor = null,
                    availableGroups = discoveredGroups.toList()
                )
            )
        }

        val visitedCursors = HashSet<String>()
        var pagesFetched = 1
        var remainingCursor: String? = null
        interactionState.update { it.copy(isLoadingMoreLive = true) }

        try {
            while (nextCursor != null && pagesFetched < MAX_AUTO_LIVE_SCAN_PAGES) {
                val cursorToFetch = nextCursor
                if (!visitedCursors.add(cursorToFetch)) {
                    remainingCursor = null
                    break
                }

                val pageRes = fetchLiveChannelsUseCase(
                    group = group,
                    searchQuery = searchQuery,
                    cursor = cursorToFetch
                )
                val page = pageRes.getOrElse { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    remainingCursor = cursorToFetch
                    break
                }

                discoveredGroups.addAll(page.availableGroups)
                var addedInPage = 0
                for (ch in page.items) {
                    if (seenIds.add(ch.id)) {
                        val numbered = ch.copy(number = allChannels.size + 1)
                        allChannels.add(numbered)
                        knownChannelsById[numbered.id] = numbered
                        addedInPage++
                    }
                }
                pagesFetched++

                if (addedInPage == 0) {
                    remainingCursor = null
                    break
                }

                nextCursor = page.nextCursor?.takeIf { it.isNotBlank() }
                if (pagesFetched % 3 == 0 || nextCursor == null) {
                    val snapshot = allChannels.toList()
                    catalogState.update { prev ->
                        prev.copy(
                            liveChannels = snapshot,
                            liveNextCursor = nextCursor,
                            availableLiveGroups = discoveredGroups.toList().ifEmpty { prev.availableLiveGroups }.distinct(),
                            scanReport = prev.scanReport.copy(liveTvDiscovered = snapshot.size)
                        )
                    }
                }
            }
        } finally {
            interactionState.update { it.copy(isLoadingMoreLive = false) }
        }

        return Result.success(
            KoolPagedResult(
                items = allChannels.toList(),
                nextCursor = remainingCursor,
                availableGroups = discoveredGroups.toList()
            )
        )
    }

    private fun reloadMovies() {
        if (!ensureOnlineOrTriggerNetworkError()) {
            interactionState.update { it.copy(isLoadingMovies = false) }
            return
        }
        moviesLoadJob?.cancel()
        moviesLoadJob = viewModelScope.launch {
            val snap = interactionState.value
            interactionState.update { it.copy(isLoadingMovies = true, moviesError = null) }
            fetchMoviesUseCase(
                sortOption = snap.movieSortOption,
                genreKey = snap.selectedMovieGenreKey,
                searchQuery = snap.moviesSearchQuery
            ).onSuccess { page ->
                val uniqueMovies = page.items.distinctBy { it.id }
                uniqueMovies.forEach { knownMoviesById[it.id] = it }
                catalogState.update { prev ->
                    prev.copy(
                        movies = uniqueMovies,
                        moviesNextCursor = page.nextCursor,
                        scanReport = prev.scanReport.copy(moviesDiscovered = uniqueMovies.size)
                    )
                }
                interactionState.update { it.copy(isLoadingMovies = false) }
            }.onFailure { err ->
                interactionState.update {
                    it.copy(
                        isLoadingMovies = false,
                        moviesError = err.localizedMessage ?: "Filme konnten nicht geladen werden"
                    )
                }
            }
        }
    }

    private fun reloadSeries() {
        if (!ensureOnlineOrTriggerNetworkError()) {
            interactionState.update { it.copy(isLoadingSeries = false) }
            return
        }
        seriesLoadJob?.cancel()
        seriesLoadJob = viewModelScope.launch {
            val snap = interactionState.value
            interactionState.update { it.copy(isLoadingSeries = true, seriesError = null) }
            fetchSeriesUseCase(
                sortOption = snap.seriesSortOption,
                genreKey = snap.selectedSeriesGenreKey,
                searchQuery = snap.seriesSearchQuery
            ).onSuccess { page ->
                val uniqueSeries = page.items.distinctBy { it.id }
                uniqueSeries.forEach { knownSeriesById[it.id] = it }
                catalogState.update { prev ->
                    prev.copy(
                        series = uniqueSeries,
                        seriesNextCursor = page.nextCursor,
                        scanReport = prev.scanReport.copy(seriesDiscovered = uniqueSeries.size)
                    )
                }
                interactionState.update { it.copy(isLoadingSeries = false) }
            }.onFailure { err ->
                interactionState.update {
                    it.copy(
                        isLoadingSeries = false,
                        seriesError = err.localizedMessage ?: "Serien konnten nicht geladen werden"
                    )
                }
            }
        }
    }

    private fun loadMoreLiveChannels() {
        if (!ensureOnlineOrTriggerNetworkError()) return
        val cursor = catalogState.value.liveNextCursor ?: return
        if (interactionState.value.isLoadingMoreLive) return
        viewModelScope.launch {
            interactionState.update { it.copy(isLoadingMoreLive = true) }
            fetchLiveChannelsUseCase(
                group = uiState.value.selectedLiveGroup,
                searchQuery = interactionState.value.liveSearchQuery,
                cursor = cursor
            ).onSuccess { page ->
                page.items.forEach { knownChannelsById[it.id] = it }
                catalogState.update { prev ->
                    val existingIds = prev.liveChannels.asSequence().map { it.id }.toHashSet()
                    val combined = prev.liveChannels + page.items.filterNot { existingIds.contains(it.id) }
                    prev.copy(
                        liveChannels = combined,
                        liveNextCursor = page.nextCursor,
                        scanReport = prev.scanReport.copy(liveTvDiscovered = combined.size)
                    )
                }
            }.onFailure { err ->
                interactionState.update { it.copy(playerStatusBanner = err.localizedMessage) }
            }
            interactionState.update { it.copy(isLoadingMoreLive = false) }
        }
    }

    private fun loadMoreMovies() {
        if (!ensureOnlineOrTriggerNetworkError()) return
        val cursor = catalogState.value.moviesNextCursor ?: return
        if (interactionState.value.isLoadingMoreMovies) return
        viewModelScope.launch {
            val snap = interactionState.value
            interactionState.update { it.copy(isLoadingMoreMovies = true) }
            fetchMoviesUseCase(
                sortOption = snap.movieSortOption,
                genreKey = snap.selectedMovieGenreKey,
                searchQuery = snap.moviesSearchQuery,
                cursor = cursor
            ).onSuccess { page ->
                page.items.forEach { knownMoviesById[it.id] = it }
                catalogState.update { prev ->
                    val existingIds = prev.movies.asSequence().map { it.id }.toHashSet()
                    val combined = prev.movies + page.items.filterNot { existingIds.contains(it.id) }
                    prev.copy(
                        movies = combined,
                        moviesNextCursor = page.nextCursor,
                        scanReport = prev.scanReport.copy(moviesDiscovered = combined.size)
                    )
                }
            }.onFailure { err ->
                interactionState.update { it.copy(playerStatusBanner = err.localizedMessage) }
            }
            interactionState.update { it.copy(isLoadingMoreMovies = false) }
        }
    }

    private fun loadMoreSeries() {
        if (!ensureOnlineOrTriggerNetworkError()) return
        val cursor = catalogState.value.seriesNextCursor ?: return
        if (interactionState.value.isLoadingMoreSeries) return
        viewModelScope.launch {
            val snap = interactionState.value
            interactionState.update { it.copy(isLoadingMoreSeries = true) }
            fetchSeriesUseCase(
                sortOption = snap.seriesSortOption,
                genreKey = snap.selectedSeriesGenreKey,
                searchQuery = snap.seriesSearchQuery,
                cursor = cursor
            ).onSuccess { page ->
                page.items.forEach { knownSeriesById[it.id] = it }
                catalogState.update { prev ->
                    val existingIds = prev.series.asSequence().map { it.id }.toHashSet()
                    val combined = prev.series + page.items.filterNot { existingIds.contains(it.id) }
                    prev.copy(
                        series = combined,
                        seriesNextCursor = page.nextCursor,
                        scanReport = prev.scanReport.copy(seriesDiscovered = combined.size)
                    )
                }
            }.onFailure { err ->
                interactionState.update { it.copy(playerStatusBanner = err.localizedMessage) }
            }
            interactionState.update { it.copy(isLoadingMoreSeries = false) }
        }
    }

    private fun retryActiveTab() {
        when (interactionState.value.selectedTab) {
            NavigationTab.MOVIES -> viewModelScope.launch {
                repository.clearVodCatalogCache()
                reloadMovies()
            }
            NavigationTab.SERIES -> viewModelScope.launch {
                repository.clearVodCatalogCache()
                reloadSeries()
            }
            else -> reloadLiveChannels(
                group = uiState.value.selectedLiveGroup,
                searchQuery = interactionState.value.liveSearchQuery
            )
        }
    }

    private fun openMovieDetails(movie: VodMovie) {
        val isOnline = ensureOnlineOrTriggerNetworkError(movie.title)
        interactionState.update {
            it.copy(
                inspectedChannelId = null,
                inspectedProgramId = null,
                inspectedSeries = null,
                inspectedMovie = movie,
                inspectedMovieSources = emptyList(),
                isLoadingMovieDetails = isOnline
            )
        }
        if (!isOnline) return
        viewModelScope.launch {
            val updatedMovie = fetchMovieDetailsUseCase(movie).getOrElse { movie }
            knownMoviesById[updatedMovie.id] = updatedMovie
            interactionState.update { current ->
                if (current.inspectedMovie?.id == movie.id) {
                    current.copy(inspectedMovie = updatedMovie)
                } else {
                    current
                }
            }
            val sources = fetchMovieSourcesUseCase(updatedMovie).getOrDefault(emptyList())
            interactionState.update { current ->
                if (current.inspectedMovie?.id == movie.id) {
                    current.copy(
                        inspectedMovie = updatedMovie,
                        inspectedMovieSources = sources,
                        isLoadingMovieDetails = false
                    )
                } else {
                    current
                }
            }
        }
    }

    private fun openSeriesDetails(series: VodSeries) {
        val isOnline = ensureOnlineOrTriggerNetworkError(series.title)
        interactionState.update {
            it.copy(
                inspectedChannelId = null,
                inspectedProgramId = null,
                inspectedMovie = null,
                inspectedSeries = series,
                inspectedEpisodeSources = emptyMap(),
                isLoadingSeriesDetails = isOnline
            )
        }
        if (!isOnline) return
        viewModelScope.launch {
            val updated = fetchSeriesDetailsUseCase(series).getOrElse { series }
            knownSeriesById[updated.id] = updated
            interactionState.update { current ->
                if (current.inspectedSeries?.id == series.id) {
                    current.copy(
                        inspectedSeries = updated,
                        isLoadingSeriesDetails = false
                    )
                } else {
                    current
                }
            }
        }
    }

    private fun loadEpisodeSources(series: VodSeries, episode: SeriesEpisode) {
        if (!ensureOnlineOrTriggerNetworkError("${series.title} (${episode.codeLabel})")) return
        interactionState.update { it.copy(loadingEpisodeSourcesId = episode.id) }
        viewModelScope.launch {
            val sources = fetchEpisodeSourcesUseCase(
                series = series,
                season = episode.seasonNumber,
                episode = episode.episodeNumber
            ).getOrDefault(emptyList())
            interactionState.update { current ->
                current.copy(
                    inspectedEpisodeSources = current.inspectedEpisodeSources + (episode.id to sources),
                    loadingEpisodeSourcesId = if (current.loadingEpisodeSourcesId == episode.id) {
                        null
                    } else {
                        current.loadingEpisodeSourcesId
                    }
                )
            }
        }
    }

    private fun playChannel(channel: TvChannel, targetEngine: PlayerEngine?) {
        if (!ensureOnlineOrTriggerNetworkError(channel.name)) return
        val engine = targetEngine ?: uiState.value.preferredPlayerEngine
        knownChannelsById[channel.id] = channel
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            interactionState.update { current ->
                val prior = current.currentLiveChannel
                val updatedPrev = if (prior != null && prior.id != channel.id) {
                    prior
                } else {
                    current.previousLiveChannel
                }
                current.copy(
                    currentLiveChannel = channel,
                    previousLiveChannel = updatedPrev,
                    browseOverlayTab = null,
                    inspectedChannelId = null,
                    inspectedProgramId = null,
                    inspectedMovie = null,
                    inspectedSeries = null,
                    isResolvingStream = true,
                    resolvingStreamLabel = channel.name,
                    playerStatusBanner = null
                )
            }
            // Persist last-played channel (which also stores ACTIVE_CHANNEL) asynchronously
            // so Live-TV stream resolution starts immediately with zero disk-write latency.
            viewModelScope.launch {
                runCatching { saveLastPlayedLiveChannelUseCase(channel) }
            }
            resolveLiveChannelStreamUseCase(channel)
                .onSuccess { resolved ->
                    viewModelScope.launch {
                        runCatching {
                            recordRecentlyWatchedUseCase(
                                RecentlyWatchedItem.LiveChannelEntry(
                                    channel = channel,
                                    watchedAtEpochMs = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                    val currentProg = channel.programs.firstOrNull {
                        it.isRunningAt(currentEpochState.value)
                    }
                    val enriched = if (currentProg != null) {
                        resolved.copy(
                            title = "${channel.name} – ${currentProg.title}",
                            subtitle = "${channel.group} • ${currentProg.formattedTimeRange}"
                        )
                    } else {
                        resolved
                    }
                    dispatchResolvedStream(enriched, null, engine)
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isResolvingStream = false,
                            resolvingStreamLabel = null,
                            playerStatusBanner = err.localizedMessage ?: "Live-Stream konnte nicht aufgelöst werden"
                        )
                    }
                }
        }
    }

    private fun playMovie(
        movie: VodMovie,
        preferredSourceUrl: String?,
        targetEngine: PlayerEngine?,
        startFromBeginning: Boolean = false,
        explicitResumePositionMs: Long? = null
    ) {
        if (!ensureOnlineOrTriggerNetworkError(movie.title)) return
        knownMoviesById[movie.id] = movie
        val engine = targetEngine ?: uiState.value.preferredPlayerEngine
        val savedProgress = uiState.value.movieProgressById[movie.id]
        val resumePositionMs = when {
            startFromBeginning -> 0L
            explicitResumePositionMs != null -> explicitResumePositionMs.coerceAtLeast(0L)
            savedProgress != null && savedProgress.isUnfinished -> savedProgress.positionMs
            else -> 0L
        }
        val effectivePreferredUrl = preferredSourceUrl
            ?: savedProgress?.preferredSourceUrl?.takeIf { !startFromBeginning && it.isNotBlank() }
        val snapshot = interactionState.value
        val inspectedPreloaded = snapshot.inspectedMovieSources
            .takeIf { it.isNotEmpty() && snapshot.inspectedMovie?.id == movie.id }
            .orEmpty()
        val preloaded = (inspectedPreloaded + movie.preloadedSources)
            .distinctBy { it.url }
            .takeIf { it.isNotEmpty() }
        val hosterSuffix = effectivePreferredUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { " • ${VodHosterDiagnostics.deriveHosterLabel(it)}" }
            .orEmpty()
        lastActiveVodPositionMs = resumePositionMs
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            interactionState.update {
                it.copy(
                    browseOverlayTab = null,
                    inspectedChannelId = null,
                    inspectedProgramId = null,
                    inspectedMovie = null,
                    inspectedSeries = null,
                    isResolvingStream = true,
                    resolvingStreamLabel = "${movie.title}$hosterSuffix",
                    playerStatusBanner = null,
                    failedVodSourceUrls = emptySet(),
                    vodAutoFallbackCount = 0
                )
            }
            resolveMovieStreamUseCase(
                movie = movie,
                preferredSourceUrl = effectivePreferredUrl,
                preloadedSources = preloaded
            )
                .onSuccess { resolved ->
                    val withResume = if (resumePositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS) {
                        resolved.copy(startPositionMs = resumePositionMs)
                    } else {
                        resolved.copy(startPositionMs = 0L)
                    }
                    recordRecentlyWatchedUseCase(
                        RecentlyWatchedItem.MovieEntry(
                            movie = movie,
                            preferredSourceUrl = effectivePreferredUrl ?: resolved.activeSourceUrl,
                            watchedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    dispatchResolvedStream(
                        stream = withResume,
                        vodContext = ActiveVodPlaybackContext.MovieContext(movie),
                        engine = engine,
                        resumeNotice = if (resumePositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS &&
                            engine == PlayerEngine.NEXUS_PLAYER
                        ) {
                            "Film fortgesetzt ab ${VodWatchProgress.formatPlaybackTime(resumePositionMs)}"
                        } else {
                            null
                        }
                    )
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(
                            isResolvingStream = false,
                            resolvingStreamLabel = null,
                            playerStatusBanner = err.localizedMessage ?: "Film-Stream konnte nicht aufgelöst werden"
                        )
                    }
                }
        }
    }

    private fun playEpisode(
        series: VodSeries,
        episode: SeriesEpisode,
        preferredSourceUrl: String?,
        targetEngine: PlayerEngine?,
        startFromBeginning: Boolean = false,
        explicitResumePositionMs: Long? = null
    ) {
        val code = String.format(Locale.GERMAN, "S%02dE%02d", episode.seasonNumber, episode.episodeNumber)
        if (!ensureOnlineOrTriggerNetworkError("${series.title} ($code)")) return
        knownSeriesById[series.id] = series
        val engine = targetEngine ?: uiState.value.preferredPlayerEngine
        val episodeKey = VodWatchProgress.episodeKey(series.id, episode.seasonNumber, episode.episodeNumber)
        val savedProgress = uiState.value.episodeProgressByKey[episodeKey]
        val resumePositionMs = when {
            startFromBeginning -> 0L
            explicitResumePositionMs != null -> explicitResumePositionMs.coerceAtLeast(0L)
            savedProgress != null && savedProgress.isUnfinished -> savedProgress.positionMs
            else -> 0L
        }
        val effectivePreferredUrl = preferredSourceUrl
            ?: savedProgress?.preferredSourceUrl?.takeIf { !startFromBeginning && it.isNotBlank() }
        val preloaded = interactionState.value.inspectedEpisodeSources[episode.id]
            ?.takeIf { it.isNotEmpty() }
        val hosterSuffix = effectivePreferredUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { " • ${VodHosterDiagnostics.deriveHosterLabel(it)}" }
            .orEmpty()
        lastActiveVodPositionMs = resumePositionMs
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            interactionState.update {
                it.copy(
                    browseOverlayTab = null,
                    inspectedChannelId = null,
                    inspectedProgramId = null,
                    inspectedMovie = null,
                    inspectedSeries = null,
                    isResolvingStream = true,
                    resolvingStreamLabel = "${series.title} ($code)$hosterSuffix",
                    playerStatusBanner = null,
                    failedVodSourceUrls = emptySet(),
                    vodAutoFallbackCount = 0
                )
            }
            resolveEpisodeStreamUseCase(
                series = series,
                season = episode.seasonNumber,
                episode = episode.episodeNumber,
                episodeTitle = episode.title,
                preferredSourceUrl = effectivePreferredUrl,
                preloadedSources = preloaded
            ).onSuccess { resolved ->
                val withResume = if (resumePositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS) {
                    resolved.copy(startPositionMs = resumePositionMs)
                } else {
                    resolved.copy(startPositionMs = 0L)
                }
                dispatchResolvedStream(
                    stream = withResume,
                    vodContext = ActiveVodPlaybackContext.EpisodeContext(
                        series = series,
                        season = episode.seasonNumber,
                        episode = episode.episodeNumber,
                        episodeTitle = episode.title
                    ),
                    engine = engine,
                    resumeNotice = if (resumePositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS &&
                        engine == PlayerEngine.NEXUS_PLAYER
                    ) {
                        "$code fortgesetzt ab ${VodWatchProgress.formatPlaybackTime(resumePositionMs)}"
                    } else {
                        null
                    }
                )
            }.onFailure { err ->
                interactionState.update {
                    it.copy(
                        isResolvingStream = false,
                        resolvingStreamLabel = null,
                        playerStatusBanner = err.localizedMessage ?: "Serien-Stream konnte nicht aufgelöst werden"
                    )
                }
            }
        }
    }

    private fun resumeVodProgress(progress: VodWatchProgress, targetEngine: PlayerEngine?) {
        if (!progress.isSeries) {
            val movie = progress.movie?.let { saved ->
                knownMoviesById[saved.id] ?: saved
            } ?: return
            playMovie(
                movie = movie,
                preferredSourceUrl = progress.preferredSourceUrl,
                targetEngine = targetEngine,
                startFromBeginning = false,
                explicitResumePositionMs = progress.positionMs
            )
        } else {
            val series = progress.series?.let { saved ->
                knownSeriesById[saved.id] ?: saved
            } ?: return
            val existingEpisode = series.episodes.firstOrNull {
                it.seasonNumber == progress.seasonNumber && it.episodeNumber == progress.episodeNumber
            }
            val episode = existingEpisode ?: SeriesEpisode(
                id = progress.episodeId.ifBlank { "${series.id}_s${progress.seasonNumber}_e${progress.episodeNumber}" },
                seriesId = series.id,
                seasonNumber = progress.seasonNumber.coerceAtLeast(1),
                episodeNumber = progress.episodeNumber.coerceAtLeast(1),
                title = progress.episodeTitle.ifBlank { progress.episodeCodeLabel },
                releaseDate = "",
                posterUrl = series.posterUrl
            )
            playEpisode(
                series = series,
                episode = episode,
                preferredSourceUrl = progress.preferredSourceUrl,
                targetEngine = targetEngine,
                startFromBeginning = false,
                explicitResumePositionMs = progress.positionMs
            )
        }
    }

    private fun reportVodProgress(
        stream: PlayableStream,
        positionMs: Long,
        durationMs: Long,
        isEnded: Boolean
    ) {
        if (stream.isLive || stream.isRadio) return
        val ctx = interactionState.value.activeVodPlaybackContext ?: return
        val sanitizedPosMs = positionMs.coerceAtLeast(0L)
        val sanitizedDurMs = durationMs.coerceAtLeast(0L)
        lastActiveVodPositionMs = sanitizedPosMs

        val completed = isEnded || VodWatchProgress.isNearEnd(sanitizedPosMs, sanitizedDurMs)
        if (!completed && sanitizedPosMs < VodWatchProgress.MIN_RESUME_POSITION_MS) return

        val entry = when (ctx) {
            is ActiveVodPlaybackContext.MovieContext -> {
                val key = VodWatchProgress.movieKey(ctx.movie.id)
                VodWatchProgress(
                    progressKey = key,
                    isSeries = false,
                    movie = knownMoviesById[ctx.movie.id] ?: ctx.movie,
                    preferredSourceUrl = stream.activeSourceUrl,
                    positionMs = if (completed && sanitizedDurMs > 0L) sanitizedDurMs else sanitizedPosMs,
                    durationMs = sanitizedDurMs,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    isCompleted = completed
                )
            }
            is ActiveVodPlaybackContext.EpisodeContext -> {
                val key = VodWatchProgress.episodeKey(ctx.series.id, ctx.season, ctx.episode)
                VodWatchProgress(
                    progressKey = key,
                    isSeries = true,
                    series = knownSeriesById[ctx.series.id] ?: ctx.series,
                    seasonNumber = ctx.season,
                    episodeNumber = ctx.episode,
                    episodeId = "${ctx.series.id}_s${ctx.season}_e${ctx.episode}",
                    episodeTitle = ctx.episodeTitle,
                    preferredSourceUrl = stream.activeSourceUrl,
                    positionMs = if (completed && sanitizedDurMs > 0L) sanitizedDurMs else sanitizedPosMs,
                    durationMs = sanitizedDurMs,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    isCompleted = completed
                )
            }
        }

        if (!completed &&
            lastSavedProgressKey == entry.progressKey &&
            kotlin.math.abs(entry.positionMs - lastSavedProgressPositionMs) < 3_000L
        ) {
            return
        }
        lastSavedProgressKey = entry.progressKey
        lastSavedProgressPositionMs = entry.positionMs

        viewModelScope.launch {
            saveVodWatchProgressUseCase(entry)
        }
    }

    private fun removeVodProgress(progressKey: String) {
        if (progressKey.isBlank()) return
        if (lastSavedProgressKey == progressKey) {
            lastSavedProgressKey = null
            lastSavedProgressPositionMs = -1L
        }
        viewModelScope.launch {
            removeVodWatchProgressUseCase(progressKey)
        }
    }

    private fun restartActiveVodFromBeginning() {
        lastActiveVodPositionMs = 0L
        val ctx = interactionState.value.activeVodPlaybackContext
        val progressKey = when (ctx) {
            is ActiveVodPlaybackContext.MovieContext -> VodWatchProgress.movieKey(ctx.movie.id)
            is ActiveVodPlaybackContext.EpisodeContext ->
                VodWatchProgress.episodeKey(ctx.series.id, ctx.season, ctx.episode)
            null -> null
        }
        interactionState.update { current ->
            val updatedStream = current.activeStream?.let { stream ->
                if (!stream.isLive && !stream.isRadio && stream.startPositionMs > 0L) {
                    stream.copy(startPositionMs = 0L)
                } else {
                    stream
                }
            }
            current.copy(
                activeStream = updatedStream,
                playerStatusBanner = "Wiedergabe von vorne gestartet"
            )
        }
        if (!progressKey.isNullOrBlank()) {
            removeVodProgress(progressKey)
        }
    }

    private fun switchMirror(source: StreamSource) {
        val ctx = interactionState.value.activeVodPlaybackContext ?: return
        val livePosMs = KoolTvPlaybackEngine.currentPlayerOrNull()
            ?.currentPosition
            ?.takeIf { it >= VodWatchProgress.MIN_RESUME_POSITION_MS }
            ?: lastActiveVodPositionMs
        when (ctx) {
            is ActiveVodPlaybackContext.MovieContext -> {
                playMovie(
                    movie = ctx.movie,
                    preferredSourceUrl = source.url,
                    targetEngine = PlayerEngine.NEXUS_PLAYER,
                    startFromBeginning = false,
                    explicitResumePositionMs = livePosMs
                )
            }
            is ActiveVodPlaybackContext.EpisodeContext -> {
                val ep = SeriesEpisode(
                    id = "${ctx.series.id}_s${ctx.season}_e${ctx.episode}",
                    seriesId = ctx.series.id,
                    seasonNumber = ctx.season,
                    episodeNumber = ctx.episode,
                    title = ctx.episodeTitle,
                    releaseDate = "",
                    posterUrl = ""
                )
                playEpisode(
                    series = ctx.series,
                    episode = ep,
                    preferredSourceUrl = source.url,
                    targetEngine = PlayerEngine.NEXUS_PLAYER,
                    startFromBeginning = false,
                    explicitResumePositionMs = livePosMs
                )
            }
        }
    }

    private fun handleVodPlaybackFailure(failedStream: PlayableStream) {
        if (failedStream.isLive) return
        if (!ensureOnlineOrTriggerNetworkError(failedStream.title)) return
        val currentState = interactionState.value
        val ctx = currentState.activeVodPlaybackContext ?: return
        val preservePosMs = KoolTvPlaybackEngine.currentPlayerOrNull()
            ?.currentPosition
            ?.takeIf { it >= VodWatchProgress.MIN_RESUME_POSITION_MS }
            ?: lastActiveVodPositionMs.takeIf { it >= VodWatchProgress.MIN_RESUME_POSITION_MS }
            ?: failedStream.startPositionMs
        val nextFailed = currentState.failedVodSourceUrls + listOfNotNull(
            failedStream.activeSourceUrl?.takeIf { it.isNotBlank() },
            failedStream.streamUrl.takeIf { it.isNotBlank() }
        )
        val hasUntriedSources = failedStream.sources.any {
            it.url.isNotBlank() && !nextFailed.contains(it.url)
        }
        if (!hasUntriedSources || currentState.vodAutoFallbackCount >= MAX_VOD_AUTO_FALLBACKS) {
            interactionState.update {
                it.copy(
                    failedVodSourceUrls = nextFailed,
                    playerStatusBanner = "Alle verfügbaren Server für diesen Stream sind fehlgeschlagen"
                )
            }
            return
        }

        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            interactionState.update {
                it.copy(
                    failedVodSourceUrls = nextFailed,
                    vodAutoFallbackCount = it.vodAutoFallbackCount + 1,
                    isResolvingStream = true,
                    resolvingStreamLabel = "${failedStream.title} (Alternativ-Server…)",
                    playerStatusBanner = "Server nicht abspielbar – wechsle automatisch zum nächsten Mirror…"
                )
            }

            val result = when (ctx) {
                is ActiveVodPlaybackContext.MovieContext -> resolveMovieStreamUseCase(
                    movie = ctx.movie,
                    preferredSourceUrl = null,
                    preloadedSources = failedStream.sources,
                    excludedSourceUrls = nextFailed
                )
                is ActiveVodPlaybackContext.EpisodeContext -> resolveEpisodeStreamUseCase(
                    series = ctx.series,
                    season = ctx.season,
                    episode = ctx.episode,
                    episodeTitle = ctx.episodeTitle,
                    preferredSourceUrl = null,
                    preloadedSources = failedStream.sources,
                    excludedSourceUrls = nextFailed
                )
            }

            result.onSuccess { nextStream ->
                dispatchResolvedStream(
                    stream = nextStream.copy(startPositionMs = preservePosMs.coerceAtLeast(0L)),
                    vodContext = ctx,
                    engine = PlayerEngine.NEXUS_PLAYER
                )
            }.onFailure { err ->
                interactionState.update {
                    it.copy(
                        isResolvingStream = false,
                        resolvingStreamLabel = null,
                        playerStatusBanner = err.localizedMessage ?: "Kein weiterer abspielbarer Server gefunden"
                    )
                }
            }
        }
    }

    private suspend fun dispatchResolvedStream(
        stream: PlayableStream,
        vodContext: ActiveVodPlaybackContext?,
        engine: PlayerEngine,
        resumeNotice: String? = null
    ) {
        if (engine == PlayerEngine.VLC_PLAYER) {
            interactionState.update {
                it.copy(
                    isResolvingStream = false,
                    resolvingStreamLabel = null,
                    browseOverlayTab = null,
                    activeVodPlaybackContext = vodContext
                )
            }
            _effects.emit(KoolTvEffect.LaunchVlcPlayer(stream))
        } else {
            interactionState.update { current ->
                current.copy(
                    isResolvingStream = false,
                    resolvingStreamLabel = null,
                    activeStream = stream,
                    activeVodPlaybackContext = vodContext,
                    isPlayerFullscreen = if (stream.isRadio) {
                        current.isPlayerFullscreen && current.activeStream?.isRadio == true
                    } else {
                        true
                    },
                    browseOverlayTab = null,
                    inspectedChannelId = null,
                    inspectedProgramId = null,
                    inspectedMovie = null,
                    inspectedMovieSources = emptyList(),
                    isLoadingMovieDetails = false,
                    inspectedSeries = null,
                    inspectedEpisodeSources = emptyMap(),
                    isLoadingSeriesDetails = false,
                    loadingEpisodeSourcesId = null,
                    isDownloadManagerOpen = false,
                    playerStatusBanner = resumeNotice
                )
            }
        }
    }

    private fun reloadActiveStream() {
        val currentStream = interactionState.value.activeStream ?: return
        if (!currentStream.isLocalOfflineMedia() && !ensureOnlineOrTriggerNetworkError(currentStream.title)) return
        val ctx = interactionState.value.activeVodPlaybackContext
        when {
            ctx is ActiveVodPlaybackContext.MovieContext -> {
                playMovie(
                    movie = ctx.movie,
                    preferredSourceUrl = currentStream.activeSourceUrl,
                    targetEngine = PlayerEngine.NEXUS_PLAYER
                )
            }
            ctx is ActiveVodPlaybackContext.EpisodeContext -> {
                val ep = SeriesEpisode(
                    id = "${ctx.series.id}_s${ctx.season}_e${ctx.episode}",
                    seriesId = ctx.series.id,
                    seasonNumber = ctx.season,
                    episodeNumber = ctx.episode,
                    title = ctx.episodeTitle,
                    releaseDate = "",
                    posterUrl = ""
                )
                playEpisode(
                    series = ctx.series,
                    episode = ep,
                    preferredSourceUrl = currentStream.activeSourceUrl,
                    targetEngine = PlayerEngine.NEXUS_PLAYER
                )
            }
            currentStream.isLive -> {
                val channel = knownChannelsById[currentStream.id]
                    ?: catalogState.value.liveChannels.firstOrNull { it.id == currentStream.id }
                if (channel != null) {
                    playChannel(channel, targetEngine = PlayerEngine.NEXUS_PLAYER)
                }
            }
        }
    }

    private fun playLastTvChannel(targetEngine: PlayerEngine?) {
        val snapshot = uiState.value
        val candidate = if (snapshot.activeStream?.isLive == true && snapshot.previousLiveChannel != null) {
            snapshot.previousLiveChannel
        } else {
            snapshot.lastPlayedLiveChannel ?: snapshot.previousLiveChannel
        } ?: return
        val resolvedChannel = knownChannelsById[candidate.id]
            ?: catalogState.value.liveChannels.firstOrNull { it.id == candidate.id }
            ?: candidate
        playChannel(resolvedChannel, targetEngine)
    }

    private fun playRecentlyWatched(item: RecentlyWatchedItem, targetEngine: PlayerEngine?) {
        when (item) {
            is RecentlyWatchedItem.LiveChannelEntry -> {
                val resolvedChannel = knownChannelsById[item.channel.id]
                    ?: catalogState.value.liveChannels.firstOrNull { it.id == item.channel.id }
                    ?: item.channel
                playChannel(resolvedChannel, targetEngine)
            }
            is RecentlyWatchedItem.MovieEntry -> {
                val resolvedMovie = knownMoviesById[item.movie.id]
                    ?: catalogState.value.movies.firstOrNull { it.id == item.movie.id }
                    ?: item.movie
                playMovie(resolvedMovie, item.preferredSourceUrl, targetEngine)
            }
        }
    }

    private fun zapChannel(step: Int) {
        val active = interactionState.value.activeStream
        if (active?.isRadio == true) {
            val stations = uiState.value.localRadioStations
            if (stations.isEmpty()) return
            val currentUuid = active.radioStationUuid
                ?: RadioStationEntity.extractUuidFromStreamId(active.id)
            val currentIdx = stations.indexOfFirst { it.stationUuid == currentUuid }.coerceAtLeast(0)
            val nextIdx = (currentIdx + step + stations.size) % stations.size
            playRadioStation(stations[nextIdx], targetEngine = PlayerEngine.NEXUS_PLAYER)
            return
        }
        val channels = catalogState.value.liveChannels
        if (channels.isEmpty()) return
        val currentId = uiState.value.activeChannelSchedule?.channel?.id ?: channels.first().id
        val currentIndex = channels.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val nextIndex = (currentIndex + step + channels.size) % channels.size
        playChannel(channels[nextIndex], targetEngine = PlayerEngine.NEXUS_PLAYER)
    }

    private fun syncRadioBrowserStations() {
        val repo = radioRepository ?: return
        if (!ensureOnlineOrTriggerNetworkError("Radio-Synchronisation")) return
        viewModelScope.launch {
            repo.syncFromRadioBrowser()
                .onSuccess { total ->
                    interactionState.update {
                        it.copy(playerStatusBanner = "Radio-Datenbank aktualisiert ($total Sender lokal gespeichert).")
                    }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(playerStatusBanner = "Radio-Sync fehlgeschlagen: ${err.localizedMessage ?: "Netzwerkfehler"}")
                    }
                }
        }
    }

    private fun searchRadioBrowserOnline(query: String, onlyMp3: Boolean) {
        val repo = radioRepository ?: return
        radioOnlineSearchJob?.cancel()
        if (query.trim().length < 2) {
            repo.clearOnlineSearch()
            return
        }
        if (!ensureOnlineOrTriggerNetworkError("Radio-Suche")) return
        radioOnlineSearchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(350L)
            repo.searchWorldwideOnline(query, onlyMp3 = onlyMp3)
        }
    }

    private fun clearRadioOnlineSearch() {
        radioOnlineSearchJob?.cancel()
        radioRepository?.clearOnlineSearch()
    }

    private fun saveRadioStationLocally(station: RadioStationEntity) {
        val repo = radioRepository ?: return
        viewModelScope.launch {
            repo.saveStationLocally(station)
            interactionState.update {
                it.copy(playerStatusBanner = "„${station.name}“ lokal gespeichert")
            }
        }
    }

    private fun toggleFavoriteRadioStation(station: RadioStationEntity) {
        val repo = radioRepository ?: return
        viewModelScope.launch {
            val isNowFav = repo.toggleFavorite(station)
            interactionState.update {
                it.copy(
                    playerStatusBanner = if (isNowFav) {
                        "„${station.name}“ zu Radio-Favoriten hinzugefügt"
                    } else {
                        "„${station.name}“ aus Radio-Favoriten entfernt"
                    }
                )
            }
        }
    }

    private fun playRadioStation(
        station: RadioStationEntity,
        targetEngine: PlayerEngine? = null
    ) {
        if (!ensureOnlineOrTriggerNetworkError(station.name)) return
        val engine = targetEngine ?: uiState.value.preferredPlayerEngine
        val playable = station.toPlayableStream()
        viewModelScope.launch(Dispatchers.IO) {
            radioRepository?.reportClickForStream(playable.id)
        }
        resolveJob?.cancel()
        if (engine == PlayerEngine.VLC_PLAYER) {
            interactionState.update {
                it.copy(
                    activeStream = null,
                    activeVodPlaybackContext = null,
                    isPlayerFullscreen = false,
                    browseOverlayTab = null,
                    isResolvingStream = false,
                    resolvingStreamLabel = null,
                    liveRadioSongTitle = null
                )
            }
            viewModelScope.launch {
                _effects.emit(KoolTvEffect.LaunchVlcPlayer(playable))
            }
            return
        }
        interactionState.update { current ->
            current.copy(
                activeStream = playable,
                activeVodPlaybackContext = null,
                isPlayerFullscreen = current.isPlayerFullscreen,
                browseOverlayTab = null,
                isResolvingStream = false,
                resolvingStreamLabel = null,
                playerStatusBanner = null,
                liveRadioSongTitle = null,
                failedVodSourceUrls = emptySet(),
                vodAutoFallbackCount = 0
            )
        }
    }

    private fun handleToggleLiveRecording() {
        val stream = uiState.value.activeStream ?: return
        if (!uiState.value.isRecordingLive &&
            !stream.isLocalOfflineMedia() &&
            !ensureOnlineOrTriggerNetworkError(stream.title)
        ) {
            return
        }
        val useCase = toggleLiveRecordingUseCase ?: return
        viewModelScope.launch {
            useCase(stream)
                .onSuccess { started ->
                    interactionState.update {
                        it.copy(
                            playerStatusBanner = if (started) {
                                "Aufnahme gestartet: ${stream.title}"
                            } else {
                                "Aufnahme gespeichert im Download-Manager"
                            }
                        )
                    }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(playerStatusBanner = err.localizedMessage ?: "Aufnahme konnte nicht gestartet werden")
                    }
                }
        }
    }

    private fun handleEnqueueMovie(movie: VodMovie, preferredSourceUrl: String?) {
        val useCase = enqueueMovieDownloadUseCase ?: return
        viewModelScope.launch {
            useCase(movie, preferredSourceUrl)
                .onSuccess {
                    interactionState.update {
                        it.copy(playerStatusBanner = "Zur Warteschlange hinzugefügt: ${movie.title}")
                    }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(playerStatusBanner = err.localizedMessage ?: "Download fehlgeschlagen")
                    }
                }
        }
    }

    private fun handleEnqueueEpisode(
        series: VodSeries,
        episode: SeriesEpisode,
        preferredSourceUrl: String?
    ) {
        val useCase = enqueueEpisodeDownloadUseCase ?: return
        viewModelScope.launch {
            useCase(series, episode, preferredSourceUrl)
                .onSuccess {
                    interactionState.update {
                        it.copy(
                            playerStatusBanner = "Zur Warteschlange hinzugefügt: ${series.title} (${episode.codeLabel})"
                        )
                    }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(playerStatusBanner = err.localizedMessage ?: "Download fehlgeschlagen")
                    }
                }
        }
    }

    private fun handleEnqueueSeason(series: VodSeries, episodes: List<SeriesEpisode>) {
        val useCase = enqueueSeasonDownloadsUseCase ?: return
        viewModelScope.launch {
            useCase(series, episodes)
                .onSuccess { addedCount ->
                    interactionState.update {
                        it.copy(
                            playerStatusBanner = if (addedCount > 0) {
                                "$addedCount Folgen in Download-Warteschlange eingereiht"
                            } else {
                                "Alle Folgen bereits in der Warteschlange"
                            }
                        )
                    }
                }
                .onFailure { err ->
                    interactionState.update {
                        it.copy(playerStatusBanner = err.localizedMessage ?: "Warteschlange voll (max. 99)")
                    }
                }
        }
    }

    private fun playDownloadedMedia(item: DownloadItem) {
        if (item.localUriString.isBlank()) return
        val isRadioRec = item.mediaType == DownloadMediaType.RADIO_RECORDING
        val localStream = PlayableStream(
            id = item.id,
            title = item.title,
            subtitle = item.subtitle,
            streamUrl = item.localUriString,
            badgeText = when (item.mediaType) {
                DownloadMediaType.RADIO_RECORDING -> "RADIO REC"
                DownloadMediaType.LIVE_RECORDING -> "AUFNAHME"
                else -> "OFFLINE"
            },
            resolution = "LOKAL",
            isLive = false,
            accentColorHex = if (isRadioRec) 0xFFF2B84BL else 0xFF00E5FFL,
            isRadio = isRadioRec
        )
        interactionState.update { current ->
            current.copy(
                activeStream = localStream,
                activeVodPlaybackContext = null,
                isPlayerFullscreen = if (isRadioRec) {
                    current.isPlayerFullscreen && current.activeStream?.isRadio == true
                } else {
                    true
                },
                browseOverlayTab = null,
                inspectedChannelId = null,
                inspectedProgramId = null,
                inspectedMovie = null,
                inspectedMovieSources = emptyList(),
                isLoadingMovieDetails = false,
                inspectedSeries = null,
                inspectedEpisodeSources = emptyMap(),
                isLoadingSeriesDetails = false,
                loadingEpisodeSourcesId = null,
                isDownloadManagerOpen = false,
                playerStatusBanner = null,
                liveRadioSongTitle = null
            )
        }
    }

    private fun ensureOnlineOrTriggerNetworkError(attemptLabel: String? = null): Boolean {
        val state = networkReachabilityMonitor.checkReachabilityNow()
        if (state.isOnline) {
            if (interactionState.value.blockedPlaybackTitle != null) {
                interactionState.update { it.copy(blockedPlaybackTitle = null) }
            }
            return true
        }
        resolveJob?.cancel()
        interactionState.update { current ->
            current.copy(
                isResolvingStream = false,
                resolvingStreamLabel = null,
                blockedPlaybackTitle = attemptLabel ?: current.blockedPlaybackTitle,
                playerStatusBanner = null
            )
        }
        return false
    }

    private fun handleRetryNetworkCheck() {
        val state = networkReachabilityMonitor.checkReachabilityNow()
        if (!state.isOnline) return
        interactionState.update {
            it.copy(
                blockedPlaybackTitle = null,
                playerStatusBanner = null,
                liveError = null,
                moviesError = null,
                seriesError = null
            )
        }
        val active = interactionState.value.activeStream
        if (active != null && !active.isLocalOfflineMedia()) {
            reloadActiveStream()
        } else if (
            catalogState.value.liveChannels.isEmpty() ||
            catalogState.value.movies.isEmpty() ||
            catalogState.value.series.isEmpty()
        ) {
            syncAllCatalogs(liveGroup = uiState.value.selectedLiveGroup)
        }
    }

    companion object {
        private const val MAX_VOD_AUTO_FALLBACKS = 4
        private const val MAX_AUTO_LIVE_SCAN_PAGES = 100

        fun provideFactory(
            repository: TvRepository,
            downloadRepository: DownloadRepository? = null,
            radioRepository: RadioBrowserRepository? = null,
            networkReachabilityMonitor: NetworkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor,
            challengeCoordinator: MhubBrowserChallengeCoordinator = MhubBrowserChallengeCoordinator.sharedInstance,
            isTvDevice: Boolean = false
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return KoolTvViewModel(
                        repository = repository,
                        downloadRepository = downloadRepository,
                        radioRepository = radioRepository,
                        networkReachabilityMonitor = networkReachabilityMonitor,
                        challengeCoordinator = challengeCoordinator,
                        isTvDevice = isTvDevice
                    ) as T
                }
            }
    }
}
