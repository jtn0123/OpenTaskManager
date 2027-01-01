package com.jtn.opentaskmanager.remote

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.Interface
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class TunnelRuntimeStatus(
    val isUp: Boolean = false,
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    val lastHandshakeMs: Long? = null,
    val lastError: String? = null,
)

/**
 * Manages an optional app-only WireGuard tunnel (using WireGuard's userspace GoBackend)
 * so the phone can reach the Mac when away from home Wi-Fi.
 */
class WireGuardTunnelManager internal constructor(context: Context) {
    private val appContext = context.applicationContext

    /** Creating the backend loads WireGuard's native library, so it waits for the first tunnel. */
    private val lazyBackend = lazy { GoBackend(appContext) }
    private val backend by lazyBackend
    private val _status = MutableStateFlow(TunnelRuntimeStatus())
    val status: StateFlow<TunnelRuntimeStatus> = _status.asStateFlow()

    private val tunnel = object : Tunnel {
        override fun getName(): String = TUNNEL_NAME
        override fun onStateChange(newState: Tunnel.State) {
            _status.value = _status.value.copy(isUp = newState == Tunnel.State.UP)
        }
    }

    private val session = TunnelSession(
        isUp = { backend.getState(tunnel) == Tunnel.State.UP },
        start = ::startTunnel,
        stop = ::stopTunnel,
    )

    fun setAppInUse(owner: Any, inUse: Boolean) = session.setAppInUse(owner, inUse)

    suspend fun up(rawConfigText: String, isAllowed: suspend () -> Boolean = { true }): Result<Unit> =
        session.up(rawConfigText, isAllowed)

    suspend fun down(onStopped: suspend () -> Unit = {}): Result<Unit> = session.down(onStopped)

    suspend fun acquireBackground(rawConfigText: String, isAllowed: suspend () -> Boolean = { true }): Long? =
        session.acquireBackground(rawConfigText, isAllowed)

    suspend fun releaseBackground(lease: Long) = session.releaseBackground(lease)

    fun prepareVpnIntent(): Intent? = VpnService.prepare(appContext)

    fun hasVpnPermission(): Boolean = VpnService.prepare(appContext) == null

    fun validateConfig(rawText: String): Result<Config> = runCatching {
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
        val parsed = validateConfig(rawConfigText).getOrElse { err ->
            val msg = err.message ?: "Invalid WireGuard configuration."
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP, lastError = msg)
            return@withContext Result.failure(err)
        }
        try {
            backend.setState(tunnel, Tunnel.State.UP, parsed)
            refreshStats()
            _status.value = _status.value.copy(isUp = true, lastError = null)
            Result.success(Unit)
        } catch (e: BackendException) {
            val msg = describe(e.reason)
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP, lastError = msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: TimeoutException) {
            val msg = "The WireGuard VPN service did not start in time."
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP, lastError = msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: ExecutionException) {
            val msg = "The WireGuard VPN service could not start."
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP, lastError = msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: IllegalStateException) {
            val msg = "The tunnel can only be started while the app is open."
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP, lastError = msg)
            Result.failure(IllegalStateException(msg, e))
        }
    }

    private suspend fun stopTunnel(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }.fold(
            onSuccess = {
                _status.value = TunnelRuntimeStatus(isUp = backend.getState(tunnel) == Tunnel.State.UP)
                Result.success(Unit)
            },
            onFailure = { error ->
                _status.value = _status.value.copy(
                    isUp = backend.getState(tunnel) == Tunnel.State.UP,
                    lastError = error.message ?: "Could not stop the WireGuard tunnel.",
                )
                Result.failure(error)
            },
        )
    }

    suspend fun refreshStats(): Unit = withContext(Dispatchers.IO) {
        if (!lazyBackend.isInitialized()) return@withContext
        runCatching {
            _status.value = _status.value.copy(isUp = backend.getState(tunnel) == Tunnel.State.UP)
            val stats = backend.getStatistics(tunnel)
            val handshake = stats.peers()
                .maxOfOrNull { stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L }
                ?.takeIf { it > 0L }
            _status.value = _status.value.copy(
                sentBytes = stats.totalTx(),
                receivedBytes = stats.totalRx(),
                lastHandshakeMs = handshake,
            )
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
    }
}
