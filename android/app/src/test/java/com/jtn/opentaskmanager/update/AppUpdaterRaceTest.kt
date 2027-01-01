package com.jtn.opentaskmanager.update

import java.io.File
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** One thing at a time, and nothing from a run that was cancelled or replaced. */
class AppUpdaterRaceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.harness() = UpdaterHarness(this, folder.root)

    @Test
    fun aSecondTapDoesNotStartASecondDownload() = runTest {
        with(harness()) {
            findUpdate()
            source.duringDownload = { awaitCancellation() }
            run {
                install()
                install()
            }
            run { install() }
            assertEquals(1, source.downloads)
        }
    }

    @Test
    fun noCheckRunsDuringAnInstall() = runTest {
        with(harness()) {
            installUntilQuestion()
            val checks = source.checks
            nowMs += 2 * UpdateRecord.DAY_MS
            run { checkNow() }
            run { onForeground() }
            assertEquals(checks, source.checks)
            assertTrue(state.install is InstallStep.Confirming)
        }
    }

    @Test
    fun anInstallReplacesARunningCheck() = runTest {
        with(harness()) {
            findUpdate()
            source.result = UpdateCheckResult.UpToDate
            source.duringCheck = { awaitCancellation() }
            assertTrue(run { checkNow() }.checking)
            run { install() }
            assertFalse(state.checking)
            assertEquals(TEST_UPDATE, state.available)
            assertEquals(1, source.downloads)
        }
    }

    @Test
    fun aNewInstallWaitsForTheCleanUpOfTheCancelledOne() = runTest {
        with(harness()) {
            findUpdate()
            val cleanedUp = CompletableDeferred<Unit>()
            source.duringDownload = {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { cleanedUp.await() }
                }
            }
            run { install() }
            run { cancel() }
            source.duringDownload = { awaitCancellation() }
            run { install() }
            assertEquals("The first run still has the folder", 1, source.downloads)
            cleanedUp.complete(Unit)
            run()
            assertEquals(2, source.downloads)
            assertTrue("The clean-up spared the new download", downloads.exists())
            assertTrue(state.install is InstallStep.Downloading)
        }
    }

    @Test
    fun progressOfACancelledDownloadDoesNotComeBack() = runTest {
        with(harness()) {
            findUpdate()
            source.duringDownload = { onProgress ->
                try {
                    awaitCancellation()
                } finally {
                    onProgress(9_000, 10_000)
                }
            }
            run { install() }
            assertEquals(InstallStep.Idle, run { cancel() }.install)
        }
    }

    @Test
    fun answersAboutOtherSessionsAreIgnored() = runTest {
        with(harness()) {
            installUntilQuestion()
            val waiting = state
            answer(InstallStatus.Installed, id = 99)
            answer(InstallStatus.Failed("Other"), id = -1)
            assertEquals(waiting, state)
            answer(InstallStatus.Cancelled)
            run { install() }
            // A late answer about the first session, while the second one waits.
            answer(InstallStatus.Installed, id = 1)
            assertEquals(InstallStep.Preparing, state.install)
            answer(InstallStatus.Installed, id = 2)
            assertNull(state.available)
        }
    }

    @Test
    fun anAnswerThatComesDuringTheCommitIsNotLost() = runTest {
        with(harness()) {
            findUpdate()
            sessions.onCommit = { id -> updater.onInstallStatus(id, InstallStatus.Installed) }
            run { install() }
            assertNull(state.available)
            assertEquals(emptyList<Int>(), sessions.abandoned)
        }
    }

    @Test
    fun cancellingDuringTheCommitTakesTheSessionBack() = runTest {
        with(harness()) {
            findUpdate()
            sessions.onCommit = { updater.cancel() }
            run { install() }
            assertEquals(listOf(1), sessions.committed)
            assertEquals(listOf(1), sessions.abandoned)
            assertEquals(InstallStep.Idle, state.install)
        }
    }

    /** The real client and real threads, cancelled at any moment. */
    @Test
    fun cancellingAtAnyMomentLeavesNothingBehind() = runBlocking {
        val apk = ByteArray(400_000) { it.toByte() }
        val update = testUpdate(apk)
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        FakeGitHub().use { gitHub ->
            gitHub.answer(update.apkUrl, MockResponse.Builder().body(Buffer().write(apk)).build())
            val sessions = FakeSessions()
            val downloads = File(folder.root, "updates")
            val source = gitHub.updater()
            val verifier = ApkVerifier(FakeInspector(), RELEASE_CERT, 36)
            val store = FakeStore(UpdateRecord(available = update))
            val installer = ApkInstaller(sessions, store, downloads, Dispatchers.IO) { 0L }
            val updater = withContext(main) {
                AppUpdater(
                    RunningApp("0.1.0", 1, 36), source, verifier,
                    InstallRunner(source, verifier, installer, Dispatchers.IO), store, scope, Dispatchers.IO,
                ) { 0L }
            }
            val random = Random(7)
            repeat(40) {
                withContext(main) { updater.install() }
                delay(random.nextLong(25))
                withContext(main) { updater.cancel() }
            }
            // The last run has to work as if nothing had happened.
            withContext(main) { updater.install() }
            withTimeout(20_000) { updater.state.first { it.install == InstallStep.Preparing && sessions.committed.isNotEmpty() } }
            withTimeout(20_000) {
                while (updater.state.value.available != null) {
                    sessions.committed.toList().lastOrNull()?.let { updater.onInstallStatus(it, InstallStatus.Installed) }
                    delay(5)
                }
                updater.state.first { it.install == InstallStep.Idle }
            }
            assertEquals(1, sessions.created - sessions.abandoned.toSet().size)
            assertFalse(downloads.exists())
        }
        scope.cancel()
        main.close()
    }
}
