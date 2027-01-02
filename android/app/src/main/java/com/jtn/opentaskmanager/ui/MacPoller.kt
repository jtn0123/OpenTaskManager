package com.jtn.opentaskmanager.ui

import com.jtn.opentaskmanager.data.CompanionClient
import com.jtn.opentaskmanager.data.CompanionSettings
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.data.connectionIssue
import com.jtn.opentaskmanager.data.isSavedReading
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.Via
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MacPoller(
    private val store: CompanionSettings,
    private val route: MacRoute,
    private val api: (MacConnectionSettings, Via) -> CompanionClient,
    private val redrawWidget: suspend () -> Unit,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val connection: StateFlow<MacConnectionSettings?>,
    private val wireGuard: StateFlow<WireGuardSettings?>,
    private val _ui: MutableStateFlow<CompanionUiState>,
) {
    var foregrounded = false
        private set
    private var pollingJob: Job? = null
    private var processSearchJob: Job? = null
    private var historyJob: Job? = null
    private var lastHistoryFetchMs = 0L
    private var lastCachePersistMs = 0L

    fun onForegroundChanged(isForeground: Boolean) {
        foregrounded = isForeground
        if (isForeground) route.onAppShown() else route.onAppHidden()
    }

    fun resetCacheThrottle() {
        lastCachePersistMs = 0L
    }

    fun refreshNow() {
        route.retrySoon()
        restartPolling(showProgress = true)
    }

    fun restartPolling(showProgress: Boolean = false) {
        if (!foregrounded || connection.value?.isPaired != true) return
        stopPolling()
        if (showProgress) _ui.update { it.copy(isRefreshing = true) }
        startPolling()
    }

    fun updateProcessFilter(sort: String?, search: String?, includeSystem: Boolean?) {
        val before = _ui.value
        val after = before.forFilter(sort, search, includeSystem)
        if (before === after) return
        _ui.value = after
        processSearchJob?.cancel()
        processSearchJob = scope.launch {
            if (!search.isNullOrBlank()) delay(180L)
            fetchProcesses()
        }
    }

    fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            var tick = 0
            while (isActive && connection.value?.isPaired == true) {
                refreshActiveTab(forceSecondary = tick == 0)
                tick++
                delay(2_000L)
            }
        }
    }

    fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
        processSearchJob?.cancel()
        historyJob?.cancel()
        _ui.update { it.waitingForReadings() }
    }

    private suspend fun refreshActiveTab(forceSecondary: Boolean) {
        val ok = fetchOverview()
        if (ok) {
            when (_ui.value.activeTab) {
                CompanionTab.PERFORMANCE -> when (_ui.value.performancePage) {
                    PerformancePage.METRICS -> Unit
                    PerformancePage.TESTS -> fetchBenchmarks()
                    PerformancePage.HISTORY -> {
                        if (forceSecondary || clock() - lastHistoryFetchMs >= 30_000L) {
                            requestHistory()
                        }
                    }
                }
                CompanionTab.PROCESSES -> if (processSearchJob?.isActive != true) fetchProcesses()
                CompanionTab.SENSORS -> when (_ui.value.sensorPage) {
                    SensorPage.READINGS -> fetchSensors()
                    SensorPage.SYSTEM -> {
                        fetchSystem()
                        fetchDataSourceHealth()
                    }
                }
                CompanionTab.OVERVIEW, CompanionTab.SETTINGS -> Unit
            }
        }
        if (_ui.value.isRefreshing) _ui.update { it.copy(isRefreshing = false) }
    }

    private suspend fun fetchOverview(): Boolean {
        val conn = connection.value?.takeIf { it.isPaired } ?: return false
        val overview = try {
            val profile = wireGuard.filterNotNull().first()
            route.request(
                profile = profile.configText.takeIf { profile.enabled && profile.hasConfig },
                isCertificatePinned = conn.certSha256.isNotBlank(),
                isAllowed = { store.currentWireGuard() == profile && store.currentConnection() == conn },
            ) { via -> api(conn, via).overview() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val issue = connectionIssue(e)
            _ui.update { it.waitingForReadings().copy(connectionError = issue) }
            runCatching { store.saveCachedError(issue.message) }
            currentCoroutineContext().ensureActive()
            return false
        }

        val now = clock()
        val saved = overview.isSavedReading
        _ui.update {
            it.copy(
                overview = overview,
                receivedOverview = !saved,
                lastUpdatedMs = if (saved) it.lastUpdatedMs else now,
                connectionError = null,
            )
        }
        if (saved) return false
        // An error clears on the first fresh success, even inside the normal persist window.
        // Widget and local storage failures must not turn a live Mac into an offline one.
        runCatching {
            if (store.saveCachedOverview(overview, lastPersistMs = lastCachePersistMs, nowMs = now)) {
                lastCachePersistMs = now
                redrawWidget()
            }
        }
        currentCoroutineContext().ensureActive()
        return true
    }

    // A slow reply from the previous sort, search or time range must not replace the new results.
    private suspend fun fetchProcesses() {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        val state = _ui.value
        val list = loadPanel {
            api(conn, Via.DEFAULT).processes(
                sort = state.processSort,
                query = state.processSearch,
                includeSystem = state.includeSystemProcesses,
            )
        }
        _ui.update {
            if (!it.sameFilterAs(state)) it
            else it.copy(processes = list ?: it.processes, processesFailed = list == null, receivedProcesses = list != null)
        }
    }

    private suspend fun fetchSensors() {
        val conn = connection.value ?: return
        val sensors = loadPanel { api(conn, Via.DEFAULT).sensors() }
        _ui.update { it.copy(sensors = sensors ?: it.sensors, sensorsFailed = sensors == null) }
    }

    private suspend fun fetchSystem() {
        val conn = connection.value ?: return
        val info = loadPanel { api(conn, Via.DEFAULT).system() }
        _ui.update { it.copy(system = info ?: it.system, systemFailed = info == null) }
    }

    private suspend fun fetchBenchmarks() {
        val conn = connection.value ?: return
        val summary = loadPanel { api(conn, Via.DEFAULT).benchmarks() }
        _ui.update {
            it.copy(
                benchmarks = summary ?: it.benchmarks,
                benchmarksFailed = summary == null,
                receivedBenchmarks = summary != null,
            )
        }
    }

    fun requestHistory() {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        historyJob?.cancel()
        historyJob = scope.launch {
            val range = _ui.value.historyRange
            lastHistoryFetchMs = clock()
            val history = loadPanel { api(conn, Via.DEFAULT).history(range) }?.takeIf { it.range == range }
            _ui.update {
                if (it.historyRange != range) it
                else it.copy(flightHistory = history ?: it.flightHistory, historyFailed = history == null)
            }
        }
    }

    private suspend fun <T> loadPanel(load: suspend () -> T): T? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun fetchDataSourceHealth() {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        val health = loadPanel { api(conn, Via.DEFAULT).health() }
        _ui.update { it.copy(dataSourceHealth = health, healthFailed = health == null) }
    }
}
