package com.example.data.cache

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

@OptIn(UnstableApi::class)
object NexusMediaCacheManager {
    private const val MEDIA_CACHE_FOLDER = "nexus_media_cache"
    private const val IMAGE_CACHE_FOLDER = "image_cache"

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var configuredMaxMb: Int = -1

    @Synchronized
    fun getOrCreateSimpleCache(context: Context, maxSizeMb: Int): SimpleCache? {
        if (maxSizeMb <= 0) return null
        val existing = simpleCache
        if (existing != null && configuredMaxMb == maxSizeMb) {
            return existing
        }
        if (existing != null) {
            runCatching { existing.release() }
            simpleCache = null
        }
        val appContext = context.applicationContext
        val cacheDir = File(appContext.cacheDir, MEDIA_CACHE_FOLDER).apply { mkdirs() }
        val maxBytes = maxSizeMb.toLong() * 1024L * 1024L
        return runCatching {
            val dbProvider = StandaloneDatabaseProvider(appContext)
            SimpleCache(cacheDir, LeastRecentlyUsedCacheEvictor(maxBytes), dbProvider).also {
                simpleCache = it
                configuredMaxMb = maxSizeMb
            }
        }.getOrNull()
    }

    @Synchronized
    fun getCurrentCacheUsageBytes(context: Context): Long {
        val activeCache = simpleCache
        val mediaBytes = if (activeCache != null) {
            runCatching { activeCache.cacheSpace }.getOrElse { folderSize(File(context.cacheDir, MEDIA_CACHE_FOLDER)) }
        } else {
            folderSize(File(context.cacheDir, MEDIA_CACHE_FOLDER))
        }
        val imageBytes = folderSize(File(context.cacheDir, IMAGE_CACHE_FOLDER))
        return mediaBytes + imageBytes
    }

    @Synchronized
    fun clearAllCache(context: Context) {
        val appContext = context.applicationContext
        simpleCache?.let { cache ->
            runCatching { cache.release() }
            simpleCache = null
            configuredMaxMb = -1
        }
        listOf(MEDIA_CACHE_FOLDER, IMAGE_CACHE_FOLDER).forEach { folder ->
            val target = File(appContext.cacheDir, folder)
            if (target.exists()) {
                runCatching { target.deleteRecursively() }
            }
        }
    }

    fun hasPersistedStoragePermission(context: Context, savedUriString: String?): Boolean {
        if (savedUriString.isNullOrBlank()) return false
        val targetUri = runCatching { Uri.parse(savedUriString) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == targetUri && perm.isReadPermission && perm.isWritePermission
            }
        }.getOrDefault(false)
    }

    fun formatReadableFolderLabel(uriString: String?): String {
        if (uriString.isNullOrBlank()) return ""
        val decoded = runCatching { Uri.decode(uriString) }.getOrDefault(uriString)
        val rawSegment = decoded.substringAfterLast('/').ifBlank { decoded }
        return rawSegment.substringAfter(':').ifBlank { rawSegment }
    }

    private fun folderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current.isFile) {
                total += current.length()
            } else {
                current.listFiles()?.forEach { child -> stack.addLast(child) }
            }
        }
        return total
    }
}
