package com.example.iptv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.iptv.IptvActivity
import com.example.iptv.data.local.AppDatabase
import com.example.iptv.data.model.RecordingItem
import com.example.iptv.data.model.RecordingStatus
import com.example.iptv.data.parser.MacPortalClient
import com.example.iptv.data.storage.DownloadStorageHelper
import com.example.iptv.data.storage.StreamRecorderHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Dedicated Foreground Service (dataSync) for IPTV VOD Movie & Series Downloads.
 * Keeps downloads running reliably when the user minimizes the app, switches apps,
 * turns off the screen, or returns to KoolTV MeGa6.
 *
 * Includes:
 * - Android 14/15/16 compliant foregroundServiceType="dataSync" + onTimeout() handling
 * - PARTIAL_WAKE_LOCK & WifiLock while active
 * - Live progress notification with Cancel action
 * - Automatic HTTP Range resume & transient network retry
 */
class IptvDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val macClient = MacPortalClient()

    private val vodHttpClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var currentActiveRecId: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireLocks()
        startForegroundWithNotification(
            title = "IPTV Video-Download",
            subtitle = "Download-Warteschlange wird vorbereitet...",
            progressPercent = 0,
            indeterminate = true
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_PROCESS_QUEUE) {
            ACTION_CANCEL_ACTIVE -> {
                val activeId = currentActiveRecId
                if (activeId != null) {
                    cancelItemInternal(activeId)
                } else {
                    stopForegroundAndService()
                }
            }
            ACTION_CANCEL_ITEM -> {
                val recId = intent?.getStringExtra(EXTRA_RECORDING_ID)
                if (!recId.isNullOrBlank()) {
                    cancelItemInternal(recId)
                }
            }
            ACTION_PROCESS_QUEUE -> {
                ensureForegroundActive()
                launchQueueWorker()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service dataSync timeout reached (startId=$startId, fgsType=$fgsType). Stopping gracefully.")
        emitStatus("⚠️ Download-Hintergrunddienst hat das Android-Zeitlimit erreicht.")
        stopForegroundAndService()
    }

    private fun ensureForegroundActive() {
        startForegroundWithNotification(
            title = "IPTV Video-Download",
            subtitle = "Download läuft im Hintergrund...",
            progressPercent = 0,
            indeterminate = true
        )
    }

    private fun cancelItemInternal(recId: String) {
        activeJobs[recId]?.cancel()
        activeJobs.remove(recId)
        requestMetaMap.remove(recId)
        serviceScope.launch {
            val db = AppDatabase.getDatabase(applicationContext)
            val dao = db.recordingDao()
            val item = runCatching { dao.getRecordingById(recId) }.getOrNull()
            if (item != null) {
                DownloadStorageHelper.deleteFile(applicationContext, item.filePath)
                runCatching { dao.deleteRecording(item) }
                refreshQueuedPositions(dao)
                emitStatus("Abgebrochen & entfernt: '${item.title}'")
            }
            launchQueueWorker()
        }
    }

    private fun launchQueueWorker() {
        serviceScope.launch {
            if (!queueMutex.tryLock()) {
                return@launch
            }
            var shouldStopService = false
            try {
                val db = AppDatabase.getDatabase(applicationContext)
                val recordingDao = db.recordingDao()
                val playlistDao = db.playlistDao()

                while (isActive) {
                    val all = recordingDao.getAllRecordingsSync()

                    val alreadyRunning = all.firstOrNull {
                        it.status == RecordingStatus.DOWNLOADING && activeJobs[it.id]?.isActive == true
                    }
                    if (alreadyRunning != null) {
                        activeJobs[alreadyRunning.id]?.join()
                        continue
                    }

                    // Pick interrupted DOWNLOADING items first (if any were orphaned), then QUEUED in FIFO order
                    val orphanedDownloading = all
                        .filter { it.status == RecordingStatus.DOWNLOADING && activeJobs[it.id]?.isActive != true }
                        .sortedBy { it.startTime }

                    val queuedSorted = all
                        .filter { it.status == RecordingStatus.QUEUED }
                        .sortedBy { it.startTime }

                    val nextItem = orphanedDownloading.firstOrNull() ?: queuedSorted.firstOrNull()
                    if (nextItem == null) {
                        shouldStopService = true
                        break
                    }

                    val waitingCount = (queuedSorted.size - if (orphanedDownloading.isEmpty()) 1 else 0).coerceAtLeast(0)
                    refreshQueuedPositions(recordingDao)

                    currentActiveRecId = nextItem.id
                    val workerJob = launch(Dispatchers.IO) {
                        executeSingleVodDownload(
                            initialItem = nextItem,
                            waitingCount = waitingCount,
                            recordingDao = recordingDao,
                            playlistDao = playlistDao
                        )
                    }
                    activeJobs[nextItem.id] = workerJob
                    workerJob.join()
                    activeJobs.remove(nextItem.id)
                    if (currentActiveRecId == nextItem.id) {
                        currentActiveRecId = null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "VOD queue worker error: ${e.message}", e)
                shouldStopService = true
            } finally {
                queueMutex.unlock()
                val remaining = runCatching {
                    val dao = AppDatabase.getDatabase(applicationContext).recordingDao()
                    dao.getAllRecordingsSync().any {
                        it.status == RecordingStatus.QUEUED ||
                            (it.status == RecordingStatus.DOWNLOADING && activeJobs[it.id]?.isActive == true)
                    }
                }.getOrDefault(false)

                if (remaining && !queueMutex.isLocked) {
                    launchQueueWorker()
                } else if (shouldStopService || !remaining) {
                    stopForegroundAndService()
                }
            }
        }
    }

    private suspend fun refreshQueuedPositions(recordingDao: com.example.iptv.data.local.RecordingDao) {
        val all = recordingDao.getAllRecordingsSync()
        val queued = all.filter { it.status == RecordingStatus.QUEUED }.sortedBy { it.startTime }
        val totalWaiting = queued.size
        queued.forEachIndexed { idx, item ->
            val pos = idx + 1
            val expectedText = "Warteschlange Platz #$pos von $totalWaiting • Download/${DownloadStorageHelper.SUBFOLDER}"
            if (item.fileSizeFormatted != expectedText) {
                recordingDao.updateRecording(item.copy(fileSizeFormatted = expectedText))
            }
        }
    }

    private suspend fun executeSingleVodDownload(
        initialItem: RecordingItem,
        waitingCount: Int,
        recordingDao: com.example.iptv.data.local.RecordingDao,
        playlistDao: com.example.iptv.data.local.PlaylistDao
    ) = coroutineScope {
        val recId = initialItem.id
        val extension = "mp4"
        val targetFile = initialItem.filePath?.let { File(it) }
            ?: DownloadStorageHelper.createOutputFile(applicationContext, initialItem.title, extension)
        var actualTargetFile = targetFile
        var outputStream: OutputStream? = null

        try {
            val currentCheck = recordingDao.getRecordingById(recId) ?: return@coroutineScope
            if (currentCheck.status != RecordingStatus.QUEUED && currentCheck.status != RecordingStatus.DOWNLOADING) {
                return@coroutineScope
            }

            recordingDao.updateRecording(
                currentCheck.copy(
                    status = RecordingStatus.DOWNLOADING,
                    progressPercent = 0,
                    filePath = targetFile.absolutePath,
                    fileSizeFormatted = "Starte Hintergrund-Download... • Download/${DownloadStorageHelper.SUBFOLDER}"
                )
            )
            refreshQueuedPositions(recordingDao)
            emitStatus("⬇️ VOD Download läuft im Hintergrund: '${initialItem.title}'")
            updateNotification(
                title = initialItem.title,
                subtitle = buildQueueSuffix("Verbinde...", waitingCount),
                progressPercent = 0,
                indeterminate = true
            )

            val meta = requestMetaMap[recId]
            val playlistId = meta?.playlistId.orEmpty()
            val countryCode = meta?.countryCode.orEmpty()
            var mac = meta?.macAddress.orEmpty()

            if (mac.isBlank()) {
                val allPlaylists = runCatching { playlistDao.getAllPlaylistsSync() }.getOrDefault(emptyList())
                val activePl = allPlaylists.find { it.id == playlistId }
                    ?: allPlaylists.firstOrNull { it.isActive }
                mac = activePl?.macAddress.orEmpty()
            }

            val portalResult = macClient.resolveStreamResult(
                streamUrl = initialItem.streamUrl,
                macAddress = mac,
                countryCode = countryCode,
                channelName = initialItem.title
            )
            val resolvedStreamUrl = portalResult.streamUrl.ifBlank { initialItem.streamUrl }

            val ua = meta?.userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
            val hdrs = meta?.headers ?: emptyMap()

            val isHlsOrTsVod = resolvedStreamUrl.contains(".m3u8", ignoreCase = true) ||
                resolvedStreamUrl.substringBefore('?').endsWith(".ts", ignoreCase = true)
            if (isHlsOrTsVod) {
                val hlsResult = StreamRecorderHelper.recordStream(
                    context = applicationContext,
                    streamUrl = resolvedStreamUrl,
                    targetFile = targetFile,
                    recId = recId,
                    userAgent = ua,
                    headers = hdrs,
                    isRecordingActive = { isActive },
                    onProgressUpdate = { bytes, durationSec ->
                        val curr = recordingDao.getRecordingById(recId)
                        if (curr != null && curr.status == RecordingStatus.DOWNLOADING) {
                            val sizeStr = DownloadStorageHelper.formatBytes(bytes)
                            val estPct = (durationSec.toInt() % 95).coerceIn(1, 95)
                            recordingDao.updateRecording(
                                curr.copy(
                                    progressPercent = estPct,
                                    fileSizeFormatted = "$sizeStr • MP4 • Download/${DownloadStorageHelper.SUBFOLDER}"
                                )
                            )
                            updateNotification(
                                title = initialItem.title,
                                subtitle = buildQueueSuffix("$sizeStr geladen", waitingCount),
                                progressPercent = estPct,
                                indeterminate = false
                            )
                        }
                    }
                )
                when (hlsResult) {
                    is StreamRecorderHelper.RecordingResult.Success -> {
                        val finalItem = recordingDao.getRecordingById(recId)
                        if (finalItem != null) {
                            val finalSize = DownloadStorageHelper.formatBytes(hlsResult.totalBytes)
                            recordingDao.updateRecording(
                                finalItem.copy(
                                    status = RecordingStatus.DOWNLOADED,
                                    progressPercent = 100,
                                    filePath = hlsResult.file.absolutePath,
                                    fileSizeFormatted = "$finalSize • Offline MP4 • Download/${DownloadStorageHelper.SUBFOLDER}"
                                )
                            )
                            emitStatus("✅ '${initialItem.title}' offline verfügbar in Download/${DownloadStorageHelper.SUBFOLDER}")
                        }
                    }
                    is StreamRecorderHelper.RecordingResult.Error -> {
                        throw IOException(hlsResult.message)
                    }
                }
                return@coroutineScope
            }

            // Direct HTTP VOD download with automatic Range-Resume on transient network hiccups
            val target = DownloadStorageHelper.openOutputStreamAndFile(applicationContext, targetFile, "video/mp4")
            outputStream = target.outputStream
            actualTargetFile = target.actualFile
            if (actualTargetFile.absolutePath != targetFile.absolutePath) {
                val curr = recordingDao.getRecordingById(recId)
                if (curr != null) {
                    recordingDao.updateRecording(curr.copy(filePath = actualTargetFile.absolutePath))
                }
            }

            var accumulatedBytes = 0L
            var totalBytes = -1L
            var completed = false
            var attempt = 0
            val maxAttempts = 5
            var lastError: Exception? = null
            val buffer = ByteArray(64 * 1024)
            var lastUpdate = System.currentTimeMillis()

            while (isActive && !completed && attempt < maxAttempts) {
                attempt++
                var response: okhttp3.Response? = null
                try {
                    val reqBuilder = Request.Builder()
                        .url(resolvedStreamUrl)
                        .header("User-Agent", ua)
                        .header("Accept", "*/*")
                    for ((k, v) in hdrs) {
                        reqBuilder.header(k, v)
                    }
                    if (accumulatedBytes > 0L) {
                        reqBuilder.header("Range", "bytes=$accumulatedBytes-")
                    }

                    response = vodHttpClient.newCall(reqBuilder.build()).execute()
                    val code = response.code
                    if (accumulatedBytes > 0L && code == 200) {
                        throw IOException("Server unterstützt kein Fortsetzen (HTTP 200 bei Range-Anfrage)")
                    }
                    if (!response.isSuccessful && code != 206) {
                        throw IOException("HTTP $code")
                    }

                    val body = response.body ?: throw IOException("Leere Server-Antwort")
                    val contentLength = body.contentLength()
                    if (totalBytes <= 0L && contentLength > 0L) {
                        totalBytes = if (code == 206) accumulatedBytes + contentLength else contentLength
                    }

                    val inputStream = body.byteStream()
                    var abortedByUser = false
                    while (isActive) {
                        val bytesRead = inputStream.read(buffer)
                        if (bytesRead == -1) {
                            completed = true
                            break
                        }
                        outputStream.write(buffer, 0, bytesRead)
                        accumulatedBytes += bytesRead

                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= 750) {
                            lastUpdate = now
                            val currentItem = recordingDao.getRecordingById(recId)
                            if (currentItem == null || currentItem.status != RecordingStatus.DOWNLOADING) {
                                abortedByUser = true
                                break
                            }
                            val percent = if (totalBytes > 0L) {
                                ((accumulatedBytes * 100L) / totalBytes).toInt().coerceIn(1, 99)
                            } else {
                                ((accumulatedBytes / (1024L * 1024L)).toInt() % 95).coerceIn(1, 95)
                            }
                            val sizeText = if (totalBytes > 0L) {
                                "${DownloadStorageHelper.formatBytes(accumulatedBytes)} / ${DownloadStorageHelper.formatBytes(totalBytes)}"
                            } else {
                                DownloadStorageHelper.formatBytes(accumulatedBytes)
                            }
                            recordingDao.updateRecording(
                                currentItem.copy(
                                    progressPercent = percent,
                                    fileSizeFormatted = "$percent% • $sizeText • Download/${DownloadStorageHelper.SUBFOLDER}"
                                )
                            )
                            updateNotification(
                                title = initialItem.title,
                                subtitle = buildQueueSuffix("$percent% • $sizeText", waitingCount),
                                progressPercent = percent,
                                indeterminate = totalBytes <= 0L
                            )
                        }
                    }

                    if (abortedByUser) {
                        return@coroutineScope
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Download attempt $attempt/$maxAttempts failed for '${initialItem.title}' at $accumulatedBytes bytes: ${e.message}")
                    val stillActiveInDb = runCatching {
                        recordingDao.getRecordingById(recId)?.status == RecordingStatus.DOWNLOADING
                    }.getOrDefault(false)
                    if (!isActive || !stillActiveInDb || attempt >= maxAttempts) {
                        throw e
                    }
                    updateNotification(
                        title = initialItem.title,
                        subtitle = buildQueueSuffix("Verbindung wird wiederhergestellt ($attempt/$maxAttempts)...", waitingCount),
                        progressPercent = if (totalBytes > 0L) ((accumulatedBytes * 100L) / totalBytes).toInt().coerceIn(0, 99) else 0,
                        indeterminate = true
                    )
                    delay(attempt * 2000L)
                } finally {
                    runCatching { response?.close() }
                }
            }

            if (!completed) {
                throw lastError ?: IOException("Download unvollständig abgebrochen")
            }

            // Flush and close BEFORE checking MediaStore file size / marking complete
            outputStream.flush()
            outputStream.close()
            outputStream = null

            val reportedBytes = maxOf(actualTargetFile.length(), accumulatedBytes)
            if (isActive && reportedBytes > 0L) {
                DownloadStorageHelper.scanFileForDownloads(applicationContext, actualTargetFile)
                val finalItem = recordingDao.getRecordingById(recId)
                if (finalItem != null && finalItem.status == RecordingStatus.DOWNLOADING) {
                    val finalSize = DownloadStorageHelper.formatBytes(reportedBytes)
                    recordingDao.updateRecording(
                        finalItem.copy(
                            status = RecordingStatus.DOWNLOADED,
                            progressPercent = 100,
                            filePath = actualTargetFile.absolutePath,
                            fileSizeFormatted = "$finalSize • Offline MP4 • Download/${DownloadStorageHelper.SUBFOLDER}"
                        )
                    )
                    emitStatus("✅ '${initialItem.title}' gespeichert in Download/${DownloadStorageHelper.SUBFOLDER}")
                }
            }
        } catch (e: CancellationException) {
            runCatching { outputStream?.close() }
            outputStream = null
            DownloadStorageHelper.deleteFile(applicationContext, actualTargetFile.absolutePath)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "VOD download error for '${initialItem.title}': ${e.message}", e)
            runCatching { outputStream?.close() }
            outputStream = null
            val failedItem = runCatching { recordingDao.getRecordingById(recId) }.getOrNull()
            if (failedItem != null) {
                recordingDao.updateRecording(
                    failedItem.copy(
                        status = RecordingStatus.FAILED,
                        fileSizeFormatted = "Download fehlgeschlagen: ${e.message}"
                    )
                )
            }
            emitStatus("⚠️ Download fehlgeschlagen: '${initialItem.title}'")
        } finally {
            runCatching { outputStream?.close() }
            requestMetaMap.remove(recId)
        }
    }

    private fun buildQueueSuffix(base: String, waitingCount: Int): String {
        return if (waitingCount > 0) "$base • +$waitingCount in Warteschlange" else base
    }

    private fun startForegroundWithNotification(
        title: String,
        subtitle: String,
        progressPercent: Int,
        indeterminate: Boolean
    ) {
        try {
            val notification = buildNotification(title, subtitle, progressPercent, indeterminate)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error promoting IptvDownloadService to foreground: ${e.message}", e)
            runCatching { stopForegroundAndService() }
        }
    }

    private fun updateNotification(
        title: String,
        subtitle: String,
        progressPercent: Int,
        indeterminate: Boolean
    ) {
        try {
            val notification = buildNotification(title, subtitle, progressPercent, indeterminate)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to update download notification: ${e.message}")
        }
    }

    private fun buildNotification(
        title: String,
        subtitle: String,
        progressPercent: Int,
        indeterminate: Boolean
    ): Notification {
        val openIntent = Intent(this, IptvActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, IptvDownloadService::class.java).apply {
            action = ACTION_CANCEL_ACTIVE
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            11,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("⬇️ $title")
            .setContentText(subtitle)
            .setSubText("Download/${DownloadStorageHelper.SUBFOLDER}")
            .setSmallIcon(R.drawable.ic_tv_notification)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .addAction(R.drawable.ic_stop, "Abbrechen", cancelPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "IPTV Video-Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Hält IPTV Film- und Serien-Downloads im Hintergrund und bei minimierter App aktiv."
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "KoolTV:IptvDownloadWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60 * 1000L)
                }
            }
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "KoolTV:IptvDownloadWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire download locks: ${e.message}")
        }
    }

    private fun releaseLocks() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        }
    }

    private fun stopForegroundAndService() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    data class DownloadRequestMeta(
        val playlistId: String,
        val countryCode: String,
        val macAddress: String,
        val userAgent: String,
        val headers: Map<String, String>
    )

    companion object {
        private const val TAG = "IptvDownloadService"
        const val CHANNEL_ID = "kooltv_iptv_vod_download_v1"
        const val NOTIFICATION_ID = 4092

        private const val ACTION_PROCESS_QUEUE = "com.example.iptv.service.action.PROCESS_VOD_QUEUE"
        private const val ACTION_CANCEL_ACTIVE = "com.example.iptv.service.action.CANCEL_ACTIVE_VOD"
        private const val ACTION_CANCEL_ITEM = "com.example.iptv.service.action.CANCEL_VOD_ITEM"
        private const val EXTRA_RECORDING_ID = "extra_recording_id"

        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val requestMetaMap = ConcurrentHashMap<String, DownloadRequestMeta>()
        private val activeJobs = ConcurrentHashMap<String, Job>()

        private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
        val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

        private fun emitStatus(message: String) {
            _statusMessages.tryEmit(message)
        }

        fun registerMeta(recId: String, meta: DownloadRequestMeta) {
            requestMetaMap[recId] = meta
        }

        fun removeMeta(recId: String) {
            requestMetaMap.remove(recId)
        }

        fun isActivelyDownloading(recId: String): Boolean {
            return activeJobs[recId]?.isActive == true
        }

        fun startQueue(context: Context) {
            try {
                val appContext = context.applicationContext
                val intent = Intent(appContext, IptvDownloadService::class.java).apply {
                    action = ACTION_PROCESS_QUEUE
                }
                ContextCompat.startForegroundService(appContext, intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start IptvDownloadService: ${e.message}", e)
            }
        }

        fun cancelDownload(recId: String) {
            activeJobs[recId]?.cancel()
            activeJobs.remove(recId)
            requestMetaMap.remove(recId)
        }
    }
}
