package com.jtn.opentaskmanager.ui.components

import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.RouteNotice
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus

enum class RemoteAccessTone { QUIET, GOOD, WAITING, PROBLEM }

/** What Settings says about remote access. */
data class RemoteAccessSummary(
    val label: String,
    val detail: String,
    val tone: RemoteAccessTone,
    val canConnect: Boolean = false,
)

/** What to tell the user, with Android's or WireGuard's own reason for a failed start. */
fun RouteNotice.text(tunnel: TunnelRuntimeStatus): String =
    if (this == RouteNotice.START_FAILED) tunnel.lastError ?: message else message

/** Only the Remote access card can put these right; a retry meets them again. */
val RouteNotice.needsSettings: Boolean
    get() = this == RouteNotice.OTHER_VPN || this == RouteNotice.NEEDS_PERMISSION || this == RouteNotice.STOPPED_OUTSIDE

fun remoteAccessSummary(
    wireGuard: WireGuardSettings,
    tunnel: TunnelRuntimeStatus,
    notice: RouteNotice?,
    isMacAnswering: Boolean,
): RemoteAccessSummary = when {
    !wireGuard.hasConfig ->
        RemoteAccessSummary("Not set", "", RemoteAccessTone.QUIET)
    !wireGuard.enabled ->
        RemoteAccessSummary("Off", "Your Mac is reached without this VPN only.", RemoteAccessTone.QUIET)
    notice != null -> RemoteAccessSummary(
        label = when (notice) {
            RouteNotice.NO_NETWORK -> "No network"
            RouteNotice.CONNECTING -> "Connecting"
            RouteNotice.OTHER_VPN -> "Waiting"
            RouteNotice.NEEDS_PERMISSION -> "Needs permission"
            RouteNotice.STOPPED_OUTSIDE -> "Stopped"
            RouteNotice.START_FAILED -> "Error"
            RouteNotice.SERVER_SILENT -> "No answer"
            RouteNotice.MAC_SILENT -> "Connected"
        },
        detail = notice.text(tunnel),
        tone = when (notice) {
            RouteNotice.START_FAILED, RouteNotice.SERVER_SILENT -> RemoteAccessTone.PROBLEM
            else -> RemoteAccessTone.WAITING
        },
        canConnect = when (notice) {
            RouteNotice.NO_NETWORK, RouteNotice.CONNECTING, RouteNotice.MAC_SILENT -> false
            else -> true
        },
    )
    tunnel.isUp -> RemoteAccessSummary(
        label = "Connected",
        detail = "↑ ${OtmFormat.bytes(tunnel.sentBytes)} ↓ ${OtmFormat.bytes(tunnel.receivedBytes)} · " +
            "Closes a minute after you leave the app.",
        tone = RemoteAccessTone.GOOD,
    )
    isMacAnswering ->
        RemoteAccessSummary("Ready", "Your Mac answers without the VPN here, so it stays off.", RemoteAccessTone.QUIET)
    else ->
        RemoteAccessSummary("Ready", "Starts when your Mac doesn’t answer without it.", RemoteAccessTone.QUIET)
}
