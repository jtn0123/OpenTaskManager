package com.jtn.opentaskmanager.update

import com.jtn.opentaskmanager.update.UpdateRecord.Companion.DAY_MS
import com.jtn.opentaskmanager.update.UpdateRecord.Companion.HOUR_MS
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdaterCheckTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.harness(
        store: FakeStore = FakeStore(),
        inspector: FakeInspector = FakeInspector(),
    ) = UpdaterHarness(this, folder.root, store, inspector)

    private fun failed(reason: UpdateFailure) = UpdateCheckResult.Failed(reason)

    @Test
    fun aBuildThatIsNotAReleaseDoesNothing() = runTest {
        listOf(
            INSTALLED.copy(signers = listOf(DEBUG_CERT)),
            INSTALLED.copy(signers = listOf(RELEASE_CERT, DEBUG_CERT)),
            null,
        ).forEach { installed ->
            val store = FakeStore(UpdateRecord(available = TEST_UPDATE, waitingForPermissionMs = 1_800_000_000_000L))
            with(harness(store, FakeInspector(installed = installed))) {
                run { onForeground() }
                run { checkNow() }
                run { install() }
                run { cancel() }
                assertEquals(UpdateState("0.1.0", 1, supported = false), state)
                assertEquals(0, source.checks + source.downloads + store.loads)
            }
        }
    }

    @Test
    fun doesNotSayWhetherItWorksUntilItKnows() = runTest {
        val harness = harness()
        assertNull(harness.state.supported)
        assertEquals(true, harness.run().supported)
    }

    @Test
    fun checksQuietlyOnceADay() = runTest {
        with(harness()) {
            run { onForeground() }
            assertEquals(1, source.checks)
            assertEquals(nowMs, state.lastCheckedMs)
            run { onForeground() }
            nowMs += DAY_MS - 1
            run { onForeground() }
            assertEquals(1, source.checks)
            nowMs += 1
            run { onForeground() }
            assertEquals(2, source.checks)
        }
    }

    @Test
    fun remembersTheLastCheckAfterARestart() = runTest {
        val first = harness()
        first.run { onForeground() }
        first.nowMs += HOUR_MS
        with(first.restart(folder.root)) {
            run { onForeground() }
            assertEquals(0, source.checks)
            assertEquals(nowMs - HOUR_MS, state.lastCheckedMs)
            nowMs += DAY_MS
            run { onForeground() }
            assertEquals(1, source.checks)
        }
    }

    @Test
    fun triesAgainSoonerAfterAFailureAndSaysNothing() = runTest {
        with(harness()) {
            source.result = failed(UpdateFailure.NETWORK)
            run { onForeground() }
            assertEquals(UpdateState("0.1.0", 1, supported = true), state)
            nowMs += HOUR_MS - 1
            run { onForeground() }
            assertEquals(1, source.checks)
            nowMs += 1
            source.result = failed(UpdateFailure.RATE_LIMITED)
            run { onForeground() }
            assertEquals(2, source.checks)
            nowMs += DAY_MS - 1
            run { onForeground() }
            assertEquals(2, source.checks)
            nowMs += 1
            run { onForeground() }
            assertEquals(3, source.checks)
            assertNull(state.checkError)
        }
    }

    @Test
    fun checksAgainWhenTheClockWasSetBack() = runTest {
        with(harness()) {
            run { onForeground() }
            nowMs -= 30 * DAY_MS
            run { onForeground() }
            assertEquals(2, source.checks)
            run { onForeground() }
            assertEquals(2, source.checks)
        }
    }

    @Test
    fun aManualCheckNeverWaitsAndReportsItsResult() = runTest {
        with(harness()) {
            run { checkNow() }
            run { checkNow() }
            assertEquals(2, source.checks)
            UpdateFailure.entries.forEach { reason ->
                source.result = failed(reason)
                assertEquals(reason.message, run { checkNow() }.checkError)
            }
            assertEquals(nowMs, state.lastCheckedMs)
            source.result = UpdateCheckResult.Available(TEST_UPDATE)
            run { checkNow() }
            assertNull(state.checkError)
            assertEquals(TEST_UPDATE, state.available)
            assertFalse(state.checking)
        }
    }

    @Test
    fun onlyAManualCheckShowsThatItIsRunning() = runTest {
        with(harness()) {
            source.duringCheck = { awaitCancellation() }
            assertFalse(run { onForeground() }.checking)
            assertTrue(run { checkNow() }.checking)
        }
    }

    @Test
    fun aManualCheckReplacesTheQuietOneAndItsLateResultIsDropped() = runTest {
        with(harness()) {
            source.result = UpdateCheckResult.Available(TEST_UPDATE)
            source.duringCheck = { awaitCancellation() }
            run { onForeground() }
            source.result = failed(UpdateFailure.NETWORK)
            source.duringCheck = {}
            run { checkNow() }
            assertEquals(2, source.checks)
            assertNull(state.available)
            assertEquals(UpdateFailure.NETWORK.message, state.checkError)
        }
    }

    @Test
    fun anotherReturnToTheAppLeavesARunningCheckAlone() = runTest {
        with(harness()) {
            source.duringCheck = { awaitCancellation() }
            run { onForeground() }
            run { onForeground() }
            assertEquals(1, source.checks)
        }
    }

    @Test
    fun keepsAnUpdateItFoundUntilGitHubSaysOtherwise() = runTest {
        val first = harness()
        first.findUpdate()
        with(first.restart(folder.root)) {
            assertEquals(TEST_UPDATE, run().available)
            source.result = failed(UpdateFailure.NETWORK)
            assertEquals(TEST_UPDATE, run { checkNow() }.available)
            source.result = UpdateCheckResult.UpToDate
            assertNull(run { checkNow() }.available)
            assertNull(store.record.available)
        }
    }

    @Test
    fun forgetsASavedUpdateThatIsInstalledOrDoesNotRunHere() = runTest {
        listOf(
            TEST_UPDATE.copy(versionCode = 1),
            TEST_UPDATE.copy(versionCode = 0),
            TEST_UPDATE.copy(minSdk = 37),
        ).forEach { saved ->
            val store = FakeStore(UpdateRecord(available = saved, waitingForPermissionMs = 1_800_000_000_000L))
            with(harness(store)) {
                assertNull(run { onForeground() }.available)
                assertEquals(0, source.downloads)
                assertEquals(1, source.checks)
            }
        }
    }

    @Test
    fun clearsLeftoversWhenTheAppStarts() = runTest {
        val leftover = File(folder.newFolder("updates"), "update-2.apk").apply { writeText("half") }
        with(harness()) {
            sessions.open += OwnSession(5, isCommitted = false)
            run()
            assertFalse(leftover.exists())
            assertEquals(listOf(5), sessions.abandoned)
        }
    }
}
