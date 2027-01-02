package com.jtn.opentaskmanager

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jtn.opentaskmanager.data.CompanionVolume
import com.jtn.opentaskmanager.ui.components.readingText
import com.jtn.opentaskmanager.ui.components.usageLevel
import com.jtn.opentaskmanager.ui.theme.DarkScheme
import com.jtn.opentaskmanager.ui.theme.LightScheme
import com.jtn.opentaskmanager.ui.theme.OtmInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstrumentUiMathTest {
    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun controlOutlinesAndOffSwitchThumbsHaveVisibleContrastInBothSchemes() {
        for ((scheme, ink) in listOf(DarkScheme to OtmInk.Night, LightScheme to OtmInk.Day)) {
            assertTrue("Outline on the surface >= 3:1", contrast(scheme.outline, scheme.surface) >= 3.0)
            assertTrue("Outline on a glass card >= 3:1", contrast(scheme.outline, ink.glass) >= 3.0)
            // Material's off switch uses outline for its thumb and surfaceContainerHighest for its track.
            assertTrue("Off thumb on its track >= 3:1", contrast(scheme.outline, scheme.surfaceContainerHighest) >= 3.0)
        }
    }

    @Test
    fun storageUsesTheSameWarningLevelsAndHandlesUnknownCapacity() {
        val volume = CompanionVolume("Disk", "/", totalBytes = 100L, availableBytes = 19L, usedBytes = 81L)
        for (ink in listOf(OtmInk.Night, OtmInk.Day)) {
            assertEquals(ink.diskRead, volume.copy(usedBytes = 80).usageLevel(ink).color)
            assertEquals(ink.healthWarning, volume.usageLevel(ink).color)
            assertEquals("81%", volume.usageLevel(ink).percent)
            assertEquals(ink.healthWarning, volume.copy(usedBytes = 90).usageLevel(ink).color)
            assertEquals(ink.healthProblem, volume.copy(usedBytes = 91).usageLevel(ink).color)
            assertEquals("100%", volume.copy(usedBytes = 101).usageLevel(ink).percent)
            val unknown = volume.copy(totalBytes = 0L).usageLevel(ink)
            assertEquals("—", unknown.percent)
            assertEquals(ink.ink2, unknown.color)
        }
    }

    @Test
    fun onlyTheUnitChangesSizeAndTheAccessibleReadingIsIntact() {
        for ((value, unit) in listOf("29.4 GB" to "GB", "35.4 W" to "W", "21%" to "%", "1,024 KB/s" to "KB/s")) {
            val text = readingText(value)
            assertEquals(value, text.text)
            val span = text.spanStyles.single()
            assertEquals(unit, value.substring(span.start, span.end).trim())
            assertTrue(span.item.fontSize.value < 1f)
        }
        for (value in listOf("—", "0", "")) {
            assertTrue(readingText(value).spanStyles.isEmpty())
        }
    }

    @Test
    fun nightOuterEdgesArePureOledBlack() {
        val ink = OtmInk.Night
        assertEquals("Night outer plate is pure OLED black", Color.Black, ink.plate)
        assertEquals("Night outer chrome/bottom bar is pure OLED black", Color.Black, ink.plate2)
        assertEquals("Night plateCut is pure OLED black", Color.Black, ink.plateCut)
        assertNotEquals("Night glass cards subtly separate from pure black", Color.Black, ink.glass)
        assertNotEquals("Night glass border defines card silhouette on pure black", Color.Black, ink.edge)
        assertNotEquals("Night sheets/dialogs separate from dimmed OLED black", Color.Black, ink.sheetSurface)
        assertNotEquals("Night recessed/active tiles separate from OLED black", Color.Black, ink.selection)
    }

    @Test
    fun nightInksHaveStrongContrastOnSmokedGlass() {
        val ink = OtmInk.Night
        assertTrue("Night primary text >= 12:1", contrast(ink.ink, ink.glass) >= 12.0)
        assertTrue("Night secondary text >= 6:1", contrast(ink.ink2, ink.glass) >= 6.0)
        val resources = listOf(
            ink.cpu, ink.slowerTier, ink.memory, ink.memoryWired, ink.memoryCompressed,
            ink.gpu, ink.power, ink.diskRead, ink.diskWrite, ink.networkDown, ink.networkUp,
            ink.healthOk, ink.healthWarning, ink.healthProblem,
        )
        for (color in resources) {
            assertTrue("Night resource $color >= 4.5:1 on glass", contrast(color, ink.glass) >= 4.5)
        }
    }

    @Test
    fun dayInksHaveReadableContrastOnWarmGlass() {
        val ink = OtmInk.Day
        assertTrue("Day primary text >= 12:1", contrast(ink.ink, ink.glass) >= 12.0)
        assertTrue("Day secondary text >= 6:1", contrast(ink.ink2, ink.glass) >= 6.0)
        val resources = listOf(
            ink.cpu, ink.slowerTier, ink.memory, ink.memoryWired, ink.memoryCompressed,
            ink.gpu, ink.power, ink.diskRead, ink.diskWrite, ink.networkDown, ink.networkUp,
            ink.healthOk, ink.healthWarning, ink.healthProblem,
        )
        for (color in resources) {
            assertTrue("Day resource $color >= 4.5:1 on glass", contrast(color, ink.glass) >= 4.5)
        }
    }
}
