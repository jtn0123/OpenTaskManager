package com.jtn.opentaskmanager.widget

import com.jtn.opentaskmanager.data.CachedOverviewSnapshot
import com.jtn.opentaskmanager.data.ConnectionIssue
import com.jtn.opentaskmanager.data.isCachedReadingStale
import com.jtn.opentaskmanager.data.savedConnectionIssue
import com.jtn.opentaskmanager.ui.components.OtmFormat

enum class WidgetReadingStatus { OFFLINE, SAVED, PAUSED, STRAIN, BUSY, EASY }

fun widgetReadingStatus(cached: CachedOverviewSnapshot, nowMs: Long): WidgetReadingStatus = when {
    !cached.lastError.isNullOrBlank() -> when (savedConnectionIssue(cached.lastError)) {
        null, ConnectionIssue.UNREACHABLE -> WidgetReadingStatus.OFFLINE
        else -> WidgetReadingStatus.SAVED
    }
    isCachedReadingStale(cached.fetchedAtMs, nowMs) -> WidgetReadingStatus.SAVED
    cached.overview?.isPaused == true -> WidgetReadingStatus.PAUSED
    cached.overview?.health?.level == "problem" -> WidgetReadingStatus.STRAIN
    cached.overview?.health?.level == "warning" -> WidgetReadingStatus.BUSY
    else -> WidgetReadingStatus.EASY
}

fun savedReadingAge(fetchedAtMs: Long, nowMs: Long): String =
    if (fetchedAtMs <= 0L) "Saved reading · age unknown"
    else "Saved ${OtmFormat.uptime(((nowMs - fetchedAtMs).coerceAtLeast(0L) / 1000).toDouble())} ago"

fun widgetReadingMessage(cached: CachedOverviewSnapshot, nowMs: Long): String = when {
    !cached.lastError.isNullOrBlank() -> cached.lastError
    widgetReadingStatus(cached, nowMs) == WidgetReadingStatus.SAVED -> savedReadingAge(cached.fetchedAtMs, nowMs)
    else -> cached.overview?.health?.headline.orEmpty()
}
