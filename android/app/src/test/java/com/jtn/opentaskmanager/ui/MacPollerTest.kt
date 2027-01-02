package com.jtn.opentaskmanager.ui

import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.Via
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MacPollerTest : CompanionTest() {
    @Test fun lateProcessReplyAfterFilterChangeIsDropped() = runCompanionTest {
        val h = harness()
        val old = CompletableDeferred<Unit>()
        h.api.duringProcesses = { old.await() }
        h.run { selectTab(CompanionTab.PROCESSES) }
        h.show()
        h.api.duringProcesses = {}
        val expected = h.api.processReply.copy(processes = listOf(CompanionProcess(99, name = "New result")))
        h.api.processReply = expected
        h.run { updateProcessFilter(sort = "memory", search = "new", includeSystem = false) }
        h.advance(179)
        assertNull(h.state.processes)
        h.advance(1)
        assertEquals(expected, h.state.processes)
        old.complete(Unit)
        h.run()
        assertEquals(expected, h.state.processes)
        assertEquals(listOf(Triple("cpu", "", true), Triple("memory", "new", false)), h.api.filters)
    }

    @Test fun lateHistoryReplyAfterRangeChangeIsDropped() = runCompanionTest {
        val h = harness()
        var old: Continuation<Unit>? = null
        h.api.duringHistory = { range -> if (range == "1h") suspendCoroutine { old = it } }
        h.run { selectPerformancePage(PerformancePage.HISTORY); selectTab(CompanionTab.PERFORMANCE) }
        h.show()
        assertNotNull(old)
        h.run { selectHistoryRange("24h") }
        assertEquals("24h", h.state.flightHistory?.range)
        old!!.resume(Unit)
        h.run()
        assertEquals("24h", h.state.flightHistory?.range)
        assertFalse(h.state.historyFailed)
    }

    @Test fun failureSavesFriendlyTextAndNextReadingClearsIt() = runCompanionTest {
        val h = harness()
        h.show()
        assertEquals(1, h.store.writes)
        h.api.overviewError = IOException("raw transport detail")
        h.advance(2_000)
        assertEquals(ConnectionIssue.UNREACHABLE, h.state.connectionError)
        assertEquals(MonitorStatus.OFFLINE, h.state.monitorStatus)
        assertEquals(ConnectionIssue.UNREACHABLE.message, h.store.cached.lastError)
        assertFalse(h.state.canControl)
        h.api.overviewError = null
        h.advance(2_000)
        assertNull(h.state.connectionError)
        assertNull(h.store.cached.lastError)
        assertEquals(MonitorStatus.LIVE, h.state.monitorStatus)
        assertEquals(2, h.store.writes)
    }

    @Test fun savedServerReadingIsNeverLiveOrPersisted() = runCompanionTest {
        val h = harness()
        h.api.overviewReply = CompanionOverview(sampleAgeSeconds = 60.0, controlsAllowed = true)
        h.run { selectTab(CompanionTab.PROCESSES) }
        h.show()
        assertEquals(MonitorStatus.CACHED, h.state.monitorStatus)
        assertFalse(h.state.receivedOverview)
        assertFalse(h.state.canControl)
        assertEquals(0L, h.state.lastUpdatedMs)
        assertEquals(0, h.store.writes)
        assertEquals(listOf("overview"), h.calls)
    }

    @Test fun restoredCacheWaitsForFreshReading() = runCompanionTest {
        val cached = CompanionOverview(controlsAllowed = true)
        val h = harness(cached = CachedOverviewSnapshot(cached, 123))
        assertEquals(cached, h.state.overview)
        assertEquals(123L, h.state.lastUpdatedMs)
        assertEquals(MonitorStatus.CACHED, h.state.monitorStatus)
        assertFalse(h.state.canControl)
        h.show()
        assertEquals(MonitorStatus.LIVE, h.state.monitorStatus)
    }

    @Test fun pollingStartsOnceStopsInBackgroundRestartsAndStopsUnpaired() = runCompanionTest {
        val h = harness()
        h.show()
        h.show()
        assertEquals(listOf("overview"), h.calls)
        assertTrue(h.tunnel.owners[h.model] == true)
        h.advance(1_999)
        assertEquals(1, h.calls.size)
        h.advance(1)
        assertEquals(2, h.calls.size)
        h.run { onForegroundChanged(false) }
        assertFalse(h.state.receivedOverview)
        assertFalse(h.tunnel.owners.getValue(h.model))
        h.advance(10_000)
        assertEquals(2, h.calls.size)
        h.show()
        assertEquals(3, h.calls.size)
        h.store.connectionFlow.value = MacConnectionSettings()
        h.run()
        h.advance(10_000)
        assertEquals(3, h.calls.size)
        assertFalse(h.tunnel.owners.getValue(h.model))
        assertEquals(3, h.foregrounds)
    }

    @Test fun everyTabFetchesOnlyItsPanelsInOrder() = runCompanionTest {
        val h = harness()
        h.show()
        assertEquals(listOf("overview"), h.calls)
        fun expect(expected: List<String>, action: CompanionViewModel.() -> Unit) {
            h.calls.clear()
            h.run(action)
            assertEquals(expected, h.calls)
        }
        expect(listOf("overview")) { selectTab(CompanionTab.SETTINGS) }
        expect(listOf("overview")) { selectTab(CompanionTab.PERFORMANCE) }
        expect(listOf("overview", "benchmarks")) { selectPerformancePage(PerformancePage.TESTS) }
        expect(listOf("overview", "history:1h")) { selectPerformancePage(PerformancePage.HISTORY) }
        expect(listOf("overview", "processes")) { selectTab(CompanionTab.PROCESSES) }
        expect(listOf("overview", "sensors")) { selectTab(CompanionTab.SENSORS) }
        expect(listOf("overview", "system", "health")) { selectSensorPage(SensorPage.SYSTEM) }
        expect(listOf("overview")) { selectTab(CompanionTab.OVERVIEW) }
    }

    @Test fun historyRefreshesEveryThirtySecondsAndCacheWritesAreThrottled() = runCompanionTest {
        val h = harness()
        h.run { selectTab(CompanionTab.PERFORMANCE); selectPerformancePage(PerformancePage.HISTORY) }
        h.show()
        h.advance(29_999)
        assertEquals(1, h.calls.count { it.startsWith("history:") })
        assertEquals(1, h.store.writes)
        h.advance(1)
        assertEquals(2, h.calls.count { it.startsWith("history:") })
        assertEquals(2, h.store.writes)
        assertEquals(2, h.widgetDraws)
    }

    @Test fun storageAndWidgetFailuresKeepMacLive() = runCompanionTest {
        val h = harness()
        h.store.duringSave = { throw IOException("disk unavailable") }
        h.show()
        assertEquals(MonitorStatus.LIVE, h.state.monitorStatus)
        h.store.duringSave = {}
        h.redraw = { throw IOException("widget unavailable") }
        h.advance(2_000)
        assertEquals(MonitorStatus.LIVE, h.state.monitorStatus)
        assertNull(h.state.connectionError)
        h.advance(2_000)
        assertEquals(3, h.calls.count { it == "overview" })
    }

    @Test fun cancellationAfterCacheWritePreventsSecondaryFetch() = runCompanionTest {
        val h = harness()
        var write: Continuation<Unit>? = null
        h.store.duringSave = { suspendCoroutine { write = it } }
        h.run { selectTab(CompanionTab.SENSORS) }
        h.show()
        assertNotNull(write)
        h.run { onForegroundChanged(false) }
        write!!.resume(Unit)
        h.run()
        assertEquals(listOf("overview"), h.calls)
    }

    @Test fun cancellationAfterErrorWriteCannotFinishNewRefresh() = runCompanionTest {
        val h = harness()
        var write: Continuation<Unit>? = null
        h.api.overviewError = IOException("no answer")
        h.store.duringError = { suspendCoroutine { write = it } }
        h.show()
        assertNotNull(write)
        h.api.overviewError = null
        val next = CompletableDeferred<Unit>()
        h.api.duringOverview = { next.await() }
        h.run { refreshNow() }
        assertTrue(h.state.isRefreshing)
        write!!.resume(Unit)
        h.run()
        assertTrue(h.state.isRefreshing)
        next.complete(Unit)
        h.run()
        assertFalse(h.state.isRefreshing)
    }

    @Test fun tunnelStartRechecksCurrentConnectionAndProfile() = runCompanionTest {
        for (changeConnection in listOf(true, false)) {
            val h = harness()
            h.store.wireGuardFlow.value = TEST_PROFILE
            h.client(Via.DIRECT).overviewError = IOException("not direct")
            h.tunnel.beforeStart = {
                if (changeConnection) h.store.connectionRead = TEST_CONNECTION.copy(token = "changed-token")
                else h.store.profileRead = WireGuardSettings()
            }
            h.show()
            assertEquals(false, h.tunnel.startAllowed)
            assertFalse(h.tunnel.status.value.isUp)
            assertEquals(ConnectionIssue.UNREACHABLE, h.state.connectionError)
        }
    }

    @Test fun foregroundAndRetryResetRouteBackoffAndHiddenClearsVpnChoice() = runCompanionTest {
        val h = harness()
        h.store.wireGuardFlow.value = TEST_PROFILE
        h.client(Via.DIRECT).overviewError = IOException("not direct")
        h.tunnel.startFailure = IOException("test start failure")
        h.show()
        assertEquals(1, h.tunnel.starts)
        h.advance(2_000)
        assertEquals(1, h.tunnel.starts)
        h.run { onForegroundChanged(false) }
        h.show()
        assertEquals(2, h.tunnel.starts)
        h.run { refreshNow() }
        assertEquals(3, h.tunnel.starts)
        h.run { onForegroundChanged(false); useWireGuard(overOtherVpn = true) }
        h.network = h.network.copy(otherVpn = true)
        h.run { onForegroundChanged(false) }
        h.show()
        assertEquals(3, h.tunnel.starts)
        h.run { useWireGuard(overOtherVpn = true) }
        assertEquals(4, h.tunnel.starts)
    }
}
