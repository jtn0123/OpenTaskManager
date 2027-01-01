package com.jtn.opentaskmanager.update

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The version that is running, and the Android version it runs on. */
internal data class RunningApp(val versionName: String, val versionCode: Int, val sdk: Int)

/**
 * Checks for and installs updates, one thing at a time. It lives as long as the app does, so a
 * download goes on when the screen that started it is gone.
 *
 * It belongs to the main thread, which [scope] runs on. Blocking work goes to [io].
 */
class AppUpdater internal constructor(
    private val app: RunningApp,
    private val source: UpdateSource,
    private val verifier: ApkVerifier,
    private val runner: InstallRunner,
    private val store: UpdateStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val now: () -> Long,
) : UpdateActions {
    private val _state = MutableStateFlow(UpdateState(app.versionName, app.versionCode))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var record = UpdateRecord()

    /** Held while a check or an install runs, so the next one waits for the clean-up of a cancelled one. */
    private val slot = Mutex()
    private var checkJob: Job? = null
    private var installJob: Job? = null
    private val isInstalling: Boolean
        get() = installJob?.isActive == true

    private val setUp: Job = scope.launch {
        val supported = withContext(io) { verifier.isReleaseInstalled() }
        if (supported) {
            val saved = withContext(io) {
                runner.cleanUp()
                store.load()
            }
            // The saved update may be the one that is running by now.
            record = saved.offering(saved.available?.takeIf { it.versionCode > app.versionCode && it.minSdk <= app.sdk })
        }
        _state.update {
            it.copy(supported = supported, lastCheckedMs = record.checkedMs, available = record.available)
        }
    }

    /** A build that isn't signed as a release gets no further than this. */
    private fun whenSupported(action: suspend () -> Unit) {
        scope.launch {
            setUp.join()
            if (_state.value.supported == true) action()
        }
    }

    /** Goes on with an install that waited for the permission, or checks if it is time to. */
    fun onForeground() = whenSupported {
        if (!isInstalling && !resumeInstall() && checkJob?.isActive != true && record.isCheckDue(now())) {
            startCheck(manual = false)
        }
    }

    override fun checkNow() = whenSupported { if (!isInstalling) startCheck(manual = true) }

    override fun install() = whenSupported { startInstall() }

    override fun cancel() {
        if (isInstalling) {
            installJob?.cancel()
        } else {
            stopWaitingForPermission()
        }
    }

    private fun startCheck(manual: Boolean) {
        checkJob?.cancel()
        checkJob = scope.launch { slot.withLock { check(manual) } }
    }

    private suspend fun check(manual: Boolean) {
        if (manual) _state.update { it.copy(checking = true, checkError = null) }
        try {
            val result = source.check(app.versionCode, app.sdk)
            save(record.after(result, now()))
            _state.update { old ->
                old.copy(
                    lastCheckedMs = record.checkedMs,
                    available = record.available,
                    checkError = (result as? UpdateCheckResult.Failed)?.reason?.message?.takeIf { manual },
                    install = if (record.available == old.available) old.install else InstallStep.Idle,
                )
            }
        } finally {
            if (manual) _state.update { it.copy(checking = false) }
        }
    }

    private fun startInstall() {
        val update = record.available
        if (update == null || isInstalling) return
        checkJob?.cancel()
        installJob = scope.launch { slot.withLock { install(update) } }
    }

    private suspend fun install(update: AvailableUpdate) {
        if (!runner.isAllowed()) {
            save(record.copy(waitingForPermissionMs = now()))
            showStep(InstallStep.NeedsPermission)
            return
        }
        save(record.copy(waitingForPermissionMs = 0L))
        _state.update { it.copy(checkError = null) }
        var last: InstallStep = InstallStep.Idle
        try {
            when (val result = runner.run(update, ::showStep)) {
                InstallStatus.Installed -> {
                    save(record.offering(null))
                    _state.update { it.copy(available = null) }
                }
                is InstallStatus.Failed -> last = InstallStep.Failed(result.message)
                else -> Unit
            }
        } finally {
            showStep(last)
        }
    }

    private fun showStep(step: InstallStep) = _state.update { it.copy(install = step) }

    /**
     * Returns true when the install goes on. The time of the tap is saved because Android 11
     * restarts the app when its permission changes.
     */
    private suspend fun resumeInstall(): Boolean {
        if (record.waitingForPermissionMs == 0L) return false
        val allowed = runner.isAllowed()
        when {
            isInstalling -> Unit
            now() - record.waitingForPermissionMs !in 0..PERMISSION_WAIT_MS -> stopWaitingForPermission()
            allowed -> startInstall()
            else -> showStep(InstallStep.NeedsPermission)
        }
        return isInstalling
    }

    private fun stopWaitingForPermission() {
        save(record.copy(waitingForPermissionMs = 0L))
        showStep(InstallStep.Idle)
    }

    private fun save(changed: UpdateRecord) {
        if (changed == record) return
        record = changed
        store.save(changed)
    }

    internal fun onInstallStatus(sessionId: Int, status: InstallStatus) = runner.onAnswer(sessionId, status)

    /** Puts Android's install question on screen, once. Call this only while the app is in front. */
    internal fun showPrompt(show: (InstallPrompt) -> Unit) {
        val step = _state.value.install as? InstallStep.Confirming ?: return
        if (step.shown) return
        showStep(step.copy(shown = true))
        try {
            show(step.prompt)
        } catch (_: RuntimeException) {
            runner.onPromptFailed()
        }
    }

    override fun showPromptAgain() {
        (_state.value.install as? InstallStep.Confirming)?.let { showStep(it.copy(shown = false)) }
    }

    internal companion object {
        const val PERMISSION_WAIT_MS = 10 * 60 * 1000L
    }
}
