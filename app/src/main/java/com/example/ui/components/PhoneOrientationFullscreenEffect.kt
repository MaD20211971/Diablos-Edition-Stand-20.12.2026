package com.example.ui.components

import android.content.Context
import android.content.res.Configuration
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Stable
class PhoneLandscapeFullscreenController {
    internal var suppressedStreamIdInLandscape by mutableStateOf<String?>(null)

    /**
     * Marks that the user explicitly left fullscreen while held in landscape so the player
     * does not immediately re-enter fullscreen until rotated back to portrait or a new video starts.
     */
    fun onManualExitFullscreen(streamId: String?, isLandscape: Boolean) {
        suppressedStreamIdInLandscape = if (isLandscape && streamId != null) streamId else null
    }

    fun clearSuppression() {
        suppressedStreamIdInLandscape = null
    }
}

@Composable
fun rememberPhoneLandscapeFullscreenController(): PhoneLandscapeFullscreenController {
    return remember { PhoneLandscapeFullscreenController() }
}

/**
 * Enters fullscreen automatically on smartphones (`!isTvDevice && smallestScreenWidthDp < 600`)
 * when an active video stream is playing and the phone is rotated into landscape.
 *
 * - Rotating back to portrait preserves fullscreen until the user exits manually.
 * - Manual fullscreen exit in landscape is respected until the phone returns to portrait
 *   or another video stream starts.
 * - Ignores lockscreen orientation events while the display is off.
 */
@Composable
fun PhoneLandscapeAutoFullscreenEffect(
    isTvDevice: Boolean,
    activeVideoStreamId: String?,
    isFullscreen: Boolean,
    controller: PhoneLandscapeFullscreenController,
    onEnterFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isSmartphone = !isTvDevice && configuration.smallestScreenWidthDp < 600
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val latestOnEnterFullscreen by rememberUpdatedState(onEnterFullscreen)

    LaunchedEffect(isLandscape, activeVideoStreamId) {
        if (!isLandscape ||
            activeVideoStreamId == null ||
            controller.suppressedStreamIdInLandscape != activeVideoStreamId
        ) {
            controller.clearSuppression()
        }
    }

    LaunchedEffect(
        isSmartphone,
        isLandscape,
        activeVideoStreamId,
        isFullscreen,
        controller.suppressedStreamIdInLandscape
    ) {
        if (!isSmartphone || !isLandscape || activeVideoStreamId == null || isFullscreen) {
            return@LaunchedEffect
        }
        if (controller.suppressedStreamIdInLandscape == activeVideoStreamId) {
            return@LaunchedEffect
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager?.isInteractive == false) {
            return@LaunchedEffect
        }
        latestOnEnterFullscreen()
    }
}
