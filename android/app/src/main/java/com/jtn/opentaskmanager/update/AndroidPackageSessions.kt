package com.jtn.opentaskmanager.update

import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import java.io.IOException
import java.io.OutputStream

internal class AndroidPackageSessions(private val context: Context) : PackageSessions {
    private val installer: PackageInstaller
        get() = context.packageManager.packageInstaller

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun create(size: Long): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(size)
        params.setInstallReason(PackageManager.INSTALL_REASON_USER)
        // Older versions always ask the user.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        return installer.createSession(params)
    }

    override fun write(id: Int, size: Long, copy: (OutputStream) -> Unit) {
        installer.openSession(id).use { session ->
            session.openWrite("update.apk", 0L, size).use { out ->
                copy(out)
                session.fsync(out)
            }
        }
    }

    override fun commit(id: Int) {
        val answer = UpdateInstallReceiver.answerIntent(context, id) ?: throw IOException("No way to answer")
        installer.openSession(id).use { it.commit(answer.intentSender) }
    }

    override fun abandon(id: Int) {
        try {
            installer.abandonSession(id)
        } catch (_: RuntimeException) {
            // Finished or abandoned before.
        }
    }

    override fun own(): List<OwnSession> = installer.mySessions.map { OwnSession(it.sessionId, it.isCommitted) }
}
