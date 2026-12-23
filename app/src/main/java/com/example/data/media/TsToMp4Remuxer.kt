package com.example.data.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.Muxer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID

/**
 * Lossless, stream-copy MPEG-TS -> ISO BMFF MPEG-4 (.mp4) remuxer.
 *
 * Used across all video recording modules in the app (KoolTV Main App, EXTRAS/IPTV, EXTRAS/TV Light)
 * so every saved recording is a genuine, standard-compliant `.mp4` container (`ftyp` + `moov` + `mdat`)
 * instead of a raw MPEG-TS stream (`.ts`).
 *
 * Pipeline:
 * 1. Fast container inspection: if input already begins with an ISO BMFF `ftyp` / `styp` box
 *    (e.g. progressive MP4 or fMP4 HLS), copy directly without re-muxing.
 * 2. Primary remuxer: Media3 [TsExtractor] -> [Mp4Muxer] (pure Java/Kotlin, fast-start `moov` before
 *    `mdat`, automatic Annex-B -> AVCC/HVCC conversion, zero transcoding quality loss, API 24-36 + JVM).
 * 3. Secondary fallback: Android platform [MediaExtractor] -> [MediaMuxer] for edge-case streams.
 */
@OptIn(UnstableApi::class)
object TsToMp4Remuxer {

    private const val TAG = "TsToMp4Remuxer"
    private const val TS_PACKET_SIZE = 188
    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val MAX_INITIAL_BUFFER_SAMPLES = 180
    private const val MAX_VIDEO_FRAMES_WITHOUT_KEYFRAME = 150
    private const val BACKWARD_DISCONTINUITY_THRESHOLD_US = 5_000_000L
    private const val FORWARD_DISCONTINUITY_THRESHOLD_US = 30_000_000L

    sealed class RemuxOutcome {
        data class RemuxedToMp4(
            val outputFile: File,
            val bytesWritten: Long,
            val videoSamples: Int,
            val audioSamples: Int
        ) : RemuxOutcome()

        data class AlreadyMp4Copied(
            val outputFile: File,
            val bytesWritten: Long
        ) : RemuxOutcome()

        data class FallbackCopied(
            val outputFile: File,
            val bytesWritten: Long,
            val reason: String
        ) : RemuxOutcome()

        data class Failed(val reason: String) : RemuxOutcome()
    }

    /**
     * Guarantees the filename ends with `.mp4` (never `.ts` / `.m2ts` / `.mts`).
     */
    fun ensureMp4FileName(rawName: String): String {
        val trimmed = rawName.trim().ifBlank { "recording_${System.currentTimeMillis()}.mp4" }
        val lower = trimmed.lowercase(Locale.US)
        return when {
            lower.endsWith(".mp4") -> trimmed
            lower.endsWith(".ts") -> trimmed.dropLast(3) + ".mp4"
            lower.endsWith(".m2ts") -> trimmed.dropLast(5) + ".mp4"
            lower.endsWith(".mts") -> trimmed.dropLast(4) + ".mp4"
            lower.endsWith(".mpg") -> trimmed.dropLast(4) + ".mp4"
            lower.endsWith(".mpeg") -> trimmed.dropLast(5) + ".mp4"
            else -> "$trimmed.mp4"
        }
    }

    /**
     * Guarantees the target [File] path has a `.mp4` extension.
     */
    fun ensureMp4File(file: File): File {
        val mp4Name = ensureMp4FileName(file.name)
        return if (mp4Name == file.name) file else File(file.parentFile, mp4Name)
    }

    /**
     * Inspects the leading bytes of [file] for an ISO BMFF box header (`ftyp` or `styp`).
     */
    fun isAlreadyIsoMp4(file: File): Boolean {
        if (!file.exists() || file.length() < 12L) return false
        val header = ByteArray(12)
        val read = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (read < 12) return false
        return isIsoMp4Header(header)
    }

    /**
     * Inspects the leading bytes of a buffer for an ISO BMFF `ftyp` or `styp` box header.
     */
    fun isIsoMp4Header(header: ByteArray): Boolean {
        if (header.size < 12) return false
        val boxSize = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        if (boxSize < 8 || boxSize > 4096) return false
        val isFtyp = header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        val isStyp = header[4] == 's'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        return isFtyp || isStyp
    }

    /**
     * Checks whether [file] looks like an MPEG-TS stream (188-byte packets starting with 0x47).
     */
    fun isLikelyMpegTs(file: File): Boolean {
        if (!file.exists() || file.length() < TS_PACKET_SIZE) return false
        val probeSize = minOf(file.length(), 4096L).toInt()
        val buf = ByteArray(probeSize)
        val read = runCatching {
            FileInputStream(file).use { it.read(buf) }
        }.getOrDefault(0)
        if (read < TS_PACKET_SIZE) return false
        val maxOffset = read - TS_PACKET_SIZE * 2 - 1
        if (maxOffset >= 0) {
            for (i in 0..maxOffset) {
                if (buf[i] == TS_SYNC_BYTE &&
                    buf[i + TS_PACKET_SIZE] == TS_SYNC_BYTE &&
                    buf[i + TS_PACKET_SIZE * 2] == TS_SYNC_BYTE
                ) {
                    return true
                }
            }
        }
        return buf[0] == TS_SYNC_BYTE && (read < TS_PACKET_SIZE + 1 || buf[TS_PACKET_SIZE] == TS_SYNC_BYTE)
    }

    /**
     * Converts [inputFile] (typically raw MPEG-TS captured from live TV / HLS) into a genuine
     * ISO BMFF `.mp4` file at [outputMp4File].
     *
     * Never throws; returns a structured [RemuxOutcome].
     */
    fun remuxToMp4File(
        inputFile: File,
        outputMp4File: File,
        allowFallbackCopy: Boolean = true
    ): RemuxOutcome {
        if (!inputFile.exists() || inputFile.length() <= 0L) {
            return RemuxOutcome.Failed("Eingabedatei leer oder nicht vorhanden")
        }

        outputMp4File.parentFile?.mkdirs()

        // Fast path: already an ISO BMFF MP4 container (progressive MP4 or fMP4 HLS)
        if (isAlreadyIsoMp4(inputFile)) {
            return runCatching {
                if (inputFile.canonicalPath != outputMp4File.canonicalPath) {
                    copyFile(inputFile, outputMp4File)
                }
                RemuxOutcome.AlreadyMp4Copied(outputMp4File, outputMp4File.length())
            }.getOrElse { err ->
                RemuxOutcome.Failed("MP4-Kopie fehlgeschlagen: ${err.message}")
            }
        }

        // Primary path: Media3 TsExtractor -> Mp4Muxer (lossless, pure Java/Kotlin, fast-start)
        val media3Attempt = remuxWithMedia3(inputFile, outputMp4File)
        if (media3Attempt is RemuxOutcome.RemuxedToMp4) {
            return media3Attempt
        }

        // Clean up any partial output before secondary attempt
        runCatching { if (outputMp4File.exists()) outputMp4File.delete() }

        // Secondary path: Android platform MediaExtractor -> MediaMuxer
        val platformAttempt = remuxWithPlatformMediaMuxer(inputFile, outputMp4File)
        if (platformAttempt is RemuxOutcome.RemuxedToMp4) {
            return platformAttempt
        }

        runCatching { if (outputMp4File.exists()) outputMp4File.delete() }

        val failureReason = (media3Attempt as? RemuxOutcome.Failed)?.reason
            ?: (platformAttempt as? RemuxOutcome.Failed)?.reason
            ?: "Unbekannter Remux-Fehler"

        if (allowFallbackCopy) {
            return runCatching {
                copyFile(inputFile, outputMp4File)
                RemuxOutcome.FallbackCopied(outputMp4File, outputMp4File.length(), failureReason)
            }.getOrElse { err ->
                RemuxOutcome.Failed("$failureReason; Fallback fehlgeschlagen: ${err.message}")
            }
        }

        return RemuxOutcome.Failed(failureReason)
    }

    /**
     * Remuxes [tempCaptureFile] into a temporary genuine `.mp4` file inside [cacheDir],
     * streams the finished `.mp4` into [targetOutputStream], and cleans up temporary files.
     *
     * Returns the final number of bytes written to [targetOutputStream].
     */
    fun remuxAndCopyToStream(
        tempCaptureFile: File,
        cacheDir: File,
        targetOutputStream: OutputStream,
        allowFallbackCopy: Boolean = true
    ): Long {
        if (!tempCaptureFile.exists() || tempCaptureFile.length() <= 0L) return 0L

        if (isAlreadyIsoMp4(tempCaptureFile)) {
            return copyFileToStream(tempCaptureFile, targetOutputStream)
        }

        val tempMp4File = File(cacheDir, "remux_out_${UUID.randomUUID().toString().take(8)}.mp4")
        return try {
            val outcome = remuxToMp4File(
                inputFile = tempCaptureFile,
                outputMp4File = tempMp4File,
                allowFallbackCopy = allowFallbackCopy
            )
            when (outcome) {
                is RemuxOutcome.RemuxedToMp4 -> copyFileToStream(outcome.outputFile, targetOutputStream)
                is RemuxOutcome.AlreadyMp4Copied -> copyFileToStream(outcome.outputFile, targetOutputStream)
                is RemuxOutcome.FallbackCopied -> copyFileToStream(outcome.outputFile, targetOutputStream)
                is RemuxOutcome.Failed -> 0L
            }
        } finally {
            runCatching { if (tempMp4File.exists()) tempMp4File.delete() }
        }
    }

    /**
     * Primary remux engine: Media3 [TsExtractor] demuxes elementary streams (H.264, H.265,
     * MPEG-4, AAC, MP3, AC-3, E-AC-3, Opus) and Media3 [Mp4Muxer] muxes them losslessly into
     * a standard ISO BMFF MP4 container (`ftyp` + `moov` + `mdat`).
     */
    private fun remuxWithMedia3(inputFile: File, outputMp4File: File): RemuxOutcome {
        var raf: RandomAccessFile? = null
        var fos: FileOutputStream? = null
        var muxer: Mp4Muxer? = null

        return try {
            raf = RandomAccessFile(inputFile, "r")
            val fileLength = raf.length()
            if (fileLength <= 0L) {
                return RemuxOutcome.Failed("Eingabedatei ist 0 Bytes groß")
            }

            fos = FileOutputStream(outputMp4File)
            muxer = Mp4Muxer.Builder(fos)
                .setAttemptStreamableOutputEnabled(true)
                .build()

            val collector = Media3MuxingExtractorOutput(muxer)
            val payloadReaderFactory = DefaultTsPayloadReaderFactory(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            val extractor = TsExtractor(
                TsExtractor.MODE_SINGLE_PMT,
                TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
                SubtitleParser.Factory.UNSUPPORTED,
                TimestampAdjuster(0L),
                payloadReaderFactory,
                TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES
            )
            extractor.init(collector)

            val positionHolder = PositionHolder()
            var currentPosition = 0L
            var extractorInput = createExtractorInput(raf, currentPosition, fileLength)
            var safetyIterations = 0
            val maxIterations = ((fileLength / 64L).coerceAtLeast(10_000L)).coerceAtMost(5_000_000L).toInt()

            while (safetyIterations < maxIterations) {
                safetyIterations++
                val readResult = try {
                    extractor.read(extractorInput, positionHolder)
                } catch (_: EOFException) {
                    Extractor.RESULT_END_OF_INPUT
                }

                when (readResult) {
                    Extractor.RESULT_CONTINUE -> {
                        // Continue demuxing sequentially
                    }
                    Extractor.RESULT_SEEK -> {
                        val seekPos = positionHolder.position.coerceIn(0L, fileLength)
                        raf.seek(seekPos)
                        currentPosition = seekPos
                        extractorInput = createExtractorInput(raf, currentPosition, fileLength)
                    }
                    Extractor.RESULT_END_OF_INPUT -> break
                    else -> break
                }
            }

            // Flush any buffered initial samples (e.g. short clips or single-track streams)
            collector.flushAllPending()
            extractor.release()

            // Close muxer cleanly to finalize `moov` atom and sample tables
            muxer.close()
            muxer = null
            runCatching { fos.flush() }
            runCatching { fos.close() }
            fos = null

            val totalSamples = collector.videoSamplesWritten + collector.audioSamplesWritten
            if (totalSamples <= 0 || !outputMp4File.exists() || outputMp4File.length() < 32L || !isAlreadyIsoMp4(outputMp4File)) {
                return RemuxOutcome.Failed("Media3-Remux ergab keine gültigen Video-/Audio-Frames")
            }

            RemuxOutcome.RemuxedToMp4(
                outputFile = outputMp4File,
                bytesWritten = outputMp4File.length(),
                videoSamples = collector.videoSamplesWritten,
                audioSamples = collector.audioSamplesWritten
            )
        } catch (e: Throwable) {
            RemuxOutcome.Failed("Media3-Remux fehlgeschlagen: ${e.message ?: e::class.java.simpleName}")
        } finally {
            runCatching { muxer?.close() }
            runCatching { fos?.close() }
            runCatching { raf?.close() }
        }
    }

    private fun createExtractorInput(
        raf: RandomAccessFile,
        position: Long,
        length: Long
    ): DefaultExtractorInput {
        val reader = DataReader { target, offset, readLength ->
            val bytesRead = raf.read(target, offset, readLength)
            if (bytesRead == -1) C.RESULT_END_OF_INPUT else bytesRead
        }
        return DefaultExtractorInput(reader, position, length)
    }

    /**
     * Secondary fallback using Android's platform [MediaExtractor] + [MediaMuxer].
     */
    private fun remuxWithPlatformMediaMuxer(inputFile: File, outputMp4File: File): RemuxOutcome {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            extractor = MediaExtractor()
            extractor.setDataSource(inputFile.absolutePath)

            val trackCount = extractor.trackCount
            if (trackCount <= 0) {
                return RemuxOutcome.Failed("MediaExtractor fand keine Tracks")
            }

            muxer = MediaMuxer(outputMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackIndexMap = LinkedHashMap<Int, Int>()
            val isVideoTrack = HashSet<Int>()

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                val muxTrack = runCatching { muxer.addTrack(format) }.getOrNull() ?: continue
                trackIndexMap[i] = muxTrack
                if (mime.startsWith("video/")) isVideoTrack.add(i)
                extractor.selectTrack(i)
            }

            if (trackIndexMap.isEmpty()) {
                return RemuxOutcome.Failed("Keine MP4-kompatiblen Tracks gefunden")
            }

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(512 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            var basePtsUs = C.TIME_UNSET
            val lastTrackPtsUs = HashMap<Int, Long>()
            var videoCount = 0
            var audioCount = 0

            while (true) {
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sourceTrack = extractor.sampleTrackIndex
                val destTrack = trackIndexMap[sourceTrack]
                if (destTrack != null && sampleSize > 0) {
                    val rawPts = extractor.sampleTime
                    if (rawPts >= 0L) {
                        if (basePtsUs == C.TIME_UNSET) {
                            basePtsUs = rawPts
                        }
                        var normalizedPts = (rawPts - basePtsUs).coerceAtLeast(0L)
                        val prevPts = lastTrackPtsUs[destTrack]
                        if (prevPts != null && normalizedPts < prevPts) {
                            normalizedPts = prevPts + 1L
                        }
                        lastTrackPtsUs[destTrack] = normalizedPts

                        var flags = 0
                        if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                        }
                        bufferInfo.set(0, sampleSize, normalizedPts, flags)
                        buffer.position(0)
                        buffer.limit(sampleSize)
                        muxer.writeSampleData(destTrack, buffer, bufferInfo)

                        if (isVideoTrack.contains(sourceTrack)) videoCount++ else audioCount++
                    }
                }
                if (!extractor.advance()) break
            }

            if (videoCount + audioCount <= 0) {
                return RemuxOutcome.Failed("Platform-MediaMuxer schrieb 0 Frames")
            }

            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null

            if (!outputMp4File.exists() || outputMp4File.length() < 32L || !isAlreadyIsoMp4(outputMp4File)) {
                return RemuxOutcome.Failed("Platform-MediaMuxer erzeugte keine gültige MP4-Datei")
            }

            RemuxOutcome.RemuxedToMp4(
                outputFile = outputMp4File,
                bytesWritten = outputMp4File.length(),
                videoSamples = videoCount,
                audioSamples = audioCount
            )
        } catch (e: Throwable) {
            RemuxOutcome.Failed("Platform-Remux fehlgeschlagen: ${e.message ?: e::class.java.simpleName}")
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
        }
    }

    /**
     * Bridges Media3 [TsExtractor] output to [Mp4Muxer]:
     * - Handles `TrackOutput.sampleMetadata` trailing `offset` contract required by H.264/H.265 readers.
     * - Synchronizes audio & video timelines to a shared `basePtsUs` starting at 0 µs.
     * - Smooths MPEG-TS PCR/PTS discontinuities while preserving B-frame PTS ordering.
     * - Drops leading non-keyframe video frames so the resulting `.mp4` opens immediately on a clean keyframe.
     */
    private class Media3MuxingExtractorOutput(
        private val muxer: Mp4Muxer
    ) : ExtractorOutput {

        private data class PendingSample(
            val track: RemuxTrackOutput,
            val data: ByteArray,
            val rawPtsUs: Long,
            val flags: Int
        )

        private val tracks = LinkedHashMap<Int, RemuxTrackOutput>()
        private val pendingSamples = ArrayList<PendingSample>(MAX_INITIAL_BUFFER_SAMPLES)
        private var basePtsUs: Long = C.TIME_UNSET
        private var hasStartedFlushing = false

        var videoSamplesWritten: Int = 0
            private set
        var audioSamplesWritten: Int = 0
            private set

        override fun track(id: Int, type: Int): TrackOutput {
            return tracks.getOrPut(id) {
                RemuxTrackOutput(trackId = id, declaredType = type)
            }
        }

        override fun endTracks() {
            // Tracks may still emit their first Format lazily on the first parsed AU/ADTS frame.
        }

        override fun seekMap(seekMap: SeekMap) {
            // Sequential full-file demux; SeekMap not needed.
        }

        fun flushAllPending() {
            if (pendingSamples.isEmpty()) return
            resolveBasePtsIfNeeded()
            hasStartedFlushing = true
            for (sample in pendingSamples) {
                emitSampleToMuxer(sample.track, sample.data, sample.rawPtsUs, sample.flags)
            }
            pendingSamples.clear()
        }

        private fun resolveBasePtsIfNeeded() {
            if (basePtsUs != C.TIME_UNSET) return

            // Prefer the first video keyframe timestamp so video + audio start together cleanly
            val firstVideoKeyframePts = pendingSamples.firstOrNull {
                it.track.isVideo && (it.flags and C.BUFFER_FLAG_KEY_FRAME) != 0 && it.rawPtsUs != C.TIME_UNSET
            }?.rawPtsUs

            val minAnyPts = pendingSamples
                .asSequence()
                .map { it.rawPtsUs }
                .filter { it != C.TIME_UNSET }
                .minOrNull()

            basePtsUs = firstVideoKeyframePts ?: minAnyPts ?: 0L
        }

        private fun shouldFlushBufferedSamples(): Boolean {
            if (pendingSamples.size >= MAX_INITIAL_BUFFER_SAMPLES) return true
            val activeTracks = tracks.values.filter { it.muxerTrackToken != null }
            if (activeTracks.isEmpty()) return false
            val hasVideo = activeTracks.any { it.isVideo }
            val hasAudio = activeTracks.any { it.isAudio }
            val videoHasKeyframe = pendingSamples.any {
                it.track.isVideo && (it.flags and C.BUFFER_FLAG_KEY_FRAME) != 0
            }
            val audioHasSample = pendingSamples.any { it.track.isAudio }
            return when {
                hasVideo && hasAudio -> videoHasKeyframe && audioHasSample
                hasVideo -> videoHasKeyframe && pendingSamples.size >= 16
                else -> pendingSamples.size >= 16
            }
        }

        private fun onTrackSample(
            track: RemuxTrackOutput,
            data: ByteArray,
            rawPtsUs: Long,
            flags: Int
        ) {
            if (track.muxerTrackToken == null || data.isEmpty() || rawPtsUs == C.TIME_UNSET) return

            if (!hasStartedFlushing) {
                pendingSamples.add(PendingSample(track, data, rawPtsUs, flags))
                if (shouldFlushBufferedSamples()) {
                    flushAllPending()
                }
            } else {
                emitSampleToMuxer(track, data, rawPtsUs, flags)
            }
        }

        private fun emitSampleToMuxer(
            track: RemuxTrackOutput,
            data: ByteArray,
            rawPtsUs: Long,
            flags: Int
        ) {
            val token = track.muxerTrackToken ?: return
            if (rawPtsUs == C.TIME_UNSET || data.isEmpty()) return

            // For video tracks, skip leading non-keyframe P/B frames until the first keyframe
            if (track.isVideo && !track.seenFirstKeyframe) {
                val isKey = (flags and C.BUFFER_FLAG_KEY_FRAME) != 0
                if (!isKey) {
                    track.droppedLeadingVideoFrames++
                    if (track.droppedLeadingVideoFrames < MAX_VIDEO_FRAMES_WITHOUT_KEYFRAME) {
                        return
                    }
                }
                track.seenFirstKeyframe = true
            }

            // Skip audio samples significantly earlier than the chosen video keyframe start
            if (track.isAudio && basePtsUs != C.TIME_UNSET && rawPtsUs < basePtsUs - 50_000L && track.maxRawPtsUs == C.TIME_UNSET) {
                return
            }

            val adjustedRawPtsUs = track.adjustForDiscontinuity(rawPtsUs)
            if (basePtsUs == C.TIME_UNSET) {
                basePtsUs = adjustedRawPtsUs
            }
            val presentationTimeUs = (adjustedRawPtsUs - basePtsUs).coerceAtLeast(0L)

            val bufferFlags = if ((flags and C.BUFFER_FLAG_KEY_FRAME) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }

            val bufferInfo = MediaCodec.BufferInfo().apply {
                set(0, data.size, presentationTimeUs, bufferFlags)
            }
            val byteBuffer = ByteBuffer.wrap(data)

            val written = runCatching {
                muxer.writeSampleData(token, byteBuffer, bufferInfo)
                true
            }.getOrDefault(false)

            if (written) {
                if (track.isVideo) videoSamplesWritten++ else if (track.isAudio) audioSamplesWritten++
            }
        }

        private inner class RemuxTrackOutput(
            val trackId: Int,
            val declaredType: Int
        ) : TrackOutput {

            var format: Format? = null
            var muxerTrackToken: Muxer.TrackToken? = null
            var isVideo: Boolean = declaredType == C.TRACK_TYPE_VIDEO
            var isAudio: Boolean = declaredType == C.TRACK_TYPE_AUDIO
            var seenFirstKeyframe: Boolean = false
            var droppedLeadingVideoFrames: Int = 0

            var maxRawPtsUs: Long = C.TIME_UNSET
            private var discontinuityOffsetUs: Long = 0L

            private var sampleBuf = ByteArray(64 * 1024)
            private var sampleBufLen = 0

            fun adjustForDiscontinuity(rawPtsUs: Long): Long {
                val candidate = rawPtsUs + discontinuityOffsetUs
                if (maxRawPtsUs == C.TIME_UNSET) {
                    maxRawPtsUs = candidate
                    return candidate
                }
                val delta = candidate - maxRawPtsUs
                val defaultStepUs = if (isVideo) 40_000L else 23_220L
                val corrected = when {
                    delta < -BACKWARD_DISCONTINUITY_THRESHOLD_US -> {
                        val target = maxRawPtsUs + defaultStepUs
                        discontinuityOffsetUs += (target - candidate)
                        target
                    }
                    delta > FORWARD_DISCONTINUITY_THRESHOLD_US -> {
                        val target = maxRawPtsUs + defaultStepUs
                        discontinuityOffsetUs += (target - candidate)
                        target
                    }
                    else -> candidate
                }
                if (corrected > maxRawPtsUs) {
                    maxRawPtsUs = corrected
                }
                return corrected
            }

            override fun format(format: Format) {
                this.format = format
                val mime = format.sampleMimeType ?: return
                isVideo = MimeTypes.isVideo(mime)
                isAudio = MimeTypes.isAudio(mime)

                // Only mux supported video and audio tracks into MP4 (ignore teletext/ID3/SCTE/DVB subtitles)
                if (!isVideo && !isAudio) return
                if (muxerTrackToken != null) return

                val normalizedFormat = normalizeFormatForMp4(format, mime)
                val sortKey = if (isVideo) 0 else 1
                muxerTrackToken = runCatching {
                    muxer.addTrack(sortKey, normalizedFormat)
                }.getOrNull()
            }

            override fun sampleData(
                input: DataReader,
                length: Int,
                allowEndOfInput: Boolean,
                sampleDataPart: Int
            ): Int {
                if (length <= 0) return 0
                ensureCapacity(sampleBufLen + length)
                val read = input.read(sampleBuf, sampleBufLen, length)
                if (read == C.RESULT_END_OF_INPUT) {
                    if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                    throw EOFException()
                }
                sampleBufLen += read
                return read
            }

            override fun sampleData(
                data: ParsableByteArray,
                length: Int,
                sampleDataPart: Int
            ) {
                if (length <= 0) return
                ensureCapacity(sampleBufLen + length)
                data.readBytes(sampleBuf, sampleBufLen, length)
                sampleBufLen += length
            }

            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?
            ) {
                val safeOffset = offset.coerceIn(0, sampleBufLen)
                val sampleEnd = sampleBufLen - safeOffset
                val sampleStart = (sampleEnd - size).coerceAtLeast(0)
                val actualSize = (sampleEnd - sampleStart).coerceAtLeast(0)

                val sampleBytes = if (actualSize > 0 && muxerTrackToken != null) {
                    sampleBuf.copyOfRange(sampleStart, sampleEnd)
                } else {
                    ByteArray(0)
                }

                // Retain trailing `offset` bytes belonging to the next access unit
                if (safeOffset > 0 && sampleEnd in 0..sampleBufLen) {
                    System.arraycopy(sampleBuf, sampleEnd, sampleBuf, 0, safeOffset)
                    sampleBufLen = safeOffset
                } else {
                    sampleBufLen = 0
                }

                if (sampleBytes.isNotEmpty()) {
                    onTrackSample(this, sampleBytes, timeUs, flags)
                }
            }

            private fun ensureCapacity(required: Int) {
                if (required <= sampleBuf.size) return
                val nextSize = maxOf(required, sampleBuf.size * 2)
                sampleBuf = sampleBuf.copyOf(nextSize)
            }

            private fun normalizeFormatForMp4(raw: Format, mime: String): Format {
                // Ensure safe non-zero video dimensions if elementary stream parser omitted them
                if (MimeTypes.isVideo(mime) && (raw.width <= 0 || raw.height <= 0)) {
                    return raw.buildUpon()
                        .setWidth(if (raw.width > 0) raw.width else 1920)
                        .setHeight(if (raw.height > 0) raw.height else 1080)
                        .build()
                }
                return raw
            }
        }
    }

    private fun copyFile(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        BufferedInputStream(FileInputStream(source), 64 * 1024).use { input ->
            BufferedOutputStream(FileOutputStream(destination), 64 * 1024).use { output ->
                val buf = ByteArray(64 * 1024)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    output.write(buf, 0, read)
                }
                output.flush()
            }
        }
    }

    private fun copyFileToStream(source: File, destination: OutputStream): Long {
        var total = 0L
        BufferedInputStream(FileInputStream(source), 64 * 1024).use { input ->
            val buf = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                destination.write(buf, 0, read)
                total += read
            }
            destination.flush()
        }
        return total
    }
}
