package com.jtn.opentaskmanager.alerts

import com.jtn.opentaskmanager.data.CompanionOverview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface HealthCheckOutcome {
    data class Online(val overview: CompanionOverview) : HealthCheckOutcome
    data class Offline(val error: Exception) : HealthCheckOutcome
    data object CouldNotCheck : HealthCheckOutcome
}

/**
 * A failed direct route says nothing about Mac health when the VPN route is unavailable, except
 * on a network where the Mac has answered directly before.
 */
suspend fun checkMacHealth(
    useWireGuard: Boolean,
    isOnHomeNetwork: suspend () -> Boolean = { false },
    request: suspend () -> CompanionOverview,
    acquireTunnel: suspend () -> Long?,
    releaseTunnel: suspend (Long) -> Unit,
): HealthCheckOutcome {
    val directError = try {
        return HealthCheckOutcome.Online(request())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }
    if (!useWireGuard) return HealthCheckOutcome.Offline(directError)
    var lease: Long? = null
    return try {
        currentCoroutineContext().ensureActive()
        // Record ownership even if the worker is cancelled while Android starts the service.
        withContext(NonCancellable) {
            lease = try {
                acquireTunnel()
            } catch (_: Exception) {
                null
            }
        }
        if (lease == null) {
            return if (isOnHomeNetwork()) HealthCheckOutcome.Offline(directError) else HealthCheckOutcome.CouldNotCheck
        }
        currentCoroutineContext().ensureActive()
        HealthCheckOutcome.Online(request())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        HealthCheckOutcome.Offline(e)
    } finally {
        lease?.let { releaseTunnel(it) }
    }
}
