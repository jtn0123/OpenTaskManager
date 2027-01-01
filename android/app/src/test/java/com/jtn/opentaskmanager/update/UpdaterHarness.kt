package com.jtn.opentaskmanager.update

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent

/** An [AppUpdater] with everything around it made of fakes, on the test's clock. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class UpdaterHarness(
    private val test: TestScope,
    folder: File,
    val store: FakeStore = FakeStore(),
    val inspector: FakeInspector = FakeInspector(),
    val sessions: FakeSessions = FakeSessions(),
    var nowMs: Long = 1_800_000_000_000L,
) {
    val source = FakeSource()
    val downloads = File(folder, "updates")
    private val io = StandardTestDispatcher(test.testScheduler)
    private val verifier = ApkVerifier(inspector, RELEASE_CERT, sdk = 36)
    private val installer = ApkInstaller(sessions, store, downloads, io, now = { nowMs })

    val updater = AppUpdater(
        app = RunningApp("0.1.0", 1, sdk = 36),
        source = source,
        verifier = verifier,
        runner = InstallRunner(source, verifier, installer, io),
        store = store,
        scope = CoroutineScope(test.backgroundScope.coroutineContext + UnconfinedTestDispatcher(test.testScheduler)),
        io = io,
        now = { nowMs },
    )

    val state: UpdateState
        get() = updater.state.value

    /** Does [action] and everything that follows from it, apart from what a fake holds back. */
    fun run(action: AppUpdater.() -> Unit = {}): UpdateState {
        updater.action()
        test.runCurrent()
        return state
    }

    /** An answer from Android about the last session. */
    fun answer(status: InstallStatus, id: Int = sessions.committed.last()): UpdateState =
        run { onInstallStatus(id, status) }

    fun findUpdate(update: AvailableUpdate = TEST_UPDATE) {
        source.result = UpdateCheckResult.Available(update)
        run { checkNow() }
    }

    /** Up to Android's question, which [prompt] stands for. */
    fun installUntilQuestion(prompt: InstallPrompt = InstallPrompt { }): UpdateState {
        findUpdate()
        run { install() }
        return answer(InstallStatus.NeedsUser(prompt))
    }

    /** The app's process ends and starts again. */
    fun restart(folder: File, inspector: FakeInspector = this.inspector) =
        UpdaterHarness(test, folder, store, inspector, sessions, nowMs)
}

internal val TEST_APK = ByteArray(10_000) { it.toByte() }
internal val TEST_UPDATE = testUpdate(TEST_APK)

internal class FakeStore(var record: UpdateRecord = UpdateRecord()) : UpdateStore {
    override var committedMs = 0L
    var loads = 0

    override fun load(): UpdateRecord = record.also { loads++ }

    override fun save(record: UpdateRecord) {
        this.record = record
    }
}

internal class FakeSource : UpdateSource {
    var result: UpdateCheckResult = UpdateCheckResult.UpToDate
    var apk: ByteArray = TEST_APK
    var checks = 0
    var downloads = 0

    /** Run in the middle of a check or download. Both may suspend. */
    var duringCheck: suspend () -> Unit = {}
    var duringDownload: suspend (onProgress: (Long, Long) -> Unit) -> Unit = {}

    override suspend fun check(installedVersionCode: Int, sdk: Int): UpdateCheckResult {
        checks++
        val result = result
        duringCheck()
        return result
    }

    override suspend fun download(update: AvailableUpdate, target: File, onProgress: (bytes: Long, total: Long) -> Unit) {
        downloads++
        target.parentFile?.mkdirs()
        target.writeBytes(apk)
        duringDownload(onProgress)
    }
}
