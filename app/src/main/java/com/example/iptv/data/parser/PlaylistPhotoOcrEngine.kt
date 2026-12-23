package com.example.iptv.data.parser

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% On-Device Photo & Screenshot IPTV Import Engine.
 * Uses Google ML Kit Text Recognition (OCR) + Barcode/QR Scanning locally on the device
 * so private IPTV credentials (Xtream logins, MAC portals, M3U links) never leave the phone.
 */
object PlaylistPhotoOcrEngine {

    private const val TAG = "PlaylistPhotoOcrEngine"
    private const val TEMP_CAMERA_DIR = "iptv_photo_imports"

    data class PhotoScanResult(
        val normalizedText: String,
        val rawText: String,
        val qrPayloads: List<String>,
        val processedImagesCount: Int,
        val failedImagesCount: Int = 0
    )

    /**
     * Returns true when the device has any usable camera hardware (false on typical Android TV boxes).
     */
    fun hasCameraHardware(context: Context): Boolean {
        val pm = context.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
            pm.hasSystemFeature(PackageManager.FEATURE_CAMERA)
    }

    /**
     * Creates a temporary JPEG file in cacheDir and exposes it via the app's FileProvider
     * for ActivityResultContracts.TakePicture().
     */
    fun createTempCameraImageUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, TEMP_CAMERA_DIR).apply { mkdirs() }
        val file = File(dir, "iptv_scan_${System.currentTimeMillis()}.jpg")
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        return file to uri
    }

    /**
     * Removes temporary camera capture files after OCR processing.
     */
    fun cleanupTempCameraFiles(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, TEMP_CAMERA_DIR)
            dir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    /**
     * Scans 1..N image URIs (camera capture, gallery photos, screenshots) using on-device
     * OCR + QR/Barcode detection and returns normalized IPTV text ready for [PlaylistImportExtractor].
     */
    suspend fun scanImageUris(context: Context, uris: List<Uri>): PhotoScanResult = withContext(Dispatchers.Default) {
        if (uris.isEmpty()) {
            return@withContext PhotoScanResult(
                normalizedText = "",
                rawText = "",
                qrPayloads = emptyList(),
                processedImagesCount = 0
            )
        }

        val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val barcodeScanner = BarcodeScanning.getClient()

        val collectedRawSegments = mutableListOf<String>()
        val collectedQrPayloads = LinkedHashSet<String>()
        var processed = 0
        var failed = 0

        try {
            for (uri in uris) {
                try {
                    val inputImage = withContext(Dispatchers.IO) {
                        InputImage.fromFilePath(context, uri)
                    }

                    // 1. QR / Barcode scan
                    val barcodes = runCatching { barcodeScanner.process(inputImage).awaitResult() }
                        .onFailure { Log.w(TAG, "Barcode scan failed for $uri: ${it.message}") }
                        .getOrDefault(emptyList())

                    for (barcode in barcodes) {
                        val payload = barcode.rawValue?.trim()
                        if (!payload.isNullOrBlank()) {
                            collectedQrPayloads.add(payload)
                        }
                    }

                    // 2. Text Recognition (OCR)
                    val visionText = runCatching { textRecognizer.process(inputImage).awaitResult() }
                        .onFailure { Log.w(TAG, "OCR failed for $uri: ${it.message}") }
                        .getOrNull()

                    val ocrBlockText = visionText?.text?.trim().orEmpty()
                    if (ocrBlockText.isNotBlank()) {
                        collectedRawSegments.add(ocrBlockText)
                    }
                    processed++
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load/scan image $uri: ${e.message}")
                    failed++
                }
            }
        } finally {
            runCatching { textRecognizer.close() }
            runCatching { barcodeScanner.close() }
        }

        val combinedRaw = buildString {
            if (collectedQrPayloads.isNotEmpty()) {
                collectedQrPayloads.forEach { qr ->
                    appendLine(qr)
                }
                if (collectedRawSegments.isNotEmpty()) {
                    appendLine()
                }
            }
            collectedRawSegments.forEachIndexed { idx, block ->
                if (idx > 0) appendLine("\n")
                append(block)
            }
        }.trim()

        val normalized = normalizeIptvOcrText(combinedRaw)

        PhotoScanResult(
            normalizedText = normalized,
            rawText = combinedRaw,
            qrPayloads = collectedQrPayloads.toList(),
            processedImagesCount = processed,
            failedImagesCount = failed
        )
    }

    /**
     * Cleans typical OCR artifacts from photographed monitors/TVs and screenshots:
     * - Repairs broken http:// / https:// schemes (e.g. "ht tp : //", "http;//", "https: / /")
     * - Removes accidental spaces inside URLs, ports, paths, and query parameters
     * - Rejoins URLs wrapped across consecutive lines
     * - Repairs common hex confusions in MAC addresses (e.g. "00:1A:79:O4:1B:C2", "00.1A.79...")
     */
    fun normalizeIptvOcrText(raw: String): String {
        if (raw.isBlank()) return ""

        // Step 1: Normalize line breaks & invisible whitespace
        val rawLines = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ')
            .lines()
            .map { line -> fixCommonLineArtifacts(line.trim()) }
            .filter { it.isNotBlank() }

        if (rawLines.isEmpty()) return ""

        // Step 2: Rejoin wrapped URL continuations (e.g., line ends with /, ?, &, =, - or URL fragment continues)
        val mergedLines = mutableListOf<String>()
        for (line in rawLines) {
            val prev = mergedLines.lastOrNull()
            if (prev != null && shouldJoinUrlContinuation(prev, line)) {
                mergedLines[mergedLines.lastIndex] = prev + line.trim()
            } else {
                mergedLines.add(line)
            }
        }

        // Step 3: Repair MAC addresses & URL spacing per line
        return mergedLines.joinToString("\n") { line ->
            val withUrlFixed = repairUrlsInLine(line)
            repairMacAddressesInLine(withUrlFixed)
        }
    }

    private fun fixCommonLineArtifacts(line: String): String {
        var s = line
        // Repair mangled HTTP/HTTPS prefixes
        s = s.replace(Regex("(?i)\\bh\\s*t\\s*t\\s*p\\s*(s)?\\s*[:;]\\s*/\\s*/\\s*")) { m ->
            val isHttps = m.groupValues[1].equals("s", ignoreCase = true)
            if (isHttps) "https://" else "http://"
        }
        // Handle "http//domain" missing colon
        s = s.replace(Regex("(?i)\\b(https?)//")) { m ->
            "${m.groupValues[1].lowercase()}://"
        }
        // Normalize fullwidth colons / smart quotes / dashes
        s = s.replace('：', ':')
            .replace('／', '/')
            .replace('–', '-')
            .replace('—', '-')
            .replace("“", "\"")
            .replace("”", "\"")
        return s
    }

    private fun shouldJoinUrlContinuation(prev: String, next: String): Boolean {
        val prevLower = prev.lowercase()
        val hasUrlStart = prevLower.contains("http://") || prevLower.contains("https://")
        if (!hasUrlStart) return false

        val nextTrimmed = next.trim()
        val nextLower = nextTrimmed.lowercase()

        // Never merge if the next line starts a new labeled field or a new URL/MAC
        val startsNewField = nextLower.startsWith("http://") ||
            nextLower.startsWith("https://") ||
            nextLower.startsWith("mac") ||
            nextLower.startsWith("portal") ||
            nextLower.startsWith("host") ||
            nextLower.startsWith("server") ||
            nextLower.startsWith("url") ||
            nextLower.startsWith("user") ||
            nextLower.startsWith("pass") ||
            nextLower.startsWith("exp") ||
            nextLower.startsWith("valid") ||
            nextLower.startsWith("00:1a:79") ||
            nextLower.startsWith("00-1a-79") ||
            nextTrimmed.contains(": ")

        if (startsNewField) return false

        // Join when previous line ends cleanly mid-URL or next line clearly continues query/path
        val prevEndsMidUrl = prev.endsWith("/") ||
            prev.endsWith("?") ||
            prev.endsWith("&") ||
            prev.endsWith("=") ||
            prev.endsWith(":") ||
            prev.endsWith(".") ||
            prev.endsWith("-") ||
            prev.endsWith("_")

        val nextLooksLikeUrlTail = !nextTrimmed.contains(' ') && (
            nextTrimmed.startsWith("/") ||
                nextTrimmed.startsWith("?") ||
                nextTrimmed.startsWith("&") ||
                nextLower.contains("username=") ||
                nextLower.contains("password=") ||
                nextLower.contains("type=m3u") ||
                nextLower.contains("output=") ||
                nextLower.endsWith(".m3u") ||
                nextLower.endsWith(".m3u8")
            )

        return prevEndsMidUrl || nextLooksLikeUrlTail
    }

    private fun repairUrlsInLine(line: String): String {
        val urlStartIdx = Regex("(?i)https?://").find(line)?.range?.first ?: return line
        val prefix = line.substring(0, urlStartIdx)
        var urlPart = line.substring(urlStartIdx)

        // Remove accidental spaces around URL punctuation: dots, colons, slashes, ?, &, =
        urlPart = urlPart
            .replace(Regex("\\s*:\\s*(?=[0-9])"), ":")
            .replace(Regex("\\s*\\.\\s*"), ".")
            .replace(Regex("\\s*/\\s*"), "/")
            .replace(Regex("\\s*\\?\\s*"), "?")
            .replace(Regex("\\s*&\\s*"), "&")
            .replace(Regex("\\s*=\\s*"), "=")

        return prefix + urlPart
    }

    private fun repairMacAddressesInLine(line: String): String {
        // Match 6 pairs of hex-like characters (allowing OCR-confused O/o/I/l/S) separated by : - . ; or spaces
        val macCandidateRegex = Regex(
            "(?i)(?<![0-9A-Za-z])([0-9A-Fa-fOoIil]{2})[:\\-.;\\s]([0-9A-Fa-fOoIil]{2})[:\\-.;\\s]([0-9A-Fa-fOoIil]{2})[:\\-.;\\s]([0-9A-Fa-fOoIil]{2})[:\\-.;\\s]([0-9A-Fa-fOoIil]{2})[:\\-.;\\s]([0-9A-Fa-fOoIil]{2})(?![0-9A-Za-z])"
        )
        val lineHasMacContext = line.contains("mac", ignoreCase = true) ||
            line.contains("00:", ignoreCase = true) ||
            line.contains("00-", ignoreCase = true) ||
            line.contains("1a", ignoreCase = true) ||
            line.contains("79", ignoreCase = true) ||
            line.count { it == ':' } >= 4

        if (!lineHasMacContext) return line

        return macCandidateRegex.replace(line) { match ->
            val fixedPairs = (1..6).map { idx ->
                match.groupValues[idx]
                    .uppercase()
                    .replace('O', '0')
                    .replace('I', '1')
                    .replace('L', '1')
            }
            val joined = fixedPairs.joinToString(":")
            // Ensure every pair is strictly valid hex before replacing
            if (fixedPairs.all { it.length == 2 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }) {
                joined
            } else {
                match.value
            }
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            cont.cancel()
        }
    }
}
