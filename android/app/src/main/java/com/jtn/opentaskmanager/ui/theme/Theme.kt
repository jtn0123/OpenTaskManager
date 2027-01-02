package com.jtn.opentaskmanager.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jtn.opentaskmanager.data.ThemeMode

/**
 * Palette matching the macOS instrument-panel redesign:
 * vivid P3-inspired tones on smoked black glass by night, and
 * contrast-deepened inks on warm reflective paper glass by day.
 */
@Immutable
data class OtmInk(
    val isDark: Boolean,
    // Plate & glass surfaces (1:1 with macOS InstrumentInk)
    val plate: Color,
    val plate2: Color,
    val plateEdge: Color,
    val plateCut: Color,
    val glass: Color,
    val sheetSurface: Color,
    val rule: Color,
    val controlOutline: Color,
    val edge: Color,
    val edgeLight: Color,
    val ink: Color,
    val ink2: Color,
    val selection: Color,
    val lamp: Color,
    val insetTile: Color,
    val insetTileBorder: Color,
    // Unified resource colours (matching macOS Overview & Performance)
    val cpu: Color,
    val slowerTier: Color,
    val memory: Color,
    val memoryWired: Color,
    val memoryCompressed: Color,
    val memoryCached: Color,
    val memorySwap: Color,
    val gpu: Color,
    val power: Color,
    val diskRead: Color,
    val diskWrite: Color,
    val networkDown: Color,
    val networkUp: Color,
    val thermal: Color,
    // Semantic state colours (attention red kept clear of network orange)
    val healthOk: Color,
    val healthWarning: Color,
    val healthProblem: Color,
) {
    companion object {
        val Night = OtmInk(
            isDark = true,
            plate = Color(0xFF000000),
            plate2 = Color(0xFF000000),
            plateEdge = Color(0xFF171A21),
            plateCut = Color(0xFF000000),
            glass = Color(0xFF0B0D11),
            sheetSurface = Color(0xFF0E1117),
            rule = Color(0xFF1D212A),
            controlOutline = Color(0xFF666F82),
            edge = Color(0xFF1E232D),
            edgeLight = Color(0xFF000000),
            ink = Color(0xFFF0F3F4),
            ink2 = Color(0xFFA2A9B0),
            selection = Color(0xFF131720),
            lamp = Color(0xFF2BEFB0),
            insetTile = Color(0x0DFFFFFF),
            insetTileBorder = Color(0xFF262C38),
            cpu = Color(0xFF1C8BFF),
            slowerTier = Color(0xFF1AD6DB),
            memory = Color(0xFFB36BFF),
            memoryWired = Color(0xFFFF2D87),
            memoryCompressed = Color(0xFFFF9626),
            memoryCached = Color(0xFF2AB8FF),
            memorySwap = Color(0xFFFF5B4D),
            gpu = Color(0xFF00E5F5),
            power = Color(0xFFFFB800),
            diskRead = Color(0xFF00E676),
            diskWrite = Color(0xFFA6F028),
            networkDown = Color(0xFFFF7B1C),
            networkUp = Color(0xFFFFD926),
            thermal = Color(0xFFFF4F38),
            healthOk = Color(0xFF2BEFB0),
            healthWarning = Color(0xFFFFB800),
            healthProblem = Color(0xFFFF3B30),
        )

        val Day = OtmInk(
            isDark = false,
            plate = Color(0xFFE4E1D8),
            plate2 = Color(0xFFDAD7CC),
            plateEdge = Color(0xFFF7F5EF),
            plateCut = Color(0xFFBAB6A9),
            glass = Color(0xFFF7F6F1),
            sheetSurface = Color(0xFFE4E1D8),
            rule = Color(0xFFD9D6CB),
            controlOutline = Color(0xFF716E63),
            edge = Color(0xFFA9A698),
            edgeLight = Color(0xFFFFFFFF),
            ink = Color(0xFF1B1B18),
            ink2 = Color(0xFF55534B),
            selection = Color(0xFFCFCBBE),
            lamp = Color(0xFF006F51),
            insetTile = Color(0x0B000000),
            insetTileBorder = Color(0x1A000000),
            cpu = Color(0xFF0062D1),
            slowerTier = Color(0xFF00767D),
            memory = Color(0xFF7B30D9),
            memoryWired = Color(0xFFC4005A),
            memoryCompressed = Color(0xFFA75000),
            memoryCached = Color(0xFF006FA8),
            memorySwap = Color(0xFFBF2419),
            gpu = Color(0xFF007B88),
            power = Color(0xFF885D00),
            diskRead = Color(0xFF007237),
            diskWrite = Color(0xFF507600),
            networkDown = Color(0xFFB44800),
            networkUp = Color(0xFF876500),
            thermal = Color(0xFFC42212),
            healthOk = Color(0xFF006F51),
            healthWarning = Color(0xFF885D00),
            healthProblem = Color(0xFFBC0024),
        )
    }
}

val LocalOtmInk = staticCompositionLocalOf { OtmInk.Night }

/**
 * Static vivid Night-palette constants kept for non-composable callers (widgets, helpers).
 * Composable screens should read [OtmTheme.ink] so day mode gets its deepened inks.
 */
object OtmColors {
    val Cpu = OtmInk.Night.cpu
    val SlowerTier = OtmInk.Night.slowerTier
    val Memory = OtmInk.Night.memory
    val Gpu = OtmInk.Night.gpu
    val Disk = OtmInk.Night.diskRead
    val DiskWrite = OtmInk.Night.diskWrite
    val Network = OtmInk.Night.networkDown
    val NetworkUp = OtmInk.Night.networkUp
    val Power = OtmInk.Night.power
    val Thermal = OtmInk.Night.thermal

    val HealthOk = OtmInk.Night.healthOk
    val HealthWarning = OtmInk.Night.healthWarning
    val HealthProblem = OtmInk.Night.healthProblem

    val MemoryApp = OtmInk.Night.memory
    val MemoryWired = OtmInk.Night.memoryWired
    val MemoryCompressed = OtmInk.Night.memoryCompressed
    val MemoryCached = OtmInk.Night.memoryCached
    val MemoryFree = OtmInk.Night.rule
}

object OtmTheme {
    val ink: OtmInk
        @Composable get() = LocalOtmInk.current
}

object OtmCardDefaults {
    val Radius = 12.dp
    val Shape = RoundedCornerShape(Radius)
    val CompactShape = RoundedCornerShape(10.dp)

    @Composable
    fun border(
        accent: Color? = null,
        alpha: Float = 1f,
    ): BorderStroke = BorderStroke(
        width = 1.dp,
        color = (accent ?: OtmTheme.ink.edge).copy(alpha = alpha),
    )

    @Composable
    fun colors(): CardColors = CardDefaults.cardColors(
        containerColor = OtmTheme.ink.glass,
        contentColor = OtmTheme.ink.ink,
    )

    @Composable
    fun tintedColors(
        tint: Color,
        alpha: Float = 0.08f,
    ): CardColors = CardDefaults.cardColors(
        containerColor = tint.copy(alpha = alpha).compositeOver(OtmTheme.ink.glass),
        contentColor = OtmTheme.ink.ink,
    )
}

/**
 * Smoked glass (by night) or warm paper glass (by day) let into the faceplate:
 * crisp dark lip round it, and a 1dp catch-light along its foot, matching macOS GlassEdge.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = OtmCardDefaults.Radius,
    accentEdge: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ink = OtmTheme.ink
    val shape = RoundedCornerShape(radius)
    val edgeColor = accentEdge ?: ink.edge

    Box(
        modifier = modifier
            .then(
                if (!ink.isDark) {
                    Modifier.drawBehind {
                        val r = radius.toPx()
                        drawRoundRect(
                            color = ink.edgeLight,
                            topLeft = Offset(0f, 1.dp.toPx()),
                            size = size,
                            cornerRadius = CornerRadius(r, r),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(ink.glass)
            .border(1.dp, edgeColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * Recessed control or selected tab pressed into the faceplate: crisp hairline rim
 * on OLED dark mode, or darker recessed fill with bottom catch-light by day.
 */
@Composable
fun RecessedPlateBox(
    modifier: Modifier = Modifier,
    radius: Dp = 8.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val ink = OtmTheme.ink
    val shape = RoundedCornerShape(radius)
    val borderColor = if (ink.isDark) ink.insetTileBorder else Color.Black.copy(alpha = 0.24f)
    Box(
        modifier = modifier
            .then(
                if (!ink.isDark) {
                    Modifier.drawBehind {
                        val r = radius.toPx()
                        drawRoundRect(
                            color = ink.plateEdge,
                            topLeft = Offset(0f, 1.dp.toPx()),
                            size = size,
                            cornerRadius = CornerRadius(r, r),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(ink.selection)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/**
 * A seam scored into the faceplate: quiet 1dp hairline on OLED night black,
 * or dark cut above light lip by day matching macOS PlateCut.
 */
@Composable
fun PlateCut(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    val ink = OtmTheme.ink
    if (ink.isDark) {
        if (vertical) {
            Box(modifier.width(1.dp).fillMaxHeight().background(ink.plateEdge))
        } else {
            Box(modifier.fillMaxWidth().height(1.dp).background(ink.plateEdge))
        }
        return
    }
    if (vertical) {
        androidx.compose.foundation.layout.Row(modifier = modifier.fillMaxHeight()) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(ink.plateCut))
            Box(Modifier.width(1.dp).fillMaxHeight().background(ink.plateEdge))
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(ink.plateCut))
            Box(Modifier.fillMaxWidth().height(1.dp).background(ink.plateEdge))
        }
    }
}

/**
 * Crisp 1dp hairline rule separating regions inside a sheet of glass.
 */
@Composable
fun GlassRule(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    val rule = OtmTheme.ink.rule
    if (vertical) {
        Box(modifier.width(1.dp).fillMaxHeight().background(rule))
    } else {
        Box(modifier.fillMaxWidth().height(1.dp).background(rule))
    }
}

internal val DarkScheme = darkColorScheme(
    primary = OtmInk.Night.cpu,
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF122338),
    onPrimaryContainer = Color(0xFFCDE6FF),
    secondary = OtmInk.Night.memory,
    onSecondary = Color(0xFF1A0F35),
    secondaryContainer = Color(0xFF23183A),
    onSecondaryContainer = Color(0xFFE6D4FF),
    tertiary = OtmInk.Night.lamp,
    onTertiary = Color(0xFF032318),
    background = OtmInk.Night.plate,
    onBackground = OtmInk.Night.ink,
    surface = OtmInk.Night.glass,
    onSurface = OtmInk.Night.ink,
    surfaceVariant = OtmInk.Night.sheetSurface,
    onSurfaceVariant = OtmInk.Night.ink2,
    surfaceContainer = OtmInk.Night.glass,
    surfaceContainerLow = OtmInk.Night.plate,
    surfaceContainerHigh = Color(0xFF141820),
    surfaceContainerHighest = Color(0xFF1D222C),
    inverseSurface = OtmInk.Night.sheetSurface,
    inverseOnSurface = OtmInk.Night.ink,
    inversePrimary = OtmInk.Night.lamp,
    outline = OtmInk.Night.controlOutline,
    outlineVariant = OtmInk.Night.rule,
    error = OtmInk.Night.healthProblem,
    onError = Color.White,
)

internal val LightScheme = lightColorScheme(
    primary = OtmInk.Day.cpu,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF003B82),
    secondary = OtmInk.Day.memory,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE2FF),
    onSecondaryContainer = Color(0xFF47168A),
    tertiary = OtmInk.Day.lamp,
    onTertiary = Color.White,
    background = OtmInk.Day.plate,
    onBackground = OtmInk.Day.ink,
    surface = OtmInk.Day.glass,
    onSurface = OtmInk.Day.ink,
    surfaceVariant = OtmInk.Day.plate2,
    onSurfaceVariant = OtmInk.Day.ink2,
    surfaceContainer = OtmInk.Day.glass,
    surfaceContainerLow = OtmInk.Day.plate2,
    surfaceContainerHigh = Color(0xFFDCD8CC),
    surfaceContainerHighest = Color(0xFFD1CCC0),
    outline = OtmInk.Day.controlOutline,
    outlineVariant = OtmInk.Day.plateCut,
    error = OtmInk.Day.healthProblem,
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
    val ink = if (dark) OtmInk.Night else OtmInk.Day
    CompositionLocalProvider(LocalOtmInk provides ink) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            content = content,
        )
    }
}
