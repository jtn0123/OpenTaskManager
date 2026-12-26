package com.jtn.opentaskmanager.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.ui.theme.OtmColors

data class ChartLegendItem(
    val label: String,
    val value: String = "",
    val color: Color,
)

@Composable
fun LiveSparkline(
    values: List<Double>,
    color: Color,
    modifier: Modifier = Modifier,
    fixedMax: Double? = null,
    secondaryValues: List<Double>? = null,
    secondaryColor: Color? = null,
    topAxisLabel: String? = null,
    bottomAxisLabel: String? = null,
) {
    val wellShape = RoundedCornerShape(8.dp)
    val wellBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
    val wellBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    if (values.size < 2) {
        Box(
            modifier = modifier
                .clip(wellShape)
                .background(wellBg)
                .border(0.75.dp, wellBorder, wellShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Collecting…",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
            )
        }
        return
    }

    val hGridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
    val vGridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.11f)
    val axisBackdrop = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)

    Box(
        modifier = modifier
            .clip(wellShape)
            .background(wellBg)
            .border(0.75.dp, wellBorder, wellShape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padH = 3.dp.toPx()
            val padV = 4.dp.toPx()
            val usableW = (w - padH * 2f).coerceAtLeast(1f)
            val usableH = (h - padV * 2f).coerceAtLeast(1f)

            val maxVal = (fixedMax ?: maxOf(
                values.filter { it.isFinite() }.maxOrNull() ?: 1.0,
                secondaryValues?.filter { it.isFinite() }?.maxOrNull() ?: 0.0,
                1e-6,
            )).coerceAtLeast(1e-6)

            // Precision instrument horizontal & vertical guide divisions
            for (i in 1..3) {
                val frac = i / 4f
                val y = padV + usableH * frac
                drawLine(hGridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                val x = w * frac
                drawLine(vGridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }

            fun buildSeriesPaths(series: List<Double>): Triple<Path, Path, Offset>? {
                if (series.size < 2) return null
                val step = usableW / (series.size - 1).coerceAtLeast(1)
                val linePath = Path()
                val fillPath = Path()
                var lastOffset = Offset(padH, h - padV)
                series.forEachIndexed { idx, raw ->
                    val safe = if (raw.isFinite()) raw else 0.0
                    val x = padH + idx * step
                    val clamped = (safe / maxVal).coerceIn(0.0, 1.0)
                    val y = padV + usableH * (1f - clamped.toFloat())
                    lastOffset = Offset(x, y)
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(lastOffset.x, h)
                fillPath.close()
                return Triple(linePath, fillPath, lastOffset)
            }

            fun drawGlowingStroke(linePath: Path, end: Offset, lineColor: Color, isPrimary: Boolean) {
                // Retro-glow outer phosphor halo
                drawPath(
                    path = linePath,
                    color = lineColor.copy(alpha = if (isPrimary) 0.14f else 0.10f),
                    style = Stroke(
                        width = (if (isPrimary) 7.5.dp else 5.5.dp).toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                // Inner warm bloom
                drawPath(
                    path = linePath,
                    color = lineColor.copy(alpha = if (isPrimary) 0.28f else 0.20f),
                    style = Stroke(
                        width = (if (isPrimary) 4.dp else 3.dp).toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                // Crisp primary trace
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(
                        width = (if (isPrimary) 2.dp else 1.75.dp).toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                // Leading-edge phosphor bead
                drawCircle(
                    color = lineColor.copy(alpha = if (isPrimary) 0.30f else 0.22f),
                    radius = (if (isPrimary) 4.dp else 3.dp).toPx(),
                    center = end,
                )
                drawCircle(
                    color = lineColor,
                    radius = (if (isPrimary) 2.dp else 1.5.dp).toPx(),
                    center = end,
                )
            }

            val primary = buildSeriesPaths(values)
            val secondary = if (secondaryValues != null && secondaryColor != null) {
                buildSeriesPaths(secondaryValues)
            } else {
                null
            }

            if (primary != null) {
                drawPath(
                    path = primary.second,
                    brush = Brush.verticalGradient(
                        colors = listOf(color.copy(alpha = 0.26f), color.copy(alpha = 0.01f)),
                    ),
                )
            }
            if (secondary != null && secondaryColor != null) {
                drawGlowingStroke(secondary.first, secondary.third, secondaryColor, isPrimary = false)
            }
            if (primary != null) {
                drawGlowingStroke(primary.first, primary.third, color, isPrimary = true)
            }
        }

        if (!topAxisLabel.isNullOrBlank()) {
            AxisCornerLabel(
                text = topAxisLabel,
                backdrop = axisBackdrop,
                textColor = axisTextColor,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 4.dp, top = 3.dp),
            )
        }
        if (!bottomAxisLabel.isNullOrBlank()) {
            AxisCornerLabel(
                text = bottomAxisLabel,
                backdrop = axisBackdrop,
                textColor = axisTextColor,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 4.dp, bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun AxisCornerLabel(
    text: String,
    backdrop: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontFeatureSettings = "tnum",
            fontSize = 9.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Medium,
        ),
        color = textColor,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(backdrop)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
fun ChartLegendRow(
    items: List<ChartLegendItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(item.color),
                )
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (item.value.isNotBlank()) {
                    Text(
                        text = item.value,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CoreUsageBars(
    coreUsage: List<Double>,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (coreUsage.isEmpty()) return
    val wellShape = RoundedCornerShape(8.dp)
    val wellBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    val wellBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(wellShape)
            .background(wellBg)
            .border(0.75.dp, wellBorder, wellShape)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle background horizontal grid lines (25% / 50% / 75%)
            for (i in 1..3) {
                val y = size.height * (i / 4f)
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }

            val count = coreUsage.size
            val gap = (if (count > 16) 2.dp else 3.dp).toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
            val radius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())

            coreUsage.forEachIndexed { idx, usage ->
                val x = idx * (barWidth + gap)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = radius,
                )
                val safeUsage = if (usage.isFinite()) usage else 0.0
                val frac = safeUsage.coerceIn(0.0, 1.0).toFloat()
                val barH = (size.height * frac).coerceAtLeast(if (frac > 0.01f) 3f else 0f)
                if (barH > 0f) {
                    val barColor = when {
                        frac >= 0.90f -> OtmColors.HealthProblem
                        frac >= 0.70f -> OtmColors.HealthWarning
                        else -> color
                    }
                    val topY = size.height - barH
                    val endY = (topY + barH).coerceAtLeast(topY + 1f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(barColor, barColor.copy(alpha = 0.68f)),
                            startY = topY,
                            endY = endY,
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barWidth, barH),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}

@Composable
fun MemoryBreakdownBar(
    appBytes: Long,
    wiredBytes: Long,
    compressedBytes: Long,
    cachedBytes: Long,
    freeBytes: Long,
    physicalBytes: Long,
    modifier: Modifier = Modifier,
) {
    val app = appBytes.coerceAtLeast(0L)
    val wired = wiredBytes.coerceAtLeast(0L)
    val compressed = compressedBytes.coerceAtLeast(0L)
    val cached = cachedBytes.coerceAtLeast(0L)
    val explicitFree = freeBytes.coerceAtLeast(0L)
    val accounted = app + wired + compressed + cached
    val total = maxOf(physicalBytes, accounted + explicitFree, 1L)
    val free = if (explicitFree > 0L) explicitFree else (total - accounted).coerceAtLeast(0L)
    val denom = (accounted + free).coerceAtLeast(1L).toDouble()

    val freeTrack = MaterialTheme.colorScheme.surfaceVariant
    val dividerColor = MaterialTheme.colorScheme.surface
    val barBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val barShape = RoundedCornerShape(6.dp)

    val segments = listOf(
        Triple("App", app, OtmColors.MemoryApp),
        Triple("Wired", wired, OtmColors.MemoryWired),
        Triple("Compressed", compressed, OtmColors.MemoryCompressed),
        Triple("Cached", cached, OtmColors.MemoryCached),
        Triple("Free", free, freeTrack),
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(barShape)
                .background(freeTrack)
                .border(0.75.dp, barBorder, barShape),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val activeSegments = segments.filter { it.second > 0L }
                val gapPx = 1.5.dp.toPx()
                val totalGaps = (activeSegments.size - 1).coerceAtLeast(0) * gapPx
                val drawWidth = (size.width - totalGaps).coerceAtLeast(1f)
                var cursorX = 0f

                activeSegments.forEachIndexed { idx, (_, bytes, segColor) ->
                    val segW = ((bytes.toDouble() / denom) * drawWidth).toFloat().coerceAtLeast(2f)
                    val remaining = (size.width - cursorX).coerceAtLeast(0f)
                    val actualW = if (idx == activeSegments.lastIndex) remaining else segW.coerceAtMost(remaining)
                    if (actualW > 0f) {
                        drawRect(
                            color = segColor,
                            topLeft = Offset(cursorX, 0f),
                            size = Size(actualW, size.height),
                        )
                        if (segColor != freeTrack) {
                            drawRect(
                                color = Color.White.copy(alpha = 0.14f),
                                topLeft = Offset(cursorX, 0f),
                                size = Size(actualW, size.height * 0.32f),
                            )
                        }
                        cursorX += actualW
                        if (idx < activeSegments.lastIndex && cursorX < size.width) {
                            drawRect(
                                color = dividerColor,
                                topLeft = Offset(cursorX, 0f),
                                size = Size(gapPx, size.height),
                            )
                            cursorX += gapPx
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MemorySegmentStat("App", app, OtmColors.MemoryApp, Modifier.weight(1f))
                MemorySegmentStat("Wired", wired, OtmColors.MemoryWired, Modifier.weight(1f))
                MemorySegmentStat("Compressed", compressed, OtmColors.MemoryCompressed, Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MemorySegmentStat("Cached", cached, OtmColors.MemoryCached, Modifier.weight(1f))
                MemorySegmentStat(
                    "Free",
                    free,
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    Modifier.weight(1f),
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MemorySegmentStat(
    label: String,
    bytes: Long,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = OtmFormat.bytes(bytes),
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
                fontSize = 11.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 11.dp),
        )
    }
}
