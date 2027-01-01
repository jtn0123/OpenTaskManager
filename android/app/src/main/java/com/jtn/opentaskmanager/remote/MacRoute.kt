package com.jtn.opentaskmanager.remote

import com.jtn.opentaskmanager.data.ApiException
import com.jtn.opentaskmanager.data.ControlsDisabledException
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.isCertificateFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/** The app's tunnel as [MacRoute] uses it. */
interface RouteTunnel {
    val status: StateFlow<TunnelRuntimeStatus>

    suspend fun up(config: String, isAllowed: suspend () -> Boolean): Result<Unit>

    /** Whether the tunnel is down now; a background check using it keeps it up. */
    suspend fun downUnlessShared(): Boolean

    suspend fun refreshStats()

    /** Ends another app's VPN, so ask only when none is on or the user chose this one. */
    fun hasVpnPermission(): Boolean

    fun forgetOutsideStop()
}

/** How a request travels, and how long its connection may take. */
enum class Via(val connectSeconds: Long) {
    /** Android's own choice, with remote access off. */
    DEFAULT(12),

    /** The same with the tunnel down, giving up sooner because the VPN may be the way. */
    DIRECT(5),

    /** [DIRECT] on mobile data, where a Mac at home seldom answers. */
    DIRECT_MOBILE(2),

    /** Over the network under the running tunnel. */
    AROUND_TUNNEL(3),

    TUNNEL(12),
}

/** Who a failed request shows was there. */
enum class Answer { YOUR_MAC, ANOTHER_DEVICE, NOBODY }

/**
 * Only the Mac's pinned certificate proves that the Mac replied. Without one, some other device
 * may have its address on this network.
 */
fun answerIn(error: Exception, isCertificatePinned: Boolean): Answer = when {
    error is KeyRefusedException || error is ControlsDisabledException || error is ApiException ||
        error is SerializationException -> if (isCertificatePinned) Answer.YOUR_MAC else Answer.ANOTHER_DEVICE
    isCertificateFailure(error) -> Answer.ANOTHER_DEVICE
    else -> Answer.NOBODY
}

/** Why the VPN isn't carrying readings, or what it is doing about it. */
enum class RouteNotice(val message: String) {
    NO_NETWORK("This phone isn’t connected to a network."),
    CONNECTING("Connecting to your VPN server…"),
    OTHER_VPN("Another VPN is on, and Android runs one at a time. Connect to use this one instead."),
    NEEDS_PERMISSION("Android needs your permission to start this VPN."),
    STOPPED_OUTSIDE("This VPN was turned off outside the app, so it stays off for now."),
    START_FAILED("The VPN couldn’t start."),
    SERVER_SILENT(
        "Neither your Mac nor your VPN server answered. At home, your Mac may be asleep. " +
            "Elsewhere, the server may be off or this profile out of date.",
    ),
    MAC_SILENT("The VPN is connected, but your Mac didn’t answer. It may be asleep, or OpenTaskManager may be closed."),
}

/**
 * Picks the way to the Mac for each request while the app is on screen: directly where that
 * works, else through the app's own tunnel. It starts the tunnel only when needed, tries again
 * with growing waits, and goes back to the direct way when the phone comes home.
 *
 * Use it from one thread; requests wait for each other.
 */
class MacRoute(
    private val tunnel: RouteTunnel,
    private val networks: RouteNetworks,
    /** The Mac answered directly on the network with this signature. */
    private val onDirectAnswer: suspend (String) -> Unit,
    /** Connections made over the previous way no longer work. */
    private val onWayChanged: () -> Unit,
    /** Something else is on its way to the Mac, so the tunnel it may travel through stays up. */
    private val isWayInUse: () -> Boolean,
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    private val rounds = RetryRounds()
    private val directChecks = DirectChecks()
    private val _notice = MutableStateFlow<RouteNotice?>(null)
    val notice: StateFlow<RouteNotice?> = _notice.asStateFlow()

    private var lastLook: NetworkLook? = null

    /** The user asked for this VPN while another was on. It counts for that one, and for one start. */
    private var isOverOtherVpn = false

    /** The direct request reached something that isn't the Mac, or a Mac with a new certificate. */
    private var strangerFailure: Exception? = null

    fun onAppShown() = rounds.reset()

    fun onAppHidden() {
        isOverOtherVpn = false
    }

    /** The user turned the VPN on, which makes up for stopping it elsewhere, or chose it [overOtherVpn]. */
    fun onUserAsked(overOtherVpn: Boolean) {
        rounds.reset()
        isOverOtherVpn = overOtherVpn
        tunnel.forgetOutsideStop()
    }

    /** The user asked for a fresh reading, so the next failure tries the VPN at once. */
    fun retrySoon() = rounds.reset()

    /**
     * Sends a request the best way there is, using the WireGuard [profile] when direct requests
     * fail; null means remote access is off. Without a pinned certificate nothing proves that it
     * was the Mac that answered, so such an answer never closes the tunnel or marks a home network.
     */
    suspend fun <T> request(
        profile: String?,
        isCertificatePinned: Boolean,
        isAllowed: suspend () -> Boolean,
        send: suspend (Via) -> T,
    ): T = lock.withLock {
        if (profile == null) {
            _notice.value = null
            lastLook = null
            return@withLock send(Via.DEFAULT)
        }
        val look = lookNow()
        if (!look.otherVpn) isOverOtherVpn = false
        if (look != lastLook) {
            if (lastLook != null) onWayChanged()
            lastLook = look
            rounds.reset()
            directChecks.reset()
            strangerFailure = null
        }
        val trip = Trip(profile, isCertificatePinned, isAllowed, send)
        if (tunnel.status.value.isUp) whileUp(trip, look) else whileDown(trip, look)
    }

    private class Trip<T>(
        val profile: String,
        val isCertificatePinned: Boolean,
        val isAllowed: suspend () -> Boolean,
        val send: suspend (Via) -> T,
    ) {
        fun answerIn(error: Exception) = answerIn(error, isCertificatePinned)
    }

    private fun lookNow() = networks.look(tunnel.status.value.isUp)

    private suspend fun <T> whileDown(trip: Trip<T>, look: NetworkLook): T {
        val failure = try {
            val via = if (look.isMobile) Via.DIRECT_MOBILE else Via.DIRECT
            return trip.send(via).also { answeredDirectly(trip, look) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        val answer = trip.answerIn(failure)
        strangerFailure = failure.takeIf { answer == Answer.ANOTHER_DEVICE }
        // The Mac itself refused, or had no reading. The VPN would only ask it again.
        if (answer == Answer.YOUR_MAC) {
            _notice.value = null
            isOverOtherVpn = false
            throw failure
        }
        // While the request waited, another VPN may have come on, which a start would end, or the
        // phone may have joined another network, where the direct way comes first again.
        val lookAfter = lookNow()
        if (!mayStart(lookAfter) || lookAfter.physical != look.physical) throw failure
        return throughNewTunnel(trip, failure)
    }

    private fun mayStart(look: NetworkLook): Boolean {
        val held = when {
            look.physical == null -> RouteNotice.NO_NETWORK
            look.otherVpn && !isOverOtherVpn -> RouteNotice.OTHER_VPN
            tunnel.status.value.stoppedOutside -> RouteNotice.STOPPED_OUTSIDE
            !rounds.isDue(clock()) -> return false
            !tunnel.hasVpnPermission() -> RouteNotice.NEEDS_PERMISSION
            else -> null
        }
        // The VPN that took over explains the stop, so this one may start once that one ends.
        if (held == RouteNotice.OTHER_VPN) tunnel.forgetOutsideStop()
        _notice.value = held
        return held == null
    }

    private suspend fun <T> throughNewTunnel(trip: Trip<T>, directFailure: Exception): T {
        _notice.value = RouteNotice.CONNECTING
        val started = tunnel.up(trip.profile, trip.isAllowed)
        isOverOtherVpn = false
        currentCoroutineContext().ensureActive()
        if (started.isFailure) {
            _notice.value = RouteNotice.START_FAILED
            rounds.failed(clock())
            throw directFailure
        }
        directChecks.failed(clock())
        onWayChanged()
        return try {
            throughTunnel(trip, receivedBefore = 0)
        } catch (e: SilentException) {
            rounds.failed(clock())
            throw e.failure
        }
    }

    private suspend fun <T> whileUp(trip: Trip<T>, look: NetworkLook): T {
        if (trip.isCertificatePinned && look.physical != null && directChecks.isDue(clock(), look.isMobile)) {
            val direct = aroundTunnel(trip)
            if (direct != null) {
                if (!isWayInUse() && tunnel.downUnlessShared()) {
                    onWayChanged()
                    answeredDirectly(trip, look)
                }
                return direct.value
            }
            directChecks.failed(clock())
        }
        tunnel.refreshStats()
        return try {
            throughTunnel(trip, receivedBefore = tunnel.status.value.receivedBytes)
        } catch (e: SilentException) {
            // Without a network, or until the next try is due, the running tunnel keeps trying itself.
            val mayRestart = tunnel.status.value.isUp && !isWayInUse() &&
                _notice.value == RouteNotice.SERVER_SILENT && (rounds.isDue(clock()) || rounds.isExhausted)
            if (!mayRestart || !tunnel.downUnlessShared()) throw e.failure
            // The server's address may have changed, and the direct way may work by now.
            onWayChanged()
            whileDown(trip, look)
        }
    }

    private class Reply<T>(val value: T)

    /** The Mac's reply over the network under the tunnel, or null for any failure. */
    private suspend fun <T> aroundTunnel(trip: Trip<T>): Reply<T>? = try {
        Reply(trip.send(Via.AROUND_TUNNEL))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Nobody answered through the tunnel; [notice] says whether the VPN server did. */
    private class SilentException(val failure: Exception) : Exception(failure)

    private suspend fun <T> throughTunnel(trip: Trip<T>, receivedBefore: Long): T {
        val failure = try {
            return trip.send(Via.TUNNEL).also {
                _notice.value = null
                rounds.reset()
                tunnel.refreshStats()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        if (trip.answerIn(failure) != Answer.NOBODY) {
            _notice.value = null
            throw failure
        }
        tunnel.refreshStats()
        val status = tunnel.status.value
        _notice.value = when {
            !status.isUp -> null
            lookNow().physical == null -> RouteNotice.NO_NETWORK
            // The server acknowledges what it gets within 10 seconds, even when the Mac is silent.
            status.receivedBytes > receivedBefore -> RouteNotice.MAC_SILENT
            else -> RouteNotice.SERVER_SILENT
        }
        throw SilentException(strangerFailure ?: failure)
    }

    private suspend fun answeredDirectly(trip: Trip<*>, look: NetworkLook) {
        _notice.value = null
        rounds.reset()
        directChecks.reset()
        isOverOtherVpn = false
        strangerFailure = null
        val signature = look.homeSignature?.takeIf { trip.isCertificatePinned } ?: return
        // The phone may have changed networks while the request was on its way.
        if (lookNow() == look) onDirectAnswer(signature)
    }
}
