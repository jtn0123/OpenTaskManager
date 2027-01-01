package com.jtn.opentaskmanager.alerts

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jtn.opentaskmanager.OpenTaskManagerApplication
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.data.isSavedReading
import com.jtn.opentaskmanager.widget.MacHealthWidget
import java.util.concurrent.TimeUnit

class HealthCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val connection = store.currentConnection()
        if (!connection.isPaired) return Result.success()

        val alerts = store.currentAlerts()
        val previousKeys = store.getActiveAlertKeys()
        val api = CompanionApi.fromSettings(connection, timeoutSeconds = 10)

        val wireGuard = store.currentWireGuard()
        val tunnel = (applicationContext as OpenTaskManagerApplication).tunnelManager
        val outcome = checkMacHealth(
            useWireGuard = wireGuard.enabled,
            request = { api.overview() },
            acquireTunnel = {
                if (wireGuard.hasConfig && tunnel.hasVpnPermission()) {
                    tunnel.acquireBackground(wireGuard.configText) {
                        store.currentWireGuard() == wireGuard && store.currentConnection() == connection
                    }
                } else null
            },
            releaseTunnel = { tunnel.releaseBackground(it) },
        )
        val evaluation = when (outcome) {
            HealthCheckOutcome.CouldNotCheck -> return finishWithoutNewReading()
            is HealthCheckOutcome.Online -> {
                if (outcome.overview.isSavedReading) return finishWithoutNewReading()
                store.saveCachedOverview(outcome.overview)
                HealthAlertEngine.evaluateOnline(outcome.overview, alerts, previousKeys)
            }
            is HealthCheckOutcome.Offline -> {
                val msg = outcome.error.message ?: "Mac unreachable"
                store.saveCachedError(msg)
                HealthAlertEngine.evaluateOffline(
                    hostName = connection.hostName,
                    errorMessage = msg,
                    settings = alerts,
                    previousActiveKeys = previousKeys,
                )
            }
        }
        val postedKeys = AlertNotifier.post(applicationContext, evaluation.notifications)
        store.setActiveAlertKeys(evaluation.keysAfterDelivery(previousKeys, postedKeys))

        redrawWidget()
        return Result.success()
    }

    /** The widget still redraws, so the reading it holds shows its age once it is old. */
    private suspend fun finishWithoutNewReading(): Result {
        redrawWidget()
        return Result.success()
    }

    private suspend fun redrawWidget() {
        runCatching { MacHealthWidget().updateAll(applicationContext) }
    }

    companion object {
        private const val WORK_NAME = "otm_periodic_health_check"

        fun syncSchedule(context: Context, settings: AlertSettings, isPaired: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!settings.backgroundChecksEnabled || !isPaired) {
                manager.cancelUniqueWork(WORK_NAME)
                return
            }
            val interval = settings.checkIntervalMinutes.coerceAtLeast(15).toLong()
            val request = PeriodicWorkRequestBuilder<HealthCheckWorker>(interval, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
