package com.jtn.opentaskmanager.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.app.PendingIntentCompat
import androidx.core.content.IntentCompat
import com.jtn.opentaskmanager.OpenTaskManagerApplication

/** Passes PackageInstaller's answers on. It never opens anything itself. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ANSWER) return
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION)
        val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        val status = installStatus(
            code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
            prompt = question?.let { InstallPrompt { activity -> activity.startActivity(it) } },
        )
        if (status !is InstallStatus.NeedsUser) {
            answerIntent(context, id, PendingIntent.FLAG_NO_CREATE)?.cancel()
        }
        (context.applicationContext as OpenTaskManagerApplication).appUpdater.onInstallStatus(id, status)
    }

    internal companion object {
        private const val ACTION_ANSWER = "com.jtn.opentaskmanager.update.INSTALL_ANSWER"
        private const val NO_SESSION = -1

        /**
         * Lets PackageInstaller reach this receiver, and only this one, about one session. It has to
         * be mutable because PackageInstaller adds its answer to it. It can't be a one-shot intent:
         * the question for the user and the final result both come through it. It is cancelled
         * after the final one.
         */
        fun answerIntent(
            context: Context,
            id: Int,
            flag: Int = PendingIntent.FLAG_CANCEL_CURRENT,
        ): PendingIntent? {
            val intent = Intent(context, UpdateInstallReceiver::class.java)
                .setAction(ACTION_ANSWER)
                .setPackage(context.packageName)
            return PendingIntentCompat.getBroadcast(context, id, intent, flag, true)
        }
    }
}
