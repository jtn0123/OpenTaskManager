package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionSensorReading
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.OtmColors
import kotlin.math.roundToInt

@Composable
fun SensorsSystemScreen(ui: CompanionUiState) {
    val sensors = ui.sensors
    val system = ui.system

    if (sensors == null && system == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        system?.let { info ->
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SectionTitleRow(
                            icon = Icons.Default.Computer,
                            tint = OtmColors.Cpu,
                            title = "Mac System",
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
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SectionTitleRow(
                                icon = Icons.Default.Storage,
                                tint = OtmColors.Disk,
                                title = "Volumes",
                            )
                            info.volumes.forEachIndexed { index, vol ->
                                if (index > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                }
                                VolumeUsageRow(volume = vol)
                            }
                        }
                    }
                }
            }
        }

        ui.dataSourceHealth?.let { health ->
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val attentionCount = health.sources.count {
                            it.status.lowercase() in setOf("degraded", "unavailable")
                        }
                        SectionTitleRow(
                            icon = Icons.Default.HealthAndSafety,
                            tint = if (attentionCount == 0) OtmColors.HealthOk else OtmColors.HealthWarning,
                            title = "Mac Data-Source Health",
                            trailing = {
                                TintedStatusPill(
                                    label = if (attentionCount == 0) "${health.sources.size} OK" else "$attentionCount attention",
                                    color = if (attentionCount == 0) OtmColors.HealthOk else OtmColors.HealthWarning,
                                    showDot = false,
                                )
                            },
                        )
                        health.sources.forEachIndexed { index, src ->
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                            }
                            val (statusLabel, statusColor) = dataSourceStatusStyle(
                                status = src.status,
                                mutedColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    TintedStatusPill(label = statusLabel, color = statusColor)
                                }
                                Text(
                                    text = src.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        health.recorderFailure?.takeIf { it.isNotBlank() }?.let { failure ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OtmColors.HealthWarning.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, OtmColors.HealthWarning.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = OtmColors.HealthWarning,
                                        modifier = Modifier.padding(top = 1.dp).size(15.dp),
                                    )
                                    Text(
                                        text = "Flight Recorder: $failure",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        sensors?.let { sensorList ->
            item {
                val thermalTint = thermalStateColor(sensorList.thermalState)
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitleRow(
                            icon = Icons.Default.Thermostat,
                            tint = OtmColors.Power,
                            title = "Hardware Sensors",
                            trailing = {
                                TintedStatusPill(
                                    label = sensorList.thermalState.replaceFirstChar { it.uppercase() },
                                    color = thermalTint,
                                )
                            },
                        )
                        if (sensorList.readings.isEmpty()) {
                            Text(
                                "No hardware temperature/fan sensors reported by this Mac.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val grouped = sensorList.readings.groupBy { it.group }
                            grouped.forEach { (group, rows) ->
                                val groupColor = sensorGroupColor(group, MaterialTheme.colorScheme.primary)
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 2.dp),
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(groupColor),
                                    )
                                    Text(
                                        text = formatSensorGroupName(group),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = groupColor,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    rows.forEach { row ->
                                        SensorReadingRow(reading = row, accentColor = groupColor)
                                    }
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
private fun SectionTitleRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun VolumeUsageRow(volume: CompanionVolume) {
    val usedFraction = if (volume.totalBytes > 0L) {
        (volume.usedBytes.toDouble() / volume.totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
    } else {
        0f
    }
    val usedPercent = (usedFraction * 100f).roundToInt()
    val barColor = when {
        usedFraction > 0.92f -> OtmColors.HealthProblem
        usedFraction > 0.80f -> OtmColors.HealthWarning
        else -> OtmColors.HealthOk
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            ) {
                Text(
                    text = volume.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!volume.isInternal) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "Ext",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = "$usedPercent%",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.Bold,
                color = barColor,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp),
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = radius,
            )
            if (usedFraction > 0.005f) {
                val fillWidth = (size.width * usedFraction).coerceIn(minOf(size.height, size.width), size.width)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(barColor.copy(alpha = 0.72f), barColor),
                        startX = 0f,
                        endX = fillWidth,
                    ),
                    topLeft = Offset.Zero,
                    size = Size(fillWidth, size.height),
                    cornerRadius = radius,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${OtmFormat.bytes(volume.usedBytes)} / ${OtmFormat.bytes(volume.totalBytes)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${OtmFormat.bytes(volume.availableBytes)} free",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SensorReadingRow(
    reading: CompanionSensorReading,
    accentColor: Color,
) {
    val valueText = OtmFormat.sensorValue(reading.value, reading.unit, reading.note)
    val minVal = reading.minValue
    val maxVal = reading.maxValue

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = reading.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = if (reading.value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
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
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
                Text(
                    text = "High ${OtmFormat.sensorValue(maxVal, reading.unit, null)}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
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
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val tickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
    val (scaleLow, scaleHigh) = sensorScaleBounds(minValue, maxValue, currentValue, unit)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val trackHeight = 5.dp.toPx()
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
            brush = Brush.horizontalGradient(
                colors = listOf(accentColor.copy(alpha = 0.38f), accentColor.copy(alpha = 0.90f)),
                startX = startX,
                endX = startX + bandWidth,
            ),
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
private fun TintedStatusPill(
    label: String,
    color: Color,
    showDot: Boolean = true,
) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 132.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun dataSourceStatusStyle(status: String, mutedColor: Color): Pair<String, Color> =
    when (status.lowercase()) {
        "healthy" -> "Healthy" to OtmColors.HealthOk
        "degraded" -> "Degraded" to OtmColors.HealthWarning
        "paused" -> "Paused" to OtmColors.Disk
        "unavailable" -> "Unavailable" to OtmColors.HealthProblem
        "disabled" -> "Disabled" to mutedColor
        else -> status.replaceFirstChar { it.uppercase() } to mutedColor
    }

private fun thermalStateColor(state: String): Color = when (state.lowercase()) {
    "nominal" -> OtmColors.HealthOk
    "fair" -> OtmColors.Disk
    "serious" -> OtmColors.HealthWarning
    "critical" -> OtmColors.HealthProblem
    else -> OtmColors.Cpu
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

private fun sensorGroupColor(group: String, fallback: Color): Color = when (group.lowercase()) {
    "chip", "thermal", "thermals", "temperature" -> OtmColors.Power
    "cpu" -> OtmColors.Cpu
    "gpu" -> OtmColors.Gpu
    "neuralengine", "neural_engine", "ane" -> OtmColors.Network
    "memory", "dram" -> OtmColors.Memory
    "storage", "disk" -> OtmColors.Disk
    "battery" -> OtmColors.HealthOk
    "power" -> OtmColors.Power
    "fan", "fans" -> OtmColors.Network
    else -> fallback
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
