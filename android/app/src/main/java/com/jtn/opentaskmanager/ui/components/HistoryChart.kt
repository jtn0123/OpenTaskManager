package com.jtn.opentaskmanager.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jtn.opentaskmanager.data.CompanionFlightHistory
import com.jtn.opentaskmanager.data.CompanionHistoryPoint
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Keep the original time scale and missing values. The Mac's HistoryGap uses 2.5 buckets. */
internal class HistoryTimeline(history: CompanionFlightHistory) {
    val points = history.points.sortedBy { it.timestampMs }.distinctBy { it.timestampMs }
    private val start = points.firstOrNull()?.timestampMs ?: 0L
    private val span = ((points.lastOrNull()?.timestampMs ?: start) - start).coerceAtLeast(1L)
    private val gapMs = history.bucketSeconds * 2.5 * 1000.0

    fun position(index: Int): Float = ((points[index].timestampMs - start).toDouble() / span).toFloat()

    fun closest(time: Long): Int = points.indices.minBy { abs(points[it].timestampMs - time) }

    fun timeAt(fraction: Float): Long = start + (fraction.coerceIn(0f, 1f).toDouble() * span).toLong()

    fun runs(read: (CompanionHistoryPoint) -> Double?): List<IntRange> = buildList {
        var first: Int? = null
        points.forEachIndexed { index, point ->
            val present = read(point)?.isFinite() == true
            val begin = first
            if (begin != null && (!present || point.timestampMs - points[index - 1].timestampMs > gapMs)) {
                add(begin until index)
                first = null
            }
            if (present && first == null) first = index
        }
        first?.let { add(it..points.lastIndex) }
    }
}

@Composable
fun HistoryChart(history: CompanionFlightHistory) {
    val ink = OtmTheme.ink
    val timeline = remember(history.points, history.bucketSeconds) { HistoryTimeline(history) }
    val points = timeline.points
    if (points.isEmpty()) {
        Text("No readings in this range. Try a longer interval.", style = MaterialTheme.typography.bodyMedium, color = ink.ink2)
        return
    }
    var selectedTime by rememberSaveable(history.range) { mutableStateOf<Long?>(null) }
    val selected = selectedTime?.let(timeline::closest) ?: points.lastIndex
    val current = points[selected]
    val clock = remember(history.range) {
        SimpleDateFormat(if (history.range == "1h") "HH:mm:ss" else "HH:mm", Locale.getDefault())
    }
    val date = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }
    val acrossDays = date.format(Date(points.first().timestampMs)) != date.format(Date(points.last().timestampMs))
    fun timeLabel(point: CompanionHistoryPoint): String {
        val instant = Date(point.timestampMs)
        return (if (acrossDays) date.format(instant) + " · " else "") + clock.format(instant)
    }
    fun select(index: Int) {
        selectedTime = if (index == points.lastIndex) null else points[index].timestampMs
    }
    val cpu = remember(timeline) { timeline.runs { it.cpu } }
    val memory = remember(timeline) { timeline.runs { it.memory } }
    val caption = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val showPlot = points.size > 1 && (cpu.isNotEmpty() || memory.isNotEmpty())
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChartLegendRow(
                listOf(
                    ChartLegendItem("CPU", current.cpu?.let(OtmFormat::percent) ?: "—", ink.cpu),
                    ChartLegendItem("Memory", current.memory?.let(OtmFormat::percent) ?: "—", ink.memory),
                ),
            )
            val details = listOfNotNull(
                current.cpuPeak?.let { "CPU peak ${OtmFormat.percent(it)}" },
                current.gpu?.let { "GPU ${OtmFormat.percent(it)}" },
                current.systemWatts?.let { OtmFormat.watts(it) },
                current.chipCelsius?.let { OtmFormat.sensorValue(it, "°C", null) },
            )
            if (details.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    details.forEach { Text(it, style = caption, color = ink.ink2) }
                }
            }
        }
        if (points.size == 1) {
            Text("Only reading · ${timeLabel(current)}", style = caption, color = ink.ink2)
            return@Column
        }
        if (showPlot) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .pointerInput(timeline) {
                        detectTapGestures { select(timeline.closest(timeline.timeAt(it.x / size.width))) }
                    }
                    .pointerInput(timeline) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            select(timeline.closest(timeline.timeAt(change.position.x / size.width)))
                        }
                    },
            ) {
                val w = size.width
                val h = size.height
                fun x(i: Int) = timeline.position(i) * w
                fun y(value: Double) = h * (1f - value.coerceIn(0.0, 1.0).toFloat())
                for (step in 0..4) {
                    val at = h * step / 4
                    drawLine(ink.rule, Offset(0f, at), Offset(w, at), 0.75.dp.toPx())
                }
                fun plot(runs: List<IntRange>, color: Color, value: (CompanionHistoryPoint) -> Double?) {
                    for (range in runs) {
                        val offsets = range.map { Offset(x(it), y(checkNotNull(value(points[it])))) }
                        if (offsets.size == 1) {
                            drawCircle(color, 2.dp.toPx(), offsets.single())
                        } else {
                            val (line, area) = buildMonotoneCurvePaths(offsets, h)
                            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.02f))))
                            drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                    value(current)?.let {
                        val center = Offset(x(selected), y(it))
                        drawCircle(ink.glass, 5.dp.toPx(), center)
                        drawCircle(color, 3.5.dp.toPx(), center)
                    }
                }
                drawLine(ink.ink2, Offset(x(selected), 0f), Offset(x(selected), h), 1.dp.toPx())
                plot(memory, ink.memory) { it.memory }
                plot(cpu, ink.cpu) { it.cpu }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(timeLabel(points.first()), style = caption, color = ink.ink2)
                Text(timeLabel(points.last()), style = caption, color = ink.ink2)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { select(selected - 1) }, enabled = selected > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous reading")
            }
            Text(
                text = if (showPlot && selected == points.lastIndex) "Tap or drag to inspect" else timeLabel(current),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = ink.ink,
            )
            if (selected < points.lastIndex) {
                TextButton(onClick = { selectedTime = null }) { Text("Latest", color = ink.cpu) }
            }
            IconButton(onClick = { select(selected + 1) }, enabled = selected < points.lastIndex) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next reading")
            }
        }
    }
}
