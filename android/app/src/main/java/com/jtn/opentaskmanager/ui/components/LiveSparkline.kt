package com.jtn.opentaskmanager.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionCPUTier
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import kotlin.math.abs

data class ChartLegendItem(
    val label: String,
    val value: String = "",
    val color: Color,
)

/**
 * Small rounded square colour key matching macOS GraphKeySquare.
 */
@Composable
fun GraphKeySquare(
    color: Color,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(2.dp))
            .background(color),
    )
}

/**
 * Monotone cubic Hermite curve (Fritsch-Carlson) so graphs flow smoothly
 * without jagged straight segments or overshoot past bounds — matching macOS CurveTrace.
 */
internal fun buildMonotoneCurvePaths(
    points: List<Offset>,
    baselineY: Float,
): Pair<Path, Path> {
    val linePath = Path()
    val fillPath = Path()
    if (points.isEmpty()) return linePath to fillPath
    if (points.size == 1) {
        linePath.moveTo(points[0].x, points[0].y)
        return linePath to fillPath
    }

    val n = points.size
    val dx = FloatArray(n - 1)
    val dy = FloatArray(n - 1)
    val slope = FloatArray(n - 1)
    for (i in 0 until n - 1) {
        dx[i] = (points[i + 1].x - points[i].x).coerceAtLeast(1e-4f)
        dy[i] = points[i + 1].y - points[i].y
        slope[i] = dy[i] / dx[i]
    }

    val tangents = FloatArray(n)
    tangents[0] = slope[0]
    tangents[n - 1] = slope[n - 2]
    for (i in 1 until n - 1) {
        if (slope[i - 1] * slope[i] <= 0f) {
            tangents[i] = 0f
        } else {
            val w1 = 2f * dx[i] + dx[i - 1]
            val w2 = dx[i] + 2f * dx[i - 1]
            tangents[i] = (w1 + w2) / (w1 / slope[i - 1] + w2 / slope[i])
        }
    }
    for (i in 0 until n - 1) {
        if (abs(slope[i]) < 1e-6f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
        } else {
            val a = tangents[i] / slope[i]
            val b = tangents[i + 1] / slope[i]
            val h = a * a + b * b
            if (h > 9f) {
                val tau = 3f / kotlin.math.sqrt(h)
                tangents[i] = tau * a * slope[i]
                tangents[i + 1] = tau * b * slope[i]
            }
        }
    }

    linePath.moveTo(points[0].x, points[0].y)
    fillPath.moveTo(points[0].x, baselineY)
    fillPath.lineTo(points[0].x, points[0].y)
    for (i in 0 until n - 1) {
        val h = dx[i] / 3f
        val c1x = points[i].x + h
        val c1y = points[i].y + tangents[i] * h
        val c2x = points[i + 1].x - h
        val c2y = points[i + 1].y - tangents[i + 1] * h
        val p2 = points[i + 1]
        linePath.cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
        fillPath.cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
    }
    fillPath.lineTo(points.last().x, baselineY)
    fillPath.close()
    return linePath to fillPath
}

/**
 * Smooth glass instrument graph: lies directly on the glass sheet with crisp
 * horizontal hairline rules, soft vertical wash, night-only phosphor bloom,
 * and a crisp live head marker.
 */
@Composable
fun LiveSparkline(
    values: List<Double>,
    color: Color,
    modifier: Modifier = Modifier,
    fixedMax: Double? = null,
    secondaryValues: List<Double>? = null,
    secondaryColor: Color? = null,
    secondaryDashed: Boolean = true,
    fillPrimary: Boolean = true,
    gridRows: Int = 2,
    topAxisLabel: String? = null,
    midAxisLabel: String? = null,
    bottomAxisLabel: String? = null,
    trailingAxis: Boolean = false,
) {
    val ink = OtmTheme.ink
    val ruleColor = ink.rule
    val axisColor = ink.ink2

    if (values.size < 2) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "Collecting…",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = axisColor.copy(alpha = 0.72f),
            )
        }
        return
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padTop = 5.dp.toPx()
            val padBottom = 3.dp.toPx()
            val padRight = 4.dp.toPx()
            val usableW = (w - padRight).coerceAtLeast(1f)
            val usableH = (h - padTop - padBottom).coerceAtLeast(1f)
            val baselineY = padTop + usableH

            val maxVal = (fixedMax ?: maxOf(
                values.filter { it.isFinite() }.maxOrNull() ?: 1.0,
                secondaryValues?.filter { it.isFinite() }?.maxOrNull() ?: 0.0,
                1e-6,
            )).coerceAtLeast(1e-6)

            // Crisp horizontal hairline rules only (no vertical box clutter, matching macOS glass).
            val ruleStroke = 0.75.dp.toPx()
            for (i in 0..gridRows) {
                val frac = i.toFloat() / gridRows.coerceAtLeast(1).toFloat()
                val y = padTop + usableH * frac
                drawLine(
                    color = ruleColor.copy(alpha = if (i == gridRows) 0.9f else 0.55f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = ruleStroke,
                )
            }

            fun mapPoints(series: List<Double>): List<Offset> {
                if (series.size < 2) return emptyList()
                val step = usableW / (series.size - 1).coerceAtLeast(1)
                return series.mapIndexed { idx, raw ->
                    val safe = if (raw.isFinite()) raw else 0.0
                    val x = idx * step
                    val clamped = (safe / maxVal).coerceIn(0.0, 1.0)
                    val y = padTop + usableH * (1f - clamped.toFloat())
                    Offset(x, y)
                }
            }

            fun drawTrace(
                linePath: Path,
                fillPath: Path,
                end: Offset,
                lineColor: Color,
                withFill: Boolean,
                dashed: Boolean,
                isPrimary: Boolean,
            ) {
                if (withFill) {
                    val topAlpha = if (ink.isDark) 0.44f else 0.30f
                    val footAlpha = if (ink.isDark) 0.06f else 0.05f
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = topAlpha), lineColor.copy(alpha = footAlpha)),
                            startY = padTop,
                            endY = baselineY,
                        ),
                    )
                }

                val dashEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) else null

                // Subtle phosphor bloom by night only (day glass stays razor crisp).
                if (ink.isDark) {
                    drawPath(
                        path = linePath,
                        color = lineColor.copy(alpha = if (isPrimary) 0.22f else 0.14f),
                        style = Stroke(
                            width = (if (isPrimary) 6.dp else 4.5.dp).toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = dashEffect,
                        ),
                    )
                }

                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(
                        width = (if (isPrimary) 2.dp else 1.5.dp).toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = dashEffect,
                    ),
                )

                // Live head marker at the latest reading.
                if (ink.isDark) {
                    drawCircle(
                        color = lineColor.copy(alpha = if (isPrimary) 0.32f else 0.22f),
                        radius = (if (isPrimary) 4.5.dp else 3.2.dp).toPx(),
                        center = end,
                    )
                }
                drawCircle(
                    color = lineColor,
                    radius = (if (isPrimary) 2.4.dp else 1.8.dp).toPx(),
                    center = end,
                )
            }

            val primaryPts = mapPoints(values)
            val secondaryPts = if (secondaryValues != null && secondaryColor != null && secondaryValues.size >= 2) {
                mapPoints(secondaryValues)
            } else {
                emptyList()
            }

            if (secondaryPts.size >= 2 && secondaryColor != null) {
                val (sLine, sFill) = buildMonotoneCurvePaths(secondaryPts, baselineY)
                drawTrace(
                    linePath = sLine,
                    fillPath = sFill,
                    end = secondaryPts.last(),
                    lineColor = secondaryColor,
                    withFill = !secondaryDashed,
                    dashed = secondaryDashed,
                    isPrimary = false,
                )
            }

            if (primaryPts.size >= 2) {
                val (pLine, pFill) = buildMonotoneCurvePaths(primaryPts, baselineY)
                drawTrace(
                    linePath = pLine,
                    fillPath = pFill,
                    end = primaryPts.last(),
                    lineColor = color,
                    withFill = fillPrimary,
                    dashed = false,
                    isPrimary = true,
                )
            }
        }

        val alignTop = if (trailingAxis) Alignment.TopEnd else Alignment.TopStart
        val alignMid = if (trailingAxis) Alignment.CenterEnd else Alignment.CenterStart
        val alignBot = if (trailingAxis) Alignment.BottomEnd else Alignment.BottomStart
        if (!topAxisLabel.isNullOrBlank()) {
            AxisMarkLabel(
                text = topAxisLabel,
                color = axisColor,
                modifier = Modifier
                    .align(alignTop)
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
        if (!midAxisLabel.isNullOrBlank()) {
            AxisMarkLabel(
                text = midAxisLabel,
                color = axisColor,
                modifier = Modifier
                    .align(alignMid)
                    .padding(horizontal = 2.dp),
            )
        }
        if (!bottomAxisLabel.isNullOrBlank()) {
            AxisMarkLabel(
                text = bottomAxisLabel,
                color = axisColor,
                modifier = Modifier
                    .align(alignBot)
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun AxisMarkLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val glass = OtmTheme.ink.glass
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
        ),
        color = color.copy(alpha = 0.88f),
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(glass.copy(alpha = 0.78f))
            .padding(horizontal = 3.dp, vertical = 0.5.dp),
    )
}

/**
 * Smooth easing level bar let into the glass (matching macOS PerformanceHero.LevelBar & StorageBar).
 */
@Composable
fun InstrumentLevelBar(
    fraction: Float?,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 7.dp,
) {
    val ink = OtmTheme.ink
    val target = fraction?.coerceIn(0f, 1f) ?: 0f
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "instrumentLevel",
    )
    val trackColor = ink.rule.copy(alpha = if (ink.isDark) 0.55f else 0.7f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = r,
        )
        if (fraction != null && animated > 0.004f) {
            val fillW = (size.width * animated).coerceIn(minOf(size.height, size.width), size.width)
            drawRoundRect(
                color = color,
                topLeft = Offset.Zero,
                size = Size(fillW, size.height),
                cornerRadius = r,
            )
        }
    }
}

@Composable
fun ChartLegendRow(
    items: List<ChartLegendItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val ink = OtmTheme.ink
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                GraphKeySquare(color = item.color, size = 8.dp)
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (item.value.isNotBlank()) {
                    Text(
                        text = item.value,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ink.ink,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Solid smooth core usage bars directly on glass (matching macOS Overview CoreMeters):
 * fastest tier in CPU blue, slower tier in vivid teal, separated by a subtle tier gap.
 */
@Composable
fun CoreUsageBars(
    coreUsage: List<Double>,
    color: Color,
    tiers: List<CompanionCPUTier> = emptyList(),
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    if (coreUsage.isEmpty()) return
    val ink = OtmTheme.ink
    val secondaryColor = ink.slowerTier
    val fastTierCount = tiers.sortedBy { it.level }.firstOrNull()?.logicalCPUs
        ?.takeIf { it > 0 && it < coreUsage.size }
    val ruleColor = ink.rule

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
        ) {
            val h = size.height
            val w = size.width
            // Subtle 50% and 100% hairline guides
            drawLine(ruleColor.copy(alpha = 0.45f), Offset(0f, 0f), Offset(w, 0f), strokeWidth = 0.75.dp.toPx())
            drawLine(ruleColor.copy(alpha = 0.45f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 0.75.dp.toPx())
            drawLine(ruleColor.copy(alpha = 0.85f), Offset(0f, h), Offset(w, h), strokeWidth = 0.75.dp.toPx())

            val count = coreUsage.size
            val tierGap = if (fastTierCount != null) 8.dp.toPx() else 0f
            val gap = (if (count > 16) 2.5.dp else 3.5.dp).toPx()
            val barWidth = ((w - gap * (count - 1) - tierGap) / count).coerceAtLeast(2.5f)
            val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())

            var x = 0f
            coreUsage.forEachIndexed { idx, raw ->
                if (fastTierCount != null && idx == fastTierCount) {
                    x += tierGap
                }
                val isFast = fastTierCount == null || idx < fastTierCount
                val barColor = if (isFast) color else secondaryColor
                val trackColor = barColor.copy(alpha = if (ink.isDark) 0.11f else 0.13f)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, h),
                    cornerRadius = radius,
                )

                val safe = if (raw.isFinite()) raw else 0.0
                val frac = safe.coerceIn(0.0, 1.0).toFloat()
                val barH = (h * frac).coerceAtLeast(if (frac > 0.01f) 3f else 0f)
                if (barH > 0f) {
                    val topY = h - barH
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, topY),
                        size = Size(barWidth, barH),
                        cornerRadius = radius,
                    )
                }
                x += barWidth + gap
            }
        }

        if (tiers.size >= 2) {
            val ordered = tiers.sortedBy { it.level }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ordered.forEachIndexed { idx, tier ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        GraphKeySquare(color = if (idx == 0) color else secondaryColor, size = 7.dp)
                        Text(
                            text = "${tier.logicalCPUs} ${tier.name.lowercase()}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = ink.ink2,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Solid segmented memory breakdown bar matching macOS Overview MemoryMeter:
 * App purple, Wired pink, Compressed orange, optional Cached cyan, over a calm Free track.
 */
@Composable
fun MemoryBreakdownBar(
    appBytes: Long,
    wiredBytes: Long,
    compressedBytes: Long,
    cachedBytes: Long,
    freeBytes: Long,
    physicalBytes: Long,
    showCached: Boolean = true,
    swapUsedBytes: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    val app = appBytes.coerceAtLeast(0L)
    val wired = wiredBytes.coerceAtLeast(0L)
    val compressed = compressedBytes.coerceAtLeast(0L)
    val cached = if (showCached) cachedBytes.coerceAtLeast(0L) else 0L
    val explicitFree = freeBytes.coerceAtLeast(0L)
    val accounted = app + wired + compressed + cached
    val total = maxOf(physicalBytes, accounted + explicitFree, 1L)
    val free = if (explicitFree > 0L) explicitFree else (total - accounted).coerceAtLeast(0L)
    val denom = maxOf(physicalBytes, accounted + free, 1L).toDouble()

    val trackColor = ink.rule.copy(alpha = if (ink.isDark) 0.45f else 0.65f)
    val dividerColor = ink.glass
    val barShape = RoundedCornerShape(4.dp)

    val coloredSegments = buildList {
        if (app > 0L) add(app to ink.memory)
        if (wired > 0L) add(wired to ink.memoryWired)
        if (compressed > 0L) add(compressed to ink.memoryCompressed)
        if (showCached && cached > 0L) add(cached to ink.memoryCached)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(barShape)
                .background(trackColor),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gapPx = 1.5.dp.toPx()
                var cursorX = 0f
                coloredSegments.forEachIndexed { idx, (bytes, segColor) ->
                    val rawW = ((bytes.toDouble() / denom) * size.width).toFloat()
                    val segW = rawW.coerceAtLeast(2.dp.toPx()).coerceAtMost((size.width - cursorX).coerceAtLeast(0f))
                    if (segW > 0f) {
                        drawRect(
                            color = segColor,
                            topLeft = Offset(cursorX, 0f),
                            size = Size(segW, size.height),
                        )
                        cursorX += segW
                        if (idx < coloredSegments.lastIndex && cursorX < size.width) {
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
                MemorySegmentStat("App", app, ink.memory, Modifier.weight(1f))
                MemorySegmentStat("Wired", wired, ink.memoryWired, Modifier.weight(1f))
                MemorySegmentStat("Compressed", compressed, ink.memoryCompressed, Modifier.weight(1f))
            }
            if (showCached || swapUsedBytes > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showCached) {
                        MemorySegmentStat("Cached", cached, ink.memoryCached, Modifier.weight(1f))
                    }
                    MemorySegmentStat("Free", free, ink.ink2.copy(alpha = 0.5f), Modifier.weight(1f))
                    if (swapUsedBytes > 0L) {
                        MemorySegmentStat("Swap", swapUsedBytes, ink.memorySwap, Modifier.weight(1f))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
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
    val ink = OtmTheme.ink
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            GraphKeySquare(color = color, size = 7.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = ink.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = OtmFormat.bytes(bytes),
            style = MaterialTheme.typography.labelMedium.copy(
                fontFeatureSettings = "tnum",
                fontSize = 12.sp,
            ),
            color = ink.ink,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
