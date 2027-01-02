package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.InstrumentTab
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.components.PanelNotice
import com.jtn.opentaskmanager.ui.components.diskMeterFraction
import com.jtn.opentaskmanager.ui.components.diskRateText
import com.jtn.opentaskmanager.ui.components.mayBeTruncated
import com.jtn.opentaskmanager.ui.components.memoryKindText
import com.jtn.opentaskmanager.ui.components.missingProcessText
import com.jtn.opentaskmanager.ui.components.processMeter
import com.jtn.opentaskmanager.ui.components.rowCountText
import com.jtn.opentaskmanager.ui.components.threadCountText
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.PlateCut
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessesScreen(
    listState: LazyListState,
    ui: CompanionUiState,
    onRetry: () -> Unit,
    selectedProcess: CompanionProcess?,
    onSelectProcess: (CompanionProcess?) -> Unit,
    onFilterChange: (sort: String?, search: String?, includeSystem: Boolean?) -> Unit,
    onProcessAction: (process: CompanionProcess, action: String) -> Unit,
    onSampleProcess: (process: CompanionProcess) -> Unit,
    onDismissSample: () -> Unit,
) {
    val ink = OtmTheme.ink
    val list = ui.processes
    var pendingQuit by remember { mutableStateOf<CompanionProcess?>(null) }
    var forceQuit by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RecessedPlateBox(radius = 10.dp, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            BasicTextField(
                value = ui.processSearch,
                onValueChange = { onFilterChange(null, it, null) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink.ink),
                cursorBrush = SolidColor(ink.lamp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search processes" },
                decorationBox = { field ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Search, null, tint = ink.ink2, modifier = Modifier.size(19.dp))
                        Box(Modifier.weight(1f)) {
                            if (ui.processSearch.isEmpty()) {
                                Text("Search by name, PID or user", style = MaterialTheme.typography.bodyMedium, color = ink.ink2)
                            }
                            field()
                        }
                        if (ui.processSearch.isNotEmpty()) {
                            IconButton(onClick = { onFilterChange(null, "", null) }) {
                                Icon(Icons.Default.Close, "Clear search", tint = ink.ink2, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()).selectableGroup(),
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
                InstrumentTab(
                    label = label,
                    selected = ui.processSort == key,
                    accent = accent,
                    onClick = {
                        focus.clearFocus()
                        onFilterChange(key, null, null)
                    },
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
            val summaryText = when {
                ui.processesFailed -> "Processes unavailable"
                ui.connectionError != null -> if (list == null) "List unavailable" else "Saved process list"
                list == null -> "Searching…"
                else -> list.rowCountText(ui.processSearch.isNotBlank() || !ui.includeSystemProcesses)
            }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    summaryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = ink.ink2,
                )
                if (list != null && !ui.processesFailed) {
                    Text("100% = 1 core", style = MaterialTheme.typography.labelSmall, color = ink.ink2)
                }
            }
            SystemToggleChip(
                checked = ui.includeSystemProcesses,
                onClick = { onFilterChange(null, null, !ui.includeSystemProcesses) },
            )
        }

        if (ui.processesFailed && ui.connectionError == null) {
            PanelNotice("Couldn’t refresh processes", "Check the Mac and try again.", "Retry", onRetry)
        } else if (list == null) {
            if (ui.connectionError == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ink.lamp)
                }
            }
        } else if (list.processes.isEmpty()) {
            val filtered = ui.processSearch.isNotEmpty() || !ui.includeSystemProcesses
            PanelNotice(
                title = if (filtered) "No matches" else "No processes reported",
                message = if (filtered) "Try a different name, user or PID." else "Waiting for a process list from your Mac.",
                action = if (filtered) "Reset" else "Retry",
                onClick = {
                    focus.clearFocus()
                    if (filtered) onFilterChange(null, "", true) else onRetry()
                },
            )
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
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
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
                            onClick = {
                                focus.clearFocus()
                                onSelectProcess(proc)
                            },
                        )
                    }
                }
            }
        }
    }

    selectedProcess?.let { original ->
        val live = ui.currentProcess(original)
        val proc = live ?: original
        val blockedReason = when {
            ui.connectionError != null || !ui.receivedOverview ->
                "These are saved readings. Reconnect to use process actions."
            ui.processesFailed -> "Couldn’t refresh the process list. Actions will return when the list updates."
            !ui.receivedProcesses -> "Checking the current process list…"
            live == null -> missingProcessText(list?.mayBeTruncated == true)
            proc.pid <= 1 -> "This system process is protected."
            ui.sendingAction -> "Waiting for your Mac…"
            !ui.canActOn(original) -> "Turn on “Allow remote actions” in Settings → Phone on your Mac to quit or sample processes."
            else -> null
        }
        val sheetState = rememberFreshSheetState()
        ModalBottomSheet(
            onDismissRequest = { onSelectProcess(null) },
            sheetState = sheetState,
            containerColor = ink.sheetSurface,
            contentColor = ink.ink,
        ) {
            ProcessDetailSheetContent(
                proc = proc,
                logicalCores = ui.overview?.cpu?.logicalCores ?: 0,
                blockedReason = blockedReason,
                onSample = {
                    onSelectProcess(null)
                    onSampleProcess(proc)
                },
                onQuit = { force ->
                    forceQuit = force
                    pendingQuit = proc
                },
            )
        }
    }

    pendingQuit?.let { proc ->
        val allowed = ui.canActOn(proc)
        val action = if (forceQuit) "Force quit" else "Quit"
        AlertDialog(
            onDismissRequest = { pendingQuit = null },
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ink.healthProblem) },
            title = { Text("$action ${proc.displayName}?", color = ink.ink) },
            text = {
                Text(
                    when {
                        !allowed -> "The process or connection changed. Return to the list and check again."
                        forceQuit -> "This immediately stops PID ${proc.pid} on your Mac. Unsaved work may be lost."
                        else -> "Ask PID ${proc.pid} to stop on your Mac. Unsaved work may be lost."
                    },
                    color = ink.ink2,
                )
            },
            confirmButton = {
                Button(
                    enabled = allowed,
                    onClick = {
                        pendingQuit = null
                        onSelectProcess(null)
                        onProcessAction(proc, if (forceQuit) "forceQuit" else "quit")
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ink.healthProblem,
                        contentColor = if (ink.isDark) Color.Black else Color.White,
                    ),
                ) { Text(action) }
            },
            dismissButton = {
                TextButton(onClick = { pendingQuit = null }) { Text("Cancel", color = ink.ink) }
            },
        )
    }

    if (ui.isSamplingProcess) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = ink.sheetSurface,
            title = { Text("Sampling process…", color = ink.ink) },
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
                    SelectionContainer {
                        Text(
                            text = sample.output,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = ink.ink,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissSample) { Text("Done", color = ink.lamp) }
            },
        )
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
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(vertical = 7.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(7.dp))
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
            text = "Include system",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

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
            .clickable(role = Role.Button, onClickLabel = "Inspect process", onClick = onClick)
            .processMeter(meterFraction, meterColor)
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
                text = "PID ${proc.pid} · ${proc.userName} · ${proc.threadCountText()} thr",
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
                proc.diskRateText(proc.diskReadBytesPerSec + proc.diskWriteBytesPerSec),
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
                ink.cpu,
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

/**
 * Not saved on purpose. A sheet restored after a rotation keeps its old position when the process list
 * arrives while it settles, and the next change in height then hides it with its window still open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberFreshSheetState(): SheetState {
    val density = LocalDensity.current
    return remember(density) {
        SheetState(
            skipPartiallyExpanded = true,
            positionalThreshold = { with(density) { 56.dp.toPx() } },
            velocityThreshold = { with(density) { 125.dp.toPx() } },
        )
    }
}

@Composable
private fun ProcessDetailSheetContent(
    proc: CompanionProcess,
    logicalCores: Int,
    blockedReason: String?,
    onSample: () -> Unit,
    onQuit: (force: Boolean) -> Unit,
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
                text = "PID ${proc.pid} · Parent ${proc.parentPid} · ${proc.userName} · " +
                    proc.state.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatTile(
                    label = "CPU",
                    value = OtmFormat.processCpu(proc.cpuPercent),
                    detail = if (logicalCores > 1) {
                        "${OtmFormat.systemCpuShare(proc.cpuPercent, logicalCores)} of total CPU"
                    } else "100% = 1 core",
                    accent = ink.cpu,
                    modifier = Modifier.weight(1f),
                )
                ProcessStatTile(
                    label = "Memory",
                    value = OtmFormat.bytes(proc.memoryBytes),
                    detail = proc.memoryKindText(),
                    accent = ink.memory,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatTile(
                    label = "Disk I/O",
                    value = "R ${proc.diskRateText(proc.diskReadBytesPerSec)}",
                    detail = "W ${proc.diskRateText(proc.diskWriteBytesPerSec)}",
                    accent = ink.diskRead,
                    modifier = Modifier.weight(1f),
                )
                ProcessStatTile(
                    label = if (proc.powerWatts != null) "Power" else "Threads",
                    value = proc.powerWatts?.let { OtmFormat.watts(it) } ?: "${proc.threadCountText()} threads",
                    detail = if (proc.powerWatts != null) "${proc.threadCountText()} threads" else "Power unavailable",
                    accent = ink.power,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        proc.gpuFraction?.let {
            Text("GPU · ${OtmFormat.percent(it)}", style = MaterialTheme.typography.bodyMedium, color = ink.gpu)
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
                    SelectionContainer {
                        Text(
                            text = path,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = ink.ink,
                        )
                    }
                }
            }
        }

        PlateCut()

        if (blockedReason != null) {
            GlassCard(radius = 10.dp, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = blockedReason,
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
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sample process (2s)")
                }
                OutlinedButton(
                    onClick = { onQuit(false) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ink.rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Quit…")
                }
                TextButton(
                    onClick = { onQuit(true) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = ink.healthProblem),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Force quit…")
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
    GlassCard(radius = 10.dp, modifier = modifier.fillMaxHeight()) {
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
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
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
        proc.diskMeterFraction(diskCeiling) to ink.diskRead
    }
    "power" -> {
        val frac = ((proc.powerWatts ?: 0.0) / powerCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to ink.power
    }
    else -> {
        val frac = (proc.cpuPercent / cpuCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to ink.cpu
    }
}
