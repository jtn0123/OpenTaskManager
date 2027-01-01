package com.jtn.opentaskmanager.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallStatusTest {
    private val prompt = InstallPrompt { }

    @Test
    fun readsPackageInstallersAnswers() {
        assertEquals(InstallStatus.NeedsUser(prompt), installStatus(PackageInstaller.STATUS_PENDING_USER_ACTION, prompt))
        assertEquals(InstallStatus.Installed, installStatus(PackageInstaller.STATUS_SUCCESS, null))
        assertEquals(InstallStatus.Cancelled, installStatus(PackageInstaller.STATUS_FAILURE_ABORTED, null))
    }

    @Test
    fun aQuestionWithoutAnythingToShowIsAFailure() {
        assertEquals(InstallStatus.Failed(INSTALL_FAILED), installStatus(PackageInstaller.STATUS_PENDING_USER_ACTION, null))
    }

    @Test
    fun saysWhyAnInstallFailed() {
        val messages = listOf(
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
        ).map { (installStatus(it, null) as InstallStatus.Failed).message }
        assertEquals(messages.size, messages.toSet().size)
        // Later versions of Android may add codes.
        assertTrue(installStatus(99, prompt) is InstallStatus.Failed)
    }
}
