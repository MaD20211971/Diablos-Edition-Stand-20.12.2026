package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.cache.NexusMediaCacheManager
import com.example.data.media.TsToMp4Remuxer
import com.example.data.radio.RadioStreamRecorder
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadMediaType
import com.example.domain.model.DownloadStatus
import com.example.domain.model.PlayableStream
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.TvRepository
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private val Context.koolDownloadsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kool_tv_downloads_v1"
)

class DownloadManagerRepositoryImpl(
    private val context: Context,
    private val tvRepository: TvRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val httpClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : DownloadRepository {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val queueMutex = Mutex()
    private val workSignal = Channel<Unit>(Channel.CONFLATED)

    private val itemsState = MutableStateFlow<List<DownloadItem>>(emptyList())
    private val activeRecordingIdState = MutableStateFlow<String?>(null)
    private val recordingElapsedState = MutableStateFlow(0L)
    private val activeRadioRecordingInfoState = MutableStateFlow<String?>(null)
    private val activeRadioSongTitleState = MutableStateFlow<String?>(null)

    @Volatile
    private var activeDownloadJob: Job? = null

    @Volatile
    private var activeDownloadItemId: String? = null

    @Volatile
    private var activeRecordingJob: Job? = null

    @Volatile
    private var isRadioRecordingRunning: Boolean = false

    @Volatile
    private var isInitialized = false

    override val downloadItems: Flow<List<DownloadItem>> = itemsState.asStateFlow()
    override val activeLiveRecordingId: Flow<String?> = activeRecordingIdState.asStateFlow()
    override val recordingElapsedSeconds: Flow<Long> = recordingElapsedState.asStateFlow()
    override val activeRadioRecordingInfo: Flow<String?> = activeRadioRecordingInfoState.asStateFlow()
    override val activeRadioSongTitle: Flow<String?> = activeRadioSongTitleState.asStateFlow()

    init {
        scope.launch {
            restorePersistedQueue()
            startSequentialWorker()
        }
    }

    private suspend fun ensureRestored() {
        if (!isInitialized) {
            restorePersistedQueue()
        }
    }

    private suspend fun restorePersistedQueue() {
        queueMutex.withLock {
            if (isInitialized) return
            val rawJson = appContext.koolDownloadsDataStore.data
                .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
                .map { prefs -> prefs[KEY_DOWNLOAD_ITEMS].orEmpty() }
                .first()
            val restored = deserializeItems(rawJson).map { item ->
                when (item.status) {
                    DownloadStatus.DOWNLOADING -> item.copy(status = DownloadStatus.QUEUED, progress = 0f)
                    DownloadStatus.RECORDING -> {
                        if (item.bytesDownloaded > 0L && item.localUriString.isNotBlank()) {
                            item.copy(status = DownloadStatus.COMPLETED, progress = 1f)
                        } else {
                            item.copy(status = DownloadStatus.FAILED, errorMessage = "Aufnahme unterbrochen")
                        }
                    }
                    else -> item
                }
            }
            itemsState.value = restored
            isInitialized = true
            persistQueueLocked(restored)
            if (restored.any { it.status == DownloadStatus.QUEUED }) {
                workSignal.trySend(Unit)
            }
        }
    }

    override suspend fun enqueueMovieDownload(
        movie: VodMovie,
        preferredSourceUrl: String?
    ): Result<DownloadItem> = withContext(ioDispatcher) {
        runCatching {
            ensureRestored()
            queueMutex.withLock {
                val current = itemsState.value
                val pendingCount = current.count { it.isPendingOrActive }
                if (pendingCount >= DownloadItem.MAX_QUEUE_SIZE) {
                    throw IllegalStateException("Download-Warteschlange voll (max. ${DownloadItem.MAX_QUEUE_SIZE} Dateien)")
                }
                val alreadyActive = current.firstOrNull {
                    it.isPendingOrActive && it.mediaType == DownloadMediaType.MOVIE && it.moviePayload?.id == movie.id
                }
                if (alreadyActive != null) {
                    return@withLock alreadyActive
                }
                val newItem = DownloadItem(
                    id = "dl_mov_${movie.id}_${UUID.randomUUID().toString().take(6)}",
                    title = movie.title,
                    subtitle = buildString {
                        append("Film")
                        if (movie.releaseYear > 0) append(" • ${movie.releaseYear}")
                    },
                    mediaType = DownloadMediaType.MOVIE,
                    status = DownloadStatus.QUEUED,
                    createdAtMs = System.currentTimeMillis(),
                    moviePayload = movie,
                    preferredSourceUrl = preferredSourceUrl
                )
                val updated = current + newItem
                itemsState.value = updated
                persistQueueLocked(updated)
                workSignal.trySend(Unit)
                newItem
            }
        }
    }

    override suspend fun enqueueEpisodeDownload(
        series: VodSeries,
        episode: SeriesEpisode,
        preferredSourceUrl: String?
    ): Result<DownloadItem> = withContext(ioDispatcher) {
        runCatching {
            ensureRestored()
            queueMutex.withLock {
                val current = itemsState.value
                val pendingCount = current.count { it.isPendingOrActive }
                if (pendingCount >= DownloadItem.MAX_QUEUE_SIZE) {
                    throw IllegalStateException("Download-Warteschlange voll (max. ${DownloadItem.MAX_QUEUE_SIZE} Dateien)")
                }
                val alreadyActive = current.firstOrNull {
                    it.isPendingOrActive &&
                        it.mediaType == DownloadMediaType.SERIES_EPISODE &&
                        it.episodePayload?.id == episode.id
                }
                if (alreadyActive != null) {
                    return@withLock alreadyActive
                }
                val newItem = DownloadItem(
                    id = "dl_ep_${episode.id}_${UUID.randomUUID().toString().take(6)}",
                    title = "${series.title} (${episode.codeLabel})",
                    subtitle = episode.title,
                    mediaType = DownloadMediaType.SERIES_EPISODE,
                    status = DownloadStatus.QUEUED,
                    createdAtMs = System.currentTimeMillis(),
                    seriesPayload = series,
                    episodePayload = episode,
                    preferredSourceUrl = preferredSourceUrl
                )
                val updated = current + newItem
                itemsState.value = updated
                persistQueueLocked(updated)
                workSignal.trySend(Unit)
                newItem
            }
        }
    }

    override suspend fun enqueueSeasonDownloads(
        series: VodSeries,
        episodes: List<SeriesEpisode>
    ): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            ensureRestored()
            queueMutex.withLock {
                val current = itemsState.value
                val pendingCount = current.count { it.isPendingOrActive }
                val remainingSlots = (DownloadItem.MAX_QUEUE_SIZE - pendingCount).coerceAtLeast(0)
                if (remainingSlots == 0) {
                    throw IllegalStateException("Download-Warteschlange voll (max. ${DownloadItem.MAX_QUEUE_SIZE} Dateien)")
                }
                val existingIds = current
                    .filter { it.isPendingOrActive && it.episodePayload != null }
                    .mapNotNull { it.episodePayload?.id }
                    .toHashSet()

                val toAdd = ArrayList<DownloadItem>()
                val now = System.currentTimeMillis()
                for ((idx, ep) in episodes.withIndex()) {
                    if (toAdd.size >= remainingSlots) break
                    if (!existingIds.add(ep.id)) continue
                    toAdd.add(
                        DownloadItem(
                            id = "dl_ep_${ep.id}_${UUID.randomUUID().toString().take(6)}",
                            title = "${series.title} (${ep.codeLabel})",
                            subtitle = ep.title,
                            mediaType = DownloadMediaType.SERIES_EPISODE,
                            status = DownloadStatus.QUEUED,
                            createdAtMs = now + idx,
                            seriesPayload = series,
                            episodePayload = ep
                        )
                    )
                }
                if (toAdd.isNotEmpty()) {
                    val updated = current + toAdd
                    itemsState.value = updated
                    persistQueueLocked(updated)
                    workSignal.trySend(Unit)
                }
                toAdd.size
            }
        }
    }

    override suspend fun toggleLiveRecording(stream: PlayableStream): Result<Boolean> =
        withContext(ioDispatcher) {
            runCatching {
                ensureRestored()
                val existingJob = activeRecordingJob
                if (existingJob != null && existingJob.isActive) {
                    stopLiveRecordingInternal()
                    return@runCatching false
                }

                if (stream.isRadio) {
                    startRadioRecordingLocked(stream)
                    return@runCatching true
                }

                val safeTitle = sanitizeFileName(stream.title.ifBlank { "LiveTV" })
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val fileName = "${safeTitle}_$stamp.mp4"
                val tempCaptureFile = File(
                    appContext.cacheDir,
                    "kool_live_${UUID.randomUUID().toString().take(8)}.tmp"
                )
                val tempSink = OutputSink(
                    uriString = Uri.fromFile(tempCaptureFile).toString(),
                    stream = BufferedOutputStream(FileOutputStream(tempCaptureFile), 64 * 1024),
                    deleteAction = { runCatching { if (tempCaptureFile.exists()) tempCaptureFile.delete() } }
                )
                val itemId = "rec_${stream.id}_${UUID.randomUUID().toString().take(6)}"
                val recItem = DownloadItem(
                    id = itemId,
                    title = stream.title,
                    subtitle = "LiveTV-Aufnahme (MP4) • ${stream.subtitle}",
                    mediaType = DownloadMediaType.LIVE_RECORDING,
                    status = DownloadStatus.RECORDING,
                    progress = -1f,
                    localUriString = "",
                    fileName = fileName,
                    createdAtMs = System.currentTimeMillis()
                )

                queueMutex.withLock {
                    val updated = listOf(recItem) + itemsState.value
                    itemsState.value = updated
                    persistQueueLocked(updated)
                }

                activeRecordingIdState.value = itemId
                recordingElapsedState.value = 0L

                val job = scope.launch {
                    val tickerJob = launch {
                        while (isActive) {
                            delay(1_000L)
                            recordingElapsedState.update { it + 1L }
                        }
                    }
                    var capturedBytes = 0L
                    var recError: String? = null
                    try {
                        capturedBytes = recordStreamToSink(
                            stream = stream,
                            sink = tempSink,
                            onBytesUpdated = { bytes ->
                                capturedBytes = bytes
                                updateItemInMemory(itemId) {
                                    it.copy(bytesDownloaded = bytes)
                                }
                            }
                        )
                    } catch (_: CancellationException) {
                        // Clean stop triggered by user clicking REC again
                    } catch (e: Throwable) {
                        recError = e.localizedMessage ?: "Aufnahmefehler"
                    } finally {
                        withContext(NonCancellable) {
                            tickerJob.cancel()
                            runCatching { tempSink.close() }

                            var finalUriString = ""
                            var finalBytes = 0L
                            var finalSink: OutputSink? = null

                            if (capturedBytes > 0L && tempCaptureFile.exists() && tempCaptureFile.length() > 0L) {
                                try {
                                    finalSink = createOutputSink(
                                        fileName = fileName,
                                        mimeType = "video/mp4",
                                        subfolder = "KoolTV_Recordings"
                                    )
                                    finalBytes = finalSink.writeWithStream { out ->
                                        TsToMp4Remuxer.remuxAndCopyToStream(
                                            tempCaptureFile = tempCaptureFile,
                                            cacheDir = appContext.cacheDir,
                                            targetOutputStream = out
                                        )
                                    }
                                    runCatching { finalSink.close() }
                                    if (finalBytes > 0L) {
                                        finalUriString = finalSink.uriString
                                    } else {
                                        finalSink.delete()
                                    }
                                } catch (e: Throwable) {
                                    runCatching { finalSink?.close() }
                                    finalSink?.delete()
                                    if (recError == null) {
                                        recError = e.localizedMessage ?: "MP4-Finalisierung fehlgeschlagen"
                                    }
                                }
                            }

                            runCatching { if (tempCaptureFile.exists()) tempCaptureFile.delete() }

                            val finalStatus = when {
                                finalBytes > 0L -> DownloadStatus.COMPLETED
                                recError != null -> DownloadStatus.FAILED
                                else -> DownloadStatus.CANCELLED
                            }
                            updateAndPersistItem(itemId) {
                                it.copy(
                                    status = finalStatus,
                                    progress = if (finalStatus == DownloadStatus.COMPLETED) 1f else 0f,
                                    bytesDownloaded = finalBytes,
                                    totalBytes = finalBytes,
                                    localUriString = finalUriString,
                                    fileName = fileName,
                                    errorMessage = if (finalStatus == DownloadStatus.FAILED) recError else null
                                )
                            }
                            if (activeRecordingIdState.value == itemId) {
                                activeRecordingIdState.value = null
                                recordingElapsedState.value = 0L
                            }
                        }
                    }
                }
                activeRecordingJob = job
                true
            }
        }

    override suspend fun stopLiveRecording(): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            stopLiveRecordingInternal()
        }
    }

    private suspend fun startRadioRecordingLocked(stream: PlayableStream) {
        val itemId = "rec_radio_${stream.id}_${UUID.randomUUID().toString().take(6)}"
        val recItem = DownloadItem(
            id = itemId,
            title = stream.title,
            subtitle = "Radio-Aufnahme startet… • ${RadioStreamRecorder.getDisplayRadioFolderPath()}",
            mediaType = DownloadMediaType.RADIO_RECORDING,
            status = DownloadStatus.RECORDING,
            progress = -1f,
            localUriString = "",
            fileName = "",
            createdAtMs = System.currentTimeMillis()
        )
        queueMutex.withLock {
            val updated = listOf(recItem) + itemsState.value
            itemsState.value = updated
            persistQueueLocked(updated)
        }

        isRadioRecordingRunning = true
        activeRecordingIdState.value = itemId
        recordingElapsedState.value = 0L
        activeRadioRecordingInfoState.value = "Verbinde…"

        val job = scope.launch {
            val tickerJob = launch {
                while (isActive) {
                    delay(1_000L)
                    recordingElapsedState.update { it + 1L }
                }
            }
            try {
                val result = RadioStreamRecorder.recordRadioStream(
                    context = appContext,
                    stationName = stream.title.ifBlank { "Radio" },
                    streamUrl = stream.streamUrl,
                    hintCodec = stream.radioCodecHint,
                    hintBitrateKbps = stream.radioBitrateKbps,
                    isRecordingActive = { isRadioRecordingRunning }
                ) { progress ->
                    val fmtText = progress.format.qualityDescription()
                    val durText = formatRecordingClock(progress.durationSeconds)
                    val sizeText = formatRecordingBytes(progress.totalBytes)
                    activeRadioRecordingInfoState.value = "$fmtText • $durText • $sizeText"
                    if (!progress.currentSongTitle.isNullOrBlank()) {
                        activeRadioSongTitleState.value = progress.currentSongTitle
                    }
                    updateItemInMemory(itemId) { existing ->
                        existing.copy(
                            subtitle = buildString {
                                append("$fmtText • $sizeText • $durText")
                                if (!progress.currentSongTitle.isNullOrBlank()) {
                                    append(" • 🎵 ${progress.currentSongTitle}")
                                }
                            },
                            bytesDownloaded = progress.totalBytes,
                            fileName = progress.fileName.ifBlank { existing.fileName },
                            localUriString = progress.localUriString.ifBlank { existing.localUriString }
                        )
                    }
                }

                withContext(NonCancellable) {
                    when (result) {
                        is RadioStreamRecorder.RadioRecordingResult.Success -> {
                            val fmtText = result.format.qualityDescription()
                            val durText = formatRecordingClock(result.durationSeconds)
                            val sizeText = formatRecordingBytes(result.totalBytes)
                            updateAndPersistItem(itemId) { existing ->
                                existing.copy(
                                    status = DownloadStatus.COMPLETED,
                                    progress = 1f,
                                    bytesDownloaded = result.totalBytes,
                                    totalBytes = result.totalBytes,
                                    localUriString = result.localUriString,
                                    fileName = result.fileName,
                                    subtitle = "$fmtText • $sizeText • $durText • ${RadioStreamRecorder.getDisplayRadioFolderPath()}",
                                    errorMessage = null
                                )
                            }
                        }
                        is RadioStreamRecorder.RadioRecordingResult.Error -> {
                            updateAndPersistItem(itemId) { existing ->
                                existing.copy(
                                    status = DownloadStatus.FAILED,
                                    progress = 0f,
                                    errorMessage = result.message
                                )
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Clean stop via stopLiveRecordingInternal
            } catch (e: Throwable) {
                withContext(NonCancellable) {
                    updateAndPersistItem(itemId) { existing ->
                        existing.copy(
                            status = DownloadStatus.FAILED,
                            progress = 0f,
                            errorMessage = e.localizedMessage ?: "Radio-Aufnahmefehler"
                        )
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    tickerJob.cancel()
                    isRadioRecordingRunning = false
                    activeRadioRecordingInfoState.value = null
                    if (activeRecordingIdState.value == itemId) {
                        activeRecordingIdState.value = null
                        recordingElapsedState.value = 0L
                    }
                }
            }
        }
        activeRecordingJob = job
    }

    private fun formatRecordingClock(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun formatRecordingBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.GERMAN, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.GERMAN, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.GERMAN, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    private suspend fun stopLiveRecordingInternal() {
        isRadioRecordingRunning = false
        val job = activeRecordingJob
        activeRecordingJob = null
        job?.cancelAndJoin()
        activeRecordingIdState.value = null
        recordingElapsedState.value = 0L
        activeRadioRecordingInfoState.value = null
    }

    override suspend fun cancelOrRemoveDownload(id: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                ensureRestored()
                if (activeRecordingIdState.value == id) {
                    stopLiveRecordingInternal()
                    return@runCatching
                }
                val isCurrentlyActive = activeDownloadItemId == id
                if (isCurrentlyActive) {
                    activeDownloadJob?.cancelAndJoin()
                }
                val removedItem = queueMutex.withLock {
                    val target = itemsState.value.firstOrNull { it.id == id }
                    val updated = itemsState.value.filterNot { it.id == id }
                    itemsState.value = updated
                    persistQueueLocked(updated)
                    target
                }
                if (removedItem != null && removedItem.localUriString.isNotBlank()) {
                    deleteOutputTarget(removedItem.localUriString)
                }
                Unit
            }
        }

    override suspend fun retryDownload(id: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                ensureRestored()
                queueMutex.withLock {
                    val current = itemsState.value
                    val pendingCount = current.count { it.isPendingOrActive }
                    if (pendingCount >= DownloadItem.MAX_QUEUE_SIZE) {
                        throw IllegalStateException("Download-Warteschlange voll (max. ${DownloadItem.MAX_QUEUE_SIZE} Dateien)")
                    }
                    val updated = current.map { item ->
                        if (item.id == id && (item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELLED)) {
                            item.copy(
                                status = DownloadStatus.QUEUED,
                                progress = 0f,
                                bytesDownloaded = 0L,
                                totalBytes = -1L,
                                errorMessage = null
                            )
                        } else {
                            item
                        }
                    }
                    itemsState.value = updated
                    persistQueueLocked(updated)
                }
                workSignal.trySend(Unit)
                Unit
            }
        }

    override suspend fun clearCompletedDownloads(): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                ensureRestored()
                queueMutex.withLock {
                    val updated = itemsState.value.filterNot {
                        it.status == DownloadStatus.COMPLETED ||
                            it.status == DownloadStatus.FAILED ||
                            it.status == DownloadStatus.CANCELLED
                    }
                    itemsState.value = updated
                    persistQueueLocked(updated)
                }
                Unit
            }
        }

    private fun startSequentialWorker() {
        scope.launch {
            while (isActive) {
                val nextItem = queueMutex.withLock {
                    itemsState.value.firstOrNull { it.status == DownloadStatus.QUEUED }
                }
                if (nextItem == null) {
                    workSignal.receive()
                    continue
                }

                updateAndPersistItem(nextItem.id) {
                    it.copy(
                        status = DownloadStatus.DOWNLOADING,
                        progress = 0f,
                        bytesDownloaded = 0L,
                        errorMessage = null
                    )
                }

                val downloadJob = scope.launch {
                    executeSequentialDownloadItem(nextItem)
                }
                activeDownloadItemId = nextItem.id
                activeDownloadJob = downloadJob
                downloadJob.join()
                activeDownloadItemId = null
                activeDownloadJob = null
            }
        }
    }

    private suspend fun executeSequentialDownloadItem(item: DownloadItem) {
        var sink: OutputSink? = null
        var bytesWritten = 0L
        try {
            val resolvedStream = when (item.mediaType) {
                DownloadMediaType.MOVIE -> {
                    val movie = item.moviePayload ?: throw IOException("Filmdaten fehlen")
                    tvRepository.resolveMovieStream(movie, item.preferredSourceUrl).getOrThrow()
                }
                DownloadMediaType.SERIES_EPISODE -> {
                    val series = item.seriesPayload ?: throw IOException("Seriendaten fehlen")
                    val ep = item.episodePayload ?: throw IOException("Episodendaten fehlen")
                    tvRepository.resolveEpisodeStream(
                        series = series,
                        season = ep.seasonNumber,
                        episode = ep.episodeNumber,
                        episodeTitle = ep.title,
                        preferredSourceUrl = item.preferredSourceUrl
                    ).getOrThrow()
                }
                DownloadMediaType.LIVE_RECORDING,
                DownloadMediaType.RADIO_RECORDING -> throw IOException("Live-/Radio-Aufnahme nicht in VOD-Queue")
            }

            val isHls = resolvedStream.mimeType == com.example.data.remote.StreamValidator.HLS_MIME_TYPE ||
                isHlsUrlOrHeader(resolvedStream.streamUrl, resolvedStream.headers)
            val isTsSource = resolvedStream.streamUrl.substringBefore('?').endsWith(".ts", ignoreCase = true) ||
                resolvedStream.mimeType.equals("video/mp2t", ignoreCase = true)
            val needsRemuxToMp4 = isHls || isTsSource
            val extension = if (needsRemuxToMp4) "mp4" else guessVideoExtension(resolvedStream.streamUrl)
            val mimeType = when (extension) {
                "mkv" -> "video/x-matroska"
                else -> "video/mp4"
            }
            val safeName = sanitizeFileName(item.title) + ".$extension"
            sink = createOutputSink(
                fileName = safeName,
                mimeType = mimeType,
                subfolder = "KoolTV_Downloads"
            )
            updateItemInMemory(item.id) {
                it.copy(localUriString = sink.uriString, fileName = safeName)
            }

            var lastUiUpdateMs = 0L
            if (needsRemuxToMp4) {
                val tempCaptureFile = File(
                    appContext.cacheDir,
                    "kool_dl_${UUID.randomUUID().toString().take(8)}.tmp"
                )
                val tempSink = OutputSink(
                    uriString = Uri.fromFile(tempCaptureFile).toString(),
                    stream = BufferedOutputStream(FileOutputStream(tempCaptureFile), 64 * 1024),
                    deleteAction = { runCatching { if (tempCaptureFile.exists()) tempCaptureFile.delete() } }
                )
                try {
                    if (isHls) {
                        downloadHlsVod(
                            stream = resolvedStream,
                            sink = tempSink,
                            onProgress = { progress, bytes ->
                                val now = System.currentTimeMillis()
                                if (now - lastUiUpdateMs >= 250L || progress >= 1f) {
                                    lastUiUpdateMs = now
                                    updateItemInMemory(item.id) {
                                        it.copy(
                                            progress = (progress * 0.95f).coerceIn(0f, 0.95f),
                                            bytesDownloaded = bytes
                                        )
                                    }
                                }
                            }
                        )
                    } else {
                        downloadProgressiveVod(
                            stream = resolvedStream,
                            sink = tempSink,
                            allowInlineRemux = false,
                            onProgress = { progress, bytes, total ->
                                val now = System.currentTimeMillis()
                                if (now - lastUiUpdateMs >= 250L || (total > 0 && bytes >= total)) {
                                    lastUiUpdateMs = now
                                    updateItemInMemory(item.id) {
                                        it.copy(
                                            progress = if (progress >= 0f) (progress * 0.95f).coerceIn(0f, 0.95f) else progress,
                                            bytesDownloaded = bytes,
                                            totalBytes = total
                                        )
                                    }
                                }
                            }
                        )
                    }
                    runCatching { tempSink.close() }
                    bytesWritten = sink.writeWithStream { out ->
                        TsToMp4Remuxer.remuxAndCopyToStream(
                            tempCaptureFile = tempCaptureFile,
                            cacheDir = appContext.cacheDir,
                            targetOutputStream = out
                        )
                    }
                    if (bytesWritten <= 0L) {
                        throw IOException("MP4-Konvertierung fehlgeschlagen")
                    }
                } finally {
                    runCatching { tempSink.close() }
                    runCatching { if (tempCaptureFile.exists()) tempCaptureFile.delete() }
                }
            } else {
                bytesWritten = downloadProgressiveVod(
                    stream = resolvedStream,
                    sink = sink,
                    onProgress = { progress, bytes, total ->
                        bytesWritten = bytes
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdateMs >= 250L || (total > 0 && bytes >= total)) {
                            lastUiUpdateMs = now
                            updateItemInMemory(item.id) {
                                it.copy(
                                    progress = progress,
                                    bytesDownloaded = bytes,
                                    totalBytes = total
                                )
                            }
                        }
                    }
                )
            }

            withContext(NonCancellable) {
                runCatching { sink.close() }
                updateAndPersistItem(item.id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        progress = 1f,
                        bytesDownloaded = bytesWritten,
                        totalBytes = bytesWritten,
                        localUriString = sink.uriString,
                        fileName = safeName,
                        errorMessage = null
                    )
                }
            }
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                runCatching { sink?.close() }
                sink?.delete()
                updateAndPersistItem(item.id) {
                    it.copy(
                        status = DownloadStatus.CANCELLED,
                        progress = 0f,
                        bytesDownloaded = 0L,
                        localUriString = ""
                    )
                }
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                runCatching { sink?.close() }
                sink?.delete()
                updateAndPersistItem(item.id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        progress = 0f,
                        bytesDownloaded = 0L,
                        localUriString = "",
                        errorMessage = e.localizedMessage ?: "Download fehlgeschlagen"
                    )
                }
            }
        }
    }

    private suspend fun downloadProgressiveVod(
        stream: PlayableStream,
        sink: OutputSink,
        allowInlineRemux: Boolean = true,
        onProgress: (Float, Long, Long) -> Unit
    ): Long {
        val req = buildRequest(stream.streamUrl, stream.headers)
        val ctx = currentCoroutineContext()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} beim Herunterladen")
            }
            val body = resp.body ?: throw IOException("Leere Server-Antwort")
            val contentType = resp.header("Content-Type").orEmpty()
            val isUnexpectedHls = contentType.contains("mpegurl", ignoreCase = true)
            val isUnexpectedTs = contentType.contains("mp2t", ignoreCase = true)
            if (isUnexpectedHls) {
                val text = body.string()
                if (!allowInlineRemux) {
                    return downloadHlsTextToSink(stream.streamUrl, text, stream.headers, sink) { p, b ->
                        onProgress(p, b, -1L)
                    }
                }
                val tempFile = File(appContext.cacheDir, "kool_hls_${UUID.randomUUID().toString().take(8)}.tmp")
                val tempSink = OutputSink(
                    uriString = Uri.fromFile(tempFile).toString(),
                    stream = BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024),
                    deleteAction = { runCatching { if (tempFile.exists()) tempFile.delete() } }
                )
                return try {
                    downloadHlsTextToSink(stream.streamUrl, text, stream.headers, tempSink) { p, b ->
                        onProgress((p * 0.95f).coerceIn(0f, 0.95f), b, -1L)
                    }
                    runCatching { tempSink.close() }
                    sink.writeWithStream { out ->
                        TsToMp4Remuxer.remuxAndCopyToStream(
                            tempCaptureFile = tempFile,
                            cacheDir = appContext.cacheDir,
                            targetOutputStream = out
                        )
                    }
                } finally {
                    runCatching { tempSink.close() }
                    runCatching { if (tempFile.exists()) tempFile.delete() }
                }
            }
            if (isUnexpectedTs && allowInlineRemux) {
                val totalBytes = body.contentLength()
                val tempFile = File(appContext.cacheDir, "kool_ts_${UUID.randomUUID().toString().take(8)}.tmp")
                var copied = 0L
                val buf = ByteArray(64 * 1024)
                return try {
                    BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024).use { tempOut ->
                        body.byteStream().use { input ->
                            while (true) {
                                ctx.ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                tempOut.write(buf, 0, read)
                                copied += read
                                val pct = if (totalBytes > 0L) ((copied.toFloat() / totalBytes.toFloat()) * 0.95f).coerceIn(0f, 0.95f) else -1f
                                onProgress(pct, copied, totalBytes)
                            }
                        }
                        tempOut.flush()
                    }
                    if (copied <= 0L) throw IOException("Keine Mediendaten empfangen")
                    sink.writeWithStream { out ->
                        TsToMp4Remuxer.remuxAndCopyToStream(
                            tempCaptureFile = tempFile,
                            cacheDir = appContext.cacheDir,
                            targetOutputStream = out
                        )
                    }
                } finally {
                    runCatching { if (tempFile.exists()) tempFile.delete() }
                }
            }
            val totalBytes = body.contentLength()
            var copied = 0L
            val buf = ByteArray(64 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    ctx.ensureActive()
                    val read = input.read(buf)
                    if (read <= 0) break
                    sink.write(buf, 0, read)
                    copied += read
                    val pct = if (totalBytes > 0L) (copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
                    onProgress(pct, copied, totalBytes)
                }
            }
            if (copied <= 0L) throw IOException("Keine Mediendaten empfangen")
            return copied
        }
    }

    private suspend fun downloadHlsVod(
        stream: PlayableStream,
        sink: OutputSink,
        onProgress: (Float, Long) -> Unit
    ): Long {
        val playlistText = fetchText(stream.streamUrl, stream.headers)
        return downloadHlsTextToSink(stream.streamUrl, playlistText, stream.headers, sink, onProgress)
    }

    private suspend fun downloadHlsTextToSink(
        playlistUrl: String,
        initialText: String,
        headers: Map<String, String>,
        sink: OutputSink,
        onProgress: (Float, Long) -> Unit
    ): Long {
        val (mediaPlaylistUrl, mediaText) = resolveMediaPlaylist(playlistUrl, initialText, headers)
        val segments = parseSegmentUrls(mediaPlaylistUrl, mediaText)
        if (segments.isEmpty()) throw IOException("Keine HLS-Segmente gefunden")

        var totalBytes = 0L
        val ctx = currentCoroutineContext()
        for ((index, segUrl) in segments.withIndex()) {
            ctx.ensureActive()
            val req = buildRequest(segUrl, headers)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Segment HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (bytes.isNotEmpty()) {
                    sink.write(bytes, 0, bytes.size)
                    totalBytes += bytes.size
                }
            }
            onProgress((index + 1).toFloat() / segments.size.toFloat(), totalBytes)
        }
        return totalBytes
    }

    private suspend fun recordStreamToSink(
        stream: PlayableStream,
        sink: OutputSink,
        onBytesUpdated: (Long) -> Unit
    ): Long {
        val ctx = currentCoroutineContext()
        val initialIsHls = isHlsUrlOrHeader(stream.streamUrl, stream.headers)
        if (initialIsHls) {
            return recordLiveHlsLoop(stream, sink, onBytesUpdated)
        }

        val req = buildRequest(stream.streamUrl, stream.headers)
        val call = httpClient.newCall(req)
        val cancelRegistration = ctx[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { call.cancel() }
            }
        }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Live-Aufnahme HTTP ${resp.code}")
                }
                val contentType = resp.header("Content-Type").orEmpty()
                val body = resp.body ?: throw IOException("Leerer Live-Stream")
                if (contentType.contains("mpegurl", ignoreCase = true)) {
                    val text = body.string()
                    return recordLiveHlsLoop(stream, sink, onBytesUpdated, initialPlaylistText = text)
                }
                var totalBytes = 0L
                val buf = ByteArray(32 * 1024)
                var lastNotifyMs = 0L
                body.byteStream().use { input ->
                    while (ctx.isActive) {
                        val read = try {
                            input.read(buf)
                        } catch (io: IOException) {
                            if (!ctx.isActive) break else throw io
                        }
                        if (read <= 0) break
                        sink.write(buf, 0, read)
                        totalBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastNotifyMs >= 500L) {
                            lastNotifyMs = now
                            onBytesUpdated(totalBytes)
                        }
                    }
                }
                onBytesUpdated(totalBytes)
                return totalBytes
            }
        } finally {
            cancelRegistration?.dispose()
        }
    }

    private suspend fun recordLiveHlsLoop(
        stream: PlayableStream,
        sink: OutputSink,
        onBytesUpdated: (Long) -> Unit,
        initialPlaylistText: String? = null
    ): Long {
        val ctx = currentCoroutineContext()
        val firstText = initialPlaylistText ?: fetchText(stream.streamUrl, stream.headers)
        val (mediaPlaylistUrl, firstMediaText) = resolveMediaPlaylist(stream.streamUrl, firstText, stream.headers)
        val seenSegments = LinkedHashSet<String>()
        var currentMediaText = firstMediaText
        var totalBytes = 0L

        while (ctx.isActive) {
            val segments = parseSegmentUrls(mediaPlaylistUrl, currentMediaText)
            for (segUrl in segments) {
                if (!ctx.isActive) break
                if (!seenSegments.add(segUrl)) continue
                if (seenSegments.size > 512) {
                    val first = seenSegments.firstOrNull()
                    if (first != null) seenSegments.remove(first)
                }
                runCatching {
                    httpClient.newCall(buildRequest(segUrl, stream.headers)).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = resp.body?.bytes() ?: ByteArray(0)
                            if (bytes.isNotEmpty()) {
                                sink.write(bytes, 0, bytes.size)
                                totalBytes += bytes.size
                                onBytesUpdated(totalBytes)
                            }
                        }
                    }
                }
            }
            if (currentMediaText.contains("#EXT-X-ENDLIST")) break
            val targetSec = parseTargetDurationSec(currentMediaText)
            delay(((targetSec * 500L)).coerceIn(1_200L, 3_000L))
            if (!ctx.isActive) break
            currentMediaText = fetchText(mediaPlaylistUrl, stream.headers)
        }
        return totalBytes
    }

    private suspend fun resolveMediaPlaylist(
        url: String,
        playlistText: String,
        headers: Map<String, String>
    ): Pair<String, String> {
        if (!playlistText.contains("#EXT-X-STREAM-INF")) {
            return url to playlistText
        }
        var bestBandwidth = -1L
        var bestVariantLine: String? = null
        var pendingBandwidth = 0L
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val match = Regex("BANDWIDTH=(\\d+)").find(line)
                pendingBandwidth = match?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (pendingBandwidth >= bestBandwidth) {
                    bestBandwidth = pendingBandwidth
                    bestVariantLine = line
                }
                pendingBandwidth = 0L
            }
        }
        val chosen = bestVariantLine ?: return url to playlistText
        val resolvedUrl = resolveRelativeUrl(url, chosen)
        val mediaText = fetchText(resolvedUrl, headers)
        return resolvedUrl to mediaText
    }

    private fun parseSegmentUrls(baseUrl: String, mediaPlaylist: String): List<String> {
        val result = mutableListOf<String>()
        for (rawLine in mediaPlaylist.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            result.add(resolveRelativeUrl(baseUrl, line))
        }
        return result
    }

    private fun parseTargetDurationSec(playlist: String): Long {
        val match = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(playlist)
        return match?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 4L
    }

    private fun resolveRelativeUrl(baseUrl: String, reference: String): String {
        if (reference.startsWith("http://", true) || reference.startsWith("https://", true)) {
            return reference
        }
        return runCatching { URI(baseUrl).resolve(reference).toString() }.getOrDefault(reference)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): String {
        currentCoroutineContext().ensureActive()
        httpClient.newCall(buildRequest(url, headers)).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request {
        val builder = Request.Builder().url(url)
        var hasUa = false
        for ((k, v) in headers) {
            if (k.equals("user-agent", ignoreCase = true)) hasUa = true
            builder.header(k, v)
        }
        if (!hasUa) {
            builder.header("User-Agent", "MediaHubMX/2")
        }
        return builder.build()
    }

    private suspend fun createOutputSink(
        fileName: String,
        mimeType: String,
        subfolder: String
    ): OutputSink {
        val savedTreeUri = runCatching { tvRepository.storageCacheTreeUri.first() }.getOrNull()
        if (!savedTreeUri.isNullOrBlank() &&
            NexusMediaCacheManager.hasPersistedStoragePermission(appContext, savedTreeUri)
        ) {
            val treeUri = Uri.parse(savedTreeUri)
            val createdUri = runCatching {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(appContext.contentResolver, parentUri, mimeType, fileName)
            }.getOrNull()
            if (createdUri != null) {
                val os = runCatching { appContext.contentResolver.openOutputStream(createdUri, "w") }.getOrNull()
                if (os != null) {
                    return OutputSink(
                        uriString = createdUri.toString(),
                        stream = BufferedOutputStream(os, 64 * 1024),
                        deleteAction = {
                            runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, createdUri) }
                        }
                    )
                }
            }
        }

        val rootDir = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir
        val targetDir = File(rootDir, subfolder).apply { mkdirs() }
        val file = File(targetDir, fileName)
        return OutputSink(
            uriString = Uri.fromFile(file).toString(),
            stream = BufferedOutputStream(FileOutputStream(file), 64 * 1024),
            deleteAction = {
                runCatching { if (file.exists()) file.delete() }
            }
        )
    }

    private fun deleteOutputTarget(uriString: String) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        when (uri.scheme?.lowercase(Locale.US)) {
            "file" -> {
                val path = uri.path ?: return
                runCatching { File(path).delete() }
            }
            "content" -> {
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
            }
        }
    }

    private fun isHlsUrlOrHeader(url: String, headers: Map<String, String>): Boolean {
        val clean = url.substringBefore('?').lowercase(Locale.US)
        if (clean.endsWith(".m3u8") || url.contains("m3u8", ignoreCase = true)) return true
        if (url.contains("vixcloud.", ignoreCase = true) && clean.contains("/playlist/")) return true
        return headers.values.any { it.contains("mpegurl", ignoreCase = true) }
    }

    private fun guessVideoExtension(url: String): String {
        val clean = url.substringBefore('?').lowercase(Locale.US)
        return when {
            clean.endsWith(".mkv") -> "mkv"
            else -> "mp4"
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(72)
            .ifBlank { "kool_media" }
    }

    private fun updateItemInMemory(id: String, transform: (DownloadItem) -> DownloadItem) {
        itemsState.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    private suspend fun updateAndPersistItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        queueMutex.withLock {
            val updated = itemsState.value.map { if (it.id == id) transform(it) else it }
            itemsState.value = updated
            persistQueueLocked(updated)
        }
    }

    private suspend fun persistQueueLocked(items: List<DownloadItem>) {
        val jsonStr = serializeItems(items)
        appContext.koolDownloadsDataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_ITEMS] = jsonStr
        }
    }

    private class OutputSink(
        val uriString: String,
        private val stream: OutputStream,
        private val deleteAction: () -> Unit
    ) {
        fun write(buf: ByteArray, off: Int, len: Int) {
            stream.write(buf, off, len)
        }

        fun <T> writeWithStream(block: (OutputStream) -> T): T {
            return block(stream)
        }

        fun close() {
            stream.flush()
            stream.close()
        }

        fun delete() {
            deleteAction()
        }
    }

    companion object {
        private val KEY_DOWNLOAD_ITEMS = stringPreferencesKey("download_items_json")

        internal fun serializeItems(items: List<DownloadItem>): String {
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("subtitle", item.subtitle)
                        put("mediaType", item.mediaType.name)
                        put("status", item.status.name)
                        put("progress", item.progress.toDouble())
                        put("bytesDownloaded", item.bytesDownloaded)
                        put("totalBytes", item.totalBytes)
                        put("localUriString", item.localUriString)
                        put("fileName", item.fileName)
                        put("createdAtMs", item.createdAtMs)
                        item.errorMessage?.let { put("errorMessage", it) }
                        item.preferredSourceUrl?.let { put("preferredSourceUrl", it) }
                        item.moviePayload?.let { put("movie", serializeMovie(it)) }
                        item.seriesPayload?.let { put("series", serializeSeries(it)) }
                        item.episodePayload?.let { put("episode", serializeEpisode(it)) }
                    }
                )
            }
            return arr.toString()
        }

        internal fun deserializeItems(raw: String): List<DownloadItem> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val type = runCatching {
                            DownloadMediaType.valueOf(obj.optString("mediaType"))
                        }.getOrNull() ?: continue
                        val status = runCatching {
                            DownloadStatus.valueOf(obj.optString("status"))
                        }.getOrNull() ?: continue
                        add(
                            DownloadItem(
                                id = obj.optString("id"),
                                title = obj.optString("title"),
                                subtitle = obj.optString("subtitle"),
                                mediaType = type,
                                status = status,
                                progress = obj.optDouble("progress", 0.0).toFloat(),
                                bytesDownloaded = obj.optLong("bytesDownloaded", 0L),
                                totalBytes = obj.optLong("totalBytes", -1L),
                                localUriString = obj.optString("localUriString", ""),
                                fileName = obj.optString("fileName", ""),
                                createdAtMs = obj.optLong("createdAtMs", 0L),
                                errorMessage = obj.optString("errorMessage", "").ifBlank { null },
                                moviePayload = obj.optJSONObject("movie")?.let(::deserializeMovie),
                                seriesPayload = obj.optJSONObject("series")?.let(::deserializeSeries),
                                episodePayload = obj.optJSONObject("episode")?.let(::deserializeEpisode),
                                preferredSourceUrl = obj.optString("preferredSourceUrl", "").ifBlank { null }
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun serializeMovie(m: VodMovie): JSONObject = JSONObject().apply {
            put("id", m.id)
            put("title", m.title)
            put("originalTitle", m.originalTitle)
            put("releaseDate", m.releaseDate)
            put("releaseYear", m.releaseYear)
            put("accentColorHex", m.accentColorHex)
            put("ids", JSONObject(m.ids))
        }

        private fun deserializeMovie(o: JSONObject): VodMovie {
            val idsObj = o.optJSONObject("ids")
            val ids = linkedMapOf<String, String>()
            idsObj?.keys()?.forEach { k -> ids[k] = idsObj.optString(k) }
            return VodMovie(
                id = o.optString("id"),
                ids = ids,
                title = o.optString("title"),
                originalTitle = o.optString("originalTitle"),
                releaseDate = o.optString("releaseDate"),
                releaseYear = o.optInt("releaseYear", 0),
                runtimeMinutes = 0,
                rating = "",
                genres = emptyList(),
                description = "",
                posterUrl = "",
                backdropUrl = "",
                director = "",
                cast = "",
                accentColorHex = o.optLong("accentColorHex", 0xFF00E5FFL)
            )
        }

        private fun serializeSeries(s: VodSeries): JSONObject = JSONObject().apply {
            put("id", s.id)
            put("title", s.title)
            put("originalTitle", s.originalTitle)
            put("releaseDate", s.releaseDate)
            put("accentColorHex", s.accentColorHex)
            put("ids", JSONObject(s.ids))
        }

        private fun deserializeSeries(o: JSONObject): VodSeries {
            val idsObj = o.optJSONObject("ids")
            val ids = linkedMapOf<String, String>()
            idsObj?.keys()?.forEach { k -> ids[k] = idsObj.optString(k) }
            return VodSeries(
                id = o.optString("id"),
                ids = ids,
                title = o.optString("title"),
                originalTitle = o.optString("originalTitle"),
                releaseDate = o.optString("releaseDate"),
                rating = "",
                genres = emptyList(),
                description = "",
                posterUrl = "",
                backdropUrl = "",
                accentColorHex = o.optLong("accentColorHex", 0xFF00E5FFL)
            )
        }

        private fun serializeEpisode(ep: SeriesEpisode): JSONObject = JSONObject().apply {
            put("id", ep.id)
            put("seriesId", ep.seriesId)
            put("seasonNumber", ep.seasonNumber)
            put("episodeNumber", ep.episodeNumber)
            put("title", ep.title)
            put("releaseDate", ep.releaseDate)
            put("posterUrl", ep.posterUrl)
        }

        private fun deserializeEpisode(o: JSONObject): SeriesEpisode = SeriesEpisode(
            id = o.optString("id"),
            seriesId = o.optString("seriesId"),
            seasonNumber = o.optInt("seasonNumber", 1),
            episodeNumber = o.optInt("episodeNumber", 1),
            title = o.optString("title"),
            releaseDate = o.optString("releaseDate"),
            posterUrl = o.optString("posterUrl")
        )
    }
}
