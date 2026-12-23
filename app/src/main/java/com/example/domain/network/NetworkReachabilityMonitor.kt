package com.example.domain.network

import androidx.compose.runtime.Immutable
import com.example.domain.model.PlayableStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
sealed interface NetworkReachabilityState {
    val isOnline: Boolean

    @Immutable
    data class Connected(
        val transportLabel: String = "Online",
        val isValidated: Boolean = true
    ) : NetworkReachabilityState {
        override val isOnline: Boolean = true
    }

    @Immutable
    data class Disconnected(
        val reason: String = "Keine Internetverbindung"
    ) : NetworkReachabilityState {
        override val isOnline: Boolean = false
    }
}

@Immutable
sealed interface NetworkUiState {
    @Immutable
    data object Available : NetworkUiState

    @Immutable
    data class NetworkError(
        val title: String = "Netzwerkfehler",
        val message: String = "Keine Internetverbindung verfügbar",
        val blockedAttemptLabel: String? = null
    ) : NetworkUiState
}

class NetworkUnavailableException(message: String) : IOException(message)

interface NetworkReachabilityMonitor {
    val reachability: StateFlow<NetworkReachabilityState>
    fun checkReachabilityNow(): NetworkReachabilityState
    fun start()
    fun stop()
}

object AlwaysOnlineNetworkReachabilityMonitor : NetworkReachabilityMonitor {
    private val _reachability = MutableStateFlow<NetworkReachabilityState>(
        NetworkReachabilityState.Connected(transportLabel = "Online", isValidated = true)
    )
    override val reachability: StateFlow<NetworkReachabilityState> = _reachability.asStateFlow()

    override fun checkReachabilityNow(): NetworkReachabilityState = _reachability.value
    override fun start() = Unit
    override fun stop() = Unit
}

fun PlayableStream.isLocalOfflineMedia(): Boolean {
    val uri = streamUrl.trim()
    return uri.startsWith("file://", ignoreCase = true) ||
        uri.startsWith("content://", ignoreCase = true) ||
        uri.startsWith("android.resource://", ignoreCase = true)
}
