package com.example.domain.model

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@Stable
enum class DownloadMediaType {
    MOVIE,
    SERIES_EPISODE,
    LIVE_RECORDING,
    RADIO_RECORDING
}

@Stable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    RECORDING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Immutable
data class DownloadItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val mediaType: DownloadMediaType,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val localUriString: String = "",
    val fileName: String = "",
    val createdAtMs: Long = 0L,
    val errorMessage: String? = null,
    val moviePayload: VodMovie? = null,
    val seriesPayload: VodSeries? = null,
    val episodePayload: SeriesEpisode? = null,
    val preferredSourceUrl: String? = null
) {
    val isPendingOrActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    companion object {
        const val MAX_QUEUE_SIZE = 99
    }
}
