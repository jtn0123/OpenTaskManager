package com.jtn.opentaskmanager.update

import android.content.pm.PackageInstaller

/** An answer from PackageInstaller. */
internal sealed interface InstallStatus {
    data class NeedsUser(val prompt: InstallPrompt) : InstallStatus

    data object Installed : InstallStatus

    /** The user said no. */
    data object Cancelled : InstallStatus

    data class Failed(val message: String) : InstallStatus
}

internal fun installStatus(code: Int, prompt: InstallPrompt?): InstallStatus = when (code) {
    PackageInstaller.STATUS_PENDING_USER_ACTION ->
        prompt?.let(InstallStatus::NeedsUser) ?: InstallStatus.Failed(INSTALL_FAILED)
    PackageInstaller.STATUS_SUCCESS -> InstallStatus.Installed
    PackageInstaller.STATUS_FAILURE_ABORTED -> InstallStatus.Cancelled
    PackageInstaller.STATUS_FAILURE_STORAGE ->
        InstallStatus.Failed("There isn’t enough free space on this phone for the update.")
    PackageInstaller.STATUS_FAILURE_BLOCKED ->
        InstallStatus.Failed("Android blocked the update. A device policy or a security app can do this.")
    PackageInstaller.STATUS_FAILURE_CONFLICT ->
        InstallStatus.Failed("The update conflicts with the installed app.")
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
        InstallStatus.Failed("The update doesn’t work on this phone.")
    else -> InstallStatus.Failed(INSTALL_FAILED)
}

internal const val INSTALL_FAILED = "Android couldn’t install the update. Try again."
