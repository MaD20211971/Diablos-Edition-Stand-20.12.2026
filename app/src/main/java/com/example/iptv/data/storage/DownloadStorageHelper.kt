package com.example.iptv.data.storage

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DownloadStorageHelper {

    private const val TAG = "DownloadStorageHelper"
    const val SUBFOLDER = "MaDIPTVPublic"
    const val DISPLAY_FOLDER_PATH = "Download/$SUBFOLDER/"

    private const val PREFS_NAME = "iptv_download_storage_prefs"
    private const val KEY_SAF_TREE_URI = "saf_tree_uri"

    /**
     * Checks if write access to Download/MaDIPTVPublic/ is available.
     * - On Android 10+ (API 29+): MediaStore.Downloads natively grants write access to
     *   Download/MaDIPTVPublic/ without MANAGE_EXTERNAL_STORAGE (Google Play compliant).
     * - On Android 9 and below (API <= 28): checks WRITE_EXTERNAL_STORAGE runtime permission.
     */
    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true
        } else {
            hasLegacyStoragePermission(context)
        }
    }

    /**
     * Checks legacy storage permission (WRITE_EXTERNAL_STORAGE for Android 9 and below).
     */
    fun hasLegacyStoragePermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Persists a user-selected SAF folder tree URI with read/write permissions.
     */
    fun saveSafTreeUri(context: Context, uri: Uri): Boolean {
        return try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SAF_TREE_URI, uri.toString())
                .apply()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist SAF tree URI $uri: ${e.message}")
            false
        }
    }

    /**
     * Returns the persisted SAF tree URI if write permission is still held.
     */
    fun getPersistedSafTreeUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAF_TREE_URI, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return try {
            val uri = Uri.parse(raw)
            val granted = context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isWritePermission
            }
            if (granted) uri else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Builds an initial URI pointing the SAF folder picker to primary:Download on API 26+.
     */
    fun buildSafInitialDownloadUri(): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:Download"
                )
            }.getOrNull()
        } else {
            null
        }
    }

    /**
     * Requests legacy WRITE_EXTERNAL_STORAGE on Android 9 and below, or opens app settings
     * if invoked outside a Compose ActivityResult launcher.
     */
    fun requestStoragePermission(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && context is Activity) {
            ActivityCompat.requestPermissions(
                context,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                2001
            )
            return
        }
        try {
            val appSettingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(appSettingsIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot launch app settings: ${e.message}")
        }
    }

    data class OutputTarget(val outputStream: OutputStream, val actualFile: File)

    /**
     * Resolves or creates the primary Download/MaDIPTVPublic/ folder.
     * On Android 10+ (API 29+), files are written to /storage/emulated/0/Download/MaDIPTVPublic/
     * via MediaStore.Downloads in [openOutputStreamAndFile] without needing MANAGE_EXTERNAL_STORAGE.
     */
    fun getDownloadsDir(context: Context): File {
        // 1. Public Download/MaDIPTVPublic directory when directly writable (API <= 28 granted or direct path)
        if (hasStoragePermission(context)) {
            try {
                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val iptvDir = File(publicDownloads, SUBFOLDER)
                if (!iptvDir.exists()) {
                    iptvDir.mkdirs()
                }
                if (iptvDir.exists()) {
                    val testFile = File(iptvDir, ".write_probe_${System.currentTimeMillis()}")
                    if (testFile.createNewFile()) {
                        testFile.delete()
                        return iptvDir
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Direct public Download probe skipped (Scoped Storage): ${e.message}")
            }
        }

        // 2. On Android 10+ (API 29+), return the public Download/MaDIPTVPublic File path as target descriptor;
        //    openOutputStreamAndFile() writes directly into it via MediaStore.Downloads.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return File(publicDownloads, SUBFOLDER)
        }

        // 3. App-specific external Downloads directory fallback (Android <= 9 without permission yet)
        val appDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val fallbackDir = File(appDownloads, SUBFOLDER)
        if (!fallbackDir.exists()) {
            fallbackDir.mkdirs()
        }
        return fallbackDir
    }

    /**
     * Opens an OutputStream for writing to Download/MaDIPTVPublic/<fileName>.
     * - On Android 10+ (API 29+): writes directly into public Download/MaDIPTVPublic/ via MediaStore.Downloads
     *   (zero permissions required, 100% visible in system file managers).
     * - On Android <= 9: writes directly via FileOutputStream when WRITE_EXTERNAL_STORAGE is granted.
     * - Ultimate fallback: app-specific external Downloads directory.
     */
    fun openOutputStreamAndFile(context: Context, targetFile: File, mimeType: String = "video/mp4"): OutputTarget {
        // 1. Android 10+ (API 29+): Native MediaStore.Downloads directly into Download/MaDIPTVPublic/
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val subPath = if (targetFile.parentFile?.name.equals("Radio", ignoreCase = true)) {
                    "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER/Radio/"
                } else {
                    "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER/"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, targetFile.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, subPath)
                }
                val resolver = context.contentResolver
                val insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (insertedUri != null) {
                    val stream = resolver.openOutputStream(insertedUri, "w")
                    if (stream != null) {
                        val resolvedFile = resolveMediaStoreFile(context, insertedUri, targetFile, subPath)
                        return OutputTarget(stream, resolvedFile)
                    } else {
                        runCatching { resolver.delete(insertedUri, null, null) }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore.Downloads write failed for ${targetFile.name}: ${e.message}")
            }
        }

        // 2. Direct FileOutputStream (Android <= 9 with permission, or already-writable directory)
        try {
            targetFile.parentFile?.mkdirs()
            val stream = FileOutputStream(targetFile)
            return OutputTarget(stream, targetFile)
        } catch (e: Exception) {
            Log.w(TAG, "Direct FileOutputStream failed for ${targetFile.absolutePath}: ${e.message}. Using safe app external storage fallback...")
        }

        // 3. Ultimate fallback to app external Downloads directory (always writable)
        val appDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val fallbackFile = File(appDir, "$SUBFOLDER/${targetFile.name}")
        fallbackFile.parentFile?.mkdirs()
        val fallbackStream = FileOutputStream(fallbackFile)
        return OutputTarget(fallbackStream, fallbackFile)
    }

    private fun resolveMediaStoreFile(
        context: Context,
        uri: Uri,
        fallbackTarget: File,
        relativePath: String
    ): File {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (dataIdx >= 0) {
                        val dataPath = cursor.getString(dataIdx)
                        if (!dataPath.isNullOrBlank()) {
                            return File(dataPath)
                        }
                    }
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        val actualName = cursor.getString(nameIdx)
                        if (!actualName.isNullOrBlank()) {
                            val root = Environment.getExternalStorageDirectory()
                            return File(File(root, relativePath), actualName)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return fallbackTarget
    }

    /**
     * Opens an OutputStream for writing to the target file.
     */
    fun openOutputStream(context: Context, targetFile: File, mimeType: String = "video/mp4"): OutputStream {
        return openOutputStreamAndFile(context, targetFile, mimeType).outputStream
    }

    /**
     * Migrates files that were previously saved in the hidden app-specific directory
     * to public Download/MaDIPTVPublic/ as soon as write access is available.
     */
    fun migrateFallbackFiles(context: Context) {
        try {
            val appDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
            val fallbackDir = File(appDownloads, SUBFOLDER)
            if (!fallbackDir.exists() || !fallbackDir.isDirectory) return

            val files = fallbackDir.listFiles() ?: return
            for (f in files) {
                if (f.isFile && f.length() > 0) {
                    val mime = when {
                        f.name.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
                        f.name.endsWith(".aac", ignoreCase = true) -> "audio/aac"
                        else -> "video/mp4"
                    }
                    val targetDescriptor = File(
                        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUBFOLDER),
                        f.name
                    )
                    if (targetDescriptor.exists() && targetDescriptor.length() == f.length()) {
                        f.delete()
                        continue
                    }
                    val target = openOutputStreamAndFile(context, targetDescriptor, mime)
                    if (target.actualFile.absolutePath == f.absolutePath) {
                        runCatching { target.outputStream.close() }
                        return
                    }
                    target.outputStream.use { out ->
                        f.inputStream().use { input -> input.copyTo(out) }
                    }
                    if (target.actualFile.exists() && target.actualFile.length() > 0L) {
                        f.delete()
                        scanFileForDownloads(context, target.actualFile)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Migration of fallback files failed: ${e.message}")
        }
    }

    /**
     * Returns the user-friendly display path: Download/MaDIPTVPublic/
     */
    fun getDisplayFolderPath(context: Context): String {
        return DISPLAY_FOLDER_PATH
    }

    /**
     * Sanitizes file names for Android file systems.
     */
    fun sanitizeFileName(rawName: String, extension: String): String {
        val clean = rawName
            .replace(Regex("[^a-zA-Z0-9äöüÄÖÜß._ -]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
        val base = if (clean.isBlank()) "recording_${System.currentTimeMillis()}" else clean
        val safeExt = if (extension.startsWith(".")) extension else ".$extension"
        val trimmedBase = if (base.endsWith(safeExt, ignoreCase = true)) {
            base.substring(0, base.length - safeExt.length)
        } else {
            base
        }
        return "$trimmedBase$safeExt"
    }

    /**
     * Creates a unique File descriptor in Download/MaDIPTVPublic/.
     */
    fun createOutputFile(context: Context, rawName: String, extension: String): File {
        val dir = getDownloadsDir(context)
        val sanitized = sanitizeFileName(rawName, extension)
        var target = File(dir, sanitized)
        if (target.exists()) {
            val dotIndex = sanitized.lastIndexOf('.')
            val base = if (dotIndex > 0) sanitized.substring(0, dotIndex) else sanitized
            val ext = if (dotIndex > 0) sanitized.substring(dotIndex) else ""
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            target = File(dir, "${base}_$timestamp$ext")
        }
        return target
    }

    /**
     * Formats bytes to readable MB / GB string.
     */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb)
        }
    }

    /**
     * Scans the file so it appears immediately in the Android system Downloads app and MediaStore.
     */
    fun scanFileForDownloads(context: Context, file: File) {
        try {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                arrayOf("video/mp4"),
                null
            )
        } catch (e: Exception) {
            Log.w(TAG, "MediaScanner scan failed: ${e.message}")
        }
    }

    /**
     * Opens the Android system Downloads application or Files manager.
     */
    fun openDownloadsFolder(context: Context): Boolean {
        return try {
            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            try {
                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val uri = Uri.parse(publicDownloads.path)
                val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(fallbackIntent)
                true
            } catch (ex: Exception) {
                Log.e(TAG, "Could not open downloads manager: ${ex.message}")
                false
            }
        }
    }

    /**
     * Deletes a recording or downloaded file from storage.
     */
    fun deleteFile(filePath: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        return try {
            val file = File(filePath)
            if (file.exists()) {
                file.delete()
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete file $filePath: ${e.message}")
            false
        }
    }

    /**
     * Deletes a recording or downloaded file using direct file delete or MediaStore.Downloads on API 29+.
     */
    fun deleteFile(context: Context, filePath: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        if (deleteFile(filePath)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val fileName = File(filePath).name
                val deleted = context.contentResolver.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(fileName, "%$SUBFOLDER%")
                )
                deleted > 0
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore delete failed for $filePath: ${e.message}")
                false
            }
        }
        return false
    }

    /**
     * Cleans up broken or corrupted dummy recordings (e.g. 169 byte HLS playlist text or tiny error files)
     * so that the user's Download/MaDIPTVPublic/ folder only contains real, playable video files.
     */
    fun cleanupCorruptedDummyFiles(context: Context): Int {
        var deletedCount = 0
        try {
            val dir = getDownloadsDir(context)
            val files = dir.listFiles() ?: return 0
            for (file in files) {
                if (file.isFile && file.length() in 1L..512L) {
                    try {
                        val header = file.inputStream().use { stream ->
                            val buf = ByteArray(minOf(file.length().toInt(), 256))
                            val r = stream.read(buf)
                            if (r > 0) String(buf, 0, r) else ""
                        }
                        if (header.contains("#EXTM3U") || header.contains("<html", ignoreCase = true) || header.contains("HTTP/")) {
                            Log.i(TAG, "Deleting corrupt dummy recording: ${file.name} (${file.length()} bytes)")
                            if (deleteFile(context, file.absolutePath)) {
                                deletedCount++
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error cleaning corrupt files: ${e.message}")
        }
        return deletedCount
    }
}
