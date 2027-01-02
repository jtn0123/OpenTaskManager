package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.alerts.AlertEvaluation
import com.jtn.opentaskmanager.alerts.HealthAlertEngine
import com.jtn.opentaskmanager.alerts.HealthCheckOutcome
import com.jtn.opentaskmanager.alerts.checkMacHealth
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.ApiException
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.ControlsDisabledException
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.connectionIssue
import com.jtn.opentaskmanager.remote.TunnelSession
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundReliabilityTest {
    private class FakeTunnel {
        var isUp = false
        var starts = 0
        var stops = 0
        var canStart = true
        val session = TunnelSession(
            isUp = { isUp },
            start = {
                starts++
                if (canStart) {
                    isUp = true
                    Result.success(Unit)
                } else Result.failure(IOException("Tunnel unavailable"))
            },
            stop = {
                stops++
                isUp = false
                Result.success(Unit)
            },
            clock = { 0L },
        )
    }

    @Test
    fun sharedTunnelCanBeStoppedAfterTheForegroundOwnerIsReleased() = runTest {
        val tunnel = FakeTunnel()
        tunnel.session.setAppInUse("app", true)
        assertTrue(tunnel.session.up("profile").isSuccess)
        tunnel.session.setAppInUse("app", false)
        // Activity recreation releases the foreground owner, not the process tunnel.
        assertTrue(tunnel.isUp)
        assertTrue(tunnel.session.down().isSuccess)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.starts)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun workerReleasesItsTunnelAfterTheLastConcurrentCheck() = runTest {
        val tunnel = FakeTunnel()
        val first = tunnel.session.acquireBackground("profile")!!
        val second = tunnel.session.acquireBackground("profile")!!
        assertEquals(1, tunnel.starts)
        tunnel.session.releaseBackground(first)
        assertTrue(tunnel.isUp)
        tunnel.session.releaseBackground(second)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.stops)
        tunnel.session.releaseBackground(second)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun workerNeverStopsAnExistingForegroundTunnel() = runTest {
        val tunnel = FakeTunnel()
        tunnel.session.up("profile")
        val lease = tunnel.session.acquireBackground("profile")!!
        tunnel.session.releaseBackground(lease)
        assertTrue(tunnel.isUp)
        assertEquals(0, tunnel.stops)
    }

    @Test
    fun foregroundCanTakeOverATunnelStartedByTheWorker() = runTest {
        val tunnel = FakeTunnel()
        val lease = tunnel.session.acquireBackground("profile")!!
        tunnel.session.setAppInUse("app", true)
        tunnel.session.releaseBackground(lease)
        assertTrue(tunnel.isUp)
        tunnel.session.down()
        assertFalse(tunnel.isUp)
    }

    @Test
    fun finishingOneActivityDoesNotReleaseAnotherActivitysTunnelUse() = runTest {
        val tunnel = FakeTunnel()
        val lease = tunnel.session.acquireBackground("profile")!!
        tunnel.session.setAppInUse("first", true)
        tunnel.session.setAppInUse("second", true)
        tunnel.session.setAppInUse("first", false)
        tunnel.session.releaseBackground(lease)
        assertTrue(tunnel.isUp)
        assertEquals(0, tunnel.stops)
    }

    @Test
    fun explicitForegroundUpAlsoClaimsATunnelWhileItsWorkerFinishes() = runTest {
        val tunnel = FakeTunnel()
        val lease = tunnel.session.acquireBackground("profile")!!
        tunnel.session.up("profile")
        tunnel.session.releaseBackground(lease)
        assertTrue(tunnel.isUp)
        assertEquals(0, tunnel.stops)
    }

    @Test
    fun failedBackgroundStartDoesNotCreateALease() = runTest {
        val tunnel = FakeTunnel().apply { canStart = false }
        assertNull(tunnel.session.acquireBackground("profile"))
        assertFalse(tunnel.isUp)
        assertEquals(0, tunnel.stops)
    }

    @Test
    fun disablingOrRemovingTheProfileBlocksAnAlreadyRunningChecksFallback() = runTest {
        val tunnel = FakeTunnel()
        var enabled = true
        tunnel.session.up("profile")
        tunnel.session.down { enabled = false }
        assertNull(tunnel.session.acquireBackground("profile") { enabled })
        assertTrue(tunnel.session.up("profile") { enabled }.isFailure)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.starts)
    }

    @Test
    fun workingDirectRouteDoesNotRaiseTheVpn() = runTest {
        val outcome = checkMacHealth(
            useWireGuard = true,
            isCertificatePinned = true,
            request = { CompanionOverview() },
            acquireTunnel = { error("No tunnel needed") },
            releaseTunnel = { error("No tunnel to release") },
        )
        assertTrue(outcome is HealthCheckOutcome.Online)
    }

    @Test
    fun unavailableBackgroundVpnMeansCouldNotCheckRatherThanOffline() = runTest {
        var requests = 0
        val outcome = checkMacHealth(
            useWireGuard = true,
            isCertificatePinned = true,
            request = { requests++; throw IOException("Direct route unavailable") },
            acquireTunnel = { null },
            releaseTunnel = { error("No lease") },
        )
        assertEquals(HealthCheckOutcome.CouldNotCheck, outcome)
        assertEquals(1, requests)
    }

    @Test
    fun aMacSilentOnItsHomeNetworkIsOfflineEvenWithoutTheVpn() = runTest {
        suspend fun check(canStart: Boolean, isHome: Boolean) = checkMacHealth(
            useWireGuard = true,
            isCertificatePinned = true,
            isOnHomeNetwork = { isHome },
            request = { throw IOException("Unreachable") },
            acquireTunnel = { if (canStart) 1L else null },
            releaseTunnel = { },
        )
        assertTrue(check(canStart = false, isHome = true) is HealthCheckOutcome.Offline)
        assertEquals(HealthCheckOutcome.CouldNotCheck, check(canStart = false, isHome = false))
        assertTrue(check(canStart = true, isHome = false) is HealthCheckOutcome.Offline)
    }

    private fun answeredErrors(): List<Exception> = listOf(
        KeyRefusedException(),
        ApiException(503, "Service unavailable"),
        SerializationException("Unreadable reply"),
        ControlsDisabledException("Controls disabled"),
        ApiException(404, "Not found"),
    )

    @Test
    fun answeredRequestsUseTheTunnelOnlyWhenTheDirectReplyIsUnpinned() = runTest {
        for (error in answeredErrors()) for (useVpn in listOf(false, true)) for (pinned in listOf(false, true)) {
            var requests = 0
            var acquired = 0
            var released = 0
            val outcome = checkMacHealth(
                useWireGuard = useVpn,
                isCertificatePinned = pinned,
                request = { requests++; throw error },
                acquireTunnel = { acquired++; 17L },
                releaseTunnel = { assertEquals(17L, it); released++ },
            )
            assertTrue(outcome is HealthCheckOutcome.Answered)
            assertSame(error, (outcome as HealthCheckOutcome.Answered).error)
            val leases = if (useVpn && !pinned) 1 else 0
            assertEquals(leases, acquired)
            assertEquals(leases, released)
            assertEquals(1 + leases, requests)
        }
    }

    @Test
    fun unpinnedDirectAnswersNeedAUsableTunnelOrAKnownHomeNetwork() = runTest {
        for (error in answeredErrors()) for (isHome in listOf(false, true)) {
            var acquired = 0
            val outcome = checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = false,
                isOnHomeNetwork = { isHome },
                request = { throw error },
                acquireTunnel = { acquired++; null },
                releaseTunnel = { error("No lease") },
            )
            assertEquals(1, acquired)
            if (isHome) {
                assertTrue(outcome is HealthCheckOutcome.Answered)
                assertSame(error, (outcome as HealthCheckOutcome.Answered).error)
            } else assertEquals(HealthCheckOutcome.CouldNotCheck, outcome)
        }
    }

    @Test
    fun anUnpinnedStrangersAnswerCanBeReplacedByTheMacsReadingOverTheTunnel() = runTest {
        for (error in answeredErrors()) {
            var requests = 0
            var acquired = 0
            var released = 0
            val overview = CompanionOverview()
            val outcome = checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = false,
                request = { if (++requests == 1) throw error else overview },
                acquireTunnel = { acquired++; 1L },
                releaseTunnel = { released++ },
            )
            assertEquals(HealthCheckOutcome.Online(overview), outcome)
            assertEquals(2, requests)
            assertEquals(1, acquired)
            assertEquals(1, released)
        }
    }

    @Test
    fun answeredTunnelRequestsAreNotOfflineAndAlwaysReleaseTheirLease() = runTest {
        for (error in answeredErrors()) for (pinned in listOf(false, true)) {
            var requests = 0
            var acquired = 0
            var released = 0
            val outcome = checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = pinned,
                request = {
                    if (++requests == 1) throw IOException("Direct route unavailable")
                    throw error
                },
                acquireTunnel = { acquired++; 9L },
                releaseTunnel = { assertEquals(9L, it); released++ },
            )
            assertTrue(outcome is HealthCheckOutcome.Answered)
            assertSame(error, (outcome as HealthCheckOutcome.Answered).error)
            assertEquals(2, requests)
            assertEquals(1, acquired)
            assertEquals(1, released)
        }
    }

    @Test
    fun cancellationWhileRequestingOrAcquiringStillPropagates() = runTest {
        for (cancelDirect in listOf(false, true)) {
            val cancellation = CancellationException("Worker cancelled")
            var acquired = 0
            try {
                checkMacHealth(
                    useWireGuard = true,
                    isCertificatePinned = true,
                    request = {
                        if (cancelDirect) throw cancellation
                        throw IOException("Direct route unavailable")
                    },
                    acquireTunnel = { acquired++; throw cancellation },
                    releaseTunnel = { error("No lease") },
                )
                error("Cancellation must propagate")
            } catch (e: CancellationException) {
                assertEquals(cancellation.message, e.message)
            }
            assertEquals(if (cancelDirect) 0 else 1, acquired)
        }
    }

    @Test
    fun cancellationDuringAnUnsuccessfulAcquisitionDoesNotCheckHomeOrReturnAnOutcome() = runTest {
        val job = launch {
            val worker = this
            checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = true,
                isOnHomeNetwork = { error("Check was cancelled") },
                request = { throw IOException("Direct route unavailable") },
                acquireTunnel = { worker.cancel(); null },
                releaseTunnel = { error("No lease") },
            )
            error("Cancellation must propagate")
        }
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test
    fun socketAddressErrorsUsePlainConnectionAdvice() {
        val error = IOException(
            "failed to connect to /192.0.2.5 (port 8443) from /192.0.2.6 (port 50000) after 10000ms",
        )
        assertEquals(
            "Check that your Mac is awake and reachable over Wi-Fi or VPN.",
            connectionIssue(error).message,
        )
    }

    @Test
    fun noVpnKeepsExistingOfflineBehavior() = runTest {
        val outcome = checkMacHealth(
            useWireGuard = false,
            isCertificatePinned = true,
            request = { throw IOException("Unreachable") },
            acquireTunnel = { error("VPN disabled") },
            releaseTunnel = { error("No lease") },
        )
        assertTrue(outcome is HealthCheckOutcome.Offline)
    }

    @Test
    fun workerRetriesThroughVpnAndLowersItsTunnelAfterSuccessOrFailure() = runTest {
        for (succeeds in listOf(true, false)) {
            val tunnel = FakeTunnel()
            var requests = 0
            val outcome = checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = true,
                request = {
                    requests++
                    if (requests == 1 || !succeeds) throw IOException("Unreachable")
                    CompanionOverview()
                },
                acquireTunnel = { tunnel.session.acquireBackground("profile") },
                releaseTunnel = { tunnel.session.releaseBackground(it) },
            )
            assertEquals(2, requests)
            assertEquals(succeeds, outcome is HealthCheckOutcome.Online)
            assertFalse(tunnel.isUp)
            assertEquals(1, tunnel.stops)
        }
    }

    @Test
    fun cancelledCheckStillReleasesItsTemporaryTunnel() = runTest {
        val tunnel = FakeTunnel()
        var requests = 0
        val job = launch {
            checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = true,
                request = {
                    if (++requests == 1) throw IOException("Direct route unavailable")
                    throw CancellationException("Worker cancelled")
                },
                acquireTunnel = { tunnel.session.acquireBackground("profile") },
                releaseTunnel = {
                    currentCoroutineContext().ensureActive()
                    tunnel.session.releaseBackground(it)
                },
            )
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun cancellationDuringServiceStartCannotLoseTunnelOwnership() = runTest {
        val tunnel = FakeTunnel()
        val job = launch {
            val worker = this
            checkMacHealth(
                useWireGuard = true,
                isCertificatePinned = true,
                request = { throw IOException("Direct route unavailable") },
                acquireTunnel = {
                    tunnel.session.acquireBackground("profile").also { worker.cancel() }
                },
                releaseTunnel = {
                    currentCoroutineContext().ensureActive()
                    tunnel.session.releaseBackground(it)
                },
            )
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(tunnel.isUp)
        assertEquals(1, tunnel.stops)
    }

    @Test
    fun undeliveredProblemIsRetriedUntilNotificationsCanBePosted() {
        val overview = CompanionOverview().copy(memory = CompanionOverview().memory.copy(pressure = "critical"))
        val first = HealthAlertEngine.evaluateOnline(overview, AlertSettings(), emptySet())
        assertEquals(setOf("memory"), first.activeKeys)
        val denied = first.keysAfterDelivery(emptySet(), emptySet())
        assertTrue(denied.isEmpty())
        val retry = HealthAlertEngine.evaluateOnline(overview, AlertSettings(), denied)
        assertEquals(listOf("memory"), retry.notifications.map { it.key })
        val delivered = retry.keysAfterDelivery(denied, setOf("memory"))
        assertEquals(setOf("memory"), delivered)
        assertTrue(HealthAlertEngine.evaluateOnline(overview, AlertSettings(), delivered).notifications.isEmpty())
    }

    @Test
    fun partialNotificationDeliveryRetriesOnlyTheUndeliveredConditions() {
        val overview = CompanionOverview().let {
            it.copy(cpu = it.cpu.copy(usage = 0.99), memory = it.memory.copy(pressure = "critical"))
        }
        val evaluation = HealthAlertEngine.evaluateOnline(overview, AlertSettings(), emptySet())
        val savedKeys = evaluation.keysAfterDelivery(emptySet(), setOf("cpu"))
        assertEquals(setOf("cpu"), savedKeys)
        val retry = HealthAlertEngine.evaluateOnline(overview, AlertSettings(), savedKeys)
        assertEquals(listOf("memory"), retry.notifications.map { it.key })
    }

    @Test
    fun partialDeliveryAndRecoveryUseTheirOwnNotificationKeys() {
        val offline = HealthAlertEngine.evaluateOffline("Mac", ConnectionIssue.UNREACHABLE, AlertSettings(), emptySet())
        assertTrue(offline.keysAfterDelivery(emptySet(), emptySet()).isEmpty())
        val previous = offline.keysAfterDelivery(emptySet(), setOf("offline"))
        val recovery = HealthAlertEngine.evaluateOnline(CompanionOverview(), AlertSettings(), previous)
        assertEquals(setOf("offline"), recovery.keysAfterDelivery(previous, emptySet()))
        assertTrue(recovery.keysAfterDelivery(previous, setOf("offline_recovered")).isEmpty())
        assertTrue(AlertEvaluation(emptySet(), emptyList()).keysAfterDelivery(setOf("cpu"), emptySet()).isEmpty())
    }
}
