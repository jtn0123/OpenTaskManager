package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.HomeNetworkMemory
import com.jtn.opentaskmanager.remote.NetworkTraits
import com.jtn.opentaskmanager.remote.NetworkView
import com.jtn.opentaskmanager.remote.RetryRounds
import com.jtn.opentaskmanager.remote.RouteNotice
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.TunnelSession
import com.jtn.opentaskmanager.remote.VpnOwner
import com.jtn.opentaskmanager.remote.isOtherVpnOn
import com.jtn.opentaskmanager.remote.networkPrefix
import com.jtn.opentaskmanager.remote.networkSignature
import com.jtn.opentaskmanager.remote.physicalNetwork
import com.jtn.opentaskmanager.ui.components.RemoteAccessTone
import com.jtn.opentaskmanager.ui.components.needsSettings
import com.jtn.opentaskmanager.ui.components.remoteAccessSummary
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteNetworksTest {
    private val home = NetworkTraits(
        transport = NetworkTraits.Transport.WIFI,
        ipv4Prefixes = listOf("192.168.1.0/24"),
        ipv6Prefixes = listOf("fd12:3456:789a:1:0:0:0:0/64", "2001:db8:1:2:0:0:0:0/64"),
        gateways = listOf("192.168.1.1"),
        dnsServers = listOf("192.168.1.1", "2001:db8:1:2:0:0:0:1"),
    )

    @Test
    fun aHomeNetworkIsRecognisedAfterItsProviderChangesThePrefix() {
        val later = home.copy(
            ipv6Prefixes = listOf("2001:db8:9:9:0:0:0:0/64", "fd12:3456:789a:1:0:0:0:0/64"),
            dnsServers = listOf("2001:db8:9:9:0:0:0:1", "192.168.1.1"),
        )
        assertEquals(networkSignature(home), networkSignature(later))
        assertNotEquals(networkSignature(home), networkSignature(home.copy(gateways = listOf("192.168.1.254"))))
    }

    @Test
    fun mobileDataAndBareNetworksAreNeverHome() {
        assertNull(networkSignature(home.copy(transport = NetworkTraits.Transport.CELLULAR)))
        assertNull(networkSignature(home.copy(transport = NetworkTraits.Transport.OTHER)))
        assertNull(networkSignature(NetworkTraits(NetworkTraits.Transport.WIFI, dnsServers = listOf("1.1.1.1"))))
    }

    @Test
    fun rememberedNetworksAreSaltedAndBounded() {
        var memory = HomeNetworkMemory()
        assertFalse("a" in memory)
        for (name in listOf("a", "b", "c", "d", "e")) memory = memory.remembering(name) { "00" }
        assertFalse("a" in memory)
        assertTrue(listOf("b", "c", "d", "e").all { it in memory })
        assertTrue(memory.isLatest("e"))
        memory = memory.remembering("b") { error("The salt is kept") }
        assertTrue(memory.isLatest("b"))
        assertEquals(HomeNetworkMemory.MAX_NETWORKS, memory.hashes.size)
        assertNotEquals(
            HomeNetworkMemory().remembering("a") { "01" }.hashes,
            HomeNetworkMemory().remembering("a") { "02" }.hashes,
        )
        // Without an injected one, each phone gets its own salt.
        assertNotEquals(HomeNetworkMemory().remembering("a").saltHex, HomeNetworkMemory().remembering("a").saltHex)
    }

    @Test
    fun hostBitsAreLeftOutOfAPrefix() {
        fun prefix(address: String, length: Int) = networkPrefix(InetAddress.getByName(address), length)
        assertEquals("192.168.1.0/24", prefix("192.168.1.77", 24))
        assertEquals("10.20.16.0/20", prefix("10.20.30.40", 20))
        assertEquals("192.168.1.77/32", prefix("192.168.1.77", 32))
        assertEquals("fd12:3456:789a:1:0:0:0:0/64", prefix("fd12:3456:789a:1:abcd:ef01:2345:6789", 64))
    }

    @Test
    fun theNetworkUnderAVpnIsTheOneThatWorks() {
        val vpn = NetworkView(isVpn = true)
        val wifi = NetworkView(isVpn = false, isLocal = true)
        val cell = NetworkView(isVpn = false, isMobile = true)
        assertEquals("cell", physicalNetwork("cell", mapOf("wifi" to wifi, "cell" to cell)))
        assertEquals("wifi", physicalNetwork("vpn", mapOf("vpn" to vpn, "cell" to cell, "wifi" to wifi)))
        val offlineWifi = wifi.copy(isValidated = false)
        assertEquals("cell", physicalNetwork("vpn", mapOf("vpn" to vpn, "wifi" to offlineWifi, "cell" to cell)))
        assertNull(physicalNetwork("vpn", mapOf("vpn" to vpn)))
        assertNull(physicalNetwork<String>(null, emptyMap()))
    }

    @Test
    fun startingATunnelDoesNotLookLikeAnotherNetwork() {
        // The user stays on a Wi-Fi without internet, and Android keeps mobile data on beside it.
        val wifi = NetworkView(isVpn = false, isValidated = false, isLocal = true)
        val cell = NetworkView(isVpn = false, isMobile = true)
        val before = mapOf("wifi" to wifi, "cell" to cell)
        assertEquals("wifi", physicalNetwork("wifi", before))
        assertEquals("wifi", physicalNetwork("vpn", before + ("vpn" to NetworkView(isVpn = true, isLocal = true))))
        assertEquals("cell", physicalNetwork("vpn", before + ("vpn" to NetworkView(isVpn = true, isMobile = true))))
        // One that runs over both says nothing about which comes first.
        val both = NetworkView(isVpn = true, isLocal = true, isMobile = true)
        assertEquals("cell", physicalNetwork("vpn", before + ("vpn" to both)))
    }

    @Test
    fun anotherAppsVpnIsToldFromThisOne() {
        val cell = "cell" to NetworkView(isVpn = false)
        val unnamed = "vpn" to NetworkView(isVpn = true)
        val own = "vpn" to NetworkView(isVpn = true, owner = VpnOwner.THIS_APP)
        fun isOn(default: String, vpn: Pair<String, NetworkView>, ownTunnelUp: Boolean = false, others: Boolean = false) =
            isOtherVpnOn(default, mapOf(cell, vpn), ownTunnelUp, others)
        assertTrue(isOn("vpn", unnamed))
        assertFalse(isOn("vpn", unnamed, ownTunnelUp = true))
        assertFalse(isOn("vpn", own))
        // Limited to other apps, so this app's traffic doesn't use it.
        assertTrue(isOn("cell", unnamed))
        assertFalse(isOn("cell", unnamed, others = true))
        assertTrue(isOn("vpn", unnamed, others = true))
        assertFalse(isOtherVpnOn("cell", mapOf(cell), ownTunnelUp = false, hasOtherProfiles = false))
    }

    @Test
    fun retriesSpreadOutStopAndStartOver() {
        val rounds = RetryRounds()
        assertTrue(rounds.isDue(0))
        rounds.failed(0)
        assertFalse(rounds.isDue(4_999))
        assertTrue(rounds.isDue(5_000))
        repeat(5) { rounds.failed(0) }
        assertTrue(rounds.isExhausted)
        assertFalse(rounds.isDue(Long.MAX_VALUE))
        rounds.reset()
        assertTrue(rounds.isDue(0))
        assertFalse(rounds.isExhausted)
    }

    private class IdleTunnel(scope: TestScope) {
        var isUp = false
        var stops = 0
        var longAbsences = 0

        /** Time the phone slept through, which [advanceTimeBy] and a delay know nothing of. */
        var sleptMs = 0L
        val session = TunnelSession(
            isUp = { isUp },
            start = { isUp = true; Result.success(Unit) },
            stop = { stops++; isUp = false; Result.success(Unit) },
            clock = { scope.currentTime + sleptMs },
            scope = scope.backgroundScope,
            onLongAbsence = { longAbsences++ },
        )
    }

    @Test
    fun theTunnelClosesAMinuteAfterTheAppIsLeft() = runTest {
        val tunnel = IdleTunnel(this)
        tunnel.session.setAppInUse("app", true)
        tunnel.session.up("profile")
        advanceTimeBy(3_600_000)
        assertTrue(tunnel.isUp)

        tunnel.session.setAppInUse("app", false)
        advanceTimeBy(59_000)
        assertTrue(tunnel.isUp)
        // A quick look at another app keeps it.
        tunnel.session.setAppInUse("app", true)
        advanceTimeBy(120_000)
        assertTrue(tunnel.isUp)

        tunnel.session.setAppInUse("app", false)
        advanceTimeBy(60_001)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun aPhoneThatSleptThroughTheMinuteClosesTheTunnelSoonAfterWaking() = runTest {
        val tunnel = IdleTunnel(this)
        tunnel.session.setAppInUse("app", true)
        tunnel.session.up("profile")
        tunnel.session.setAppInUse("app", false)
        advanceTimeBy(10_000)
        tunnel.sleptMs += 600_000
        assertTrue(tunnel.isUp)
        advanceTimeBy(5_001)
        assertFalse(tunnel.isUp)
    }

    @Test
    fun onlyAMinuteAwayOrLongerCountsAsALongAbsence() = runTest {
        val tunnel = IdleTunnel(this)
        tunnel.session.setAppInUse("first screen", true)
        assertEquals(0, tunnel.longAbsences)
        // A screen that replaces another, as when the app was ended and opened again, takes over.
        tunnel.session.setAppInUse("first screen", false)
        tunnel.sleptMs += 59_999
        tunnel.session.setAppInUse("second screen", true)
        assertEquals(0, tunnel.longAbsences)
        tunnel.session.setAppInUse("second screen", false)
        tunnel.sleptMs += 60_000
        tunnel.session.setAppInUse("third screen", true)
        tunnel.session.setAppInUse("fourth screen", true)
        assertEquals(1, tunnel.longAbsences)
    }

    @Test
    fun aTunnelThatFinishesStartingAfterTheAppIsLeftStillCloses() = runTest {
        val tunnel = IdleTunnel(this)
        tunnel.session.setAppInUse("app", true)
        tunnel.session.setAppInUse("app", false)
        advanceTimeBy(50_000)
        tunnel.session.up("profile")
        advanceTimeBy(59_000)
        assertTrue(tunnel.isUp)
        advanceTimeBy(1_001)
        assertFalse(tunnel.isUp)
    }

    @Test
    fun aBackgroundCheckKeepsAnIdleTunnelUntilItIsDone() = runTest {
        val tunnel = IdleTunnel(this)
        tunnel.session.setAppInUse("app", true)
        tunnel.session.up("profile")
        tunnel.session.setAppInUse("app", false)
        val lease = tunnel.session.acquireBackground("profile")!!
        advanceTimeBy(60_001)
        runCurrent()
        assertTrue(tunnel.isUp)
        assertFalse(tunnel.session.downUnlessShared())
        tunnel.session.releaseBackground(lease)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun aTunnelTurnedOffInAndroidIsNotStoppedAgain() = runTest {
        // Stopping it here would forget that the user turned it off.
        val tunnel = IdleTunnel(this)
        val lease = tunnel.session.acquireBackground("profile")!!
        tunnel.isUp = false
        tunnel.session.releaseBackground(lease)
        assertTrue(tunnel.session.downUnlessShared())
        assertEquals(0, tunnel.stops)

        // The check that started it is over, so a later one has nothing left to close.
        tunnel.session.setAppInUse("app", true)
        tunnel.session.up("profile")
        tunnel.session.releaseBackground(tunnel.session.acquireBackground("profile")!!)
        assertTrue(tunnel.isUp)
    }

    @Test
    fun aFailedStopIsNotTakenForAClosedTunnel() = runTest {
        val session = TunnelSession(
            isUp = { true },
            start = { Result.success(Unit) },
            stop = { Result.failure(IOException("Busy")) },
            clock = { 0L },
        )
        assertFalse(session.downUnlessShared())
    }

    @Test
    fun settingsSayWhyTheVpnIsOffOrStuck() {
        val profile = WireGuardSettings(enabled = true, configName = "home", configText = "[Interface]")
        fun summary(
            wireGuard: WireGuardSettings = profile,
            tunnel: TunnelRuntimeStatus = TunnelRuntimeStatus(),
            notice: RouteNotice? = null,
            isMacAnswering: Boolean = false,
        ) = remoteAccessSummary(wireGuard, tunnel, notice, isMacAnswering)

        assertEquals("Not set", summary(WireGuardSettings()).label)
        assertEquals("Off", summary(profile.copy(enabled = false), notice = RouteNotice.OTHER_VPN).label)
        assertEquals("Your Mac answers without the VPN here, so it stays off.", summary(isMacAnswering = true).detail)
        assertEquals("Starts when your Mac doesn’t answer without it.", summary().detail)
        assertEquals("Connected", summary(tunnel = TunnelRuntimeStatus(isUp = true)).label)

        val failed = summary(tunnel = TunnelRuntimeStatus(lastError = "No such name."), notice = RouteNotice.START_FAILED)
        assertEquals("No such name.", failed.detail)
        assertEquals(RemoteAccessTone.PROBLEM, failed.tone)

        for (notice in RouteNotice.entries) {
            val shown = summary(notice = notice)
            assertTrue(shown.detail.isNotBlank())
            // Every notice that sends the user to Settings has its button there.
            if (notice.needsSettings) assertTrue(shown.canConnect)
        }
        assertFalse(summary(notice = RouteNotice.CONNECTING).canConnect)
        assertFalse(summary(notice = RouteNotice.NO_NETWORK).canConnect)
    }
}
