package com.jtn.opentaskmanager.update

import android.app.Activity

/** Everything the screens show about updates. */
data class UpdateState(
    val versionName: String,
    val versionCode: Int,
    /** Whether this build may update itself. Null until its signature has been read. */
    val supported: Boolean? = null,
    val lastCheckedMs: Long = 0L,
    /** Only for a check the user asked for. The automatic one stays silent. */
    val checking: Boolean = false,
    val checkError: String? = null,
    val available: AvailableUpdate? = null,
    val install: InstallStep = InstallStep.Idle,
)

sealed interface InstallStep {
    data object Idle : InstallStep

    /** Android doesn't let this app install updates yet. */
    data object NeedsPermission : InstallStep

    data class Downloading(val bytes: Long, val totalBytes: Long) : InstallStep {
        /** Null when the size is unknown. */
        val fraction: Float?
            get() = if (totalBytes > 0L) (bytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    }

    data object Preparing : InstallStep

    /** Waiting for the user to answer Android's install question. */
    data class Confirming(val prompt: InstallPrompt, val shown: Boolean = false) : InstallStep

    data class Failed(val message: String) : InstallStep
}

/** Android's own install question. */
fun interface InstallPrompt {
    fun show(activity: Activity)
}

interface UpdateActions {
    fun checkNow()

    fun install()

    /** Stops an install, or puts away what is left of one. */
    fun cancel()

    fun showPromptAgain()
}
