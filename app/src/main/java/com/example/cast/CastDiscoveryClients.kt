package com.example.cast

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Google Cast SDK OptionsProvider registered in AndroidManifest.xml.
 */
class KoolCastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setEnableReconnectionService(true)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * Multi-interface SSDP (UDP 239.255.255.250:1900) scanner + manual Smart-IP DLNA prober.
 * Discovers Samsung Tizen, LG webOS, Sony Bravia, Philips, Panasonic, Hisense, Fire TV,
 * Xbox, AV-Receivers, Roku ECP, and UPnP Kodi instances reliably even on multi-homed networks.
 */
object SsdpDiscoveryScanner {

    private const val MULTICAST_IP = "239.255.255.250"
    private const val MULTICAST_PORT = 1900
    private const val SSDP_USER_AGENT = "Android/UPnP/1.1 DiablosCast/2.0"

    private val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:device:MediaRenderer:2",
        "urn:schemas-upnp-org:service:AVTransport:1",
        "urn:schemas-upnp-org:service:AVTransport:2",
        "upnp:rootdevice",
        "ssdp:all",
        "roku:ecp"
    )

    suspend fun scan(
        context: Context,
        timeoutMs: Long = 3_000L,
        onDeviceFound: (CastDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("KoolTvSsdpScan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val seenLocations = ConcurrentHashMap.newKeySet<String>()
        try {
            val localIps = CastLanMediaServer.listActiveLanIpv4Candidates()
                .map { it.second }
                .distinct()
                .take(3)
            val bindTargets: List<String?> = if (localIps.isEmpty()) listOf(null) else localIps

            coroutineScope {
                for (bindIp in bindTargets) {
                    launch(Dispatchers.IO) {
                        scanOnSingleInterface(
                            bindIp = bindIp,
                            timeoutMs = timeoutMs,
                            seenLocations = seenLocations,
                            onDeviceFound = onDeviceFound
                        )
                    }
                }
            }
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }

    private suspend fun scanOnSingleInterface(
        bindIp: String?,
        timeoutMs: Long,
        seenLocations: MutableSet<String>,
        onDeviceFound: (CastDevice) -> Unit
    ) = coroutineScope {
        val socket = runCatching {
            if (!bindIp.isNullOrBlank()) {
                DatagramSocket(InetSocketAddress(InetAddress.getByName(bindIp), 0))
            } else {
                DatagramSocket()
            }
        }.getOrElse {
            runCatching { DatagramSocket() }.getOrNull() ?: return@coroutineScope
        }

        socket.use { sock ->
            sock.soTimeout = 350
            sock.reuseAddress = true
            sock.broadcast = true
            val multicastAddr = InetAddress.getByName(MULTICAST_IP)

            // Burst 1 immediately, Burst 2 after 350 ms to overcome Wi-Fi UDP packet loss
            sendSsdpSearchBurst(sock, multicastAddr)
            val burst2Job = launch(Dispatchers.IO) {
                delay(350L)
                if (!sock.isClosed) {
                    sendSsdpSearchBurst(sock, multicastAddr)
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val recvBuf = ByteArray(8192)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(recvBuf, recvBuf.size)
                try {
                    sock.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                val headers = parseSsdpHeaders(text)
                val location = headers["location"]?.trim().orEmpty()
                val stHeader = headers["st"] ?: headers["nt"] ?: ""
                val senderIp = packet.address?.hostAddress.orEmpty()
                if (location.isBlank() || !location.startsWith("http", ignoreCase = true)) continue
                if (!seenLocations.add(location)) continue

                // Fetch XML concurrently so a slow TV never stalls SSDP packet reception
                launch(Dispatchers.IO) {
                    if (stHeader.contains("roku:ecp", ignoreCase = true) ||
                        location.contains(":8060", ignoreCase = true)
                    ) {
                        fetchRokuDeviceInfo(location, senderIp)?.let(onDeviceFound)
                    } else {
                        fetchDlnaOrKodiDevice(location, senderIp)?.let(onDeviceFound)
                    }
                }
            }
            burst2Job.cancel()
        }
    }

    private fun sendSsdpSearchBurst(sock: DatagramSocket, targetAddr: InetAddress) {
        for (st in SEARCH_TARGETS) {
            val msg = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("HOST: $MULTICAST_IP:$MULTICAST_PORT\r\n")
                append("MAN: \"ssdp:discover\"\r\n")
                append("MX: 3\r\n")
                append("USER-AGENT: $SSDP_USER_AGENT\r\n")
                append("ST: $st\r\n\r\n")
            }.toByteArray(StandardCharsets.US_ASCII)
            runCatching {
                sock.send(DatagramPacket(msg, msg.size, targetAddr, MULTICAST_PORT))
            }
        }
    }

    /**
     * Resolves a manually entered DLNA TV IP address by first sending unicast SSDP to host:1900
     * and in parallel probing well-known Samsung, LG, Sony, Philips, Panasonic, Kodi, and generic
     * UPnP Device Description endpoints. Eliminates the broken port-1900 SOAP guess.
     */
    suspend fun probeManualDlnaHost(host: String, portHint: Int? = null): CastDevice? = withContext(Dispatchers.IO) {
        if (!CastLanHttp.isAllowedLanHost(host)) return@withContext null

        // 1. Try unicast SSDP directly to target IP:1900 (works even when router blocks multicast!)
        val unicastLocation = sendUnicastSsdpProbe(host)
        if (!unicastLocation.isNullOrBlank()) {
            fetchDlnaOrKodiDevice(unicastLocation, host)?.let { return@withContext it }
        }

        // 2. Probe vendor-specific & standard UPnP Device Description URLs in parallel
        val candidateUrls = LinkedHashSet<String>()
        if (portHint != null && portHint in 1..65535 && portHint != 1900) {
            listOf(
                "/dmr",
                "/dmr.xml",
                "/description.xml",
                "/DeviceDescription.xml",
                "/rootDesc.xml",
                "/upnp/desc.xml",
                "/MediaRenderer/desc.xml",
                "/dlna/device.xml"
            ).forEach { path -> candidateUrls += "http://$host:$portHint$path" }
        }
        // Samsung Tizen / Legacy Smart TV
        candidateUrls += "http://$host:9197/dmr"
        candidateUrls += "http://$host:7676/smp_15_"
        candidateUrls += "http://$host:7676/smp_7_"
        candidateUrls += "http://$host:52235/dmr/SamsungMRDesc.xml"
        // Sony Bravia
        candidateUrls += "http://$host:52323/dmr.xml"
        candidateUrls += "http://$host:52323/MediaRenderer.xml"
        // LG webOS
        candidateUrls += "http://$host:1570/"
        candidateUrls += "http://$host:1719/"
        candidateUrls += "http://$host:1393/"
        // Philips / TP Vision
        candidateUrls += "http://$host:49153/nmrDescription.xml"
        candidateUrls += "http://$host:49152/description.xml"
        // Panasonic Viera
        candidateUrls += "http://$host:55000/dmr/ddd.xml"
        // Kodi / BubbleUPnP / Sonos / Generic UPnP
        candidateUrls += "http://$host:1400/xml/device_description.xml"
        candidateUrls += "http://$host:49152/upnp/renderdesc.xml"
        candidateUrls += "http://$host:58645/dev/desc.xml"
        candidateUrls += "http://$host:8200/rootDesc.xml"

        coroutineScope {
            candidateUrls.map { url ->
                async(Dispatchers.IO) { fetchDlnaOrKodiDevice(url, host) }
            }.awaitAll().firstOrNull { it != null }
        }
    }

    private fun sendUnicastSsdpProbe(host: String): String? {
        return runCatching {
            val targetAddr = InetAddress.getByName(host)
            DatagramSocket().use { sock ->
                sock.soTimeout = 700
                for (st in listOf(
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1",
                    "upnp:rootdevice"
                )) {
                    val msg = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: $host:$MULTICAST_PORT\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 1\r\n")
                        append("USER-AGENT: $SSDP_USER_AGENT\r\n")
                        append("ST: $st\r\n\r\n")
                    }.toByteArray(StandardCharsets.US_ASCII)
                    runCatching { sock.send(DatagramPacket(msg, msg.size, targetAddr, MULTICAST_PORT)) }
                }
                val buf = ByteArray(4096)
                val deadline = System.currentTimeMillis() + 900L
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    val headers = parseSsdpHeaders(String(packet.data, 0, packet.length, StandardCharsets.UTF_8))
                    val loc = headers["location"]?.trim().orEmpty()
                    if (loc.startsWith("http", ignoreCase = true)) return@use loc
                }
                null
            }
        }.getOrNull()
    }

    internal fun parseSsdpHeaders(response: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in response.lines()) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim().lowercase(Locale.US)
                val value = line.substring(colon + 1).trim()
                map[key] = value
            }
        }
        return map
    }

    private data class DeviceXmlFrame(
        var deviceType: String = "",
        var friendlyName: String = "",
        var manufacturer: String = "",
        var modelName: String = "",
        var udn: String = "",
        var avTransportUrl: String? = null,
        var avTransportServiceType: String = "urn:schemas-upnp-org:service:AVTransport:1",
        var renderingControlUrl: String? = null,
        var renderingControlServiceType: String = "urn:schemas-upnp-org:service:RenderingControl:1",
        var connectionManagerUrl: String? = null
    )

    internal fun parseUpnpDeviceDescriptionXml(
        xml: String,
        locationUrl: String,
        fallbackHost: String
    ): CastDevice? {
        val doc = runCatching {
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            factory.newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
        }.getOrNull() ?: return null

        var urlBase: String? = null
        val completedDevices = ArrayList<DeviceXmlFrame>()

        fun localTag(node: org.w3c.dom.Node): String =
            node.nodeName.orEmpty().substringAfter(':').lowercase(Locale.US)

        fun collectDevices(parent: org.w3c.dom.Node) {
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
                val tag = localTag(child)
                if (tag == "urlbase" && urlBase == null) {
                    val v = child.textContent?.trim().orEmpty()
                    if (v.isNotEmpty()) urlBase = v
                } else if (tag == "device") {
                    val frame = DeviceXmlFrame()
                    val devChildren = child.childNodes
                    for (j in 0 until devChildren.length) {
                        val dc = devChildren.item(j)
                        if (dc.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
                        when (localTag(dc)) {
                            "devicetype" -> frame.deviceType = dc.textContent?.trim().orEmpty()
                            "friendlyname" -> frame.friendlyName = dc.textContent?.trim().orEmpty()
                            "manufacturer" -> frame.manufacturer = dc.textContent?.trim().orEmpty()
                            "modelname" -> frame.modelName = dc.textContent?.trim().orEmpty()
                            "udn" -> frame.udn = dc.textContent?.trim().orEmpty()
                            "servicelist" -> {
                                val services = dc.childNodes
                                for (k in 0 until services.length) {
                                    val svc = services.item(k)
                                    if (svc.nodeType != org.w3c.dom.Node.ELEMENT_NODE || localTag(svc) != "service") continue
                                    var svcType = ""
                                    var ctrlUrl = ""
                                    val svcChildren = svc.childNodes
                                    for (m in 0 until svcChildren.length) {
                                        val sc = svcChildren.item(m)
                                        if (sc.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
                                        when (localTag(sc)) {
                                            "servicetype" -> svcType = sc.textContent?.trim().orEmpty()
                                            "controlurl" -> ctrlUrl = sc.textContent?.trim().orEmpty()
                                        }
                                    }
                                    if (svcType.isNotBlank() && ctrlUrl.isNotBlank()) {
                                        val effectiveBase = urlBase?.takeIf { it.startsWith("http", ignoreCase = true) } ?: locationUrl
                                        val resolved = resolveRelativeUrl(effectiveBase, ctrlUrl)
                                        when {
                                            svcType.contains("AVTransport", ignoreCase = true) -> {
                                                frame.avTransportUrl = resolved
                                                frame.avTransportServiceType = svcType
                                            }
                                            svcType.contains("RenderingControl", ignoreCase = true) -> {
                                                frame.renderingControlUrl = resolved
                                                frame.renderingControlServiceType = svcType
                                            }
                                            svcType.contains("ConnectionManager", ignoreCase = true) -> {
                                                frame.connectionManagerUrl = resolved
                                            }
                                        }
                                    }
                                }
                            }
                            "devicelist" -> collectDevices(dc)
                        }
                    }
                    completedDevices.add(frame)
                }
            }
        }

        doc.documentElement?.let { collectDevices(it) }

        // Prefer a device that explicitly exposes AVTransport (and ideally MediaRenderer)
        val rootFrame = completedDevices.lastOrNull()
        val chosen = completedDevices.firstOrNull {
            !it.avTransportUrl.isNullOrBlank() && it.deviceType.contains("MediaRenderer", ignoreCase = true)
        } ?: completedDevices.firstOrNull {
            !it.avTransportUrl.isNullOrBlank()
        } ?: return null

        val avUrl = chosen.avTransportUrl ?: return null
        val renderUrl = chosen.renderingControlUrl ?: completedDevices.firstNotNullOfOrNull { it.renderingControlUrl }
        val connMgrUrl = chosen.connectionManagerUrl ?: completedDevices.firstNotNullOfOrNull { it.connectionManagerUrl }
        val friendlyName = chosen.friendlyName.ifBlank { rootFrame?.friendlyName.orEmpty() }
        val manufacturer = chosen.manufacturer.ifBlank { rootFrame?.manufacturer.orEmpty() }
        val modelName = chosen.modelName.ifBlank { rootFrame?.modelName.orEmpty() }
        val udn = chosen.udn.ifBlank { rootFrame?.udn.orEmpty() }

        val uri = runCatching { URI(locationUrl) }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: fallbackHost
        val port = uri?.port?.takeIf { it > 0 } ?: 80
        val displayName = friendlyName.ifBlank { modelName.ifBlank { "DLNA TV ($host)" } }
        val isKodi = displayName.contains("kodi", ignoreCase = true) ||
            modelName.contains("kodi", ignoreCase = true) ||
            displayName.contains("xbmc", ignoreCase = true)
        val profile = DlnaDeviceProfile.detect(manufacturer, modelName, displayName)

        return CastDevice(
            id = if (udn.isNotBlank()) "dlna_$udn" else "dlna_${host}_$port",
            name = displayName,
            protocol = if (isKodi) CastProtocol.KODI else CastProtocol.DLNA,
            host = host,
            port = if (isKodi) 8080 else port,
            modelName = modelName,
            manufacturer = manufacturer,
            controlUrl = if (isKodi) "http://$host:8080/jsonrpc" else avUrl,
            renderingControlUrl = renderUrl,
            avTransportServiceType = chosen.avTransportServiceType,
            renderingControlServiceType = chosen.renderingControlServiceType,
            connectionManagerUrl = connMgrUrl,
            dlnaProfile = profile
        )
    }

    internal fun parseRokuDeviceInfoXml(xml: String, host: String, port: Int): CastDevice {
        val userName = extractXmlTag(xml, "user-device-name")
        val friendlyName = extractXmlTag(xml, "friendly-device-name")
        val modelName = extractXmlTag(xml, "model-name")
        val serial = extractXmlTag(xml, "serial-number")
        val name = userName.ifBlank { friendlyName.ifBlank { modelName.ifBlank { "Roku ($host)" } } }
        return CastDevice(
            id = if (serial.isNotBlank()) "roku_$serial" else "roku_${host}_$port",
            name = name,
            protocol = CastProtocol.ROKU,
            host = host,
            port = port,
            modelName = modelName
        )
    }

    private fun fetchDlnaOrKodiDevice(locationUrl: String, fallbackHost: String): CastDevice? {
        return runCatching {
            val req = Request.Builder()
                .url(locationUrl)
                .header("User-Agent", SSDP_USER_AGENT)
                .get()
                .build()
            CastLanHttp.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val xml = resp.body?.string().orEmpty()
                if (xml.isBlank()) null else parseUpnpDeviceDescriptionXml(xml, locationUrl, fallbackHost)
            }
        }.getOrNull()
    }

    private fun fetchRokuDeviceInfo(locationUrl: String, fallbackHost: String): CastDevice? {
        val uri = runCatching { URI(locationUrl) }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: fallbackHost
        if (host.isBlank()) return null
        val port = uri?.port?.takeIf { it > 0 } ?: 8060
        return runCatching {
            val req = Request.Builder().url("http://$host:$port/query/device-info").get().build()
            CastLanHttp.client.newCall(req).execute().use { resp ->
                val xml = if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                parseRokuDeviceInfoXml(xml, host, port)
            }
        }.getOrElse {
            CastDevice(
                id = "roku_${host}_$port",
                name = "Roku ($host)",
                protocol = CastProtocol.ROKU,
                host = host,
                port = port
            )
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        val trimmed = relative.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        return runCatching {
            val base = URI(baseUrl)
            if (trimmed.startsWith("/")) {
                val portPart = if (base.port > 0) ":${base.port}" else ""
                "${base.scheme}://${base.host}$portPart$trimmed"
            } else {
                base.resolve(trimmed).toString()
            }
        }.getOrDefault(trimmed)
    }

    private fun extractXmlTag(xml: String, tag: String): String {
        val open = "<$tag>"
        val close = "</$tag>"
        val start = xml.indexOf(open, ignoreCase = true)
        if (start < 0) return ""
        val end = xml.indexOf(close, start + open.length, ignoreCase = true)
        if (end < 0) return ""
        return xml.substring(start + open.length, end).trim()
    }
}

/**
 * Android NsdManager (mDNS / Bonjour) scanner for AirPlay, Kodi JSON-RPC, and Google Cast.
 * Uses a WifiManager MulticastLock and a serialized resolve queue on API < 34 to prevent
 * Android's notorious FAILURE_ALREADY_ACTIVE (errorCode 3) when multiple devices respond at once.
 */
class NsdCastDiscoveryScanner(private val context: Context) {

    private val nsdManager: NsdManager? = runCatching {
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }.getOrNull()

    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val pendingResolveQueue = ArrayDeque<Triple<NsdServiceInfo, CastProtocol, (CastDevice) -> Unit>>()
    private val isResolvingLegacy = AtomicBoolean(false)
    private val lock = Any()
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start(onDeviceFound: (CastDevice) -> Unit) {
        stop()
        val mgr = nsdManager ?: return
        acquireMulticastLock()

        val serviceTypes = listOf(
            "_googlecast._tcp." to CastProtocol.GOOGLE_CAST,
            "_airplay._tcp." to CastProtocol.AIRPLAY,
            "_xbmc-jsonrpc-h._tcp." to CastProtocol.KODI
        )
        for ((serviceType, protocol) in serviceTypes) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                override fun onDiscoveryStarted(serviceType: String?) = Unit
                override fun onDiscoveryStopped(serviceType: String?) = Unit
                override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                    val info = serviceInfo ?: return
                    resolveService(mgr, info, protocol, onDeviceFound)
                }
            }
            runCatching {
                mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                synchronized(lock) { activeListeners += listener }
            }
        }
    }

    fun stop() {
        val mgr = nsdManager
        val toStop = synchronized(lock) {
            pendingResolveQueue.clear()
            isResolvingLegacy.set(false)
            val copy = activeListeners.toList()
            activeListeners.clear()
            copy
        }
        if (mgr != null) {
            for (listener in toStop) {
                runCatching { mgr.stopServiceDiscovery(listener) }
            }
        }
        releaseMulticastLock()
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            if (multicastLock == null) {
                multicastLock = wm.createMulticastLock("DiablosNsdScan").apply { setReferenceCounted(false) }
            }
            if (multicastLock?.isHeld == false) multicastLock?.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(
        mgr: NsdManager,
        serviceInfo: NsdServiceInfo,
        protocol: CastProtocol,
        onDeviceFound: (CastDevice) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                mgr.registerServiceInfoCallback(
                    serviceInfo,
                    sharedNsdResolveExecutor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                        override fun onServiceLost() = Unit
                        override fun onServiceInfoCallbackUnregistered() = Unit
                        override fun onServiceUpdated(updated: NsdServiceInfo) {
                            val host = updated.hostAddresses
                                .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
                                ?.hostAddress
                                ?: updated.hostAddresses.firstOrNull { !it.isLoopbackAddress }?.hostAddress
                            if (!host.isNullOrBlank()) {
                                buildNsdCastDevice(updated, host, protocol)?.let(onDeviceFound)
                                runCatching { mgr.unregisterServiceInfoCallback(this) }
                            }
                        }
                    }
                )
            }
        } else {
            synchronized(lock) {
                pendingResolveQueue.addLast(Triple(serviceInfo, protocol, onDeviceFound))
            }
            drainLegacyResolveQueue(mgr)
        }
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyResolveQueue(mgr: NsdManager) {
        if (!isResolvingLegacy.compareAndSet(false, true)) return
        val next = synchronized(lock) {
            if (pendingResolveQueue.isEmpty()) null else pendingResolveQueue.removeFirst()
        }
        if (next == null) {
            isResolvingLegacy.set(false)
            return
        }
        val (serviceInfo, protocol, onDeviceFound) = next
        val started = runCatching {
            mgr.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                        isResolvingLegacy.set(false)
                        drainLegacyResolveQueue(mgr)
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo?) {
                        val host = resolved?.host?.hostAddress.orEmpty()
                        if (resolved != null && host.isNotBlank()) {
                            buildNsdCastDevice(resolved, host, protocol)?.let(onDeviceFound)
                        }
                        isResolvingLegacy.set(false)
                        drainLegacyResolveQueue(mgr)
                    }
                }
            )
            true
        }.getOrDefault(false)
        if (!started) {
            isResolvingLegacy.set(false)
            drainLegacyResolveQueue(mgr)
        }
    }

    private fun buildNsdCastDevice(
        info: NsdServiceInfo,
        host: String,
        protocol: CastProtocol
    ): CastDevice? {
        val attrs = info.attributes.orEmpty()
        val friendlyName = attrs["fn"]?.let { String(it, StandardCharsets.UTF_8) }
            ?.takeIf { it.isNotBlank() }
            ?: info.serviceName.orEmpty().ifBlank { "${protocol.displayName} ($host)" }
        val model = (attrs["md"] ?: attrs["model"])?.let { String(it, StandardCharsets.UTF_8) }.orEmpty()
        val port = info.port.takeIf { it > 0 } ?: protocol.defaultPort
        val idPrefix = protocol.name.lowercase(Locale.US)
        return CastDevice(
            id = "${idPrefix}_${host}_$port",
            name = friendlyName,
            protocol = protocol,
            host = host,
            port = port,
            modelName = model,
            controlUrl = if (protocol == CastProtocol.KODI) "http://$host:$port/jsonrpc" else null
        )
    }

    companion object {
        private val sharedNsdResolveExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "NsdCastResolve").apply { isDaemon = true }
        }
    }
}

/**
 * Official Google Cast SDK + AndroidX MediaRouter bridge.
 * Fixes active scanning, eliminates double loadMedia calls, tracks route removals,
 * extracts Cast IP addresses for clean deduplication with mDNS, and listens to
 * RemoteMediaClient callbacks for live playback state, position, and error reporting.
 */
class GoogleCastSdkBridge(private val context: Context) {

    data class RemoteStatusSnapshot(
        val isPlaying: Boolean,
        val isBuffering: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val errorDetail: String? = null
    )

    private var castContext: CastContext? = null
    private var mediaRouter: MediaRouter? = null
    private var routeCallback: MediaRouter.Callback? = null
    private var sessionListener: SessionManagerListener<CastSession>? = null
    private var activeMediaCallback: RemoteMediaClient.Callback? = null
    private var attachedMediaClient: RemoteMediaClient? = null
    private var pendingMediaToLoad: CastMediaEndpoint? = null
    private var onSessionLoadedCallback: (() -> Unit)? = null
    private var onSessionEndedCallback: (() -> Unit)? = null
    private var onRemoteStatusCallback: ((RemoteStatusSnapshot) -> Unit)? = null
    private val discoveredRoutes = linkedMapOf<String, MediaRouter.RouteInfo>()

    fun startDiscovery(
        onDeviceDiscovered: (CastDevice) -> Unit,
        onRouteRemoved: (routeId: String) -> Unit = {},
        onSessionEnded: () -> Unit,
        onRemoteStatus: (RemoteStatusSnapshot) -> Unit = {}
    ) {
        onSessionEndedCallback = onSessionEnded
        onRemoteStatusCallback = onRemoteStatus
        runCatching {
            val router = MediaRouter.getInstance(context.applicationContext)
            mediaRouter = router
            val selector = MediaRouteSelector.Builder()
                .addControlCategory(
                    CastMediaControlIntent.categoryForCast(
                        CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                    )
                )
                .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
                .build()

            routeCallback?.let { runCatching { router.removeCallback(it) } }
            val callback = object : MediaRouter.Callback() {
                override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
                    emitIfGoogleCastRoute(route, onDeviceDiscovered)
                }

                override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                    emitIfGoogleCastRoute(route, onDeviceDiscovered)
                }

                override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
                    if (discoveredRoutes.remove(route.id) != null) {
                        onRouteRemoved(route.id)
                    }
                }
            }
            routeCallback = callback
            router.addCallback(
                selector,
                callback,
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            )
            router.routes.forEach { emitIfGoogleCastRoute(it, onDeviceDiscovered) }
        }

        runCatching {
            CastContext.getSharedInstance(context.applicationContext, sharedCastInitExecutor)
                .addOnSuccessListener { ctx ->
                    castContext = ctx
                    attachSessionListener(ctx)
                }
        }
    }

    fun stopDiscovery() {
        val router = mediaRouter
        val cb = routeCallback
        if (router != null && cb != null) {
            runCatching { router.removeCallback(cb) }
        }
        routeCallback = null
    }

    fun hasMediaRoute(routeId: String?): Boolean {
        return !routeId.isNullOrBlank() && discoveredRoutes.containsKey(routeId) && castContext != null
    }

    fun selectRouteAndLoad(
        routeId: String,
        endpoint: CastMediaEndpoint,
        onLoaded: () -> Unit
    ): Boolean {
        val router = mediaRouter ?: return false
        val route = discoveredRoutes[routeId] ?: return false
        val ctx = castContext ?: return false

        val currentSession = ctx.sessionManager.currentCastSession
        if (currentSession != null && currentSession.isConnected && router.selectedRoute.id == routeId) {
            pendingMediaToLoad = null
            onSessionLoadedCallback = null
            attachMediaClientCallback(currentSession)
            loadMediaIntoSession(currentSession, endpoint)
            onLoaded()
            return true
        }

        pendingMediaToLoad = endpoint
        onSessionLoadedCallback = onLoaded
        router.selectRoute(route)
        return true
    }

    fun loadMediaOnActiveSession(endpoint: CastMediaEndpoint): Boolean {
        val session = castContext?.sessionManager?.currentCastSession ?: return false
        if (!session.isConnected) return false
        attachMediaClientCallback(session)
        loadMediaIntoSession(session, endpoint)
        return true
    }

    fun togglePlayPause(): Boolean {
        val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return false
        if (remote.isPlaying) remote.pause() else remote.play()
        return true
    }

    fun seekRelative(deltaSeconds: Int): Boolean {
        val remote = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return false
        val targetMs = (remote.approximateStreamPosition + deltaSeconds * 1000L).coerceAtLeast(0L)
        remote.seek(com.google.android.gms.cast.MediaSeekOptions.Builder().setPosition(targetMs).build())
        return true
    }

    fun setVolume(volumeFraction: Float): Boolean {
        val session = castContext?.sessionManager?.currentCastSession ?: return false
        runCatching { session.volume = volumeFraction.coerceIn(0f, 1f).toDouble() }
        return true
    }

    fun setMuted(muted: Boolean): Boolean {
        val session = castContext?.sessionManager?.currentCastSession ?: return false
        runCatching { session.isMute = muted }
        return true
    }

    fun disconnect() {
        pendingMediaToLoad = null
        onSessionLoadedCallback = null
        detachMediaClientCallback()
        runCatching {
            castContext?.sessionManager?.endCurrentSession(true)
        }
        runCatching {
            val router = mediaRouter
            if (router != null && router.selectedRoute != router.defaultRoute) {
                router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
            }
        }
    }

    private fun attachSessionListener(ctx: CastContext) {
        sessionListener?.let { runCatching { ctx.sessionManager.removeSessionManagerListener(it, CastSession::class.java) } }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(session: CastSession) = Unit
            override fun onSessionStarted(session: CastSession, sessionId: String) {
                attachMediaClientCallback(session)
                val pending = pendingMediaToLoad
                val callback = onSessionLoadedCallback
                pendingMediaToLoad = null
                onSessionLoadedCallback = null
                if (pending != null) {
                    loadMediaIntoSession(session, pending)
                }
                callback?.invoke()
            }

            override fun onSessionStartFailed(session: CastSession, error: Int) {
                pendingMediaToLoad = null
                onSessionLoadedCallback = null
                onSessionEndedCallback?.invoke()
            }

            override fun onSessionEnding(session: CastSession) = Unit
            override fun onSessionEnded(session: CastSession, error: Int) {
                detachMediaClientCallback()
                onSessionEndedCallback?.invoke()
            }

            override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
                attachMediaClientCallback(session)
                val pending = pendingMediaToLoad
                val callback = onSessionLoadedCallback
                pendingMediaToLoad = null
                onSessionLoadedCallback = null
                if (pending != null) {
                    loadMediaIntoSession(session, pending)
                }
                callback?.invoke()
            }

            override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit
            override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
        }
        sessionListener = listener
        runCatching {
            ctx.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
        }
    }

    private fun attachMediaClientCallback(session: CastSession) {
        val remote = session.remoteMediaClient ?: return
        if (attachedMediaClient === remote) return
        detachMediaClientCallback()
        val cb = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                val status = remote.mediaStatus ?: return
                val playerState = status.playerState
                val idleReason = status.idleReason
                val errorDetail = if (playerState == MediaStatus.PLAYER_STATE_IDLE &&
                    idleReason == MediaStatus.IDLE_REASON_ERROR
                ) {
                    "Chromecast konnte diesen Stream nicht dekodieren (Format/CORS)."
                } else {
                    null
                }
                onRemoteStatusCallback?.invoke(
                    RemoteStatusSnapshot(
                        isPlaying = playerState == MediaStatus.PLAYER_STATE_PLAYING,
                        isBuffering = playerState == MediaStatus.PLAYER_STATE_BUFFERING ||
                            playerState == MediaStatus.PLAYER_STATE_LOADING,
                        positionMs = remote.approximateStreamPosition.coerceAtLeast(0L),
                        durationMs = remote.streamDuration.coerceAtLeast(0L),
                        errorDetail = errorDetail
                    )
                )
            }
        }
        activeMediaCallback = cb
        attachedMediaClient = remote
        runCatching { remote.registerCallback(cb) }
    }

    private fun detachMediaClientCallback() {
        val client = attachedMediaClient
        val cb = activeMediaCallback
        if (client != null && cb != null) {
            runCatching { client.unregisterCallback(cb) }
        }
        attachedMediaClient = null
        activeMediaCallback = null
    }

    private fun loadMediaIntoSession(session: CastSession, endpoint: CastMediaEndpoint) {
        val remoteClient = session.remoteMediaClient ?: return
        val metadataType = if (endpoint.isAudioOnly) {
            MediaMetadata.MEDIA_TYPE_MUSIC_TRACK
        } else {
            MediaMetadata.MEDIA_TYPE_MOVIE
        }
        val metadata = MediaMetadata(metadataType).apply {
            putString(MediaMetadata.KEY_TITLE, endpoint.title)
            if (endpoint.subtitle.isNotBlank()) {
                putString(MediaMetadata.KEY_SUBTITLE, endpoint.subtitle)
            }
            val castArtUrl = endpoint.localArtUrl?.takeIf { it.isNotBlank() } ?: endpoint.posterUrl
            if (castArtUrl.startsWith("http", ignoreCase = true)) {
                addImage(WebImage(Uri.parse(castArtUrl)))
            }
        }
        val streamType = if (endpoint.isLive) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED
        val isHls = endpoint.mimeType.contains("mpegurl", ignoreCase = true) ||
            endpoint.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        val mediaInfoBuilder = MediaInfo.Builder(endpoint.streamUrl)
            .setStreamType(streamType)
            .setContentType(endpoint.mimeType)
            .setMetadata(metadata)
        if (isHls) {
            mediaInfoBuilder.setHlsSegmentFormat(HlsSegmentFormat.TS)
            mediaInfoBuilder.setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
        }
        val requestBuilder = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfoBuilder.build())
            .setAutoplay(true)
        if (!endpoint.isLive && endpoint.startPositionMs > 0L) {
            requestBuilder.setCurrentTime(endpoint.startPositionMs)
        }
        remoteClient.load(requestBuilder.build())
    }

    private fun emitIfGoogleCastRoute(
        route: MediaRouter.RouteInfo,
        onDeviceDiscovered: (CastDevice) -> Unit
    ) {
        if (route.isDefault || !route.isEnabled) return
        val supportsCast = route.supportsControlCategory(
            CastMediaControlIntent.categoryForCast(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            )
        ) || route.supportsControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
        if (!supportsCast) return

        discoveredRoutes[route.id] = route
        val gmsDevice = runCatching {
            route.extras?.let { com.google.android.gms.cast.CastDevice.getFromBundle(it) }
        }.getOrNull()
        val extractedHost = runCatching {
            gmsDevice?.inetAddress?.hostAddress.orEmpty()
        }.getOrDefault("")
        val extractedPort = gmsDevice?.servicePort?.takeIf { it > 0 } ?: 8009
        val extractedModel = gmsDevice?.modelName?.takeIf { it.isNotBlank() } ?: route.description.orEmpty()

        onDeviceDiscovered(
            CastDevice(
                id = "gcast_${route.id}",
                name = route.name.ifBlank { gmsDevice?.friendlyName ?: "Google Cast" },
                protocol = CastProtocol.GOOGLE_CAST,
                host = extractedHost,
                port = extractedPort,
                modelName = extractedModel,
                routeId = route.id
            )
        )
    }

    companion object {
        private val sharedCastInitExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "GoogleCastInit").apply { isDaemon = true }
        }
    }
}

/**
 * Miracast / Wireless Display (Android Smart View / System Cast Settings) helper.
 */
object MiracastSystemBridge {

    fun detectConnectedWirelessDisplay(context: Context): String? {
        return runCatching {
            val dm = context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                ?: return null
            val displays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            displays.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                ?: if (displays.isNotEmpty()) "Miracast Display" else null
        }.getOrNull()
    }

    fun buildCastSettingsIntents(): List<Intent> {
        return listOf(
            Intent(Settings.ACTION_CAST_SETTINGS),
            Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
            Intent("com.samsung.wfd.LAUNCH_WFD_PICKER_DLG"),
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        ).onEach { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun openWirelessDisplaySettings(context: Context): Boolean {
        val pm = context.packageManager
        for (intent in buildCastSettingsIntents()) {
            if (intent.resolveActivity(pm) != null) {
                val launched = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (launched) return true
            }
        }
        return false
    }
}
