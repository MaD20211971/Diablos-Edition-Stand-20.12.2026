package com.example.iptv.cast

import android.content.Context
import com.example.cast.CastConnectionState
import com.example.cast.CastSavedDeviceStore
import com.example.cast.DlnaDeviceProfile
import com.example.cast.UniversalCastManager as CoreCastManager
import com.example.domain.model.PlayableStream
import com.example.iptv.cast.model.CastConnectionStatus
import com.example.iptv.cast.model.CastDevice
import com.example.iptv.cast.model.CastMediaItem
import com.example.iptv.cast.model.CastProtocol
import com.example.iptv.cast.model.CastUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Schlanker IPTV-Adapter auf die zentrale, vereinheitlichte Cast- & DLNA-Engine
 * ([com.example.cast.UniversalCastManager]), sodass Haupt-App, Android TV Light und
 * IPTV-Suite exakt denselben fehlerbereinigten Stand (Samsung/LG/Sony/Philips/Panasonic
 * DLNA-Engine, HLS→MPEG-TS-Brücke, Google Cast Active-Scan + CastV2-Heartbeat,
 * Smart-IP-Resolver & CastForegroundService) nutzen.
 */
object UniversalCastManager {

    private val adapterScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(CastUiState())
    val uiState: StateFlow<CastUiState> = _uiState.asStateFlow()

    @Volatile
    private var lastIptvMedia: CastMediaItem? = null

    @Volatile
    private var cachedAppContext: Context? = null

    init {
        adapterScope.launch {
            CoreCastManager.uiState.collect { core ->
                _uiState.value = projectCoreStateToIptv(core, lastIptvMedia)
            }
        }
    }

    fun ensureInitialized(context: Context) {
        cachedAppContext = context.applicationContext
        CoreCastManager.ensureInitialized(context)
    }

    fun startDiscovery(context: Context) {
        cachedAppContext = context.applicationContext
        CoreCastManager.startScan(context)
    }

    fun stopDiscovery() {
        CoreCastManager.stopScan()
    }

    fun setUseRelayProxy(enabled: Boolean) {
        CoreCastManager.setUseRelayProxy(enabled)
    }

    fun setUseDlnaTsBridge(enabled: Boolean) {
        CoreCastManager.setUseDlnaTsBridge(enabled)
    }

    fun addManualDevice(
        context: Context,
        name: String,
        protocol: CastProtocol,
        host: String,
        port: Int,
        username: String = "",
        password: String = ""
    ) {
        cachedAppContext = context.applicationContext
        CoreCastManager.saveManualDevice(
            context = context,
            name = name,
            protocol = protocol.toCore(),
            host = host,
            port = port,
            username = username,
            password = password
        )
    }

    fun deleteManualDevice(context: Context, deviceId: String) {
        cachedAppContext = context.applicationContext
        CoreCastManager.deleteSavedManualDevice(context, deviceId)
    }

    fun startWebCast(context: Context, media: CastMediaItem): String? {
        cachedAppContext = context.applicationContext
        lastIptvMedia = media
        return CoreCastManager.startWebCast(
            context = context,
            stream = media.toPlayableStream(),
            posterUrl = media.logoUrl,
            isAudioOnly = media.isAudioOnly
        )
    }

    fun launchMiracast(context: Context): Boolean {
        cachedAppContext = context.applicationContext
        return CoreCastManager.launchMiracast(context)
    }

    fun castToDevice(context: Context, device: CastDevice, media: CastMediaItem) {
        cachedAppContext = context.applicationContext
        if (media.streamUrl.isBlank()) {
            _uiState.value = _uiState.value.copy(errorMessage = "Kein aktiver Stream zum Übertragen vorhanden.")
            return
        }
        lastIptvMedia = media
        val coreDevice = resolveCoreDevice(device)
        CoreCastManager.castToDevice(
            context = context,
            device = coreDevice,
            stream = media.toPlayableStream(),
            posterUrl = media.logoUrl,
            isAudioOnly = media.isAudioOnly
        )
    }

    fun updateMediaIfConnected(context: Context, media: CastMediaItem) {
        cachedAppContext = context.applicationContext
        val state = _uiState.value
        if (!state.isConnected) return
        if (lastIptvMedia?.streamUrl == media.streamUrl && lastIptvMedia?.title == media.title) return
        lastIptvMedia = media
        CoreCastManager.updateActiveStreamIfCasting(
            context = context,
            stream = media.toPlayableStream(),
            posterUrl = media.logoUrl,
            isAudioOnly = media.isAudioOnly
        )
    }

    fun togglePlayPause() {
        CoreCastManager.toggleRemotePlayPause()
    }

    fun setVolume(volume: Float) {
        CoreCastManager.setRemoteVolume(volume)
    }

    fun toggleMute() {
        CoreCastManager.toggleRemoteMute()
    }

    fun stopAndDisconnect(context: Context? = null) {
        lastIptvMedia = null
        val ctx = context?.applicationContext ?: cachedAppContext
        if (ctx != null) {
            CoreCastManager.disconnect(ctx)
        } else {
            CoreCastManager.clearError()
        }
    }

    fun clearError() {
        CoreCastManager.clearError()
    }

    private fun resolveCoreDevice(iptvDevice: CastDevice): com.example.cast.CastDevice {
        val coreState = CoreCastManager.uiState.value
        val existing = (coreState.discoveredDevices + coreState.savedManualDevices)
            .firstOrNull { it.id == iptvDevice.id }
        if (existing != null) return existing

        return com.example.cast.CastDevice(
            id = iptvDevice.id,
            name = iptvDevice.name,
            protocol = iptvDevice.protocol.toCore(),
            host = iptvDevice.host,
            port = iptvDevice.port,
            modelName = iptvDevice.modelName,
            controlUrl = iptvDevice.controlUrl.takeIf { it.isNotBlank() },
            renderingControlUrl = iptvDevice.renderingControlUrl.takeIf { it.isNotBlank() },
            routeId = iptvDevice.routeId.takeIf { it.isNotBlank() },
            isManual = iptvDevice.isManual,
            username = iptvDevice.username,
            password = iptvDevice.password,
            authHeader = CastSavedDeviceStore.buildBasicAuthHeader(iptvDevice.username, iptvDevice.password),
            dlnaProfile = DlnaDeviceProfile.detect("", iptvDevice.modelName, iptvDevice.name)
        )
    }

    private fun projectCoreStateToIptv(
        core: com.example.cast.CastUiState,
        activeMedia: CastMediaItem?
    ): CastUiState {
        val status = when (core.connectionState) {
            CastConnectionState.DISCONNECTED -> CastConnectionStatus.IDLE
            CastConnectionState.CONNECTING -> CastConnectionStatus.CONNECTING
            CastConnectionState.CONNECTED,
            CastConnectionState.BUFFERING,
            CastConnectionState.PLAYING,
            CastConnectionState.PAUSED -> CastConnectionStatus.CONNECTED
            CastConnectionState.ERROR -> CastConnectionStatus.ERROR
        }
        return CastUiState(
            isScanning = core.isScanning,
            isWifiConnected = core.isWifiConnected,
            localIpAddress = core.localIpAddress,
            discoveredDevices = core.discoveredDevices.map { it.toIptv() },
            manualDevices = core.savedManualDevices.map { it.toIptv() },
            activeDevice = core.activeDevice?.toIptv(),
            activeMedia = activeMedia,
            connectionStatus = status,
            isRemotePlaying = core.isRemotePlaying,
            remoteVolume = core.remoteVolume,
            isRemoteMuted = core.isRemoteMuted,
            useRelayProxy = core.useRelayProxy,
            useDlnaTsBridge = core.useDlnaTsBridge,
            webCastUrl = core.webCastUrl,
            isWebCastRunning = core.activeDevice?.protocol == com.example.cast.CastProtocol.WEB_CAST && core.isCastActive,
            statusMessage = core.statusMessage,
            errorMessage = core.errorMessage
        )
    }

    private fun CastMediaItem.toPlayableStream(): PlayableStream = PlayableStream(
        id = "iptv_${streamUrl.hashCode()}",
        title = title.ifBlank { "IPTV Stream" },
        subtitle = subtitle,
        streamUrl = streamUrl,
        badgeText = if (isLive) "LIVE" else "VOD",
        resolution = "",
        isLive = isLive,
        accentColorHex = 0xFF00E5FFL,
        headers = headers,
        mimeType = inferredMimeType(),
        startPositionMs = positionMs
    )

    private fun CastProtocol.toCore(): com.example.cast.CastProtocol = when (this) {
        CastProtocol.GOOGLE_CAST -> com.example.cast.CastProtocol.GOOGLE_CAST
        CastProtocol.DLNA -> com.example.cast.CastProtocol.DLNA
        CastProtocol.ROKU -> com.example.cast.CastProtocol.ROKU
        CastProtocol.AIRPLAY -> com.example.cast.CastProtocol.AIRPLAY
        CastProtocol.KODI -> com.example.cast.CastProtocol.KODI
        CastProtocol.WEB_CAST -> com.example.cast.CastProtocol.WEB_CAST
        CastProtocol.MIRACAST -> com.example.cast.CastProtocol.MIRACAST
    }

    private fun com.example.cast.CastProtocol.toIptv(): CastProtocol = when (this) {
        com.example.cast.CastProtocol.GOOGLE_CAST -> CastProtocol.GOOGLE_CAST
        com.example.cast.CastProtocol.DLNA -> CastProtocol.DLNA
        com.example.cast.CastProtocol.ROKU -> CastProtocol.ROKU
        com.example.cast.CastProtocol.AIRPLAY -> CastProtocol.AIRPLAY
        com.example.cast.CastProtocol.KODI -> CastProtocol.KODI
        com.example.cast.CastProtocol.WEB_CAST -> CastProtocol.WEB_CAST
        com.example.cast.CastProtocol.MIRACAST -> CastProtocol.MIRACAST
    }

    private fun com.example.cast.CastDevice.toIptv(): CastDevice = CastDevice(
        id = id,
        name = name,
        protocol = protocol.toIptv(),
        host = host,
        port = port,
        modelName = modelName.ifBlank { manufacturer },
        controlUrl = controlUrl.orEmpty(),
        renderingControlUrl = renderingControlUrl.orEmpty(),
        routeId = routeId.orEmpty(),
        username = username,
        password = password,
        isManual = isManual
    )
}
