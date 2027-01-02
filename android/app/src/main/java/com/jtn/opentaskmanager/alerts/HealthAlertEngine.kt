package com.jtn.opentaskmanager.alerts

import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.ConnectionIssue
import kotlin.math.roundToInt

data class HealthAlert(
    val key: String,
    val title: String,
    val message: String,
    val isRecovery: Boolean = false,
)

data class AlertEvaluation(
    val activeKeys: Set<String>,
    val notifications: List<HealthAlert>,
) {
    /** Keep only delivered active conditions; cleared conditions still clear while muted. */
    fun keysAfterDelivery(previousKeys: Set<String>, postedKeys: Set<String>): Set<String> {
        val undelivered = notifications.filter { !it.isRecovery && it.key !in postedKeys }.map { it.key }.toSet()
        val pendingRecovery = notifications.any { it.key == "offline_recovered" && it.key !in postedKeys }
        return (activeKeys - undelivered) +
            if (pendingRecovery && "offline" in previousKeys) setOf("offline") else emptySet()
    }
}

/**
 * Pure, deterministic alert evaluator modeled on PVE Monitor's alert engine:
 * fires once on transition into a problem state and emits a quiet recovery notice
 * when previously active problems clear.
 */
object HealthAlertEngine {
    val CONNECTION_KEYS = setOf("offline", "key_refused")

    fun evaluateOnline(
        overview: CompanionOverview,
        settings: AlertSettings,
        previousActiveKeys: Set<String>,
    ): AlertEvaluation {
        val current = linkedMapOf<String, Pair<String, String>>()
        val host = overview.hostName.ifBlank { "Your Mac" }

        if (!overview.isPaused) {
            val cpuPct = (overview.cpu.usage * 100.0).roundToInt()
            if (settings.alertOnHighCpu && cpuPct >= settings.cpuThresholdPercent) {
                val top = overview.topProcesses.firstOrNull()?.let { " · Top: ${it.displayName}" }.orEmpty()
                current["cpu"] = "High CPU on $host ($cpuPct%)" to "CPU load reached $cpuPct%$top."
            }
            if (settings.alertOnMemoryPressure && overview.memory.pressure != "normal") {
                current["memory"] = "Memory pressure: ${overview.memory.pressure}" to
                    "$host reports ${overview.memory.pressure} memory pressure."
            }
            if (settings.alertOnThermalPressure &&
                (overview.power.thermalState == "serious" || overview.power.thermalState == "critical")
            ) {
                current["thermal"] = "Thermal pressure: ${overview.power.thermalState}" to
                    "$host reports ${overview.power.thermalState} thermal state."
            }
        }

        val toNotify = mutableListOf<HealthAlert>()
        for ((key, pair) in current) {
            if (key !in previousActiveKeys) {
                toNotify += HealthAlert(key = key, title = pair.first, message = pair.second, isRecovery = false)
            }
        }
        if ("offline" in previousActiveKeys && settings.alertOnOffline) {
            toNotify += HealthAlert(
                key = "offline_recovered",
                title = "$host is back online",
                message = overview.health.headline,
                isRecovery = true,
            )
        }
        return AlertEvaluation(activeKeys = current.keys.toSet(), notifications = toNotify)
    }

    fun evaluateKeyRefused(
        settings: AlertSettings,
        previousActiveKeys: Set<String>,
    ): AlertEvaluation {
        // The Mac answered, but its resource conditions are still unknown.
        val previous = previousActiveKeys - "offline"
        if (!settings.alertOnOffline) return AlertEvaluation(activeKeys = previous, notifications = emptyList())
        val issue = ConnectionIssue.KEY_REFUSED
        val notify = if ("key_refused" !in previous) {
            listOf(HealthAlert(key = "key_refused", title = issue.title, message = issue.message))
        } else emptyList()
        return AlertEvaluation(activeKeys = previous + "key_refused", notifications = notify)
    }

    /** The Mac answered without a usable reading: it is not offline, and nothing else is known. */
    fun evaluateAnswered(previousActiveKeys: Set<String>) =
        AlertEvaluation(activeKeys = previousActiveKeys - "offline", notifications = emptyList())

    fun evaluateOffline(
        hostName: String,
        issue: ConnectionIssue,
        settings: AlertSettings,
        previousActiveKeys: Set<String>,
    ): AlertEvaluation {
        if (!settings.alertOnOffline) {
            return AlertEvaluation(activeKeys = previousActiveKeys, notifications = emptyList())
        }
        val host = hostName.ifBlank { "Your Mac" }
        val active = previousActiveKeys + "offline"
        val notify = if ("offline" !in previousActiveKeys) {
            listOf(
                HealthAlert(
                    key = "offline",
                    title = if (issue == ConnectionIssue.UNREACHABLE) "$host unreachable" else issue.title,
                    message = issue.message,
                    isRecovery = false,
                )
            )
        } else {
            emptyList()
        }
        return AlertEvaluation(activeKeys = active, notifications = notify)
    }
}
