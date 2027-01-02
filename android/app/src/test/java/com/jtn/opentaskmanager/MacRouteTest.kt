package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.ApiException
import com.jtn.opentaskmanager.data.CertificateMismatchException
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.remote.Answer
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.NetworkLook
import com.jtn.opentaskmanager.remote.RouteNetworks
import com.jtn.opentaskmanager.remote.RouteNotice
import com.jtn.opentaskmanager.remote.RouteTunnel
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.Via
import com.jtn.opentaskmanager.remote.answerIn
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.connectionIssue
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MacRouteTest {
    private val home = NetworkLook(physical = "home wifi", signature = "home")
    private val cafe = NetworkLook(physical = "cafe wifi", signature = "cafe")
    private val mobile = NetworkLook(physical = "cell", isMobile = true)

    /** A phone, its tunnel and a Mac at home, with the ways that work set by each test. */
    private inner class World(var network: NetworkLook = mobile) : RouteTunnel, RouteNetworks {
        var nowMs = 1_000_000L
        val answering = mutableSetOf<Via>()
        var failure: (Via) -> Exception = { IOException("No answer by $it") }

        /** The VPN server replies to what the phone sends, even when the Mac doesn't. */
        var isServerAlive = true
        var isShared = false
        var isWayInUse = false
        var isCertificatePinned = true
        var startFailure: String? = null
        var hasPermission = true
        var onSend: suspend (Via) -> Unit = {}

        val sent = mutableListOf<Via>()
        var starts = 0
        var stops = 0
        var permissionChecks = 0
        var wayChanges = 0
        val remembered = mutableListOf<String>()

        override val status = MutableStateFlow(TunnelRuntimeStatus())
        private var received = 0L

        override suspend fun up(config: String, isAllowed: suspend () -> Boolean): Result<Unit> {
            assertEquals("profile", config)
            if (!isAllowed()) return Result.failure(IllegalStateException("Not allowed"))
            starts++
            startFailure?.let {
                status.value = TunnelRuntimeStatus(lastError = it)
                return Result.failure(IllegalStateException(it))
            }
            received = 0
            status.value = TunnelRuntimeStatus(isUp = true)
            return Result.success(Unit)
        }

        override suspend fun downUnlessShared(): Boolean {
            if (isShared) return false
            if (!status.value.isUp) return true
            stops++
            status.value = TunnelRuntimeStatus()
            return true
        }

        override suspend fun refreshStats() = status.update { if (it.isUp) it.copy(receivedBytes = received) else it }

        override fun hasVpnPermission(): Boolean {
            permissionChecks++
            return hasPermission
        }

        override fun forgetOutsideStop() = status.update { it.copy(stoppedOutside = false) }

        override fun look(ownTunnelUp: Boolean) = network

        fun stopOutside() {
            status.value = TunnelRuntimeStatus(stoppedOutside = true)
        }

        val route = MacRoute(
            tunnel = this,
            networks = this,
            onDirectAnswer = { remembered += it },
            onWayChanged = { wayChanges++ },
            isWayInUse = { isWayInUse },
            clock = { nowMs },
        )

        suspend fun ask(profile: String? = "profile", isAllowed: Boolean = true): String = route.request(
            profile = profile,
            isCertificatePinned = isCertificatePinned,
            isAllowed = { isAllowed },
        ) { via ->
            sent += via
            onSend(via)
            if (via == Via.TUNNEL && isServerAlive) received += 32
            if (via in answering) "reading" else throw failure(via)
        }

        suspend fun fails(profile: String? = "profile", isAllowed: Boolean = true): Exception = try {
            fail("Answered by ${ask(profile, isAllowed)}")
            error("unreachable")
        } catch (e: Exception) {
            e
        }

        fun sentSince(block: () -> Unit = {}): List<Via> = sent.toList().also {
            sent.clear()
            block()
        }
    }

    @Test
    fun withRemoteAccessOffRequestsGoOutAsBefore() = runTest {
        val world = World()
        world.fails(profile = null)
        world.answering += Via.DEFAULT
        world.ask(profile = null)
        assertEquals(listOf(Via.DEFAULT, Via.DEFAULT), world.sent)
        assertEquals(0, world.starts)
        assertNull(world.route.notice.value)
    }

    @Test
    fun atHomeTheVpnStaysOffAndTheNetworkIsRemembered() = runTest {
        val world = World(home).apply { answering += Via.DIRECT }
        world.ask()
        world.ask()
        assertEquals(listOf(Via.DIRECT, Via.DIRECT), world.sent)
        assertEquals(0, world.starts)
        assertEquals(0, world.permissionChecks)
        assertEquals(listOf("home", "home"), world.remembered)
    }

    @Test
    fun awayTheVpnStartsOnceAndCarriesEveryLaterRequest() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        assertEquals("reading", world.ask())
        world.ask()
        assertEquals(listOf(Via.DIRECT_MOBILE, Via.TUNNEL, Via.TUNNEL), world.sent)
        assertEquals(1, world.starts)
        assertNull(world.route.notice.value)
        assertTrue(world.remembered.isEmpty())
    }

    @Test
    fun comingHomeClosesTheVpnOnceTheMacAnswersAroundIt() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.network = home
        world.answering += listOf(Via.AROUND_TUNNEL, Via.DIRECT)
        world.sentSince()
        world.ask()
        world.ask()
        assertEquals(listOf(Via.AROUND_TUNNEL, Via.DIRECT), world.sent)
        assertEquals(1, world.stops)
        assertEquals(listOf("home", "home"), world.remembered)
    }

    @Test
    fun onWifiTheDirectWayIsTriedAgainMoreAndMoreRarely() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.network = cafe
        val movedAt = world.nowMs
        val triedAt = mutableListOf<Long>()
        world.onSend = { if (it == Via.AROUND_TUNNEL) triedAt += (world.nowMs - movedAt) / 1_000 }
        repeat(600) {
            world.ask()
            world.nowMs += 1_000
        }
        assertEquals(listOf(0L, 30L, 90L, 210L, 450L), triedAt)
        assertEquals(0, world.stops)

        // The Mac was only slow to wake, so the tunnel isn't needed after all.
        world.answering += listOf(Via.AROUND_TUNNEL, Via.DIRECT)
        world.nowMs += 600_000
        world.ask()
        assertFalse(world.status.value.isUp)
        assertEquals(listOf("cafe"), world.remembered)
    }

    @Test
    fun onMobileDataTheDirectWayIsTriedOnlyOnce() = runTest {
        val world = World(cafe).apply { answering += Via.TUNNEL }
        world.ask()
        world.network = mobile
        world.sentSince()
        repeat(100) {
            world.ask()
            world.nowMs += 60_000
        }
        assertEquals(1, world.sent.count { it == Via.AROUND_TUNNEL })
    }

    @Test
    fun aControlRequestKeepsTheTunnelItTravelsThrough() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.isWayInUse = true
        world.network = home
        world.answering += Via.AROUND_TUNNEL
        world.ask()
        assertEquals(0, world.stops)
        world.isWayInUse = false
        world.ask()
        assertEquals(1, world.stops)
        assertEquals(listOf("home"), world.remembered)

        // Nor is a silent tunnel connected again under it.
        val silent = World().apply { answering += Via.TUNNEL }
        silent.ask()
        silent.isServerAlive = false
        silent.answering.clear()
        silent.isWayInUse = true
        silent.fails()
        assertEquals(1, silent.starts)
        silent.isWayInUse = false
        silent.fails()
        assertEquals(2, silent.starts)
    }

    @Test
    fun withoutAPinnedCertificateNoAnswerProvesTheDirectWay() = runTest {
        val world = World(home).apply {
            isCertificatePinned = false
            answering += Via.DIRECT
        }
        world.ask()
        assertTrue(world.remembered.isEmpty())

        world.answering.clear()
        world.answering += listOf(Via.TUNNEL, Via.AROUND_TUNNEL)
        world.ask()
        world.network = cafe
        world.sentSince()
        world.ask()
        assertEquals(listOf(Via.TUNNEL), world.sent)
        assertEquals(0, world.stops)
    }

    @Test
    fun aTunnelSharedWithABackgroundCheckStaysUpAndIsClosedAfterwards() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.network = home
        world.isShared = true
        world.answering += Via.AROUND_TUNNEL
        world.sentSince()
        world.ask()
        assertTrue(world.status.value.isUp)
        assertTrue(world.remembered.isEmpty())
        world.isShared = false
        world.ask()
        assertEquals(listOf(Via.AROUND_TUNNEL, Via.AROUND_TUNNEL), world.sent)
        assertFalse(world.status.value.isUp)
    }

    @Test
    fun anotherVpnIsNeverEndedUnlessTheUserAsks() = runTest {
        val world = World(mobile.copy(otherVpn = true)).apply { answering += Via.TUNNEL }
        repeat(3) { world.fails() }
        assertEquals(RouteNotice.OTHER_VPN, world.route.notice.value)
        assertEquals(0, world.starts)
        // Even asking for the permission would end the other one.
        assertEquals(0, world.permissionChecks)

        world.route.onUserAsked(overOtherVpn = false)
        world.fails()
        assertEquals(0, world.permissionChecks)

        world.route.onUserAsked(overOtherVpn = true)
        world.ask()
        assertEquals(1, world.starts)
        assertNull(world.route.notice.value)
    }

    @Test
    fun theUsersChoiceOverAnotherVpnIsUsedUpByOneStart() = runTest {
        val world = World(mobile.copy(otherVpn = true)).apply { answering += Via.TUNNEL }
        world.route.onUserAsked(overOtherVpn = true)
        world.ask()
        world.stopOutside()
        world.network = mobile.copy(physical = "other cell", otherVpn = true)
        world.fails()
        assertEquals(RouteNotice.OTHER_VPN, world.route.notice.value)
        assertEquals(1, world.starts)
    }

    @Test
    fun theUsersChoiceOverAnotherVpnEndsWithItOrWithAFailedStart() = runTest {
        val otherVpn = mobile.copy(otherVpn = true)
        val failing = World(otherVpn).apply { startFailure = "No such server name." }
        failing.route.onUserAsked(overOtherVpn = true)
        failing.fails()
        assertEquals(1, failing.starts)
        failing.nowMs += 60_000
        failing.fails()
        assertEquals(1, failing.starts)
        assertEquals(RouteNotice.OTHER_VPN, failing.route.notice.value)

        // That VPN ended before this one could start. A later one is another choice.
        val later = World(NetworkLook())
        later.route.onUserAsked(overOtherVpn = true)
        later.fails()
        assertEquals(RouteNotice.NO_NETWORK, later.route.notice.value)
        later.network = otherVpn
        later.fails()
        assertEquals(RouteNotice.OTHER_VPN, later.route.notice.value)
        assertEquals(0, later.permissionChecks)

        // The Mac itself replied under that VPN, so this one isn't needed.
        for (reply in listOf(null, KeyRefusedException())) {
            val answered = World(otherVpn)
            answered.route.onUserAsked(overOtherVpn = true)
            if (reply == null) {
                answered.answering += Via.DIRECT_MOBILE
                answered.ask()
                answered.answering.clear()
            } else {
                answered.failure = { reply }
                answered.fails()
                answered.failure = { IOException("No answer by $it") }
            }
            answered.fails()
            assertEquals(RouteNotice.OTHER_VPN, answered.route.notice.value)
            assertEquals(0, answered.permissionChecks)
        }

        val left = World(otherVpn)
        left.route.onUserAsked(overOtherVpn = true)
        left.route.onAppHidden()
        left.route.onAppShown()
        left.fails()
        assertEquals(0, left.permissionChecks)
    }

    @Test
    fun aVpnThatComesOnDuringTheDirectRequestIsLeftAlone() = runTest {
        val world = World()
        world.onSend = { world.network = mobile.copy(otherVpn = true) }
        world.fails()
        assertEquals(RouteNotice.OTHER_VPN, world.route.notice.value)
        assertEquals(0, world.permissionChecks)
        assertEquals(0, world.starts)
    }

    @Test
    fun aNetworkJoinedDuringTheDirectRequestIsTriedDirectlyFirst() = runTest {
        val world = World()
        world.onSend = { world.network = home }
        world.fails()
        assertEquals(0, world.starts)
        world.answering += Via.DIRECT
        world.ask()
        assertEquals(listOf(Via.DIRECT_MOBILE, Via.DIRECT), world.sent)
        assertEquals(0, world.starts)
    }

    @Test
    fun aDirectAnswerUnderAnotherVpnIsNotRememberedAsHome() = runTest {
        val world = World(home.copy(otherVpn = true)).apply { answering += Via.DIRECT }
        world.ask()
        assertTrue(world.remembered.isEmpty())
    }

    @Test
    fun whenTheOtherVpnEndsThisOneStartsByItself() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        // The other VPN took over, which Android reports as a stop from outside.
        world.stopOutside()
        world.network = mobile.copy(otherVpn = true)
        world.fails()
        assertEquals(RouteNotice.OTHER_VPN, world.route.notice.value)
        world.network = mobile
        world.ask()
        assertEquals(2, world.starts)
    }

    @Test
    fun aTunnelTurnedOffInAndroidStaysOffUntilTheUserAsks() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.stopOutside()
        repeat(3) { world.fails() }
        assertEquals(RouteNotice.STOPPED_OUTSIDE, world.route.notice.value)
        world.route.onAppHidden()
        world.route.onAppShown()
        world.fails()
        assertEquals(1, world.starts)

        world.route.onUserAsked(overOtherVpn = false)
        world.ask()
        assertEquals(2, world.starts)
    }

    @Test
    fun aTunnelTurnedOffWhileTheMacAnswersAroundItStaysOff() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.network = home
        world.answering += Via.AROUND_TUNNEL
        world.onSend = { world.stopOutside() }
        world.ask()
        assertEquals(0, world.stops)
        world.onSend = {}
        world.fails()
        assertEquals(RouteNotice.STOPPED_OUTSIDE, world.route.notice.value)
        assertEquals(1, world.starts)
    }

    @Test
    fun missingPermissionIsSaidAndStartsNothing() = runTest {
        val world = World().apply {
            answering += Via.TUNNEL
            hasPermission = false
        }
        world.fails()
        assertEquals(RouteNotice.NEEDS_PERMISSION, world.route.notice.value)
        assertEquals(0, world.starts)
        world.hasPermission = true
        world.ask()
        assertEquals(1, world.starts)
    }

    @Test
    fun withoutAnyNetworkTheVpnIsNotTried() = runTest {
        val world = World(NetworkLook())
        world.fails()
        assertEquals(0, world.starts)
        assertEquals(0, world.permissionChecks)
        assertEquals(RouteNotice.NO_NETWORK, world.route.notice.value)
    }

    @Test
    fun aSilentServerIsTriedAgainWithGrowingWaitsAndThenLeftAlone() = runTest {
        val world = World().apply { isServerAlive = false }
        val startedAt = world.nowMs
        val startTimes = mutableListOf<Long>()
        repeat(200) {
            val before = world.starts
            world.fails()
            if (world.starts > before) startTimes += (world.nowMs - startedAt) / 1_000
            world.nowMs += 1_000
        }
        assertEquals(listOf(0L, 5L, 15L, 35L, 75L, 115L), startTimes)
        assertEquals(RouteNotice.SERVER_SILENT, world.route.notice.value)
        // Giving up closes the tunnel and leaves only the cheap direct request.
        assertFalse(world.status.value.isUp)
        world.sentSince()
        world.fails()
        assertEquals(listOf(Via.DIRECT_MOBILE), world.sent)
    }

    @Test
    fun aRetryOrAnotherNetworkEndsTheWait() = runTest {
        val changes = listOf<World.() -> Unit>(
            { route.retrySoon() },
            { network = cafe },
            {
                route.onAppHidden()
                route.onAppShown()
            },
        )
        for (change in changes) {
            val world = World().apply { isServerAlive = false }
            repeat(200) {
                world.fails()
                world.nowMs += 1_000
            }
            val before = world.starts
            world.change()
            world.isServerAlive = true
            world.answering += Via.TUNNEL
            world.ask()
            assertEquals(before + 1, world.starts)
        }
    }

    @Test
    fun aSilentMacBehindALiveServerKeepsTheTunnel() = runTest {
        val world = World()
        repeat(30) {
            world.fails()
            world.nowMs += 10_000
        }
        assertEquals(RouteNotice.MAC_SILENT, world.route.notice.value)
        assertEquals(1, world.starts)
        world.answering += Via.TUNNEL
        world.ask()
        assertNull(world.route.notice.value)
    }

    @Test
    fun aServerThatStopsAnsweringIsConnectedAgain() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.isServerAlive = false
        world.answering -= Via.TUNNEL
        world.fails()
        assertEquals(2, world.starts)
        assertEquals(RouteNotice.SERVER_SILENT, world.route.notice.value)
    }

    @Test
    fun aTunnelWithNoNetworkUnderItIsLeftToRecover() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        world.ask()
        world.isServerAlive = false
        world.answering.clear()
        world.network = NetworkLook()
        world.fails()
        assertEquals(1, world.starts)
        assertTrue(world.status.value.isUp)
        assertEquals(RouteNotice.NO_NETWORK, world.route.notice.value)
    }

    @Test
    fun aFailedStartIsSaidAndCountsAsATry() = runTest {
        val world = World().apply { startFailure = "No such server name." }
        val failure = world.fails()
        assertEquals("No answer by DIRECT_MOBILE", failure.message)
        assertEquals(RouteNotice.START_FAILED, world.route.notice.value)
        world.fails()
        assertEquals(1, world.starts)
        world.nowMs += 5_000
        world.fails()
        assertEquals(2, world.starts)
    }

    @Test
    fun turningRemoteAccessOffDuringARequestStartsNothing() = runTest {
        val world = World()
        world.fails(isAllowed = false)
        assertEquals(0, world.starts)
        world.fails(profile = null)
        assertNull(world.route.notice.value)
    }

    @Test
    fun aRefusalFromTheMacItselfNeverStartsTheVpn() = runTest {
        for (refusal in listOf(KeyRefusedException(), ApiException(503, "No reading"))) {
            val world = World(home).apply { failure = { refusal } }
            assertSame(refusal, world.fails())
            assertEquals(0, world.starts)
        }
    }

    @Test
    fun anotherDeviceAtTheMacsAddressLeadsToTheVpn() = runTest {
        val mismatch = SSLHandshakeException("Mismatch").apply {
            initCause(CertificateMismatchException("a".repeat(64), "b".repeat(64)))
        }
        val world = World(cafe).apply {
            failure = { if (it == Via.DIRECT) mismatch else IOException("No answer") }
            answering += Via.TUNNEL
        }
        assertEquals("reading", world.ask())

        // With the VPN silent too, the certificate is the thing to tell: the Mac may have a new one.
        val silent = World(home).apply {
            failure = world.failure
            isServerAlive = false
        }
        repeat(3) { assertSame(mismatch, silent.fails()) }
    }

    @Test
    fun cancellingARequestLetsTheNextOneGoAtOnce() = runTest {
        val world = World().apply { answering += Via.TUNNEL }
        val hang = CompletableDeferred<Unit>()
        world.onSend = { if (it == Via.TUNNEL) hang.await() }
        val first = launch { world.ask() }
        runCurrent()
        val second = async { world.ask() }
        runCurrent()
        first.cancel()
        runCurrent()
        world.onSend = {}
        hang.complete(Unit)
        assertEquals("reading", second.await())
        assertEquals(1, world.starts)
    }

    @Test
    fun connectionsOfThePreviousWayAreDropped() = runTest {
        val world = World(home).apply { answering += Via.DIRECT }
        world.ask()
        world.ask()
        assertEquals(0, world.wayChanges)
        world.answering.clear()
        world.answering += Via.TUNNEL
        world.ask()
        assertEquals(1, world.wayChanges)
        world.network = mobile
        world.ask()
        assertEquals(2, world.wayChanges)
    }

    @Test
    fun onlyAPinnedCertificateProvesTheMacReplied() {
        assertEquals(Answer.YOUR_MAC, answerIn(KeyRefusedException(), isCertificatePinned = true))
        assertEquals(Answer.ANOTHER_DEVICE, answerIn(KeyRefusedException(), isCertificatePinned = false))
        assertEquals(Answer.ANOTHER_DEVICE, answerIn(ApiException(404, "Not found"), isCertificatePinned = false))
        assertEquals(Answer.NOBODY, answerIn(IOException("Timeout"), isCertificatePinned = true))
        // A connection that breaks during the handshake shows nothing about who was there.
        val broken = SSLHandshakeException("Connection closed")
        assertEquals(Answer.NOBODY, answerIn(broken, isCertificatePinned = true))
        assertEquals(ConnectionIssue.UNREACHABLE, connectionIssue(broken))
    }

    @Test
    fun onlyAWrongCertificateIsReportedAsOne() {
        val mismatch = SSLHandshakeException("Mismatch").apply {
            initCause(CertificateMismatchException("a".repeat(64), "b".repeat(64)))
        }
        for (error in listOf(mismatch, SSLPeerUnverifiedException("Another name"))) {
            assertEquals(ConnectionIssue.CERTIFICATE, connectionIssue(error))
            assertEquals(Answer.ANOTHER_DEVICE, answerIn(error, isCertificatePinned = true))
        }
        assertEquals(ConnectionIssue.KEY_REFUSED, connectionIssue(KeyRefusedException()))
        assertEquals(ConnectionIssue.NO_READINGS, connectionIssue(ApiException(503, "No reading")))
        assertEquals(ConnectionIssue.UNREACHABLE, connectionIssue(IOException("Timeout")))
    }
}
