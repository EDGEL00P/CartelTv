package com.carteltv.tv.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.net.Inet4Address

/**
 * The default network as the app sees it: whether it reaches the internet, and this device's IPv4 address on it.
 * Starts as online so code that runs before [start] behaves as it did without a monitor. A LAN-only network
 * reports offline, so only gate work that needs the wider internet on it.
 */
object Connectivity {
    private val state = MutableStateFlow(true)
    val online: StateFlow<Boolean> = state

    val isOnline: Boolean get() = state.value

    private val address = MutableStateFlow("")

    /** This device's IPv4 address on the default network; empty while there is none. Follows Wi-Fi joining and new leases. */
    val lanAddress: StateFlow<String> = address

    fun start(ctx: Context) {
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        state.value = cm.getNetworkCapabilities(cm.activeNetwork)?.reachesInternet() ?: false
        address.value = cm.getLinkProperties(cm.activeNetwork)?.ipv4().orEmpty()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                state.value = caps.reachesInternet()
            }

            override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
                address.value = props.ipv4().orEmpty()
            }

            override fun onLost(network: Network) {
                state.value = false
                address.value = ""
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    /** Returns at once when online, otherwise when the network next validates. Cancels with the caller. */
    suspend fun awaitOnline() {
        state.first { it }
    }

    private fun NetworkCapabilities.reachesInternet() =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun LinkProperties.ipv4(): String? = linkAddresses.map { it.address }.firstOrNull { it is Inet4Address }?.hostAddress
}
