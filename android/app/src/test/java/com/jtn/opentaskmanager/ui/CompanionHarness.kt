package com.jtn.opentaskmanager.ui

import android.content.Intent
import androidx.lifecycle.ViewModelStore
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.CertificateProbe
import com.jtn.opentaskmanager.data.CompanionActionResponse
import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary
import com.jtn.opentaskmanager.data.CompanionClient
import com.jtn.opentaskmanager.data.CompanionDataSourceHealth
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionPing
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.data.CompanionSampleProcessResponse
import com.jtn.opentaskmanager.data.CompanionSensorList
import com.jtn.opentaskmanager.data.CompanionSettings
import com.jtn.opentaskmanager.data.CompanionSystemSummary
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.data.isSavedReading
import com.jtn.opentaskmanager.data.shouldPersistOverview
import com.jtn.opentaskmanager.remote.CompanionTunnel
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.NetworkLook
import com.jtn.opentaskmanager.remote.RouteNetworks
import com.jtn.opentaskmanager.remote.RouteTunnel
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.remote.Via
import com.jtn.opentaskmanager.update.UpdateActions
import com.jtn.opentaskmanager.update.UpdateState
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description

internal val TEST_CONNECTION = MacConnectionSettings("https://192.0.2.1:8847", "test-token", "a".repeat(64), "Test Mac")
internal val TEST_PROCESS = CompanionProcess(42, startTimeMs = 123, name = "Test process")
internal val TEST_PROFILE = WireGuardSettings(true, "Test profile", "test-config")

@OptIn(ExperimentalCoroutinesApi::class)
open class CompanionTest {
    @get:Rule val main = CompanionMainRule()

    internal fun runCompanionTest(block: suspend TestScope.() -> Unit) = runTest(timeout = 10.seconds) {
        try {
            block()
        } finally {
            main.clearModels()
        }
    }

    internal fun TestScope.harness(paired: Boolean = true, cached: CachedOverviewSnapshot = CachedOverviewSnapshot()) =
        CompanionHarness(this, paired, cached).also { main.models += it.models }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionMainRule : TestWatcher() {
    internal val models = mutableListOf<ViewModelStore>()

    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())

    internal fun clearModels() {
        models.forEach(ViewModelStore::clear)
        models.clear()
    }

    override fun finished(description: Description) {
        clearModels()
        Dispatchers.resetMain()
    }
}

/** The real controller and route, with their surroundings on the test's virtual clock. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CompanionHarness(private val test: TestScope, paired: Boolean, cached: CachedOverviewSnapshot) {
    val store = FakeCompanionSettings(if (paired) TEST_CONNECTION else MacConnectionSettings(), cached)
    val tunnel = FakeCompanionTunnel()
    var network = NetworkLook(physical = "test-network")
    val calls = mutableListOf<String>()
    private val clients = Via.entries.associateWith { FakeCompanionClient(calls) }
    val api get() = client(Via.DEFAULT)
    fun client(via: Via) = clients.getValue(via)
    var probe: suspend (String) -> CertificateProbe = { CertificateProbe("a".repeat(64), "Test", "Test", "Test") }
    var ping: suspend (MacConnectionSettings) -> CompanionPing = { CompanionPing(hostName = "Test Mac", controlsAllowed = true) }
    var probes = 0
    var pings = 0
    var widgetDraws = 0
    var redraw: suspend () -> Unit = {}
    var foregrounds = 0
    val schedules = mutableListOf<Pair<AlertSettings, Boolean>>()
    val updateState = MutableStateFlow(UpdateState("test", 1))
    val updater = object : UpdateActions {
        override fun checkNow() = Unit
        override fun install() = Unit
        override fun cancel() = Unit
        override fun showPromptAgain() = Unit
    }
    val models = ViewModelStore()
    private val networks = object : RouteNetworks {
        override fun look(ownTunnelUp: Boolean) = network
    }
    val model = CompanionViewModel(
        store = store,
        pairingService = PairingService({ probes++; probe(it) }, { pings++; ping(it) }),
        tunnelManager = tunnel,
        phoneNetworks = networks,
        routeFactory = { busy -> MacRoute(tunnel, networks, {}, {}, busy, { test.testScheduler.currentTime }) },
        api = { _, via -> client(via) },
        sampleApi = { api },
        syncSchedule = { alerts, isPaired -> schedules += alerts to isPaired },
        redrawWidget = { widgetDraws++; redraw() },
        updates = updateState,
        updateActions = updater,
        onForeground = { foregrounds++ },
        clock = { 1_800_000_000_000L + test.testScheduler.currentTime },
    ).also { models.put("companion", it) }

    val state get() = model.ui.value

    init {
        test.runCurrent()
    }

    fun run(action: CompanionViewModel.() -> Unit = {}): CompanionUiState {
        model.action()
        test.runCurrent()
        return state
    }

    fun advance(ms: Long) {
        test.advanceTimeBy(ms)
        test.runCurrent()
    }

    fun show() = run { onForegroundChanged(true) }
}

internal class FakeCompanionSettings(connection: MacConnectionSettings, var cached: CachedOverviewSnapshot) : CompanionSettings {
    override val connectionFlow = MutableStateFlow(connection)
    override val alertsFlow = MutableStateFlow(AlertSettings())
    override val wireGuardFlow = MutableStateFlow(WireGuardSettings())
    override val themeFlow = MutableStateFlow(ThemeMode.SYSTEM)
    var connectionRead: MacConnectionSettings? = null
    var profileRead: WireGuardSettings? = null
    var disconnects = 0
    var writes = 0
    var duringSave: suspend () -> Unit = {}
    var duringError: suspend () -> Unit = {}
    override suspend fun currentConnection() = connectionRead ?: connectionFlow.value
    override suspend fun currentWireGuard() = profileRead ?: wireGuardFlow.value
    override suspend fun currentCachedOverview() = cached
    override suspend fun saveConnection(settings: MacConnectionSettings) { connectionFlow.value = settings }
    override suspend fun disconnect() {
        disconnects++
        connectionFlow.value = MacConnectionSettings()
        cached = CachedOverviewSnapshot()
    }
    override suspend fun saveAlerts(alerts: AlertSettings) { alertsFlow.value = alerts }
    override suspend fun saveTheme(mode: ThemeMode) { themeFlow.value = mode }
    override suspend fun saveWireGuard(settings: WireGuardSettings) { wireGuardFlow.value = settings }
    override suspend fun clearWireGuard() { wireGuardFlow.value = WireGuardSettings() }
    override suspend fun saveCachedError(message: String) {
        duringError()
        cached = cached.copy(lastError = message)
    }
    override suspend fun saveCachedOverview(overview: CompanionOverview, lastPersistMs: Long?, nowMs: Long): Boolean {
        duringSave()
        if (overview.isSavedReading || lastPersistMs != null &&
            !shouldPersistOverview(nowMs, lastPersistMs, cached.lastError != null)
        ) return false
        writes++
        cached = CachedOverviewSnapshot(overview, nowMs)
        return true
    }
}

internal class FakeCompanionTunnel : CompanionTunnel, RouteTunnel {
    override val status = MutableStateFlow(TunnelRuntimeStatus())
    val owners = mutableMapOf<Any, Boolean>()
    var stopFailure: Exception? = null
    var startFailure: Exception? = null
    var valid = true
    var permissionCalls = 0
    var starts = 0
    var stops = 0
    var forgets = 0
    var startAllowed: Boolean? = null
    var beforeStart: suspend () -> Unit = {}
    override fun setAppInUse(owner: Any, inUse: Boolean) { owners[owner] = inUse }
    override suspend fun down(onStopped: suspend () -> Unit): Result<Unit> {
        stops++
        stopFailure?.let { return Result.failure(it) }
        status.value = TunnelRuntimeStatus()
        onStopped()
        return Result.success(Unit)
    }
    override fun validateConfig(rawText: String): Result<Unit> =
        if (valid) Result.success(Unit) else Result.failure(IllegalArgumentException("Invalid test config"))
    override fun prepareVpnIntent(): Intent? { permissionCalls++; return null }
    override suspend fun up(config: String, isAllowed: suspend () -> Boolean): Result<Unit> {
        starts++
        beforeStart()
        val allowed = isAllowed()
        startAllowed = allowed
        if (!allowed) return Result.failure(IllegalStateException("Settings changed"))
        startFailure?.let { return Result.failure(it) }
        status.value = TunnelRuntimeStatus(isUp = true)
        return Result.success(Unit)
    }
    override suspend fun downUnlessShared(): Boolean { status.value = TunnelRuntimeStatus(); return true }
    override suspend fun refreshStats() = Unit
    override fun hasVpnPermission() = true
    override fun forgetOutsideStop() { forgets++ }
}

internal class FakeCompanionClient(private val calls: MutableList<String>) : CompanionClient {
    var overviewReply = CompanionOverview(controlsAllowed = true)
    var overviewError: Exception? = null
    var processReply = CompanionProcessList(controlsAllowed = true, processes = listOf(TEST_PROCESS))
    var benchmarkReply = CompanionBenchmarkSummary(controlsAllowed = true)
    val filters = mutableListOf<Triple<String, String, Boolean>>()
    var duringOverview: suspend () -> Unit = {}
    var duringProcesses: suspend () -> Unit = {}
    var duringHistory: suspend (String) -> Unit = {}
    var duringAction: suspend () -> Unit = {}
    override suspend fun overview(): CompanionOverview {
        calls += "overview"
        val reply = overviewReply
        val error = overviewError
        duringOverview()
        error?.let { throw it }
        return reply
    }
    override suspend fun processes(sort: String, query: String, includeSystem: Boolean, limit: Int): CompanionProcessList {
        calls += "processes"
        filters += Triple(sort, query, includeSystem)
        val reply = processReply
        duringProcesses()
        return reply
    }
    override suspend fun sensors() = CompanionSensorList().also { calls += "sensors" }
    override suspend fun system() = CompanionSystemSummary().also { calls += "system" }
    override suspend fun benchmarks() = benchmarkReply.also { calls += "benchmarks" }
    override suspend fun history(range: String): CompanionFlightHistory {
        calls += "history:$range"
        duringHistory(range)
        return CompanionFlightHistory(range, available = true)
    }
    override suspend fun health() = CompanionDataSourceHealth().also { calls += "health" }
    private suspend fun action(name: String): CompanionActionResponse {
        calls += name
        duringAction()
        return CompanionActionResponse(true, "Action complete")
    }
    override suspend fun setPaused(paused: Boolean) = action("pause:$paused")
    override suspend fun processAction(pid: Int, startTimeMs: Long?, action: String) = action("process:$pid:$startTimeMs:$action")
    override suspend fun benchmarkAction(kind: String, action: String) = action("benchmark:$kind:$action")
    override suspend fun sampleProcess(pid: Int, startTimeMs: Long?, durationSeconds: Int): CompanionSampleProcessResponse {
        action("sample:$pid:$startTimeMs:$durationSeconds")
        return CompanionSampleProcessResponse(pid, "Test process", "Test sample")
    }
}
