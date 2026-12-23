package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import com.example.data.remote.NetworkStreamLogger
import com.example.domain.network.NetworkReachabilityMonitor
import com.example.domain.network.NetworkReachabilityState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidNetworkReachabilityMonitor(
    context: Context,
    private val requireValidatedCapability: Boolean = !isRobolectricEnvironment()
) : NetworkReachabilityMonitor {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val started = AtomicBoolean(false)

    private val _reachability = MutableStateFlow(evaluateCurrentNetwork())
    override val reachability: StateFlow<NetworkReachabilityState> = _reachability.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager?.getNetworkCapabilities(network)
            val next = if (caps != null) evaluateCapabilities(caps) else evaluateCurrentNetwork()
            publishState(next)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            publishState(evaluateCapabilities(networkCapabilities))
        }

        override fun onLost(network: Network) {
            publishState(evaluateCurrentNetwork())
        }

        override fun onUnavailable() {
            publishState(NetworkReachabilityState.Disconnected("Keine Internetverbindung verfügbar"))
        }
    }

    override fun start() {
        if (!started.compareAndSet(false, true)) return
        publishState(evaluateCurrentNetwork())
        val cm = connectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
        }.onFailure { err ->
            started.set(false)
            NetworkStreamLogger.logEndpointFailure(
                stage = "ReachabilityMonitor.Register",
                endpointUrl = "connectivity://default",
                reason = err.localizedMessage ?: err.javaClass.simpleName
            )
        }
    }

    override fun stop() {
        if (!started.compareAndSet(true, false)) return
        val cm = connectivityManager ?: return
        runCatching {
            cm.unregisterNetworkCallback(networkCallback)
        }
    }

    override fun checkReachabilityNow(): NetworkReachabilityState {
        val next = evaluateCurrentNetwork()
        publishState(next)
        return next
    }

    internal fun evaluateCapabilities(capabilities: NetworkCapabilities?): NetworkReachabilityState {
        if (capabilities == null) {
            return NetworkReachabilityState.Disconnected("Netzwerkstatus nicht verfügbar")
        }
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) {
            return NetworkReachabilityState.Disconnected("Netzwerk bietet keinen Internetzugriff")
        }
        val isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (requireValidatedCapability && !isValidated) {
            return NetworkReachabilityState.Disconnected("Internetverbindung nicht bestätigt")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            !isRobolectricEnvironment() &&
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        ) {
            return NetworkReachabilityState.Disconnected("Netzwerkverbindung vorübergehend pausiert")
        }

        val transportLabel = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WLAN"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobilfunk"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Online"
        }
        return NetworkReachabilityState.Connected(
            transportLabel = transportLabel,
            isValidated = isValidated || !requireValidatedCapability
        )
    }

    private fun evaluateCurrentNetwork(): NetworkReachabilityState {
        val cm = connectivityManager
            ?: return NetworkReachabilityState.Disconnected("Netzwerkdienst nicht verfügbar")
        val activeNetwork = cm.activeNetwork
            ?: return NetworkReachabilityState.Disconnected("Keine aktive Netzwerkverbindung")
        val capabilities = cm.getNetworkCapabilities(activeNetwork)
        return evaluateCapabilities(capabilities)
    }

    private fun publishState(next: NetworkReachabilityState) {
        val previous = _reachability.value
        if (previous != next) {
            _reachability.value = next
            val detail = when (next) {
                is NetworkReachabilityState.Connected ->
                    "transport=${next.transportLabel}, validated=${next.isValidated}"
                is NetworkReachabilityState.Disconnected ->
                    next.reason
            }
            NetworkStreamLogger.logReachabilityChange(
                isOnline = next.isOnline,
                detail = detail
            )
        }
    }

    companion object {
        fun isRobolectricEnvironment(): Boolean {
            return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        }

        fun checkConnectivitySnapshot(context: Context): NetworkReachabilityState {
            return AndroidNetworkReachabilityMonitor(context).evaluateCurrentNetwork()
        }
    }
}
