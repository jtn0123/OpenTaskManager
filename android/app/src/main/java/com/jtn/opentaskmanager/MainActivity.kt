package com.jtn.opentaskmanager

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jtn.opentaskmanager.ui.CompanionTab
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.CompanionViewModel
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.screens.OverviewScreen
import com.jtn.opentaskmanager.ui.screens.PairingScreen
import com.jtn.opentaskmanager.ui.screens.PerformanceScreen
import com.jtn.opentaskmanager.ui.screens.ProcessesScreen
import com.jtn.opentaskmanager.ui.screens.SensorsSystemScreen
import com.jtn.opentaskmanager.ui.screens.SettingsScreen
import com.jtn.opentaskmanager.ui.theme.OpenTaskManagerTheme
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.PlateCut
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox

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
    val connection by viewModel.connection.collectAsStateWithLifecycle()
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

    if (!connection.isPaired) {
        Scaffold(
            containerColor = ink.plate,
            snackbarHost = { InstrumentSnackbarHost(snackbarHostState) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                PairingScreen(
                    ui = ui,
                    onPairLink = viewModel::pairWithRawLink,
                    onPairManual = viewModel::pairManually,
                    onTrustCert = viewModel::confirmPendingCertTrust,
                    onDismissTrust = viewModel::dismissPendingCertTrust,
                    onConsumeSharedText = viewModel::consumeSharedText,
                )
            }
        }
        return
    }

    Scaffold(
        containerColor = ink.plate,
        topBar = {
            Column(modifier = Modifier.background(ink.plate)) {
                val overview = ui.overview
                val showMacHeader = ui.activeTab == CompanionTab.OVERVIEW && overview != null
                TopAppBar(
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
                            modifier = Modifier.padding(end = 14.dp),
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
                onSelect = viewModel::selectTab,
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (ui.activeTab) {
                CompanionTab.OVERVIEW -> OverviewScreen(
                    ui = ui,
                    onRefresh = viewModel::refreshNow,
                    onTogglePause = viewModel::setMacPaused,
                    onOpenProcesses = { viewModel.selectTab(CompanionTab.PROCESSES) },
                    onOpenPerformance = { viewModel.selectTab(CompanionTab.PERFORMANCE) },
                )
                CompanionTab.PERFORMANCE -> PerformanceScreen(
                    ui = ui,
                    onSelectHistoryRange = viewModel::selectHistoryRange,
                    onTriggerBenchmark = viewModel::triggerBenchmark,
                )
                CompanionTab.PROCESSES -> ProcessesScreen(
                    ui = ui,
                    onFilterChange = viewModel::updateProcessFilter,
                    onProcessAction = viewModel::sendProcessAction,
                    onSampleProcess = viewModel::sampleProcess,
                    onDismissSample = viewModel::dismissSampleResult,
                )
                CompanionTab.SENSORS -> SensorsSystemScreen(ui = ui)
                CompanionTab.SETTINGS -> SettingsScreen(
                    connection = connection,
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

/**
 * Recessed live-metrics badge with a vertical lamp matching macOS LiveBadge.
 */
@Composable
private fun LiveStatusBadge(
    ui: CompanionUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    val isOffline = ui.connectionError != null
    val isPaused = !isOffline && ui.overview?.isPaused == true
    val isConnecting = !isOffline && !isPaused && ui.overview == null

    val lampColor = when {
        isOffline -> ink.healthProblem
        isPaused -> ink.healthWarning
        isConnecting -> ink.cpu
        else -> ink.lamp
    }
    val primaryLabel = when {
        isOffline -> "Offline"
        isPaused -> "Paused"
        isConnecting -> "Connecting"
        else -> "Live"
    }
    val suffix = if (!isOffline && !isPaused && !isConnecting) "· 2s" else null

    val lampAlpha = if (!isOffline && !isPaused) {
        val transition = rememberInfiniteTransition(label = "liveLampPulse")
        val animated by transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "lampAlpha",
        )
        animated
    } else {
        1.0f
    }

    RecessedPlateBox(
        radius = 8.dp,
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(11.dp)
                    .alpha(lampAlpha)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(lampColor),
            )
            Text(
                text = primaryLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isOffline || isPaused) lampColor else ink.ink,
            )
            if (suffix != null) {
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                )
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
            NavTabSpec(CompanionTab.PERFORMANCE, "Perf", Icons.AutoMirrored.Filled.ShowChart),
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
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { spec ->
                val selected = activeTab == spec.tab
                val interaction = remember { MutableInteractionSource() }
                val tabShape = RoundedCornerShape(8.dp)
                Box(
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
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelect(spec.tab) },
                        )
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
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
                            text = spec.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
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
