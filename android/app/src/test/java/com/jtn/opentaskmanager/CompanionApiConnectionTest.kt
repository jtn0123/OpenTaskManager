package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.remote.sendThrough
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CompanionApiConnectionTest {
    private val server = MockWebServer()
    private val ping = MockResponse(code = 200, body = """{"hostName":"TestMac"}""")
    private val settings get() = MacConnectionSettings(baseUrl = server.url("/").toString(), token = "token")

    @Before
    fun start() = server.start()

    @After
    fun stop() {
        CompanionApi.dropIdleConnections()
        server.close()
    }

    /** Which connection to the server the next recorded request came over. */
    private fun nextConnection(): Int = server.takeRequest().connectionIndex

    @Test
    fun cancellingEndsARequestThatTheMacLeavesHanging() = runBlocking {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
        val request = launch { CompanionApi.fromSettings(settings).ping() }
        withContext(Dispatchers.IO) { server.takeRequest() }
        // The request itself would take 12 seconds to give up.
        withTimeout(3_000) { request.cancelAndJoin() }
        assertTrue(request.isCancelled)
    }

    @Test
    fun connectionsAreReusedUntilTheWayToTheMacChanges() = runBlocking {
        repeat(3) { server.enqueue(ping) }
        CompanionApi.fromSettings(settings).ping()
        // A shorter wait to connect doesn't cost a second connection.
        CompanionApi.fromSettings(settings) { it.connectTimeout(5, TimeUnit.SECONDS) }.ping()
        val first = nextConnection()
        assertEquals(first, nextConnection())
        CompanionApi.dropIdleConnections()
        CompanionApi.fromSettings(settings).ping()
        assertNotEquals(first, nextConnection())
    }

    @Test
    fun requestsAroundTheTunnelUseTheirOwnSocketsAndNamesAndKeepNothing() = runBlocking {
        repeat(4) { server.enqueue(ping) }
        val sockets = CountingSockets()
        val names = mutableListOf<String>()
        val named = settings.copy(baseUrl = settings.baseUrl.replace(server.hostName, "mac.test"))
        val around = CompanionApi.fromSettings(named) { client ->
            client.sendThrough(sockets) {
                names += it
                listOf(InetAddress.getLoopbackAddress())
            }
        }
        CompanionApi.fromSettings(settings).ping()
        around.ping()
        around.ping()
        CompanionApi.fromSettings(settings).ping()
        val connections = List(4) { nextConnection() }
        assertEquals(3, connections.distinct().size)
        // The usual connection is still there for the usual requests.
        assertEquals(connections.first(), connections.last())
        assertEquals(2, sockets.made)
        assertEquals(listOf("mac.test", "mac.test"), names)
    }

    private class CountingSockets : SocketFactory() {
        var made = 0

        override fun createSocket(): Socket {
            made++
            return Socket()
        }

        override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) =
            throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) =
            throw UnsupportedOperationException()
    }
}
