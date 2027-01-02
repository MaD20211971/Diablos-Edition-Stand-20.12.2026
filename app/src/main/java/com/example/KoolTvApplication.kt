package com.example

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.example.data.network.AndroidNetworkReachabilityMonitor
import com.example.data.network.SharedHttpClients
import com.example.data.radio.RadioBrowserRepository
import com.example.data.repository.DownloadManagerRepositoryImpl
import com.example.data.repository.TvRepositoryImpl
import com.example.player.KoolTvPlaybackEngine
import java.io.File

class KoolTvApplication : Application(), ImageLoaderFactory {

    val networkReachabilityMonitor: AndroidNetworkReachabilityMonitor by lazy {
        AndroidNetworkReachabilityMonitor(this)
    }

    val tvRepository: TvRepositoryImpl by lazy {
        TvRepositoryImpl(this)
    }

    val downloadRepository: DownloadManagerRepositoryImpl by lazy {
        DownloadManagerRepositoryImpl(this, tvRepository)
    }

    val radioRepository: RadioBrowserRepository by lazy {
        RadioBrowserRepository(this)
    }

    override fun onCreate() {
        super.onCreate()
        networkReachabilityMonitor.start()
        KoolTvPlaybackEngine.networkReachabilityMonitor = networkReachabilityMonitor
        com.example.player.timeshift.TimeshiftManager.clearOnAppStart(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { SharedHttpClients.coilClient }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }
}
