package com.example.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.domain.model.PlayableStream
import com.example.player.KoolTvPlaybackEngine
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Cast & DLNA orchestrator shared across all 3 app modules (Main App, Android TV Light, IPTV-Suite).
 * Supports Google Cast (SDK + CastV2 Heartbeat fallback), DLNA/UPnP (Samsung/LG/Sony/Philips/Panasonic/
 * Hisense/Android TV/Fire TV/Xbox/AV-Receiver + HLS-to-MPEG-TS bridge), Roku, AirPlay, Kodi, Web Cast & Miracast.
 */
object UniversalCastManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initLock = Any()

    private val _uiState = MutableStateFlow(CastUiState())
    val uiState: StateFlow<CastUiState> = _uiState.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var googleCastBridge: GoogleCastSdkBridge? = null

    @Volatile
    private var nsdScanner: NsdCastDiscoveryScanner? = null

    @Volatile
    private var scanJob: Job? = null

    @Volatile
    private var activeActionJob: Job? = null

    @Volatile
    private var statusPollJob: Job? = null

    @Volatile
    private var lastLoadedStreamKey: String? = null

    @Volatile
    private var lastAttemptedStream: PlayableStream? = null

    @Volatile
    private var lastAttemptedDevice: CastDevice? = null

    @Volatile
    private var lastAttemptedPosterUrl: String = ""

    @Volatile
    private var lastAttemptedAudioOnly: Boolean = false

    @Volatile
    private var estimatedPositionSec: Long = 0L

    @Volatile
    private var usingDirectCastV2: Boolean = false

    fun ensureInitialized(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val saved = CastSavedDeviceStore.loadDevices(ctx)
        val lanIp = CastLanMediaServer.resolveLanIpv4Address()
        val wifiOk = isWifiOrEthernetConnected(ctx) || lanIp != null
        _uiState.update { state ->
            state.copy(
                savedManualDevices = saved,
                localIpAddress = lanIp,
                isWifiConnected = wifiOk
            )
        }
    }

    fun openCastSheet(context: Context) {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        val miracastName = MiracastSystemBridge.detectConnectedWirelessDisplay(ctx)
        _uiState.update { state ->
            state.copy(
                isSheetOpen = true,
                errorMessage = null,
                diagnosticHint = null,
                isMiracastDisplayConnected = miracastName != null,
                miracastDisplayName = miracastName
            )
        }
        startScan(ctx)
    }

    fun closeCastSheet() {
        _uiState.update { it.copy(isSheetOpen = false) }
        stopActiveScan()
    }

    fun startScan(context: Context) {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        stopActiveScan()
        val miracastName = MiracastSystemBridge.detectConnectedWirelessDisplay(ctx)
        val lanIp = CastLanMediaServer.resolveLanIpv4Address()
        val wifiOk = isWifiOrEthernetConnected(ctx) || lanIp != null
        _uiState.update { state ->
            state.copy(
                isScanning = true,
                isWifiConnected = wifiOk,
                localIpAddress = lanIp,
                errorMessage = if (!wifiOk) {
                    "Kein WLAN/LAN erkannt. Verbinde Smartphone und TV mit demselben Heimnetzwerk."
                } else null,
                diagnosticHint = if (!wifiOk) {
                    CastDiagnosticHint(
                        title = "Kein lokales Netzwerk erkannt",
                        detail = "Für Cast & DLNA müssen beide Geräte im selben WLAN oder LAN sein.",
                        suggestedAction = CastDiagnosticAction.RESCAN_DEVICES,
                        actionLabel = "Erneut prüfen"
                    )
                } else null,
                isMiracastDisplayConnected = miracastName != null,
                miracastDisplayName = miracastName
            )
        }

        val bridge = ensureGoogleCastBridge(ctx)
        val nsd = ensureNsdScanner(ctx)

        scanJob = scope.launch {
            withContext(Dispatchers.Main.immediate) {
                runCatching {
                    bridge.startDiscovery(
                        onDeviceDiscovered = { upsertDiscoveredDevice(it) },
                        onRouteRemoved = { routeId -> removeRouteById(routeId) },
                        onSessionEnded = { handleGoogleCastSessionEnded(ctx) },
                        onRemoteStatus = { snap -> handleGoogleCastRemoteStatus(snap) }
                    )
                }
            }

            runCatching {
                nsd.start { device -> upsertDiscoveredDevice(device) }
            }

            runCatching {
                SsdpDiscoveryScanner.scan(ctx, timeoutMs = 3_000L) { device ->
                    upsertDiscoveredDevice(device)
                }
            }

            delay(700L)
            _uiState.update { it.copy(isScanning = false) }
        }
    }

    fun stopScan() {
        stopActiveScan()
        _uiState.update { it.copy(isScanning = false) }
    }

    fun setUseRelayProxy(enabled: Boolean) {
        _uiState.update { it.copy(useRelayProxy = enabled) }
    }

    fun setUseDlnaTsBridge(enabled: Boolean) {
        _uiState.update { it.copy(useDlnaTsBridge = enabled) }
    }

    fun saveManualDevice(
        context: Context,
        name: String,
        protocol: CastProtocol,
        host: String,
        port: Int,
        username: String = "",
        password: String = ""
    ) {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        val trimmedHost = host.trim()
        if (!CastLanHttp.isAllowedLanHost(trimmedHost)) {
            _uiState.update {
                it.copy(errorMessage = "Bitte eine gültige lokale IP-Adresse (z. B. 192.168.178.50) eingeben.")
            }
            return
        }
        val effectivePort = port.takeIf { it in 1..65535 } ?: protocol.defaultPort
        val initialDevice = CastDevice(
            id = "manual_${protocol.name.lowercase(Locale.US)}_${trimmedHost}_$effectivePort",
            name = name.trim().ifBlank { "${protocol.displayName} ($trimmedHost)" },
            protocol = protocol,
            host = trimmedHost,
            port = effectivePort,
            controlUrl = if (protocol == CastProtocol.KODI) "http://$trimmedHost:$effectivePort/jsonrpc" else null,
            username = username.trim(),
            password = password,
            authHeader = CastSavedDeviceStore.buildBasicAuthHeader(username.trim(), password),
            isManual = true
        )
        val updated = CastSavedDeviceStore.upsertDevice(ctx, initialDevice)
        _uiState.update {
            it.copy(
                savedManualDevices = updated,
                statusMessage = "Gerät '${initialDevice.name}' gespeichert",
                errorMessage = null
            )
        }
        // Background-probe DLNA description XML so controlUrl & TV profile are ready immediately
        if (protocol == CastProtocol.DLNA) {
            scope.launch {
                val resolved = SsdpDiscoveryScanner.probeManualDlnaHost(trimmedHost, effectivePort)
                if (resolved != null) {
                    val enriched = resolved.copy(
                        id = initialDevice.id,
                        name = name.trim().ifBlank { resolved.name },
                        isManual = true
                    )
                    val refreshed = CastSavedDeviceStore.upsertDevice(ctx, enriched)
                    _uiState.update { it.copy(savedManualDevices = refreshed) }
                }
            }
        }
    }

    fun deleteSavedManualDevice(context: Context, deviceId: String) {
        val ctx = context.applicationContext
        val updated = CastSavedDeviceStore.deleteDevice(ctx, deviceId)
        _uiState.update { state ->
            state.copy(
                savedManualDevices = updated,
                discoveredDevices = state.discoveredDevices.filterNot { it.id == deviceId && it.isManual }
            )
        }
    }

    fun castToDevice(
        context: Context,
        device: CastDevice,
        stream: PlayableStream,
        posterUrl: String = "",
        isAudioOnly: Boolean = false
    ) {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        if (device.protocol == CastProtocol.MIRACAST) {
            launchMiracast(ctx)
            return
        }
        val effectiveAudioOnly = isAudioOnly || stream.isRadio
        val effectivePosterUrl = posterUrl.ifBlank { stream.logoUrl }

        if (device.protocol == CastProtocol.WEB_CAST) {
            startWebCast(ctx, stream, effectivePosterUrl, effectiveAudioOnly)
            return
        }

        lastAttemptedDevice = device
        lastAttemptedStream = stream
        lastAttemptedPosterUrl = effectivePosterUrl
        lastAttemptedAudioOnly = effectiveAudioOnly

        activeActionJob?.cancel()
        statusPollJob?.cancel()
        activeActionJob = scope.launch {
            val previous = _uiState.value.activeDevice
            if (previous != null && previous.id != device.id) {
                stopProtocolSilently(previous)
            }

            _uiState.update {
                it.copy(
                    activeDevice = device,
                    connectionState = CastConnectionState.CONNECTING,
                    activeStreamTitle = stream.title,
                    webCastUrl = null,
                    errorMessage = null,
                    diagnosticHint = null,
                    statusMessage = "Verbinde mit ${device.name}…"
                )
            }

            // If a manual DLNA device lacks a valid AVTransport controlUrl, resolve it dynamically first!
            var effectiveDevice = device
            if (device.protocol == CastProtocol.DLNA &&
                (device.controlUrl.isNullOrBlank() || device.controlUrl.contains(":1900/"))
            ) {
                val probed = SsdpDiscoveryScanner.probeManualDlnaHost(device.host, device.port)
                if (probed != null) {
                    effectiveDevice = probed.copy(
                        id = device.id,
                        name = if (device.isManual && !device.name.startsWith("DLNA / UPnP (")) device.name else probed.name,
                        isManual = device.isManual
                    )
                    if (device.isManual) {
                        val saved = CastSavedDeviceStore.upsertDevice(ctx, effectiveDevice)
                        _uiState.update { it.copy(savedManualDevices = saved) }
                    }
                    upsertDiscoveredDevice(effectiveDevice)
                } else {
                    _uiState.update {
                        it.copy(
                            activeDevice = null,
                            connectionState = CastConnectionState.ERROR,
                            isRemotePlaying = false,
                            errorMessage = "Kein DLNA-Renderer unter ${device.host} gefunden.",
                            diagnosticHint = CastDiagnosticHint(
                                title = "DLNA-Endpunkt auf ${device.host} nicht gefunden",
                                detail = "Stelle sicher, dass der TV eingeschaltet ist, DLNA/UPnP unterstützt und im selben WLAN ist. Alternativ funktioniert Web-Cast auf jedem Smart-TV-Browser.",
                                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                                actionLabel = "Als Web-Cast öffnen"
                            )
                        )
                    }
                    return@launch
                }
            }

            val registeredEndpoint = runCatching {
                CastLanMediaServer.registerCastStream(
                    stream = stream,
                    context = ctx,
                    targetHost = effectiveDevice.host.takeIf { it.isNotBlank() },
                    posterUrl = effectivePosterUrl,
                    isAudioOnly = effectiveAudioOnly
                )
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        activeDevice = null,
                        connectionState = CastConnectionState.ERROR,
                        errorMessage = err.localizedMessage ?: "Lokaler Cast-Server konnte nicht gestartet werden"
                    )
                }
                return@launch
            }

            // Honor optional direct delivery when relay proxy is explicitly disabled and stream has no custom headers
            val endpoint = if (!_uiState.value.useRelayProxy &&
                !registeredEndpoint.directStreamUrl.isNullOrBlank() &&
                stream.headers.isEmpty()
            ) {
                registeredEndpoint.copy(streamUrl = registeredEndpoint.directStreamUrl)
            } else {
                registeredEndpoint
            }

            lastLoadedStreamKey = streamKey(stream)
            estimatedPositionSec = (stream.startPositionMs / 1000L).coerceAtLeast(0L)

            CastForegroundService.startOrUpdate(ctx, effectiveDevice.name, stream.title, isPlaying = true)
            pauseLocalExoPlayer()

            val preferTsBridge = _uiState.value.useDlnaTsBridge
            var dlnaStrategyNote: String? = null
            val result: Result<Unit> = when (effectiveDevice.protocol) {
                CastProtocol.GOOGLE_CAST -> connectGoogleCast(ctx, effectiveDevice, endpoint)
                CastProtocol.DLNA -> {
                    val dlnaRes = DlnaCompatibilityEngine.playMediaWithFallback(
                        device = effectiveDevice,
                        endpoint = endpoint,
                        preferTsBridge = preferTsBridge
                    )
                    dlnaRes.onSuccess { attempt ->
                        dlnaStrategyNote = attempt.label
                    }
                    dlnaRes.map { Unit }
                }
                CastProtocol.ROKU -> RokuCastController.playMedia(effectiveDevice, endpoint)
                CastProtocol.AIRPLAY -> AirPlayCastController.playMedia(effectiveDevice, endpoint)
                CastProtocol.KODI -> KodiCastController.playMedia(effectiveDevice, endpoint)
                CastProtocol.WEB_CAST, CastProtocol.MIRACAST -> Result.success(Unit)
            }

            result.onSuccess {
                val statusMsg = buildString {
                    append("Verbunden mit ${effectiveDevice.name}")
                    if (!dlnaStrategyNote.isNullOrBlank()) {
                        append(" • ")
                        append(dlnaStrategyNote)
                    }
                }
                _uiState.update {
                    it.copy(
                        activeDevice = effectiveDevice,
                        connectionState = CastConnectionState.PLAYING,
                        isRemotePlaying = true,
                        remotePositionMs = stream.startPositionMs,
                        activeStreamTitle = stream.title,
                        errorMessage = null,
                        diagnosticHint = null,
                        statusMessage = statusMsg
                    )
                }
                if (effectiveDevice.protocol == CastProtocol.DLNA) {
                    startDlnaStatusPolling(ctx, effectiveDevice)
                }
            }.onFailure { err ->
                CastForegroundService.stop(ctx)
                val hint = buildDiagnosticForProtocolError(effectiveDevice, err)
                _uiState.update {
                    it.copy(
                        activeDevice = null,
                        connectionState = CastConnectionState.ERROR,
                        isRemotePlaying = false,
                        errorMessage = err.localizedMessage ?: "Verbindung zu ${effectiveDevice.name} fehlgeschlagen",
                        diagnosticHint = hint
                    )
                }
            }
        }
    }

    fun retryLastDeviceWithDlnaTsBridge(context: Context) {
        val dev = lastAttemptedDevice ?: return
        val stream = lastAttemptedStream ?: return
        _uiState.update { it.copy(useDlnaTsBridge = true, errorMessage = null, diagnosticHint = null) }
        castToDevice(context, dev, stream, lastAttemptedPosterUrl, lastAttemptedAudioOnly)
    }

    fun startWebCast(
        context: Context,
        stream: PlayableStream,
        posterUrl: String = "",
        isAudioOnly: Boolean = false
    ): String? {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        val effectiveAudioOnly = isAudioOnly || stream.isRadio
        val effectivePosterUrl = posterUrl.ifBlank { stream.logoUrl }
        lastAttemptedStream = stream
        lastAttemptedPosterUrl = effectivePosterUrl
        lastAttemptedAudioOnly = effectiveAudioOnly

        activeActionJob?.cancel()
        statusPollJob?.cancel()

        val previous = _uiState.value.activeDevice
        if (previous != null && previous.protocol != CastProtocol.WEB_CAST) {
            scope.launch { stopProtocolSilently(previous) }
        }

        val endpoint = runCatching {
            CastLanMediaServer.registerCastStream(
                stream = stream,
                context = ctx,
                posterUrl = effectivePosterUrl,
                isAudioOnly = effectiveAudioOnly
            )
        }.getOrElse { err ->
            _uiState.update {
                it.copy(
                    connectionState = CastConnectionState.ERROR,
                    errorMessage = err.localizedMessage ?: "Web Cast Server Fehler"
                )
            }
            return null
        }

        lastLoadedStreamKey = streamKey(stream)
        CastForegroundService.startOrUpdate(ctx, "Web Cast", stream.title, isPlaying = true)
        scope.launch { pauseLocalExoPlayer() }

        val webDevice = CastDevice(
            id = "web_cast_local",
            name = "Web Browser",
            protocol = CastProtocol.WEB_CAST,
            host = endpoint.lanIp,
            port = endpoint.port,
            modelName = endpoint.webReceiverUrl
        )
        _uiState.update {
            it.copy(
                activeDevice = webDevice,
                connectionState = CastConnectionState.PLAYING,
                isRemotePlaying = true,
                webCastUrl = endpoint.webReceiverUrl,
                activeStreamTitle = stream.title,
                errorMessage = null,
                diagnosticHint = null,
                statusMessage = "Web Cast aktiv unter ${endpoint.webReceiverUrl}"
            )
        }
        return endpoint.webReceiverUrl
    }

    fun launchMiracast(context: Context): Boolean {
        val ctx = context.applicationContext
        val connectedName = MiracastSystemBridge.detectConnectedWirelessDisplay(ctx)
        val opened = MiracastSystemBridge.openWirelessDisplaySettings(context)
        if (connectedName != null) {
            val miracastDevice = CastDevice(
                id = "miracast_system_display",
                name = connectedName,
                protocol = CastProtocol.MIRACAST,
                host = "",
                port = 0,
                modelName = "Drahtlose Anzeige"
            )
            _uiState.update {
                it.copy(
                    activeDevice = miracastDevice,
                    connectionState = CastConnectionState.CONNECTED,
                    isRemotePlaying = true,
                    isMiracastDisplayConnected = true,
                    miracastDisplayName = connectedName,
                    errorMessage = null,
                    diagnosticHint = null,
                    statusMessage = "Miracast aktiv: $connectedName"
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isMiracastDisplayConnected = false,
                    miracastDisplayName = null,
                    errorMessage = if (opened) null else "System-Einstellungen für Miracast nicht verfügbar",
                    statusMessage = if (opened) "System-Auswahl für Miracast geöffnet" else null
                )
            }
        }
        return opened || connectedName != null
    }

    fun connectManualDevice(
        context: Context,
        protocol: CastProtocol,
        hostInput: String,
        portInput: String,
        stream: PlayableStream,
        deviceName: String = "",
        username: String = "",
        password: String = ""
    ) {
        val ctx = context.applicationContext
        ensureInitialized(ctx)
        val host = hostInput.trim()
        if (!CastLanHttp.isAllowedLanHost(host)) {
            _uiState.update {
                it.copy(errorMessage = "Bitte eine gültige lokale IP-Adresse (z. B. 192.168.178.50) eingeben")
            }
            return
        }
        val parsedPort = portInput.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: protocol.defaultPort
        val controlUrl = when (protocol) {
            CastProtocol.KODI -> "http://$host:$parsedPort/jsonrpc"
            CastProtocol.DLNA -> null // Resolved dynamically via Smart-IP UPnP prober!
            else -> null
        }
        val manualDevice = CastDevice(
            id = "manual_${protocol.name.lowercase(Locale.US)}_${host}_$parsedPort",
            name = deviceName.trim().ifBlank { "${protocol.displayName} ($host)" },
            protocol = protocol,
            host = host,
            port = parsedPort,
            controlUrl = controlUrl,
            username = username.trim(),
            password = password,
            authHeader = CastSavedDeviceStore.buildBasicAuthHeader(username.trim(), password),
            isManual = true
        )
        val saved = CastSavedDeviceStore.upsertDevice(ctx, manualDevice)
        _uiState.update { it.copy(savedManualDevices = saved) }
        upsertDiscoveredDevice(manualDevice)
        castToDevice(
            context = ctx,
            device = manualDevice,
            stream = stream,
            posterUrl = stream.logoUrl,
            isAudioOnly = stream.isRadio
        )
    }

    fun updateActiveStreamIfCasting(
        context: Context,
        stream: PlayableStream?,
        posterUrl: String = "",
        isAudioOnly: Boolean = false
    ) {
        val state = _uiState.value
        val activeDevice = state.activeDevice ?: return
        if (!state.isCastActive || stream == null) return
        if (activeDevice.protocol == CastProtocol.MIRACAST) return

        val nextKey = streamKey(stream)
        if (nextKey == lastLoadedStreamKey) return

        val effectiveAudioOnly = isAudioOnly || stream.isRadio
        val effectivePosterUrl = posterUrl.ifBlank { stream.logoUrl }
        castToDevice(context, activeDevice, stream, effectivePosterUrl, effectiveAudioOnly)
    }

    fun toggleRemotePlayPause() {
        val state = _uiState.value
        val device = state.activeDevice ?: return
        val nextPlaying = !state.isRemotePlaying

        scope.launch {
            val result: Result<Unit> = when (device.protocol) {
                CastProtocol.GOOGLE_CAST -> {
                    if (usingDirectCastV2) {
                        CastV2DirectController.setPlaying(nextPlaying)
                    } else {
                        withContext(Dispatchers.Main.immediate) {
                            val ok = googleCastBridge?.togglePlayPause() == true
                            if (ok) Result.success(Unit) else Result.failure(IllegalStateException("Google Cast nicht bereit"))
                        }
                    }
                }
                CastProtocol.DLNA -> {
                    if (nextPlaying) DlnaCastController.play(device) else DlnaCastController.pause(device)
                }
                CastProtocol.ROKU -> RokuCastController.sendKeypress(device, "Play")
                CastProtocol.AIRPLAY -> AirPlayCastController.setRate(device, nextPlaying)
                CastProtocol.KODI -> KodiCastController.togglePlayPause(device)
                CastProtocol.WEB_CAST -> {
                    CastLanMediaServer.setWebPlaybackPlaying(nextPlaying)
                    Result.success(Unit)
                }
                CastProtocol.MIRACAST -> {
                    withContext(Dispatchers.Main.immediate) {
                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                            ?: com.example.tvlight.service.TvPlayerManager.currentPlayerOrNull()
                        if (player != null) {
                            if (nextPlaying) player.play() else player.pause()
                        }
                    }
                    Result.success(Unit)
                }
            }

            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isRemotePlaying = nextPlaying,
                        connectionState = if (nextPlaying) CastConnectionState.PLAYING else CastConnectionState.PAUSED,
                        errorMessage = null
                    )
                }
                appContext?.let { ctx ->
                    CastForegroundService.startOrUpdate(
                        ctx,
                        device.name,
                        _uiState.value.activeStreamTitle ?: "Cast",
                        isPlaying = nextPlaying
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    fun toggleRemoteMute() {
        val state = _uiState.value
        val device = state.activeDevice ?: return
        val nextMuted = !state.isRemoteMuted
        _uiState.update { it.copy(isRemoteMuted = nextMuted) }

        scope.launch {
            when (device.protocol) {
                CastProtocol.GOOGLE_CAST -> {
                    if (usingDirectCastV2) {
                        CastV2DirectController.setMuted(nextMuted)
                    } else {
                        withContext(Dispatchers.Main.immediate) {
                            googleCastBridge?.setMuted(nextMuted)
                        }
                    }
                }
                CastProtocol.DLNA -> DlnaCastController.setMuted(device, nextMuted)
                CastProtocol.ROKU -> RokuCastController.sendKeypress(device, "VolumeMute")
                CastProtocol.KODI -> KodiCastController.setMuted(device, nextMuted)
                CastProtocol.WEB_CAST -> CastLanMediaServer.setWebPlaybackVolume(state.remoteVolume, nextMuted)
                CastProtocol.AIRPLAY, CastProtocol.MIRACAST -> Unit
            }
        }
    }

    fun seekRemoteBy(deltaSeconds: Int) {
        val device = _uiState.value.activeDevice ?: return
        val baseSec = (_uiState.value.remotePositionMs / 1000L).takeIf { it > 0L } ?: estimatedPositionSec
        estimatedPositionSec = (baseSec + deltaSeconds).coerceAtLeast(0L)
        _uiState.update { it.copy(remotePositionMs = estimatedPositionSec * 1000L) }

        scope.launch {
            val result: Result<Unit> = when (device.protocol) {
                CastProtocol.GOOGLE_CAST -> {
                    if (usingDirectCastV2) {
                        CastV2DirectController.seekRelative(deltaSeconds)
                    } else {
                        withContext(Dispatchers.Main.immediate) {
                            googleCastBridge?.seekRelative(deltaSeconds)
                            Result.success(Unit)
                        }
                    }
                }
                CastProtocol.DLNA -> DlnaCastController.seekToSeconds(device, estimatedPositionSec)
                CastProtocol.ROKU -> RokuCastController.sendKeypress(device, if (deltaSeconds >= 0) "Fwd" else "Rev")
                CastProtocol.AIRPLAY -> AirPlayCastController.scrub(device, estimatedPositionSec)
                CastProtocol.KODI -> KodiCastController.seekBySeconds(device, deltaSeconds)
                CastProtocol.WEB_CAST -> Result.success(Unit)
                CastProtocol.MIRACAST -> {
                    withContext(Dispatchers.Main.immediate) {
                        val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                            ?: com.example.tvlight.service.TvPlayerManager.currentPlayerOrNull()
                        if (player != null) {
                            if (deltaSeconds >= 0) player.seekForward() else player.seekBack()
                        }
                    }
                    Result.success(Unit)
                }
            }
            result.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    fun setRemoteVolume(volumeFraction: Float) {
        val clamped = volumeFraction.coerceIn(0f, 1f)
        val previous = _uiState.value.remoteVolume
        val device = _uiState.value.activeDevice ?: return
        _uiState.update { it.copy(remoteVolume = clamped, isRemoteMuted = clamped <= 0.01f) }

        scope.launch {
            when (device.protocol) {
                CastProtocol.GOOGLE_CAST -> {
                    if (usingDirectCastV2) {
                        CastV2DirectController.setVolume(clamped)
                    } else {
                        withContext(Dispatchers.Main.immediate) {
                            googleCastBridge?.setVolume(clamped)
                        }
                    }
                }
                CastProtocol.DLNA -> DlnaCastController.setVolume(device, clamped)
                CastProtocol.ROKU -> {
                    val key = if (clamped >= previous) "VolumeUp" else "VolumeDown"
                    RokuCastController.sendKeypress(device, key)
                }
                CastProtocol.KODI -> KodiCastController.setVolume(device, clamped)
                CastProtocol.WEB_CAST -> CastLanMediaServer.setWebPlaybackVolume(clamped, clamped <= 0.01f)
                CastProtocol.AIRPLAY, CastProtocol.MIRACAST -> Unit
            }
        }
    }

    fun disconnect(context: Context) {
        val ctx = context.applicationContext
        val device = _uiState.value.activeDevice
        activeActionJob?.cancel()
        statusPollJob?.cancel()
        lastLoadedStreamKey = null
        usingDirectCastV2 = false

        scope.launch {
            if (device != null) {
                stopProtocolSilently(device)
            }
            CastLanMediaServer.clearActiveWebStream()
            CastForegroundService.stop(ctx)
            if (device != null && device.protocol != CastProtocol.MIRACAST) {
                resumeLocalExoPlayerIfLoaded()
            }
        }

        _uiState.update {
            it.copy(
                activeDevice = null,
                connectionState = CastConnectionState.DISCONNECTED,
                isRemotePlaying = false,
                isRemoteMuted = false,
                remotePositionMs = 0L,
                remoteDurationMs = 0L,
                webCastUrl = null,
                statusMessage = null,
                errorMessage = null,
                diagnosticHint = null
            )
        }
    }

    fun shutdown(context: Context) {
        stopActiveScan()
        disconnect(context)
        CastLanMediaServer.shutdown()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null, diagnosticHint = null) }
    }

    internal fun upsertDiscoveredDevice(device: CastDevice) {
        _uiState.update { state ->
            val current = state.discoveredDevices.toMutableList()
            val existingIdx = findMatchingDeviceIndex(current, device)
            if (existingIdx >= 0) {
                val existing = current[existingIdx]
                current[existingIdx] = mergeCastDevices(existing, device)
            } else {
                current += device
            }
            val sorted = current.sortedWith(
                compareBy<CastDevice> { protocolSortRank(it.protocol) }
                    .thenBy { it.name.lowercase(Locale.US) }
            )
            state.copy(discoveredDevices = sorted)
        }
    }

    private fun removeRouteById(routeId: String) {
        _uiState.update { state ->
            state.copy(
                discoveredDevices = state.discoveredDevices.filterNot {
                    it.protocol == CastProtocol.GOOGLE_CAST && it.routeId == routeId && it.host.isBlank()
                }
            )
        }
    }

    internal fun resetForTesting() {
        stopActiveScan()
        activeActionJob?.cancel()
        statusPollJob?.cancel()
        lastLoadedStreamKey = null
        lastAttemptedDevice = null
        lastAttemptedStream = null
        usingDirectCastV2 = false
        _uiState.value = CastUiState()
    }

    private fun startDlnaStatusPolling(ctx: Context, device: CastDevice) {
        statusPollJob?.cancel()
        statusPollJob = scope.launch {
            var consecutiveStopped = 0
            while (isActive) {
                delay(4_000L)
                val currentActive = _uiState.value.activeDevice
                if (currentActive == null || currentActive.id != device.id) break

                val snap = DlnaCastController.queryStatus(device) ?: continue
                when (snap.transportState.uppercase(Locale.US)) {
                    "PLAYING" -> {
                        consecutiveStopped = 0
                        if (snap.positionMs > 0L) estimatedPositionSec = snap.positionMs / 1000L
                        _uiState.update { s ->
                            s.copy(
                                connectionState = CastConnectionState.PLAYING,
                                isRemotePlaying = true,
                                remotePositionMs = snap.positionMs,
                                remoteDurationMs = snap.durationMs,
                                remoteVolume = snap.volumeFraction ?: s.remoteVolume,
                                isRemoteMuted = snap.isMuted ?: s.isRemoteMuted
                            )
                        }
                    }
                    "PAUSED_PLAYBACK" -> {
                        consecutiveStopped = 0
                        _uiState.update { s ->
                            s.copy(
                                connectionState = CastConnectionState.PAUSED,
                                isRemotePlaying = false,
                                remotePositionMs = snap.positionMs,
                                remoteDurationMs = snap.durationMs,
                                remoteVolume = snap.volumeFraction ?: s.remoteVolume,
                                isRemoteMuted = snap.isMuted ?: s.isRemoteMuted
                            )
                        }
                    }
                    "TRANSITIONING" -> {
                        consecutiveStopped = 0
                        _uiState.update { it.copy(connectionState = CastConnectionState.BUFFERING) }
                    }
                    "STOPPED", "NO_MEDIA_PRESENT" -> {
                        consecutiveStopped++
                        // Require 2 consecutive stopped reads so brief channel-switch gaps don't falsely disconnect
                        if (consecutiveStopped >= 2) {
                            CastForegroundService.stop(ctx)
                            _uiState.update {
                                it.copy(
                                    activeDevice = null,
                                    connectionState = CastConnectionState.DISCONNECTED,
                                    isRemotePlaying = false,
                                    statusMessage = "Wiedergabe auf ${device.name} beendet"
                                )
                            }
                            break
                        }
                    }
                }
            }
        }
    }

    private fun handleGoogleCastRemoteStatus(snap: GoogleCastSdkBridge.RemoteStatusSnapshot) {
        if (usingDirectCastV2) return
        if (!snap.errorDetail.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    connectionState = CastConnectionState.ERROR,
                    isRemotePlaying = false,
                    errorMessage = snap.errorDetail,
                    diagnosticHint = CastDiagnosticHint(
                        title = "Chromecast Wiedergabefehler",
                        detail = "Der Chromecast-Empfänger lehnte diesen Stream-Codec ab. Web-Cast oder DLNA kann als Alternative genutzt werden.",
                        suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                        actionLabel = "Als Web-Cast öffnen"
                    )
                )
            }
            return
        }
        _uiState.update { state ->
            if (state.activeDevice?.protocol != CastProtocol.GOOGLE_CAST) return@update state
            state.copy(
                isRemotePlaying = snap.isPlaying,
                connectionState = when {
                    snap.isBuffering -> CastConnectionState.BUFFERING
                    snap.isPlaying -> CastConnectionState.PLAYING
                    else -> CastConnectionState.PAUSED
                },
                remotePositionMs = snap.positionMs,
                remoteDurationMs = snap.durationMs
            )
        }
    }

    private suspend fun connectGoogleCast(
        ctx: Context,
        device: CastDevice,
        endpoint: CastMediaEndpoint
    ): Result<Unit> {
        val bridge = ensureGoogleCastBridge(ctx)
        val useSdk = withContext(Dispatchers.Main.immediate) {
            val routeId = device.routeId
            if (!routeId.isNullOrBlank() && bridge.hasMediaRoute(routeId)) {
                usingDirectCastV2 = false
                bridge.selectRouteAndLoad(routeId, endpoint) {
                    _uiState.update {
                        it.copy(
                            connectionState = CastConnectionState.PLAYING,
                            isRemotePlaying = true,
                            errorMessage = null,
                            diagnosticHint = null
                        )
                    }
                }
            } else {
                false
            }
        }
        if (useSdk) {
            return Result.success(Unit)
        }

        if (device.host.isNotBlank()) {
            usingDirectCastV2 = true
            return CastV2DirectController.playMedia(device, endpoint)
        }

        return Result.failure(
            IllegalStateException("Google Cast Dienst auf diesem Gerät nicht verfügbar. Bitte IP manuell eingeben oder Web Cast nutzen.")
        )
    }

    private fun buildDiagnosticForProtocolError(device: CastDevice, err: Throwable): CastDiagnosticHint {
        return when (device.protocol) {
            CastProtocol.DLNA -> DlnaCompatibilityEngine.buildDiagnosticForError(device, err)
            CastProtocol.AIRPLAY -> CastDiagnosticHint(
                title = "AirPlay-Empfänger lehnt Stream ab",
                detail = err.localizedMessage ?: "AirPlay 2 Empfänger erfordern HomeKit-Kopplung. Nutze alternativ Web-Cast im Browser.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
            CastProtocol.ROKU -> CastDiagnosticHint(
                title = "Roku-Steuerung nicht freigegeben",
                detail = err.localizedMessage ?: "Aktiviere auf dem Roku die Steuerung durch mobile Apps oder nutze Web-Cast.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
            CastProtocol.GOOGLE_CAST -> CastDiagnosticHint(
                title = "Google Cast Verbindung fehlgeschlagen",
                detail = err.localizedMessage ?: "Prüfe das WLAN und starte den Scan neu, oder nutze Web-Cast als universelle Alternative.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
            else -> CastDiagnosticHint(
                title = "Verbindung zu ${device.name} fehlgeschlagen",
                detail = err.localizedMessage ?: "Empfänger nicht erreichbar.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
        }
    }

    private suspend fun stopProtocolSilently(device: CastDevice) {
        runCatching {
            when (device.protocol) {
                CastProtocol.GOOGLE_CAST -> {
                    CastV2DirectController.disconnect()
                    withContext(Dispatchers.Main.immediate) {
                        googleCastBridge?.disconnect()
                    }
                }
                CastProtocol.DLNA -> DlnaCastController.stop(device)
                CastProtocol.ROKU -> RokuCastController.sendKeypress(device, "Home")
                CastProtocol.AIRPLAY -> AirPlayCastController.stop(device)
                CastProtocol.KODI -> KodiCastController.stop(device)
                CastProtocol.WEB_CAST -> CastLanMediaServer.clearActiveWebStream()
                CastProtocol.MIRACAST -> Unit
            }
        }
    }

    private fun handleGoogleCastSessionEnded(ctx: Context) {
        val active = _uiState.value.activeDevice
        if (active?.protocol == CastProtocol.GOOGLE_CAST && !usingDirectCastV2) {
            lastLoadedStreamKey = null
            CastForegroundService.stop(ctx)
            _uiState.update {
                it.copy(
                    activeDevice = null,
                    connectionState = CastConnectionState.DISCONNECTED,
                    isRemotePlaying = false,
                    statusMessage = null
                )
            }
        }
    }

    private fun stopActiveScan() {
        scanJob?.cancel()
        scanJob = null
        runCatching { nsdScanner?.stop() }
        scope.launch(Dispatchers.Main.immediate) {
            runCatching { googleCastBridge?.stopDiscovery() }
        }
    }

    private fun ensureGoogleCastBridge(ctx: Context): GoogleCastSdkBridge {
        return googleCastBridge ?: synchronized(initLock) {
            googleCastBridge ?: GoogleCastSdkBridge(ctx).also { googleCastBridge = it }
        }
    }

    private fun ensureNsdScanner(ctx: Context): NsdCastDiscoveryScanner {
        return nsdScanner ?: synchronized(initLock) {
            nsdScanner ?: NsdCastDiscoveryScanner(ctx).also { nsdScanner = it }
        }
    }

    private fun isWifiOrEthernetConnected(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(true)
    }

    private suspend fun pauseLocalExoPlayer() {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                KoolTvPlaybackEngine.currentPlayerOrNull()?.pause()
            }
            runCatching {
                com.example.tvlight.service.TvPlayerManager.isUserPlaying = false
                com.example.tvlight.service.TvPlayerManager.currentPlayerOrNull()?.apply {
                    playWhenReady = false
                    pause()
                }
            }
        }
    }

    private suspend fun resumeLocalExoPlayerIfLoaded() {
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val player = KoolTvPlaybackEngine.currentPlayerOrNull()
                if (player != null && player.mediaItemCount > 0) {
                    player.play()
                }
            }
            runCatching {
                val tvLightPlayer = com.example.tvlight.service.TvPlayerManager.currentPlayerOrNull()
                if (tvLightPlayer != null && tvLightPlayer.mediaItemCount > 0 && !com.example.tvlight.service.TvPlayerManager.isShuttingDown) {
                    com.example.tvlight.service.TvPlayerManager.isUserPlaying = true
                    tvLightPlayer.playWhenReady = true
                    tvLightPlayer.play()
                }
            }
        }
    }

    private fun findMatchingDeviceIndex(list: List<CastDevice>, candidate: CastDevice): Int {
        val byId = list.indexOfFirst { it.id == candidate.id }
        if (byId >= 0) return byId

        if (candidate.host.isNotBlank()) {
            val byHost = list.indexOfFirst {
                it.protocol == candidate.protocol &&
                    it.host.equals(candidate.host, ignoreCase = true) &&
                    (it.port == candidate.port || candidate.protocol == CastProtocol.DLNA)
            }
            if (byHost >= 0) return byHost
        }

        if (candidate.protocol == CastProtocol.GOOGLE_CAST) {
            val normalizedName = candidate.name.trim().lowercase(Locale.US)
            return list.indexOfFirst {
                it.protocol == CastProtocol.GOOGLE_CAST &&
                    it.name.trim().lowercase(Locale.US) == normalizedName
            }
        }
        return -1
    }

    private fun mergeCastDevices(existing: CastDevice, incoming: CastDevice): CastDevice {
        val mergedManufacturer = incoming.manufacturer.ifBlank { existing.manufacturer }
        val mergedModel = incoming.modelName.ifBlank { existing.modelName }
        val mergedName = incoming.name.ifBlank { existing.name }
        val mergedProfile = if (incoming.dlnaProfile != DlnaDeviceProfile.GENERIC) {
            incoming.dlnaProfile
        } else if (existing.dlnaProfile != DlnaDeviceProfile.GENERIC) {
            existing.dlnaProfile
        } else {
            DlnaDeviceProfile.detect(mergedManufacturer, mergedModel, mergedName)
        }
        return existing.copy(
            name = mergedName,
            host = incoming.host.ifBlank { existing.host },
            port = if (incoming.port > 0) incoming.port else existing.port,
            modelName = mergedModel,
            manufacturer = mergedManufacturer,
            controlUrl = incoming.controlUrl ?: existing.controlUrl,
            renderingControlUrl = incoming.renderingControlUrl ?: existing.renderingControlUrl,
            avTransportServiceType = incoming.avTransportServiceType.ifBlank { existing.avTransportServiceType },
            renderingControlServiceType = incoming.renderingControlServiceType.ifBlank { existing.renderingControlServiceType },
            connectionManagerUrl = incoming.connectionManagerUrl ?: existing.connectionManagerUrl,
            dlnaProfile = mergedProfile,
            routeId = incoming.routeId ?: existing.routeId,
            authHeader = incoming.authHeader ?: existing.authHeader
        )
    }

    private fun protocolSortRank(protocol: CastProtocol): Int = when (protocol) {
        CastProtocol.GOOGLE_CAST -> 0
        CastProtocol.DLNA -> 1
        CastProtocol.ROKU -> 2
        CastProtocol.AIRPLAY -> 3
        CastProtocol.KODI -> 4
        CastProtocol.WEB_CAST -> 5
        CastProtocol.MIRACAST -> 6
    }

    private fun streamKey(stream: PlayableStream): String = "${stream.id}|${stream.streamUrl}"
}
