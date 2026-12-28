package com.jtn.opentaskmanager

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jtn.opentaskmanager.ui.theme.OtmInk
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
            assertTrue("Night resource $color >= 4.0:1 on glass", contrast(color, ink.glass) >= 4.0)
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
            assertTrue("Day resource $color >= 3.3:1 on glass", contrast(color, ink.glass) >= 3.3)
        }
    }
}
