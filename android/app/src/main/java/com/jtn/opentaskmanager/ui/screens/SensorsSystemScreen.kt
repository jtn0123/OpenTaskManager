package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionSensorReading
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.SensorPage
import com.jtn.opentaskmanager.ui.components.GraphKeySquare
import com.jtn.opentaskmanager.ui.components.InstrumentLevelBar
import com.jtn.opentaskmanager.ui.components.InstrumentTab
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.components.PanelNotice
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import kotlin.math.roundToInt

@Composable
fun SensorsSystemScreen(
    ui: CompanionUiState,
    onSelectPage: (SensorPage) -> Unit,
    onRetry: () -> Unit,
) {
    val ink = OtmTheme.ink
    val readings = ui.sensorPage == SensorPage.READINGS
    val readingsList = rememberLazyListState()
    val systemList = rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp)) {
            SensorPage.entries.forEach { page ->
                InstrumentTab(
                    label = page.label,
                    selected = page == ui.sensorPage,
                    accent = ink.lamp,
                    onClick = { onSelectPage(page) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val missing = if (readings) ui.sensors == null else ui.system == null && ui.dataSourceHealth == null
        val failure = when {
            readings && ui.sensorsFailed -> "the Mac’s sensors"
            !readings && ui.systemFailed && ui.healthFailed -> "system information and data sources"
            !readings && ui.systemFailed -> "system information"
            !readings && ui.healthFailed -> "data sources"
            else -> null
        }
        if (missing && failure == null) {
            if (ui.connectionError == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ink.lamp)
                }
            }
            return@Column
        }
        LazyColumn(
            state = if (readings) readingsList else systemList,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            if (failure != null && ui.connectionError == null) {
                item("error") {
                    PanelNotice("Readings unavailable", "Couldn’t refresh $failure.", "Retry", onRetry)
                }
            }
            if (readings) {
                sensorCards(ui, ink)
            } else {
                systemCards(ui, ink)
            }
        }
    }
}

private fun LazyListScope.sensorCards(ui: CompanionUiState, ink: OtmInk) {
    val sensors = ui.sensors?.takeUnless { ui.sensorsFailed } ?: return
    item("thermalState") {
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitleRow(
                    icon = Icons.Default.Thermostat,
                    tint = ink.ink2,
                    title = "Thermal state",
                    trailing = {
                        CalmStatusPill(
                            label = OtmFormat.humanStatus(sensors.thermalState),
                            color = thermalStateColor(sensors.thermalState, ink),
                        )
                    },
                )
                if (sensors.readings.isEmpty()) {
                    Text(
                        "This Mac hasn’t reported any sensor readings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.ink2,
                    )
                }
            }
        }
    }
    sensors.readings.groupBy { it.group }.forEach { (group, rows) ->
        item("group:$group") {
            val accent = sensorGroupColor(group, ink)
            var expanded by rememberSaveable { mutableStateOf(true) }
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable(role = Role.Button, onClick = { expanded = !expanded })
                        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GraphKeySquare(color = accent, size = 8.dp)
                    Text(
                        formatSensorGroupName(group),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ink.ink,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (!expanded) {
                        Text(
                            if (rows.size == 1) "1 reading" else "${rows.size} readings",
                            style = MaterialTheme.typography.labelSmall,
                            color = ink.ink2,
                        )
                    }
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = ink.ink2)
                }
                if (expanded) {
                    GlassRule()
                    Column(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rows.forEach { row -> SensorReadingRow(reading = row, accentColor = accent) }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.systemCards(ui: CompanionUiState, ink: OtmInk) {
    ui.system?.takeUnless { ui.systemFailed }?.let { info ->
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SectionTitleRow(
                        icon = Icons.Default.Computer,
                        tint = ink.cpu,
                        title = "About this Mac",
                    )
                    InfoRow("Host", info.hostName)
                    InfoRow("Model", "${info.modelName} (${info.modelIdentifier})")
                    InfoRow("Chip", "${info.chipName} · ${info.architecture}")
                    InfoRow("Cores", "${info.physicalCores} physical / ${info.logicalCores} logical")
                    InfoRow("Memory", OtmFormat.bytes(info.memoryBytes))
                    InfoRow("OS", "${info.osName} ${info.osVersion}" + if (info.osBuild.isNotBlank()) " (${info.osBuild})" else "")
                    InfoRow("Uptime", OtmFormat.uptime(info.uptimeSeconds))
                    if (info.gpuNames.isNotEmpty()) {
                        InfoRow("GPU", info.gpuNames.joinToString(", "))
                    }
                }
            }
        }
        if (info.volumes.isNotEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SectionTitleRow(
                            icon = Icons.Default.Storage,
                            tint = ink.diskRead,
                            title = "Volumes",
                        )
                        info.volumes.forEachIndexed { index, vol ->
                            if (index > 0) GlassRule()
                            VolumeUsageRow(volume = vol)
                        }
                    }
                }
            }
        }
    }

    ui.dataSourceHealth?.let { health ->
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val attentionCount = health.sources.count { it.status.lowercase() in setOf("degraded", "unavailable") }
                    val healthy = health.sources.count { it.status.equals("healthy", ignoreCase = true) }
                    SectionTitleRow(
                        icon = Icons.Default.HealthAndSafety,
                        tint = when {
                            attentionCount > 0 -> ink.healthWarning
                            healthy < health.sources.size -> ink.ink2
                            else -> ink.healthOk
                        },
                        title = "Data sources",
                        trailing = {
                            CalmStatusPill(
                                label = when (attentionCount) {
                                    0 -> "$healthy of ${health.sources.size} OK"
                                    1 -> "1 needs review"
                                    else -> "$attentionCount need review"
                                },
                                color = if (attentionCount > 0) ink.healthWarning else ink.ink2,
                                showDot = false,
                            )
                        },
                    )
                    health.sources.forEachIndexed { index, src ->
                        if (index > 0) GlassRule()
                        val (statusLabel, statusColor) = dataSourceStatusStyle(
                            status = src.status,
                            ink = ink,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = src.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ink.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                )
                                CalmStatusPill(label = statusLabel, color = statusColor)
                            }
                            Text(
                                text = src.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = ink.ink2,
                            )
                        }
                    }
                    health.recorderFailure?.takeIf { it.isNotBlank() }?.let { failure ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.healthWarning.copy(alpha = 0.10f))
                                .border(1.dp, ink.healthWarning.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = ink.healthWarning,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(15.dp),
                            )
                            Text(
                                text = "Flight recorder · $failure",
                                style = MaterialTheme.typography.labelSmall,
                                color = ink.ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitleRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = ink.ink,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

@Composable
private fun VolumeUsageRow(volume: CompanionVolume) {
    val ink = OtmTheme.ink
    val usedFraction = if (volume.totalBytes > 0L) {
        (volume.usedBytes.toDouble() / volume.totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
    } else {
        0f
    }
    val usedPercent = (usedFraction * 100f).roundToInt()
    val barColor = when {
        usedFraction > 0.90f -> ink.healthProblem
        usedFraction > 0.80f -> ink.healthWarning
        else -> ink.diskRead
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            ) {
                Text(
                    text = volume.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!volume.isInternal) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(ink.insetTile)
                            .border(0.75.dp, ink.insetTileBorder, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "Ext",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = ink.ink2,
                        )
                    }
                }
            }
            Text(
                text = "$usedPercent%",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = barColor,
            )
        }

        InstrumentLevelBar(
            fraction = usedFraction,
            color = barColor,
            height = 7.dp,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${OtmFormat.bytes(volume.usedBytes)} / ${OtmFormat.bytes(volume.totalBytes)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
            Text(
                text = "${OtmFormat.bytes(volume.availableBytes)} free",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ink.ink2,
            )
        }
    }
}

@Composable
private fun SensorReadingRow(
    reading: CompanionSensorReading,
    accentColor: Color,
) {
    val ink = OtmTheme.ink
    val valueText = OtmFormat.sensorValue(reading.value, reading.unit, reading.note)
    val minVal = reading.minValue
    val maxVal = reading.maxValue

    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = reading.label,
                style = MaterialTheme.typography.bodyMedium,
                color = ink.ink,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (reading.value == null) ink.ink2 else ink.ink,
            )
        }

        if (minVal != null && maxVal != null && minVal.isFinite() && maxVal.isFinite()) {
            SensorRangeBar(
                minValue = minVal,
                maxValue = maxVal,
                currentValue = reading.value?.takeIf { it.isFinite() },
                unit = reading.unit,
                accentColor = accentColor,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Low ${OtmFormat.sensorValue(minVal, reading.unit, null)}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = ink.ink2,
                )
                Text(
                    text = "High ${OtmFormat.sensorValue(maxVal, reading.unit, null)}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = ink.ink2,
                )
            }
        }
    }
}

@Composable
private fun SensorRangeBar(
    minValue: Double,
    maxValue: Double,
    currentValue: Double?,
    unit: String,
    accentColor: Color,
) {
    val ink = OtmTheme.ink
    val trackColor = ink.rule.copy(alpha = 0.65f)
    val tickColor = ink.ink
    val (scaleLow, scaleHigh) = sensorScaleBounds(minValue, maxValue, currentValue, unit)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val trackHeight = 4.dp.toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val trackRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = trackRadius,
        )

        val span = scaleHigh - scaleLow
        if (span <= 0.0) return@Canvas

        fun xFor(v: Double): Float =
            (((v - scaleLow) / span).coerceIn(0.0, 1.0) * size.width.toDouble()).toFloat()

        val lowBound = minOf(minValue, maxValue)
        val highBound = maxOf(minValue, maxValue)
        val minBandWidth = minOf(4.dp.toPx(), size.width)
        val startX = xFor(lowBound).coerceAtMost((size.width - minBandWidth).coerceAtLeast(0f))
        val bandWidth = (xFor(highBound) - startX).coerceIn(minBandWidth, (size.width - startX).coerceAtLeast(minBandWidth))

        drawRoundRect(
            color = accentColor.copy(alpha = 0.72f),
            topLeft = Offset(startX, trackTop),
            size = Size(bandWidth, trackHeight),
            cornerRadius = trackRadius,
        )

        if (currentValue != null) {
            val tickWidth = 2.5.dp.toPx()
            val tickX = (xFor(currentValue) - tickWidth / 2f).coerceIn(0f, (size.width - tickWidth).coerceAtLeast(0f))
            drawRoundRect(
                color = tickColor,
                topLeft = Offset(tickX, 0f),
                size = Size(tickWidth, size.height),
                cornerRadius = CornerRadius(tickWidth / 2f, tickWidth / 2f),
            )
        }
    }
}

@Composable
private fun CalmStatusPill(
    label: String,
    color: Color,
    showDot: Boolean = true,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(ink.insetTile)
            .border(0.75.dp, ink.insetTileBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = ink.ink2,
            modifier = Modifier.widthIn(max = 132.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = ink.ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun dataSourceStatusStyle(status: String, ink: OtmInk): Pair<String, Color> =
    when (status.lowercase()) {
        "healthy" -> "Healthy" to ink.healthOk
        "degraded" -> "Degraded" to ink.healthWarning
        "paused" -> "Paused" to ink.power
        "unavailable" -> "Unavailable" to ink.healthProblem
        "disabled" -> "Disabled" to ink.ink2
        else -> status.replaceFirstChar { it.uppercase() } to ink.ink2
    }

private fun thermalStateColor(state: String, ink: OtmInk): Color = when (state.lowercase()) {
    "nominal" -> ink.healthOk
    "fair" -> ink.healthWarning
    "serious" -> ink.networkDown
    "critical" -> ink.healthProblem
    else -> ink.cpu
}

private fun formatSensorGroupName(group: String): String = when (group.lowercase()) {
    "cpu" -> "CPU"
    "gpu" -> "GPU"
    "neuralengine", "neural_engine", "ane" -> "Neural Engine"
    "chip" -> "Chip"
    "memory", "dram" -> "Memory"
    "storage", "disk" -> "Storage"
    "battery" -> "Battery"
    "fans", "fan" -> "Fans"
    "power" -> "Power"
    "other" -> "Other"
    else -> group.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .replaceFirstChar { it.uppercase() }
}

private fun sensorGroupColor(group: String, ink: OtmInk): Color = when (group.lowercase()) {
    "chip", "thermal", "thermals", "temperature" -> ink.cpu
    "cpu" -> ink.cpu
    "gpu" -> ink.gpu
    "neuralengine", "neural_engine", "ane" -> ink.memoryWired
    "memory", "dram" -> ink.memory
    "storage", "disk" -> ink.diskRead
    "battery" -> ink.healthOk
    "power" -> ink.power
    "fan", "fans" -> ink.slowerTier
    else -> ink.ink2
}

private fun sensorScaleBounds(
    minValue: Double,
    maxValue: Double,
    currentValue: Double?,
    unit: String,
): Pair<Double, Double> {
    val low = listOfNotNull(minValue, maxValue, currentValue).minOrNull() ?: 0.0
    val high = listOfNotNull(minValue, maxValue, currentValue).maxOrNull() ?: 1.0
    return when (unit.lowercase()) {
        "°c", "celsius" -> minOf(0.0, low) to maxOf(105.0, high)
        "%" -> 0.0 to maxOf(100.0, high)
        "fraction" -> 0.0 to maxOf(1.0, high)
        "rpm" -> 0.0 to maxOf(6000.0, high * 1.15)
        "mhz", "megahertz" -> 0.0 to maxOf(1000.0, high * 1.15)
        "w", "watts" -> if (low < 0.0) {
            (low * 1.15) to maxOf(high * 1.15, 1.0)
        } else {
            0.0 to maxOf(10.0, high * 1.2)
        }
        else -> {
            val span = high - low
            if (span > 0.0) {
                val pad = span * 0.2
                val paddedLow = if (low >= 0.0) maxOf(0.0, low - pad) else low - pad
                paddedLow to (high + pad)
            } else if (low >= 0.0) {
                0.0 to maxOf(high * 1.4, 1.0)
            } else {
                (low - 1.0) to (high + 1.0)
            }
        }
    }
}
