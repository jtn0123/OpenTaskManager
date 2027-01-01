package com.jtn.opentaskmanager.update

import android.content.Context
import android.os.Build
import com.jtn.opentaskmanager.BuildConfig
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/**
 * Puts the real parts together. The app keeps one updater for as long as it runs. [aroundTunnel]
 * sends a request around the app's own tunnel, which leads home and may start or close before a
 * download ends. When it gives null, requests go the usual way.
 */
fun createAppUpdater(
    context: Context,
    aroundTunnel: suspend () -> ((OkHttpClient.Builder) -> OkHttpClient.Builder)?,
): AppUpdater {
    val app = RunningApp(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)
    // Made on first use, and apart from the client for the Mac: no shared connections, trust or keys.
    val client by lazy { OkHttpClient() }
    val source = UpdateClient(
        BuildConfig.UPDATE_REPOSITORY,
        client = { aroundTunnel()?.invoke(client.newBuilder())?.build() ?: client },
    )
    val verifier = ApkVerifier(AndroidApkInspector(context), BuildConfig.RELEASE_CERT_SHA256, app.sdk)
    val store = PreferencesUpdateStore(context)
    val installer = ApkInstaller(
        sessions = AndroidPackageSessions(context),
        store = store,
        downloads = File(context.cacheDir, "updates"),
        io = Dispatchers.IO,
        now = System::currentTimeMillis,
    )
    return AppUpdater(
        app = app,
        source = source,
        verifier = verifier,
        runner = InstallRunner(source, verifier, installer, Dispatchers.IO),
        store = store,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        io = Dispatchers.IO,
        now = System::currentTimeMillis,
    )
}
