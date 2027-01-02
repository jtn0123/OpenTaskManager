package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionHistoryPoint
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.ui.CompanionTab
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.ui.MonitorStatus
import com.jtn.opentaskmanager.ui.components.HistoryTimeline
import com.jtn.opentaskmanager.ui.components.OtmFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorUiTest {
    private val overview = CompanionOverview(controlsAllowed = true)
    private val app = CompanionProcess(pid = 451, name = "Editor", startTimeMs = 5000L)
    private val processes = CompanionProcessList(controlsAllowed = true, processes = listOf(app))

    @Test
    fun remoteControlsRequireAFreshOverviewAndPermission() {
        val initial = CompanionUiState()
        assertEquals(MonitorStatus.CONNECTING, initial.monitorStatus)
        val cached = initial.copy(overview = overview)
        assertEquals(MonitorStatus.CACHED, cached.monitorStatus)
        assertFalse(cached.canControl)
        val current = cached.copy(receivedOverview = true)
        assertEquals(MonitorStatus.LIVE, current.monitorStatus)
        assertTrue(current.canControl)
        assertFalse(current.copy(overview = overview.copy(controlsAllowed = false)).canControl)

        val paused = current.copy(overview = overview.copy(isPaused = true))
        assertEquals(MonitorStatus.PAUSED, paused.monitorStatus)
        assertTrue("The user can resume monitoring", paused.canControl)
        val offline = paused.copy(connectionError = ConnectionIssue.UNREACHABLE)
        assertEquals(MonitorStatus.OFFLINE, offline.monitorStatus)
        assertFalse(offline.canControl)
        assertEquals(MonitorStatus.CACHED, paused.copy(receivedOverview = false).monitorStatus)
    }

    @Test
    fun reachableMacWithoutReadingsIsDistinctFromAnOfflineMac() {
        val unavailable = CompanionUiState(connectionError = ConnectionIssue.NO_READINGS)
        assertEquals(MonitorStatus.UNAVAILABLE, unavailable.monitorStatus)
        val cached = unavailable.copy(overview = overview, receivedOverview = true)
        assertEquals(MonitorStatus.CACHED, cached.monitorStatus)
        assertFalse(cached.canControl)
        assertEquals(MonitorStatus.OFFLINE, cached.copy(connectionError = ConnectionIssue.UNREACHABLE).monitorStatus)
    }

    @Test
    fun reconnectingRequiresNewProcessAndTestResponsesBeforeActing() {
        val ready = CompanionUiState(
            overview = overview,
            receivedOverview = true,
            processes = processes,
            receivedProcesses = true,
            benchmarks = CompanionBenchmarkSummary(controlsAllowed = true),
            receivedBenchmarks = true,
        )
        assertTrue(ready.canActOn(app))
        assertTrue(ready.canRunTests)
        val reconnecting = ready.waitingForReadings()
        assertTrue(reconnecting.canControl)
        assertFalse(reconnecting.canActOn(app))
        assertFalse(reconnecting.canRunTests)
        val onlyProcesses = reconnecting.copy(receivedProcesses = true)
        assertTrue(onlyProcesses.canActOn(app))
        assertFalse(onlyProcesses.canRunTests)
        assertFalse(ready.copy(processesFailed = true).canActOn(app))
        assertFalse(ready.copy(benchmarksFailed = true).canRunTests)
        assertFalse(ready.copy(processes = processes.copy(controlsAllowed = false)).canActOn(app))
        assertFalse(ready.copy(benchmarks = CompanionBenchmarkSummary(controlsAllowed = false)).canRunTests)
        assertFalse(ready.copy(connectionError = ConnectionIssue.UNREACHABLE).canActOn(app))
        assertFalse(ready.copy(sendingAction = true).canRunTests)
        assertFalse(ready.copy(sendingAction = true).canActOn(app))
        assertFalse(ready.canActOn(app.copy(startTimeMs = 1L)))
        val protected = app.copy(pid = 1)
        assertFalse(ready.copy(processes = processes.copy(processes = listOf(protected))).canActOn(protected))
    }

    @Test
    fun historyDurationsUseMeaningfulUnits() {
        assertEquals("5s", OtmFormat.uptime(5.0))
        assertEquals("1h", OtmFormat.uptime(3600.0))
        assertEquals("1h 30m", OtmFormat.uptime(5400.0))
        assertEquals("7d", OtmFormat.uptime(7 * 86400.0))
    }

    @Test
    fun overviewAndProcessListUseExplicitCpuScales() {
        assertEquals("115%", OtmFormat.processCpu(115.0))
        assertEquals("6.4%", OtmFormat.systemCpuShare(115.0, 18))
        assertEquals("100%", OtmFormat.systemCpuShare(1800.0, 18))
        assertEquals("<0.1%", OtmFormat.systemCpuShare(0.1, 18))
        assertEquals("—", OtmFormat.systemCpuShare(115.0, 0))
        assertEquals("—", OtmFormat.systemCpuShare(Double.NaN, 18))
    }

    @Test
    fun inspectorFollowsReadingsButNeverFollowsAReusedPid() {
        val state = CompanionUiState(processes = processes)
        val refreshed = app.copy(displayName = "Editor Pro", cpuPercent = 85.0)
        fun lookup(vararg entries: CompanionProcess): CompanionProcess? =
            state.copy(processes = processes.copy(processes = entries.toList())).currentProcess(app)

        assertSame(refreshed, lookup(refreshed))
        assertNull(lookup(app.copy(pid = 452)))
        assertNull(lookup(app.copy(startTimeMs = 5001L)))
        assertNull(lookup(app.copy(startTimeMs = null)))
        assertNull(lookup(app.copy(name = "Another app")))
        assertNull(lookup())
    }

    @Test
    fun inspectorSelectionSurvivesStateUpdatesWithoutChangingItsIdentity() {
        val selected = CompanionUiState(
            activeTab = CompanionTab.PROCESSES,
            inspectedProcess = app,
            processes = processes,
        )
        val refreshed = app.copy(displayName = "Editor Pro", cpuPercent = 85.0)
        val updated = selected.waitingForReadings().copy(
            activeTab = CompanionTab.SETTINGS,
            processes = processes.copy(processes = listOf(refreshed)),
        )
        assertSame(app, updated.inspectedProcess)
        assertSame(refreshed, updated.currentProcess(updated.inspectedProcess!!))
        assertSame(app, updated.forFilter(null, "Editor", null).inspectedProcess)
        assertNull(CompanionUiState().inspectedProcess)
    }

    @Test
    fun missingInspectedProcessKeepsItsOriginalDetailsAndCannotBeControlled() {
        val selected = CompanionUiState(
            overview = overview,
            receivedOverview = true,
            inspectedProcess = app,
            processes = processes,
            receivedProcesses = true,
        )
        for (entries in listOf(emptyList(), listOf(app.copy(startTimeMs = 5001L)))) {
            val missing = selected.copy(processes = processes.copy(processes = entries))
            assertSame(app, missing.inspectedProcess)
            assertNull(missing.currentProcess(missing.inspectedProcess!!))
            assertFalse(missing.canActOn(missing.inspectedProcess))
        }
    }

    @Test
    fun oldResultsCannotMatchNewSortSearchOrSystemFilter() {
        val loaded = CompanionUiState(processes = processes, processesFailed = true)
        assertSame(loaded, loaded.forFilter("cpu", "", true))
        val filters = listOf(
            loaded.forFilter("memory", null, null),
            loaded.forFilter(null, "Editor", null),
            loaded.forFilter(null, null, false),
        )
        for (changed in filters) {
            assertFalse(loaded.sameFilterAs(changed))
            assertFalse(changed.processesFailed)
            assertNull(changed.processes)
        }
        val reset = filters.last().forFilter(null, "", true)
        assertTrue(loaded.sameFilterAs(reset))
    }

    @Test
    fun changingHistoryRangeClearsOldSamplesAndError() {
        val loaded = CompanionUiState(flightHistory = CompanionFlightHistory(), historyFailed = true)
        assertSame(loaded, loaded.forRange("1h"))
        val weekly = loaded.forRange("7d")
        assertEquals("7d", weekly.historyRange)
        assertFalse(weekly.historyFailed)
        assertNull(weekly.flightHistory)
    }

    @Test
    fun gapsAndMissingSeriesDoNotShiftChartTimestamps() {
        val timeline = HistoryTimeline(
            CompanionFlightHistory(
                bucketSeconds = 10.0,
                points = listOf(
                    CompanionHistoryPoint(86_000, cpu = 0.5, memory = 0.6),
                    CompanionHistoryPoint(1_000, cpu = 0.1, memory = 0.6),
                    CompanionHistoryPoint(11_000, cpu = null, memory = 0.7),
                    CompanionHistoryPoint(11_000, cpu = null, memory = 0.7),
                    CompanionHistoryPoint(21_000, cpu = 0.2, memory = 0.6),
                    CompanionHistoryPoint(46_000, cpu = 0.3, memory = Double.NaN),
                    CompanionHistoryPoint(101_000, cpu = 0.6, memory = 0.7),
                ),
            ),
        )
        // Exactly 2.5 buckets is contiguous. The 40-second gap breaks both lines.
        assertEquals(listOf(0..0, 2..3, 4..5), timeline.runs { it.cpu })
        assertEquals(listOf(0..2, 4..5), timeline.runs { it.memory })
        assertEquals(0.20f, timeline.position(2), 0.0001f)
        assertEquals(0.85f, timeline.position(4), 0.0001f)
        assertEquals(1_000L, timeline.timeAt(-0.3f))
        assertEquals(101_000L, timeline.timeAt(1.5f))
        assertEquals(3, timeline.closest(timeline.timeAt(0.5f)))
        assertEquals(4, timeline.closest(timeline.timeAt(0.8f)))
    }

    @Test
    fun emptyAndSingleSampleRangesHaveNoFabricatedLines() {
        val empty = HistoryTimeline(CompanionFlightHistory())
        assertTrue(empty.runs { it.cpu }.isEmpty())
        val single = HistoryTimeline(
            CompanionFlightHistory(points = listOf(CompanionHistoryPoint(2000, cpu = 0.4))),
        )
        assertEquals(listOf(0..0), single.runs { it.cpu })
        assertTrue(single.runs { it.memory }.isEmpty())
        assertEquals(0, single.closest(10_000))
        assertEquals(0f, single.position(0), 0f)
    }
}
