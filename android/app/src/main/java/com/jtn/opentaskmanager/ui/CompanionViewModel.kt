package com.jtn.opentaskmanager.ui

import android.app.Application
import android.content.Intent
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jtn.opentaskmanager.alerts.HealthCheckWorker
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CertificateProbe
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionDataSourceHealth
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.data.CompanionSampleProcessResponse
import com.jtn.opentaskmanager.data.CompanionSensorList
import com.jtn.opentaskmanager.data.CompanionSystemSummary
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.PairOutcome
import com.jtn.opentaskmanager.data.PairingLink
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.WireGuardTunnelManager
import com.jtn.opentaskmanager.widget.MacHealthWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CompanionTab(val label: String) {
    OVERVIEW("Overview"),
    PERFORMANCE("Performance"),
    PROCESSES("Processes"),
    SENSORS("Sensors"),
    SETTINGS("Settings"),
}

data class PendingCertTrust(
    val link: PairingLink,
    val probe: CertificateProbe,
)

data class CompanionUiState(
    val activeTab: CompanionTab = CompanionTab.OVERVIEW,
    val overview: CompanionOverview? = null,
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
    val connectionError: String? = null,
    val pairingError: String? = null,
    val pendingTrust: PendingCertTrust? = null,
    val actionBanner: String? = null,
    val sampleResult: CompanionSampleProcessResponse? = null,
    val isSamplingProcess: Boolean = false,
    val sharedPairingText: String? = null,
)

class CompanionViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SettingsStore(application)
    private val pairingService = PairingService()
    private val tunnelManager = WireGuardTunnelManager(application)

    val connection: StateFlow<MacConnectionSettings> = store.connectionFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MacConnectionSettings())
    val alerts: StateFlow<AlertSettings> = store.alertsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AlertSettings())
    val wireGuard: StateFlow<WireGuardSettings> = store.wireGuardFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, WireGuardSettings())
    val theme: StateFlow<ThemeMode> = store.themeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val tunnelStatus: StateFlow<TunnelRuntimeStatus> = tunnelManager.status

    private val _ui = MutableStateFlow(CompanionUiState())
    val ui: StateFlow<CompanionUiState> = _ui.asStateFlow()

    private var pollingJob: Job? = null
    private var processSearchJob: Job? = null
    private var foregrounded = false
    private var lastCachePersistMs = 0L

    init {
        viewModelScope.launch {
            val cached = store.currentCachedOverview()
            if (cached.overview != null) {
                _ui.update { it.copy(overview = cached.overview, lastUpdatedMs = cached.fetchedAtMs) }
            }
        }
        viewModelScope.launch {
            combine(store.connectionFlow, store.alertsFlow) { conn, alertSettings -> conn to alertSettings }
                .collect { (conn, alertSettings) ->
                    HealthCheckWorker.syncSchedule(getApplication(), alertSettings, conn.isPaired)
                }
        }
        viewModelScope.launch {
            connection.collect { conn ->
                if (conn.isPaired && foregrounded) {
                    startPolling()
                } else if (!conn.isPaired) {
                    stopPolling()
                }
            }
        }
    }

    fun onForegroundChanged(isForeground: Boolean) {
        foregrounded = isForeground
        if (isForeground && connection.value.isPaired) {
            startPolling()
        } else {
            stopPolling()
        }
    }

    fun selectTab(tab: CompanionTab) {
        _ui.update { it.copy(activeTab = tab) }
        if (connection.value.isPaired) {
            viewModelScope.launch { refreshActiveTab(forceSecondary = true) }
        }
    }

    fun handleIncomingShareText(text: String?) {
        if (!text.isNullOrBlank()) {
            _ui.update { it.copy(sharedPairingText = text.trim(), pairingError = null) }
        }
    }

    fun consumeSharedText() {
        _ui.update { it.copy(sharedPairingText = null) }
    }

    fun pairWithRawLink(raw: String) {
        val link = runCatching { PairingLink.parse(raw) }.getOrElse { err ->
            _ui.update { it.copy(pairingError = err.message ?: "Invalid pairing link.") }
            return
        }
        pair(link)
    }

    fun pairManually(host: String, portText: String, token: String, useHttps: Boolean) {
        val port = portText.toIntOrNull() ?: 8847
        val link = runCatching { PairingLink.manual(host, port, token, useHttps) }.getOrElse { err ->
            _ui.update { it.copy(pairingError = err.message ?: "Invalid server details.") }
            return
        }
        pair(link)
    }

    fun confirmPendingCertTrust() {
        val pending = _ui.value.pendingTrust ?: return
        _ui.update { it.copy(pendingTrust = null) }
        pair(pending.link, trustedFingerprint = pending.probe.sha256Hex)
    }

    fun dismissPendingCertTrust() {
        _ui.update { it.copy(pendingTrust = null) }
    }

    private fun pair(link: PairingLink, trustedFingerprint: String? = null) {
        viewModelScope.launch {
            _ui.update { it.copy(isConnecting = true, pairingError = null) }
            try {
                when (val outcome = pairingService.pair(link, trustedFingerprint)) {
                    is PairOutcome.NeedsTrust -> {
                        _ui.update {
                            it.copy(
                                isConnecting = false,
                                pendingTrust = PendingCertTrust(outcome.link, outcome.probe),
                            )
                        }
                    }
                    is PairOutcome.Paired -> {
                        store.saveConnection(outcome.settings)
                        _ui.update {
                            it.copy(
                                isConnecting = false,
                                pairingError = null,
                                connectionError = null,
                                activeTab = CompanionTab.OVERVIEW,
                                actionBanner = "Paired with ${outcome.ping.hostName.ifBlank { "your Mac" }}",
                            )
                        }
                        refreshNow()
                    }
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        isConnecting = false,
                        pairingError = e.message ?: "Could not connect to your Mac.",
                    )
                }
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            stopPolling()
            tunnelManager.down()
            store.disconnect()
            HealthCheckWorker.syncSchedule(getApplication(), alerts.value, isPaired = false)
            _ui.value = CompanionUiState()
            runCatching { MacHealthWidget().updateAll(getApplication()) }
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refreshActiveTab(forceSecondary = true) }
    }

    fun updateProcessFilter(sort: String? = null, search: String? = null, includeSystem: Boolean? = null) {
        _ui.update {
            it.copy(
                processSort = sort ?: it.processSort,
                processSearch = search ?: it.processSearch,
                includeSystemProcesses = includeSystem ?: it.includeSystemProcesses,
            )
        }
        processSearchJob?.cancel()
        processSearchJob = viewModelScope.launch {
            if (search != null) delay(180L)
            fetchProcesses()
        }
    }

    fun sendProcessAction(pid: Int, startTimeMs: Long?, action: String) {
        val conn = connection.value
        if (!conn.isPaired) return
        viewModelScope.launch {
            try {
                val res = CompanionApi.fromSettings(conn).processAction(pid, startTimeMs, action)
                _ui.update { it.copy(actionBanner = res.message) }
                delay(350)
                fetchProcesses()
                fetchOverview()
            } catch (e: Exception) {
                _ui.update { it.copy(actionBanner = e.message ?: "Action failed.") }
            }
        }
    }

    fun sampleProcess(pid: Int, startTimeMs: Long?) {
        val conn = connection.value
        if (!conn.isPaired) return
        viewModelScope.launch {
            _ui.update { it.copy(isSamplingProcess = true, sampleResult = null) }
            try {
                val res = CompanionApi.fromSettings(conn, timeoutSeconds = 20).sampleProcess(pid, startTimeMs, durationSeconds = 2)
                _ui.update { it.copy(isSamplingProcess = false, sampleResult = res) }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        isSamplingProcess = false,
                        actionBanner = e.message ?: "Could not sample process.",
                    )
                }
            }
        }
    }

    fun dismissSampleResult() {
        _ui.update { it.copy(sampleResult = null) }
    }

    fun dismissBanner() {
        _ui.update { it.copy(actionBanner = null) }
    }

    fun triggerBenchmark(kind: String, action: String) {
        val conn = connection.value
        if (!conn.isPaired) return
        viewModelScope.launch {
            try {
                val res = CompanionApi.fromSettings(conn).benchmarkAction(kind, action)
                _ui.update { it.copy(actionBanner = res.message) }
                fetchBenchmarks()
                fetchOverview()
            } catch (e: Exception) {
                _ui.update { it.copy(actionBanner = e.message ?: "Benchmark action failed.") }
            }
        }
    }

    fun selectHistoryRange(range: String) {
        _ui.update { it.copy(historyRange = range) }
        viewModelScope.launch { fetchHistory() }
    }

    fun setMacPaused(paused: Boolean) {
        val conn = connection.value
        if (!conn.isPaired) return
        viewModelScope.launch {
            try {
                val res = CompanionApi.fromSettings(conn).setPaused(paused)
                _ui.update { it.copy(actionBanner = res.message) }
                fetchOverview()
            } catch (e: Exception) {
                _ui.update { it.copy(actionBanner = e.message ?: "Could not change Mac pause state.") }
            }
        }
    }

    fun saveAlerts(updated: AlertSettings) {
        viewModelScope.launch {
            store.saveAlerts(updated)
            HealthCheckWorker.syncSchedule(getApplication(), updated, connection.value.isPaired)
        }
    }

    fun saveTheme(mode: ThemeMode) {
        viewModelScope.launch { store.saveTheme(mode) }
    }

    fun prepareVpnIntent(): Intent? = tunnelManager.prepareVpnIntent()

    fun importWireGuardConfig(name: String, rawText: String) {
        viewModelScope.launch {
            val valid = tunnelManager.validateConfig(rawText)
            if (valid.isFailure) {
                _ui.update { it.copy(actionBanner = valid.exceptionOrNull()?.message ?: "Invalid WireGuard .conf file.") }
                return@launch
            }
            store.saveWireGuard(WireGuardSettings(enabled = true, configName = name, configText = rawText))
            _ui.update { it.copy(actionBanner = "Imported WireGuard profile \"$name\".") }
            if (tunnelManager.hasVpnPermission()) {
                tunnelManager.up(rawText)
            }
        }
    }

    fun setWireGuardEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val current = wireGuard.value
            if (!current.hasConfig) return@launch
            store.saveWireGuard(current.copy(enabled = enabled))
            if (enabled) {
                val res = tunnelManager.up(current.configText)
                if (res.isFailure) {
                    _ui.update { it.copy(actionBanner = res.exceptionOrNull()?.message ?: "Could not start tunnel.") }
                } else {
                    refreshNow()
                }
            } else {
                tunnelManager.down()
            }
        }
    }

    fun removeWireGuardConfig() {
        viewModelScope.launch {
            tunnelManager.down()
            store.clearWireGuard()
            _ui.update { it.copy(actionBanner = "Removed WireGuard profile.") }
        }
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            var tick = 0
            while (isActive && connection.value.isPaired) {
                refreshActiveTab(forceSecondary = tick == 0)
                tick++
                delay(2_000L)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private suspend fun refreshActiveTab(forceSecondary: Boolean) {
        val conn = connection.value
        if (!conn.isPaired) return
        _ui.update { it.copy(isRefreshing = true) }
        val ok = fetchOverview()
        if (ok) {
            when (_ui.value.activeTab) {
                CompanionTab.PERFORMANCE -> {
                    fetchBenchmarks()
                    if (forceSecondary || _ui.value.flightHistory == null) fetchHistory()
                }
                CompanionTab.PROCESSES -> fetchProcesses()
                CompanionTab.SENSORS -> {
                    fetchSensors()
                    fetchDataSourceHealth()
                    if (forceSecondary || _ui.value.system == null) fetchSystem()
                }
                CompanionTab.OVERVIEW, CompanionTab.SETTINGS -> {
                    if (forceSecondary && _ui.value.system == null) fetchSystem()
                }
            }
        }
        _ui.update { it.copy(isRefreshing = false) }
    }

    private suspend fun fetchOverview(): Boolean {
        val conn = connection.value
        if (!conn.isPaired) return false
        return try {
            val overview = CompanionApi.fromSettings(conn).overview()
            val now = System.currentTimeMillis()
            if (now - lastCachePersistMs >= 30_000L) {
                lastCachePersistMs = now
                store.saveCachedOverview(overview)
                runCatching { MacHealthWidget().updateAll(getApplication()) }
            }
            _ui.update {
                it.copy(
                    overview = overview,
                    lastUpdatedMs = now,
                    connectionError = null,
                )
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // If direct route failed and WireGuard is configured & enabled, try bringing the tunnel up automatically.
            val wg = wireGuard.value
            if (wg.enabled && wg.hasConfig && !tunnelStatus.value.isUp && tunnelManager.hasVpnPermission()) {
                if (tunnelManager.up(wg.configText).isSuccess) {
                    return try {
                        val overview = CompanionApi.fromSettings(conn).overview()
                        val now = System.currentTimeMillis()
                        lastCachePersistMs = now
                        store.saveCachedOverview(overview)
                        _ui.update {
                            it.copy(
                                overview = overview,
                                lastUpdatedMs = now,
                                connectionError = null,
                            )
                        }
                        true
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (secondErr: Exception) {
                        val msg = secondErr.message ?: "Could not reach your Mac."
                        store.saveCachedError(msg)
                        _ui.update { it.copy(connectionError = msg) }
                        false
                    }
                }
            }
            val msg = e.message ?: "Could not reach your Mac."
            store.saveCachedError(msg)
            _ui.update { it.copy(connectionError = msg) }
            false
        }
    }

    private suspend fun fetchProcesses() {
        val conn = connection.value
        if (!conn.isPaired) return
        val state = _ui.value
        runCatching {
            val list = CompanionApi.fromSettings(conn).processes(
                sort = state.processSort,
                query = state.processSearch,
                includeSystem = state.includeSystemProcesses,
            )
            _ui.update { it.copy(processes = list) }
        }
    }

    private suspend fun fetchSensors() {
        val conn = connection.value
        if (!conn.isPaired) return
        runCatching {
            val list = CompanionApi.fromSettings(conn).sensors()
            _ui.update { it.copy(sensors = list) }
        }
    }

    private suspend fun fetchSystem() {
        val conn = connection.value
        if (!conn.isPaired) return
        runCatching {
            val info = CompanionApi.fromSettings(conn).system()
            _ui.update { it.copy(system = info) }
        }
    }

    private suspend fun fetchBenchmarks() {
        val conn = connection.value
        if (!conn.isPaired) return
        runCatching {
            val summary = CompanionApi.fromSettings(conn).benchmarks()
            _ui.update { it.copy(benchmarks = summary) }
        }
    }

    private suspend fun fetchHistory() {
        val conn = connection.value
        if (!conn.isPaired) return
        val range = _ui.value.historyRange
        runCatching {
            val loaded = CompanionApi.fromSettings(conn).history(range)
            _ui.update { it.copy(flightHistory = loaded) }
        }
    }

    private suspend fun fetchDataSourceHealth() {
        val conn = connection.value
        if (!conn.isPaired) return
        runCatching {
            val health = CompanionApi.fromSettings(conn).health()
            _ui.update { it.copy(dataSourceHealth = health) }
        }
    }
}
