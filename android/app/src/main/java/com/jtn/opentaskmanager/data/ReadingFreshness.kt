package com.jtn.opentaskmanager.data

private const val SAVED_READING_THRESHOLD_MS = 90 * 60 * 1000L

/** Shared by the widget and Hub; this compares phone-local cache times only. */
fun isCachedReadingStale(fetchedAtMs: Long, nowMs: Long): Boolean =
    fetchedAtMs <= 0L || nowMs - fetchedAtMs > SAVED_READING_THRESHOLD_MS

/** The Mac measures sample age using its own clock. Older servers omit this field. */
val CompanionOverview.isSavedReading: Boolean get() {
    val age = sampleAgeSeconds ?: return false
    if (isPaused) return false
    val interval = intervalSeconds.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    return !age.isFinite() || age > maxOf(10.0, 5.0 * interval)
}

fun shouldPersistOverview(nowMs: Long, lastPersistMs: Long, hasCachedError: Boolean): Boolean =
    hasCachedError || nowMs - lastPersistMs >= 30_000L
