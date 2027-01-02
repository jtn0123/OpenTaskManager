package com.jtn.opentaskmanager.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jtn.opentaskmanager.MainActivity
import com.jtn.opentaskmanager.R

object AlertNotifier {
    private const val CHANNEL_ALERTS = "otm_health_alerts"
    private const val CHANNEL_RECOVERY = "otm_health_recovery"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            "Mac Health Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when CPU, memory pressure, thermal state, or reachability need attention."
        }
        val recovery = NotificationChannel(
            CHANNEL_RECOVERY,
            "Recovery Notices",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Quiet notices when your Mac comes back online."
        }
        manager.createNotificationChannel(alerts)
        manager.createNotificationChannel(recovery)
    }

    fun dismiss(context: Context, keys: Set<String>) {
        if (keys.isEmpty()) return
        val manager = NotificationManagerCompat.from(context)
        for (key in keys) manager.cancel(key.hashCode())
    }

    fun post(context: Context, alerts: List<HealthAlert>): Set<String> {
        if (alerts.isEmpty()) return emptySet()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return emptySet()
        }
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return emptySet()
        ensureChannels(context)
        val launch = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = context.getSystemService(NotificationManager::class.java)
        val posted = mutableSetOf<String>()
        for (alert in alerts) {
            val channel = if (alert.isRecovery) CHANNEL_RECOVERY else CHANNEL_ALERTS
            if (manager?.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) continue
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(alert.title)
                .setContentText(alert.message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
                .setContentIntent(launch)
                .setAutoCancel(true)
                .build()
            try {
                nm.notify(alert.key.hashCode(), notification)
                posted += alert.key
            } catch (_: SecurityException) {
                // Permission may have been revoked between checking it and posting.
            }
        }
        return posted
    }
}
