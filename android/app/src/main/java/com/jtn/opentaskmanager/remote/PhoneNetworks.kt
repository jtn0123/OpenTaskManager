package com.jtn.opentaskmanager.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.os.UserManager
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient

/** The phone's networks as far as reaching the Mac goes, leaving out this app's own tunnel. */
data class NetworkLook(
    /** Identifies the Wi-Fi, Ethernet or mobile network in use; null when there is none. */
    val physical: Any? = null,
    /** [networkSignature] of that network. */
    val signature: String? = null,
    val isMobile: Boolean = false,
    /** Another app's VPN is on. Android runs one at a time, so starting this app's would end it. */
    val otherVpn: Boolean = false,
) {
    /** What direct answers are remembered by. Another VPN may be what carried them. */
    val homeSignature: String? get() = signature.takeUnless { otherVpn }
}

interface RouteNetworks {
    fun look(ownTunnelUp: Boolean): NetworkLook
}

enum class VpnOwner { THIS_APP, NOT_GIVEN }

data class NetworkView(
    val isVpn: Boolean,
    val owner: VpnOwner = VpnOwner.NOT_GIVEN,
    val isValidated: Boolean = true,
    /** Wi-Fi or Ethernet. A VPN is also of the kind it runs over, when Android knows it. */
    val isLocal: Boolean = false,
    val isMobile: Boolean = false,
) {
    fun sharesKindWith(other: NetworkView) = (isLocal && other.isLocal) || (isMobile && other.isMobile)
}

/**
 * Android's choice for this app. Under a VPN that is the kind of network the VPN runs over, so
 * that starting or stopping a tunnel doesn't look like a change of network. A VPN that doesn't
 * tell leaves a network with working internet, and then Wi-Fi or Ethernet before mobile data.
 */
fun <N> physicalNetwork(default: N?, networks: Map<N, NetworkView>): N? {
    val chosen = default?.let(networks::get)
    if (chosen?.isVpn == false) return default
    return networks.entries.filterNot { it.value.isVpn }
        .maxWithOrNull(
            compareBy({ chosen?.sharesKindWith(it.value) == true }, { it.value.isValidated }, { it.value.isLocal }),
        )
        ?.key
}

/**
 * Whether a VPN that is not this app's is on. Android names the owner only to the owner, and not
 * at all before Android 11, so an unnamed VPN is taken to be this app's while its tunnel is up.
 *
 * A VPN that does not carry this app's traffic (one limited to other apps) also counts, since
 * starting this app's tunnel would end it. With a second profile on the phone, that VPN may be
 * the profile's own, which runs beside this one, so there only the [default] network counts.
 */
fun <N> isOtherVpnOn(
    default: N?,
    networks: Map<N, NetworkView>,
    ownTunnelUp: Boolean,
    hasOtherProfiles: Boolean,
): Boolean = networks.any { (network, view) ->
    view.isVpn && view.owner != VpnOwner.THIS_APP && !ownTunnelUp && (network == default || !hasOtherProfiles)
}

/** Reads ConnectivityManager when asked; nothing is watched or held between reads. */
class PhoneNetworks(context: Context) : RouteNetworks {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val users = context.applicationContext.getSystemService(UserManager::class.java)
    private val ownUid = Process.myUid()

    override fun look(ownTunnelUp: Boolean): NetworkLook {
        val networks = networks()
        val default = connectivity.activeNetwork
        val physical = physicalNetwork(default, networks)
        return NetworkLook(
            physical = physical,
            signature = physical?.let(::signature),
            isMobile = physical?.let(::capabilities)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
            otherVpn = isOtherVpnOn(default, networks, ownTunnelUp, hasOtherProfiles = users.userProfiles.size > 1),
        )
    }

    /**
     * Sends a client's requests over the network under this app's tunnel, which Android allows
     * the app that owns the VPN. Null when there is no such network.
     */
    fun aroundTunnel(): ((OkHttpClient.Builder) -> OkHttpClient.Builder)? {
        val network = physicalNetwork(connectivity.activeNetwork, networks()) ?: return null
        return { it.sendThrough(network.socketFactory) { host -> network.getAllByName(host).toList() } }
    }

    /** Also counts a VPN that [look] leaves out, such as one of the phone's other profiles. */
    fun isAnyVpnOn(): Boolean = networks().values.any { it.isVpn }

    fun isDefaultVpn(): Boolean =
        connectivity.activeNetwork?.let(::capabilities)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    private fun networks(): Map<Network, NetworkView> = allNetworks().mapNotNull { network ->
        val caps = capabilities(network) ?: return@mapNotNull null
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        // The phone also keeps networks apps can't use, such as the carrier's own for calls.
        val isUsable = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
        if (!isVpn && !isUsable) return@mapNotNull null
        network to NetworkView(
            isVpn = isVpn,
            owner = if (isVpn && isOwn(caps)) VpnOwner.THIS_APP else VpnOwner.NOT_GIVEN,
            isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            isLocal = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            isMobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
        )
    }.toMap()

    /** Callbacks, its replacement, leave out the VPNs that don't carry this app's traffic. */
    @Suppress("DEPRECATION")
    private fun allNetworks(): Array<Network> = connectivity.allNetworks

    /** Some Android 11 builds throw here for a network that is going away. */
    private fun capabilities(network: Network): NetworkCapabilities? = try {
        connectivity.getNetworkCapabilities(network)
    } catch (_: SecurityException) {
        null
    }

    private fun isOwn(caps: NetworkCapabilities) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && caps.ownerUid == ownUid

    private fun signature(network: Network): String? {
        val caps = capabilities(network) ?: return null
        val links = connectivity.getLinkProperties(network) ?: return null
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTraits.Transport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTraits.Transport.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTraits.Transport.CELLULAR
            else -> NetworkTraits.Transport.OTHER
        }
        return networkSignature(links.traits(transport))
    }
}

private fun LinkProperties.traits(transport: NetworkTraits.Transport) = NetworkTraits(
    transport = transport,
    ipv4Prefixes = linkAddresses.filter { it.address is Inet4Address }
        .map { networkPrefix(it.address, it.prefixLength) },
    ipv6Prefixes = linkAddresses.filter { it.address is Inet6Address && !it.address.isLinkLocalAddress }
        .map { networkPrefix(it.address, it.prefixLength) },
    gateways = routes.filter { it.isDefaultRoute && it.hasGateway() }
        .mapNotNull { it.gateway?.hostAddress?.substringBefore('%') },
    dnsServers = dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') },
    searchDomains = domains?.split(' ', ',')?.filter { it.isNotBlank() }.orEmpty(),
)

/**
 * Makes every connection with [sockets] and looks names up with [lookup]. The client gets its own
 * connection pool and keeps nothing in it, as OkHttp would otherwise reuse a connection made the
 * usual way.
 */
fun OkHttpClient.Builder.sendThrough(
    sockets: SocketFactory,
    lookup: (String) -> List<InetAddress>,
): OkHttpClient.Builder = socketFactory(sockets)
    .dns(lookup)
    .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))

/** [address] with its host bits cleared, as `192.168.1.0/24`. */
fun networkPrefix(address: InetAddress, prefixLength: Int): String {
    val bytes = address.address.copyOf()
    for (bit in prefixLength until bytes.size * 8) {
        bytes[bit / 8] = (bytes[bit / 8].toInt() and (1 shl (7 - bit % 8)).inv()).toByte()
    }
    return "${InetAddress.getByAddress(bytes).hostAddress}/$prefixLength"
}
