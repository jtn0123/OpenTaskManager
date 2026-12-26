package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.alerts.HealthAlertEngine
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.CompanionCPU
import com.jtn.opentaskmanager.data.CompanionHealth
import com.jtn.opentaskmanager.data.CompanionMemory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionPower
import com.jtn.opentaskmanager.hub.HubApp
import com.jtn.opentaskmanager.hub.HubLevel
import com.jtn.opentaskmanager.hub.computeHubStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsAndHubTest {
    @Test
    fun alertEngineFiresOnceAndRecoversWhenBackOnline() {
        val settings = AlertSettings(
            backgroundChecksEnabled = true,
            alertOnHighCpu = true,
            cpuThresholdPercent = 90,
            alertOnMemoryPressure = true,
            alertOnThermalPressure = true,
            alertOnOffline = true,
        )
        val hotOverview = CompanionOverview(
            hostName = "StudioMac",
            health = CompanionHealth("problem", "High CPU load (95%)"),
            cpu = CompanionCPU(usage = 0.95, user = 0.85, system = 0.10),
            memory = CompanionMemory(physicalBytes = 1000, usedBytes = 900, usedFraction = 0.9, pressure = "critical"),
            power = CompanionPower(thermalState = "serious"),
        )

        val first = HealthAlertEngine.evaluateOnline(hotOverview, settings, emptySet())
        assertEquals(setOf("cpu", "memory", "thermal"), first.activeKeys)
        assertEquals(3, first.notifications.size)

        // Second check with same conditions must not spam duplicate notifications
        val second = HealthAlertEngine.evaluateOnline(hotOverview, settings, first.activeKeys)
        assertTrue(second.notifications.isEmpty())

        // Offline transition
        val offline = HealthAlertEngine.evaluateOffline("StudioMac", "Timeout", settings, emptySet())
        assertTrue("offline" in offline.activeKeys)
        assertEquals(1, offline.notifications.size)

        // Recovery when online again
        val calmOverview = CompanionOverview(
            hostName = "StudioMac",
            health = CompanionHealth("ok", "Healthy · CPU 15% · Mem 45%"),
            cpu = CompanionCPU(usage = 0.15, user = 0.10, system = 0.05),
            memory = CompanionMemory(physicalBytes = 1000, usedBytes = 450, usedFraction = 0.45, pressure = "normal"),
            power = CompanionPower(thermalState = "nominal"),
        )
        val recovered = HealthAlertEngine.evaluateOnline(calmOverview, settings, offline.activeKeys)
        assertTrue(recovered.activeKeys.isEmpty())
        assertEquals(1, recovered.notifications.size)
        assertTrue(recovered.notifications.first().isRecovery)
    }

    @Test
    fun hubStatusAndCallerVerificationMatchContract() {
        assertTrue(HubApp.isHub("com.jtn.hub") { _, _ -> true })
        assertTrue(HubApp.isHub("com.jtn.hub.debug") { _, _ -> true })
        assertFalse(HubApp.isHub("com.other.app") { _, _ -> true })
        assertFalse(HubApp.isHub("com.jtn.hub") { _, _ -> false })

        val unpaired = computeHubStatus(isPaired = false, cached = CachedOverviewSnapshot())
        assertEquals(HubLevel.UNKNOWN, unpaired.level)

        val now = 1_700_000_000_000L
        val healthy = computeHubStatus(
            isPaired = true,
            cached = CachedOverviewSnapshot(
                overview = CompanionOverview(
                    hostName = "MacBook",
                    health = CompanionHealth("ok", "Healthy"),
                    cpu = CompanionCPU(0.24, 0.2, 0.04),
                    memory = CompanionMemory(1000, 520, usedFraction = 0.52),
                ),
                fetchedAtMs = now - 5_000L,
            ),
            nowMs = now,
        )
        assertEquals(HubLevel.OK, healthy.level)
        assertEquals("MacBook · CPU 24% · Mem 52%", healthy.text)
    }
}
