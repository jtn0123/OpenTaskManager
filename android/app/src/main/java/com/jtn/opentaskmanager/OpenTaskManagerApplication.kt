package com.jtn.opentaskmanager

import android.app.Application
import com.jtn.opentaskmanager.alerts.AlertNotifier
import com.jtn.opentaskmanager.remote.PhoneNetworks
import com.jtn.opentaskmanager.remote.WireGuardTunnelManager
import com.jtn.opentaskmanager.update.createAppUpdater

class OpenTaskManagerApplication : Application() {
    val phoneNetworks by lazy { PhoneNetworks(this) }

    // GoBackend owns its tunnel handle; all activities and workers must share it.
    val tunnelManager by lazy { WireGuardTunnelManager(this, phoneNetworks) }

    val appUpdater by lazy {
        createAppUpdater(this, aroundTunnel = tunnelManager::aroundTunnel)
    }

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }
}
