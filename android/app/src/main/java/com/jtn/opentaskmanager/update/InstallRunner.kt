package com.jtn.opentaskmanager.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

/**
 * Takes one update from download to installed: downloads it, verifies it, hands it to Android and
 * waits for the answer. [AppUpdater] makes sure that there is one run at a time.
 */
internal class InstallRunner(
    private val source: UpdateSource,
    private val verifier: ApkVerifier,
    private val installer: ApkInstaller,
    private val io: CoroutineDispatcher,
) {
    private class Session(val id: Int) {
        val answers = Channel<InstallStatus>(Channel.UNLIMITED)
    }

    /** The one session whose answers count. Set from [io]. */
    @Volatile
    private var session: Session? = null

    suspend fun isAllowed(): Boolean = withContext(io) { installer.canInstall() }

    /** Returns how it ended. Nothing is left behind, however that was. */
    suspend fun run(update: AvailableUpdate, onStep: (InstallStep) -> Unit): InstallStatus {
        var result: InstallStatus? = null
        try {
            result = prepare(update, onStep) ?: awaitResult(onStep)
            return result
        } finally {
            val last = session
            session = null
            withContext(NonCancellable + io) {
                if (result != InstallStatus.Installed) last?.let { installer.abandon(it.id) }
                cleanUp()
            }
        }
    }

    /** Returns null once Android has the update. */
    private suspend fun prepare(update: AvailableUpdate, onStep: (InstallStep) -> Unit): InstallStatus? {
        val apk = installer.downloadFile(update)
        onStep(InstallStep.Downloading(0L, update.apkSize))
        try {
            source.download(update, apk) { bytes, total -> onStep(InstallStep.Downloading(bytes, total)) }
        } catch (_: IOException) {
            return InstallStatus.Failed(DOWNLOAD_FAILED)
        }
        onStep(InstallStep.Preparing)
        val problem = withContext(io) { verifier.findProblem(apk, update) }
        return if (problem != null) InstallStatus.Failed(problem.message) else commit(apk, update)
    }

    private suspend fun commit(apk: File, update: AvailableUpdate): InstallStatus? = try {
        installer.install(apk, update.sha256) { session = Session(it) }
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        InstallStatus.Failed(INSTALL_FAILED)
    } catch (_: RuntimeException) {
        // PackageInstaller reports its own trouble this way.
        InstallStatus.Failed(INSTALL_FAILED)
    }

    private suspend fun awaitResult(onStep: (InstallStep) -> Unit): InstallStatus {
        val answers = session?.answers ?: return InstallStatus.Failed(INSTALL_FAILED)
        while (true) {
            when (val answer = answers.receive()) {
                is InstallStatus.NeedsUser -> onStep(InstallStep.Confirming(answer.prompt))
                else -> return answer
            }
        }
    }

    fun onAnswer(sessionId: Int, answer: InstallStatus) {
        session?.takeIf { it.id == sessionId }?.answers?.trySend(answer)
    }

    fun onPromptFailed() {
        session?.answers?.trySend(InstallStatus.Failed(INSTALL_FAILED))
    }

    /** Clears what earlier runs left. Blocking. */
    fun cleanUp() {
        try {
            installer.deleteDownloads()
            installer.abandonStaleSessions()
        } catch (_: RuntimeException) {
            // Leftovers only take up space, and the next start tries again.
        }
    }

    private companion object {
        const val DOWNLOAD_FAILED = "The download didn’t finish. Check your connection and free space, then try again."
    }
}
