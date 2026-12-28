package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.InstrumentLevelBar
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.MemoryBreakdownBar
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox
import java.util.Locale

@Composable
fun OverviewScreen(
    ui: CompanionUiState,
    onRefresh: () -> Unit,
    onTogglePause: (Boolean) -> Unit,
    onOpenProcesses: () -> Unit,
    onOpenPerformance: () -> Unit = {},
) {
    val ink = OtmTheme.ink
    val overview = ui.overview
    if (overview == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(color = ink.lamp)
                Text(
                    ui.connectionError ?: "Connecting to your Mac…",
                    color = ink.ink2,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(2.dp))
            InstrumentOverviewSheet(
                overview = overview,
                error = ui.connectionError,
                onRefresh = onRefresh,
                onTogglePause = onTogglePause,
                onOpenPerformance = onOpenPerformance,
            )
        }

        if (overview.topProcesses.isNotEmpty()) {
            item {
                TopProcessesGlassCard(
                    overview = overview,
                    onOpenProcesses = onOpenProcesses,
                )
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }
}

/**
 * Single smoked-glass (or warm paper-glass by day) instrument panel matching the
 * macOS Overview: verdict & leader, CPU history, solid core bars, memory meter,
 * 2×2 GPU / Power / Disk / Network regions, and storage & battery footer.
 */
@Composable
private fun InstrumentOverviewSheet(
    overview: CompanionOverview,
    error: String?,
    onRefresh: () -> Unit,
    onTogglePause: (Boolean) -> Unit,
    onOpenPerformance: () -> Unit,
) {
    val ink = OtmTheme.ink

    val verdictColor = when {
        error != null -> ink.healthProblem
        overview.health.level == "problem" -> ink.healthProblem
        overview.health.level == "warning" -> ink.healthWarning
        else -> ink.healthOk
    }
    val verdictTitle = when {
        error != null -> "Mac unreachable"
        overview.health.level == "problem" -> "Under strain"
        overview.health.level == "warning" -> "Working hard"
        else -> "Running easy"
    }
    val leader = overview.topProcesses.firstOrNull()
    val runnerUps = overview.topProcesses.drop(1).take(2)
    val leaderSummary = when {
        error != null -> error
        leader != null && leader.cpuPercent >= 1.0 -> {
            val pct = OtmFormat.processCpu(leader.cpuPercent)
            "${leader.displayName} is using the most: $pct of the CPU."
        }
        overview.health.headline.isNotBlank() -> overview.health.headline
        else -> "Everything is calm."
    }

    val loadStr = overview.cpu.loadAverage.firstOrNull()?.let {
        String.format(Locale.US, "%.2f", it)
    }

    val gpu = overview.gpus.firstOrNull()
    val diskRead = overview.disks.sumOf { it.readBytesPerSec }
    val diskWrite = overview.disks.sumOf { it.writeBytesPerSec }
    val netDown = overview.network.sumOf { it.receivedBytesPerSec }
    val netUp = overview.network.sumOf { it.sentBytesPerSec }
    val primaryVolume = overview.volumes.firstOrNull { it.isRoot } ?: overview.volumes.firstOrNull()

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        // 1. Verdict banner
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = verdictTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 27.sp,
                        lineHeight = 31.sp,
                        letterSpacing = (-0.5).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = verdictColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (overview.controlsAllowed) {
                        RecessedPlateBox(
                            radius = 7.dp,
                            onClick = { onTogglePause(!overview.isPaused) },
                        ) {
                            Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (overview.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = if (overview.isPaused) "Resume Mac monitoring" else "Pause Mac monitoring",
                                    tint = ink.ink,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    RecessedPlateBox(
                        radius = 7.dp,
                        onClick = onRefresh,
                    ) {
                        Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh",
                                tint = ink.ink,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Text(
                text = leaderSummary,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = ink.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (error == null && runnerUps.isNotEmpty() && runnerUps.first().cpuPercent >= 0.5) {
                val tail = runnerUps.joinToString(", ") { "${it.displayName} ${OtmFormat.processCpu(it.cpuPercent)}" }
                Text(
                    text = "Then $tail.",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Active findings strip (only if Mac reports warnings/problems)
        if (overview.health.findings.isNotEmpty()) {
            GlassRule()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(verdictColor.copy(alpha = if (ink.isDark) 0.08f else 0.07f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                overview.health.findings.forEach { finding ->
                    val dotColor = if (finding.severity == "problem") ink.healthProblem else ink.healthWarning
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .padding(top = 5.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Column {
                            Text(
                                text = finding.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = dotColor,
                            )
                            Text(
                                text = finding.detail,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = ink.ink2,
                            )
                        }
                    }
                }
            }
        }

        overview.activeTasks.activeDescription?.let { running ->
            GlassRule()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ink.cpu.copy(alpha = if (ink.isDark) 0.10f else 0.08f))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(ink.cpu))
                Text(
                    text = "Running on Mac: $running",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                )
            }
        }

        GlassRule()

        // 2. CPU hero + smooth curve
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenPerformance)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "CPU",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ink.ink,
                        )
                        Text(
                            text = "Share of all ${overview.cpu.logicalCores} cores",
                            style = MaterialTheme.typography.labelSmall,
                            color = ink.ink2,
                        )
                    }
                    Text(
                        text = buildString {
                            append("User ${OtmFormat.percent(overview.cpu.user)}, system ${OtmFormat.percent(overview.cpu.system)}")
                            if (loadStr != null) append(", load $loadStr")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                    )
                }
                Text(
                    text = OtmFormat.percent(overview.cpu.usage),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 36.sp,
                        lineHeight = 38.sp,
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-1).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = ink.cpu,
                )
            }

            val cpuPeak = overview.history.cpu.filter { it.isFinite() }.maxOrNull() ?: 0.0
            val cpuMax = when {
                cpuPeak > 0.75 -> 1.0
                cpuPeak > 0.50 -> 0.75
                cpuPeak > 0.25 -> 0.50
                else -> 0.25
            }
            LiveSparkline(
                values = overview.history.cpu,
                color = ink.cpu,
                fixedMax = cpuMax,
                topAxisLabel = "${(cpuMax * 100).toInt()}%",
                midAxisLabel = "${(cpuMax * 50).toInt()}%",
                bottomAxisLabel = "0%",
                trailingAxis = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp),
            )
        }

        // 3. Cores region
        if (overview.cpu.coreUsage.isNotEmpty()) {
            GlassRule()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPerformance)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cores",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ink.ink,
                    )
                    Text(
                        text = "${overview.cpu.physicalCores}P / ${overview.cpu.logicalCores}L",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                    )
                }
                CoreUsageBars(
                    coreUsage = overview.cpu.coreUsage,
                    color = ink.cpu,
                    tiers = overview.cpu.tiers,
                    height = 42.dp,
                )
            }
        }

        GlassRule()

        // 4. Memory region
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenPerformance)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val pressureText = "Pressure ${overview.memory.pressure.lowercase(Locale.US)}"
            val pressureColor = when (overview.memory.pressure.lowercase(Locale.US)) {
                "critical" -> ink.healthProblem
                "warn", "warning" -> ink.healthWarning
                else -> ink.ink2
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Memory",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                )
                Text(
                    text = pressureText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (pressureColor == ink.ink2) FontWeight.Normal else FontWeight.SemiBold,
                    color = pressureColor,
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = OtmFormat.bytes(overview.memory.usedBytes),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 30.sp,
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.5).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = ink.memory,
                )
                Text(
                    text = "of ${OtmFormat.bytes(overview.memory.physicalBytes)}, ${OtmFormat.percent(overview.memory.usedFraction)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }

            MemoryBreakdownBar(
                appBytes = overview.memory.appBytes,
                wiredBytes = overview.memory.wiredBytes,
                compressedBytes = overview.memory.compressedBytes,
                cachedBytes = overview.memory.cachedBytes,
                freeBytes = overview.memory.freeBytes,
                physicalBytes = overview.memory.physicalBytes,
                showCached = false,
                swapUsedBytes = overview.memory.swapUsedBytes,
            )
        }

        GlassRule()

        // 5. GPU & Power row (2 columns inside glass with vertical hairline)
        val powerPeak = overview.history.power.filter { it.isFinite() }.maxOrNull()?.takeIf { it > 0.0 }
            ?: overview.power.peakWatts?.takeIf { it.isFinite() && it > 0.0 }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clickable(onClick = onOpenPerformance),
        ) {
            ResourceCell(
                title = "GPU",
                meta = gpu?.coreCount?.let { "$it cores" } ?: "",
                value = gpu?.utilization?.let { OtmFormat.percent(it) } ?: "—",
                caption = gpu?.memoryInUseBytes?.let { "Memory ${OtmFormat.bytes(it)}" } ?: (gpu?.name ?: "No GPU"),
                color = ink.gpu,
                series = overview.history.gpu,
                fixedMax = 1.0,
                axisLabel = "100%",
                modifier = Modifier.weight(1f),
            )
            GlassRule(vertical = true)
            val thermalLabel = "Thermal ${overview.power.thermalState.lowercase(Locale.US)}"
            val thermalColor = when (overview.power.thermalState.lowercase(Locale.US)) {
                "critical", "serious" -> ink.healthProblem
                "fair" -> ink.healthWarning
                else -> ink.ink2
            }
            ResourceCell(
                title = "Power",
                meta = thermalLabel,
                metaColor = thermalColor,
                value = OtmFormat.watts(overview.power.systemWatts),
                caption = overview.power.battery?.let { bat ->
                    val state = if (bat.isPluggedIn) "Plugged in" else "Battery"
                    "$state ${bat.percent}%"
                } ?: (powerPeak?.let { "Peak ${OtmFormat.watts(it)}" } ?: "System draw"),
                color = ink.power,
                series = overview.history.power,
                fixedMax = null,
                axisLabel = powerPeak?.let { OtmFormat.watts(it) },
                modifier = Modifier.weight(1f),
            )
        }

        GlassRule()

        // 6. Disk & Network row (2 columns inside glass with vertical hairline)
        val diskPeak = maxOf(
            overview.history.diskRead.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            overview.history.diskWrite.filter { it.isFinite() }.maxOrNull() ?: 0.0,
        ).takeIf { it > 0.0 }
        val netPeak = maxOf(
            overview.history.networkIn.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            overview.history.networkOut.filter { it.isFinite() }.maxOrNull() ?: 0.0,
        ).takeIf { it > 0.0 }
        val primaryNet = overview.network.firstOrNull { it.isPrimary } ?: overview.network.firstOrNull()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clickable(onClick = onOpenPerformance),
        ) {
            DualResourceCell(
                title = "Disk",
                meta = if (overview.disks.size > 1) "${overview.disks.size} disks" else (overview.disks.firstOrNull()?.name ?: ""),
                primaryLabel = "Read",
                primaryValue = OtmFormat.rate(diskRead),
                primaryColor = ink.diskRead,
                secondaryLabel = "Write",
                secondaryValue = OtmFormat.rate(diskWrite),
                secondaryColor = ink.diskWrite,
                primarySeries = overview.history.diskRead,
                secondarySeries = overview.history.diskWrite,
                axisLabel = diskPeak?.let { OtmFormat.rate(it) },
                modifier = Modifier.weight(1f),
            )
            GlassRule(vertical = true)
            DualResourceCell(
                title = "Network",
                meta = primaryNet?.displayName ?: "",
                primaryLabel = "Down",
                primaryValue = OtmFormat.rate(netDown),
                primaryColor = ink.networkDown,
                secondaryLabel = "Up",
                secondaryValue = OtmFormat.rate(netUp),
                secondaryColor = ink.networkUp,
                primarySeries = overview.history.networkIn,
                secondarySeries = overview.history.networkOut,
                axisLabel = netPeak?.let { OtmFormat.rate(it) },
                modifier = Modifier.weight(1f),
            )
        }

        // 7. Storage strip inside the sheet (matching macOS StorageBand)
        if (primaryVolume != null) {
            GlassRule()
            StorageFootStrip(
                volumes = overview.volumes.take(2),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun ResourceCell(
    title: String,
    meta: String,
    value: String,
    caption: String,
    color: Color,
    series: List<Double>,
    fixedMax: Double?,
    axisLabel: String?,
    metaColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink.ink,
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = metaColor ?: ink.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                lineHeight = 26.sp,
                fontFeatureSettings = "tnum",
                letterSpacing = (-0.5).sp,
            ),
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = ink.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        LiveSparkline(
            values = series,
            color = color,
            fixedMax = fixedMax,
            gridRows = 1,
            topAxisLabel = axisLabel,
            trailingAxis = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        )
    }
}

@Composable
private fun DualResourceCell(
    title: String,
    meta: String,
    primaryLabel: String,
    primaryValue: String,
    primaryColor: Color,
    secondaryLabel: String,
    secondaryValue: String,
    secondaryColor: Color,
    primarySeries: List<Double>,
    secondarySeries: List<Double>,
    axisLabel: String?,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink.ink,
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = primaryValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.3).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = primaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                )
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    text = secondaryValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.3).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = secondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        LiveSparkline(
            values = primarySeries,
            color = primaryColor,
            secondaryValues = secondarySeries,
            secondaryColor = secondaryColor,
            secondaryDashed = true,
            fixedMax = null,
            gridRows = 1,
            topAxisLabel = axisLabel,
            trailingAxis = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        )
    }
}

@Composable
private fun StorageFootStrip(
    volumes: List<CompanionVolume>,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        volumes.forEach { vol ->
            val usedFrac = if (vol.totalBytes > 0L) {
                (vol.usedBytes.toDouble() / vol.totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
            } else {
                0f
            }
            val barColor = if (usedFrac > 0.90f) ink.healthProblem else ink.diskRead
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = vol.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ink.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                InstrumentLevelBar(
                    fraction = usedFrac,
                    color = barColor,
                    height = 6.dp,
                )
                Text(
                    text = "${OtmFormat.bytes(vol.availableBytes)} free of ${OtmFormat.bytes(vol.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TopProcessesGlassCard(
    overview: CompanionOverview,
    onOpenProcesses: () -> Unit,
) {
    val ink = OtmTheme.ink
    val topProcs = overview.topProcesses.take(6)
    val maxCpu = maxOf(100.0, topProcs.maxOfOrNull { it.cpuPercent } ?: 100.0)

    GlassCard(
        onClick = onOpenProcesses,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Top Processes",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink.ink,
            )
            Text(
                text = "${overview.processCount} procs · ${overview.threadCount} threads ›",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
        }
        topProcs.forEachIndexed { index, proc ->
            GlassRule()
            val frac = (proc.cpuPercent / maxCpu).coerceIn(0.0, 1.0).toFloat()
            val heatColor = when {
                proc.cpuPercent >= 90.0 -> ink.healthProblem
                proc.cpuPercent >= 50.0 -> ink.healthWarning
                else -> ink.cpu
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (frac >= 0.01f) {
                            val washAlpha = (if (ink.isDark) 0.05f else 0.05f) + 0.13f * frac
                            drawRect(color = heatColor.copy(alpha = washAlpha))
                            val barW = (size.width * frac).coerceAtLeast(4.dp.toPx())
                            drawRoundRect(
                                color = heatColor.copy(alpha = 0.85f),
                                topLeft = Offset(0f, size.height - 2.dp.toPx()),
                                size = Size(barW, 2.dp.toPx()),
                                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                            )
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = proc.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = ink.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = OtmFormat.processCpu(proc.cpuPercent),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = if (proc.cpuPercent >= 5.0) heatColor else ink.ink,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = OtmFormat.bytes(proc.memoryBytes),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                        modifier = Modifier.width(64.dp),
                    )
                }
            }
        }
    }
}
