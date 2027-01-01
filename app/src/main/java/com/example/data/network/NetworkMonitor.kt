package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.NetworkPerformanceMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Immutable snapshot of the active Android default network.
 *
 * Critically, VPN transports (`TRANSPORT_VPN`) are always treated as first-class valid
 * networks and NEVER blocked or flagged as errors.
 */
data class NetworkStatus(
    val isOnline: Boolean = true,
    val isVpnActive: Boolean = false,
    val isMetered: Boolean = false,
    val isWifi: Boolean = false,
    val isCellular: Boolean = false,
    val downstreamKbps: Int = 0,
    val isValidated: Boolean = true,
) {
    /**
     * Heuristic for weak 2G/3G or congested links (under ~1.6 Mbps reported downstream).
     * When bandwidth is unknown (0, common on some free VPN interfaces), does not falsely flag slow.
     */
    val isSlowConnection: Boolean
        get() = isOnline && downstreamKbps in 1..1_600

    val transportLabel: String
        get() = when {
            !isOnline -> "Offline"
            isVpnActive && isWifi -> "Wi-Fi · VPN"
            isVpnActive && isCellular -> "Mobile · VPN"
            isVpnActive -> "VPN"
            isWifi -> "Wi-Fi"
            isCellular -> if (isSlowConnection) "Mobile (Slow)" else "Mobile"
            else -> "Connected"
        }

    fun shouldLoadImages(mode: NetworkPerformanceMode, userAutoLoadImages: Boolean): Boolean {
        if (!userAutoLoadImages) return false
        return when (mode) {
            NetworkPerformanceMode.DATA_SAVER -> false
            NetworkPerformanceMode.AUTOMATIC -> !isSlowConnection
            NetworkPerformanceMode.BALANCED, NetworkPerformanceMode.FAST_BROWSING -> true
        }
    }

    fun shouldFetchOnlineSuggestions(mode: NetworkPerformanceMode): Boolean {
        if (!isOnline) return false
        return when (mode) {
            NetworkPerformanceMode.DATA_SAVER -> false
            NetworkPerformanceMode.AUTOMATIC -> !isSlowConnection
            NetworkPerformanceMode.BALANCED, NetworkPerformanceMode.FAST_BROWSING -> true
        }
    }

    fun preferredWebViewCachePolicy(mode: NetworkPerformanceMode): WebViewCachePolicy {
        if (!isOnline) return WebViewCachePolicy.CACHE_ELSE_NETWORK
        return when (mode) {
            NetworkPerformanceMode.DATA_SAVER -> WebViewCachePolicy.CACHE_ELSE_NETWORK
            NetworkPerformanceMode.AUTOMATIC -> {
                if (isSlowConnection || isMetered) WebViewCachePolicy.CACHE_ELSE_NETWORK
                else WebViewCachePolicy.DEFAULT
            }
            NetworkPerformanceMode.BALANCED -> WebViewCachePolicy.DEFAULT
            NetworkPerformanceMode.FAST_BROWSING -> WebViewCachePolicy.DEFAULT
        }
    }
}

enum class WebViewCachePolicy {
    DEFAULT,
    CACHE_ELSE_NETWORK,
}

/**
 * VPN-compatible connectivity evaluator pure function so it is directly testable on JVM.
 *
 * Free Android VPN apps often advertise `TRANSPORT_VPN` and `NET_CAPABILITY_INTERNET` while
 * `NET_CAPABILITY_VALIDATED` lags or flaps during tunnel negotiation. We intentionally do NOT
 * require `NET_CAPABILITY_NOT_VPN`, and we accept `TRANSPORT_VPN` with `INTERNET` even when
 * `VALIDATED` is temporarily false.
 */
object NetworkStatusEvaluator {
    fun evaluate(
        hasInternet: Boolean,
        isValidated: Boolean,
        isVpn: Boolean,
        isWifi: Boolean,
        isCellular: Boolean,
        isMetered: Boolean,
        downstreamKbps: Int,
    ): NetworkStatus {
        val online = hasInternet && (isValidated || isVpn)
        return NetworkStatus(
            isOnline = online,
            isVpnActive = isVpn,
            isMetered = isMetered,
            isWifi = isWifi,
            isCellular = isCellular,
            downstreamKbps = downstreamKbps.coerceAtLeast(0),
            isValidated = isValidated,
        )
    }

    fun fromCapabilities(caps: NetworkCapabilities?): NetworkStatus {
        if (caps == null) {
            return NetworkStatus(isOnline = false, isValidated = false)
        }
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isNotMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val downstream = runCatching { caps.linkDownstreamBandwidthKbps }.getOrDefault(0)
        return evaluate(
            hasInternet = hasInternet,
            isValidated = isValidated,
            isVpn = isVpn,
            isWifi = isWifi,
            isCellular = isCellular,
            isMetered = !isNotMetered,
            downstreamKbps = downstream,
        )
    }
}

/**
 * Monitors Android's default active network without rejecting VPNs.
 * Fires [onReconnected] only on an actual offline -> online transition so callers can
 * auto-resume interrupted operations while keeping manual pauses untouched.
 */
class NetworkMonitor(
    context: Context,
    private val onReconnected: () -> Unit = {},
    private val onConnectionLost: () -> Unit = {},
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private val _status = MutableStateFlow(queryCurrentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private var isRegistered = false
    private var lastWasOnline = _status.value.isOnline

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshAndDispatch()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            applyStatus(NetworkStatusEvaluator.fromCapabilities(networkCapabilities))
        }

        override fun onLost(network: Network) {
            refreshAndDispatch()
        }
    }

    fun start() {
        if (isRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                // Explicitly remove NET_CAPABILITY_NOT_VPN so VPN tunnels match!
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, callback)
            isRegistered = true
        }.onFailure {
            runCatching {
                cm.registerDefaultNetworkCallback(callback)
                isRegistered = true
            }
        }
        refreshAndDispatch()
    }

    fun stop() {
        if (!isRegistered) return
        runCatching {
            connectivityManager?.unregisterNetworkCallback(callback)
        }
        isRegistered = false
    }

    fun queryCurrentStatus(): NetworkStatus {
        val cm = connectivityManager ?: return NetworkStatus(isOnline = false, isValidated = false)
        val active = cm.activeNetwork
        if (active != null) {
            val status = NetworkStatusEvaluator.fromCapabilities(cm.getNetworkCapabilities(active))
            if (status.isOnline) return status
        }
        // Fallback: check if any VPN/underlying network is available with internet capability.
        val allNetworks = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
        var best = NetworkStatus(isOnline = false, isValidated = false)
        for (net in allNetworks) {
            val candidate = NetworkStatusEvaluator.fromCapabilities(cm.getNetworkCapabilities(net))
            if (candidate.isOnline) {
                best = candidate
                if (candidate.isVpnActive) return candidate
            }
        }
        return best
    }

    private fun refreshAndDispatch() {
        applyStatus(queryCurrentStatus())
    }

    private fun applyStatus(next: NetworkStatus) {
        val previousOnline = lastWasOnline
        lastWasOnline = next.isOnline
        _status.value = next
        if (!previousOnline && next.isOnline) {
            onReconnected()
        } else if (previousOnline && !next.isOnline) {
            onConnectionLost()
        }
    }

    companion object {
        fun isOnline(context: Context): Boolean = NetworkMonitor(context).queryCurrentStatus().isOnline
    }
}
