package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.OtmColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessesScreen(
    ui: CompanionUiState,
    onFilterChange: (sort: String?, search: String?, includeSystem: Boolean?) -> Unit,
    onProcessAction: (pid: Int, startTimeMs: Long?, action: String) -> Unit,
    onSampleProcess: (pid: Int, startTimeMs: Long?) -> Unit,
    onDismissSample: () -> Unit,
) {
    val list = ui.processes
    var selectedProcess by remember { mutableStateOf<CompanionProcess?>(null) }
    var confirmForceQuit by remember { mutableStateOf<CompanionProcess?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = ui.processSearch,
            onValueChange = { onFilterChange(null, it, null) },
            placeholder = { Text("Search process, PID, or user…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (ui.processSearch.isNotEmpty()) {
                    IconButton(onClick = { onFilterChange(null, "", null) }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("cpu" to "CPU", "memory" to "Memory", "disk" to "Disk", "power" to "Power", "name" to "Name")
                .forEach { (key, label) ->
                    FilterChip(
                        selected = ui.processSort == key,
                        onClick = { onFilterChange(key, null, null) },
                        label = { Text(label) },
                    )
                }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            SystemTogglePill(
                checked = ui.includeSystemProcesses,
                onClick = { onFilterChange(null, null, !ui.includeSystemProcesses) },
            )
        }

        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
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

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(list.processes, key = { it.pid }) { proc ->
                    val (meterFraction, meterColor) = processMeterSpec(
                        proc = proc,
                        sort = ui.processSort,
                        cpuCeiling = cpuCeiling,
                        memoryCeiling = memoryCeiling,
                        diskCeiling = diskCeiling,
                        powerCeiling = powerCeiling,
                    )
                    ProcessRowCard(
                        proc = proc,
                        sort = ui.processSort,
                        meterFraction = meterFraction,
                        meterColor = meterColor,
                        onClick = { selectedProcess = proc },
                    )
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    selectedProcess?.let { proc ->
        val controlsAllowed = list?.controlsAllowed ?: ui.overview?.controlsAllowed ?: false
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedProcess = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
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
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Force Quit ${proc.displayName}?") },
            text = { Text("PID ${proc.pid} will be terminated immediately with SIGKILL and unsaved work may be lost.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmForceQuit = null
                        onProcessAction(proc.pid, proc.startTimeMs, "forceQuit")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Force Quit") }
            },
            dismissButton = {
                TextButton(onClick = { confirmForceQuit = null }) { Text("Cancel") }
            },
        )
    }

    if (ui.isSamplingProcess) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Sampling Process…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text("Running /usr/bin/sample on your Mac (2 seconds)…")
                }
            },
            confirmButton = {},
        )
    }

    ui.sampleResult?.let { sample ->
        AlertDialog(
            onDismissRequest = onDismissSample,
            title = { Text("Sample · ${sample.processName} (${sample.pid})") },
            text = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        Text(
                            text = sample.output,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissSample) { Text("Done") }
            },
        )
    }
}

@Composable
private fun SystemTogglePill(
    checked: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val bgColor = if (checked) activeColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
    val borderColor = if (checked) activeColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val contentColor = if (checked) activeColor else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = contentColor,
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
}

@Composable
private fun ProcessRowCard(
    proc: CompanionProcess,
    sort: String,
    meterFraction: Float,
    meterColor: Color,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (meterFraction >= 0.015f) {
                        val barWidth = (size.width * meterFraction.coerceIn(0f, 1f)).coerceAtLeast(4.dp.toPx())
                        val startAlpha = 0.05f + 0.07f * meterFraction
                        val endAlpha = 0.16f + 0.18f * meterFraction
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    meterColor.copy(alpha = startAlpha),
                                    meterColor.copy(alpha = endAlpha),
                                ),
                                startX = 0f,
                                endX = barWidth,
                            ),
                            topLeft = Offset.Zero,
                            size = Size(barWidth, size.height),
                        )
                        val edgeWidth = 2.dp.toPx()
                        drawRect(
                            color = meterColor.copy(alpha = 0.48f),
                            topLeft = Offset((barWidth - edgeWidth).coerceAtLeast(0f), 0f),
                            size = Size(edgeWidth, size.height),
                        )
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (proc.isApp) {
                            ProcessKindBadge(label = "App", color = OtmColors.Cpu)
                        } else if (proc.isSystem) {
                            ProcessKindBadge(label = "Sys", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        text = "PID ${proc.pid} · ${proc.userName} · ${proc.threadCount} thr",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val (primaryValue, primaryColor, secondaryValue) = when (sort) {
                    "memory" -> Triple(
                        OtmFormat.bytes(proc.memoryBytes),
                        OtmColors.Memory,
                        OtmFormat.processCpu(proc.cpuPercent),
                    )
                    "disk" -> Triple(
                        OtmFormat.rate(proc.diskReadBytesPerSec + proc.diskWriteBytesPerSec),
                        OtmColors.Disk,
                        "${OtmFormat.processCpu(proc.cpuPercent)} · ${OtmFormat.bytes(proc.memoryBytes)}",
                    )
                    "power" -> Triple(
                        OtmFormat.watts(proc.powerWatts),
                        OtmColors.Power,
                        "${OtmFormat.processCpu(proc.cpuPercent)} · ${OtmFormat.bytes(proc.memoryBytes)}",
                    )
                    else -> Triple(
                        OtmFormat.processCpu(proc.cpuPercent),
                        when {
                            proc.cpuPercent >= 100.0 -> OtmColors.HealthProblem
                            proc.cpuPercent >= 50.0 -> OtmColors.HealthWarning
                            else -> OtmColors.Cpu
                        },
                        OtmFormat.bytes(proc.memoryBytes),
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = primaryValue,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Bold,
                        color = primaryColor,
                        maxLines = 1,
                    )
                    Text(
                        text = secondaryValue,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProcessKindBadge(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.30f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (proc.isApp) {
                    ProcessKindBadge(label = "App", color = OtmColors.Cpu)
                } else if (proc.isSystem) {
                    ProcessKindBadge(label = "Sys", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                text = "PID ${proc.pid} · Parent ${proc.parentPid} · ${proc.userName} · ${proc.state.replaceFirstChar { it.uppercase() }}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatPill(
                    label = "CPU",
                    value = OtmFormat.processCpu(proc.cpuPercent),
                    detail = proc.gpuFraction?.let { "GPU ${OtmFormat.percent(it)}" }
                        ?: proc.state.replaceFirstChar { it.uppercase() },
                    accent = when {
                        proc.cpuPercent >= 100.0 -> OtmColors.HealthProblem
                        proc.cpuPercent >= 50.0 -> OtmColors.HealthWarning
                        else -> OtmColors.Cpu
                    },
                    modifier = Modifier.weight(1f),
                )
                ProcessStatPill(
                    label = "Memory",
                    value = OtmFormat.bytes(proc.memoryBytes),
                    detail = "Resident footprint",
                    accent = OtmColors.Memory,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProcessStatPill(
                    label = "Disk I/O",
                    value = "R ${OtmFormat.rate(proc.diskReadBytesPerSec)}",
                    detail = "W ${OtmFormat.rate(proc.diskWriteBytesPerSec)}",
                    accent = OtmColors.Disk,
                    modifier = Modifier.weight(1f),
                )
                ProcessStatPill(
                    label = if (proc.powerWatts != null) "Power & Threads" else "Threads",
                    value = proc.powerWatts?.let { OtmFormat.watts(it) } ?: "${proc.threadCount} threads",
                    detail = if (proc.powerWatts != null) "${proc.threadCount} threads" else "Power unavailable",
                    accent = OtmColors.Power,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        proc.executablePath?.takeIf { it.isNotBlank() }?.let { path ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Executable",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = path,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        if (!controlsAllowed) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Enable \"Allow remote actions\" in OpenTaskManager Settings on your Mac to quit or sample processes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onSample,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sample Process (2s)")
                }
                OutlinedButton(
                    onClick = onQuit,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Quit (SIGTERM)")
                }
                Button(
                    onClick = onForceQuit,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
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
private fun ProcessStatPill(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
): Pair<Float, Color> = when (sort) {
    "memory" -> {
        val frac = (proc.memoryBytes.toDouble() / memoryCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to OtmColors.Memory
    }
    "disk" -> {
        val total = proc.diskReadBytesPerSec + proc.diskWriteBytesPerSec
        val frac = (total / diskCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to OtmColors.Disk
    }
    "power" -> {
        val frac = ((proc.powerWatts ?: 0.0) / powerCeiling).coerceIn(0.0, 1.0).toFloat()
        frac to OtmColors.Power
    }
    else -> {
        val frac = (proc.cpuPercent / cpuCeiling).coerceIn(0.0, 1.0).toFloat()
        val color = when {
            proc.cpuPercent >= 100.0 -> OtmColors.HealthProblem
            proc.cpuPercent >= 50.0 -> OtmColors.HealthWarning
            else -> OtmColors.Cpu
        }
        frac to color
    }
}
