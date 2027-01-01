package com.jtn.opentaskmanager

import android.app.Application
import com.jtn.opentaskmanager.alerts.AlertNotifier
import com.jtn.opentaskmanager.remote.WireGuardTunnelManager

class OpenTaskManagerApplication : Application() {
    // GoBackend owns its tunnel handle; all activities and workers must share it.
    val tunnelManager by lazy { WireGuardTunnelManager(this) }

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }
}
