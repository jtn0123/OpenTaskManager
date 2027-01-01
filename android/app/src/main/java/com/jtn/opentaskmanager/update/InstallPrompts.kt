package com.jtn.opentaskmanager.update

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Opens Android's install question from this activity, and waits until it is in front for that. */
fun ComponentActivity.showInstallPrompts(updater: AppUpdater) {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            updater.state.map { it.install }.distinctUntilChanged().collect {
                updater.showPrompt { prompt -> prompt.show(this@showInstallPrompts) }
            }
        }
    }
}
