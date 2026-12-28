package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.ChartLegendItem
import com.jtn.opentaskmanager.ui.components.ChartLegendRow
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.GraphKeySquare
import com.jtn.opentaskmanager.ui.components.InstrumentLevelBar
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.MemoryBreakdownBar
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PerformanceScreen(
    ui: CompanionUiState,
    onSelectHistoryRange: (String) -> Unit,
    onTriggerBenchmark: (kind: String, action: String) -> Unit,
) {
    val ink = OtmTheme.ink
    val overview = ui.overview
    if (overview == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ink.lamp)
        }
        return
    }
    val benchmarks = ui.benchmarks
    val controlsAllowed = benchmarks?.controlsAllowed ?: overview.controlsAllowed

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // CPU
        item {
            Spacer(Modifier.height(2.dp))
            val loadStr = overview.cpu.loadAverage
                .takeIf { it.isNotEmpty() }
                ?.joinToString(" ") { String.format(Locale.US, "%.2f", it) }
            DeviceGlassCard(
                title = "CPU",
                rightMeta = overview.chipName,
                heroValue = OtmFormat.percent(overview.cpu.usage),
                levelFraction = overview.cpu.usage.toFloat().coerceIn(0f, 1f),
                levelCaption = buildString {
                    append("busy · ${overview.cpu.logicalCores} CPUs")
                    if (loadStr != null) append(" · load $loadStr")
                },
                color = ink.cpu,
                values = overview.history.cpu,
                fixedMax = 1.0,
                topAxisLabel = "100%",
                midAxisLabel = "50%",
                bottomAxisLabel = "0%",
                legendItems = listOf(
                    ChartLegendItem("User", OtmFormat.percent(overview.cpu.user), ink.cpu),
                    ChartLegendItem("System", OtmFormat.percent(overview.cpu.system), ink.memoryWired),
                ),
            ) {
                if (overview.cpu.coreUsage.isNotEmpty()) {
                    GlassRule()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Per-core utilization",
                                style = MaterialTheme.typography.labelMedium,
                                color = ink.ink2,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "${overview.cpu.physicalCores}P / ${overview.cpu.logicalCores}L",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = ink.ink2,
                            )
                        }
                        CoreUsageBars(
                            coreUsage = overview.cpu.coreUsage,
                            color = ink.cpu,
                            tiers = overview.cpu.tiers,
                            height = 44.dp,
                        )
                    }
                }
            }
        }

        // Memory
        item {
            val pressureColor = when (overview.memory.pressure.lowercase(Locale.US)) {
                "critical" -> ink.healthProblem
                "warn", "warning" -> ink.healthWarning
                else -> ink.healthOk
            }
            DeviceGlassCard(
                title = "Memory",
                rightMeta = OtmFormat.humanStatus(overview.memory.pressure),
                rightMetaColor = pressureColor,
                heroValue = OtmFormat.bytes(overview.memory.usedBytes),
                levelFraction = overview.memory.usedFraction.toFloat().coerceIn(0f, 1f),
                levelCaption = "of ${OtmFormat.bytes(overview.memory.physicalBytes)} in use (${OtmFormat.percent(overview.memory.usedFraction)})",
                color = ink.memory,
                values = overview.history.memory,
                fixedMax = 1.0,
                topAxisLabel = "100%",
                midAxisLabel = "50%",
                bottomAxisLabel = "0%",
            ) {
                GlassRule()
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    MemoryBreakdownBar(
                        appBytes = overview.memory.appBytes,
                        wiredBytes = overview.memory.wiredBytes,
                        compressedBytes = overview.memory.compressedBytes,
                        cachedBytes = overview.memory.cachedBytes,
                        freeBytes = overview.memory.freeBytes,
                        physicalBytes = overview.memory.physicalBytes,
                        showCached = true,
                        swapUsedBytes = overview.memory.swapUsedBytes,
                    )
                }
            }
        }

        // GPU
        overview.gpus.firstOrNull()?.let { gpu ->
            item {
                val gpuMeta = listOfNotNull(
                    gpu.coreCount?.let { "$it cores" },
                    gpu.frequencyMHz?.let { "${it.toInt()} MHz" },
                ).joinToString(" · ")
                DeviceGlassCard(
                    title = "GPU",
                    rightMeta = gpu.name,
                    heroValue = gpu.utilization?.let { OtmFormat.percent(it) } ?: "—",
                    levelFraction = gpu.utilization?.toFloat()?.coerceIn(0f, 1f),
                    levelCaption = listOfNotNull(
                        gpuMeta.takeIf { it.isNotBlank() },
                        gpu.memoryInUseBytes?.let { "Memory ${OtmFormat.bytes(it)}" },
                    ).joinToString(" · ").ifBlank { "GPU utilization" },
                    color = ink.gpu,
                    values = overview.history.gpu,
                    fixedMax = 1.0,
                    topAxisLabel = "100%",
                    midAxisLabel = "50%",
                    bottomAxisLabel = "0%",
                )
            }
        }

        // Disk I/O
        item {
            val read = overview.disks.sumOf { it.readBytesPerSec }
            val write = overview.disks.sumOf { it.writeBytesPerSec }
            val diskPeak = maxOf(
                overview.history.diskRead.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.diskWrite.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }
            val active = overview.disks.maxOfOrNull { it.activeFraction }?.toFloat()?.coerceIn(0f, 1f)
            DeviceGlassCard(
                title = "Disk I/O",
                rightMeta = overview.disks.firstOrNull()?.name ?: "Storage",
                heroValue = OtmFormat.rate(read + write),
                levelFraction = active,
                levelCaption = if (diskPeak != null) "read and write · recent peak ${OtmFormat.rate(diskPeak)}" else "read and write throughput",
                color = ink.diskRead,
                values = overview.history.diskRead,
                secondaryValues = overview.history.diskWrite,
                secondaryColor = ink.diskWrite,
                fixedMax = null,
                topAxisLabel = diskPeak?.let { OtmFormat.rate(it) },
                bottomAxisLabel = "0 B/s",
                legendItems = listOf(
                    ChartLegendItem("Read", OtmFormat.rate(read), ink.diskRead),
                    ChartLegendItem("Write (dashed)", OtmFormat.rate(write), ink.diskWrite),
                ),
            )
        }

        // Network
        item {
            val rx = overview.network.sumOf { it.receivedBytesPerSec }
            val tx = overview.network.sumOf { it.sentBytesPerSec }
            val netPeak = maxOf(
                overview.history.networkIn.filter { it.isFinite() }.maxOrNull() ?: 0.0,
                overview.history.networkOut.filter { it.isFinite() }.maxOrNull() ?: 0.0,
            ).takeIf { it > 0.0 }
            val primaryNet = overview.network.firstOrNull { it.isPrimary } ?: overview.network.firstOrNull()
            val levelFrac = if (netPeak != null && netPeak > 0.0) {
                ((rx + tx) / (netPeak * 1.1)).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            DeviceGlassCard(
                title = primaryNet?.displayName ?: "Network",
                rightMeta = primaryNet?.name ?: "",
                heroValue = OtmFormat.rate(rx + tx),
                levelFraction = levelFrac,
                levelCaption = if (netPeak != null) "down and up, against a recent peak of ${OtmFormat.rate(netPeak)}" else "down and up throughput",
                color = ink.networkDown,
                values = overview.history.networkIn,
                secondaryValues = overview.history.networkOut,
                secondaryColor = ink.networkUp,
                fixedMax = null,
                topAxisLabel = netPeak?.let { OtmFormat.rate(it) },
                bottomAxisLabel = "0 B/s",
                legendItems = listOf(
                    ChartLegendItem("Receive", OtmFormat.rate(rx), ink.networkDown),
                    ChartLegendItem("Send (dashed)", OtmFormat.rate(tx), ink.networkUp),
                ),
            )
        }

        // Power
        item {
            val thermalColor = when (overview.power.thermalState.lowercase(Locale.US)) {
                "critical", "serious" -> ink.healthProblem
                "fair" -> ink.healthWarning
                else -> ink.healthOk
            }
            val powerPeak = overview.history.power.filter { it.isFinite() }.maxOrNull()?.takeIf { it > 0.0 }
                ?: overview.power.peakWatts?.takeIf { it.isFinite() && it > 0.0 }
            val rails = listOfNotNull(
                overview.power.cpuWatts?.let { "CPU ${OtmFormat.watts(it)}" },
                overview.power.gpuWatts?.let { "GPU ${OtmFormat.watts(it)}" },
                overview.power.aneWatts?.let { "ANE ${OtmFormat.watts(it)}" },
                overview.power.dramWatts?.let { "DRAM ${OtmFormat.watts(it)}" },
            )
            val powerFrac = if (overview.power.systemWatts != null && powerPeak != null && powerPeak > 0.0) {
                (overview.power.systemWatts / maxOf(powerPeak, 40.0)).toFloat().coerceIn(0f, 1f)
            } else {
                null
            }
            DeviceGlassCard(
                title = "Power",
                rightMeta = "Thermal ${OtmFormat.humanStatus(overview.power.thermalState)}",
                rightMetaColor = thermalColor,
                heroValue = OtmFormat.watts(overview.power.systemWatts),
                levelFraction = powerFrac,
                levelCaption = if (rails.isNotEmpty()) rails.joinToString(" · ") else "System package power",
                color = ink.power,
                values = overview.history.power,
                fixedMax = null,
                topAxisLabel = powerPeak?.let { OtmFormat.watts(it) },
                bottomAxisLabel = "0 W",
                legendItems = buildList {
                    add(ChartLegendItem("System", OtmFormat.watts(overview.power.systemWatts), ink.power))
                    if (powerPeak != null) {
                        add(ChartLegendItem("Peak", OtmFormat.watts(powerPeak), ink.ink2))
                    }
                },
            )
        }

        // Flight Recorder History
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Flight Recorder History",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ink.ink,
                        )
                        Text(
                            ui.historyRange.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = ink.cpu,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    // Recessed range selector (matching macOS Benchmarks recessed tabs)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("1h", "6h", "24h", "7d").forEach { range ->
                            val selected = ui.historyRange == range
                            RangeTab(
                                label = range,
                                selected = selected,
                                accent = ink.cpu,
                                onClick = { onSelectHistoryRange(range) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    val history = ui.flightHistory
                    if (history == null) {
                        Text(
                            "Loading flight recorder history…",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.ink2,
                        )
                    } else if (!history.available) {
                        Text(
                            history.recorderFailure ?: "Flight recorder is unavailable on this Mac.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.healthProblem,
                        )
                    } else {
                        history.recorderFailure?.let { err ->
                            Text(
                                "Recorder warning: $err",
                                style = MaterialTheme.typography.bodySmall,
                                color = ink.healthWarning,
                            )
                        }
                        Text(
                            "Recorded ${OtmFormat.uptime(history.recordedSeconds)} · ${history.points.size} buckets (${history.bucketSeconds.toInt()}s)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = ink.ink2,
                        )
                        val cpuPts = history.points.mapNotNull { it.cpu }
                        val memPts = history.points.mapNotNull { it.memory }
                        if (cpuPts.size >= 2) {
                            val pairedMem = memPts.takeIf { it.size == cpuPts.size }
                            ChartLegendRow(
                                items = buildList {
                                    add(ChartLegendItem("CPU", OtmFormat.percent(cpuPts.last()), ink.cpu))
                                    if (pairedMem != null && pairedMem.isNotEmpty()) {
                                        add(ChartLegendItem("Memory", OtmFormat.percent(pairedMem.last()), ink.memory))
                                    }
                                },
                            )
                            LiveSparkline(
                                values = cpuPts,
                                color = ink.cpu,
                                secondaryValues = pairedMem,
                                secondaryColor = ink.memory,
                                secondaryDashed = false,
                                fixedMax = 1.0,
                                topAxisLabel = "100%",
                                midAxisLabel = "50%",
                                bottomAxisLabel = "0%",
                                trailingAxis = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp),
                            )
                        }
                        if (history.events.isNotEmpty()) {
                            GlassRule()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Recent Mac Events",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ink.ink,
                                )
                                Text(
                                    "${history.events.size} logged",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = ink.ink2,
                                )
                            }
                            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                history.events.take(8).forEach { ev ->
                                    val time = timeFmt.format(Date(ev.timestampMs))
                                    val kindLabel = OtmFormat.humanEventKind(ev.kind)
                                    val badgeColor = eventKindColor(ev.kind, ink)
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
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = ink.ink2,
                                        )
                                        GraphKeySquare(color = badgeColor, size = 7.dp)
                                        Text(
                                            text = kindLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = badgeColor,
                                        )
                                        if (bodyText.isNotBlank()) {
                                            Text(
                                                text = bodyText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ink.ink,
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

        // Benchmarks & Speed Tests
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Benchmarks & Speed Tests",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ink.ink,
                    )
                    if (!controlsAllowed) {
                        Text(
                            "Enable \"Allow remote actions\" in OpenTaskManager Settings on your Mac to start benchmarks remotely.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.ink2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.insetTile)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }

                    val active = benchmarks?.activeTasks ?: overview.activeTasks
                    val items = listOf(
                        BenchmarkRowSpec("cpu", "CPU Benchmark", ink.cpu, active.cpuBenchmarkRunning),
                        BenchmarkRowSpec("gpu", "GPU Benchmark", ink.gpu, active.gpuBenchmarkRunning),
                        BenchmarkRowSpec("disk", "Disk Speed Test", ink.diskRead, active.diskSpeedRunning),
                        BenchmarkRowSpec("network", "Internet Quality", ink.networkDown, active.networkQualityRunning),
                    )
                    items.forEachIndexed { idx, spec ->
                        if (idx > 0) GlassRule()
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
                                    GraphKeySquare(color = spec.accent, size = 8.dp)
                                    Text(
                                        spec.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ink.ink,
                                    )
                                }
                                Text(
                                    text = when {
                                        spec.running -> "Running on Mac…"
                                        failure != null -> "Failed: $failure"
                                        latest != null -> latest.detail
                                        else -> "No saved run yet"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = when {
                                        failure != null -> ink.healthProblem
                                        spec.running -> spec.accent
                                        else -> ink.ink2
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 15.dp),
                                )
                            }
                            if (spec.running) {
                                OutlinedButton(
                                    onClick = { onTriggerBenchmark(spec.kind, "cancel") },
                                    enabled = controlsAllowed,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        ink.healthProblem.copy(alpha = if (controlsAllowed) 0.7f else 0.25f),
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.healthProblem),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("Stop", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onTriggerBenchmark(spec.kind, "start") },
                                    enabled = controlsAllowed,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, ink.rule),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = ink.insetTile,
                                        contentColor = ink.ink,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("Run", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }
}

/**
 * Device section card modelled directly after macOS PerformanceHero + DeviceCard:
 * device title, bold smooth resource figure beside an easing InstrumentLevelBar,
 * hairline-ruled smooth graph directly on glass, and crisp square-key legend.
 */
@Composable
private fun DeviceGlassCard(
    title: String,
    rightMeta: String,
    heroValue: String,
    levelFraction: Float?,
    levelCaption: String,
    color: Color,
    values: List<Double>,
    fixedMax: Double?,
    rightMetaColor: Color? = null,
    secondaryValues: List<Double>? = null,
    secondaryColor: Color? = null,
    topAxisLabel: String? = null,
    midAxisLabel: String? = null,
    bottomAxisLabel: String? = null,
    legendItems: List<ChartLegendItem> = emptyList(),
    extra: (@Composable () -> Unit)? = null,
) {
    val ink = OtmTheme.ink
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ink.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (rightMeta.isNotBlank()) {
                    Text(
                        text = rightMeta,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (rightMetaColor != null) FontWeight.SemiBold else FontWeight.Normal,
                        color = rightMetaColor ?: ink.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = heroValue,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 30.sp,
                        fontFeatureSettings = "tnum",
                        letterSpacing = (-0.5).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = color,
                    maxLines = 1,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = levelCaption,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    InstrumentLevelBar(
                        fraction = levelFraction,
                        color = color,
                        height = 7.dp,
                    )
                }
            }

            Spacer(Modifier.height(2.dp))
            LiveSparkline(
                values = values,
                color = color,
                fixedMax = fixedMax,
                secondaryValues = secondaryValues,
                secondaryColor = secondaryColor,
                secondaryDashed = true,
                topAxisLabel = topAxisLabel,
                midAxisLabel = midAxisLabel,
                bottomAxisLabel = bottomAxisLabel,
                trailingAxis = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            )

            if (legendItems.isNotEmpty()) {
                ChartLegendRow(items = legendItems)
            }
        }
        extra?.invoke()
    }
}

@Composable
private fun RangeTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    if (selected) {
        RecessedPlateBox(
            radius = 7.dp,
            onClick = onClick,
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(10.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(accent),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                )
            }
        }
    } else {
        val tabShape = RoundedCornerShape(7.dp)
        Box(
            modifier = modifier
                .clip(tabShape)
                .background(if (ink.isDark) ink.plate else ink.insetTile)
                .then(if (ink.isDark) Modifier.border(1.dp, ink.rule, tabShape) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
        }
    }
}

private data class BenchmarkRowSpec(
    val kind: String,
    val label: String,
    val accent: Color,
    val running: Boolean,
)

private fun eventKindColor(kind: String, ink: OtmInk): Color = when (kind.trim()) {
    "spike" -> ink.healthProblem
    "processBusy" -> ink.healthWarning
    "appLaunched", "processStarted", "wake" -> ink.diskRead
    "appQuit", "processExited", "endedByApp" -> ink.power
    "networkChanged" -> ink.networkDown
    "sleep" -> ink.memory
    else -> ink.cpu
}
