package com.jtn.opentaskmanager.ui

import android.os.SystemClock
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jtn.opentaskmanager.OpenTaskManagerApplication
import com.jtn.opentaskmanager.alerts.HealthCheckWorker
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.remote.MacRoute
import com.jtn.opentaskmanager.remote.Via
import com.jtn.opentaskmanager.widget.MacHealthWidget
import java.io.IOException
import java.util.concurrent.TimeUnit

fun companionViewModelFactory(app: OpenTaskManagerApplication): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val store = app.settingsStore
        val networks = app.phoneNetworks
        val updater = app.appUpdater
        CompanionViewModel(
            store = store,
            pairingService = PairingService(),
            tunnelManager = app.tunnelManager,
            phoneNetworks = networks,
            routeFactory = { isWayInUse ->
                MacRoute(
                    tunnel = app.tunnelManager,
                    networks = networks,
                    onDirectAnswer = { runCatching { store.rememberHomeNetwork(it) } },
                    onWayChanged = CompanionApi::dropIdleConnections,
                    isWayInUse = isWayInUse,
                    clock = SystemClock::elapsedRealtime,
                )
            },
            api = { conn, via ->
                val around = if (via == Via.AROUND_TUNNEL) {
                    networks.aroundTunnel() ?: throw IOException("No network under the VPN.")
                } else null
                CompanionApi.fromSettings(conn) { client ->
                    client.connectTimeout(via.connectSeconds, TimeUnit.SECONDS).let { around?.invoke(it) ?: it }
                }
            },
            sampleApi = { CompanionApi.fromSettings(it, timeoutSeconds = 20) },
            syncSchedule = { alerts, paired -> HealthCheckWorker.syncSchedule(app, alerts, paired) },
            redrawWidget = { MacHealthWidget().updateAll(app) },
            updates = updater.state,
            updateActions = updater,
            onForeground = updater::onForeground,
            clock = System::currentTimeMillis,
        )
    }
}
