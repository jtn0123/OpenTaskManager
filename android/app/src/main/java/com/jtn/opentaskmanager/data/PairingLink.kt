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
            require(url.isHttps) {
                "Pairing requires HTTPS. Copy a new pairing link from your Mac."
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

        fun manual(hostInput: String, port: Int, token: String): PairingLink {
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
            val hostPart = if (':' in cleanHost) "[$cleanHost]" else cleanHost
            val built = "https://$hostPart:$port".toHttpUrlOrNull()
                ?: throw IllegalArgumentException("That does not look like a valid host address.")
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
