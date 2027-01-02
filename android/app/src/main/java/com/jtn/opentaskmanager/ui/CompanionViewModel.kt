package com.jtn.opentaskmanager.ui

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CertificateMismatchException
import com.jtn.opentaskmanager.data.CompanionActionResponse
import com.jtn.opentaskmanager.data.CompanionClient
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionSettings
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.PairOutcome
import com.jtn.opentaskmanager.data.PairingLink
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.CompanionTunnel
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.RouteNetworks
import com.jtn.opentaskmanager.remote.RouteNotice
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.Via
import com.jtn.opentaskmanager.update.UpdateActions
import com.jtn.opentaskmanager.update.UpdateState
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CompanionViewModel(
    private val store: CompanionSettings,
    private val pairingService: PairingService,
    private val tunnelManager: CompanionTunnel,
    private val phoneNetworks: RouteNetworks,
    routeFactory: (() -> Boolean) -> MacRoute,
    private val api: (MacConnectionSettings, Via) -> CompanionClient,
    private val sampleApi: (MacConnectionSettings) -> CompanionClient,
    private val syncSchedule: (AlertSettings, Boolean) -> Unit,
    private val redrawWidget: suspend () -> Unit,
    val updates: StateFlow<UpdateState>,
    val updateActions: UpdateActions,
    private val onForeground: () -> Unit,
    clock: () -> Long,
) : ViewModel() {
    private var actionJob: Job? = null
    private val route = routeFactory { actionJob?.isActive == true }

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

    private val poller = MacPoller(store, route, api, redrawWidget, viewModelScope, clock, connection, wireGuard, _ui)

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
                    syncSchedule(alertSettings, conn.isPaired)
                }
        }
        viewModelScope.launch {
            connection.collect { conn ->
                if (conn == null) return@collect
                tunnelManager.setAppInUse(this@CompanionViewModel, poller.foregrounded && conn.isPaired)
                if (conn.isPaired && poller.foregrounded) {
                    poller.startPolling()
                } else if (!conn.isPaired) {
                    poller.stopPolling()
                    _ui.update { it.copy(inspectedProcess = null) }
                }
            }
        }
    }

    fun onForegroundChanged(isForeground: Boolean) {
        if (isForeground) onForeground()
        poller.onForegroundChanged(isForeground)
        tunnelManager.setAppInUse(this, isForeground && connection.value?.isPaired == true)
        if (isForeground && connection.value?.isPaired == true) {
            poller.startPolling()
        } else {
            poller.stopPolling()
            _ui.update { it.copy(receivedOverview = false) }
        }
    }

    fun selectTab(tab: CompanionTab) {
        if (tab == _ui.value.activeTab) return
        _ui.update { it.copy(activeTab = tab, requestedMetric = null) }
        poller.restartPolling()
    }

    fun openMetric(metric: Metric) {
        _ui.update {
            it.copy(
                activeTab = CompanionTab.PERFORMANCE,
                performancePage = PerformancePage.METRICS,
                requestedMetric = metric,
            )
        }
        poller.restartPolling()
    }

    fun metricOpened() {
        _ui.update { it.copy(requestedMetric = null) }
    }

    fun openTopProcesses() {
        _ui.update { it.forFilter("cpu", "", true).copy(activeTab = CompanionTab.PROCESSES) }
        poller.restartPolling()
    }

    fun selectPerformancePage(page: PerformancePage) {
        if (page == _ui.value.performancePage) return
        _ui.update { it.copy(performancePage = page, requestedMetric = null) }
        poller.restartPolling()
    }

    fun selectSensorPage(page: SensorPage) {
        if (page == _ui.value.sensorPage) return
        _ui.update { it.copy(sensorPage = page) }
        poller.restartPolling()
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

    fun pairManually(host: String, portText: String, token: String) {
        val port = portText.toIntOrNull() ?: 0
        val link = runCatching { PairingLink.manual(host, port, token) }.getOrElse { err ->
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
                                inspectedProcess = null,
                                sharedPairingText = null,
                                actionBanner = "Paired with ${outcome.ping.hostName.ifBlank { "your Mac" }}",
                            )
                        }
                        poller.restartPolling()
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
            poller.stopPolling()
            actionJob?.cancel()
            poller.resetCacheThrottle()
            if (!stopTunnel { store.disconnect() }) return@launch
            tunnelManager.setAppInUse(this@CompanionViewModel, false)
            syncSchedule(alerts.value, false)
            _ui.value = CompanionUiState()
            runCatching { redrawWidget() }
        }
    }

    fun refreshNow() = poller.refreshNow()

    fun updateProcessFilter(sort: String? = null, search: String? = null, includeSystem: Boolean? = null) =
        poller.updateProcessFilter(sort, search, includeSystem)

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
                val result = sampleApi(conn)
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

    fun inspectProcess(process: CompanionProcess?) {
        _ui.update { it.copy(inspectedProcess = process) }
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
        poller.requestHistory()
    }

    fun setMacPaused(paused: Boolean) {
        sendAction("Couldn’t change monitoring.") { it.setPaused(paused) }
    }

    private fun sendAction(fallback: String, request: suspend (CompanionClient) -> CompanionActionResponse) {
        val conn = connection.value?.takeIf { it.isPaired } ?: return
        if (!_ui.value.canControl || actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            _ui.update { it.copy(sendingAction = true) }
            try {
                val response = request(api(conn, Via.DEFAULT))
                _ui.update { it.copy(actionBanner = response.message) }
                // Refresh through the foreground poller so an older poll cannot overwrite the result.
                poller.restartPolling()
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
            syncSchedule(updated, connection.value?.isPaired == true)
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
        poller.restartPolling()
    }

    fun stopUsingWireGuard() {
        viewModelScope.launch {
            val current = store.currentWireGuard()
            if (stopTunnel { store.saveWireGuard(current.copy(enabled = false)) }) poller.restartPolling()
        }
    }

    fun removeWireGuardConfig() {
        viewModelScope.launch {
            if (!stopTunnel { store.clearWireGuard() }) return@launch
            _ui.update { it.copy(actionBanner = "Removed WireGuard profile.") }
            poller.restartPolling()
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
}
