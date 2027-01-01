package com.jtn.opentaskmanager.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Parsed pairing link from the Mac's QR code or shared URL: `https://host:port/?t=token&ca=sha256`. */
data class PairingLink(
    val baseUrl: String,
    val token: String,
    val expectedCertSha256: String? = null,
) {
    companion object {
        fun parse(raw: String): PairingLink {
            val trimmed = raw.trim()
            require(trimmed.isNotEmpty()) { "Paste or scan a pairing link from OpenTaskManager on your Mac." }
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            val url = withScheme.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("That does not look like a valid OpenTaskManager link.")
            require(url.scheme == "https" || url.scheme == "http") {
                "Only https:// or local http:// pairing links are supported."
            }
            if (!url.isHttps && !isPrivateHost(url.host)) {
                throw InsecureLinkException(url.host)
            }
            val token = url.queryParameter("t")?.trim().orEmpty()
            require(token.isNotEmpty()) { "The link is missing the companion token (?t=...)." }

            val ca = url.queryParameter("ca")
                ?.replace(":", "")
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }
            if (ca != null) {
                require(ca.matches(Regex("[0-9a-f]{64}"))) {
                    "The certificate fingerprint in the link is invalid."
                }
            }

            val base = HttpUrl.Builder()
                .scheme(url.scheme)
                .host(url.host)
                .port(url.port)
                .build()
                .toString()
                .trimEnd('/')

            return PairingLink(baseUrl = base, token = token, expectedCertSha256 = ca)
        }

        fun manual(hostInput: String, port: Int, token: String, useHttps: Boolean = true): PairingLink {
            val stripped = hostInput.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
            val cleanHost = when {
                stripped.startsWith("[") && "]" in stripped -> stripped.substringAfter("[").substringBefore("]")
                stripped.count { it == ':' } == 1 -> stripped.substringBefore(':')
                else -> stripped
            }.trim()
            require(cleanHost.isNotEmpty()) { "Enter your Mac's IP address or .local name." }
            require('@' !in cleanHost && ' ' !in cleanHost) { "Host address contains invalid characters." }
            require(port in 1024..65535) { "Port must be between 1024 and 65535." }
            val cleanToken = token.trim()
            require(cleanToken.isNotEmpty()) { "Enter the companion token from your Mac." }
            val scheme = if (useHttps) "https" else "http"
            val hostPart = if (':' in cleanHost) "[$cleanHost]" else cleanHost
            val built = "$scheme://$hostPart:$port".toHttpUrlOrNull()
                ?: throw IllegalArgumentException("That does not look like a valid host address.")
            if (!built.isHttps && !isPrivateHost(built.host)) {
                throw InsecureLinkException(built.host)
            }
            val base = HttpUrl.Builder()
                .scheme(built.scheme)
                .host(built.host)
                .port(built.port)
                .build()
                .toString()
                .trimEnd('/')
            return PairingLink(baseUrl = base, token = cleanToken, expectedCertSha256 = null)
        }
    }
}

class InsecureLinkException(val host: String) :
    Exception("$host is not a local address, so plain http would expose the token. Use the https link instead.")

fun isPrivateHost(host: String): Boolean {
    val name = host.lowercase()
        .trimEnd('.')
        .removePrefix("[")
        .removeSuffix("]")
        .substringBefore('%')
    if (':' in name) {
        if (name == "::1" || name.startsWith("fc") || name.startsWith("fd")) return true
        // IPv6 link-local fe80::/10 (fe80..febf)
        val firstHextet = name.substringBefore(':').toIntOrNull(16)
        if (firstHextet != null && (firstHextet and 0xFFC0) == 0xFE80) return true
        if (name.startsWith("::ffff:")) {
            parseIpv4(name.removePrefix("::ffff:"))?.let { addr -> return PRIVATE_IPV4.any { it.contains(addr) } }
        }
        return false
    }
    parseIpv4(name)?.let { address -> return PRIVATE_IPV4.any { it.contains(address) } }
    return '.' !in name || LOCAL_SUFFIXES.any { name.endsWith(it) }
}

private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain", ".ts.net")

private val PRIVATE_IPV4 = listOf(
    "10.0.0.0/8",
    "127.0.0.0/8",
    "172.16.0.0/12",
    "192.168.0.0/16",
    "169.254.0.0/16",
    "100.64.0.0/10",
).map { cidr ->
    val (network, prefix) = cidr.split('/')
    Ipv4Range(parseIpv4(network)!!, prefix.toInt())
}

private class Ipv4Range(private val network: Long, private val prefix: Int) {
    fun contains(address: Long): Boolean {
        val shift = 32 - prefix
        return (address ushr shift) == (network ushr shift)
    }
}

private fun parseIpv4(text: String): Long? {
    val parts = text.split('.')
    if (parts.size != 4) return null
    return parts.fold(0L) { acc, part ->
        val octet = part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
        (acc shl 8) or octet.toLong()
    }
}
