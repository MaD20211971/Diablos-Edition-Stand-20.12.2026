package com.example.player.timeshift

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Metadaten eines einzelnen HLS-Segments im lokalen FIFO-Ringbuffer.
 */
data class HlsRingSegment(
    val id: String,
    val sequence: Long,
    val file: File,
    val durationSec: Double,
    val sizeBytes: Long,
    val programDateTime: String? = null,
    val mapAssetId: String? = null,
    val keyLineRewritten: String? = null,
    val isDiscontinuity: Boolean = false
)

/**
 * Hilfsdatei für HLS-Streams (`#EXT-X-MAP` Init-Segment oder AES-128 `#EXT-X-KEY`).
 */
data class HlsAuxAsset(
    val id: String,
    val file: File,
    val contentType: String,
    val sizeBytes: Long
)

/**
 * Metadaten eines kontinuierlichen MPEG-TS/HTTP-Chunks im lokalen FIFO-Ringbuffer.
 */
data class StreamRingChunk(
    val index: Long,
    val file: File,
    val startByteOffset: Long,
    var sizeBytes: Long,
    val createdAtMs: Long,
    var lastUpdatedAtMs: Long
) {
    val endByteOffset: Long get() = startByteOffset + sizeBytes
}

/**
 * Snapshot des aktuellen Ringbuffer-Speicherzustands.
 */
data class RingBufferStats(
    val usedBytes: Long,
    val limitBytes: Long,
    val segmentCount: Int,
    val evictedCount: Int,
    val bufferedDurationMs: Long,
    val firstMediaSequence: Long,
    val totalStreamBytesWritten: Long,
    val oldestAvailableByteOffset: Long
)

/**
 * Thread-sicherer, dateibasierter FIFO-Ringbuffer unter `cacheDir/timeshift/`.
 *
 * Unterstützt zwei Betriebsarten:
 * 1. **HLS-Segment-Modus**: Speichert einzelne Media-Segmente (`.ts`/`.m4s`/`.aac`) samt
 *    Init-/Key-Assets und löscht bei Erreichen des Limits (5 GB Standard / 1 GB TV Light
 *    oder < Reserve auf dem Dateisystem) automatisch die ältesten Segmente (FIFO).
 * 2. **Chunk-Modus**: Schreibt kontinuierliche HTTP/MPEG-TS-Streams in feste Chunk-Dateien
 *    (2 MB Standard / 1 MB TV Light) mit Byte-Offset-Index für nahtloses Lesen, Pause/Resume
 *    und Offset-Sprünge über bereits bereinigte FIFO-Grenzen hinweg.
 */
class TimeshiftRingBufferStore(
    val rootDir: File,
    private val limitBytes: Long,
    private val minFreeDiskReserveBytes: Long,
    private val chunkTargetBytes: Long,
    private val availableSpaceProvider: (File) -> Long = { dir ->
        runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
    }
) {
    private val lock = Any()

    // HLS state
    private val hlsSegments = ArrayDeque<HlsRingSegment>()
    private val hlsAuxAssets = LinkedHashMap<String, HlsAuxAsset>()
    private var nextHlsSequence: Long = 0L
    private var totalHlsDurationSec: Double = 0.0

    // Continuous stream chunk state
    private val streamChunks = ArrayDeque<StreamRingChunk>()
    private var activeChunkOutput: FileOutputStream? = null
    private var activeChunk: StreamRingChunk? = null
    private var nextChunkIndex: Long = 1L
    private var totalStreamBytesWritten: Long = 0L
    private var streamStartedAtMs: Long = 0L

    // Shared metrics
    private var usedBytes: Long = 0L
    private var evictedCount: Int = 0
    private var closed: Boolean = false

    init {
        ensureDirectory()
    }

    /**
     * Erzeugt den Timeshift-Ordner, falls er noch nicht existiert.
     */
    fun ensureDirectory(): Boolean {
        return try {
            if (!rootDir.exists()) {
                rootDir.mkdirs()
            }
            rootDir.exists() && rootDir.isDirectory
        } catch (t: Throwable) {
            safeLogWarn("Konnte Timeshift-Ordner nicht anlegen: ${t.message}")
            false
        }
    }

    /**
     * Schreibt ein vollständiges HLS-Media-Segment atomar in `cacheDir/timeshift/` und
     * führt direkt anschließend eine FIFO-Bereinigung durch.
     */
    fun writeHlsSegment(
        id: String,
        bytes: ByteArray,
        durationSec: Double,
        extension: String,
        programDateTime: String? = null,
        mapAssetId: String? = null,
        keyLineRewritten: String? = null,
        isDiscontinuity: Boolean = false
    ): HlsRingSegment? {
        val safeId = sanitizeSegmentId(id) ?: return null
        val safeExt = sanitizeExtension(extension, fallback = "ts")
        if (bytes.isEmpty()) return null

        synchronized(lock) {
            if (closed || !ensureDirectory()) return null
            evictForIncomingBytesLocked(bytes.size.toLong())

            val finalFile = resolveChildSafely(rootDir, "seg_${safeId}.$safeExt") ?: return null
            val tempFile = resolveChildSafely(rootDir, "seg_${safeId}.tmp") ?: return null
            try {
                FileOutputStream(tempFile).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                }
                if (finalFile.exists()) {
                    safeDeleteFile(finalFile)
                }
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    safeDeleteFile(tempFile)
                }
            } catch (t: Throwable) {
                safeDeleteFile(tempFile)
                safeDeleteFile(finalFile)
                safeLogWarn("Fehler beim Schreiben von HLS-Segment $safeId: ${t.message}")
                return null
            }

            val seq = nextHlsSequence++
            val entry = HlsRingSegment(
                id = safeId,
                sequence = seq,
                file = finalFile,
                durationSec = durationSec.coerceAtLeast(0.1),
                sizeBytes = bytes.size.toLong(),
                programDateTime = programDateTime,
                mapAssetId = mapAssetId,
                keyLineRewritten = keyLineRewritten,
                isDiscontinuity = isDiscontinuity
            )
            hlsSegments.addLast(entry)
            usedBytes += entry.sizeBytes
            totalHlsDurationSec += entry.durationSec
            enforceFifoLimitLocked()
            return entry
        }
    }

    /**
     * Speichert Hilfsdateien (`#EXT-X-MAP` Init-Segment oder AES-128 Key) innerhalb des
     * Timeshift-Ordners.
     */
    fun writeHlsAuxAsset(
        id: String,
        bytes: ByteArray,
        extension: String,
        contentType: String
    ): HlsAuxAsset? {
        val safeId = sanitizeSegmentId(id) ?: return null
        val safeExt = sanitizeExtension(extension, fallback = "bin")
        if (bytes.isEmpty()) return null

        synchronized(lock) {
            if (closed || !ensureDirectory()) return null
            hlsAuxAssets[safeId]?.let { return it }

            evictForIncomingBytesLocked(bytes.size.toLong())
            val target = resolveChildSafely(rootDir, "aux_${safeId}.$safeExt") ?: return null
            try {
                FileOutputStream(target).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                }
            } catch (t: Throwable) {
                safeDeleteFile(target)
                safeLogWarn("Fehler beim Schreiben von HLS-Asset $safeId: ${t.message}")
                return null
            }
            val asset = HlsAuxAsset(
                id = safeId,
                file = target,
                contentType = contentType,
                sizeBytes = bytes.size.toLong()
            )
            hlsAuxAssets[safeId] = asset
            usedBytes += asset.sizeBytes
            return asset
        }
    }

    fun getHlsSegmentsSnapshot(): Pair<List<HlsRingSegment>, Long> {
        synchronized(lock) {
            val firstSeq = hlsSegments.firstOrNull()?.sequence ?: nextHlsSequence
            return hlsSegments.toList() to firstSeq
        }
    }

    fun getHlsSegmentFile(id: String): File? {
        val safeId = sanitizeSegmentId(id) ?: return null
        synchronized(lock) {
            return hlsSegments.firstOrNull { it.id == safeId }?.file?.takeIf { it.exists() }
        }
    }

    fun getHlsAuxAsset(id: String): HlsAuxAsset? {
        val safeId = sanitizeSegmentId(id) ?: return null
        synchronized(lock) {
            return hlsAuxAssets[safeId]?.takeIf { it.file.exists() }
        }
    }

    fun setInitialHlsSequenceIfEmpty(sequence: Long) {
        synchronized(lock) {
            if (hlsSegments.isEmpty() && nextHlsSequence == 0L && sequence > 0L) {
                nextHlsSequence = sequence
            }
        }
    }

    /**
     * Hängt Bytes eines kontinuierlichen Live-Streams (z. B. MPEG-TS) an die aktive
     * Chunk-Datei an und rotiert automatisch ab [chunkTargetBytes].
     */
    @Throws(IOException::class)
    fun appendStreamBytes(buffer: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        synchronized(lock) {
            if (closed || !ensureDirectory()) return
            val nowMs = System.currentTimeMillis()
            if (streamStartedAtMs == 0L) {
                streamStartedAtMs = nowMs
            }

            var remaining = length
            var currentOff = offset
            while (remaining > 0) {
                val chunk = activeChunk
                if (chunk == null || chunk.sizeBytes >= chunkTargetBytes) {
                    rotateChunkLocked(nowMs)
                }
                val currentChunk = activeChunk ?: throw IOException("Timeshift-Chunk nicht verfügbar")
                val spaceInChunk = (chunkTargetBytes - currentChunk.sizeBytes).coerceAtLeast(1L)
                val toWrite = min(remaining.toLong(), spaceInChunk).toInt()
                evictForIncomingBytesLocked(toWrite.toLong())

                val out = activeChunkOutput ?: throw IOException("Timeshift-Ausgabestream geschlossen")
                out.write(buffer, currentOff, toWrite)
                out.flush()

                currentChunk.sizeBytes += toWrite
                currentChunk.lastUpdatedAtMs = nowMs
                usedBytes += toWrite
                totalStreamBytesWritten += toWrite
                currentOff += toWrite
                remaining -= toWrite
            }
            enforceFifoLimitLocked()
        }
    }

    /**
     * Liest bis zu [length] Bytes ab [requestedByteOffset] aus dem kontinuierlichen
     * Chunk-Ringbuffer. Wurde der gewünschte Offset bereits per FIFO verworfen, wird
     * absturzsicher ab dem ältesten noch vorhandenen Chunk weitergelesen.
     */
    fun readStreamAtOffset(
        requestedByteOffset: Long,
        outBuffer: ByteArray,
        offset: Int = 0,
        length: Int = outBuffer.size - offset
    ): Pair<Int, Long> {
        if (length <= 0) return 0 to requestedByteOffset
        val targetFile: File
        val fileReadOffset: Long
        val actualByteOffset: Long
        val maxReadable: Long

        synchronized(lock) {
            if (streamChunks.isEmpty()) return 0 to requestedByteOffset
            val oldest = streamChunks.first()
            val clampedOffset = requestedByteOffset.coerceAtLeast(oldest.startByteOffset)
            if (clampedOffset >= totalStreamBytesWritten) {
                return 0 to clampedOffset
            }
            val chunk = streamChunks.firstOrNull {
                clampedOffset >= it.startByteOffset && clampedOffset < it.endByteOffset
            } ?: return 0 to clampedOffset

            targetFile = chunk.file
            fileReadOffset = clampedOffset - chunk.startByteOffset
            actualByteOffset = clampedOffset
            maxReadable = (chunk.sizeBytes - fileReadOffset).coerceAtMost(length.toLong())
        }

        if (maxReadable <= 0L) return 0 to actualByteOffset
        return try {
            RandomAccessFile(targetFile, "r").use { raf ->
                raf.seek(fileReadOffset)
                val read = raf.read(outBuffer, offset, maxReadable.toInt())
                if (read > 0) read to actualByteOffset else 0 to actualByteOffset
            }
        } catch (t: Throwable) {
            safeLogWarn("Lesefehler im Timeshift-Chunk ${targetFile.name}: ${t.message}")
            0 to actualByteOffset
        }
    }

    fun getOldestAvailableByteOffset(): Long = synchronized(lock) {
        streamChunks.firstOrNull()?.startByteOffset ?: 0L
    }

    fun getTotalStreamBytesWritten(): Long = synchronized(lock) {
        totalStreamBytesWritten
    }

    /**
     * Liefert einen geschätzten Byte-Offset für einen Zeitsprung in kontinuierlichen Streams.
     */
    fun estimateByteOffsetForSecondsAgo(secondsAgo: Long): Long = synchronized(lock) {
        val oldest = streamChunks.firstOrNull() ?: return@synchronized 0L
        val elapsedSec = ((System.currentTimeMillis() - streamStartedAtMs).coerceAtLeast(1_000L)) / 1_000.0
        val avgBytesPerSec = (totalStreamBytesWritten / elapsedSec).coerceAtLeast(64_000.0)
        val deltaBytes = (secondsAgo.coerceAtLeast(0L) * avgBytesPerSec).toLong()
        (totalStreamBytesWritten - deltaBytes).coerceIn(oldest.startByteOffset, totalStreamBytesWritten)
    }

    /**
     * Schätzt die aktuell gepufferte Dauer für kontinuierliche Streams (in ms).
     */
    fun estimateChunkBufferedDurationMs(): Long = synchronized(lock) {
        val oldest = streamChunks.firstOrNull() ?: return@synchronized 0L
        val newest = streamChunks.lastOrNull() ?: return@synchronized 0L
        (newest.lastUpdatedAtMs - oldest.createdAtMs).coerceAtLeast(0L)
    }

    fun getStats(): RingBufferStats = synchronized(lock) {
        val bufferedDurationMs = if (hlsSegments.isNotEmpty()) {
            (totalHlsDurationSec * 1_000.0).toLong()
        } else {
            estimateChunkBufferedDurationMs()
        }
        val segmentCount = if (hlsSegments.isNotEmpty()) hlsSegments.size else streamChunks.size
        RingBufferStats(
            usedBytes = usedBytes,
            limitBytes = limitBytes,
            segmentCount = segmentCount,
            evictedCount = evictedCount,
            bufferedDurationMs = bufferedDurationMs,
            firstMediaSequence = hlsSegments.firstOrNull()?.sequence ?: nextHlsSequence,
            totalStreamBytesWritten = totalStreamBytesWritten,
            oldestAvailableByteOffset = streamChunks.firstOrNull()?.startByteOffset ?: 0L
        )
    }

    /**
     * Schließt alle offenen Dateiströme und löscht sämtliche Dateien innerhalb von
     * `cacheDir/timeshift/` fehlertolerant.
     */
    fun closeAndClearAll() {
        synchronized(lock) {
            closed = true
            closeActiveChunkStreamLocked()
            hlsSegments.clear()
            hlsAuxAssets.clear()
            streamChunks.clear()
            usedBytes = 0L
            totalHlsDurationSec = 0.0
            totalStreamBytesWritten = 0L
            activeChunk = null
            deleteDirectoryContentsSafely(rootDir)
            if (rootDir.name.startsWith(SESSION_DIR_PREFIX)) {
                safeDeleteFile(rootDir)
            }
        }
    }

    private fun rotateChunkLocked(nowMs: Long) {
        closeActiveChunkStreamLocked()
        val idx = nextChunkIndex++
        val name = String.format("chunk_%06d.ts", idx)
        val file = resolveChildSafely(rootDir, name) ?: return
        val chunk = StreamRingChunk(
            index = idx,
            file = file,
            startByteOffset = totalStreamBytesWritten,
            sizeBytes = 0L,
            createdAtMs = nowMs,
            lastUpdatedAtMs = nowMs
        )
        activeChunkOutput = FileOutputStream(file, false)
        activeChunk = chunk
        streamChunks.addLast(chunk)
    }

    private fun closeActiveChunkStreamLocked() {
        try {
            activeChunkOutput?.flush()
        } catch (_: Throwable) {
        }
        try {
            activeChunkOutput?.close()
        } catch (_: Throwable) {
        }
        activeChunkOutput = null
    }

    private fun evictForIncomingBytesLocked(incomingBytes: Long) {
        val safeIncoming = incomingBytes.coerceAtLeast(0L)
        while (usedBytes + safeIncoming > limitBytes && canEvictOldestLocked()) {
            evictOldestLocked()
        }
        // Zusätzlicher Speicherplatz-Wächter gegen volllaufenden Gerätespeicher
        if (minFreeDiskReserveBytes > 0L) {
            var guardIterations = 0
            while (guardIterations < 64 && canEvictOldestLocked()) {
                val usable = availableSpaceProvider(rootDir)
                if (usable >= minFreeDiskReserveBytes + safeIncoming) break
                evictOldestLocked()
                guardIterations++
            }
        }
    }

    private fun enforceFifoLimitLocked() {
        while (usedBytes > limitBytes && canEvictOldestLocked()) {
            evictOldestLocked()
        }
    }

    private fun canEvictOldestLocked(): Boolean {
        return hlsSegments.isNotEmpty() || streamChunks.size > 1
    }

    private fun evictOldestLocked() {
        if (hlsSegments.isNotEmpty()) {
            val oldest = hlsSegments.removeFirst()
            usedBytes = (usedBytes - oldest.sizeBytes).coerceAtLeast(0L)
            totalHlsDurationSec = (totalHlsDurationSec - oldest.durationSec).coerceAtLeast(0.0)
            evictedCount++
            safeDeleteFile(oldest.file)
            pruneUnusedAuxAssetsLocked()
            return
        }
        if (streamChunks.size > 1) {
            val oldest = streamChunks.removeFirst()
            if (oldest !== activeChunk) {
                usedBytes = (usedBytes - oldest.sizeBytes).coerceAtLeast(0L)
                evictedCount++
                safeDeleteFile(oldest.file)
            }
        }
    }

    private fun pruneUnusedAuxAssetsLocked() {
        if (hlsAuxAssets.size <= 4) return
        val referencedMaps = hlsSegments.mapNotNullTo(mutableSetOf()) { it.mapAssetId }
        val referencedKeys = hlsSegments.mapNotNullTo(mutableSetOf()) { seg ->
            seg.keyLineRewritten?.substringAfter("/key/", "")?.substringBefore("\"")
        }
        val iterator = hlsAuxAssets.entries.iterator()
        while (iterator.hasNext()) {
            val (id, asset) = iterator.next()
            if (id !in referencedMaps && id !in referencedKeys) {
                usedBytes = (usedBytes - asset.sizeBytes).coerceAtLeast(0L)
                safeDeleteFile(asset.file)
                iterator.remove()
            }
        }
    }

    private fun resolveChildSafely(parent: File, fileName: String): File? {
        return try {
            val canonicalParent = parent.canonicalFile
            val candidate = File(canonicalParent, fileName).canonicalFile
            if (candidate.parentFile == canonicalParent) candidate else null
        } catch (t: Throwable) {
            safeLogWarn("Ungültiger Timeshift-Dateipfad '$fileName': ${t.message}")
            null
        }
    }

    companion object {
        private const val TAG = "TimeshiftRingBuffer"
        const val FOLDER_NAME = "timeshift"
        const val SESSION_DIR_PREFIX = "s_"

        fun resolveTimeshiftDir(context: Context): File = File(context.cacheDir, FOLDER_NAME)

        fun resolveSessionDir(context: Context, sessionKey: String): File {
            val safeKey = sanitizeSegmentId(sessionKey) ?: "default"
            return File(resolveTimeshiftDir(context), "$SESSION_DIR_PREFIX$safeKey")
        }

        /**
         * Löscht zuverlässig und fehlertolerant den gesamten Inhalt von `cacheDir/timeshift/`.
         */
        fun clearDirectory(context: Context): Int {
            return deleteDirectoryContentsSafely(resolveTimeshiftDir(context))
        }

        fun deleteDirectoryContentsSafely(dir: File): Int {
            var deletedCount = 0
            try {
                if (!dir.exists()) return 0
                val children = dir.listFiles() ?: return 0
                for (child in children) {
                    try {
                        if (child.isDirectory) {
                            deletedCount += deleteDirectoryContentsSafely(child)
                            if (child.delete()) deletedCount++
                        } else {
                            if (child.delete()) deletedCount++
                        }
                    } catch (t: Throwable) {
                        safeLogWarn("Konnte Timeshift-Datei nicht löschen (${child.name}): ${t.message}")
                    }
                }
            } catch (t: Throwable) {
                safeLogWarn("Fehler beim Leeren von ${dir.absolutePath}: ${t.message}")
            }
            return deletedCount
        }

        internal fun sanitizeSegmentId(raw: String): String? {
            val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            return cleaned.takeIf { it.isNotEmpty() && it.length <= 64 }
        }

        private fun sanitizeExtension(raw: String, fallback: String): String {
            val cleaned = raw.trim().trimStart('.').lowercase().replace(Regex("[^a-z0-9]"), "")
            return cleaned.takeIf { it.isNotEmpty() && it.length <= 6 } ?: fallback
        }

        private fun safeDeleteFile(file: File) {
            try {
                if (file.exists()) {
                    file.delete()
                }
            } catch (t: Throwable) {
                safeLogWarn("Löschfehler bei ${file.name}: ${t.message}")
            }
        }

        private fun safeLogWarn(message: String) {
            try {
                Log.w(TAG, message)
            } catch (_: Throwable) {
                // JVM Unit-Test-Umgebung
            }
        }
    }
}
