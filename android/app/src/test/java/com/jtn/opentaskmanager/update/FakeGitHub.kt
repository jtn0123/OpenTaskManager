package com.jtn.opentaskmanager.update

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.SocketFactory
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

/**
 * Plays GitHub's hosts over TLS. The updater asks for the real addresses, so its own rules about
 * hosts, ports and paths are the ones under test. Only [client] knows that the sockets end here.
 */
internal class FakeGitHub : AutoCloseable {
    private val hosts = listOf(
        "api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com",
        "elsewhere.example",
    )
    private val certificate = HeldCertificate.Builder()
        .apply { hosts.forEach(::addSubjectAlternativeName) }
        .build()
    private val server = MockWebServer()
    private val answers = ConcurrentHashMap<String, MockResponse>()

    /** Every address that was asked for, in order. */
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val addresses: List<String>
        get() = requests.map { it.address }

    val client: OkHttpClient

    init {
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return answers[request.address] ?: MockResponse(code = 404)
            }
        }
        server.start()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        client = OkHttpClient.Builder()
            .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
            .dns { listOf(InetAddress.getLoopbackAddress()) }
            .socketFactory(SocketsTo(InetSocketAddress(InetAddress.getLoopbackAddress(), server.port)))
            .build()
    }

    fun updater(nanoTime: () -> Long = System::nanoTime, client: OkHttpClient = this.client) =
        UpdateClient(REPOSITORY, client = { client }, nanoTime = nanoTime)

    fun updater(clients: suspend () -> OkHttpClient) = UpdateClient(REPOSITORY, clients)

    fun answer(address: String, response: MockResponse) {
        answers[address] = response
    }

    fun answer(address: String, body: String) = answer(address, MockResponse(body = body))

    fun redirect(from: String, to: String, code: Int = 302) =
        answer(from, MockResponse.Builder().code(code).setHeader("Location", to).build())

    /** Publishes the list and the manifest of every release in it. */
    fun publish(vararg releases: FakeRelease) {
        answer(LIST, releases.joinToString(",", "[", "]") { it.listed() })
        releases.forEach { release -> release.manifest?.let { answer(release.manifestUrl, it) } }
    }

    override fun close() {
        server.close()
        client.connectionPool.evictAll()
    }

    private val RecordedRequest.address: String
        get() = "https://${headers["Host"]}$target"

    companion object {
        const val REPOSITORY = "jtn0123/OpenTaskManager"
        const val LIST = "https://api.github.com/repos/$REPOSITORY/releases?per_page=100"

        fun download(tag: String, file: String) = "https://github.com/$REPOSITORY/releases/download/$tag/$file"
    }
}

/** One release in GitHub's list, a good one unless a test says otherwise. */
internal data class FakeRelease(
    val version: String,
    val code: Int,
    val tag: String = "android-v$version",
    val minSdk: Int = 29,
    val apk: String = "opentaskmanager-$version.apk",
    val apkSize: Long = 1_000,
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val manifestUrl: String = FakeGitHub.download(tag, "release.json"),
    val manifestSize: Long = 300,
    val apkUrl: String = FakeGitHub.download(tag, apk),
    val manifest: String? = manifestJson(version, code, minSdk, apk),
    val listsApk: Boolean = true,
) {
    fun listed(): String {
        val assets = buildList {
            if (manifest != null) add(asset("release.json", manifestUrl, manifestSize))
            if (listsApk) add(asset(apk, apkUrl, apkSize))
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"body":"$body","id":7,
            |"author":{"login":"someone"},"assets":[${assets.joinToString(",")}]}""".trimMargin()
    }

    private fun asset(name: String, url: String, size: Long) =
        """{"name":"$name","browser_download_url":"$url","size":$size,"state":"uploaded"}"""
}

internal val SOME_SHA256 = "ab".repeat(32)

internal fun manifestJson(
    version: String,
    code: Int,
    minSdk: Int = 29,
    apk: String = "opentaskmanager-$version.apk",
    sha256: String = SOME_SHA256,
    notes: String = "From the manifest",
) = """{"versionCode":$code,"versionName":"$version","minSdk":$minSdk,"apk":"$apk","sha256":"$sha256","notes":"$notes"}"""

/** Sends every connection to [server], whatever address it was meant for. */
private class SocketsTo(private val server: InetSocketAddress) : SocketFactory() {
    override fun createSocket(): Socket = object : Socket() {
        override fun connect(endpoint: SocketAddress, timeout: Int) = super.connect(server, timeout)
    }

    override fun createSocket(host: String, port: Int): Socket = throw UnsupportedOperationException()

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        throw UnsupportedOperationException()

    override fun createSocket(host: InetAddress, port: Int): Socket = throw UnsupportedOperationException()

    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int): Socket =
        throw UnsupportedOperationException()
}
