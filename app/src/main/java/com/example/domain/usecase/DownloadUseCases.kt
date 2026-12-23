package com.example.domain.usecase

import com.example.domain.model.DownloadItem
import com.example.domain.model.PlayableStream
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.repository.DownloadRepository

class EnqueueMovieDownloadUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(
        movie: VodMovie,
        preferredSourceUrl: String? = null
    ): Result<DownloadItem> = repository.enqueueMovieDownload(movie, preferredSourceUrl)
}

class EnqueueEpisodeDownloadUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(
        series: VodSeries,
        episode: SeriesEpisode,
        preferredSourceUrl: String? = null
    ): Result<DownloadItem> = repository.enqueueEpisodeDownload(series, episode, preferredSourceUrl)
}

class EnqueueSeasonDownloadsUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(
        series: VodSeries,
        episodes: List<SeriesEpisode>
    ): Result<Int> = repository.enqueueSeasonDownloads(series, episodes)
}

class ToggleLiveRecordingUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(stream: PlayableStream): Result<Boolean> =
        repository.toggleLiveRecording(stream)
}

class StopLiveRecordingUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(): Result<Unit> = repository.stopLiveRecording()
}

class CancelOrRemoveDownloadUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(id: String): Result<Unit> = repository.cancelOrRemoveDownload(id)
}

class RetryDownloadUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(id: String): Result<Unit> = repository.retryDownload(id)
}

class ClearCompletedDownloadsUseCase(private val repository: DownloadRepository) {
    suspend operator fun invoke(): Result<Unit> = repository.clearCompletedDownloads()
}
