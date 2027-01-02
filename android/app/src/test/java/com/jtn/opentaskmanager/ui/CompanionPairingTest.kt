package com.jtn.opentaskmanager.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.ThemeMode
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal val TEST_PAIRING_LINK = "https://192.0.2.1:8847/?t=test-token&ca=${"a".repeat(64)}"

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionPairingTest : CompanionTest() {
    @Test fun pairingSuccessClearsInspectorAndSharedText() = runCompanionTest {
        val h = harness(paired = false)
        h.run {
            inspectProcess(TEST_PROCESS)
            handleIncomingShareText("  $TEST_PAIRING_LINK  ")
            selectTab(CompanionTab.SETTINGS)
        }
        assertNotNull(h.state.inspectedProcess)
        assertEquals(TEST_PAIRING_LINK, h.state.sharedPairingText)
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertTrue(h.store.connectionFlow.value.isPaired)
        assertEquals("a".repeat(64), h.store.connectionFlow.value.certSha256)
        assertTrue(h.store.connectionFlow.value.controlsAllowed)
        assertFalse(h.state.isConnecting)
        assertNull(h.state.pairingError)
        assertNull(h.state.inspectedProcess)
        assertNull(h.state.sharedPairingText)
        assertEquals(CompanionTab.OVERVIEW, h.state.activeTab)
        assertEquals("Paired with Test Mac", h.state.actionBanner)
        assertTrue(h.schedules.last().second)
    }

    @Test fun certificateNeedsTrustThenConfirmationPairsWithoutAnotherProbe() = runCompanionTest {
        val h = harness(paired = false)
        h.run { pairManually("192.0.2.1", "8847", "test-token") }
        assertFalse(h.store.connectionFlow.value.isPaired)
        assertNotNull(h.state.pendingTrust)
        assertFalse(h.state.isConnecting)
        assertEquals(0, h.pings)
        h.run { confirmPendingCertTrust() }
        assertNull(h.state.pendingTrust)
        assertTrue(h.store.connectionFlow.value.isPaired)
        assertEquals(1, h.probes)
        assertEquals(1, h.pings)
    }

    @Test fun dismissingCertificateTrustLeavesMacUnpaired() = runCompanionTest {
        val h = harness(paired = false)
        h.run { pairManually("192.0.2.1", "8847", "test-token") }
        assertNotNull(h.state.pendingTrust)
        h.run { dismissPendingCertTrust(); confirmPendingCertTrust() }
        assertNull(h.state.pendingTrust)
        assertFalse(h.store.connectionFlow.value.isPaired)
        assertEquals(0, h.pings)
    }

    @Test fun refusedKeyShowsPairingErrorWithoutSaving() = runCompanionTest {
        val h = harness(paired = false)
        val refused = KeyRefusedException()
        h.ping = { throw refused }
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertEquals(refused.message, h.state.pairingError)
        assertFalse(h.store.connectionFlow.value.isPaired)
        assertFalse(h.state.isConnecting)
    }

    @Test fun mismatchedCertificateNeverSendsToken() = runCompanionTest {
        val h = harness(paired = false)
        val probe = h.probe
        h.probe = { probe(it).copy(sha256Hex = "b".repeat(64)) }
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertTrue(h.state.pairingError.orEmpty().contains("certificate", ignoreCase = true))
        assertEquals(0, h.pings)
        assertFalse(h.store.connectionFlow.value.isPaired)
    }

    @Test fun unreachableAndTlsErrorsHaveFriendlyPairingMessages() = runCompanionTest {
        val h = harness(paired = false)
        h.probe = { throw IOException("raw network error") }
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertEquals("Couldn’t connect. Check that your Mac is awake and reachable over Wi-Fi or VPN.", h.state.pairingError)
        h.probe = { throw SSLHandshakeException("raw certificate error") }
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertEquals("Couldn’t verify the certificate. Check the link in Settings → Phone on your Mac.", h.state.pairingError)
        assertFalse(h.store.connectionFlow.value.isPaired)
        assertFalse(h.state.isConnecting)
    }

    @Test fun secondTapWhileConnectingIsIgnored() = runCompanionTest {
        val h = harness(paired = false)
        val ready = CompletableDeferred<Unit>()
        val probe = h.probe
        h.probe = { ready.await(); probe(it) }
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertTrue(h.state.isConnecting)
        h.run { pairWithRawLink(TEST_PAIRING_LINK) }
        assertEquals(1, h.probes)
        ready.complete(Unit)
        h.run()
        assertEquals(1, h.pings)
        assertTrue(h.store.connectionFlow.value.isPaired)
    }

    @Test fun invalidPairingInputNeverStartsConnecting() = runCompanionTest {
        val h = harness(paired = false)
        h.run { pairWithRawLink("http://192.0.2.1/?t=token") }
        assertNotNull(h.state.pairingError)
        h.run { clearPairingError() }
        assertNull(h.state.pairingError)
        h.run { pairManually("192.0.2.1", "invalid", "token") }
        assertNotNull(h.state.pairingError)
        assertFalse(h.state.isConnecting)
        assertEquals(0, h.probes)
    }

    @Test fun disconnectClearsStateStoreAndScheduleAndStopsPolling() = runCompanionTest {
        val h = harness()
        h.run { selectTab(CompanionTab.PROCESSES) }
        h.show()
        h.run { inspectProcess(TEST_PROCESS); handleIncomingShareText(TEST_PAIRING_LINK) }
        val action = CompletableDeferred<Unit>()
        h.api.duringAction = { action.await() }
        h.run { setMacPaused(true) }
        h.run { disconnect() }
        assertEquals(CompanionUiState(), h.state)
        assertFalse(h.store.connectionFlow.value.isPaired)
        assertEquals(1, h.store.disconnects)
        assertFalse(h.schedules.last().second)
        assertFalse(h.tunnel.owners.getValue(h.model))
        val calls = h.calls.size
        h.advance(10_000)
        assertEquals(calls, h.calls.size)
        assertEquals(2, h.widgetDraws)
    }

    @Test fun failedTunnelStopAbandonsDisconnectWithMessage() = runCompanionTest {
        val h = harness()
        h.show()
        h.tunnel.stopFailure = IOException("Test tunnel cannot stop")
        val connection = h.store.connectionFlow.value
        h.run { disconnect() }
        assertEquals(connection, h.store.connectionFlow.value)
        assertEquals(0, h.store.disconnects)
        assertEquals("Test tunnel cannot stop", h.state.actionBanner)
        assertTrue(h.schedules.last().second)
        assertNotNull(h.state.overview)
    }

    @Test fun clearingViewModelReleasesTunnelAndCancelsPolling() = runCompanionTest {
        val h = harness()
        h.show()
        assertTrue(h.tunnel.owners.getValue(h.model))
        h.models.clear()
        assertFalse(h.tunnel.owners.getValue(h.model))
        h.advance(10_000)
        assertEquals(listOf("overview"), h.calls)
    }

    @Test fun settingsAndUpdaterRemainTheInjectedInstances() = runCompanionTest {
        val h = harness()
        assertSame(h.updateState, h.model.updates)
        assertSame(h.updater, h.model.updateActions)
        val alerts = h.store.alertsFlow.value.copy(backgroundChecksEnabled = true)
        h.run { saveAlerts(alerts); saveTheme(ThemeMode.DARK) }
        assertEquals(alerts, h.model.alerts.value)
        assertEquals(alerts to true, h.schedules.last())
        assertEquals(ThemeMode.DARK, h.model.theme.value)
    }

    @Test fun anotherProviderForSameOwnerRetainsViewModelAndUiState() = runCompanionTest {
        val h = harness()
        h.run { inspectProcess(TEST_PROCESS); handleIncomingShareText(TEST_PAIRING_LINK) }
        val factory = viewModelFactory {
            initializer<CompanionViewModel> { error("Retained model must not be recreated") }
        }
        val first = ViewModelProvider.create(h.models, factory)["companion", CompanionViewModel::class]
        val afterRotation = ViewModelProvider.create(h.models, factory)["companion", CompanionViewModel::class]
        assertSame(h.model, first)
        assertSame(first, afterRotation)
        assertEquals(TEST_PROCESS, afterRotation.ui.value.inspectedProcess)
        assertEquals(TEST_PAIRING_LINK, afterRotation.ui.value.sharedPairingText)
    }
}
