package com.jtn.opentaskmanager

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jtn.opentaskmanager.ui.CompanionTab
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.CompanionViewModel
import com.jtn.opentaskmanager.ui.screens.OverviewScreen
import com.jtn.opentaskmanager.ui.screens.PairingScreen
import com.jtn.opentaskmanager.ui.screens.PerformanceScreen
import com.jtn.opentaskmanager.ui.screens.ProcessesScreen
import com.jtn.opentaskmanager.ui.screens.SensorsSystemScreen
import com.jtn.opentaskmanager.ui.screens.SettingsScreen
import com.jtn.opentaskmanager.ui.theme.OpenTaskManagerTheme
import com.jtn.opentaskmanager.ui.theme.OtmColors

class MainActivity : ComponentActivity() {
    private val viewModel: CompanionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val theme by viewModel.theme.collectAsStateWithLifecycle()
            OpenTaskManagerTheme(mode = theme) {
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

    LaunchedEffect(ui.actionBanner) {
        val message = ui.actionBanner
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissBanner()
        }
    }

    if (!connection.isPaired) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = ui.activeTab.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        LiveStatusPill(
                            ui = ui,
                            onClick = viewModel::refreshNow,
                            modifier = Modifier.padding(end = 14.dp),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    val tabs = listOf(
                        CompanionTab.OVERVIEW to Icons.Default.Dashboard,
                        CompanionTab.PERFORMANCE to Icons.AutoMirrored.Filled.ShowChart,
                        CompanionTab.PROCESSES to Icons.AutoMirrored.Filled.List,
                        CompanionTab.SENSORS to Icons.Default.Sensors,
                        CompanionTab.SETTINGS to Icons.Default.Settings,
                    )
                    val navItemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    tabs.forEach { (tab, icon) ->
                        NavigationBarItem(
                            selected = ui.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontWeight = if (ui.activeTab == tab) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = navItemColors,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (ui.activeTab) {
                CompanionTab.OVERVIEW -> OverviewScreen(
                    ui = ui,
                    onRefresh = viewModel::refreshNow,
                    onTogglePause = viewModel::setMacPaused,
                    onOpenProcesses = { viewModel.selectTab(CompanionTab.PROCESSES) },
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

@Composable
private fun LiveStatusPill(
    ui: CompanionUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isOffline = ui.connectionError != null
    val isPaused = !isOffline && ui.overview?.isPaused == true
    val isConnecting = !isOffline && !isPaused && ui.overview == null

    val tint = when {
        isOffline -> OtmColors.HealthProblem
        isPaused -> OtmColors.HealthWarning
        isConnecting -> MaterialTheme.colorScheme.primary
        else -> OtmColors.HealthOk
    }
    val primaryLabel = when {
        isOffline -> "Offline"
        isPaused -> "Paused"
        isConnecting -> "Connecting"
        else -> "Live"
    }
    val suffix = if (!isOffline && !isPaused && !isConnecting) "· 2s" else null

    val dotAlpha = if (!isOffline && !isPaused) {
        val transition = rememberInfiniteTransition(label = "liveDotPulse")
        val animated by transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dotAlpha",
        )
        animated
    } else {
        1.0f
    }

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.32f)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(tint),
            )
            Text(
                text = primaryLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isOffline || isPaused) tint else MaterialTheme.colorScheme.onSurface,
            )
            if (suffix != null) {
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
