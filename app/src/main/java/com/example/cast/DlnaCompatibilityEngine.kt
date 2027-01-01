package com.example.cast

import java.io.IOException
import java.util.Locale
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Full-compatibility DLNA / UPnP AVTransport (:1 / :2) & RenderingControl (:1 / :2) engine.
 * Handles manufacturer quirks for Samsung Tizen, LG webOS, Sony Bravia, Philips, Panasonic,
 * Hisense, Android/Fire TV, Xbox, Kodi UPnP, and AV-Receivers with multi-stage MIME/DIDL
 * fallbacks, HLS-to-MPEG-TS bridge failover, SOAP fault parsing, and live status polling.
 */
object DlnaCompatibilityEngine {

    private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
    private val ERROR_CODE_REGEX = Regex("""<errorCode[^>]*>(\d+)</errorCode>""", RegexOption.IGNORE_CASE)
    private val ERROR_DESC_REGEX = Regex("""<errorDescription[^>]*>([^<]+)</errorDescription>""", RegexOption.IGNORE_CASE)

    data class DlnaPlayAttempt(
        val label: String,
        val mediaUrl: String,
        val mimeType: String,
        val didlLiteXml: String?,
        val usesTsBridge: Boolean
    )

    data class DlnaStatusSnapshot(
        val transportState: String,
        val positionMs: Long,
        val durationMs: Long,
        val volumeFraction: Float?,
        val isMuted: Boolean?
    )

    class DlnaSoapException(
        val action: String,
        val httpCode: Int,
        val upnpErrorCode: Int?,
        val upnpErrorDescription: String?
    ) : IOException(
        buildString {
            append("DLNA $action fehlgeschlagen (HTTP $httpCode")
            if (upnpErrorCode != null) append(", UPnP $upnpErrorCode")
            if (!upnpErrorDescription.isNullOrBlank()) append(": $upnpErrorDescription")
            append(")")
        }
    )

    internal fun buildDidlLiteMetadata(
        url: String,
        title: String,
        mimeType: String,
        isLive: Boolean,
        isAudioOnly: Boolean,
        posterUrl: String = "",
        useWildcardProtocolInfo: Boolean = false
    ): String {
        val safeTitle = CastLanHttp.xmlEscape(title.ifBlank { "Diablos Edition" })
        val safeUrl = CastLanHttp.xmlEscape(url)
        val safeMime = CastLanHttp.xmlEscape(mimeType)
        val upnpClass = when {
            isAudioOnly && isLive -> "object.item.audioItem.audioBroadcast"
            isAudioOnly -> "object.item.audioItem.musicTrack"
            isLive -> "object.item.videoItem.videoBroadcast"
            else -> "object.item.videoItem"
        }
        val protocolInfo = if (useWildcardProtocolInfo) {
            "http-get:*:$safeMime:*"
        } else {
            val features = CastLanMediaServer.buildDlnaContentFeaturesHeader(mimeType, isLive)
            "http-get:*:$safeMime:$features"
        }
        val albumArtTag = if (posterUrl.startsWith("http", ignoreCase = true)) {
            val cleanArt = posterUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val profileAttr = when {
                cleanArt.endsWith(".jpg") || cleanArt.endsWith(".jpeg") -> " dlna:profileID=\"JPEG_MED\""
                cleanArt.endsWith(".png") -> " dlna:profileID=\"PNG_LRG\""
                else -> ""
            }
            "<upnp:albumArtURI$profileAttr>${CastLanHttp.xmlEscape(posterUrl)}</upnp:albumArtURI>"
        } else {
            ""
        }
        return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:dlna="urn:schemas-dlna-org:metadata-1-0/"><item id="0" parentID="-1" restricted="1"><dc:title>$safeTitle</dc:title><upnp:class>$upnpClass</upnp:class>$albumArtTag<res protocolInfo="$protocolInfo">$safeUrl</res></item></DIDL-Lite>"""
    }

    internal fun buildSoapEnvelope(
        serviceType: String,
        action: String,
        innerXml: String
    ): String {
        return """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$serviceType">$innerXml</u:$action></s:Body></s:Envelope>"""
    }

    internal fun buildCompatibilityAttempts(
        device: CastDevice,
        endpoint: CastMediaEndpoint,
        preferTsBridge: Boolean
    ): List<DlnaPlayAttempt> {
        val attempts = ArrayList<DlnaPlayAttempt>(5)
        val profile = device.dlnaProfile

        if (endpoint.isAudioOnly) {
            val artUrl = endpoint.localArtUrl?.takeIf { it.isNotBlank() } ?: endpoint.posterUrl
            val isHlsRadio = endpoint.mimeType.contains("mpegurl", ignoreCase = true) ||
                endpoint.streamUrl.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)

            if (isHlsRadio) {
                attempts += DlnaPlayAttempt(
                    label = "Audio HLS Standard (application/vnd.apple.mpegurl)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "application/vnd.apple.mpegurl",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "application/vnd.apple.mpegurl",
                        isLive = true,
                        isAudioOnly = true,
                        posterUrl = artUrl,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
                attempts += DlnaPlayAttempt(
                    label = "Audio HLS Legacy (application/x-mpegURL)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "application/x-mpegURL",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "application/x-mpegURL",
                        isLive = true,
                        isAudioOnly = true,
                        posterUrl = artUrl,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
                val tsUrl = endpoint.tsBridgeStreamUrl
                if (tsUrl != null) {
                    attempts += DlnaPlayAttempt(
                        label = "Audio MPEG-TS Brücke (video/mp2t)",
                        mediaUrl = tsUrl,
                        mimeType = "video/mp2t",
                        didlLiteXml = buildDidlLiteMetadata(
                            url = tsUrl,
                            title = endpoint.title,
                            mimeType = "video/mp2t",
                            isLive = true,
                            isAudioOnly = false,
                            posterUrl = artUrl
                        ),
                        usesTsBridge = true
                    )
                }
                if (profile.allowEmptyMetadataFallback) {
                    attempts += DlnaPlayAttempt(
                        label = "Audio Minimal (ohne DIDL)",
                        mediaUrl = endpoint.streamUrl,
                        mimeType = endpoint.mimeType,
                        didlLiteXml = "",
                        usesTsBridge = false
                    )
                }
                return attempts
            }

            attempts += DlnaPlayAttempt(
                label = "Audio Live Standard (${endpoint.mimeType})",
                mediaUrl = endpoint.streamUrl,
                mimeType = endpoint.mimeType,
                didlLiteXml = buildDidlLiteMetadata(
                    url = endpoint.streamUrl,
                    title = endpoint.title,
                    mimeType = endpoint.mimeType,
                    isLive = endpoint.isLive,
                    isAudioOnly = true,
                    posterUrl = artUrl
                ),
                usesTsBridge = false
            )
            // Keep local LAN JPEG albumArtURI on musicTrack so Smart TVs display the station image
            attempts += DlnaPlayAttempt(
                label = "Audio Kompatibel (${endpoint.mimeType})",
                mediaUrl = endpoint.streamUrl,
                mimeType = endpoint.mimeType,
                didlLiteXml = buildDidlLiteMetadata(
                    url = endpoint.streamUrl,
                    title = endpoint.title,
                    mimeType = endpoint.mimeType,
                    isLive = false,
                    isAudioOnly = true,
                    posterUrl = artUrl,
                    useWildcardProtocolInfo = true
                ),
                usesTsBridge = false
            )
            if (!endpoint.mimeType.equals("audio/mpeg", ignoreCase = true)) {
                attempts += DlnaPlayAttempt(
                    label = "Audio Universal (audio/mpeg)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "audio/mpeg",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "audio/mpeg",
                        isLive = false,
                        isAudioOnly = true,
                        posterUrl = artUrl,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
            }
            // Dedicated safety fallback without albumArtURI only if the TV rejects cover metadata
            if (artUrl.isNotBlank()) {
                attempts += DlnaPlayAttempt(
                    label = "Audio Kompatibel (ohne Cover)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = endpoint.mimeType,
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = endpoint.mimeType,
                        isLive = false,
                        isAudioOnly = true,
                        posterUrl = "",
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
            }
            if (profile.allowEmptyMetadataFallback) {
                attempts += DlnaPlayAttempt(
                    label = "Audio Minimal (ohne DIDL)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = endpoint.mimeType,
                    didlLiteXml = "",
                    usesTsBridge = false
                )
            }
            val directUrl = endpoint.directStreamUrl
            if (!directUrl.isNullOrBlank() && directUrl != endpoint.streamUrl) {
                attempts += DlnaPlayAttempt(
                    label = "Audio Direkt-Stream (ohne Proxy)",
                    mediaUrl = directUrl,
                    mimeType = endpoint.mimeType,
                    didlLiteXml = buildDidlLiteMetadata(
                        url = directUrl,
                        title = endpoint.title,
                        mimeType = endpoint.mimeType,
                        isLive = false,
                        isAudioOnly = true,
                        posterUrl = artUrl,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
            }
            return attempts
        }

        val isHlsOrLive = endpoint.isLive ||
            endpoint.mimeType.contains("mpegurl", ignoreCase = true) ||
            endpoint.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

        if (isHlsOrLive) {
            val tsUrl = endpoint.tsBridgeStreamUrl
            val useTsFirst = tsUrl != null && (preferTsBridge && profile.preferTsBridgeForLiveHls)

            if (useTsFirst && tsUrl != null) {
                // 1. Continuous MPEG-TS bridge (gold standard for Samsung, Sony, Philips, Panasonic, Hisense, Xbox)
                attempts += DlnaPlayAttempt(
                    label = "MPEG-TS Brücke (video/mp2t)",
                    mediaUrl = tsUrl,
                    mimeType = "video/mp2t",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = tsUrl,
                        title = endpoint.title,
                        mimeType = "video/mp2t",
                        isLive = true,
                        isAudioOnly = false,
                        posterUrl = endpoint.posterUrl
                    ),
                    usesTsBridge = true
                )
                // 2. Alternative video/mpeg MIME for older Samsung/Panasonic/Philips renderers
                attempts += DlnaPlayAttempt(
                    label = "MPEG-TS Fallback (video/mpeg)",
                    mediaUrl = tsUrl,
                    mimeType = "video/mpeg",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = tsUrl,
                        title = endpoint.title,
                        mimeType = "video/mpeg",
                        isLive = true,
                        isAudioOnly = false,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = true
                )
                // 3. Native HLS over proxy (for newer models that accept HLS directly)
                attempts += DlnaPlayAttempt(
                    label = "HLS Direkt (application/vnd.apple.mpegurl)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "application/vnd.apple.mpegurl",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "application/vnd.apple.mpegurl",
                        isLive = true,
                        isAudioOnly = false,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
                // 4. Minimal empty metadata with TS bridge
                if (profile.allowEmptyMetadataFallback) {
                    attempts += DlnaPlayAttempt(
                        label = "MPEG-TS Minimal (ohne DIDL)",
                        mediaUrl = tsUrl,
                        mimeType = "video/mp2t",
                        didlLiteXml = "",
                        usesTsBridge = true
                    )
                }
            } else {
                // LG webOS, Android/Fire TV, Kodi UPnP, or user explicitly disabled TS-first
                attempts += DlnaPlayAttempt(
                    label = "HLS Standard (application/vnd.apple.mpegurl)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "application/vnd.apple.mpegurl",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "application/vnd.apple.mpegurl",
                        isLive = true,
                        isAudioOnly = false,
                        posterUrl = endpoint.posterUrl,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
                attempts += DlnaPlayAttempt(
                    label = "HLS Legacy (application/x-mpegURL)",
                    mediaUrl = endpoint.streamUrl,
                    mimeType = "application/x-mpegURL",
                    didlLiteXml = buildDidlLiteMetadata(
                        url = endpoint.streamUrl,
                        title = endpoint.title,
                        mimeType = "application/x-mpegURL",
                        isLive = true,
                        isAudioOnly = false,
                        useWildcardProtocolInfo = true
                    ),
                    usesTsBridge = false
                )
                if (tsUrl != null) {
                    attempts += DlnaPlayAttempt(
                        label = "MPEG-TS Brücke Fallback (video/mp2t)",
                        mediaUrl = tsUrl,
                        mimeType = "video/mp2t",
                        didlLiteXml = buildDidlLiteMetadata(
                            url = tsUrl,
                            title = endpoint.title,
                            mimeType = "video/mp2t",
                            isLive = true,
                            isAudioOnly = false,
                            posterUrl = endpoint.posterUrl
                        ),
                        usesTsBridge = true
                    )
                }
                if (profile.allowEmptyMetadataFallback) {
                    attempts += DlnaPlayAttempt(
                        label = "Minimal (ohne DIDL)",
                        mediaUrl = tsUrl ?: endpoint.streamUrl,
                        mimeType = if (tsUrl != null) "video/mp2t" else endpoint.mimeType,
                        didlLiteXml = "",
                        usesTsBridge = tsUrl != null
                    )
                }
            }
            return attempts
        }

        // VOD / Offline MP4 / MKV / WebM
        attempts += DlnaPlayAttempt(
            label = "VOD Standard (${endpoint.mimeType})",
            mediaUrl = endpoint.streamUrl,
            mimeType = endpoint.mimeType,
            didlLiteXml = buildDidlLiteMetadata(
                url = endpoint.streamUrl,
                title = endpoint.title,
                mimeType = endpoint.mimeType,
                isLive = false,
                isAudioOnly = false,
                posterUrl = endpoint.posterUrl
            ),
            usesTsBridge = false
        )
        attempts += DlnaPlayAttempt(
            label = "VOD Kompatibel (video/mp4)",
            mediaUrl = endpoint.streamUrl,
            mimeType = "video/mp4",
            didlLiteXml = buildDidlLiteMetadata(
                url = endpoint.streamUrl,
                title = endpoint.title,
                mimeType = "video/mp4",
                isLive = false,
                isAudioOnly = false,
                useWildcardProtocolInfo = true
            ),
            usesTsBridge = false
        )
        if (profile.allowEmptyMetadataFallback) {
            attempts += DlnaPlayAttempt(
                label = "VOD Minimal (ohne DIDL)",
                mediaUrl = endpoint.streamUrl,
                mimeType = endpoint.mimeType,
                didlLiteXml = "",
                usesTsBridge = false
            )
        }
        return attempts
    }

    fun playMediaWithFallback(
        device: CastDevice,
        endpoint: CastMediaEndpoint,
        preferTsBridge: Boolean = true
    ): Result<DlnaPlayAttempt> {
        val avUrl = device.controlUrl?.takeIf { it.isNotBlank() }
            ?: return Result.failure(
                IOException("Keine DLNA AVTransport-Steuerungs-URL für '${device.name}' ermittelt.")
            )
        val serviceType = device.avTransportServiceType.ifBlank {
            "urn:schemas-upnp-org:service:AVTransport:1"
        }
        val profile = device.dlnaProfile

        // Many TVs (Samsung, LG, Sony, Philips, Panasonic) reject SetAVTransportURI if not stopped first
        if (profile.stopBeforeSetUri) {
            runCatching {
                sendSoap(
                    avUrl,
                    serviceType,
                    "Stop",
                    buildSoapEnvelope(serviceType, "Stop", "<InstanceID>0</InstanceID>")
                )
            }
        }

        val attempts = buildCompatibilityAttempts(device, endpoint, preferTsBridge)
        var lastError: Throwable? = null

        for (attempt in attempts) {
            val attemptOutcome = runCatching {
                val uriEscaped = CastLanHttp.xmlEscape(attempt.mediaUrl)
                val metaEscaped = attempt.didlLiteXml?.takeIf { it.isNotEmpty() }
                    ?.let { CastLanHttp.xmlEscape(it) }
                    .orEmpty()

                val setUriBody = buildSoapEnvelope(
                    serviceType = serviceType,
                    action = "SetAVTransportURI",
                    innerXml = "<InstanceID>0</InstanceID><CurrentURI>$uriEscaped</CurrentURI><CurrentURIMetaData>$metaEscaped</CurrentURIMetaData>"
                )
                sendSoap(avUrl, serviceType, "SetAVTransportURI", setUriBody)

                if (profile.setUriToPlayDelayMs > 0L) {
                    runCatching { Thread.sleep(profile.setUriToPlayDelayMs) }
                }

                val playBody = buildSoapEnvelope(
                    serviceType = serviceType,
                    action = "Play",
                    innerXml = "<InstanceID>0</InstanceID><Speed>1</Speed>"
                )
                try {
                    sendSoap(avUrl, serviceType, "Play", playBody)
                } catch (playErr: DlnaSoapException) {
                    // Some Samsung/LG TVs auto-play on SetAVTransportURI and return UPnP 701 on redundant Play
                    if (playErr.upnpErrorCode == 701) {
                        val state = queryTransportState(avUrl, serviceType)
                        if (state.equals("PLAYING", ignoreCase = true) ||
                            state.equals("TRANSITIONING", ignoreCase = true)
                        ) {
                            return@runCatching attempt
                        }
                        // Retry Play once after a short settle wait
                        runCatching { Thread.sleep(350L) }
                        sendSoap(avUrl, serviceType, "Play", playBody)
                    } else {
                        throw playErr
                    }
                }
                attempt
            }

            if (attemptOutcome.isSuccess) {
                if (!endpoint.isLive && endpoint.startPositionMs > 5_000L) {
                    runCatching {
                        Thread.sleep(400L)
                        seekToSeconds(device, endpoint.startPositionMs / 1000L)
                    }
                }
                return attemptOutcome
            }
            lastError = attemptOutcome.exceptionOrNull()
        }

        return Result.failure(lastError ?: IOException("DLNA Wiedergabe fehlgeschlagen"))
    }

    fun play(device: CastDevice): Result<Unit> = runCatching {
        val avUrl = requireNotNull(device.controlUrl?.takeIf { it.isNotBlank() }) { "DLNA AVTransport URL fehlt" }
        val serviceType = device.avTransportServiceType.ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" }
        sendSoap(
            avUrl,
            serviceType,
            "Play",
            buildSoapEnvelope(serviceType, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
        )
    }

    fun pause(device: CastDevice): Result<Unit> = runCatching {
        val avUrl = requireNotNull(device.controlUrl?.takeIf { it.isNotBlank() }) { "DLNA AVTransport URL fehlt" }
        val serviceType = device.avTransportServiceType.ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" }
        sendSoap(
            avUrl,
            serviceType,
            "Pause",
            buildSoapEnvelope(serviceType, "Pause", "<InstanceID>0</InstanceID>")
        )
    }

    fun stop(device: CastDevice): Result<Unit> = runCatching {
        val avUrl = device.controlUrl?.takeIf { it.isNotBlank() } ?: return@runCatching
        val serviceType = device.avTransportServiceType.ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" }
        sendSoap(
            avUrl,
            serviceType,
            "Stop",
            buildSoapEnvelope(serviceType, "Stop", "<InstanceID>0</InstanceID>")
        )
    }

    fun seekToSeconds(device: CastDevice, positionSeconds: Long): Result<Unit> = runCatching {
        val avUrl = requireNotNull(device.controlUrl?.takeIf { it.isNotBlank() }) { "DLNA AVTransport URL fehlt" }
        val clamped = positionSeconds.coerceAtLeast(0L)
        val target = formatUpnpTime(clamped)
        val serviceType = device.avTransportServiceType.ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" }
        sendSoap(
            avUrl,
            serviceType,
            "Seek",
            buildSoapEnvelope(
                serviceType,
                "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>"
            )
        )
    }

    fun setVolume(device: CastDevice, volumeFraction: Float): Result<Unit> = runCatching {
        val rcUrl = device.renderingControlUrl?.takeIf { it.isNotBlank() } ?: return@runCatching
        val level = (volumeFraction.coerceIn(0f, 1f) * 100f).toInt()
        val serviceType = device.renderingControlServiceType.ifBlank {
            "urn:schemas-upnp-org:service:RenderingControl:1"
        }
        sendSoap(
            rcUrl,
            serviceType,
            "SetVolume",
            buildSoapEnvelope(
                serviceType,
                "SetVolume",
                "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$level</DesiredVolume>"
            )
        )
    }

    fun setMuted(device: CastDevice, muted: Boolean): Result<Unit> = runCatching {
        val rcUrl = device.renderingControlUrl?.takeIf { it.isNotBlank() } ?: return@runCatching
        val flag = if (muted) "1" else "0"
        val serviceType = device.renderingControlServiceType.ifBlank {
            "urn:schemas-upnp-org:service:RenderingControl:1"
        }
        sendSoap(
            rcUrl,
            serviceType,
            "SetMute",
            buildSoapEnvelope(
                serviceType,
                "SetMute",
                "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredMute>$flag</DesiredMute>"
            )
        )
    }

    fun queryStatus(device: CastDevice): DlnaStatusSnapshot? {
        val avUrl = device.controlUrl?.takeIf { it.isNotBlank() } ?: return null
        val avService = device.avTransportServiceType.ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" }
        val transportState = queryTransportState(avUrl, avService) ?: return null

        var posMs = 0L
        var durMs = 0L
        runCatching {
            val posResp = sendSoap(
                avUrl,
                avService,
                "GetPositionInfo",
                buildSoapEnvelope(avService, "GetPositionInfo", "<InstanceID>0</InstanceID>")
            )
            posMs = parseUpnpTimeToMs(extractSimpleTag(posResp, "RelTime"))
            durMs = parseUpnpTimeToMs(extractSimpleTag(posResp, "TrackDuration"))
        }

        var vol: Float? = null
        var muted: Boolean? = null
        val rcUrl = device.renderingControlUrl?.takeIf { it.isNotBlank() }
        if (rcUrl != null) {
            val rcService = device.renderingControlServiceType.ifBlank {
                "urn:schemas-upnp-org:service:RenderingControl:1"
            }
            runCatching {
                val volResp = sendSoap(
                    rcUrl,
                    rcService,
                    "GetVolume",
                    buildSoapEnvelope(rcService, "GetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel>")
                )
                extractSimpleTag(volResp, "CurrentVolume")?.toIntOrNull()?.let { v ->
                    vol = (v / 100f).coerceIn(0f, 1f)
                }
            }
            runCatching {
                val muteResp = sendSoap(
                    rcUrl,
                    rcService,
                    "GetMute",
                    buildSoapEnvelope(rcService, "GetMute", "<InstanceID>0</InstanceID><Channel>Master</Channel>")
                )
                extractSimpleTag(muteResp, "CurrentMute")?.let { m ->
                    muted = m == "1" || m.equals("true", ignoreCase = true)
                }
            }
        }

        return DlnaStatusSnapshot(
            transportState = transportState,
            positionMs = posMs,
            durationMs = durMs,
            volumeFraction = vol,
            isMuted = muted
        )
    }

    private fun queryTransportState(avUrl: String, serviceType: String): String? {
        return runCatching {
            val resp = sendSoap(
                avUrl,
                serviceType,
                "GetTransportInfo",
                buildSoapEnvelope(serviceType, "GetTransportInfo", "<InstanceID>0</InstanceID>")
            )
            extractSimpleTag(resp, "CurrentTransportState")
        }.getOrNull()
    }

    internal fun parseUpnpTimeToMs(raw: String?): Long {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean.equals("NOT_IMPLEMENTED", ignoreCase = true)) return 0L
        val parts = clean.substringBefore('.').split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return ((h * 3600L) + (m * 60L) + s).coerceAtLeast(0L) * 1000L
    }

    internal fun formatUpnpTime(positionSeconds: Long): String {
        val clamped = positionSeconds.coerceAtLeast(0L)
        val hours = clamped / 3600L
        val mins = (clamped % 3600L) / 60L
        val secs = clamped % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
    }

    internal fun buildDiagnosticForError(device: CastDevice, error: Throwable): CastDiagnosticHint {
        val soap = error as? DlnaSoapException
        return when (soap?.upnpErrorCode) {
            714 -> CastDiagnosticHint(
                title = "${device.name} lehnt das Stream-Format ab (UPnP 714)",
                detail = "Dein TV unterstützt diesen Stream-Container nicht direkt über DLNA. Nutze den DLNA MPEG-TS-Kompatibilitätsmodus oder Web-Cast im TV-Browser.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
            716 -> CastDiagnosticHint(
                title = "${device.name} kann dein Smartphone nicht erreichen (UPnP 716)",
                detail = "Prüfe, ob beide Geräte im selben WLAN sind und im Router keine Client-/Gast-WLAN-Isolation aktiv ist.",
                suggestedAction = CastDiagnosticAction.RESCAN_DEVICES,
                actionLabel = "Netzwerk neu scannen"
            )
            701 -> CastDiagnosticHint(
                title = "${device.name} blockiert den Zustandswechsel (UPnP 701)",
                detail = "Der TV war noch mit einer vorherigen Wiedergabe beschäftigt. Erneut verbinden oder Web-Cast nutzen.",
                suggestedAction = CastDiagnosticAction.RETRY_DLNA_TS_BRIDGE,
                actionLabel = "Im DLNA-TS-Modus testen"
            )
            else -> CastDiagnosticHint(
                title = "DLNA-Verbindung zu ${device.name} fehlgeschlagen",
                detail = error.localizedMessage ?: "Der TV hat die Wiedergabe abgelehnt oder nicht geantwortet.",
                suggestedAction = CastDiagnosticAction.OPEN_WEB_CAST,
                actionLabel = "Als Web-Cast öffnen"
            )
        }
    }

    private fun sendSoap(url: String, serviceType: String, action: String, soapXml: String): String {
        val req = Request.Builder()
            .url(url)
            .post(soapXml.toRequestBody(XML_MEDIA_TYPE))
            .header("SOAPACTION", "\"$serviceType#$action\"")
            .header("User-Agent", "Android/UPnP/1.1 DiablosCast/2.0")
            .build()
        CastLanHttp.client.newCall(req).execute().use { resp ->
            val bodyText = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val upnpCode = ERROR_CODE_REGEX.find(bodyText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val upnpDesc = ERROR_DESC_REGEX.find(bodyText)?.groupValues?.getOrNull(1)?.trim()
                throw DlnaSoapException(
                    action = action,
                    httpCode = resp.code,
                    upnpErrorCode = upnpCode,
                    upnpErrorDescription = upnpDesc
                )
            }
            return bodyText
        }
    }

    private fun extractSimpleTag(xml: String, tag: String): String? {
        val regex = Regex("""<$tag[^>]*>([^<]+)</$tag>""", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }
}
