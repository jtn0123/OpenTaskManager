package com.jtn.opentaskmanager.hub

import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import kotlin.math.roundToInt

enum class HubLevel(val id: String) {
    OK("ok"),
    WARNING("warning"),
    PROBLEM("problem"),
    UNKNOWN("unknown"),
}

data class HubStatus(
    val level: HubLevel,
    val text: String,
    val asOfMs: Long? = null,
)

fun computeHubStatus(
    isPaired: Boolean,
    cached: CachedOverviewSnapshot,
    nowMs: Long = System.currentTimeMillis(),
): HubStatus {
    if (!isPaired) {
        return HubStatus(HubLevel.UNKNOWN, "Not paired · Open OpenTaskManager")
    }
    val overview = cached.overview
    if (overview == null) {
        val err = cached.lastError
        return if (err != null) {
            HubStatus(HubLevel.PROBLEM, err, cached.fetchedAtMs.takeIf { it > 0L })
        } else {
            HubStatus(HubLevel.UNKNOWN, "Waiting for first Mac snapshot")
        }
    }

    val ageMs = nowMs - cached.fetchedAtMs
    val isStale = cached.fetchedAtMs <= 0L || ageMs > STALE_THRESHOLD_MS
    val host = overview.hostName.ifBlank { "Mac" }

    if (cached.lastError != null && isStale) {
        return HubStatus(HubLevel.PROBLEM, "$host unreachable", cached.fetchedAtMs.takeIf { it > 0L })
    }

    val level = when (overview.health.level) {
        "problem" -> HubLevel.PROBLEM
        "warning" -> HubLevel.WARNING
        "ok" -> if (isStale) HubLevel.UNKNOWN else HubLevel.OK
        else -> HubLevel.UNKNOWN
    }
    val cpu = (overview.cpu.usage * 100.0).roundToInt()
    val mem = (overview.memory.usedFraction * 100.0).roundToInt()
    val summary = when {
        overview.health.findings.isNotEmpty() -> "$host · ${overview.health.headline}"
        overview.isPaused -> "$host · Paused"
        else -> "$host · CPU $cpu% · Mem $mem%"
    }
    return HubStatus(level = level, text = summary, asOfMs = cached.fetchedAtMs.takeIf { it > 0L })
}

private const val STALE_THRESHOLD_MS = 90 * 60 * 1000L
