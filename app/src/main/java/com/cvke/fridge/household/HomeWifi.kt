// Check local network access and stop sharing when the approved Wi-Fi route changes.
package com.cvke.fridge.household

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.Closeable
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun Context.hasLocalAccess() = Build.VERSION.SDK_INT < 37 ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

internal class NoWifi : IOException()
internal class InvalidAddress : IOException()

internal data class WifiApproval(
    val boot: Int,
    val handle: Long,
    val local: String,
    val prefix: Int,
    val gateway: String?,
)

internal interface PhoneLink {
    val approval: WifiApproval
    fun active(): Boolean
    fun observe(lost: () -> Unit): Closeable
    fun peer(text: String): Inet4Address
    suspend fun connect(peer: Inet4Address, session: ShareSession, action: suspend (Socket) -> Unit)
    suspend fun listen(peer: Inet4Address?, session: ShareSession, ready: () -> Unit, action: suspend (Socket) -> Unit)
}

internal class HomeWifi(private val context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)!!

    fun current(): Link {
        if (!context.hasLocalAccess()) throw SecurityException()
        val network = manager.activeNetwork ?: throw NoWifi()
        if (!wifiOnly(manager.getNetworkCapabilities(network))) throw NoWifi()
        val properties = manager.getLinkProperties(network) ?: throw NoWifi()
        val address = properties.linkAddresses.firstOrNull {
            it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 8..30
        } ?: throw NoWifi()
        val local = WifiAddress(address.address as Inet4Address, address.prefixLength)
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        val gateway = properties.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress.orEmpty()
        val approval = WifiApproval(boot, network.networkHandle, local.address.hostAddress!!, local.prefix, gateway)
        return Link(network, properties, local, approval)
    }

    suspend fun awaitReady() {
        callbackFlow {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (wifiOnly(capabilities)) trySend(network)
                }

                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                    trySend(network)
                }

                override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                    if (!blocked) trySend(network)
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.first { network ->
            try {
                manager.activeNetwork == network && current().active()
            } catch (_: NoWifi) {
                false
            }
        }
    }

    private fun wifiOnly(info: NetworkCapabilities?) = info != null &&
        info.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        info.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        !info.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        !info.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
        !info.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

    inner class Link(
        private val network: Network,
        private val properties: LinkProperties,
        private val local: WifiAddress,
        override val approval: WifiApproval,
    ) : PhoneLink {
        override fun active(): Boolean {
            if (!context.hasLocalAccess() || manager.activeNetwork != network || !wifiOnly(manager.getNetworkCapabilities(network))) {
                return false
            }
            return sameRoutes(manager.getLinkProperties(network))
        }

        private fun sameRoutes(now: LinkProperties?) = now != null && properties.interfaceName == now.interfaceName &&
            properties.ipv4Addresses() == now.ipv4Addresses() && properties.ipv4Routes() == now.ipv4Routes()

        private fun LinkProperties.ipv4Addresses() = linkAddresses.filter { it.address is Inet4Address }
        private fun LinkProperties.ipv4Routes() = routes.filter { it.destination.address is Inet4Address }

        override fun observe(lost: () -> Unit): Closeable {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(old: Network) {
                    if (old == network) lost()
                }

                override fun onAvailable(next: Network) {
                    if (next != network) lost()
                }

                override fun onCapabilitiesChanged(changed: Network, capabilities: NetworkCapabilities) {
                    if (changed == network && !wifiOnly(capabilities)) lost()
                }

                override fun onLinkPropertiesChanged(changed: Network, links: LinkProperties) {
                    if (changed == network && !sameRoutes(links)) lost()
                }

                override fun onBlockedStatusChanged(changed: Network, blocked: Boolean) {
                    if (changed == network && blocked) lost()
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            return Closeable { manager.unregisterNetworkCallback(callback) }
        }

        override fun peer(text: String): Inet4Address = WifiAddress.parse(text)?.takeIf(::direct) ?: throw InvalidAddress()

        private fun direct(peer: InetAddress): Boolean {
            val device = properties.interfaceName ?: return false
            if (!local.accepts(peer) || properties.routes.any { it.gateway == peer }) return false
            val matches = properties.routes.filter { it.matches(peer) }
            val prefix = matches.maxOfOrNull { it.destination.prefixLength } ?: return false
            return prefix >= local.prefix && matches.filter { it.destination.prefixLength == prefix }.all {
                it.getInterface() == device && !it.hasGateway() &&
                    (Build.VERSION.SDK_INT < 33 || it.type == RouteInfo.RTN_UNICAST)
            }
        }

        override suspend fun connect(peer: Inet4Address, session: ShareSession, action: suspend (Socket) -> Unit) {
            if (!direct(peer)) throw InvalidAddress()
            Socket(Proxy.NO_PROXY).use { socket ->
                session.check()
                network.bindSocket(socket)
                socket.bind(InetSocketAddress(local.address, 0))
                session.check()
                socket.closeOnCancel {
                    socket.connect(InetSocketAddress(peer, PORT), CONNECT_TIMEOUT)
                    if (socket.localAddress != local.address || socket.inetAddress != peer) throw InvalidAddress()
                    session.check()
                    action(socket)
                }
            }
        }

        override suspend fun listen(
            peer: Inet4Address?,
            session: ShareSession,
            ready: () -> Unit,
            action: suspend (Socket) -> Unit,
        ) {
            ServerSocket().use { server ->
                session.check()
                server.reuseAddress = true
                server.bind(InetSocketAddress(local.address, PORT), 2)
                server.closeOnCancel {
                    ready()
                    do {
                        server.accept().use connection@{ socket ->
                            if (socket.localAddress != local.address || !direct(socket.inetAddress) ||
                                peer != null && socket.inetAddress != peer
                            ) return@connection
                            session.check()
                            action(socket)
                            if (peer == null) return@closeOnCancel
                        }
                    } while (true)
                }
            }
        }
    }

    private suspend fun Closeable.closeOnCancel(action: suspend () -> Unit) = coroutineScope {
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                runCatching { close() }
            }
        }
        try {
            action()
        } finally {
            closer.cancel()
        }
    }

    companion object {
        private const val PORT = 47627
        private const val CONNECT_TIMEOUT = 4000
    }
}
