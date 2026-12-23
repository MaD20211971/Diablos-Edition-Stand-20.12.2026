package com.example.domain.repository

import com.example.domain.model.DownloadItem
import com.example.domain.model.PlayableStream
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface DownloadRepository {
    val downloadItems: Flow<List<DownloadItem>>
    val activeLiveRecordingId: Flow<String?>
    val recordingElapsedSeconds: Flow<Long>
    val activeRadioRecordingInfo: Flow<String?>
        get() = flowOf(null)
    val activeRadioSongTitle: Flow<String?>
        get() = flowOf(null)

    suspend fun enqueueMovieDownload(
        movie: VodMovie,
        preferredSourceUrl: String? = null
    ): Result<DownloadItem>

    suspend fun enqueueEpisodeDownload(
        series: VodSeries,
        episode: SeriesEpisode,
        preferredSourceUrl: String? = null
    ): Result<DownloadItem>

    suspend fun enqueueSeasonDownloads(
        series: VodSeries,
        episodes: List<SeriesEpisode>
    ): Result<Int>

    suspend fun toggleLiveRecording(stream: PlayableStream): Result<Boolean>
    suspend fun stopLiveRecording(): Result<Unit>
    suspend fun cancelOrRemoveDownload(id: String): Result<Unit>
    suspend fun retryDownload(id: String): Result<Unit>
    suspend fun clearCompletedDownloads(): Result<Unit>
}
