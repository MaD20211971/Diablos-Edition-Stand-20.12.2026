package com.example.cast

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class CastProtocol(
    val displayName: String,
    val shortBadge: String,
    val defaultPort: Int
) {
    GOOGLE_CAST("Google Cast", "Chromecast", 8009),
    DLNA("DLNA / UPnP", "DLNA", 9197),
    ROKU("Roku", "Roku", 8060),
    AIRPLAY("AirPlay", "AirPlay", 7000),
    KODI("Kodi", "Kodi", 8080),
    WEB_CAST("Web Browser", "Web", 8090),
    MIRACAST("Miracast", "Miracast", 0)
}

/**
 * Manufacturer-specific DLNA / UPnP compatibility profiles.
 * Governs Stop-before-SetURI sequencing, post-SetURI delay, DIDL-Lite flags,
 * and whether HLS live streams should prefer the continuous MPEG-TS bridge.
 */
enum class DlnaDeviceProfile(
    val displayLabel: String,
    val preferTsBridgeForLiveHls: Boolean,
    val stopBeforeSetUri: Boolean,
    val setUriToPlayDelayMs: Long,
    val allowEmptyMetadataFallback: Boolean
) {
    SAMSUNG_TIZEN(
        displayLabel = "Samsung Smart TV",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 260L,
        allowEmptyMetadataFallback = true
    ),
    LG_WEBOS(
        displayLabel = "LG webOS TV",
        preferTsBridgeForLiveHls = false,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 220L,
        allowEmptyMetadataFallback = true
    ),
    SONY_BRAVIA(
        displayLabel = "Sony Bravia",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 300L,
        allowEmptyMetadataFallback = true
    ),
    PHILIPS(
        displayLabel = "Philips Smart TV",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 280L,
        allowEmptyMetadataFallback = true
    ),
    PANASONIC(
        displayLabel = "Panasonic Viera",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 320L,
        allowEmptyMetadataFallback = true
    ),
    HISENSE_VIDAA(
        displayLabel = "Hisense / Vidaa TV",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 240L,
        allowEmptyMetadataFallback = true
    ),
    ANDROID_FIRE_TV(
        displayLabel = "Android / Fire TV",
        preferTsBridgeForLiveHls = false,
        stopBeforeSetUri = false,
        setUriToPlayDelayMs = 120L,
        allowEmptyMetadataFallback = true
    ),
    KODI_UPNP(
        displayLabel = "Kodi UPnP",
        preferTsBridgeForLiveHls = false,
        stopBeforeSetUri = false,
        setUriToPlayDelayMs = 100L,
        allowEmptyMetadataFallback = true
    ),
    XBOX_CONSOLE(
        displayLabel = "Xbox / Konsole",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 250L,
        allowEmptyMetadataFallback = true
    ),
    AV_RECEIVER(
        displayLabel = "AV-Receiver / Audio",
        preferTsBridgeForLiveHls = false,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 220L,
        allowEmptyMetadataFallback = true
    ),
    GENERIC(
        displayLabel = "DLNA Empfänger",
        preferTsBridgeForLiveHls = true,
        stopBeforeSetUri = true,
        setUriToPlayDelayMs = 200L,
        allowEmptyMetadataFallback = true
    );

    companion object {
        fun detect(manufacturer: String, modelName: String, friendlyName: String): DlnaDeviceProfile {
            val combined = "$manufacturer $modelName $friendlyName".lowercase(Locale.US)
            return when {
                combined.contains("samsung") || combined.contains("tizen") || combined.contains("[tv]") -> SAMSUNG_TIZEN
                combined.contains("lg electronics") || combined.contains("webos") || combined.contains("lge") -> LG_WEBOS
                combined.contains("sony") || combined.contains("bravia") -> SONY_BRAVIA
                combined.contains("philips") || combined.contains("tp vision") -> PHILIPS
                combined.contains("panasonic") || combined.contains("viera") -> PANASONIC
                combined.contains("hisense") || combined.contains("vidaa") || combined.contains("loewe") || combined.contains("grundig") || combined.contains("telefunken") || combined.contains("vestel") -> HISENSE_VIDAA
                combined.contains("kodi") || combined.contains("xbmc") -> KODI_UPNP
                combined.contains("xbox") || combined.contains("microsoft") -> XBOX_CONSOLE
                combined.contains("denon") || combined.contains("marantz") || combined.contains("yamaha") || combined.contains("onkyo") || combined.contains("pioneer") || combined.contains("sonos") || combined.contains("bose") || combined.contains("heos") -> AV_RECEIVER
                combined.contains("android") || combined.contains("google tv") || combined.contains("fire tv") || combined.contains("firetv") || combined.contains("shield") || combined.contains("bubbleupnp") || combined.contains("airscreen") || combined.contains("vlc") -> ANDROID_FIRE_TV
                else -> GENERIC
            }
        }
    }
}

@Immutable
data class CastDevice(
    val id: String,
    val name: String,
    val protocol: CastProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val modelName: String = "",
    val controlUrl: String? = null,
    val renderingControlUrl: String? = null,
    val routeId: String? = null,
    val isManual: Boolean = false,
    val authHeader: String? = null,
    val manufacturer: String = "",
    val avTransportServiceType: String = "urn:schemas-upnp-org:service:AVTransport:1",
    val renderingControlServiceType: String = "urn:schemas-upnp-org:service:RenderingControl:1",
    val connectionManagerUrl: String? = null,
    val dlnaProfile: DlnaDeviceProfile = DlnaDeviceProfile.GENERIC,
    val username: String = "",
    val password: String = ""
) {
    val subtitle: String
        get() = buildString {
            append(protocol.displayName)
            val detail = when {
                protocol == CastProtocol.DLNA && manufacturer.isNotBlank() &&
                    !name.contains(manufacturer, ignoreCase = true) -> {
                    if (modelName.isNotBlank() && !modelName.equals(manufacturer, ignoreCase = true)) {
                        "$manufacturer $modelName"
                    } else {
                        manufacturer
                    }
                }
                modelName.isNotBlank() && !modelName.equals(name, ignoreCase = true) -> modelName
                host.isNotBlank() && protocol != CastProtocol.MIRACAST && protocol != CastProtocol.WEB_CAST -> host
                else -> ""
            }
            if (detail.isNotBlank()) {
                append(" • ")
                append(detail)
            }
        }
}

enum class CastConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR
}

enum class CastDiagnosticAction {
    RETRY_DLNA_TS_BRIDGE,
    OPEN_WEB_CAST,
    OPEN_MIRACAST,
    RESCAN_DEVICES
}

@Immutable
data class CastDiagnosticHint(
    val title: String,
    val detail: String,
    val suggestedAction: CastDiagnosticAction? = null,
    val actionLabel: String? = null
)

@Immutable
data class CastMediaEndpoint(
    val token: String,
    val lanIp: String,
    val port: Int,
    val streamUrl: String,
    val webReceiverUrl: String,
    val mimeType: String,
    val title: String,
    val subtitle: String,
    val isLive: Boolean,
    val posterUrl: String,
    val tsBridgeStreamUrl: String? = null,
    val directStreamUrl: String? = null,
    val isAudioOnly: Boolean = false,
    val startPositionMs: Long = 0L,
    val localArtUrl: String? = null
)

@Immutable
data class CastUiState(
    val isSheetOpen: Boolean = false,
    val isScanning: Boolean = false,
    val isWifiConnected: Boolean = true,
    val localIpAddress: String? = null,
    val discoveredDevices: List<CastDevice> = emptyList(),
    val savedManualDevices: List<CastDevice> = emptyList(),
    val activeDevice: CastDevice? = null,
    val connectionState: CastConnectionState = CastConnectionState.DISCONNECTED,
    val isRemotePlaying: Boolean = false,
    val isRemoteMuted: Boolean = false,
    val remoteVolume: Float = 0.75f,
    val remotePositionMs: Long = 0L,
    val remoteDurationMs: Long = 0L,
    val useRelayProxy: Boolean = true,
    val useDlnaTsBridge: Boolean = true,
    val webCastUrl: String? = null,
    val isMiracastDisplayConnected: Boolean = false,
    val miracastDisplayName: String? = null,
    val activeStreamTitle: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val diagnosticHint: CastDiagnosticHint? = null
) {
    val isCastActive: Boolean
        get() = activeDevice != null && (
            connectionState == CastConnectionState.CONNECTING ||
                connectionState == CastConnectionState.CONNECTED ||
                connectionState == CastConnectionState.BUFFERING ||
                connectionState == CastConnectionState.PLAYING ||
                connectionState == CastConnectionState.PAUSED
            )
}
