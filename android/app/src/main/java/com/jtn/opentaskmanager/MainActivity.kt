package com.jtn.opentaskmanager

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.ui.CompanionTab
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.CompanionViewModel
import com.jtn.opentaskmanager.ui.ConnectionIssue
import com.jtn.opentaskmanager.ui.MonitorStatus
import com.jtn.opentaskmanager.ui.PerformancePage
import com.jtn.opentaskmanager.ui.SensorPage
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.components.PanelNotice
import com.jtn.opentaskmanager.ui.components.lastReading
import com.jtn.opentaskmanager.ui.screens.OverviewScreen
import com.jtn.opentaskmanager.ui.screens.PairingScreen
import com.jtn.opentaskmanager.ui.screens.PerformanceScreen
import com.jtn.opentaskmanager.ui.screens.ProcessesScreen
import com.jtn.opentaskmanager.ui.screens.SensorsSystemScreen
import com.jtn.opentaskmanager.ui.screens.SettingsScreen
import com.jtn.opentaskmanager.ui.theme.OpenTaskManagerTheme
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.PlateCut
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: CompanionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        handleIntent(intent)

        setContent {
            val theme by viewModel.theme.collectAsStateWithLifecycle()
            OpenTaskManagerTheme(mode = theme) {
                SyncSystemBarIcons()
                CompanionRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForegroundChanged(true)
    }

    override fun onStop() {
        super.onStop()
        viewModel.onForegroundChanged(false)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            viewModel.handleIncomingShareText(intent.getStringExtra(Intent.EXTRA_TEXT))
        }
    }
}

@Composable
private fun SyncSystemBarIcons() {
    val view = LocalView.current
    val dark = OtmTheme.ink.isDark
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.isNavigationBarContrastEnforced = false
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompanionRoot(viewModel: CompanionViewModel) {
    val connection = viewModel.connection.collectAsStateWithLifecycle().value
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val wireGuard by viewModel.wireGuard.collectAsStateWithLifecycle()
    val tunnelStatus by viewModel.tunnelStatus.collectAsStateWithLifecycle()
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val ink = OtmTheme.ink

    LaunchedEffect(ui.actionBanner) {
        val message = ui.actionBanner
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissBanner()
        }
    }

    if (connection == null) {
        Box(Modifier.fillMaxSize().background(ink.plate))
        return
    }
    if (!connection.isPaired) {
        Scaffold(
            containerColor = ink.plate,
            snackbarHost = { InstrumentSnackbarHost(snackbarHostState) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                PairingScreen(
                    ui = ui,
                    onPairLink = viewModel::pairWithRawLink,
                    onPairManual = viewModel::pairManually,
                    onTrustCert = viewModel::confirmPendingCertTrust,
                    onDismissTrust = viewModel::dismissPendingCertTrust,
                    onConsumeSharedText = viewModel::consumeSharedText,
                    onClearError = viewModel::clearPairingError,
                )
            }
        }
        return
    }

    val tabStates = rememberSaveableStateHolder()
    var inspectedProcess by remember { mutableStateOf<CompanionProcess?>(null) }
    // A second tap scrolls only the visible page. Other tabs keep their position and filters.
    val scrollScope = rememberCoroutineScope()
    val overviewList = rememberLazyListState()
    val metricList = rememberLazyListState()
    val historyList = rememberLazyListState()
    val testsList = rememberLazyListState()
    val processList = key(ui.processSort, ui.processSearch, ui.includeSystemProcesses) { rememberLazyListState() }
    val readingsList = rememberLazyListState()
    val systemList = rememberLazyListState()
    val settingsList = rememberLazyListState()
    val activeList = when (ui.activeTab) {
        CompanionTab.OVERVIEW -> overviewList
        CompanionTab.PERFORMANCE -> when (ui.performancePage) {
            PerformancePage.METRICS -> metricList
            PerformancePage.HISTORY -> historyList
            PerformancePage.TESTS -> testsList
        }
        CompanionTab.PROCESSES -> processList
        CompanionTab.SENSORS -> if (ui.sensorPage == SensorPage.READINGS) readingsList else systemList
        CompanionTab.SETTINGS -> settingsList
    }
    BackHandler(enabled = ui.activeTab != CompanionTab.OVERVIEW) {
        viewModel.selectTab(CompanionTab.OVERVIEW)
    }
    Scaffold(
        containerColor = ink.plate,
        topBar = {
            Column(modifier = Modifier.background(ink.plate)) {
                val overview = ui.overview
                val showMacHeader = ui.activeTab == CompanionTab.OVERVIEW && overview != null
                TopAppBar(
                    expandedHeight = if (showMacHeader) {
                        64.dp + 24.dp * (LocalDensity.current.fontScale - 1.25f).coerceAtLeast(0f)
                    } else 64.dp,
                    title = {
                        if (showMacHeader) {
                            Column {
                                Text(
                                    text = overview.hostName.ifBlank { overview.modelName.ifBlank { "Mac" } },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ink.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val facts = listOfNotNull(
                                    overview.chipName.takeIf { it.isNotBlank() },
                                    overview.uptimeSeconds.takeIf { it > 0.0 }?.let { "up ${OtmFormat.uptime(it)}" },
                                ).joinToString(" · ")
                                if (facts.isNotBlank()) {
                                    Text(
                                        text = facts,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = ink.ink2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = ui.activeTab.label,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = ink.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        LiveStatusBadge(
                            ui = ui,
                            onClick = viewModel::refreshNow,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ink.plate,
                        scrolledContainerColor = ink.plate2,
                    ),
                )
                PlateCut()
            }
        },
        snackbarHost = { InstrumentSnackbarHost(snackbarHostState) },
        bottomBar = {
            InstrumentBottomBar(
                activeTab = ui.activeTab,
                onSelect = { tab ->
                    if (tab != ui.activeTab) {
                        viewModel.selectTab(tab)
                    } else if (activeList.canScrollBackward) {
                        scrollScope.launch { activeList.animateScrollToItem(0) }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding).imePadding(),
        ) {
            val error = ui.connectionError
            if (ui.activeTab != CompanionTab.SETTINGS && error != null) {
                val lastSample = ui.overview?.timestampMs?.takeIf { it > 0L } ?: ui.lastUpdatedMs
                PanelNotice(
                    title = if (ui.overview == null) error.title else lastReading(lastSample),
                    message = error.message,
                    action = "Retry",
                    onClick = viewModel::refreshNow,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    offline = error == ConnectionIssue.UNREACHABLE,
                )
            }
            if (ui.overview == null && ui.activeTab != CompanionTab.SETTINGS) {
                if (ui.connectionError == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ink.lamp)
                    }
                }
                return@Scaffold
            }
            tabStates.SaveableStateProvider(ui.activeTab.name) {
                when (ui.activeTab) {
                    CompanionTab.OVERVIEW -> OverviewScreen(
                        listState = activeList,
                        ui = ui,
                        onTogglePause = viewModel::setMacPaused,
                        onOpenProcesses = { process ->
                            inspectedProcess = process
                            processList.requestScrollToItem(0)
                            tabStates.removeState(CompanionTab.PROCESSES.name)
                            viewModel.openTopProcesses()
                        },
                        onOpenPerformance = viewModel::openMetric,
                    )
                    CompanionTab.PERFORMANCE -> PerformanceScreen(
                        listState = activeList,
                        ui = ui,
                        onSelectPage = viewModel::selectPerformancePage,
                        onMetricOpened = viewModel::metricOpened,
                        onRetry = viewModel::refreshNow,
                        onSelectHistoryRange = viewModel::selectHistoryRange,
                        onTriggerBenchmark = viewModel::triggerBenchmark,
                    )
                    CompanionTab.PROCESSES -> ProcessesScreen(
                        listState = activeList,
                        ui = ui,
                        onRetry = viewModel::refreshNow,
                        selectedProcess = inspectedProcess,
                        onSelectProcess = { inspectedProcess = it },
                        onFilterChange = viewModel::updateProcessFilter,
                        onProcessAction = viewModel::sendProcessAction,
                        onSampleProcess = viewModel::sampleProcess,
                        onDismissSample = viewModel::dismissSampleResult,
                    )
                    CompanionTab.SENSORS -> SensorsSystemScreen(
                        listState = activeList,
                        ui = ui,
                        onSelectPage = viewModel::selectSensorPage,
                        onRetry = viewModel::refreshNow,
                    )
                    CompanionTab.SETTINGS -> SettingsScreen(
                        listState = activeList,
                        connection = connection,
                        controlsAllowed = ui.controlsAllowed,
                        alerts = alerts,
                        wireGuard = wireGuard,
                        tunnelStatus = tunnelStatus,
                        theme = theme,
                        prepareVpnIntent = viewModel::prepareVpnIntent,
                        onSaveAlerts = viewModel::saveAlerts,
                        onImportWireGuard = viewModel::importWireGuardConfig,
                        onToggleWireGuard = viewModel::setWireGuardEnabled,
                        onRemoveWireGuard = viewModel::removeWireGuardConfig,
                        onSelectTheme = viewModel::saveTheme,
                        onDisconnect = viewModel::disconnect,
                    )
                }
            }
        }
    }
}

/**
 * Instrument-styled snackbar so status banners stay dark on OLED instead of
 * flashing Material3's default light-grey inverse surface.
 */
@Composable
private fun InstrumentSnackbarHost(hostState: SnackbarHostState) {
    val ink = OtmTheme.ink
    SnackbarHost(hostState = hostState) { data ->
        Snackbar(
            snackbarData = data,
            shape = RoundedCornerShape(10.dp),
            containerColor = if (ink.isDark) ink.selection else ink.glass,
            contentColor = ink.ink,
            actionColor = ink.lamp,
        )
    }
}

@Composable
private fun LiveStatusBadge(
    ui: CompanionUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    val status = ui.monitorStatus
    val indicator = when (status) {
        MonitorStatus.OFFLINE, MonitorStatus.UNAVAILABLE -> ink.healthProblem
        MonitorStatus.PAUSED, MonitorStatus.CACHED -> ink.healthWarning
        MonitorStatus.CONNECTING -> ink.cpu
        MonitorStatus.LIVE -> ink.lamp
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "Refresh readings", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .background(ink.selection, shape)
                .border(1.dp, ink.insetTileBorder, shape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(7.dp).background(indicator, RoundedCornerShape(50)))
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink.ink,
            )
            if (ui.isRefreshing || ui.sendingAction) {
                CircularProgressIndicator(Modifier.size(16.dp), color = ink.lamp, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = ink.ink2, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private data class NavTabSpec(
    val tab: CompanionTab,
    val label: String,
    val icon: ImageVector,
)

/**
 * Machined plate navigation bar with a glowing horizontal top lamp above the
 * active tab — matching the macOS sidebar lamp and instrument mockup.
 */
@Composable
private fun InstrumentBottomBar(
    activeTab: CompanionTab,
    onSelect: (CompanionTab) -> Unit,
) {
    val ink = OtmTheme.ink
    val tabs = remember {
        listOf(
            NavTabSpec(CompanionTab.OVERVIEW, "Overview", Icons.Default.Dashboard),
            NavTabSpec(CompanionTab.PERFORMANCE, "Charts", Icons.AutoMirrored.Filled.ShowChart),
            NavTabSpec(CompanionTab.PROCESSES, "Processes", Icons.AutoMirrored.Filled.List),
            NavTabSpec(CompanionTab.SENSORS, "Sensors", Icons.Default.Sensors),
            NavTabSpec(CompanionTab.SETTINGS, "Settings", Icons.Default.Settings),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ink.plate2)
            .navigationBarsPadding(),
    ) {
        PlateCut()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { spec ->
                val selected = activeTab == spec.tab
                val tabShape = RoundedCornerShape(8.dp)
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .clip(tabShape)
                        .then(
                            if (selected) {
                                Modifier
                                    .background(ink.selection)
                                    .then(
                                        if (ink.isDark) Modifier.border(1.dp, ink.edge, tabShape) else Modifier,
                                    )
                            } else {
                                Modifier
                            },
                        )
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(spec.tab) },
                        )
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Keep every destination readable in one row, including on small phones.
                    val density = LocalDensity.current
                    val labelSize = with(density) { minOf(11.sp.toDp(), maxWidth / 4.5f).toSp() }
                    val label = if (with(density) { 11.sp.toDp() } > maxWidth / 5.4f) {
                        when (spec.tab) {
                            CompanionTab.OVERVIEW -> "Home"
                            CompanionTab.PROCESSES -> "Tasks"
                            else -> spec.label
                        }
                    } else spec.label
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(if (selected) ink.lamp else ink.plate2.copy(alpha = 0f)),
                        )
                        Spacer(Modifier.height(1.dp))
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            tint = if (selected) ink.ink else ink.ink2,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = label,
                            modifier = Modifier.clearAndSetSemantics {
                                contentDescription = if (label == spec.tab.label) label else "$label, ${spec.tab.label}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = labelSize,
                                lineHeight = labelSize * 1.2f,
                                letterSpacing = 0.sp,
                            ),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) ink.ink else ink.ink2,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
