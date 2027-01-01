package com.jtn.opentaskmanager.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Serializes the single process tunnel and tracks who uses it: the app while it is on screen, and
 * background checks for as long as each runs. With a [scope], a tunnel nobody uses closes itself
 * [idleCloseMs] after the app leaves the screen.
 */
class TunnelSession(
    private val isUp: suspend () -> Boolean,
    private val start: suspend (String) -> Result<Unit>,
    private val stop: suspend () -> Result<Unit>,
    /** Milliseconds that count on while the phone sleeps, unlike a [delay]. */
    private val clock: () -> Long,
    private val scope: CoroutineScope? = null,
    private val idleCloseMs: Long = IDLE_CLOSE_MS,
    /** The app is back on screen after [idleCloseMs] or longer. */
    private val onLongAbsence: () -> Unit = {},
) {
    private val mutex = Mutex()
    private val ownersLock = Any()
    private val appOwners = mutableSetOf<Any>()
    private var idleClose: Job? = null
    private var leftAtMs: Long? = null
    private val backgroundLeases = mutableSetOf<Long>()
    private var nextLease = 0L

    /** The last background check to finish closes the tunnel, as the app no longer needs it. */
    private var closesWithLastLease = false

    private val isAppInUse: Boolean get() = synchronized(ownersLock) { appOwners.isNotEmpty() }

    fun setAppInUse(owner: Any, inUse: Boolean) {
        synchronized(ownersLock) {
            val wasInUse = appOwners.isNotEmpty()
            val changed = if (inUse) appOwners.add(owner) else appOwners.remove(owner)
            if (!changed) return
            if (!wasInUse && leftAtMs?.let { clock() - it >= idleCloseMs } == true) onLongAbsence()
            if (appOwners.isEmpty()) leftAtMs = clock()
            scheduleIdleClose()
        }
    }

    suspend fun up(config: String, isAllowed: suspend () -> Boolean = { true }): Result<Unit> = mutex.withLock {
        if (!isAllowed()) return@withLock Result.failure(IllegalStateException("WireGuard is no longer enabled."))
        try {
            start(config).also { if (it.isSuccess) closesWithLastLease = false }
        } finally {
            // The app can leave while Android starts the service, after the last owner was released.
            synchronized(ownersLock) { if (appOwners.isEmpty()) scheduleIdleClose() }
        }
    }

    suspend fun down(onStopped: suspend () -> Unit = {}): Result<Unit> = mutex.withLock {
        stop().also {
            if (it.isSuccess) {
                closesWithLastLease = false
                onStopped()
            }
        }
    }

    /** Stops the tunnel unless a background check is using it; whether it is down now. */
    suspend fun downUnlessShared(): Boolean = mutex.withLock {
        backgroundLeases.isEmpty() && withContext(NonCancellable) { stopIfUp() }
    }

    /** A tunnel that ended by itself was turned off in Android, which [stop] would forget. */
    private suspend fun stopIfUp(): Boolean = !isUp() || stop().isSuccess

    suspend fun acquireBackground(config: String, isAllowed: suspend () -> Boolean = { true }): Long? = mutex.withLock {
        if (!isAllowed()) return@withLock null
        if (!isUp()) {
            if (start(config).isFailure) return@withLock null
            closesWithLastLease = true
        }
        (++nextLease).also { backgroundLeases.add(it) }
    }

    suspend fun releaseBackground(lease: Long) = withContext(NonCancellable) {
        mutex.withLock {
            if (!backgroundLeases.remove(lease) || backgroundLeases.isNotEmpty() || !closesWithLastLease) {
                return@withLock
            }
            if (isAppInUse || stopIfUp()) closesWithLastLease = false
        }
    }

    /** Starts the wait over, or ends it while the app is in use. Call with [ownersLock] held. */
    private fun scheduleIdleClose() {
        idleClose?.cancel()
        idleClose = if (appOwners.isEmpty()) scope?.launch { closeWhenIdle() } else null
    }

    private suspend fun closeWhenIdle() {
        val closesAtMs = clock() + idleCloseMs
        // In steps, so that a phone that slept through the time closes the tunnel soon after waking.
        while (clock() < closesAtMs) delay((closesAtMs - clock()).coerceIn(1L, CHECK_MS))
        mutex.withLock {
            when {
                isAppInUse || !isUp() -> Unit
                backgroundLeases.isNotEmpty() -> closesWithLastLease = true
                else -> withContext(NonCancellable) { stop() }
            }
        }
    }

    companion object {
        const val IDLE_CLOSE_MS = 60_000L
        private const val CHECK_MS = 5_000L
    }
}
