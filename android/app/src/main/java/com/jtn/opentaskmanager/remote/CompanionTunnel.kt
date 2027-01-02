package com.jtn.opentaskmanager.remote

import android.content.Intent
import kotlinx.coroutines.flow.StateFlow

/** The screen's ownership and profile operations, alongside [RouteTunnel]'s routing calls. */
interface CompanionTunnel {
    val status: StateFlow<TunnelRuntimeStatus>
    fun setAppInUse(owner: Any, inUse: Boolean)
    suspend fun down(onStopped: suspend () -> Unit): Result<Unit>
    fun validateConfig(rawText: String): Result<Unit>
    fun prepareVpnIntent(): Intent?
}
