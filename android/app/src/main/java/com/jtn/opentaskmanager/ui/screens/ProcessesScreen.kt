package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.PlateCut
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessesScreen(
    ui: CompanionUiState,
    onFilterChange: (sort: String?, search: String?, includeSystem: Boolean?) -> Unit,
    onProcessAction: (pid: Int, startTimeMs: Long?, action: String) -> Unit,
    onSampleProcess: (pid: Int, startTimeMs: Long?) -> Unit,
    onDismissSample: () -> Unit,
) {
    val ink = OtmTheme.ink
    val list = ui.processes
    var selectedProcess by remember { mutableStateOf<CompanionProcess?>(null) }
    var confirmForceQuit by remember { mutableStateOf<CompanionProcess?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(Modifier.height(2.dp))

        // Recessed search field on the plate
        RecessedPlateBox(radius = 10.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = ink.ink2,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (ui.processSearch.isEmpty()) {
                        Text(
                            text = "Search process, PID, or user…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ink.ink2,
                        )
                    }
                    BasicTextField(
                        value = ui.processSearch,
                        onValueChange = { onFilterChange(null, it, null) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink.ink),
                        cursorBrush = SolidColor(ink.lamp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (ui.processSearch.isNotEmpty()) {
                    IconButton(
                        onClick = { onFilterChange(null, "", null) },
                        modifier = Modifier.size(22.dp),
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = ink.ink2,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Recessed sort tabs with resource-coloured lamp bars (matching macOS Benchmarks & Sidebar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val sorts = listOf(
                Triple("cpu", "CPU", ink.cpu),
                Triple("memory", "Memory", ink.memory),
                Triple("disk", "Disk", ink.diskRead),
                Triple("power", "Power", ink.power),
                Triple("name", "Name", ink.lamp),
            )
            sorts.forEach { (key, label, accent) ->
                SortTab(
                    label = label,
                    selected = ui.processSort == key,
                    accent = accent,
                    onClick = { onFilterChange(key, null, null) },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val summaryText = if (list != null) {
                "${list.processes.size} of ${list.totalCount} processes" +
                    if (list.controlsAllowed) " · Tap to inspect" else " · Read-only"
            } else {
                "Loading processes…"
            }
            Text(
                text = summaryText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            SystemToggleChip(
                checked = ui.includeSystemProcesses,
                onClick = { onFilterChange(null, null, !ui.includeSystemProcesses) },
            )
        }

        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ink.lamp)
            }
        } else {
            val cpuCeiling = remember(list.processes) {
                maxOf(100.0, list.processes.maxOfOrNull { it.cpuPercent } ?: 100.0)
            }
            val memoryCeiling = remember(list.processes) {
                maxOf(512L * 1024L * 1024L, list.processes.maxOfOrNull { it.memoryBytes } ?: 1L).toDouble()
            }
            val diskCeiling = remember(list.processes) {
                maxOf(1024.0 * 1024.0, list.processes.maxOfOrNull { it.diskReadBytesPerSec + it.diskWriteBytesPerSec } ?: 1.0)
            }
            val powerCeiling = remember(list.processes) {
                maxOf(5.0, list.processes.maxOfOrNull { it.powerWatts ?: 0.0 } ?: 5.0)
            }

            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 10.dp),
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(list.processes, key = { _, it -> it.pid }) { index, proc ->
                        if (index > 0) GlassRule()
                        val (meterFraction, meterColor) = processMeterSpec(
                            proc = proc,
                            sort = ui.processSort,
                            cpuCeiling = cpuCeiling,
                            memoryCeiling = memoryCeiling,
                            diskCeiling = diskCeiling,
                            powerCeiling = powerCeiling,
                            ink = ink,
                        )
                        ProcessGlassRow(
                            proc = proc,
                            sort = ui.processSort,
                            meterFraction = meterFraction,
                            meterColor = meterColor,
                            onClick = { selectedProcess = proc },
                        )
                    }
                }
            }
        }
    }

    selectedProcess?.let { proc ->
        val controlsAllowed = list?.controlsAllowed ?: ui.overview?.controlsAllowed ?: false
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedProcess = null },
            sheetState = sheetState,
            containerColor = ink.sheetSurface,
            contentColor = ink.ink,
        ) {
            ProcessDetailSheetContent(
                proc = proc,
                controlsAllowed = controlsAllowed,
                onSample = {
                    selectedProcess = null
                    onSampleProcess(proc.pid, proc.startTimeMs)
                },
                onQuit = {
                    selectedProcess = null
                    onProcessAction(proc.pid, proc.startTimeMs, "quit")
                },
                onForceQuit = {
                    selectedProcess = null
                    confirmForceQuit = proc
                },
            )
        }
    }

    confirmForceQuit?.let { proc ->
        AlertDialog(
            onDismissRequest = { confirmForceQuit = null },
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ink.healthProblem) },
            title = { Text("Force Quit ${proc.displayName}?", color = ink.ink) },
            text = { Text("PID ${proc.pid} will be terminated immediately with SIGKILL and unsaved work may be lost.", color = ink.ink2) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmForceQuit = null
                        onProcessAction(proc.pid, proc.startTimeMs, "forceQuit")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ink.healthProblem, contentColor = Color.White),
                ) { Text("Force Quit") }
            },
            dismissButton = {
                TextButton(onClick = { confirmForceQuit = null }) { Text("Cancel", color = ink.ink) }
            },
        )
    }

    if (ui.isSamplingProcess) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = ink.sheetSurface,
            title = { Text("Sampling Process…", color = ink.ink) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = ink.lamp)
                    Text("Running /usr/bin/sample on your Mac (2 seconds)…", color = ink.ink2)
                }
            },
            confirmButton = {},
        )
    }

    ui.sampleResult?.let { sample ->
        AlertDialog(
            onDismissRequest = onDismissSample,
            containerColor = ink.sheetSurface,
            title = { Text("Sample · ${sample.processName} (${sample.pid})", color = ink.ink) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ink.glass)
                        .border(1.dp, ink.edge, RoundedCornerShape(8.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = sample.output,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = ink.ink,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissSample) { Text("Done", color = ink.lamp) }
            },
        )
    }
}

@Composable
private fun SortTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val ink = OtmTheme.ink
    if (selected) {
        RecessedPlateBox(radius = 7.dp, onClick = onClick) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(10.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(accent),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                )
            }
        }
    } else {
        val chipShape = RoundedCornerShape(7.dp)
        Box(
            modifier = Modifier
                .clip(chipShape)
                .background(if (ink.isDark) ink.glass else ink.plate2)
                .then(if (ink.isDark) Modifier.border(1.dp, ink.edge, chipShape) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 11.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = ink.ink2,
            )
        }
    }
}

@Composable
private fun SystemToggleChip(
    checked: Boolean,
    onClick: () -> Unit,
) {
    val ink = OtmTheme.ink
    val contentColor = if (checked) ink.ink else ink.ink2
    val bg = when {
        checked -> ink.selection
        ink.isDark -> ink.glass
        else -> ink.plate2
    }
    val borderColor = when {
        checked -> if (ink.isDark) ink.insetTileBorder else ink.rule
        ink.isDark -> ink.edge
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = ink.lamp,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = "System",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

/**
 * Process row on smoked glass with uniform soft resource wash and crisp 2dp
 * bottom meter bar — matching macOS Processes ValueCell cleanly.
 */
@Composable
private fun ProcessGlassRow(
    proc: CompanionProcess,
    sort: String,
    meterFraction: Float,
    meterColor: Color,
    onClick: () -> Unit,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .drawBehind {
                if (meterFraction >= 0.015f) {
                    val washAlpha = 0.05f + 0.13f * meterFraction
                    drawRect(color = meterColor.copy(alpha = washAlpha))
                    val barW = (size.width * meterFraction.coerceIn(0f, 1f)).coerceAtLeast(4.dp.toPx())
                    drawRoundRect(
                        color = meterColor.copy(alpha = 0.82f),
                        topLeft = Offset(0f, size.height - 2.dp.toPx()),
                        size = Size(barW, 2.dp.toPx()),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = proc.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (proc.isApp) FontWeight.SemiBold else FontWeight.Medium,
                    color = ink.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (proc.isApp) {
                    ProcessKindBadge(label = "App", color = ink.cpu)
                } else if (proc.isSystem) {
                    ProcessKindBadge(label = "Sys", color = ink.ink2)
                }
            }
            Text(
                text = "PID ${proc.pid} · ${proc.userName} · ${proc.threadCount} thr",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val (primaryValue, primaryColor, secondaryValue) = when (sort) {
            "memory" -> Triple(
                OtmFormat.bytes(proc.memoryBytes),
                ink.memory,
                OtmFormat.processCpu(proc.cpuPercent),
            )
            "disk" -> Triple(
                OtmFormat.rate(proc.diskReadBytesPerSec + proc.diskWriteBytesPerSec),
                ink.diskRead,
                "${OtmFormat.processCpu(proc.cpuPercent)} · ${OtmFormat.bytes(proc.memoryBytes)}",
            )
            "power" -> Triple(
                OtmFormat.watts(proc.powerWatts),
                ink.power,
                "${OtmFormat.processCpu(proc.cpuPercent)} · ${OtmFormat.bytes(proc.memoryBytes)}",
            )
            else -> Triple(
                OtmFormat.processCpu(proc.cpuPercent),
                when {
                    proc.cpuPercent >= 100.0 -> ink.healthProblem
                    proc.cpuPercent >= 50.0 -> ink.healthWarning
                    else -> ink.cpu
                },
                OtmFormat.bytes(proc.memoryBytes),
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = primaryColor,
                maxLines = 1,
            )
            Text(
                text = secondaryValue,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ProcessKindBadge(label: String, color: Color) {
    val ink = OtmTheme.ink
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(ink.insetTile)
            .border(0.75.dp, ink.insetTileBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.Medium,
            color = color,
        )
    }
}

@Composable
private fun ProcessDetailSheetContent(
    proc: CompanionProcess,
    controlsAllowed: Boolean,
    onSample: () -> Unit,
    onQuit: () -> Unit,
    onForceQuit: () -> Unit,
) {
    val ink = OtmTheme.ink
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = proc.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ink.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (proc.isApp) {
                    ProcessKindBadge(label = "App", color = ink.cpu)
                } else if (proc.isSystem) {
                    ProcessKindBadge(label = "Sys", color = ink.ink2)
                }
            }
            Text(
                text = "PID ${proc.pid} · Parent ${proc.parentPid} · ${proc.userName} · ${proc.state.replaceFirstChar { it.uppercase() }}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatTile(
                    label = "CPU",
                    value = OtmFormat.processCpu(proc.cpuPercent),
                    detail = proc.gpuFraction?.let { "GPU ${OtmFormat.percent(it)}" }
                        ?: proc.state.replaceFirstChar { it.uppercase() },
                    accent = when {
                        proc.cpuPercent >= 100.0 -> ink.healthProblem
                        proc.cpuPercent >= 50.0 -> ink.healthWarning
                        else -> ink.cpu
                    },
                    modifier = Modifier.weight(1f),
                )
                ProcessStatTile(
                    label = "Memory",
                    value = OtmFormat.bytes(proc.memoryBytes),
                    detail = "Resident footprint",
                    accent = ink.memory,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatTile(
                    label = "Disk I/O",
                    value = "R ${OtmFormat.rate(proc.diskReadBytesPerSec)}",
                    detail = "W ${OtmFormat.rate(proc.diskWriteBytesPerSec)}",
                    accent = ink.diskRead,
                    modifier = Modifier.weight(1f),
                )
                ProcessStatTile(
                    label = if (proc.powerWatts != null) "Power & Threads" else "Threads",
                    value = proc.powerWatts?.let { OtmFormat.watts(it) } ?: "${proc.threadCount} threads",
                    detail = if (proc.powerWatts != null) "${proc.threadCount} threads" else "Power unavailable",
                    accent = ink.power,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        proc.executablePath?.takeIf { it.isNotBlank() }?.let { path ->
            GlassCard(radius = 10.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Executable",
                        style = MaterialTheme.typography.labelSmall,
                        color = ink.ink2,
                    )
                    Text(
                        text = path,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = ink.ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        PlateCut()

        if (!controlsAllowed) {
            GlassCard(radius = 10.dp, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Enable \"Allow remote actions\" in OpenTaskManager Settings on your Mac to quit or sample processes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.ink2,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onSample,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ink.rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sample Process (2s)")
                }
                OutlinedButton(
                    onClick = onQuit,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ink.rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Quit (SIGTERM)")
                }
                Button(
                    onClick = onForceQuit,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ink.healthProblem, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Force Quit (SIGKILL)")
                }
            }
        }
    }
}

@Composable
private fun ProcessStatTile(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    GlassCard(radius = 10.dp, modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ink.ink2,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun processMeterSpec(
    proc: CompanionProcess,
    sort: String,
    cpuCeiling: Double,
    memoryCeiling: Double,
    diskCeiling: Double,
    powerCeiling: Double,
    ink: OtmInk,
): Pair<Float, Color> = when (sort) {
    "memory" -> {
        val frac = (proc.memoryBytes.toDouble() / memoryCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to ink.memory
    }
    "disk" -> {
        val total = proc.diskReadBytesPerSec + proc.diskWriteBytesPerSec
        val frac = (total / diskCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to ink.diskRead
    }
    "power" -> {
        val frac = ((proc.powerWatts ?: 0.0) / powerCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to ink.power
    }
    else -> {
        val frac = (proc.cpuPercent / cpuCeiling).coerceIn(0.0, 1.0).toFloat()
        val color = when {
            proc.cpuPercent >= 100.0 -> ink.healthProblem
            proc.cpuPercent >= 50.0 -> ink.healthWarning
            else -> ink.cpu
        }
        frac to color
    }
}
