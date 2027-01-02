package com.jtn.opentaskmanager.alerts

import com.jtn.opentaskmanager.data.ApiException
import com.jtn.opentaskmanager.data.CompanionOverview
import com.jtn.opentaskmanager.data.ControlsDisabledException
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.remote.Answer
import com.jtn.opentaskmanager.remote.answerIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

sealed interface HealthCheckOutcome {
    data class Online(val overview: CompanionOverview) : HealthCheckOutcome
    data class Answered(val error: Exception) : HealthCheckOutcome
    data class Offline(val error: Exception) : HealthCheckOutcome
    data object CouldNotCheck : HealthCheckOutcome
}

/**
 * A failed direct route says nothing about Mac health when the VPN route is unavailable, except
 * on a network where the Mac has answered directly before.
 */
suspend fun checkMacHealth(
    useWireGuard: Boolean,
    isCertificatePinned: Boolean,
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
    if (answerIn(directError, isCertificatePinned) == Answer.YOUR_MAC) return HealthCheckOutcome.Answered(directError)
    if (!useWireGuard) return failureOutcome(directError)
    var lease: Long? = null
    return try {
        currentCoroutineContext().ensureActive()
        // Record ownership even if the worker is cancelled while Android starts the service.
        withContext(NonCancellable) {
            lease = try {
                acquireTunnel()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        currentCoroutineContext().ensureActive()
        if (lease == null) {
            return if (isOnHomeNetwork()) failureOutcome(directError) else HealthCheckOutcome.CouldNotCheck
        }
        HealthCheckOutcome.Online(request())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failureOutcome(e)
    } finally {
        withContext(NonCancellable) { lease?.let { releaseTunnel(it) } }
    }
}

private fun failureOutcome(error: Exception): HealthCheckOutcome = when (error) {
    is KeyRefusedException, is ApiException, is ControlsDisabledException, is SerializationException ->
        HealthCheckOutcome.Answered(error)
    else -> HealthCheckOutcome.Offline(error)
}
