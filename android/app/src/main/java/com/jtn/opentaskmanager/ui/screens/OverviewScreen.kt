package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.Metric
import com.jtn.opentaskmanager.ui.MonitorStatus
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.InstrumentLevelBar
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.MemoryBreakdownBar
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.components.TraceKey
import com.jtn.opentaskmanager.ui.components.lastReading
import com.jtn.opentaskmanager.ui.components.processMeter
import com.jtn.opentaskmanager.ui.components.readingText
import com.jtn.opentaskmanager.ui.components.usageLevel
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme

@Composable
fun OverviewScreen(
    listState: LazyListState,
    ui: CompanionUiState,
    onTogglePause: (Boolean) -> Unit,
    onOpenProcesses: (CompanionProcess?) -> Unit,
    onOpenPerformance: (Metric) -> Unit,
) {
    val overview = ui.overview ?: return
    val ink = OtmTheme.ink
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Keep the first scroll anchor stable when the notice gives way to the live status.
        item("metrics") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ui.connectionError == null) {
                    StatusCard(
                        overview, ui.monitorStatus, ui.canControl, ui.sendingAction, onTogglePause, onOpenProcesses,
                    )
                }
                MetricGrid(overview, onOpenPerformance)
            }
        }
        item("details") {
            GlassCard {
                if (overview.cpu.coreUsage.isNotEmpty()) {
                    Column(
                        modifier = Modifier.metricLink(Metric.CPU, onOpenPerformance).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DetailHeading("CPU cores", "${overview.cpu.coreUsage.size} logical")
                        CoreUsageBars(
                            coreUsage = overview.cpu.coreUsage,
                            color = ink.cpu,
                            tiers = overview.cpu.tiers,
                            height = 44.dp,
                        )
                    }
                    GlassRule()
                }
                val mem = overview.memory
                Column(
                    modifier = Modifier.metricLink(Metric.MEMORY, onOpenPerformance).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DetailHeading("Memory use", OtmFormat.bytes(mem.physicalBytes) + " total")
                    MemoryBreakdownBar(
                        appBytes = mem.appBytes,
                        wiredBytes = mem.wiredBytes,
                        compressedBytes = mem.compressedBytes,
                        cachedBytes = mem.cachedBytes,
                        freeBytes = mem.freeBytes,
                        physicalBytes = mem.physicalBytes,
                        swapUsedBytes = mem.swapUsedBytes,
                    )
                }
                if (overview.volumes.isNotEmpty()) {
                    GlassRule()
                    StorageFootStrip(
                        volumes = overview.volumes.sortedByDescending { it.isRoot }.take(2),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
        if (overview.topProcesses.isNotEmpty()) {
            item("topProcesses") { TopProcessesGlassCard(overview, onOpenProcesses) }
        }
    }
}

@Composable
private fun StatusCard(
    overview: CompanionOverview,
    status: MonitorStatus,
    canControl: Boolean,
    sendingAction: Boolean,
    onTogglePause: (Boolean) -> Unit,
    onOpenProcesses: (CompanionProcess?) -> Unit,
) {
    val ink = OtmTheme.ink
    val (title, color) = when {
        status == MonitorStatus.PAUSED -> "Monitoring paused" to ink.healthWarning
        status != MonitorStatus.LIVE -> "Saved readings" to ink.ink2
        overview.health.level == "problem" -> "Under strain" to ink.healthProblem
        overview.health.level == "warning" -> "Working hard" to ink.healthWarning
        else -> "Running easy" to ink.healthOk
    }
    GlassCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.5).sp),
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
                if (canControl) {
                    TextButton(
                        onClick = { onTogglePause(!overview.isPaused) },
                        enabled = !sendingAction,
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Icon(
                            if (overview.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            tint = ink.ink2,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (overview.isPaused) "Resume" else "Pause", color = ink.ink2)
                    }
                }
            }
            if (status == MonitorStatus.PAUSED || status == MonitorStatus.CACHED) {
                Text(lastReading(overview.timestampMs), style = MaterialTheme.typography.bodySmall, color = ink.ink2)
            }
            if (status == MonitorStatus.LIVE) {
                overview.health.findings.forEach { finding ->
                    Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val accent = if (finding.severity == "problem") ink.healthProblem else ink.healthWarning
                        Box(Modifier.padding(top = 6.dp).size(6.dp).background(accent, CircleShape))
                        Column {
                            Text(finding.title, style = MaterialTheme.typography.titleSmall, color = ink.ink)
                            Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = ink.ink2)
                        }
                    }
                }
                overview.activeTasks.activeDescription?.let { task ->
                    Text("Running on Mac · $task", style = MaterialTheme.typography.bodyMedium, color = ink.ink)
                }
                if (overview.topProcesses.isEmpty() && overview.health.findings.isEmpty()) {
                    Text(overview.health.headline, style = MaterialTheme.typography.bodySmall, color = ink.ink2)
                }
            }
        }
        val leader = overview.topProcesses.firstOrNull()
        if (leader != null && status == MonitorStatus.LIVE) {
            GlassRule()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Inspect process") { onOpenProcesses(leader) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val cores = overview.cpu.logicalCores
                val share = if (cores > 0) OtmFormat.systemCpuShare(leader.cpuPercent, cores) + " of total" else ""
                if (LocalDensity.current.fontScale > 1.35f) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOf("Top CPU", share).filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.ink2,
                        )
                        Text(leader.displayName, style = MaterialTheme.typography.titleSmall, color = ink.ink)
                    }
                } else {
                    Text("Top CPU", style = MaterialTheme.typography.bodySmall, color = ink.ink2)
                    Text(
                        leader.displayName,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = ink.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(share, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = ink.ink2)
                }
                DisclosureArrow()
            }
        }
    }
}

@Composable
private fun MetricGrid(overview: CompanionOverview, onOpen: (Metric) -> Unit) {
    val ink = OtmTheme.ink
    val gpu = overview.gpus.firstOrNull()
    val power = overview.power
    val history = overview.history
    // The Mac sends series for the first hardware disk and its primary network interface.
    val disk = overview.disks.firstOrNull()
    val network = overview.network.firstOrNull { it.isPrimary } ?: overview.network.firstOrNull()
    val pressure = overview.memory.pressure.lowercase()
    val thermal = power.thermalState.lowercase()
    GlassCard {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 310.dp * LocalDensity.current.fontScale
            Column {
                MetricPair(stacked, first = { modifier ->
                    MetricCell(
                        metric = Metric.CPU,
                        value = OtmFormat.percent(overview.cpu.usage),
                        detail = overview.cpu.logicalCores.takeIf { it > 0 }?.let { "Across $it cores" } ?: "Total usage",
                        color = ink.cpu,
                        series = history.cpu,
                        max = 1.0,
                        modifier = modifier,
                        onOpen = onOpen,
                    )
                }) { modifier ->
                    MetricCell(
                        metric = Metric.MEMORY,
                        value = OtmFormat.bytes(overview.memory.usedBytes),
                        detail = "${OtmFormat.percent(overview.memory.usedFraction)} · $pressure pressure",
                        detailColor = when (pressure) {
                            "critical" -> ink.healthProblem
                            "warning", "warn" -> ink.healthWarning
                            else -> ink.ink2
                        },
                        color = ink.memory,
                        series = history.memory,
                        max = 1.0,
                        modifier = modifier,
                        onOpen = onOpen,
                    )
                }
                GlassRule()
                MetricPair(stacked, first = { modifier ->
                    MetricCell(
                        metric = Metric.GPU,
                        value = gpu?.utilization?.let(OtmFormat::percent) ?: "—",
                        detail = gpu?.memoryInUseBytes?.let { "${OtmFormat.bytes(it)} in use" }
                            ?: gpu?.name ?: "No GPU reported",
                        color = ink.gpu,
                        series = history.gpu,
                        max = 1.0,
                        modifier = modifier,
                        onOpen = onOpen.takeIf { gpu != null },
                    )
                }) { modifier ->
                    MetricCell(
                        metric = Metric.POWER,
                        value = OtmFormat.watts(power.systemWatts),
                        detail = when {
                            thermal != "nominal" -> "Thermal · $thermal"
                            power.battery == null -> "Thermal · nominal"
                            power.battery.isCharging -> "${power.battery.percent}% · charging"
                            power.battery.isPluggedIn -> "${power.battery.percent}% · plugged in"
                            else -> "${power.battery.percent}% · on battery"
                        },
                        detailColor = when (thermal) {
                            "fair" -> ink.healthWarning
                            "serious", "critical" -> ink.healthProblem
                            else -> ink.ink2
                        },
                        color = ink.power,
                        series = history.power,
                        modifier = modifier,
                        onOpen = onOpen,
                    )
                }
                GlassRule()
                MetricPair(stacked, first = { modifier ->
                    RateCell(
                        Metric.DISK, "Read", "Write", disk?.readBytesPerSec, disk?.writeBytesPerSec,
                        ink.diskRead, ink.diskWrite, history.diskRead, history.diskWrite, modifier, onOpen,
                    )
                }) { modifier ->
                    RateCell(
                        Metric.NETWORK, "Down", "Up", network?.receivedBytesPerSec, network?.sentBytesPerSec,
                        ink.networkDown, ink.networkUp, history.networkIn, history.networkOut, modifier, onOpen,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricPair(
    stacked: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        first(Modifier.fillMaxWidth())
        GlassRule()
        second(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            first(Modifier.weight(1f).fillMaxHeight())
            GlassRule(vertical = true)
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private fun Modifier.metricLink(metric: Metric, onOpen: ((Metric) -> Unit)?): Modifier =
    if (onOpen == null) this else fillMaxWidth().clickable(
        role = Role.Button,
        onClickLabel = "Open ${metric.label} details",
        onClick = { onOpen(metric) },
    )

@Composable
private fun DisclosureArrow() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.size(17.dp),
        tint = OtmTheme.ink.ink2,
    )
}

@Composable
private fun DetailHeading(label: String, meta: String = "", disclosure: Boolean = true) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = ink.ink,
            fontWeight = FontWeight.SemiBold,
        )
        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelMedium, color = ink.ink2)
        if (disclosure) DisclosureArrow()
    }
}

@Composable
private fun MetricCell(
    metric: Metric,
    value: String,
    detail: String,
    color: Color,
    series: List<Double>,
    modifier: Modifier,
    onOpen: ((Metric) -> Unit)?,
    max: Double? = null,
    detailColor: Color = OtmTheme.ink.ink2,
) {
    Column(
        modifier = modifier.metricLink(metric, onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        DetailHeading(metric.label, disclosure = onOpen != null)
        Text(
            readingText(value),
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum", letterSpacing = (-0.6).sp),
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor)
        Spacer(Modifier.weight(1f, fill = false))
        if (onOpen != null) {
            LiveSparkline(
                values = series,
                color = color,
                fixedMax = max,
                gridRows = 1,
                modifier = Modifier.fillMaxWidth().height(40.dp),
            )
        }
    }
}

@Composable
private fun RateCell(
    metric: Metric,
    firstLabel: String,
    secondLabel: String,
    first: Double?,
    second: Double?,
    color: Color,
    secondaryColor: Color,
    series: List<Double>,
    secondary: List<Double>,
    modifier: Modifier,
    onOpen: (Metric) -> Unit,
) {
    Column(
        modifier = modifier.metricLink(metric, onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        DetailHeading(metric.label)
        RateLine(firstLabel, first, color, dashed = false)
        RateLine(secondLabel, second, secondaryColor, dashed = true)
        LiveSparkline(
            values = series,
            color = color,
            secondaryValues = secondary,
            secondaryColor = secondaryColor,
            gridRows = 1,
            modifier = Modifier.fillMaxWidth().height(40.dp),
        )
    }
}

@Composable
private fun RateLine(label: String, rate: Double?, color: Color, dashed: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        TraceKey(color, dashed)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = OtmTheme.ink.ink2)
        Text(
            readingText(rate?.let(OtmFormat::rate) ?: "—", unitScale = 0.85f),
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

@Composable
private fun StorageFootStrip(
    volumes: List<CompanionVolume>,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    FlowRow(
        modifier = modifier,
        maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.15f) 1 else 2,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        volumes.forEach { vol ->
            val usage = vol.usageLevel(ink)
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
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                    )
                    Text(
                        text = usage.percent,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = usage.color,
                    )
                }
                InstrumentLevelBar(
                    fraction = usage.fraction,
                    color = usage.color,
                    height = 6.dp,
                )
                Text(
                    text = if (usage.fraction == null) {
                        "Capacity unavailable"
                    } else {
                        "${OtmFormat.bytes(vol.availableBytes)} free of ${OtmFormat.bytes(vol.totalBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                )
            }
        }
    }
}

@Composable
private fun TopProcessesGlassCard(
    overview: CompanionOverview,
    onOpenProcesses: (CompanionProcess?) -> Unit,
) {
    val ink = OtmTheme.ink
    val topProcs = overview.topProcesses.take(6)
    val largeText = LocalDensity.current.fontScale > 1.3f
    val figureStyle = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    val maxCpu = maxOf(1.0, topProcs.maxOfOrNull { it.cpuPercent } ?: 1.0)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "View all processes") { onOpenProcesses(null) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            DetailHeading("Top processes", "View all")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val separator = if (largeText) "\n" else " · "
                Text(
                    "${overview.processCount} processes$separator${overview.threadCount} threads",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                )
                Text("CPU share", style = MaterialTheme.typography.labelSmall, color = ink.ink2)
            }
        }
        topProcs.forEach { proc ->
            GlassRule()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Inspect process") { onOpenProcesses(proc) }
                    .heightIn(min = 48.dp)
                    .processMeter((proc.cpuPercent / maxCpu).toFloat(), ink.cpu)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val memory = OtmFormat.bytes(proc.memoryBytes)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = proc.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = ink.ink,
                        maxLines = if (largeText) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (largeText) Text(memory, style = figureStyle, color = ink.ink2)
                }
                if (!largeText) Text(memory, style = figureStyle, color = ink.ink2)
                Text(
                    text = OtmFormat.systemCpuShare(proc.cpuPercent, overview.cpu.logicalCores),
                    style = figureStyle,
                    color = ink.cpu,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(48.dp * LocalDensity.current.fontScale),
                )
            }
        }
    }
}
