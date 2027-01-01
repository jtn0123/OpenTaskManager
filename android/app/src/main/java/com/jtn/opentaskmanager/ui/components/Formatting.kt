package com.jtn.opentaskmanager.ui.components

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object OtmFormat {
    private val byteUnits = arrayOf("B", "KB", "MB", "GB", "TB")
    private val camelBoundaryRegex = Regex("([a-z0-9])([A-Z])")
    private val acronymBoundaryRegex = Regex("([A-Z]+)([A-Z][a-z])")
    private val whitespaceRegex = Regex("\\s+")

    fun percent(fraction: Double): String {
        val pct = (fraction * 100.0).coerceIn(0.0, 100.0)
        return if (pct >= 10.0) "${pct.roundToInt()}%" else String.format(Locale.US, "%.1f%%", pct)
    }

    // The process API reports 100% per core. The Overview always shows the whole Mac.
    fun systemCpuShare(cpuPercent: Double, logicalCores: Int): String {
        if (logicalCores <= 0 || !cpuPercent.isFinite()) return "—"
        val percentOfSystem = cpuPercent / logicalCores
        return if (percentOfSystem > 0.0 && percentOfSystem < 0.05) "<0.1%" else percent(percentOfSystem / 100.0)
    }

    fun processCpu(cpuPercent: Double): String =
        if (cpuPercent >= 100.0) "${cpuPercent.roundToInt()}%" else String.format(Locale.US, "%.1f%%", cpuPercent)

    fun bytes(bytes: Long): String {
        val value = bytes.toDouble().coerceAtLeast(0.0)
        var scaled = value
        var idx = 0
        while (scaled >= 1024.0 && idx < byteUnits.lastIndex) {
            scaled /= 1024.0
            idx++
        }
        return if (idx == 0) "${scaled.toLong()} B"
        else if (scaled >= 100.0) String.format(Locale.US, "%.0f %s", scaled, byteUnits[idx])
        else String.format(Locale.US, "%.1f %s", scaled, byteUnits[idx])
    }

    fun rate(bytesPerSec: Double): String {
        if (!bytesPerSec.isFinite() || bytesPerSec <= 0.0) return "0 B/s"
        return "${bytes(bytesPerSec.toLong())}/s"
    }

    fun watts(watts: Double?): String =
        if (watts == null || !watts.isFinite()) "—" else String.format(Locale.US, "%.1f W", watts)

    fun uptime(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val days = total / 86400
        val hours = (total % 86400) / 3600
        val mins = (total % 3600) / 60
        return when {
            days > 0 -> if (hours == 0L) "${days}d" else "${days}d ${hours}h"
            hours > 0 -> if (mins == 0L) "${hours}h" else "${hours}h ${mins}m"
            mins > 0 -> "${mins}m"
            else -> "${total}s"
        }
    }

    fun sensorValue(value: Double?, unit: String, note: String?): String {
        if (value == null || !value.isFinite()) return note ?: "—"
        return when (unit.lowercase(Locale.US)) {
            "°c", "celsius" -> String.format(Locale.US, "%.1f °C", value)
            "w", "watts" -> String.format(Locale.US, "%.2f W", value)
            "rpm" -> "${value.roundToInt()} RPM"
            "mhz", "megahertz" -> "${value.roundToInt()} MHz"
            "%" -> String.format(Locale.US, "%.1f%%", value)
            "fraction" -> String.format(Locale.US, "%.1f%%", value * 100.0)
            "v", "volts" -> String.format(Locale.US, "%.2f V", value)
            "a", "amps", "amperes" -> String.format(Locale.US, "%.2f A", value)
            else -> if (abs(value) >= 100.0) "${value.roundToInt()} $unit" else String.format(Locale.US, "%.2f %s", value, unit)
        }.trim()
    }

    fun humanEventKind(kind: String): String {
        val trimmed = kind.trim()
        if (trimmed.isEmpty()) return "Event"
        return when (trimmed) {
            "appLaunched" -> "Launched"
            "appQuit" -> "Quit"
            "endedByApp" -> "Ended"
            "processBusy" -> "High CPU"
            "processStarted" -> "Started"
            "processExited" -> "Exited"
            "networkChanged" -> "Network"
            "sleep" -> "Sleep"
            "wake" -> "Woke"
            "spike" -> "Spike"
            else -> titleCaseIdentifier(trimmed).ifEmpty { "Event" }
        }
    }

    fun humanStatus(status: String): String {
        val trimmed = status.trim()
        if (trimmed.isEmpty()) return "Normal"
        return when (trimmed.lowercase(Locale.US)) {
            "ok" -> "Healthy"
            "normal" -> "Normal"
            "nominal" -> "Nominal"
            "fair" -> "Fair"
            "warn", "warning" -> "Warning"
            "serious" -> "Serious"
            "critical" -> "Critical"
            "problem" -> "Problem"
            else -> titleCaseIdentifier(trimmed)
        }
    }

    private fun titleCaseIdentifier(raw: String): String {
        val spaced = raw
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(camelBoundaryRegex, "$1 $2")
            .replace(acronymBoundaryRegex, "$1 $2")
        return spaced.split(whitespaceRegex)
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                if (word.length > 1 && word.all { it.isUpperCase() }) word
                else word.replaceFirstChar { ch -> ch.titlecase(Locale.US) }
            }
    }
}
