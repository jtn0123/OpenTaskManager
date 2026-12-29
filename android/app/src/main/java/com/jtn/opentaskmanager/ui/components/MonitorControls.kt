package com.jtn.opentaskmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.OtmInk
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** One text run keeps the number and its quieter unit together for screen readers. */
internal fun readingText(value: String, unitScale: Float = 0.68f): AnnotatedString = buildAnnotatedString {
    append(value)
    val suffix = value.indexOfLast { it.isDigit() } + 1
    if (suffix in 1 until value.length) {
        addStyle(
            SpanStyle(fontSize = unitScale.em, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            suffix,
            value.length,
        )
    }
}

internal data class VolumeLevel(val fraction: Float?, val color: Color) {
    val percent: String get() = fraction?.let { "${(it * 100).roundToInt()}%" } ?: "—"
}

internal fun CompanionVolume.usageLevel(ink: OtmInk): VolumeLevel {
    if (totalBytes <= 0L) return VolumeLevel(null, ink.ink2)
    val used = (usedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat()
    val color = when {
        used > 0.90f -> ink.healthProblem
        used > 0.80f -> ink.healthWarning
        else -> ink.diskRead
    }
    return VolumeLevel(used, color)
}

/** Keep the hit area stable when the selected value or the text scale changes. */
@Composable
fun InstrumentTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(if (selected) ink.selection else Color.Transparent)
                .then(
                    if (selected) Modifier.border(1.dp, if (ink.isDark) ink.insetTileBorder else accent.copy(alpha = 0.55f), shape)
                    else Modifier,
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    !selected -> ink.ink2
                    ink.isDark -> accent
                    else -> ink.ink
                },
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun PanelNotice(
    title: String,
    message: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
) {
    val ink = OtmTheme.ink
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (offline) Icon(Icons.Default.CloudOff, contentDescription = null, tint = ink.healthWarning)
            Column(
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = ink.ink, fontWeight = FontWeight.Bold)
                Text(message, style = MaterialTheme.typography.bodySmall, color = ink.ink2)
            }
            TextButton(onClick = onClick) { Text(action, color = ink.cpu) }
        }
    }
}

fun lastReading(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Showing saved readings"
    val stamp = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestampMs))
    return "Last reading · $stamp"
}

// The bar ranks processes within the list. Its color identifies the resource, never an alarm.
fun Modifier.processMeter(fraction: Float, color: Color): Modifier = drawBehind {
    if (fraction >= 0.01f) {
        val ratio = fraction.coerceIn(0f, 1f)
        drawRect(color.copy(alpha = 0.025f + 0.065f * ratio))
        val height = 1.5.dp.toPx()
        drawRect(
            color.copy(alpha = 0.78f),
            topLeft = Offset(0f, size.height - height),
            size = Size(size.width * ratio, height),
        )
    }
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = ink.ink,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Switch(checked = checked, enabled = enabled, onCheckedChange = null)
    }
}
