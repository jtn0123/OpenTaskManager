package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.OtmCardDefaults
import com.jtn.opentaskmanager.ui.theme.OtmColors
import java.util.Locale

@Composable
fun OverviewScreen(
    ui: CompanionUiState,
    onRefresh: () -> Unit,
    onTogglePause: (Boolean) -> Unit,
    onOpenProcesses: () -> Unit,
) {
    val overview = ui.overview
    if (overview == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    ui.connectionError ?: "Connecting to your Mac…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            HealthHeroCard(
                overview = overview,
                error = ui.connectionError,
                onRefresh = onRefresh,
                onTogglePause = onTogglePause,
            )
        }

        if (overview.health.findings.isNotEmpty()) {
            item {
                val hasProblem = overview.health.findings.any { it.severity == "problem" }
                val accent = if (hasProblem) OtmColors.HealthProblem else OtmColors.HealthWarning
                Card(
                    colors = OtmCardDefaults.tintedColors(accent, alpha = 0.06f),
                    shape = OtmCardDefaults.Shape,
                    border = OtmCardDefaults.border(accent = accent, alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Active Observations",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                        overview.health.findings.forEach { finding ->
                            val dot = if (finding.severity == "problem") OtmColors.HealthProblem else OtmColors.HealthWarning
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .padding(top = 6.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dot),
                                )
                                Column {
                                    Text(
                                        finding.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        finding.detail,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        overview.activeTasks.activeDescription?.let { running ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = OtmCardDefaults.Shape,
                    border = OtmCardDefaults.border(accent = MaterialTheme.colorScheme.primary, alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Text(
                            text = "Running on Mac: $running",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        item {
            val loadStr = overview.cpu.loadAverage.firstOrNull()?.let {
                String.format(Locale.US, "%.1f", it)
            } ?: "—"
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSparkCard(
                    title = "CPU",
                    value = OtmFormat.percent(overview.cpu.usage),
                    subtitle = "${overview.cpu.logicalCores} cores · load $loadStr",
                    values = overview.history.cpu,
                    color = OtmColors.Cpu,
                    fixedMax = 1.0,
                    topAxisLabel = "100%",
                    bottomAxisLabel = "0%",
                    modifier = Modifier.weight(1f),
                )
                MetricSparkCard(
                    title = "Memory",
                    value = OtmFormat.bytes(overview.memory.usedBytes),
                    subtitle = "${OtmFormat.percent(overview.memory.usedFraction)} · ${OtmFormat.humanStatus(overview.memory.pressure)}",
                    values = overview.history.memory,
                    color = OtmColors.Memory,
                    fixedMax = 1.0,
                    topAxisLabel = "100%",
                    bottomAxisLabel = "0%",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item {
            val gpu = overview.gpus.firstOrNull()
            val powerPeak = overview.history.power
                .filter { it.isFinite() }
                .maxOrNull()
                ?.takeIf { it > 0.0 }
                ?: overview.power.peakWatts?.takeIf { it.isFinite() && it > 0.0 }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSparkCard(
                    title = "GPU",
                    value = gpu?.utilization?.let { OtmFormat.percent(it) } ?: "—",
                    subtitle = gpu?.name ?: "No GPU",
                    values = overview.history.gpu,
                    color = OtmColors.Gpu,
                    fixedMax = 1.0,
                    topAxisLabel = "100%",
                    bottomAxisLabel = "0%",
                    modifier = Modifier.weight(1f),
                )
                MetricSparkCard(
                    title = "Power",
                    value = OtmFormat.watts(overview.power.systemWatts),
                    subtitle = "Thermal: ${OtmFormat.humanStatus(overview.power.thermalState)}",
                    values = overview.history.power,
                    color = OtmColors.Power,
                    fixedMax = null,
                    topAxisLabel = powerPeak?.let { OtmFormat.watts(it) },
                    bottomAxisLabel = "0 W",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (overview.cpu.coreUsage.isNotEmpty()) {
            item {
                Card(
                    colors = OtmCardDefaults.colors(),
                    shape = OtmCardDefaults.Shape,
                    border = OtmCardDefaults.border(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Per-Core Activity",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${overview.cpu.physicalCores}P / ${overview.cpu.logicalCores}L",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        CoreUsageBars(coreUsage = overview.cpu.coreUsage, color = OtmColors.Cpu)
                    }
                }
            }
        }

        item {
            val diskRead = overview.disks.sumOf { it.readBytesPerSec }
            val diskWrite = overview.disks.sumOf { it.writeBytesPerSec }
            val netIn = overview.network.sumOf { it.receivedBytesPerSec }
            val netOut = overview.network.sumOf { it.sentBytesPerSec }
            val diskPeak = maxOf(
                overview.history.diskRead.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.diskWrite.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }
            val netPeak = maxOf(
                overview.history.networkIn.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.networkOut.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DualRateSparkCard(
                    title = "Disk I/O",
                    primaryColor = OtmColors.Disk,
                    secondaryColor = OtmColors.Power,
                    primaryPrefix = "R",
                    primaryRate = OtmFormat.rate(diskRead),
                    secondaryPrefix = "W",
                    secondaryRate = OtmFormat.rate(diskWrite),
                    primarySeries = overview.history.diskRead,
                    secondarySeries = overview.history.diskWrite,
                    topAxisLabel = diskPeak?.let { OtmFormat.rate(it) } ?: "0 B/s",
                    modifier = Modifier.weight(1f),
                )
                DualRateSparkCard(
                    title = "Network",
                    primaryColor = OtmColors.Network,
                    secondaryColor = OtmColors.Memory,
                    primaryPrefix = "↓",
                    primaryRate = OtmFormat.rate(netIn),
                    secondaryPrefix = "↑",
                    secondaryRate = OtmFormat.rate(netOut),
                    primarySeries = overview.history.networkIn,
                    secondarySeries = overview.history.networkOut,
                    topAxisLabel = netPeak?.let { OtmFormat.rate(it) } ?: "0 B/s",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        overview.power.battery?.let { battery ->
            item {
                val batteryAccent = when {
                    battery.percent <= 15 && !battery.isCharging -> OtmColors.HealthProblem
                    battery.percent <= 25 && !battery.isCharging -> OtmColors.HealthWarning
                    else -> OtmColors.Gpu
                }
                Card(
                    colors = OtmCardDefaults.colors(),
                    shape = OtmCardDefaults.Shape,
                    border = OtmCardDefaults.border(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .padding(14.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(batteryAccent.copy(alpha = 0.14f))
                                    .border(0.75.dp, batteryAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val batteryIcon = when {
                                    battery.isCharging -> Icons.Default.BatteryChargingFull
                                    battery.isFullyCharged || battery.percent >= 85 -> Icons.Default.BatteryFull
                                    else -> Icons.Default.BatteryStd
                                }
                                Icon(
                                    batteryIcon,
                                    contentDescription = null,
                                    tint = batteryAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column {
                                Text(
                                    "Battery ${battery.percent}%",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val state = when {
                                    battery.isFullyCharged -> "Fully charged"
                                    battery.isCharging -> "Charging"
                                    battery.isPluggedIn -> "Plugged in"
                                    else -> "On battery"
                                }
                                Text(
                                    listOfNotNull(
                                        state,
                                        battery.minutesRemaining?.takeIf { it > 0 }?.let { "${it / 60}h ${it % 60}m" },
                                        battery.healthFraction?.let { "Health ${(it * 100).toInt()}%" },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            OtmFormat.watts(battery.watts),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        item {
            val topProcs = overview.topProcesses.take(6)
            val maxCpu = maxOf(100.0, topProcs.maxOfOrNull { it.cpuPercent } ?: 100.0)
            val rowTrack = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)

            Card(
                onClick = onOpenProcesses,
                colors = OtmCardDefaults.colors(),
                shape = OtmCardDefaults.Shape,
                border = OtmCardDefaults.border(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Top Processes",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${overview.processCount} procs · ${overview.threadCount} threads ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        topProcs.forEach { proc ->
                            val heatFrac = (proc.cpuPercent / maxCpu).coerceIn(0.0, 1.0).toFloat()
                            val heatColor = when {
                                proc.cpuPercent >= 90.0 -> OtmColors.HealthProblem
                                proc.cpuPercent >= 50.0 -> OtmColors.HealthWarning
                                else -> OtmColors.Cpu
                            }
                            val cpuTextColor = when {
                                proc.cpuPercent >= 90.0 -> OtmColors.HealthProblem
                                proc.cpuPercent >= 50.0 -> OtmColors.HealthWarning
                                proc.cpuPercent >= 10.0 -> OtmColors.Cpu
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            val rowShape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .background(rowTrack)
                                    .drawBehind {
                                        if (heatFrac > 0.005f) {
                                            val barW = (size.width * heatFrac).coerceAtLeast(3.dp.toPx())
                                            val radius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                                            drawRoundRect(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(
                                                        heatColor.copy(alpha = 0.22f),
                                                        heatColor.copy(alpha = 0.06f),
                                                    ),
                                                    startX = 0f,
                                                    endX = barW,
                                                ),
                                                size = Size(barW, size.height),
                                                cornerRadius = radius,
                                            )
                                            drawRect(
                                                color = heatColor.copy(alpha = 0.78f),
                                                topLeft = Offset.Zero,
                                                size = Size(2.5.dp.toPx(), size.height),
                                            )
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    proc.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        OtmFormat.processCpu(proc.cpuPercent),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = cpuTextColor,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "·",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    )
                                    Text(
                                        OtmFormat.bytes(proc.memoryBytes),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun HealthHeroCard(
    overview: CompanionOverview,
    error: String?,
    onRefresh: () -> Unit,
    onTogglePause: (Boolean) -> Unit,
) {
    val (tint, icon) = when {
        error != null -> OtmColors.HealthProblem to Icons.Default.Error
        overview.health.level == "problem" -> OtmColors.HealthProblem to Icons.Default.Error
        overview.health.level == "warning" -> OtmColors.HealthWarning to Icons.Default.Warning
        else -> OtmColors.HealthOk to Icons.Default.CheckCircle
    }
    Card(
        colors = OtmCardDefaults.tintedColors(tint, alpha = 0.07f),
        shape = OtmCardDefaults.Shape,
        border = OtmCardDefaults.border(accent = tint, alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tint.copy(alpha = 0.16f))
                            .border(0.75.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                    Column {
                        Text(
                            overview.hostName.ifBlank { "Mac" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${overview.modelName} · ${overview.chipName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row {
                    if (overview.controlsAllowed) {
                        IconButton(onClick = { onTogglePause(!overview.isPaused) }) {
                            Icon(
                                if (overview.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (overview.isPaused) "Resume Mac monitoring" else "Pause Mac monitoring",
                            )
                        }
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            }
            Text(
                text = error ?: overview.health.headline,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = tint,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "macOS ${overview.osVersion} · Up ${OtmFormat.uptime(overview.uptimeSeconds)}" +
                    if (overview.controlsAllowed) " · Remote controls ON" else " · Read-only",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricSparkCard(
    title: String,
    value: String,
    subtitle: String,
    values: List<Double>,
    color: Color,
    fixedMax: Double?,
    topAxisLabel: String? = null,
    bottomAxisLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = OtmCardDefaults.colors(),
        shape = OtmCardDefaults.Shape,
        border = OtmCardDefaults.border(),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            LiveSparkline(
                values = values,
                color = color,
                fixedMax = fixedMax,
                topAxisLabel = topAxisLabel,
                bottomAxisLabel = bottomAxisLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            )
        }
    }
}

@Composable
private fun DualRateSparkCard(
    title: String,
    primaryColor: Color,
    secondaryColor: Color,
    primaryPrefix: String,
    primaryRate: String,
    secondaryPrefix: String,
    secondaryRate: String,
    primarySeries: List<Double>,
    secondarySeries: List<Double>,
    topAxisLabel: String?,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = OtmCardDefaults.colors(),
        shape = OtmCardDefaults.Shape,
        border = OtmCardDefaults.border(),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(primaryColor),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = primaryColor,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(primaryColor),
                )
                Text(
                    "$primaryPrefix $primaryRate",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(secondaryColor),
                )
                Text(
                    "$secondaryPrefix $secondaryRate",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            LiveSparkline(
                values = primarySeries,
                color = primaryColor,
                secondaryValues = secondarySeries,
                secondaryColor = secondaryColor,
                fixedMax = null,
                topAxisLabel = topAxisLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            )
        }
    }
}
