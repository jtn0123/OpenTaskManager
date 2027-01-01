package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.CompanionCPUTier
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionHealth
import com.jtn.opentaskmanager.data.incomingPairingShare
import com.jtn.opentaskmanager.data.isCachedReadingStale
import com.jtn.opentaskmanager.data.isSavedReading
import com.jtn.opentaskmanager.data.shouldPersistOverview
import com.jtn.opentaskmanager.hub.HubLevel
import com.jtn.opentaskmanager.hub.computeHubStatus
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.MonitorStatus
import com.jtn.opentaskmanager.ui.components.coreUsageGroups
import com.jtn.opentaskmanager.widget.WidgetReadingStatus
import com.jtn.opentaskmanager.widget.savedReadingAge
import com.jtn.opentaskmanager.widget.widgetReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingReliabilityTest {
    private val fast = CompanionCPUTier(0, "Performance", 6, 6)
    private val slow = CompanionCPUTier(1, "Efficiency", 4, 4)
    private val now = 10_000_000L

    @Test
    fun explicitCpuMappingGroupsFastestFirstWithoutReassigningCpuNumbers() {
        val groups = coreUsageGroups(10, listOf(slow, fast), List(4) { 1 } + List(6) { 0 })
        assertEquals(listOf(0, 1), groups.map { it.tier?.level })
        assertEquals((4..9).toList(), groups[0].cpuIndices)
        assertEquals((0..3).toList(), groups[1].cpuIndices)
    }

    @Test
    fun olderMacsAndWrongLengthMapsUseSlowestFirstNumbering() {
        val expected = coreUsageGroups(10, listOf(fast, slow), List(4) { 1 } + List(6) { 0 })
        assertEquals(expected, coreUsageGroups(10, listOf(fast, slow), emptyList()))
        assertEquals(expected, coreUsageGroups(10, listOf(fast, slow), listOf(0, 1)))
    }

    @Test
    fun threeCpuTiersAreGroupedWithThreeDistinctLevels() {
        val middle = fast.copy(level = 1, name = "Performance", logicalCPUs = 3)
        val slower = slow.copy(level = 2, logicalCPUs = 2)
        val fastest = fast.copy(logicalCPUs = 1)
        val groups = coreUsageGroups(6, listOf(middle, slower, fastest), emptyList())
        assertEquals(listOf(listOf(5), listOf(2, 3, 4), listOf(0, 1)), groups.map { it.cpuIndices })
        assertEquals(listOf(0, 1, 2), groups.map { it.tier?.level })
    }

    @Test
    fun explicitMappingWinsOverTierCountsAndCanBeInterleaved() {
        val groups = coreUsageGroups(4, listOf(fast, slow), listOf(1, 0, 1, 0))
        assertEquals(listOf(1, 3), groups[0].cpuIndices)
        assertEquals(listOf(0, 2), groups[1].cpuIndices)
    }

    @Test
    fun inconsistentCpuTopologyUsesOneNeutralGroup() {
        for (tiers in listOf(emptyList(), listOf(fast), listOf(fast, fast), listOf(fast, slow.copy(logicalCPUs = -1)))) {
            val groups = coreUsageGroups(10, tiers, emptyList())
            assertEquals(1, groups.size)
            assertNull(groups.single().tier)
            assertEquals((0..9).toList(), groups.single().cpuIndices)
        }
        assertTrue(coreUsageGroups(0, emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun cacheStalenessIsSharedByHubAndWidgetAtNinetyMinutes() {
        val threshold = 90 * 60 * 1000L
        val cached = CachedOverviewSnapshot(CompanionOverview(), now - threshold)
        assertFalse(isCachedReadingStale(cached.fetchedAtMs, now))
        assertTrue(isCachedReadingStale(cached.fetchedAtMs, now + 1))
        assertEquals(WidgetReadingStatus.EASY, widgetReadingStatus(cached, now))
        assertEquals(WidgetReadingStatus.SAVED, widgetReadingStatus(cached, now + 1))
        assertEquals(HubLevel.UNKNOWN, computeHubStatus(true, cached, now + 1).level)
        assertTrue(isCachedReadingStale(0L, now))
    }

    @Test
    fun oldPausedAndUnhealthyReadingsAlsoShowSavedWithAge() {
        val variants = listOf(
            CompanionOverview(isPaused = true),
            CompanionOverview(health = CompanionHealth("warning", "Busy")),
            CompanionOverview(health = CompanionHealth("problem", "Strain")),
        )
        for (overview in variants) {
            assertEquals(WidgetReadingStatus.SAVED, widgetReadingStatus(CachedOverviewSnapshot(overview, 1000), now))
        }
        assertEquals("Saved 2h 46m ago", savedReadingAge(1000, now))
        assertEquals("Saved reading · age unknown", savedReadingAge(0, now))
    }

    @Test
    fun sampleAgeUsesOnlyTheMacAgeAndStrictThreshold() {
        val fresh = CompanionOverview(timestampMs = 1L, intervalSeconds = 1.0, sampleAgeSeconds = 10.0)
        assertFalse(fresh.isSavedReading)
        assertTrue(fresh.copy(sampleAgeSeconds = 10.01).isSavedReading)
        assertFalse(fresh.copy(intervalSeconds = 4.0, sampleAgeSeconds = 20.0).isSavedReading)
        assertTrue(fresh.copy(intervalSeconds = 4.0, sampleAgeSeconds = 20.01).isSavedReading)
        assertFalse(fresh.copy(timestampMs = Long.MAX_VALUE).isSavedReading)
    }

    @Test
    fun missingAgeAndPausedSnapshotsRemainCompatibleWithOlderMacs() {
        assertFalse(CompanionOverview(timestampMs = 1).isSavedReading)
        assertFalse(CompanionOverview(isPaused = true, sampleAgeSeconds = 10000.0).isSavedReading)
        assertTrue(CompanionOverview(sampleAgeSeconds = Double.NaN).isSavedReading)
        assertTrue(CompanionOverview(intervalSeconds = Double.NaN, sampleAgeSeconds = 11.0).isSavedReading)
    }

    @Test
    fun staleReceivedOverviewCannotEnableLiveControls() {
        val stale = CompanionOverview(controlsAllowed = true, sampleAgeSeconds = 3600.0)
        val ui = CompanionUiState(overview = stale, receivedOverview = true)
        assertEquals(MonitorStatus.CACHED, ui.monitorStatus)
        assertFalse(ui.canControl)
    }

    @Test
    fun recoveryBypassesCacheThrottleBeforeThirtySeconds() {
        assertFalse(shouldPersistOverview(now + 12000, now, hasCachedError = false))
        assertTrue(shouldPersistOverview(now + 12000, now, hasCachedError = true))
        assertFalse(shouldPersistOverview(now + 29999, now, hasCachedError = false))
        assertTrue(shouldPersistOverview(now + 30000, now, hasCachedError = false))
    }

    @Test
    fun launchShareIsConsumedOnceAndRestorationNeverReplaysIt() {
        val action = "android.intent.action.SEND"
        val link = "https://example.test/?t=sample"
        assertEquals(link, incomingPairingShare(false, action, "text/plain", " $link "))
        assertNull(incomingPairingShare(true, action, "text/plain", link))
        assertNull(incomingPairingShare(false, "android.intent.action.MAIN", null, null))
        assertNull(incomingPairingShare(false, action, "image/png", link))
        assertNull(incomingPairingShare(false, action, "text/plain", "  "))
    }
}
