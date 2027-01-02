package com.jtn.opentaskmanager.ui

import com.jtn.opentaskmanager.data.CertificateProbe
import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionDataSourceHealth
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.data.CompanionSampleProcessResponse
import com.jtn.opentaskmanager.data.CompanionSensorList
import com.jtn.opentaskmanager.data.CompanionSystemSummary
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.PairingLink
import com.jtn.opentaskmanager.data.isSavedReading

enum class CompanionTab(val label: String) {
    OVERVIEW("Overview"),
    PERFORMANCE("Performance"),
    PROCESSES("Processes"),
    SENSORS("Sensors"),
    SETTINGS("Settings"),
}

enum class PerformancePage(val label: String) {
    METRICS("Metrics"), HISTORY("History"), TESTS("Tests"),
}

enum class SensorPage(val label: String) {
    READINGS("Readings"), SYSTEM("System"),
}

enum class Metric(val label: String) {
    CPU("CPU"), MEMORY("Memory"), GPU("GPU"), POWER("Power"), DISK("Disk"), NETWORK("Network"),
}

enum class MonitorStatus(val label: String) {
    CONNECTING("Connecting"),
    CACHED("Saved"),
    OFFLINE("Offline"),
    UNAVAILABLE("No data"),
    PAUSED("Paused"),
    LIVE("Live"),
}

data class PendingCertTrust(
    val link: PairingLink,
    val probe: CertificateProbe,
)

data class CompanionUiState(
    val activeTab: CompanionTab = CompanionTab.OVERVIEW,
    val performancePage: PerformancePage = PerformancePage.METRICS,
    val requestedMetric: Metric? = null,
    val sensorPage: SensorPage = SensorPage.READINGS,
    val overview: CompanionOverview? = null,
    val receivedOverview: Boolean = false,
    val receivedProcesses: Boolean = false,
    val receivedBenchmarks: Boolean = false,
    val sendingAction: Boolean = false,
    val processesFailed: Boolean = false,
    val sensorsFailed: Boolean = false,
    val systemFailed: Boolean = false,
    val healthFailed: Boolean = false,
    val benchmarksFailed: Boolean = false,
    val historyFailed: Boolean = false,
    val processes: CompanionProcessList? = null,
    val sensors: CompanionSensorList? = null,
    val system: CompanionSystemSummary? = null,
    val benchmarks: CompanionBenchmarkSummary? = null,
    val flightHistory: CompanionFlightHistory? = null,
    val historyRange: String = "1h",
    val dataSourceHealth: CompanionDataSourceHealth? = null,
    val processSort: String = "cpu",
    val processSearch: String = "",
    val includeSystemProcesses: Boolean = true,
    val isConnecting: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val connectionError: ConnectionIssue? = null,
    val pairingError: String? = null,
    val pendingTrust: PendingCertTrust? = null,
    val actionBanner: String? = null,
    val sampleResult: CompanionSampleProcessResponse? = null,
    val inspectedProcess: CompanionProcess? = null,
    val isSamplingProcess: Boolean = false,
    val sharedPairingText: String? = null,
    /** A WireGuard profile was just imported, so ask for the VPN permission while the phone is at hand. */
    val asksVpnPermission: Boolean = false,
) {
    val monitorStatus: MonitorStatus get() = when {
        connectionError == ConnectionIssue.UNREACHABLE -> MonitorStatus.OFFLINE
        connectionError != null -> if (overview == null) MonitorStatus.UNAVAILABLE else MonitorStatus.CACHED
        overview == null -> MonitorStatus.CONNECTING
        !receivedOverview || overview.isSavedReading -> MonitorStatus.CACHED
        overview.isPaused -> MonitorStatus.PAUSED
        else -> MonitorStatus.LIVE
    }

    val controlsAllowed: Boolean? get() = overview?.takeUnless { it.isSavedReading }?.controlsAllowed?.takeIf {
        receivedOverview && connectionError == null
    }

    val canControl: Boolean get() = controlsAllowed == true

    val canRunTests: Boolean get() =
        canControl && !sendingAction && receivedBenchmarks && !benchmarksFailed && benchmarks?.controlsAllowed == true

    fun canActOn(process: CompanionProcess): Boolean =
        canControl && !sendingAction && !isSamplingProcess && receivedProcesses && !processesFailed &&
            processes?.controlsAllowed == true && process.pid > 1 && currentProcess(process) != null

    fun waitingForReadings(): CompanionUiState = copy(
        receivedProcesses = false,
        receivedBenchmarks = false,
        isRefreshing = false,
    )

    fun forFilter(sort: String?, search: String?, includeSystem: Boolean?): CompanionUiState {
        val next = copy(
            processSort = sort ?: processSort,
            processSearch = search ?: processSearch,
            includeSystemProcesses = includeSystem ?: includeSystemProcesses,
        )
        return if (sameFilterAs(next)) this else next.copy(processes = null, processesFailed = false, receivedProcesses = false)
    }

    fun sameFilterAs(other: CompanionUiState): Boolean =
        processSort == other.processSort && processSearch == other.processSearch &&
            includeSystemProcesses == other.includeSystemProcesses

    // A PID can be reused. Never retarget an open inspector or confirmation to a new process.
    fun currentProcess(original: CompanionProcess): CompanionProcess? = processes?.processes?.find {
        it.pid == original.pid && it.startTimeMs == original.startTimeMs && it.name == original.name
    }

    fun forRange(range: String): CompanionUiState =
        if (historyRange == range) this else copy(historyRange = range, flightHistory = null, historyFailed = false)
}
