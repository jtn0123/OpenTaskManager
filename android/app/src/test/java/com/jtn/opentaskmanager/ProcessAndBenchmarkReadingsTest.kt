package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.CompanionBenchmarkResult
import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.ui.components.currentFailure
import com.jtn.opentaskmanager.ui.components.diskMeterFraction
import com.jtn.opentaskmanager.ui.components.diskRateText
import com.jtn.opentaskmanager.ui.components.mayBeTruncated
import com.jtn.opentaskmanager.ui.components.memoryKindText
import com.jtn.opentaskmanager.ui.components.missingProcessText
import com.jtn.opentaskmanager.ui.components.rowCountText
import com.jtn.opentaskmanager.ui.components.threadCountText
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessAndBenchmarkReadingsTest {
    private val process = CompanionProcess(pid = 20, name = "Worker")
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun restrictedProcessesDoNotTurnUnknownDiskAndThreadsIntoZeros() {
        val restricted = process.copy(isRestricted = true)
        assertEquals("—", restricted.diskRateText(0.0))
        assertEquals("—", restricted.threadCountText())
        assertEquals("Resident memory", restricted.memoryKindText())
        assertEquals(0f, restricted.copy(diskReadBytesPerSec = 2000.0).diskMeterFraction(4000.0), 0f)
        assertEquals("12", restricted.copy(threadCount = 12).threadCountText())
    }

    @Test
    fun unrestrictedMeasuredZerosAndFootprintsKeepExistingWording() {
        assertEquals("0 B/s", process.diskRateText(0.0))
        assertEquals("0", process.threadCountText())
        assertEquals("Memory footprint", process.memoryKindText())
        assertEquals(0.5f, process.copy(diskReadBytesPerSec = 2000.0).diskMeterFraction(4000.0), 0f)
    }

    @Test
    fun truncatedFilteredRowsShowTheMatchingCount() {
        val list = CompanionProcessList(totalCount = 600, matchCount = 500, processes = List(400) { process })
        assertEquals("400 of 500 matching", list.rowCountText(filtered = true))
        assertEquals("400 of 500 matching", list.rowCountText(filtered = false))
        assertTrue(list.mayBeTruncated)
        assertEquals("This process is not in the rows shown. Showing its last readings.", missingProcessText(list.mayBeTruncated))
    }

    @Test
    fun fullMatchingListAndLegacyUncappedRepliesKeepExistingWording() {
        val list = CompanionProcessList(totalCount = 20, matchCount = 1, processes = listOf(process))
        assertEquals("1 shown", list.rowCountText(filtered = true))
        assertEquals("1 of 20", list.rowCountText(filtered = false))
        assertFalse(list.mayBeTruncated)
        assertEquals("1 shown", list.copy(matchCount = null).rowCountText(filtered = true))
        assertTrue(missingProcessText(false).contains("no longer in the current list"))
    }

    @Test
    fun legacyRepliesAtTheLimitMakeUncertainTruncationExplicit() {
        val list = CompanionProcessList(totalCount = 600, processes = List(400) { process })
        assertEquals("400 shown · more may match", list.rowCountText(filtered = true))
        assertEquals("400 of 600 · limit reached", list.rowCountText(filtered = false))
        assertTrue(list.mayBeTruncated)
        assertFalse(list.copy(matchCount = 400).mayBeTruncated)
    }

    @Test
    fun processApiRequestsFourHundredRowsAndReadsTheMatchingCount() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val rows = (1..400).joinToString(",") { """{"pid":$it,"name":"Worker $it"}""" }
            server.enqueue(MockResponse(body = """{"totalCount":600,"matchCount":550,"processes":[$rows]}"""))
            val api = CompanionApi(server.url("/").toString(), "sample", OkHttpClient())
            val response = api.processes(sort = "name", query = "Worker", includeSystem = false)
            val request = server.takeRequest()
            assertEquals("400", request.url.queryParameter("limit"))
            assertEquals("Worker", request.url.queryParameter("q"))
            assertEquals("false", request.url.queryParameter("includeSystem"))
            assertEquals(400, response.processes.size)
            assertEquals(550, response.matchCount)
            assertEquals(400, response.processes.last().pid)
            assertEquals(400, response.processes.map { it.pid }.toSet().size)
        } finally {
            server.close()
        }
    }

    @Test
    fun newerBenchmarkSuccessWinsOnlyOverOlderFailuresOfTheSameKind() {
        val summary = CompanionBenchmarkSummary(
            results = listOf(
                CompanionBenchmarkResult("disk", 200L, "Done", "Complete"),
                CompanionBenchmarkResult("network", 400L, "Done", "Complete"),
            ),
            failures = mapOf("disk" to "Failed disk", "network" to "Failed network"),
            failureTimestampsMs = mapOf("disk" to 100L, "network" to 500L),
        )
        assertNull(summary.currentFailure("disk"))
        assertEquals("Failed network", summary.currentFailure("network"))
        assertEquals("Failed disk", summary.copy(failureTimestampsMs = mapOf("disk" to 200L)).currentFailure("disk"))
        assertEquals("Failed disk", summary.copy(results = emptyList()).currentFailure("disk"))
    }

    @Test
    fun legacyBenchmarkFailuresKeepTheirPriorityWhenAgeIsUnknown() {
        val summary = json.decodeFromString<CompanionBenchmarkSummary>(
            """{"results":[{"kind":"disk","timestampMs":200,"headline":"Done","detail":"Complete"}],"failures":{"disk":"Failed"}}""",
        )
        assertEquals("Failed", summary.currentFailure("disk"))
        assertNull(summary.currentFailure("network"))
    }

    @Test
    fun newOptionalFieldsDecodeWithoutBreakingOlderResponses() {
        val legacy = json.decodeFromString<CompanionOverview>("{}")
        assertNull(legacy.sampleAgeSeconds)
        assertTrue(legacy.cpu.tierForCPU.isEmpty())
        assertNull(json.decodeFromString<CompanionProcessList>("{}").matchCount)
        val current = json.decodeFromString<CompanionOverview>(
            """{"sampleAgeSeconds":12.5,"cpu":{"usage":0.1,"user":0.1,"system":0.0,"tierForCPU":[1,0]}}""",
        )
        assertEquals(12.5, current.sampleAgeSeconds!!, 0.0)
        assertEquals(listOf(1, 0), current.cpu.tierForCPU)
        val benchmark = json.decodeFromString<CompanionBenchmarkSummary>(
            """{"failures":{"network":"Failed"},"failureTimestampsMs":{"network":100}}""",
        )
        assertEquals(100L, benchmark.failureTimestampsMs["network"])
    }
}
