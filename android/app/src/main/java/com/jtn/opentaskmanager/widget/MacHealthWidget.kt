package com.jtn.opentaskmanager.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.jtn.opentaskmanager.MainActivity
import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.SettingsStore
import java.util.Locale
import kotlin.math.roundToInt

class MacHealthWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = SettingsStore(context)
        val conn = store.currentConnection()
        val cached = store.currentCachedOverview()
        provideContent {
            WidgetBody(isPaired = conn.isPaired, cached = cached)
        }
    }
}

class MacHealthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MacHealthWidget()
}

@Composable
private fun WidgetBody(isPaired: Boolean, cached: CachedOverviewSnapshot) {
    val overview = cached.overview
    val border = ColorProvider(Color(0xFF23324D))
    val bg = ColorProvider(Color(0xFF0A101E))
    val primary = ColorProvider(Color(0xFFF8FAFC))
    val muted = ColorProvider(Color(0xFF94A3B8))

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(border)
            .cornerRadius(18.dp)
            .padding(1.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bg)
                .cornerRadius(17.dp)
                .padding(14.dp),
            verticalAlignment = Alignment.Vertical.Top,
        ) {
            if (!isPaired || overview == null) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    Text(
                        text = "OpenTaskManager",
                        style = TextStyle(color = primary, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    WidgetStatusPill(
                        label = if (!isPaired) "SETUP" else "WAITING",
                        dotColor = Color(0xFF38BDF8),
                        pillBg = Color(0xFF10283B),
                    )
                }
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    text = if (!isPaired) "Tap to pair with your Mac" else (cached.lastError ?: "Waiting for snapshot…"),
                    style = TextStyle(color = muted, fontSize = 12.sp),
                    maxLines = 2,
                )
                return@Column
            }

            val (statusLabel, statusColor, pillBg) = when {
                !cached.lastError.isNullOrBlank() -> Triple("OFFLINE", Color(0xFFEF4444), Color(0xFF311621))
                overview.isPaused -> Triple("PAUSED", Color(0xFFF59E0B), Color(0xFF312414))
                overview.health.level == "problem" -> Triple("PROBLEM", Color(0xFFEF4444), Color(0xFF311621))
                overview.health.level == "warning" -> Triple("WARNING", Color(0xFFF59E0B), Color(0xFF312414))
                else -> Triple("HEALTHY", Color(0xFF22C55E), Color(0xFF122C22))
            }

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Text(
                    text = overview.hostName.ifBlank { "Mac" },
                    style = TextStyle(color = primary, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(GlanceModifier.width(8.dp))
                WidgetStatusPill(
                    label = statusLabel,
                    dotColor = statusColor,
                    pillBg = pillBg,
                )
            }

            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = cached.lastError ?: overview.health.headline,
                style = TextStyle(color = muted, fontSize = 11.sp),
                maxLines = 1,
            )

            Spacer(GlanceModifier.height(10.dp))
            val cpuPct = "${(overview.cpu.usage * 100.0).roundToInt()}%"
            val memPct = "${(overview.memory.usedFraction * 100.0).roundToInt()}%"
            val powerText = overview.power.systemWatts?.let { String.format(Locale.US, "%.1fW", it) } ?: "—"
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                MetricChip("CPU", cpuPct, Color(0xFF38BDF8), GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                MetricChip("MEM", memPct, Color(0xFFA78BFA), GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                MetricChip("PWR", powerText, Color(0xFFFB7185), GlanceModifier.defaultWeight())
            }
        }
    }
}

@Composable
private fun WidgetStatusPill(
    label: String,
    dotColor: Color,
    pillBg: Color,
) {
    Row(
        modifier = GlanceModifier
            .background(ColorProvider(pillBg))
            .cornerRadius(99.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(6.dp)
                .cornerRadius(3.dp)
                .background(ColorProvider(dotColor)),
        ) {}
        Spacer(GlanceModifier.width(5.dp))
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(dotColor),
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MetricChip(label: String, value: String, accent: Color, modifier: GlanceModifier) {
    Column(
        modifier = modifier
            .background(ColorProvider(Color(0xFF131D31)))
            .cornerRadius(11.dp)
            .padding(horizontal = 9.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Box(
                modifier = GlanceModifier
                    .size(5.dp)
                    .cornerRadius(2.5.dp)
                    .background(ColorProvider(accent)),
            ) {}
            Spacer(GlanceModifier.width(4.dp))
            Text(
                text = label,
                style = TextStyle(color = ColorProvider(accent), fontWeight = FontWeight.Bold, fontSize = 10.sp),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = value,
            style = TextStyle(color = ColorProvider(Color(0xFFF8FAFC)), fontWeight = FontWeight.Bold, fontSize = 14.sp),
            maxLines = 1,
        )
    }
}
