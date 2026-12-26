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
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.SettingsStore
import com.jtn.opentaskmanager.widget.MacHealthWidget
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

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

        try {
            val overview = api.overview()
            store.saveCachedOverview(overview)
            val evaluation = HealthAlertEngine.evaluateOnline(overview, alerts, previousKeys)
            store.setActiveAlertKeys(evaluation.activeKeys)
            AlertNotifier.post(applicationContext, evaluation.notifications)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "Mac unreachable"
            store.saveCachedError(msg)
            val evaluation = HealthAlertEngine.evaluateOffline(
                hostName = connection.hostName,
                errorMessage = msg,
                settings = alerts,
                previousActiveKeys = previousKeys,
            )
            store.setActiveAlertKeys(evaluation.activeKeys)
            AlertNotifier.post(applicationContext, evaluation.notifications)
        }

        runCatching { MacHealthWidget().updateAll(applicationContext) }
        return Result.success()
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
