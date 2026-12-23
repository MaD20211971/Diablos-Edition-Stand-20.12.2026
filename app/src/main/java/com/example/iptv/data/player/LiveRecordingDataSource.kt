package com.example.iptv.data.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.example.data.media.TsToMp4Remuxer
import com.example.iptv.data.storage.DownloadStorageHelper
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Singleton sink that receives media bytes directly from the active playback connection.
 * This allows recording the stream currently being watched WITHOUT opening a second connection,
 * perfectly adhering to IPTV portals that permit only 1 concurrent connection.
 *
 * Captured bytes are staged in cache and remuxed losslessly into a genuine ISO BMFF `.mp4`
 * container (`ftyp` + `moov` + `mdat`) on stop.
 */
object LiveRecordingSink {
    private const val TAG = "LiveRecordingSink"

    private var outputStream: OutputStream? = null
    private var tempCaptureFile: File? = null
    private var plannedTargetFile: File? = null
    private var recordingStartTime: Long = 0L
    private var totalBytesWritten: Long = 0L
    private var lastProgressTime: Long = 0L
    private var progressListener: ((bytes: Long, durationSec: Long) -> Unit)? = null
    private val lock = Any()

    val isRecordingActive: Boolean
        get() = synchronized(lock) { outputStream != null }

    val currentBytes: Long
        get() = synchronized(lock) { totalBytesWritten }

    fun startRecording(
        context: Context,
        targetFile: File,
        onProgress: (bytes: Long, durationSec: Long) -> Unit
    ): File? {
        synchronized(lock) {
            stopRecordingInternal(context)
            return try {
                val mp4Target = TsToMp4Remuxer.ensureMp4File(targetFile)
                val tempFile = File(
                    context.cacheDir,
                    "iptv_tee_${UUID.randomUUID().toString().take(8)}.tmp"
                )
                plannedTargetFile = mp4Target
                tempCaptureFile = tempFile
                recordingStartTime = System.currentTimeMillis()
                totalBytesWritten = 0L
                lastProgressTime = recordingStartTime
                progressListener = onProgress
                outputStream = BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024)
                Log.i(TAG, "Live recording started concurrently with playback (MP4 target: ${mp4Target.name})")
                mp4Target
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start live recording stream: ${e.message}", e)
                outputStream = null
                tempCaptureFile = null
                plannedTargetFile = null
                null
            }
        }
    }

    fun write(buffer: ByteArray, offset: Int, length: Int) {
        synchronized(lock) {
            val stream = outputStream ?: return
            if (length <= 0) return
            try {
                stream.write(buffer, offset, length)
                totalBytesWritten += length

                val now = System.currentTimeMillis()
                if (now - lastProgressTime >= 1000L) {
                    lastProgressTime = now
                    try { stream.flush() } catch (_: Exception) {}
                    val durationSec = ((now - recordingStartTime) / 1000L).coerceAtLeast(1)
                    val bytes = totalBytesWritten
                    progressListener?.invoke(bytes, durationSec)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error writing to recording stream: ${e.message}")
            }
        }
    }

    fun stopRecording(context: Context): Pair<File?, Long> {
        val snapshotTempFile: File?
        val snapshotTargetFile: File?
        val snapshotBytes: Long

        synchronized(lock) {
            val pair = closeCaptureLocked()
            snapshotTempFile = pair.first
            snapshotTargetFile = pair.second
            snapshotBytes = pair.third
        }

        return finalizeCapturedFileToMp4(
            context = context,
            tempFile = snapshotTempFile,
            targetFile = snapshotTargetFile,
            capturedBytes = snapshotBytes
        )
    }

    private fun stopRecordingInternal(context: Context): Pair<File?, Long> {
        val (tempFile, targetFile, capturedBytes) = closeCaptureLocked()
        return finalizeCapturedFileToMp4(context, tempFile, targetFile, capturedBytes)
    }

    private fun closeCaptureLocked(): Triple<File?, File?, Long> {
        val tempFile = tempCaptureFile
        val targetFile = plannedTargetFile
        val bytes = totalBytesWritten
        try {
            outputStream?.flush()
            outputStream?.close()
        } catch (_: Exception) {}
        outputStream = null
        tempCaptureFile = null
        plannedTargetFile = null
        progressListener = null
        totalBytesWritten = 0L
        return Triple(tempFile, targetFile, bytes)
    }

    private fun finalizeCapturedFileToMp4(
        context: Context,
        tempFile: File?,
        targetFile: File?,
        capturedBytes: Long
    ): Pair<File?, Long> {
        if (tempFile == null || targetFile == null) {
            return Pair(null, 0L)
        }
        if (!tempFile.exists() || tempFile.length() <= 0L || capturedBytes <= 0L) {
            runCatching { if (tempFile.exists()) tempFile.delete() }
            Log.w(TAG, "Live recording discarded due to zero data")
            return Pair(null, 0L)
        }

        var finalOut: OutputStream? = null
        return try {
            val target = DownloadStorageHelper.openOutputStreamAndFile(context, targetFile, "video/mp4")
            finalOut = target.outputStream
            val writtenBytes = TsToMp4Remuxer.remuxAndCopyToStream(
                tempCaptureFile = tempFile,
                cacheDir = context.cacheDir,
                targetOutputStream = finalOut
            )
            finalOut.flush()
            finalOut.close()
            finalOut = null

            val actualBytes = if (target.actualFile.exists() && target.actualFile.length() > 0L) {
                target.actualFile.length()
            } else {
                writtenBytes
            }
            if (actualBytes > 0L) {
                DownloadStorageHelper.scanFileForDownloads(context, target.actualFile)
                Log.i(TAG, "Live recording remuxed and finalized as MP4: ${target.actualFile.name} ($actualBytes bytes)")
                Pair(target.actualFile, actualBytes)
            } else {
                runCatching { if (target.actualFile.exists()) target.actualFile.delete() }
                Pair(null, 0L)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to finalize live recording MP4: ${e.message}", e)
            runCatching { finalOut?.close() }
            Pair(null, 0L)
        } finally {
            runCatching { finalOut?.close() }
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }
}

/**
 * An HttpDataSource decorator that taps the media byte stream of the active ExoPlayer instance.
 * Media chunks are forwarded to [LiveRecordingSink], while HLS playlist manifests (#EXTM3U)
 * and HTML error pages are excluded from being written to the video file.
 */
@OptIn(UnstableApi::class)
class LiveRecordingHttpDataSource(
    private val upstream: HttpDataSource,
    private val sink: LiveRecordingSink = LiveRecordingSink
) : HttpDataSource by upstream {

    private var isMediaChunk: Boolean = false
    private var checkedFirstBytes: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        val uriStr = dataSpec.uri.toString()
        val isM3u8 = uriStr.contains(".m3u8", ignoreCase = true) || uriStr.contains("type=m3u", ignoreCase = true)
        isMediaChunk = !isM3u8
        checkedFirstBytes = false
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead > 0) {
            if (!checkedFirstBytes) {
                checkedFirstBytes = true
                if (bytesRead >= 7) {
                    val prefix = String(buffer, offset, minOf(bytesRead, 32))
                    if (prefix.startsWith("#EXTM3U") || prefix.startsWith("<!DOCTYPE", ignoreCase = true) || prefix.startsWith("<html", ignoreCase = true)) {
                        isMediaChunk = false
                    }
                }
            }
            if (isMediaChunk && sink.isRecordingActive) {
                sink.write(buffer, offset, bytesRead)
            }
        }
        return bytesRead
    }

    override fun close() {
        upstream.close()
    }
}
