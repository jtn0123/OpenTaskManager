package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.ChartLegendItem
import com.jtn.opentaskmanager.ui.components.ChartLegendRow
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.MemoryBreakdownBar
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.OtmCardDefaults
import com.jtn.opentaskmanager.ui.theme.OtmColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PerformanceScreen(
    ui: CompanionUiState,
    onSelectHistoryRange: (String) -> Unit,
    onTriggerBenchmark: (kind: String, action: String) -> Unit,
) {
    val overview = ui.overview
    if (overview == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val benchmarks = ui.benchmarks
    val controlsAllowed = benchmarks?.controlsAllowed ?: overview.controlsAllowed

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            val loadStr = overview.cpu.loadAverage
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { String.format(Locale.US, "%.2f", it) }
            GraphSectionCard(
                title = "CPU",
                headlineValue = OtmFormat.percent(overview.cpu.usage),
                subtitle = buildString {
                    append("${overview.cpu.physicalCores}P / ${overview.cpu.logicalCores}L cores")
                    if (loadStr != null) append(" · Load $loadStr")
                },
                color = OtmColors.Cpu,
                values = overview.history.cpu,
                fixedMax = 1.0,
                topAxisLabel = "100%",
                bottomAxisLabel = "0%",
                legendItems = listOf(
                    ChartLegendItem("User", OtmFormat.percent(overview.cpu.user), OtmColors.Cpu),
                    ChartLegendItem("System", OtmFormat.percent(overview.cpu.system), OtmColors.Power),
                ),
            ) {
                if (overview.cpu.coreUsage.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Per-Core Activity",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "${overview.cpu.coreUsage.size} threads",
                            style = MaterialTheme.typography.labelSmall.copy(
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

        item {
            val pressureColor = when (overview.memory.pressure.lowercase(Locale.US)) {
                "critical" -> OtmColors.HealthProblem
                "warn", "warning" -> OtmColors.HealthWarning
                else -> OtmColors.HealthOk
            }
            GraphSectionCard(
                title = "Memory",
                headlineValue = "${OtmFormat.bytes(overview.memory.usedBytes)} / ${OtmFormat.bytes(overview.memory.physicalBytes)}",
                subtitle = buildString {
                    append("${OtmFormat.percent(overview.memory.usedFraction)} used")
                    if (overview.memory.swapUsedBytes > 0L) {
                        append(" · Swap ${OtmFormat.bytes(overview.memory.swapUsedBytes)}")
                    } else {
                        append(" · Swap 0 B")
                    }
                },
                color = OtmColors.Memory,
                values = overview.history.memory,
                fixedMax = 1.0,
                topAxisLabel = "100%",
                bottomAxisLabel = "0%",
                badge = {
                    StatusPill(
                        text = OtmFormat.humanStatus(overview.memory.pressure),
                        color = pressureColor,
                    )
                },
            ) {
                Spacer(Modifier.height(4.dp))
                MemoryBreakdownBar(
                    appBytes = overview.memory.appBytes,
                    wiredBytes = overview.memory.wiredBytes,
                    compressedBytes = overview.memory.compressedBytes,
                    cachedBytes = overview.memory.cachedBytes,
                    freeBytes = overview.memory.freeBytes,
                    physicalBytes = overview.memory.physicalBytes,
                )
            }
        }

        overview.gpus.firstOrNull()?.let { gpu ->
            item {
                GraphSectionCard(
                    title = "GPU",
                    headlineValue = gpu.utilization?.let { OtmFormat.percent(it) } ?: "—",
                    subtitle = listOfNotNull(
                        gpu.name,
                        gpu.coreCount?.let { "$it cores" },
                        gpu.frequencyMHz?.let { "${it.toInt()} MHz" },
                        gpu.memoryInUseBytes?.let { "VRAM ${OtmFormat.bytes(it)}" },
                    ).joinToString(" · "),
                    color = OtmColors.Gpu,
                    values = overview.history.gpu,
                    fixedMax = 1.0,
                    topAxisLabel = "100%",
                    bottomAxisLabel = "0%",
                    legendItems = listOf(
                        ChartLegendItem(
                            label = "Utilization",
                            value = gpu.utilization?.let { OtmFormat.percent(it) } ?: "—",
                            color = OtmColors.Gpu,
                        ),
                    ),
                )
            }
        }

        item {
            val read = overview.disks.sumOf { it.readBytesPerSec }
            val write = overview.disks.sumOf { it.writeBytesPerSec }
            val diskPeak = maxOf(
                overview.history.diskRead.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.diskWrite.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }
            GraphSectionCard(
                title = "Disk I/O",
                headlineValue = OtmFormat.rate(read + write),
                subtitle = overview.disks.firstOrNull()?.name ?: "Internal storage",
                color = OtmColors.Disk,
                values = overview.history.diskRead,
                secondaryValues = overview.history.diskWrite,
                secondaryColor = OtmColors.Power,
                fixedMax = null,
                topAxisLabel = diskPeak?.let { OtmFormat.rate(it) },
                bottomAxisLabel = "0 B/s",
                legendItems = listOf(
                    ChartLegendItem("Read", OtmFormat.rate(read), OtmColors.Disk),
                    ChartLegendItem("Write", OtmFormat.rate(write), OtmColors.Power),
                ),
            )
        }

        item {
            val rx = overview.network.sumOf { it.receivedBytesPerSec }
            val tx = overview.network.sumOf { it.sentBytesPerSec }
            val netPeak = maxOf(
                overview.history.networkIn.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.networkOut.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }
            GraphSectionCard(
                title = "Network",
                headlineValue = OtmFormat.rate(rx + tx),
                subtitle = overview.network.firstOrNull { it.isPrimary }?.let { "${it.displayName} (${it.name})" }
                    ?: overview.network.firstOrNull()?.displayName ?: "Network",
                color = OtmColors.Network,
                values = overview.history.networkIn,
                secondaryValues = overview.history.networkOut,
                secondaryColor = OtmColors.Memory,
                fixedMax = null,
                topAxisLabel = netPeak?.let { OtmFormat.rate(it) },
                bottomAxisLabel = "0 B/s",
                legendItems = listOf(
                    ChartLegendItem("In", OtmFormat.rate(rx), OtmColors.Network),
                    ChartLegendItem("Out", OtmFormat.rate(tx), OtmColors.Memory),
                ),
            )
        }

        item {
            val thermalColor = when (overview.power.thermalState.lowercase(Locale.US)) {
                "critical", "serious" -> OtmColors.HealthProblem
                "fair" -> OtmColors.HealthWarning
                else -> OtmColors.HealthOk
            }
            val powerPeak = overview.history.power
                .filter { it.isFinite() }
                .maxOrNull()
                ?.takeIf { it > 0.0 }
                ?: overview.power.peakWatts?.takeIf { it.isFinite() && it > 0.0 }
            val rails = listOfNotNull(
                overview.power.cpuWatts?.let { "CPU ${OtmFormat.watts(it)}" },
                overview.power.gpuWatts?.let { "GPU ${OtmFormat.watts(it)}" },
                overview.power.aneWatts?.let { "ANE ${OtmFormat.watts(it)}" },
                overview.power.dramWatts?.let { "DRAM ${OtmFormat.watts(it)}" },
            )
            GraphSectionCard(
                title = "Power",
                headlineValue = OtmFormat.watts(overview.power.systemWatts),
                subtitle = if (rails.isNotEmpty()) rails.joinToString(" · ") else "System package power",
                color = OtmColors.Power,
                values = overview.history.power,
                fixedMax = null,
                topAxisLabel = powerPeak?.let { OtmFormat.watts(it) },
                bottomAxisLabel = "0 W",
                badge = {
                    StatusPill(
                        text = OtmFormat.humanStatus(overview.power.thermalState),
                        color = thermalColor,
                    )
                },
                legendItems = buildList {
                    add(ChartLegendItem("System", OtmFormat.watts(overview.power.systemWatts), OtmColors.Power))
                    if (powerPeak != null) {
                        add(ChartLegendItem("Peak", OtmFormat.watts(powerPeak), OtmColors.Disk))
                    }
                },
            )
        }

        item {
            Card(
                colors = OtmCardDefaults.colors(),
                shape = OtmCardDefaults.Shape,
                border = OtmCardDefaults.border(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Flight Recorder History",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            ui.historyRange.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            color = OtmColors.Cpu,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("1h", "6h", "24h", "7d").forEach { range ->
                            FilterChip(
                                selected = ui.historyRange == range,
                                onClick = { onSelectHistoryRange(range) },
                                label = {
                                    Text(
                                        range,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontFeatureSettings = "tnum",
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    val history = ui.flightHistory
                    if (history == null) {
                        Text(
                            "Loading flight recorder history…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (!history.available) {
                        Text(
                            history.recorderFailure ?: "Flight recorder is unavailable on this Mac.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        history.recorderFailure?.let { err ->
                            Text(
                                "Recorder warning: $err",
                                style = MaterialTheme.typography.bodySmall,
                                color = OtmColors.HealthWarning,
                            )
                        }
                        Text(
                            "Recorded ${OtmFormat.uptime(history.recordedSeconds)} · ${history.points.size} buckets (${history.bucketSeconds.toInt()}s)",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val cpuPts = history.points.mapNotNull { it.cpu }
                        val memPts = history.points.mapNotNull { it.memory }
                        if (cpuPts.size >= 2) {
                            val pairedMem = memPts.takeIf { it.size == cpuPts.size }
                            ChartLegendRow(
                                items = buildList {
                                    add(
                                        ChartLegendItem(
                                            label = "CPU",
                                            value = OtmFormat.percent(cpuPts.last()),
                                            color = OtmColors.Cpu,
                                        ),
                                    )
                                    if (pairedMem != null && pairedMem.isNotEmpty()) {
                                        add(
                                            ChartLegendItem(
                                                label = "Memory",
                                                value = OtmFormat.percent(pairedMem.last()),
                                                color = OtmColors.Memory,
                                            ),
                                        )
                                    }
                                },
                            )
                            LiveSparkline(
                                values = cpuPts,
                                color = OtmColors.Cpu,
                                secondaryValues = pairedMem,
                                secondaryColor = OtmColors.Memory,
                                fixedMax = 1.0,
                                topAxisLabel = "100%",
                                bottomAxisLabel = "0%",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(94.dp),
                            )
                        }
                        if (history.events.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Recent Mac Events",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${history.events.size} logged",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                            val recentEvents = history.events.take(8)
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                recentEvents.forEach { ev ->
                                    val time = timeFmt.format(Date(ev.timestampMs))
                                    val kindLabel = OtmFormat.humanEventKind(ev.kind)
                                    val badgeColor = eventKindColor(ev.kind)
                                    val bodyText = listOf(ev.name, ev.detail)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · ")
                                        .ifBlank {
                                            when (ev.kind.trim()) {
                                                "sleep" -> "Mac went to sleep"
                                                "wake" -> "Mac woke up"
                                                "networkChanged" -> "Network disconnected"
                                                else -> ""
                                            }
                                        }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = time,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        StatusPill(text = kindLabel, color = badgeColor)
                                        if (bodyText.isNotBlank()) {
                                            Text(
                                                text = bodyText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = OtmCardDefaults.colors(),
                shape = OtmCardDefaults.Shape,
                border = OtmCardDefaults.border(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Benchmarks & Speed Tests",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!controlsAllowed) {
                        Text(
                            "Enable \"Allow remote actions\" in OpenTaskManager Settings on your Mac to start benchmarks remotely.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }

                    val active = benchmarks?.activeTasks ?: overview.activeTasks
                    val items = listOf(
                        BenchmarkRowSpec("cpu", "CPU Benchmark", OtmColors.Cpu, active.cpuBenchmarkRunning),
                        BenchmarkRowSpec("gpu", "GPU Benchmark", OtmColors.Gpu, active.gpuBenchmarkRunning),
                        BenchmarkRowSpec("disk", "Disk Speed Test", OtmColors.Disk, active.diskSpeedRunning),
                        BenchmarkRowSpec("network", "Internet Quality", OtmColors.Network, active.networkQualityRunning),
                    )
                    items.forEachIndexed { idx, spec ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        }
                        val latest = benchmarks?.results?.firstOrNull { it.kind == spec.kind }
                        val failure = benchmarks?.failures?.get(spec.kind)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(spec.accent),
                                    )
                                    Text(
                                        spec.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = when {
                                        spec.running -> "Running on Mac…"
                                        failure != null -> "Failed: $failure"
                                        latest != null -> latest.detail
                                        else -> "No saved run yet"
                                    },
                                    style = if (latest != null && !spec.running && failure == null) {
                                        MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontFeatureSettings = "tnum",
                                        )
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    color = when {
                                        failure != null -> MaterialTheme.colorScheme.error
                                        spec.running -> spec.accent
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 14.dp),
                                )
                            }
                            if (spec.running) {
                                OutlinedButton(
                                    onClick = { onTriggerBenchmark(spec.kind, "cancel") },
                                    enabled = controlsAllowed,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        OtmColors.HealthProblem.copy(alpha = if (controlsAllowed) 0.65f else 0.25f),
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OtmColors.HealthProblem),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Text("Stop", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Button(
                                    onClick = { onTriggerBenchmark(spec.kind, "start") },
                                    enabled = controlsAllowed,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Text("Run", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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

private data class BenchmarkRowSpec(
    val kind: String,
    val label: String,
    val accent: Color,
    val running: Boolean,
)

private fun eventKindColor(kind: String): Color = when (kind.trim()) {
    "spike" -> OtmColors.HealthProblem
    "processBusy" -> OtmColors.HealthWarning
    "appLaunched", "processStarted", "wake" -> OtmColors.Gpu
    "appQuit", "processExited", "endedByApp" -> OtmColors.Power
    "networkChanged" -> OtmColors.Network
    "sleep" -> OtmColors.Memory
    else -> OtmColors.Cpu
}

@Composable
private fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = color,
        maxLines = 1,
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.15f))
            .border(0.75.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun GraphSectionCard(
    title: String,
    headlineValue: String,
    subtitle: String,
    color: Color,
    values: List<Double>,
    fixedMax: Double?,
    topAxisLabel: String? = null,
    bottomAxisLabel: String? = null,
    secondaryValues: List<Double>? = null,
    secondaryColor: Color? = null,
    legendItems: List<ChartLegendItem> = emptyList(),
    badge: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    Card(
        colors = OtmCardDefaults.colors(),
        shape = OtmCardDefaults.Shape,
        border = OtmCardDefaults.border(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    badge?.invoke()
                }
                Text(
                    headlineValue,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (legendItems.isNotEmpty()) {
                ChartLegendRow(items = legendItems)
            }
            LiveSparkline(
                values = values,
                color = color,
                fixedMax = fixedMax,
                secondaryValues = secondaryValues,
                secondaryColor = secondaryColor,
                topAxisLabel = topAxisLabel,
                bottomAxisLabel = bottomAxisLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            )
            extra?.invoke()
        }
    }
}
