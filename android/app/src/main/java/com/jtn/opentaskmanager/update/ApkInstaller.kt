package com.jtn.opentaskmanager.update

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Android's PackageInstaller, as far as an update needs it. */
internal interface PackageSessions {
    fun canInstall(): Boolean

    fun create(size: Long): Int

    fun write(id: Int, size: Long, copy: (OutputStream) -> Unit)

    /** From here on the answers arrive at [UpdateInstallReceiver]. */
    fun commit(id: Int)

    /** Does nothing when the session is gone already. */
    fun abandon(id: Int)

    fun own(): List<OwnSession>
}

internal data class OwnSession(val id: Int, val isCommitted: Boolean)

/** Hands verified APKs to Android and clears away what earlier attempts left. */
internal class ApkInstaller(
    private val sessions: PackageSessions,
    private val store: UpdateStore,
    private val downloads: File,
    private val io: CoroutineDispatcher,
    private val now: () -> Long,
) {
    fun canInstall(): Boolean = sessions.canInstall()

    fun downloadFile(update: AvailableUpdate): File = File(downloads, "update-${update.versionCode}.apk")

    /**
     * Copies [apk] into an install session and commits it, unless the bytes that were copied are
     * not the verified ones. [onSession] gets the session's id before anything else can use it.
     */
    suspend fun install(apk: File, sha256: String, onSession: (Int) -> Unit) = withContext(io) {
        val coroutine = currentCoroutineContext()
        sessions.own().forEach { sessions.abandon(it.id) }
        val id = sessions.create(apk.length())
        var committed = false
        try {
            onSession(id)
            sessions.write(id, apk.length()) { out ->
                if (apk.copyAndHash(out, coroutine) != sha256) throw IOException("The file changed after it was verified")
            }
            coroutine.ensureActive()
            store.committedMs = now()
            sessions.commit(id)
            committed = true
            // Android has its own copy.
            apk.delete()
        } finally {
            if (!committed) sessions.abandon(id)
        }
    }

    fun abandon(id: Int) = sessions.abandon(id)

    /**
     * Abandons what a previous run of the app left behind. A committed session may belong to
     * Android's install question that is on screen right now, so it gets time to be answered. There
     * is no more than one, because a new install clears the earlier ones away.
     */
    fun abandonStaleSessions() {
        val mayBeAnswered = now() - store.committedMs in 0..ANSWER_TIME_MS
        sessions.own().filterNot { it.isCommitted && mayBeAnswered }.forEach { sessions.abandon(it.id) }
    }

    fun deleteDownloads() {
        downloads.deleteRecursively()
    }

    private companion object {
        const val ANSWER_TIME_MS = 30 * 60 * 1000L

        fun File.copyAndHash(out: OutputStream, coroutine: CoroutineContext): String {
            val digest = MessageDigest.getInstance("SHA-256")
            forEachBlock { buffer, count ->
                coroutine.ensureActive()
                digest.update(buffer, 0, count)
                out.write(buffer, 0, count)
            }
            return digest.digest().toHexString()
        }
    }
}
