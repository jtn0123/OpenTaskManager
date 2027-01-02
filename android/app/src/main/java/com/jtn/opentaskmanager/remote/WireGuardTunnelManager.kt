package com.jtn.opentaskmanager.remote

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.Interface
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

data class TunnelRuntimeStatus(
    val isUp: Boolean = false,
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    val lastHandshakeMs: Long? = null,
    val lastError: String? = null,
    /** It was turned off in Android's settings, or another VPN took over. */
    val stoppedOutside: Boolean = false,
)

/**
 * Manages an optional app-only WireGuard tunnel (using WireGuard's userspace GoBackend)
 * so the phone can reach the Mac when away from home Wi-Fi. It closes itself a minute after
 * the app leaves the screen.
 */
class WireGuardTunnelManager internal constructor(
    context: Context,
    private val networks: PhoneNetworks,
) : RouteTunnel, CompanionTunnel {
    private val appContext = context.applicationContext

    /** Creating the backend loads WireGuard's native library, so it waits for the first tunnel. */
    private val backend by lazy { GoBackend(appContext) }
    private val _status = MutableStateFlow(TunnelRuntimeStatus())
    override val status: StateFlow<TunnelRuntimeStatus> = _status.asStateFlow()

    /** One start of the tunnel. Each has its own, so a late stop of one says nothing about the next. */
    private inner class Run(val config: String) : Tunnel {
        @Volatile var isStopping = false

        override fun getName(): String = TUNNEL_NAME

        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN && !isStopping && active === this) {
                active = null
                _status.value = TunnelRuntimeStatus(stoppedOutside = true)
            }
        }
    }

    @Volatile private var active: Run? = null
    private var stoppedAtMs: Long? = null

    private val session = TunnelSession(
        isUp = ::isUp,
        start = ::startTunnel,
        stop = ::stopTunnel,
        clock = SystemClock::elapsedRealtime,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        onLongAbsence = ::forgetOutsideStop,
    )

    private fun isUp(): Boolean = active?.let { backend.getState(it) == Tunnel.State.UP } == true

    override fun setAppInUse(owner: Any, inUse: Boolean) = session.setAppInUse(owner, inUse)

    override suspend fun up(config: String, isAllowed: suspend () -> Boolean): Result<Unit> =
        session.up(config, isAllowed)

    override suspend fun down(onStopped: suspend () -> Unit): Result<Unit> = session.down(onStopped)

    override suspend fun downUnlessShared(): Boolean = session.downUnlessShared()

    suspend fun acquireBackground(rawConfigText: String, isAllowed: suspend () -> Boolean = { true }): Long? =
        session.acquireBackground(rawConfigText, isAllowed)

    suspend fun releaseBackground(lease: Long) = session.releaseBackground(lease)

    override fun forgetOutsideStop() = _status.update { it.copy(stoppedOutside = false) }

    /**
     * The system dialog asking for the VPN permission, or null when it is given. Android ends
     * another app's VPN on this call alone once the permission is given, so make it only when the
     * user chose this VPN, or when no other is on ([NetworkLook.otherVpn]).
     */
    override fun prepareVpnIntent(): Intent? = VpnService.prepare(appContext)

    /** Ends another app's VPN as [prepareVpnIntent] does. */
    override fun hasVpnPermission(): Boolean = prepareVpnIntent() == null

    /**
     * Sends a client's requests around this tunnel, even one that starts or stops under them. Null
     * while another app's VPN is on: the user chose that one for everything.
     *
     * @param mayStart whether the user has this VPN turned on, so that it can start during a request.
     */
    fun aroundTunnel(mayStart: Boolean): ((OkHttpClient.Builder) -> OkHttpClient.Builder)? {
        if (networks.look(isUp()).otherVpn) return null
        // Android leaves only the connections of the app it last prepared for a VPN out of the
        // next one, and forgets that app when the phone restarts. Any VPN that is on would end
        // here, and one that is paused can't be seen and may not come back by itself, so this is
        // only for users of this VPN while none is on. Android refuses in its lockdown mode.
        if (mayStart && !networks.isAnyVpnOn()) runCatching { prepareVpnIntent() }
        return networks.aroundTunnel()
    }

    override fun validateConfig(rawText: String): Result<Unit> = parseConfig(rawText).map { }

    private fun parseConfig(rawText: String): Result<Config> = runCatching {
        val trimmed = rawText.trim()
        require(trimmed.isNotEmpty()) { "The WireGuard configuration file is empty." }
        val base = Config.parse(trimmed.byteInputStream(Charsets.UTF_8))
        // Scope the WireGuard tunnel strictly to OpenTaskManager's own traffic.
        val iface = base.`interface`
        val scopedInterface = Interface.Builder()
            .addAddresses(iface.addresses)
            .addDnsServers(iface.dnsServers)
            .addDnsSearchDomains(iface.dnsSearchDomains)
            .setKeyPair(iface.keyPair)
            .apply {
                iface.listenPort.ifPresent { setListenPort(it) }
                iface.mtu.ifPresent { setMtu(it) }
            }
            .includeApplication(appContext.packageName)
            .build()
        Config.Builder()
            .setInterface(scopedInterface)
            .addPeers(base.peers)
            .build()
    }

    private suspend fun startTunnel(rawConfigText: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (isUp() && active?.config == rawConfigText) return@withContext Result.success(Unit)
        // Parsed afresh each time, so the server's name is looked up again: home addresses change.
        val parsed = parseConfig(rawConfigText).getOrElse { err ->
            return@withContext failed(err.message ?: "Invalid WireGuard configuration.", err)
        }
        if (isUp()) stopTunnel().onFailure { return@withContext Result.failure(it) }
        awaitServiceStop()
        val next = Run(rawConfigText)
        active = next
        try {
            backend.setState(next, Tunnel.State.UP, parsed)
            _status.value = TunnelRuntimeStatus(isUp = isUp())
            awaitRoute()
            refreshStats()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackendException) {
            failed(describe(e.reason), e)
        } catch (e: TimeoutException) {
            failed("The WireGuard VPN service did not start in time.", e)
        } catch (e: ExecutionException) {
            failed("The WireGuard VPN service could not start.", e)
        } catch (e: IllegalStateException) {
            failed("The tunnel can only be started while the app is open.", e)
        }
    }

    private fun failed(message: String, cause: Throwable): Result<Unit> {
        if (!isUp()) active = null
        _status.value = TunnelRuntimeStatus(isUp = isUp(), lastError = message)
        return Result.failure(IllegalStateException(message, cause))
    }

    /**
     * WireGuard's service ends a moment after its tunnel does, and takes down any tunnel started
     * in between.
     */
    private suspend fun awaitServiceStop() {
        val stoppedAt = stoppedAtMs ?: return
        val elapsed = SystemClock.elapsedRealtime() - stoppedAt
        if (elapsed < SERVICE_STOP_MS) delay(SERVICE_STOP_MS - elapsed)
    }

    /** Android routes the app through a new tunnel a moment after it starts. */
    private suspend fun awaitRoute() {
        withTimeoutOrNull(ROUTE_WAIT_MS) {
            while (!networks.isDefaultVpn()) delay(ROUTE_POLL_MS)
        }
    }

    private suspend fun stopTunnel(): Result<Unit> = withContext(Dispatchers.IO) {
        val stopping = active
        if (stopping == null) {
            _status.value = TunnelRuntimeStatus()
            return@withContext Result.success(Unit)
        }
        stopping.isStopping = true
        try {
            backend.setState(stopping, Tunnel.State.DOWN, null)
            active = null
            stoppedAtMs = SystemClock.elapsedRealtime()
            _status.value = TunnelRuntimeStatus()
            Result.success(Unit)
        } catch (e: Exception) {
            stopping.isStopping = false
            failed(e.message ?: "Could not stop the WireGuard tunnel.", e)
        }
    }

    override suspend fun refreshStats(): Unit = withContext(Dispatchers.IO) {
        val current = active ?: return@withContext
        val stats = runCatching { backend.getStatistics(current) }.getOrNull() ?: return@withContext
        val handshake = stats.peers()
            .maxOfOrNull { stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L }
            ?.takeIf { it > 0L }
        _status.update {
            if (active !== current) it
            else it.copy(sentBytes = stats.totalTx(), receivedBytes = stats.totalRx(), lastHandshakeMs = handshake)
        }
    }

    private fun describe(reason: BackendException.Reason): String = when (reason) {
        BackendException.Reason.VPN_NOT_AUTHORIZED -> "Android has not granted VPN permission."
        BackendException.Reason.DNS_RESOLUTION_FAILURE -> "Could not resolve the WireGuard endpoint hostname."
        BackendException.Reason.UNABLE_TO_START_VPN, BackendException.Reason.TUN_CREATION_ERROR ->
            "Android could not start the VPN tunnel. Another VPN app may be active."
        else -> "WireGuard tunnel failed to start."
    }

    private companion object {
        const val TUNNEL_NAME = "opentaskmanager"
        const val SERVICE_STOP_MS = 1_000L
        const val ROUTE_WAIT_MS = 3_000L
        const val ROUTE_POLL_MS = 50L
    }
}
