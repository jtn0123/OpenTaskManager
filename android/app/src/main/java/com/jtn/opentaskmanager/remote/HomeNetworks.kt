package com.jtn.opentaskmanager.remote

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * What the app can see of the phone's network without location permission and without the
 * Wi-Fi name: addresses and servers only, never where the phone is.
 */
data class NetworkTraits(
    val transport: Transport,
    /** IPv4 prefixes the phone has an address in, e.g. `192.168.1.0/24`. */
    val ipv4Prefixes: List<String> = emptyList(),
    val ipv6Prefixes: List<String> = emptyList(),
    val gateways: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val searchDomains: List<String> = emptyList(),
) {
    enum class Transport { WIFI, ETHERNET, CELLULAR, OTHER }
}

/**
 * The text a network is recognised by, or null when it must never count as home.
 *
 * Mobile networks look the same everywhere, so only Wi-Fi and Ethernet qualify. Providers
 * change global IPv6 prefixes and DNS servers every few days, so those are left out. Two
 * networks whose routers share the same factory settings give the same text, which is why a
 * match alone never stops the app from trying the VPN.
 */
fun networkSignature(traits: NetworkTraits): String? {
    if (traits.transport != NetworkTraits.Transport.WIFI && traits.transport != NetworkTraits.Transport.ETHERNET) return null
    val localIpv6 = traits.ipv6Prefixes.filter(::isUniqueLocal)
    if (traits.ipv4Prefixes.isEmpty() && localIpv6.isEmpty() && traits.gateways.isEmpty()) return null
    fun part(name: String, values: List<String>) =
        "$name=" + values.map { it.lowercase() }.distinct().sorted().joinToString(",")
    return listOf(
        "transport=${traits.transport.name}",
        part("v4", traits.ipv4Prefixes),
        part("v6", localIpv6),
        part("gateway", traits.gateways),
        part("dns", traits.dnsServers.filterNot(::isGlobalIpv6)),
        part("domain", traits.searchDomains),
    ).joinToString(";")
}

private fun firstGroup(address: String) = address.substringBefore('/').substringBefore(':').lowercase()

/** fc00::/7. All four digits are written for these, so "fd" alone is some other address. */
private fun isUniqueLocal(prefix: String): Boolean =
    firstGroup(prefix).let { it.length == 4 && (it.startsWith("fc") || it.startsWith("fd")) }

/** 2000::/3. */
private fun isGlobalIpv6(address: String): Boolean =
    ':' in address && firstGroup(address).padStart(4, '0').first().let { it == '2' || it == '3' }

/**
 * The networks on which the Mac answered directly, most recent first. Only salted hashes are
 * kept, so what is stored says nothing about the networks themselves.
 */
data class HomeNetworkMemory(val saltHex: String = "", val hashes: List<String> = emptyList()) {
    operator fun contains(signature: String): Boolean = saltHex.isNotEmpty() && hash(saltHex, signature) in hashes

    fun isLatest(signature: String): Boolean = saltHex.isNotEmpty() && hashes.firstOrNull() == hash(saltHex, signature)

    fun remembering(signature: String, newSalt: () -> String = ::randomSalt): HomeNetworkMemory {
        val salt = saltHex.ifEmpty(newSalt)
        val value = hash(salt, signature)
        return HomeNetworkMemory(salt, (listOf(value) + hashes.filter { it != value }).take(MAX_NETWORKS))
    }

    companion object {
        const val MAX_NETWORKS = 4

        private fun randomSalt(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()

        private fun hash(saltHex: String, signature: String): String =
            MessageDigest.getInstance("SHA-256").digest("$saltHex;$signature".toByteArray()).toHex()

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}
