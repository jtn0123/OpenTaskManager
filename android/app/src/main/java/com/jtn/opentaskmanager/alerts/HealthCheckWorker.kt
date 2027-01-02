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
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.data.connectionIssue
import com.jtn.opentaskmanager.data.savedIssueAfterAnswer
import com.jtn.opentaskmanager.widget.MacHealthWidget
import java.util.concurrent.TimeUnit

class HealthCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as OpenTaskManagerApplication
        val store = app.settingsStore
        val connection = store.currentConnection()
        if (!connection.isPaired) return Result.success()

        val alerts = store.currentAlerts()
        val previousKeys = store.getActiveAlertKeys()
        val api = CompanionApi.fromSettings(connection, timeoutSeconds = 10)

        val wireGuard = store.currentWireGuard()
        val tunnel = app.tunnelManager
        fun look() = app.phoneNetworks.look(ownTunnelUp = tunnel.status.value.isUp)
        val network = look()
        // A change of network during the check leaves no telling which one the answer was about.
        fun steadyHomeSignature() = network.homeSignature?.takeIf { look() == network }
        val outcome = checkMacHealth(
            useWireGuard = wireGuard.enabled,
            isCertificatePinned = connection.certSha256.isNotBlank(),
            isOnHomeNetwork = { steadyHomeSignature()?.let { store.isHomeNetwork(it) } == true },
            request = {
                val isDirect = !tunnel.status.value.isUp
                api.overview().also {
                    // Without the pinned certificate another device may have answered.
                    if (isDirect && connection.certSha256.isNotBlank()) {
                        steadyHomeSignature()?.let { store.rememberHomeNetwork(it) }
                    }
                }
            },
            acquireTunnel = {
                // Turned off in Android, it stays off. Asking for the permission would end another
                // app's VPN, so look for one first.
                val mayStart = wireGuard.hasConfig && !tunnel.status.value.stoppedOutside && !look().otherVpn
                if (mayStart && tunnel.hasVpnPermission()) {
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
                if (store.saveCachedOverview(outcome.overview)) {
                    HealthAlertEngine.evaluateOnline(outcome.overview, alerts, previousKeys)
                } else answeredWithoutReading(store, previousKeys)
            }
            is HealthCheckOutcome.Answered -> {
                if (outcome.error is KeyRefusedException) {
                    store.saveCachedError(connectionIssue(outcome.error).message)
                    HealthAlertEngine.evaluateKeyRefused(alerts, previousKeys)
                } else answeredWithoutReading(store, previousKeys)
            }
            is HealthCheckOutcome.Offline -> {
                val issue = connectionIssue(outcome.error)
                store.saveCachedError(issue.message)
                HealthAlertEngine.evaluateOffline(
                    hostName = connection.hostName,
                    issue = issue,
                    settings = alerts,
                    previousActiveKeys = previousKeys,
                )
            }
        }
        val postedKeys = AlertNotifier.post(applicationContext, evaluation.notifications)
        val activeKeys = evaluation.keysAfterDelivery(previousKeys, postedKeys)
        // A resource alert stays to be read later; one about the connection would now be untrue.
        AlertNotifier.dismiss(applicationContext, (previousKeys - activeKeys) intersect HealthAlertEngine.CONNECTION_KEYS)
        store.setActiveAlertKeys(activeKeys)

        redrawWidget()
        return Result.success()
    }

    private suspend fun answeredWithoutReading(store: SettingsStore, previousKeys: Set<String>): AlertEvaluation {
        savedIssueAfterAnswer(store.currentCachedOverview().lastError)?.let { store.saveCachedError(it.message) }
        return HealthAlertEngine.evaluateAnswered(previousKeys)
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
            if (!isPaired) AlertNotifier.dismiss(context, HealthAlertEngine.CONNECTION_KEYS)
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
