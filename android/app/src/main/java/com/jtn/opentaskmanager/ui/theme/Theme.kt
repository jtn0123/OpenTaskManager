package com.jtn.opentaskmanager.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import com.jtn.opentaskmanager.data.ThemeMode

object OtmColors {
    val Cpu = Color(0xFF38BDF8)
    val Memory = Color(0xFFA78BFA)
    val Gpu = Color(0xFF34D399)
    val Disk = Color(0xFFFBBF24)
    val Network = Color(0xFF22D3EE)
    val Power = Color(0xFFFB7185)

    val HealthOk = Color(0xFF22C55E)
    val HealthWarning = Color(0xFFF59E0B)
    val HealthProblem = Color(0xFFEF4444)

    val MemoryApp = Color(0xFFA78BFA)
    val MemoryWired = Color(0xFFFB7185)
    val MemoryCompressed = Color(0xFFFBBF24)
    val MemoryCached = Color(0xFF38BDF8)
    val MemoryFree = Color(0xFF334155)
}

object OtmCardDefaults {
    val Shape = RoundedCornerShape(16.dp)
    val CompactShape = RoundedCornerShape(14.dp)

    @Composable
    fun border(
        accent: Color? = null,
        alpha: Float = 0.5f,
    ): BorderStroke = BorderStroke(
        width = 1.dp,
        color = (accent ?: MaterialTheme.colorScheme.outline).copy(alpha = alpha),
    )

    @Composable
    fun colors(): CardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface,
    )

    @Composable
    fun tintedColors(
        tint: Color,
        alpha: Float = 0.08f,
    ): CardColors = CardDefaults.cardColors(
        containerColor = tint.copy(alpha = alpha).compositeOver(MaterialTheme.colorScheme.surface),
    )
}

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF0D2C42),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF1A0F35),
    secondaryContainer = Color(0xFF241B44),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF032318),
    background = Color(0xFF090E1A),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF101829),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF172236),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainer = Color(0xFF101829),
    surfaceContainerLow = Color(0xFF0C1322),
    surfaceContainerHigh = Color(0xFF162034),
    surfaceContainerHighest = Color(0xFF1D2A42),
    outline = Color(0xFF283854),
    outlineVariant = Color(0xFF1B2840),
    error = Color(0xFFEF4444),
    onError = Color.White,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF075985),
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF4C1D95),
    tertiary = Color(0xFF059669),
    onTertiary = Color.White,
    background = Color(0xFFF1F5FA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE6EDF6),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainer = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainerHigh = Color(0xFFEEF3F9),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

@Composable
fun OpenTaskManagerTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        content = content,
    )
}
