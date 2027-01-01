package com.jtn.opentaskmanager.remote

import java.util.Collections
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Serializes the single process tunnel and tracks temporary background use. */
class TunnelSession(
    private val isUp: suspend () -> Boolean,
    private val start: suspend (String) -> Result<Unit>,
    private val stop: suspend () -> Result<Unit>,
) {
    private val mutex = Mutex()
    private val appOwners = Collections.synchronizedSet(mutableSetOf<Any>())
    private val backgroundLeases = mutableSetOf<Long>()
    private var nextLease = 0L
    private var workerOwnsTunnel = false

    fun setAppInUse(owner: Any, inUse: Boolean) {
        if (inUse) appOwners.add(owner) else appOwners.remove(owner)
    }

    suspend fun up(config: String, isAllowed: suspend () -> Boolean = { true }): Result<Unit> = mutex.withLock {
        if (!isAllowed()) return@withLock Result.failure(IllegalStateException("WireGuard is no longer enabled."))
        start(config).also { if (it.isSuccess) workerOwnsTunnel = false }
    }

    suspend fun down(onStopped: suspend () -> Unit = {}): Result<Unit> = mutex.withLock {
        stop().also {
            if (it.isSuccess) {
                workerOwnsTunnel = false
                onStopped()
            }
        }
    }

    suspend fun acquireBackground(config: String, isAllowed: suspend () -> Boolean = { true }): Long? = mutex.withLock {
        if (!isAllowed()) return@withLock null
        if (!isUp()) {
            if (start(config).isFailure) return@withLock null
            workerOwnsTunnel = true
        }
        (++nextLease).also { backgroundLeases.add(it) }
    }

    suspend fun releaseBackground(lease: Long) = withContext(NonCancellable) {
        mutex.withLock {
            if (!backgroundLeases.remove(lease) || backgroundLeases.isNotEmpty() || !workerOwnsTunnel) {
                return@withLock
            }
            if (appOwners.isNotEmpty() || stop().isSuccess) workerOwnsTunnel = false
        }
    }
}
