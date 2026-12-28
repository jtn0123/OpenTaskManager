package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.Metric
import com.jtn.opentaskmanager.ui.PerformancePage
import com.jtn.opentaskmanager.ui.components.ChartLegendItem
import com.jtn.opentaskmanager.ui.components.ChartLegendRow
import com.jtn.opentaskmanager.ui.components.CoreUsageBars
import com.jtn.opentaskmanager.ui.components.GraphKeySquare
import com.jtn.opentaskmanager.ui.components.HistoryChart
import com.jtn.opentaskmanager.ui.components.InstrumentLevelBar
import com.jtn.opentaskmanager.ui.components.InstrumentTab
import com.jtn.opentaskmanager.ui.components.LiveSparkline
import com.jtn.opentaskmanager.ui.components.MemoryBreakdownBar
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.components.PanelNotice
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PerformanceScreen(
    ui: CompanionUiState,
    onSelectPage: (PerformancePage) -> Unit,
    onMetricOpened: () -> Unit,
    onRetry: () -> Unit,
    onSelectHistoryRange: (String) -> Unit,
    onTriggerBenchmark: (kind: String, action: String) -> Unit,
) {
    val ink = OtmTheme.ink
    val overview = ui.overview ?: return
    val page = ui.performancePage
    val target = ui.requestedMetric
    var firstMetric by rememberSaveable { mutableStateOf(target ?: Metric.CPU) }
    val metricList = rememberLazyListState()
    val historyList = rememberLazyListState()
    val testList = rememberLazyListState()
    LaunchedEffect(target) {
        if (target != null) {
            firstMetric = target
            metricList.requestScrollToItem(0)
            onMetricOpened()
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp)) {
            PerformancePage.entries.forEach { option ->
                InstrumentTab(
                    label = option.label,
                    selected = page == option,
                    accent = ink.lamp,
                    onClick = { onSelectPage(option) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        LazyColumn(
            state = when (page) {
                PerformancePage.METRICS -> metricList
                PerformancePage.HISTORY -> historyList
                PerformancePage.TESTS -> testList
            },
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            when (page) {
                PerformancePage.METRICS -> metricCards(overview, ink, firstMetric)
                PerformancePage.HISTORY -> item {
                    HistoryCard(ui, onSelectHistoryRange, onRetry)
                }
                PerformancePage.TESTS -> item {
                    TestsCard(ui, overview, onTriggerBenchmark, onRetry)
                }
            }
        }
    }
}

private fun LazyListScope.metricCards(overview: CompanionOverview, ink: OtmInk, first: Metric) {
    // A tapped chart always opens at the top, including the final chart on tall screens.
    val metrics = Metric.entries.filter { it != Metric.GPU || overview.gpus.isNotEmpty() }
    metrics.sortedBy { it != first }.forEach { metric ->
        item(key = metric) {
            when (metric) {
                Metric.CPU -> CpuCard(overview, ink)
                Metric.MEMORY -> MemoryCard(overview, ink)
                Metric.GPU -> GpuCard(overview, ink)
                Metric.POWER -> PowerCard(overview, ink)
                Metric.DISK -> DiskCard(overview, ink)
                Metric.NETWORK -> NetworkCard(overview, ink)
            }
        }
    }
}

@Composable
private fun CpuCard(overview: CompanionOverview, ink: OtmInk) {
    val loadStr = overview.cpu.loadAverage
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" ") { String.format(Locale.US, "%.2f", it) }
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
        title = "CPU",
        rightMeta = overview.chipName,
        heroValue = OtmFormat.percent(overview.cpu.usage),
        levelFraction = overview.cpu.usage.toFloat().coerceIn(0f, 1f),
        levelCaption = buildString {
            append("Across ${overview.cpu.logicalCores} cores")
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
                        "${overview.cpu.physicalCores} physical · ${overview.cpu.logicalCores} logical",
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

@Composable
private fun MemoryCard(overview: CompanionOverview, ink: OtmInk) {
    val pressureColor = when (overview.memory.pressure.lowercase(Locale.US)) {
        "critical" -> ink.healthProblem
        "warn", "warning" -> ink.healthWarning
        else -> ink.healthOk
    }
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
        title = "Memory",
        rightMeta = OtmFormat.humanStatus(overview.memory.pressure),
        rightMetaColor = pressureColor,
        heroValue = OtmFormat.bytes(overview.memory.usedBytes),
        levelFraction = overview.memory.usedFraction.toFloat().coerceIn(0f, 1f),
        levelCaption = "of ${OtmFormat.bytes(overview.memory.physicalBytes)} in use " +
            "(${OtmFormat.percent(overview.memory.usedFraction)})",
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

@Composable
private fun GpuCard(overview: CompanionOverview, ink: OtmInk) {
    val gpu = overview.gpus.firstOrNull() ?: return
    val gpuMeta = listOfNotNull(
        gpu.coreCount?.let { "$it cores" },
        gpu.frequencyMHz?.let { "${it.toInt()} MHz" },
    ).joinToString(" · ")
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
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

@Composable
private fun PowerCard(overview: CompanionOverview, ink: OtmInk) {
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
        (overview.power.systemWatts / powerPeak).toFloat().coerceIn(0f, 1f)
    } else {
        null
    }
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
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

@Composable
private fun DiskCard(overview: CompanionOverview, ink: OtmInk) {
    val disk = overview.disks.firstOrNull()
    val read = disk?.readBytesPerSec ?: 0.0
    val write = disk?.writeBytesPerSec ?: 0.0
    val diskPeak = maxOf(
        overview.history.diskRead.filter { it.isFinite() }.maxOrNull() ?: 0.0,
        overview.history.diskWrite.filter { it.isFinite() }.maxOrNull() ?: 0.0,
    ).takeIf { it > 0.0 }
    val active = disk?.activeFraction?.toFloat()?.coerceIn(0f, 1f)
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
        title = "Disk I/O",
        rightMeta = disk?.name ?: "No disk reported",
        heroValue = if (disk == null) "—" else OtmFormat.rate(read + write),
        levelFraction = active,
        levelCaption = active?.let { "Read + write · ${OtmFormat.percent(it.toDouble())} active" } ?: "Read + write",
        color = ink.diskRead,
        values = overview.history.diskRead,
        secondaryValues = overview.history.diskWrite,
        secondaryColor = ink.diskWrite,
        fixedMax = null,
        topAxisLabel = diskPeak?.let { OtmFormat.rate(it) },
        bottomAxisLabel = "0 B/s",
        legendItems = if (disk == null) emptyList() else listOf(
            ChartLegendItem("Read", OtmFormat.rate(read), ink.diskRead),
            ChartLegendItem("Write", OtmFormat.rate(write), ink.diskWrite, dashed = true),
        ),
    )
}

@Composable
private fun NetworkCard(overview: CompanionOverview, ink: OtmInk) {
    val primaryNet = overview.network.firstOrNull { it.isPrimary } ?: overview.network.firstOrNull()
    val rx = primaryNet?.receivedBytesPerSec ?: 0.0
    val tx = primaryNet?.sentBytesPerSec ?: 0.0
    val netPeak = maxOf(
        overview.history.networkIn.filter { it.isFinite() }.maxOrNull() ?: 0.0,
        overview.history.networkOut.filter { it.isFinite() }.maxOrNull() ?: 0.0,
    ).takeIf { it > 0.0 }
    DeviceGlassCard(
        intervalSeconds = overview.history.sampleIntervalSeconds,
        title = "Network",
        rightMeta = primaryNet?.let { "${it.displayName} · ${it.name}" } ?: "No interface reported",
        heroValue = if (primaryNet == null) "—" else OtmFormat.rate(rx + tx),
        levelFraction = null,
        levelCaption = "Down + up",
        color = ink.networkDown,
        values = overview.history.networkIn,
        secondaryValues = overview.history.networkOut,
        secondaryColor = ink.networkUp,
        fixedMax = null,
        topAxisLabel = netPeak?.let { OtmFormat.rate(it) },
        bottomAxisLabel = "0 B/s",
        legendItems = if (primaryNet == null) emptyList() else listOf(
            ChartLegendItem("Down", OtmFormat.rate(rx), ink.networkDown),
            ChartLegendItem("Up", OtmFormat.rate(tx), ink.networkUp, dashed = true),
        ),
    )
}

@Composable
private fun HistoryCard(ui: CompanionUiState, onSelectHistoryRange: (String) -> Unit, onRetry: () -> Unit) {
    val ink = OtmTheme.ink
    val history = ui.flightHistory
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
                    "Recorded activity",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ink.ink,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (history != null && history.available && history.points.isNotEmpty() &&
                    history.recordedSeconds > 0 && !ui.historyFailed
                ) {
                    Text(
                        "${OtmFormat.uptime(history.recordedSeconds)} of data",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("1h", "6h", "24h", "7d").forEach { range ->
                    val selected = ui.historyRange == range
                    InstrumentTab(
                        label = range,
                        selected = selected,
                        accent = ink.cpu,
                        onClick = { onSelectHistoryRange(range) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (ui.historyFailed || (history == null && ui.connectionError != null)) {
                PanelNotice("History unavailable", "Couldn’t load this time range.", "Retry", onRetry)
            } else if (history == null) {
                Text(
                    "Loading history…",
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.ink2,
                )
            } else if (!history.available) {
                Text(
                    history.recorderFailure ?: "The flight recorder is unavailable on this Mac.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.healthProblem,
                )
            } else {
                history.recorderFailure?.let { err ->
                    Text(
                        "Recorder warning · $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.healthWarning,
                    )
                }
                HistoryChart(history)
            }
        }
    }
    if (history != null && history.available && !ui.historyFailed && history.events.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Mac events · ${history.events.size}",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ink.ink,
                )
                val events = remember(history.events) { history.events.sortedByDescending { it.timestampMs } }
                val date = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
                val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                var showAll by rememberSaveable(ui.historyRange) { mutableStateOf(false) }
                val visibleEvents = if (showAll) events else events.take(6)
                var day: String? = null
                visibleEvents.forEach { event ->
                    val time = Date(event.timestampMs)
                    val eventDay = date.format(time)
                    if (day != eventDay) {
                        GlassRule()
                        Text(eventDay, style = MaterialTheme.typography.labelMedium, color = ink.ink2)
                        day = eventDay
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            clock.format(time),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = ink.ink2,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    OtmFormat.humanEventKind(event.kind),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = eventKindColor(event.kind, ink),
                                )
                                if (event.name.isNotBlank()) {
                                    Text(event.name, style = MaterialTheme.typography.bodySmall, color = ink.ink)
                                }
                            }
                            if (event.detail.isNotBlank()) {
                                Text(event.detail, style = MaterialTheme.typography.bodySmall, color = ink.ink2)
                            }
                        }
                    }
                }
                if (events.size > 6) {
                    TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showAll) "Show fewer events" else "Show all ${events.size} events", color = ink.cpu)
                    }
                }
            }
        }
    }
}

@Composable
private fun TestsCard(
    ui: CompanionUiState,
    overview: CompanionOverview,
    onTriggerBenchmark: (String, String) -> Unit,
    onRetry: () -> Unit,
) {
    val ink = OtmTheme.ink
    val benchmarks = ui.benchmarks
    val controlsAllowed = ui.canRunTests
    if (ui.benchmarksFailed) {
        PanelNotice("Tests unavailable", "Couldn’t refresh benchmark results.", "Retry", onRetry)
        return
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Benchmarks and speed tests",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ink.ink,
            )
            if (!controlsAllowed) {
                Text(
                    when {
                        ui.connectionError != null -> "Reconnect to run tests on your Mac."
                        ui.sendingAction -> "Waiting for your Mac…"
                        benchmarks == null || !ui.receivedBenchmarks -> "Loading benchmark results…"
                        else -> "Turn on “Allow remote actions” in Settings → Phone on your Mac to run tests."
                    },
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
                BenchmarkRowSpec("cpu", "CPU benchmark", ink.cpu, active.cpuBenchmarkRunning),
                BenchmarkRowSpec("gpu", "GPU benchmark", ink.gpu, active.gpuBenchmarkRunning),
                BenchmarkRowSpec("disk", "Disk speed", ink.diskRead, active.diskSpeedRunning),
                BenchmarkRowSpec("network", "Internet quality", ink.networkDown, active.networkQualityRunning),
            )
            items.forEachIndexed { idx, spec ->
                if (idx > 0) GlassRule()
                val latest = benchmarks?.results?.filter { it.kind == spec.kind }?.maxByOrNull { it.timestampMs }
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
                                failure != null -> "Failed · $failure"
                                latest != null -> latest.detail.ifBlank { latest.headline }
                                benchmarks == null -> "Waiting for results…"
                                else -> "No saved run yet"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = when {
                                failure != null -> ink.healthProblem
                                spec.running -> spec.accent
                                else -> ink.ink2
                            },
                            modifier = Modifier.padding(start = 15.dp),
                        )
                        if (latest != null && latest.timestampMs > 0 && !spec.running && failure == null) {
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                    .format(Date(latest.timestampMs)),
                                modifier = Modifier.padding(start = 15.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = ink.ink2,
                            )
                        }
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
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "Stop",
                                modifier = Modifier.clearAndSetSemantics { contentDescription = "Stop ${spec.label}" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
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
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "Run",
                                modifier = Modifier.clearAndSetSemantics { contentDescription = "Run ${spec.label}" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Device section card modelled directly after macOS PerformanceHero + DeviceCard:
 * device title, bold smooth resource figure beside an easing InstrumentLevelBar,
 * hairline-ruled smooth graph directly on glass, and crisp square-key legend.
 */
@Composable
private fun DeviceGlassCard(
    intervalSeconds: Double,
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
                    modifier = Modifier.semantics { heading() },
                )
                if (rightMeta.isNotBlank()) {
                    Text(
                        text = rightMeta,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (rightMetaColor != null) FontWeight.SemiBold else FontWeight.Normal,
                        color = rightMetaColor ?: ink.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    modifier = Modifier.weight(1f).widthIn(min = 108.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = levelCaption,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink2,
                    )
                    if (levelFraction != null) {
                        InstrumentLevelBar(fraction = levelFraction, color = color, height = 7.dp)
                    }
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
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            )

            if (values.size > 1 && intervalSeconds > 0.0) {
                val seconds = ((values.size - 1) * intervalSeconds).roundToInt()
                val duration = if (seconds >= 60) "${seconds / 60}m ${seconds % 60}s" else "${seconds}s"
                val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("−$duration", style = style, color = ink.ink2)
                    Text("Latest", style = style, color = ink.ink2)
                }
            }
            if (legendItems.isNotEmpty()) {
                ChartLegendRow(items = legendItems)
            }
        }
        extra?.invoke()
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
