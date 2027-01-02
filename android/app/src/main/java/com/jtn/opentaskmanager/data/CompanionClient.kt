package com.jtn.opentaskmanager.data

/** The foreground companion's requests, using the same models as the HTTP client. */
interface CompanionClient {
    suspend fun overview(): CompanionOverview
    suspend fun processes(
        sort: String = "cpu",
        query: String = "",
        includeSystem: Boolean = true,
        limit: Int = PROCESS_REQUEST_LIMIT,
    ): CompanionProcessList
    suspend fun sensors(): CompanionSensorList
    suspend fun system(): CompanionSystemSummary
    suspend fun benchmarks(): CompanionBenchmarkSummary
    suspend fun history(range: String = "1h"): CompanionFlightHistory
    suspend fun health(): CompanionDataSourceHealth
    suspend fun setPaused(paused: Boolean): CompanionActionResponse
    suspend fun processAction(pid: Int, startTimeMs: Long?, action: String): CompanionActionResponse
    suspend fun sampleProcess(pid: Int, startTimeMs: Long?, durationSeconds: Int = 2): CompanionSampleProcessResponse
    suspend fun benchmarkAction(kind: String, action: String): CompanionActionResponse
}
