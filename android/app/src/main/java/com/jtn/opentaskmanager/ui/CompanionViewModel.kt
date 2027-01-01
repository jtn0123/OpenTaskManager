package com.jtn.opentaskmanager.ui

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jtn.opentaskmanager.OpenTaskManagerApplication
import com.jtn.opentaskmanager.alerts.HealthCheckWorker
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.ApiException
import com.jtn.opentaskmanager.data.CertificateMismatchException
import com.jtn.opentaskmanager.data.CertificateProbe
import com.jtn.opentaskmanager.data.CompanionActionResponse
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionDataSourceHealth
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.data.CompanionSampleProcessResponse
import com.jtn.opentaskmanager.data.CompanionSensorList
import com.jtn.opentaskmanager.data.CompanionSystemSummary
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.PairOutcome
import com.jtn.opentaskmanager.data.PairingLink
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.data.isCertificateFailure
import com.jtn.opentaskmanager.data.isSavedReading
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.RouteNotice
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.Via
import com.jtn.opentaskmanager.update.UpdateActions
import com.jtn.opentaskmanager.update.UpdateState
import com.jtn.opentaskmanager.widget.MacHealthWidget
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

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

enum class ConnectionIssue(val title: String, val message: String) {
    UNREACHABLE("Can’t reach your Mac", "Check that your Mac is awake and reachable over Wi-Fi or VPN."),
    KEY_REFUSED("Pair again", "Your Mac refused this key. Disconnect in Settings and scan the new QR code."),
    CERTIFICATE("Can’t verify your Mac", "Check the certificate in Settings → Phone on your Mac."),
    NO_READINGS("Waiting for readings", "Your Mac is reachable but couldn’t provide readings. Try again in a moment."),
}

fun connectionIssue(error: Exception): ConnectionIssue = when {
    error is KeyRefusedException -> ConnectionIssue.KEY_REFUSED
    error is ApiException || error is SerializationException -> ConnectionIssue.NO_READINGS
    isCertificateFailure(error) -> ConnectionIssue.CERTIFICATE
    else -> ConnectionIssue.UNREACHABLE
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

class CompanionViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SettingsStore(application)
    private val pairingService = PairingService()
    private val app = application as OpenTaskManagerApplication
    private val phoneNetworks = app.phoneNetworks
    private val tunnelManager = app.tunnelManager
    private val route = MacRoute(
        tunnel = tunnelManager,
        networks = phoneNetworks,
        onDirectAnswer = { runCatching { store.rememberHomeNetwork(it) } },
        onWayChanged = CompanionApi::dropIdleConnections,
        isWayInUse = { actionJob?.isActive == true },
        clock = SystemClock::elapsedRealtime,
    )
    private val appUpdater = app.appUpdater
    val updates: StateFlow<UpdateState> = appUpdater.state
    val updateActions: UpdateActions = appUpdater

    // null means preferences are still loading. Avoid flashing pairing on a paired phone.
    val connection: StateFlow<MacConnectionSettings?> = store.connectionFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val alerts: StateFlow<AlertSettings> = store.alertsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AlertSettings())

    // null while loading, so the first request on opening doesn't take remote access to be off.
    val wireGuard: StateFlow<WireGuardSettings?> = store.wireGuardFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val theme: StateFlow<ThemeMode> = store.themeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val tunnelStatus: StateFlow<TunnelRuntimeStatus> = tunnelManager.status
    val routeNotice: StateFlow<RouteNotice?> = route.notice

    private val _ui = MutableStateFlow(CompanionUiState())
    val ui: StateFlow<CompanionUiState> = _ui.asStateFlow()

    private var pollingJob: Job? = null
    private var actionJob: Job? = null
    private var processSearchJob: Job? = null
    private var historyJob: Job? = null
    private var lastHistoryFetchMs = 0L
    private var foregrounded = false
    private var lastCachePersistMs = 0L

    init {
        viewModelScope.launch {
            val cached = store.currentCachedOverview()
            if (cached.overview != null) {
                _ui.update {
                    if (it.overview != null) it
                    else it.copy(overview = cached.overview, lastUpdatedMs = cached.fetchedAtMs)
                }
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
                if (conn == null) return@collect
                tunnelManager.setAppInUse(this@CompanionViewModel, foregrounded && conn.isPaired)
                if (conn.isPaired && foregrounded) {
                    startPolling()
                } else if (!conn.isPaired) {
                    stopPolling()
                }
            }
        }
    }

    fun onForegroundChanged(isForeground: Boolean) {
        if (isForeground) appUpdater.onForeground()
        foregrounded = isForeground
        if (isForeground) route.onAppShown() else route.onAppHidden()
        tunnelManager.setAppInUse(this, isForeground && connection.value?.isPaired == true)
        if (isForeground && connection.value?.isPaired == true) {
            startPolling()
        } else {
            stopPolling()
            _ui.update { it.copy(receivedOverview = false) }
        }
    }

    fun selectTab(tab: CompanionTab) {
        if (tab == _ui.value.activeTab) return
        _ui.update { it.copy(activeTab = tab, requestedMetric = null) }
        restartPolling()
    }

    fun openMetric(metric: Metric) {
        _ui.update {
            it.copy(
                activeTab = CompanionTab.PERFORMANCE,
                performancePage = PerformancePage.METRICS,
                requestedMetric = metric,
            )
        }
        restartPolling()
    }

    fun metricOpened() {
        _ui.update { it.copy(requestedMetric = null) }
    }

    fun openTopProcesses() {
        _ui.update { it.forFilter("cpu", "", true).copy(activeTab = CompanionTab.PROCESSES) }
        restartPolling()
    }

    fun selectPerformancePage(page: PerformancePage) {
        if (page == _ui.value.performancePage) return
        _ui.update { it.copy(performancePage = page, requestedMetric = null) }
        restartPolling()
    }

    fun selectSensorPage(page: SensorPage) {
        if (page == _ui.value.sensorPage) return
        _ui.update { it.copy(sensorPage = page) }
        restartPolling()
    }

    fun clearPairingError() {
        _ui.update { it.copy(pairingError = null) }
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
        val port = portText.toIntOrNull() ?: 0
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
        if (_ui.value.isConnecting) return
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
                        restartPolling()
                    }
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        isConnecting = false,
                        pairingError = when (e) {
                            is CertificateMismatchException, is KeyRefusedException -> e.message
                            is SSLException -> "Couldn’t verify the certificate. Check the link in Settings → Phone on your Mac."
                            else -> "Couldn’t connect. Check that your Mac is awake and reachable over Wi-Fi or VPN."
                        },
                    )
                }
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            stopPolling()
            actionJob?.cancel()
            lastCachePersistMs = 0L
            if (!stopTunnel { store.disconnect() }) return@launch
            tunnelManager.setAppInUse(this@CompanionViewModel, false)
            HealthCheckWorker.syncSchedule(getApplication(), alerts.value, isPaired = false)
            _ui.value = CompanionUiState()
            runCatching { MacHealthWidget().updateAll(getApplication()) }
        }
    }

    fun refreshNow() {
        route.retrySoon()
        restartPolling(showProgress = true)
    }

    private fun restartPolling(showProgress: Boolean = false) {
        if (!foregrounded || connection.value?.isPaired != true) return
        stopPolling()
        if (showProgress) _ui.update { it.copy(isRefreshing = true) }
        startPolling()
    }

    fun updateProcessFilter(sort: String? = null, search: String? = null, includeSystem: Boolean? = null) {
        val before = _ui.value
        val after = before.forFilter(sort, search, includeSystem)
        if (before === after) return
        _ui.value = after
        processSearchJob?.cancel()
        processSearchJob = viewModelScope.launch {
            if (!search.isNullOrBlank()) delay(180L)
            fetchProcesses()
        }
    }

    fun sendProcessAction(process: CompanionProcess, action: String) {
        if (!_ui.value.canActOn(process)) return
        sendAction("Couldn’t quit this process.") {
            it.processAction(process.pid, process.startTimeMs, action)
        }
    }

    fun sampleProcess(process: CompanionProcess) {
        if (!_ui.value.canActOn(process)) return
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        actionJob = viewModelScope.launch {
            _ui.update { it.copy(isSamplingProcess = true, sampleResult = null) }
            try {
                val result = CompanionApi.fromSettings(conn, timeoutSeconds = 20)
                    .sampleProcess(process.pid, process.startTimeMs, durationSeconds = 2)
                _ui.update { it.copy(isSamplingProcess = false, sampleResult = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(isSamplingProcess = false, actionBanner = e.message ?: "Couldn’t sample this process.") }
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
        if (!_ui.value.canRunTests) return
        sendAction("Couldn’t change the benchmark.") { it.benchmarkAction(kind, action) }
    }

    fun selectHistoryRange(range: String) {
        if (_ui.value.historyRange == range && !_ui.value.historyFailed) return
        _ui.update { it.forRange(range) }
        requestHistory()
    }

    fun setMacPaused(paused: Boolean) {
        sendAction("Couldn’t change monitoring.") { it.setPaused(paused) }
    }

    private fun sendAction(fallback: String, request: suspend (CompanionApi) -> CompanionActionResponse) {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        if (!_ui.value.canControl || actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            _ui.update { it.copy(sendingAction = true) }
            try {
                val response = request(CompanionApi.fromSettings(conn))
                _ui.update { it.copy(actionBanner = response.message) }
                // Refresh through the foreground poller so an older poll cannot overwrite the result.
                restartPolling()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(actionBanner = e.message ?: fallback) }
            } finally {
                _ui.update { it.copy(sendingAction = false) }
            }
        }
    }

    fun saveAlerts(updated: AlertSettings) {
        viewModelScope.launch {
            store.saveAlerts(updated)
            HealthCheckWorker.syncSchedule(getApplication(), updated, connection.value?.isPaired == true)
        }
    }

    fun saveTheme(mode: ThemeMode) {
        viewModelScope.launch { store.saveTheme(mode) }
    }

    /**
     * The system's VPN permission dialog when it is needed. Asking can end another app's VPN, so
     * while one is on this gives null unless the user chose to go [overOtherVpn].
     */
    fun vpnPermissionIntent(overOtherVpn: Boolean): Intent? {
        if (!overOtherVpn && phoneNetworks.look(tunnelStatus.value.isUp).otherVpn) return null
        return tunnelManager.prepareVpnIntent()
    }

    fun vpnPermissionAsked() {
        _ui.update { it.copy(asksVpnPermission = false) }
    }

    /** Android also closes its dialog at once, and says nothing, when another VPN is always on. */
    fun vpnPermissionRefused() {
        _ui.update {
            it.copy(
                actionBanner = "Android didn’t allow this VPN. If another VPN is set to always-on, " +
                    "turn that off in Android’s VPN settings first.",
            )
        }
    }

    fun importWireGuardConfig(name: String, rawText: String) {
        viewModelScope.launch {
            val valid = tunnelManager.validateConfig(rawText)
            if (valid.isFailure) {
                _ui.update { it.copy(actionBanner = valid.exceptionOrNull()?.message ?: "Invalid WireGuard .conf file.") }
                return@launch
            }
            val imported = WireGuardSettings(enabled = true, configName = name, configText = rawText)
            // A tunnel running with the previous profile has to end for this one to be used.
            if (!stopTunnel { store.saveWireGuard(imported) }) return@launch
            _ui.update { it.copy(actionBanner = "Imported WireGuard profile \"$name\".", asksVpnPermission = true) }
            reconnect(overOtherVpn = false)
        }
    }

    /** Lets the app use the VPN, which starts only when the Mac doesn't answer without it. */
    fun useWireGuard(overOtherVpn: Boolean) {
        viewModelScope.launch {
            val current = store.currentWireGuard()
            if (!current.hasConfig) return@launch
            if (!current.enabled) store.saveWireGuard(current.copy(enabled = true))
            reconnect(overOtherVpn)
        }
    }

    private suspend fun reconnect(overOtherVpn: Boolean) {
        val saved = store.currentWireGuard()
        wireGuard.first { it == saved }
        route.onUserAsked(overOtherVpn)
        restartPolling()
    }

    fun stopUsingWireGuard() {
        viewModelScope.launch {
            val current = store.currentWireGuard()
            if (stopTunnel { store.saveWireGuard(current.copy(enabled = false)) }) restartPolling()
        }
    }

    fun removeWireGuardConfig() {
        viewModelScope.launch {
            if (!stopTunnel { store.clearWireGuard() }) return@launch
            _ui.update { it.copy(actionBanner = "Removed WireGuard profile.") }
            restartPolling()
        }
    }

    private suspend fun stopTunnel(onStopped: suspend () -> Unit): Boolean {
        val result = tunnelManager.down(onStopped)
        if (result.isFailure) {
            _ui.update { it.copy(actionBanner = result.exceptionOrNull()?.message ?: "Could not stop tunnel.") }
        }
        return result.isSuccess
    }

    override fun onCleared() {
        tunnelManager.setAppInUse(this@CompanionViewModel, false)
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            var tick = 0
            while (isActive && connection.value?.isPaired == true) {
                refreshActiveTab(forceSecondary = tick == 0)
                tick++
                delay(2_000L)
            }
        }
    }

    private fun stopPolling() {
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
                        if (forceSecondary || System.currentTimeMillis() - lastHistoryFetchMs >= 30_000L) {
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

        val now = System.currentTimeMillis()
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
                MacHealthWidget().updateAll(getApplication())
            }
        }
        currentCoroutineContext().ensureActive()
        return true
    }

    private fun api(conn: MacConnectionSettings, via: Via): CompanionApi {
        val around = if (via == Via.AROUND_TUNNEL) {
            phoneNetworks.aroundTunnel() ?: throw IOException("No network under the VPN.")
        } else null
        return CompanionApi.fromSettings(conn) { client ->
            client.connectTimeout(via.connectSeconds, TimeUnit.SECONDS).let { around?.invoke(it) ?: it }
        }
    }

    // A slow reply from the previous sort, search or time range must not replace the new results.
    private suspend fun fetchProcesses() {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        val state = _ui.value
        val list = loadPanel {
            CompanionApi.fromSettings(conn).processes(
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
        val sensors = loadPanel { CompanionApi.fromSettings(conn).sensors() }
        _ui.update { it.copy(sensors = sensors ?: it.sensors, sensorsFailed = sensors == null) }
    }

    private suspend fun fetchSystem() {
        val conn = connection.value ?: return
        val info = loadPanel { CompanionApi.fromSettings(conn).system() }
        _ui.update { it.copy(system = info ?: it.system, systemFailed = info == null) }
    }

    private suspend fun fetchBenchmarks() {
        val conn = connection.value ?: return
        val summary = loadPanel { CompanionApi.fromSettings(conn).benchmarks() }
        _ui.update {
            it.copy(
                benchmarks = summary ?: it.benchmarks,
                benchmarksFailed = summary == null,
                receivedBenchmarks = summary != null,
            )
        }
    }

    private fun requestHistory() {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            val range = _ui.value.historyRange
            lastHistoryFetchMs = System.currentTimeMillis()
            val history = loadPanel { CompanionApi.fromSettings(conn).history(range) }?.takeIf { it.range == range }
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
        val health = loadPanel { CompanionApi.fromSettings(conn).health() }
        _ui.update { it.copy(dataSourceHealth = health, healthFailed = health == null) }
    }
}
