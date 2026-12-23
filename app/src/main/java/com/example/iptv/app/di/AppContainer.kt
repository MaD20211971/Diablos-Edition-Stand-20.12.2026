package com.example.iptv.app.di

import android.content.Context
import com.example.iptv.data.local.AppDatabase
import com.example.iptv.data.player.PlayerManager
import com.example.iptv.data.radio.RadioBrowserRepository
import com.example.iptv.data.repository.ContentRepository

interface AppContainer {
    val database: AppDatabase
    val playerManager: PlayerManager
    val contentRepository: ContentRepository
    val radioBrowserRepository: RadioBrowserRepository
}

class DefaultAppContainer(private val context: Context) : AppContainer {
    override val database: AppDatabase by lazy {
        AppDatabase.getDatabase(context)
    }

    override val playerManager: PlayerManager by lazy {
        PlayerManager(context)
    }

    override val contentRepository: ContentRepository by lazy {
        ContentRepository(database.channelDao())
    }

    override val radioBrowserRepository: RadioBrowserRepository by lazy {
        RadioBrowserRepository(context)
    }
}
