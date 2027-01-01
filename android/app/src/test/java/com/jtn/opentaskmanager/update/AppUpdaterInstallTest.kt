package com.jtn.opentaskmanager.update

import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdaterInstallTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.harness() = UpdaterHarness(this, folder.root)

    private fun UpdaterHarness.assertNothingLeft() {
        assertFalse(downloads.exists())
        assertEquals("Every unfinished session is abandoned", emptySet<Int>(), sessions.written.keys - sessions.abandoned.toSet())
    }

    private val UpdaterHarness.failure: String?
        get() = (state.install as? InstallStep.Failed)?.message

    @Test
    fun nothingDownloadsWithoutATap() = runTest {
        with(harness()) {
            findUpdate()
            run { onForeground() }
            assertEquals(TEST_UPDATE, state.available)
            assertEquals(0, source.downloads)
        }
    }

    @Test
    fun downloadsVerifiesAsksAndInstalls() = runTest {
        with(harness()) {
            findUpdate()
            source.duringDownload = { onProgress ->
                onProgress(5_000, 10_000)
                assertEquals(InstallStep.Downloading(5_000, 10_000), state.install)
            }
            assertEquals(InstallStep.Preparing, run { install() }.install)
            assertArrayEquals(TEST_APK, sessions.written[1])
            assertEquals("Android has its own copy by now", emptyList<String>(), downloads.list().orEmpty().toList())

            val shown = mutableListOf<InstallPrompt>()
            val prompt = InstallPrompt { }
            answer(InstallStatus.NeedsUser(prompt))
            run { showPrompt(shown::add) }
            run { showPrompt(shown::add) }
            assertEquals(listOf(prompt), shown)
            assertEquals(InstallStep.Confirming(prompt, shown = true), state.install)

            answer(InstallStatus.Installed)
            assertEquals(InstallStep.Idle, state.install)
            assertNull(state.available)
            assertNull(store.record.available)
            assertEquals(emptyList<Int>(), sessions.abandoned)
        }
    }

    @Test
    fun theQuestionCanBeShownAgain() = runTest {
        with(harness()) {
            var shown = 0
            installUntilQuestion()
            run { showPrompt { shown++ } }
            run { showPromptAgain() }
            run { showPrompt { shown++ } }
            assertEquals(2, shown)
        }
    }

    @Test
    fun noQuestionIsShownWithoutAnInstall() = runTest {
        with(harness()) {
            var shown = 0
            findUpdate()
            run { showPromptAgain() }
            run { showPrompt { shown++ } }
            assertEquals(0, shown)
            assertEquals(InstallStep.Idle, state.install)
        }
    }

    @Test
    fun sayingNoKeepsTheUpdateOnOffer() = runTest {
        with(harness()) {
            installUntilQuestion()
            answer(InstallStatus.Cancelled)
            assertEquals(InstallStep.Idle, state.install)
            assertEquals(TEST_UPDATE, state.available)
            assertNothingLeft()
        }
    }

    @Test
    fun saysWhyAnInstallFailedAndTriesAgain() = runTest {
        with(harness()) {
            installUntilQuestion()
            answer(InstallStatus.Failed("Not enough space"))
            assertEquals("Not enough space", failure)
            assertNothingLeft()
            run { install() }
            answer(InstallStatus.Installed)
            assertNull(state.available)
            assertEquals(2, source.downloads)
        }
    }

    @Test
    fun aQuestionThatCannotBeShownIsAFailure() = runTest {
        with(harness()) {
            installUntilQuestion()
            run { showPrompt { throw SecurityException("Not allowed") } }
            assertEquals(INSTALL_FAILED, failure)
            assertNothingLeft()
        }
    }

    @Test
    fun aDownloadThatFailsReachesNobody() = runTest {
        with(harness()) {
            findUpdate()
            source.duringDownload = { throw IOException("Gone") }
            run { install() }
            assertTrue(failure.orEmpty().startsWith("The download didn’t finish."))
            assertEquals(0, inspector.archivesRead)
            assertEquals(emptyMap<Int, ByteArray>(), sessions.written)
            assertNothingLeft()
        }
    }

    @Test
    fun anApkThatIsNotGoodEnoughIsNeverInstalled() = runTest {
        with(harness()) {
            findUpdate()
            source.apk = TEST_APK.copyOf().apply { this[0]++ }
            run { install() }
            assertEquals(ApkRejection.DAMAGED.message, failure)
            source.apk = TEST_APK
            inspector.archive = GOOD_ARCHIVE.copy(signers = listOf(DEBUG_CERT))
            run { install() }
            assertEquals(ApkRejection.OTHER_SIGNER.message, failure)
            assertEquals(emptyMap<Int, ByteArray>(), sessions.written)
            assertNothingLeft()
        }
    }

    @Test
    fun androidRefusingTheSessionIsAFailure() = runTest {
        with(harness()) {
            findUpdate()
            listOf(IOException(), SecurityException(), IllegalStateException()).forEach { error ->
                sessions.onCommit = { throw error }
                run { install() }
                assertEquals(INSTALL_FAILED, failure)
                assertNothingLeft()
            }
            assertEquals(emptyList<Int>(), sessions.committed)
        }
    }

    @Test
    fun asksForThePermissionFirstAndGoesOnWithIt() = runTest {
        with(harness()) {
            sessions.allowed = false
            findUpdate()
            assertEquals(InstallStep.NeedsPermission, run { install() }.install)
            run { onForeground() }
            assertEquals(InstallStep.NeedsPermission, state.install)
            assertEquals(0, source.downloads)
            sessions.allowed = true
            run { onForeground() }
            assertEquals(1, source.downloads)
            // Coming back again doesn't start over.
            run { onForeground() }
            answer(InstallStatus.Cancelled)
            run { onForeground() }
            assertEquals(1, source.downloads)
        }
    }

    @Test
    fun goesOnWhenAndroidRestartedTheAppOverThePermission() = runTest {
        val first = harness()
        first.sessions.allowed = false
        first.findUpdate()
        first.run { install() }
        first.sessions.allowed = true
        first.nowMs += 60_000L
        with(first.restart(folder.root)) {
            run { onForeground() }
            assertEquals(1, source.downloads)
        }
    }

    @Test
    fun aTapFromLongAgoDoesNotStartAnInstall() = runTest {
        with(harness()) {
            sessions.allowed = false
            findUpdate()
            run { install() }
            sessions.allowed = true
            nowMs += AppUpdater.PERMISSION_WAIT_MS + 1
            run { onForeground() }
            assertEquals(InstallStep.Idle, state.install)
            nowMs -= AppUpdater.PERMISSION_WAIT_MS
            run { onForeground() }
            assertEquals(0, source.downloads)
        }
    }

    @Test
    fun notNowForgetsTheTap() = runTest {
        with(harness()) {
            sessions.allowed = false
            findUpdate()
            run { install() }
            run { cancel() }
            assertEquals(InstallStep.Idle, state.install)
            sessions.allowed = true
            run { onForeground() }
            assertEquals(0, source.downloads)
        }
    }

    @Test
    fun cancellingStopsTheDownload() = runTest {
        with(harness()) {
            findUpdate()
            source.duringDownload = { awaitCancellation() }
            run { install() }
            assertTrue(downloads.exists())
            run { cancel() }
            assertEquals(InstallStep.Idle, state.install)
            assertEquals(TEST_UPDATE, state.available)
            assertNothingLeft()
        }
    }

    @Test
    fun aQuestionThatIsNeverAnsweredDoesNotStayBehind() = runTest {
        val first = harness()
        first.installUntilQuestion()
        // The question may still be on screen when Android ends the app behind it.
        first.restart(folder.root).run()
        assertEquals(emptyList<Int>(), first.sessions.abandoned)
        first.nowMs += 31 * 60_000L
        assertEquals(TEST_UPDATE, first.restart(folder.root).run().available)
        assertEquals(listOf(1), first.sessions.abandoned)
    }

    @Test
    fun cancellingTakesTheQuestionBack() = runTest {
        with(harness()) {
            installUntilQuestion()
            run { cancel() }
            assertEquals(InstallStep.Idle, state.install)
            assertEquals(listOf(1), sessions.abandoned)
            // The user may still have said yes to the old question.
            answer(InstallStatus.Installed, id = 1)
            assertEquals(TEST_UPDATE, state.available)
        }
    }
}
