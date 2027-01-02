package com.jtn.opentaskmanager

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import com.jtn.opentaskmanager.alerts.AlertNotifier
import com.jtn.opentaskmanager.data.SecretBox
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.remote.PhoneNetworks
import com.jtn.opentaskmanager.remote.WireGuardTunnelManager
import com.jtn.opentaskmanager.update.createAppUpdater

private val Context.otmDataStore by preferencesDataStore(name = "otm_companion_prefs")

class OpenTaskManagerApplication : Application() {
    val settingsStore by lazy { SettingsStore(otmDataStore, SecretBox) }

    val phoneNetworks by lazy { PhoneNetworks(this) }

    // GoBackend owns its tunnel handle; all activities and workers must share it.
    val tunnelManager by lazy { WireGuardTunnelManager(this, phoneNetworks) }

    val appUpdater by lazy {
        createAppUpdater(this, aroundTunnel = { tunnelManager.aroundTunnel(mayStart = settingsStore.usesWireGuardQuick()) })
    }

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }
}
