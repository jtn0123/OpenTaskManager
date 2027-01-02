package com.jtn.opentaskmanager.ui

import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.NetworkLook
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionControlsTest : CompanionTest() {
    @Test fun validImportSavesProfileAsksPermissionAndReconnects() = runCompanionTest {
        val h = harness()
        h.run { importWireGuardConfig("Test profile", "test-config") }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals(TEST_PROFILE, h.model.wireGuard.value)
        assertEquals(1, h.tunnel.stops)
        assertTrue(h.state.asksVpnPermission)
        assertEquals("Imported WireGuard profile \"Test profile\".", h.state.actionBanner)
        assertEquals(1, h.tunnel.forgets)
        h.run { vpnPermissionAsked() }
        assertFalse(h.state.asksVpnPermission)
    }

    @Test fun invalidImportLeavesPreviousProfileAndTunnelAlone() = runCompanionTest {
        val h = harness()
        h.store.wireGuardFlow.value = TEST_PROFILE
        h.tunnel.valid = false
        h.run { importWireGuardConfig("Bad profile", "invalid") }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals(0, h.tunnel.stops)
        assertEquals("Invalid test config", h.state.actionBanner)
        assertFalse(h.state.asksVpnPermission)
    }

    @Test fun importIsAbandonedWhenTunnelCannotStop() = runCompanionTest {
        val h = harness()
        h.store.wireGuardFlow.value = TEST_PROFILE
        h.tunnel.stopFailure = IOException("Test stop failed")
        h.run { importWireGuardConfig("Replacement", "replacement-config") }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals("Test stop failed", h.state.actionBanner)
        assertFalse(h.state.asksVpnPermission)
        assertEquals(0, h.tunnel.forgets)
    }

    @Test fun useStopUsingAndRemoveProfile() = runCompanionTest {
        val h = harness()
        h.store.wireGuardFlow.value = TEST_PROFILE.copy(enabled = false)
        h.run { useWireGuard(overOtherVpn = false) }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals(1, h.tunnel.forgets)
        h.run { stopUsingWireGuard() }
        assertEquals(TEST_PROFILE.copy(enabled = false), h.store.wireGuardFlow.value)
        h.run { useWireGuard(overOtherVpn = true) }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals(2, h.tunnel.forgets)
        h.run { removeWireGuardConfig() }
        assertEquals(WireGuardSettings(), h.store.wireGuardFlow.value)
        assertEquals("Removed WireGuard profile.", h.state.actionBanner)
        assertEquals(2, h.tunnel.stops)
    }

    @Test fun stopUsingAndRemoveCannotChangeProfileWhenTunnelCannotStop() = runCompanionTest {
        val h = harness()
        h.store.wireGuardFlow.value = TEST_PROFILE
        h.tunnel.stopFailure = IOException("Test stop failed")
        h.run { stopUsingWireGuard() }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        h.run { removeWireGuardConfig() }
        assertEquals(TEST_PROFILE, h.store.wireGuardFlow.value)
        assertEquals("Test stop failed", h.state.actionBanner)
    }

    @Test fun usingWithoutProfileDoesNothing() = runCompanionTest {
        val h = harness()
        h.run { useWireGuard(overOtherVpn = false) }
        assertEquals(WireGuardSettings(), h.store.wireGuardFlow.value)
        assertEquals(0, h.tunnel.forgets)
    }

    @Test fun permissionPreparationCannotEndAnotherVpnWithoutUserChoice() = runCompanionTest {
        val h = harness()
        h.network = NetworkLook(physical = "test-network", otherVpn = true)
        assertNull(h.model.vpnPermissionIntent(overOtherVpn = false))
        assertEquals(0, h.tunnel.permissionCalls)
        h.model.vpnPermissionIntent(overOtherVpn = true)
        assertEquals(1, h.tunnel.permissionCalls)
        h.network = h.network.copy(otherVpn = false)
        h.model.vpnPermissionIntent(overOtherVpn = false)
        assertEquals(2, h.tunnel.permissionCalls)
        h.run { vpnPermissionRefused() }
        assertTrue(h.state.actionBanner.orEmpty().contains("always-on"))
    }

    @Test fun controlsAreRefusedBeforeFreshReadingAndWhenMacDisallowsThem() = runCompanionTest {
        val h = harness()
        h.run {
            setMacPaused(true)
            sendProcessAction(TEST_PROCESS, "quit")
            sampleProcess(TEST_PROCESS)
            triggerBenchmark("cpu", "start")
        }
        assertTrue(h.calls.isEmpty())
        h.api.overviewReply = h.api.overviewReply.copy(controlsAllowed = false)
        h.run { selectTab(CompanionTab.PROCESSES) }
        h.show()
        h.calls.clear()
        h.run { setMacPaused(true); sendProcessAction(TEST_PROCESS, "quit"); sampleProcess(TEST_PROCESS) }
        assertTrue(h.calls.isEmpty())
        h.run { selectTab(CompanionTab.PERFORMANCE); selectPerformancePage(PerformancePage.TESTS) }
        h.calls.clear()
        h.run { triggerBenchmark("cpu", "start") }
        assertTrue(h.calls.isEmpty())
    }

    @Test fun onlyOneActionRunsAndProcessSampleUsesItsIdentity() = runCompanionTest {
        val h = harness()
        h.run { selectTab(CompanionTab.PROCESSES) }
        h.show()
        val first = CompletableDeferred<Unit>()
        h.api.duringAction = { first.await() }
        h.calls.clear()
        h.run { sampleProcess(TEST_PROCESS) }
        assertTrue(h.state.isSamplingProcess)
        h.run {
            sampleProcess(TEST_PROCESS)
            sendProcessAction(TEST_PROCESS, "quit")
            setMacPaused(true)
        }
        assertEquals(listOf("sample:42:123:2"), h.calls)
        first.complete(Unit)
        h.run()
        assertFalse(h.state.isSamplingProcess)
        assertNotNull(h.state.sampleResult)
        h.run { dismissSampleResult() }
        assertNull(h.state.sampleResult)
        val second = CompletableDeferred<Unit>()
        h.api.duringAction = { second.await() }
        h.calls.clear()
        h.run { sendProcessAction(TEST_PROCESS, "quit") }
        assertTrue(h.state.sendingAction)
        h.run { sampleProcess(TEST_PROCESS); setMacPaused(true) }
        assertEquals(listOf("process:42:123:quit"), h.calls)
        second.complete(Unit)
        h.run()
        assertFalse(h.state.sendingAction)
        assertEquals("Action complete", h.state.actionBanner)
        assertEquals(listOf("process:42:123:quit", "overview", "processes"), h.calls)
    }

    @Test fun benchmarksNeedFreshAllowedPanelAndActionsReportFailures() = runCompanionTest {
        val h = harness()
        h.run { selectTab(CompanionTab.PERFORMANCE); selectPerformancePage(PerformancePage.TESTS) }
        h.api.benchmarkReply = h.api.benchmarkReply.copy(controlsAllowed = false)
        h.show()
        h.calls.clear()
        h.run { triggerBenchmark("cpu", "start") }
        assertTrue(h.calls.isEmpty())
        h.api.benchmarkReply = h.api.benchmarkReply.copy(controlsAllowed = true)
        h.run { refreshNow() }
        h.calls.clear()
        h.run { triggerBenchmark("cpu", "start") }
        assertEquals(listOf("benchmark:cpu:start", "overview", "benchmarks"), h.calls)
        h.api.duringAction = { throw IOException("Test action failure") }
        h.run { setMacPaused(true) }
        assertEquals("Test action failure", h.state.actionBanner)
        assertFalse(h.state.sendingAction)
        h.run { dismissBanner() }
        assertNull(h.state.actionBanner)
    }
}
