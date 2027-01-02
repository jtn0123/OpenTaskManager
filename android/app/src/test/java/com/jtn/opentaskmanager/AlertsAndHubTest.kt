package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.alerts.HealthAlertEngine
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.CompanionCPU
import com.jtn.opentaskmanager.data.CompanionHealth
import com.jtn.opentaskmanager.data.CompanionMemory
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.CompanionPower
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.ControlsDisabledException
import com.jtn.opentaskmanager.data.connectionIssue
import com.jtn.opentaskmanager.data.savedConnectionIssue
import com.jtn.opentaskmanager.data.savedIssueAfterAnswer
import com.jtn.opentaskmanager.hub.HubApp
import com.jtn.opentaskmanager.hub.HubLevel
import com.jtn.opentaskmanager.hub.computeHubStatus
import com.jtn.opentaskmanager.widget.WidgetReadingStatus
import com.jtn.opentaskmanager.widget.savedReadingAge
import com.jtn.opentaskmanager.widget.widgetReadingMessage
import com.jtn.opentaskmanager.widget.widgetReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        val offline = HealthAlertEngine.evaluateOffline("StudioMac", ConnectionIssue.UNREACHABLE, settings, emptySet())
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
    fun refusedKeysAlertOnceAndClearOfflineWithoutLosingResourceConditions() {
        val settings = AlertSettings()
        val previous = setOf("offline", "cpu", "memory", "thermal")
        val first = HealthAlertEngine.evaluateKeyRefused(settings, previous)
        assertEquals(setOf("key_refused", "cpu", "memory", "thermal"), first.activeKeys)
        val alert = first.notifications.single()
        assertEquals("key_refused", alert.key)
        assertEquals("Pair again", alert.title)
        assertEquals(ConnectionIssue.KEY_REFUSED.message, alert.message)
        assertFalse(alert.isRecovery)
        val delivered = first.keysAfterDelivery(previous, setOf("key_refused"))
        assertEquals(first.activeKeys, delivered)
        assertTrue(HealthAlertEngine.evaluateKeyRefused(settings, delivered).notifications.isEmpty())

        val good = CompanionOverview().let { it.copy(cpu = it.cpu.copy(usage = 0.95)) }
        val recovered = HealthAlertEngine.evaluateOnline(good, settings, delivered)
        assertEquals(setOf("cpu"), recovered.activeKeys)
        assertTrue(recovered.notifications.isEmpty())
        assertEquals(setOf("cpu"), recovered.keysAfterDelivery(delivered, emptySet()))
        assertEquals(listOf("key_refused"), HealthAlertEngine.evaluateKeyRefused(settings, recovered.activeKeys).notifications.map { it.key })
    }

    @Test
    fun anAnswerWithoutReadingsEndsOfflineAndKeepsOtherProblems() {
        val evaluation = HealthAlertEngine.evaluateAnswered(setOf("offline", "cpu", "key_refused"))
        assertEquals(setOf("cpu", "key_refused"), evaluation.activeKeys)
        assertTrue(evaluation.notifications.isEmpty())
        val offlineAgain = HealthAlertEngine.evaluateOffline("Mac", ConnectionIssue.UNREACHABLE, AlertSettings(), evaluation.activeKeys)
        assertEquals(listOf("offline"), offlineAgain.notifications.map { it.key })
    }

    @Test
    fun anAnswerReplacesOnlyTheSavedUnreachableMessage() {
        assertNull(savedIssueAfterAnswer(null))
        assertNull(savedIssueAfterAnswer(""))
        assertEquals(ConnectionIssue.NO_READINGS, savedIssueAfterAnswer(ConnectionIssue.UNREACHABLE.message))
        assertEquals(ConnectionIssue.NO_READINGS, savedIssueAfterAnswer("timeout saved by version 0.1.0"))
        assertEquals(ConnectionIssue.KEY_REFUSED, savedIssueAfterAnswer(ConnectionIssue.KEY_REFUSED.message))
    }

    @Test
    fun onlyAnUnreachableMacIsCalledUnreachable() {
        fun alert(issue: ConnectionIssue) =
            HealthAlertEngine.evaluateOffline("StudioMac", issue, AlertSettings(), emptySet()).notifications.single()
        assertEquals("StudioMac unreachable", alert(ConnectionIssue.UNREACHABLE).title)
        assertEquals(ConnectionIssue.CERTIFICATE.title, alert(ConnectionIssue.CERTIFICATE).title)
        assertEquals(ConnectionIssue.CERTIFICATE.message, alert(ConnectionIssue.CERTIFICATE).message)
    }

    @Test
    fun anUndeliveredPairingAlertIsRetriedAndClearsAfterAGoodReading() {
        val settings = AlertSettings()
        val first = HealthAlertEngine.evaluateKeyRefused(settings, emptySet())
        val denied = first.keysAfterDelivery(emptySet(), emptySet())
        assertTrue(denied.isEmpty())
        val retry = HealthAlertEngine.evaluateKeyRefused(settings, denied)
        assertEquals(listOf("key_refused"), retry.notifications.map { it.key })
        val delivered = retry.keysAfterDelivery(denied, setOf("key_refused"))
        val recovered = HealthAlertEngine.evaluateOnline(CompanionOverview(), settings, delivered)
        assertTrue(recovered.activeKeys.isEmpty())
        assertTrue(recovered.notifications.isEmpty())
    }

    @Test
    fun pairingAlertsUseTheOfflineSettingWithoutForgettingExistingProblems() {
        val settings = AlertSettings(alertOnOffline = false)
        val muted = HealthAlertEngine.evaluateKeyRefused(settings, emptySet())
        assertTrue(muted.activeKeys.isEmpty())
        assertTrue(muted.notifications.isEmpty())
        val previous = setOf("offline", "cpu", "key_refused")
        val stillMuted = HealthAlertEngine.evaluateKeyRefused(settings, previous)
        assertEquals(setOf("cpu", "key_refused"), stillMuted.activeKeys)
        assertTrue(stillMuted.notifications.isEmpty())
        val good = HealthAlertEngine.evaluateOnline(CompanionOverview(), settings, stillMuted.activeKeys)
        assertTrue(good.activeKeys.isEmpty())
        assertTrue(good.notifications.isEmpty())
        val enabled = HealthAlertEngine.evaluateKeyRefused(AlertSettings(), muted.activeKeys)
        assertEquals(listOf("key_refused"), enabled.notifications.map { it.key })
    }

    @Test
    fun staleHubReadingsNameTheSavedIssueInsteadOfCallingAnAnswerOffline() {
        val now = 1_700_000_000_000L
        val cached = CachedOverviewSnapshot(
            overview = CompanionOverview(hostName = "TestMac"),
            fetchedAtMs = now - 2 * 60 * 60 * 1000L,
        )
        for (issue in ConnectionIssue.entries) {
            assertEquals(issue, savedConnectionIssue(issue.message))
            val status = computeHubStatus(true, cached.copy(lastError = issue.message), now)
            val expected = if (issue == ConnectionIssue.UNREACHABLE) "TestMac unreachable" else "TestMac · ${issue.title}"
            assertEquals(expected, status.text)
            assertEquals(HubLevel.PROBLEM, status.level)
            assertEquals(cached.fetchedAtMs, status.asOfMs)
        }
        val unknown = "Old connection error"
        assertNull(savedConnectionIssue(unknown))
        assertNull(savedConnectionIssue(null))
        assertEquals("TestMac unreachable", computeHubStatus(true, cached.copy(lastError = unknown), now).text)
        assertEquals(HubLevel.UNKNOWN, computeHubStatus(true, cached, now).level)
        assertFalse(computeHubStatus(true, cached, now).text.contains("unreachable"))
    }

    @Test
    fun widgetKeepsReachableIssuesSavedAndShowsTheirAdviceInsteadOfAnAge() {
        val now = 1_700_000_000_000L
        for (fetchedAt in listOf(now - 5_000L, now - 2 * 60 * 60 * 1000L)) {
            val cached = CachedOverviewSnapshot(overview = CompanionOverview(), fetchedAtMs = fetchedAt)
            for (issue in ConnectionIssue.entries) {
                val broken = cached.copy(lastError = issue.message)
                val expected = if (issue == ConnectionIssue.UNREACHABLE) WidgetReadingStatus.OFFLINE else WidgetReadingStatus.SAVED
                assertEquals(expected, widgetReadingStatus(broken, now))
                assertEquals(issue.message, widgetReadingMessage(broken, now))
            }
            val unknown = cached.copy(lastError = "Old connection error")
            assertEquals(WidgetReadingStatus.OFFLINE, widgetReadingStatus(unknown, now))
            assertEquals(unknown.lastError, widgetReadingMessage(unknown, now))
        }
        val fresh = CachedOverviewSnapshot(overview = CompanionOverview(), fetchedAtMs = now - 5_000L)
        assertEquals(WidgetReadingStatus.EASY, widgetReadingStatus(fresh, now))
        assertEquals(fresh.overview?.health?.headline, widgetReadingMessage(fresh, now))
        val stale = fresh.copy(fetchedAtMs = now - 2 * 60 * 60 * 1000L)
        assertEquals(WidgetReadingStatus.SAVED, widgetReadingStatus(stale, now))
        assertEquals(savedReadingAge(stale.fetchedAtMs, now), widgetReadingMessage(stale, now))
    }

    @Test
    fun disabledControlsAreAnAnsweredMacWithoutReadings() {
        assertEquals(ConnectionIssue.NO_READINGS, connectionIssue(ControlsDisabledException("Controls disabled")))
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
