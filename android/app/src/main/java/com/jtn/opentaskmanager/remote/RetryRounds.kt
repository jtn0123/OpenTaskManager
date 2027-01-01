package com.jtn.opentaskmanager.remote

/**
 * When the VPN may be tried again: at once, then 5, 10, 20, 40 and 40 seconds after each
 * failure. After that it waits for something to change, so a server that is gone doesn't keep
 * the phone busy.
 */
class RetryRounds {
    private var failures = 0
    private var nextAtMs = 0L

    val isExhausted: Boolean get() = failures > DELAYS_MS.size

    fun isDue(nowMs: Long): Boolean = failures == 0 || (!isExhausted && nowMs >= nextAtMs)

    fun failed(nowMs: Long) {
        DELAYS_MS.getOrNull(failures)?.let { nextAtMs = nowMs + it }
        if (!isExhausted) failures++
    }

    fun reset() {
        failures = 0
    }

    companion object {
        val DELAYS_MS = listOf(5_000L, 10_000L, 20_000L, 40_000L, 40_000L)
    }
}

/**
 * When to ask the Mac around the running tunnel: on each new network, and on Wi-Fi or Ethernet
 * again after 30 seconds, then 1, 2 and 4 minutes and so on, as a Mac at home may have been slow
 * to wake. The phone waits for these requests, so they get rarer.
 */
class DirectChecks {
    private var failures = 0
    private var nextAtMs = 0L

    fun isDue(nowMs: Long, isMobile: Boolean): Boolean = failures == 0 || (!isMobile && nowMs >= nextAtMs)

    fun failed(nowMs: Long) {
        nextAtMs = nowMs + (FIRST_WAIT_MS shl failures.coerceAtMost(MAX_DOUBLINGS))
        failures++
    }

    fun reset() {
        failures = 0
    }

    private companion object {
        const val FIRST_WAIT_MS = 30_000L
        const val MAX_DOUBLINGS = 10
    }
}
