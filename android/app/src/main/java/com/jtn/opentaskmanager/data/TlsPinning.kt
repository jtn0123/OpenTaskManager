package com.jtn.opentaskmanager.data

import android.annotation.SuppressLint
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class CertificateProbe(
    val sha256Hex: String,
    val formattedFingerprint: String,
    val derBase64: String,
    val subject: String,
)

/**
 * Builds OkHttp clients with strict SHA-256 leaf-certificate pinning for self-signed
 * OpenTaskManager Mac certificates (just like PVE Monitor and dsdr).
 */
// Authenticated calls pin the leaf SHA-256; the token-free pairing probe only captures it.
@SuppressLint("CustomX509TrustManager")
object TlsPinning {
    fun sha256Hex(cert: X509Certificate): String = sha256Hex(cert.encoded)

    fun sha256Hex(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(der)
            .joinToString("") { "%02x".format(it) }

    fun formatFingerprint(hex: String): String =
        hex.uppercase().replace(":", "").chunked(2).joinToString(":")

    fun clientForPinnedFingerprint(pinnedSha256Hex: String?, timeoutSeconds: Long = 10): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)

        val expected = pinnedSha256Hex?.lowercase()?.replace(":", "")?.takeIf { it.isNotEmpty() }
        if (expected != null) {
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    val leaf = chain.firstOrNull()
                        ?: throw CertificateException("Server presented no TLS certificate.")
                    val actual = sha256Hex(leaf)
                    if (!actual.equals(expected, ignoreCase = true)) {
                        throw CertificateMismatchException(expected = expected, actual = actual)
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            builder.sslSocketFactory(sslContext.socketFactory, trustManager)
            // When leaf certificate SHA-256 is explicitly pinned, LAN IP / VPN / .local hostname changes remain safe.
            builder.hostnameVerifier(HostnameVerifier { _, _ -> true })
        }
        return builder.build()
    }

    /**
     * Connects to [baseUrl] over TLS without sending the bearer token and returns the server's leaf certificate
     * so PairingService can verify `&ca=` or prompt the user for TOFU trust.
     */
    fun probeServerCertificate(baseUrl: String, timeoutSeconds: Long = 8): CertificateProbe {
        var captured: X509Certificate? = null
        val captureTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                captured = chain.firstOrNull()
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(captureTrustManager), SecureRandom())
        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .sslSocketFactory(sslContext.socketFactory, captureTrustManager)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .build()

        val request = okhttp3.Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/v1/ping")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { _ ->
                // Status 401 is expected because no token is sent during TLS probe.
            }
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
        val cert = captured ?: throw CertificateException("Mac did not present a TLS certificate.")
        val sha = sha256Hex(cert)
        return CertificateProbe(
            sha256Hex = sha,
            formattedFingerprint = formatFingerprint(sha),
            derBase64 = Base64.getEncoder().encodeToString(cert.encoded),
            subject = cert.subjectX500Principal.name,
        )
    }
}

/**
 * Whether a request failed because something answered without the Mac's certificate. A connection
 * that breaks during the handshake is no such proof, though Java reports that as a TLS error too.
 */
fun isCertificateFailure(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(8).any { it is CertificateException || it is SSLPeerUnverifiedException }

class CertificateMismatchException(val expected: String, val actual: String) :
    CertificateException(
        "The Mac's TLS certificate changed (expected ${TlsPinning.formatFingerprint(expected).take(17)}…, " +
            "saw ${TlsPinning.formatFingerprint(actual).take(17)}…). Re-scan the QR code on your Mac."
    )
