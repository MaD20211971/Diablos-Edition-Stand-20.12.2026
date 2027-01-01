package com.example.iptv

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.iptv.data.country.DachMasterDatabase
import com.example.iptv.service.StreamPlaybackService
import com.example.iptv.ui.navigation.AppNavigation
import com.example.iptv.ui.theme.DarkNavyBackground
import com.example.iptv.ui.theme.MaDInternetTVTheme
import com.example.iptv.ui.theme.ObsidianBlack
import com.example.iptv.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Isolated IPTV Suite Activity integrated into KoolTV MeGa5.
 * Provides full M3U, Xtream Codes, Stalker MAC Portal, Local M3U Manager,
 * Playlist Import Assistant, Backup/Restore, DACH Country Engine, EPG, VOD & Recorder
 * in the harmonized Cinema Crimson & Warm Charcoal theme.
 */
class IptvActivity : ComponentActivity() {

    private val iptvViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { DachMasterDatabase.initFromAssets(applicationContext) }
        }
        val barColor = Color.parseColor("#0C0A0E")
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(barColor),
            navigationBarStyle = SystemBarStyle.dark(barColor)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            if (isLandscape) {
                insetsController.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }

            val isTvDevice = (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)
                ?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
                packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

            com.example.ui.scale.ProvideResponsiveUiScale(isTvDevice = isTvDevice) {
                MaDInternetTVTheme {
                    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                    val rootModifier = if (isLandscape) {
                        Modifier
                            .fillMaxSize()
                            .background(ObsidianBlack)
                    } else {
                        Modifier
                            .fillMaxSize()
                            .background(ObsidianBlack)
                            .windowInsetsPadding(safeInsets)
                            .consumeWindowInsets(safeInsets)
                    }
                    Surface(
                        modifier = rootModifier,
                        color = DarkNavyBackground
                    ) {
                        AppNavigation(
                            viewModel = iptvViewModel,
                            onReturnToKoolTv = {
                                shutdownIptvPlayback()
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            shutdownIptvPlayback()
        }
    }

    private fun shutdownIptvPlayback() {
        runCatching { iptvViewModel.closePlayer() }
        runCatching {
            stopService(Intent(applicationContext, StreamPlaybackService::class.java))
        }
    }
}
