package com.jtn.opentaskmanager.hub

import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.isCachedReadingStale
import com.jtn.opentaskmanager.data.savedConnectionIssue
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

    val isStale = isCachedReadingStale(cached.fetchedAtMs, nowMs)
    val host = overview.hostName.ifBlank { "Mac" }

    if (cached.lastError != null && isStale) {
        val issue = savedConnectionIssue(cached.lastError)
        val text = if (issue == null || issue == ConnectionIssue.UNREACHABLE) "$host unreachable" else "$host · ${issue.title}"
        return HubStatus(HubLevel.PROBLEM, text, cached.fetchedAtMs.takeIf { it > 0L })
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
