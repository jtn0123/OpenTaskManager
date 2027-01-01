package com.jtn.opentaskmanager.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What Android reads from an APK file or from the installed app. */
internal data class ApkMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String?,
    val minSdk: Int,
    /** SHA-256 of every certificate the content is signed with. */
    val signers: List<String>,
)

/** Returns null when Android can't read the package or leaves something out. */
internal interface ApkInspector {
    fun archive(apk: File): ApkMetadata?

    fun installed(): ApkMetadata?
}

internal enum class ApkRejection(val message: String) {
    DAMAGED("The download doesn’t match the release. Try again."),
    UNREADABLE("Android couldn’t read the downloaded update."),
    OTHER_APP("The downloaded file isn’t an update for this app."),
    OTHER_VERSION("The downloaded file isn’t the version the release describes."),
    NOT_NEWER("The downloaded update isn’t newer than this app."),
    NEEDS_NEWER_ANDROID("This update needs a newer version of Android."),
    OTHER_SIGNER("The downloaded update isn’t signed by the maker of this app."),
}

/**
 * Accepts an APK only when it is the file the release describes, a newer version of this app, and
 * signed by nobody but the holder of the release key. Anything Android can't tell counts against it.
 */
internal class ApkVerifier(
    private val inspector: ApkInspector,
    private val releaseCertSha256: String,
    private val sdk: Int,
) {
    /** Whether the installed app is a release, and not a debug build or someone else's. */
    fun isReleaseInstalled(): Boolean = isSignedForRelease(read { inspector.installed() })

    /** Returns null for a good file, and deletes any other. */
    fun findProblem(apk: File, update: AvailableUpdate): ApkRejection? {
        val problem = problem(apk, update)
        if (problem != null) apk.delete()
        return problem
    }

    private fun problem(apk: File, update: AvailableUpdate): ApkRejection? {
        if (sha256(apk) != update.sha256) return ApkRejection.DAMAGED
        val archive = read { inspector.archive(apk) } ?: return ApkRejection.UNREADABLE
        val installed = read { inspector.installed() }
        return when {
            installed == null || !isSignedForRelease(installed) || !isSignedForRelease(archive) ||
                archive.signers != installed.signers -> ApkRejection.OTHER_SIGNER
            archive.packageName != installed.packageName -> ApkRejection.OTHER_APP
            archive.versionCode != update.versionCode.toLong() || archive.versionName != update.versionName ->
                ApkRejection.OTHER_VERSION
            archive.versionCode <= installed.versionCode -> ApkRejection.NOT_NEWER
            archive.minSdk > sdk -> ApkRejection.NEEDS_NEWER_ANDROID
            else -> null
        }
    }

    private fun isSignedForRelease(metadata: ApkMetadata?): Boolean =
        metadata?.signers?.singleOrNull() == releaseCertSha256

    private fun read(block: () -> ApkMetadata?): ApkMetadata? = try {
        block()
    } catch (_: RuntimeException) {
        null
    }

    private fun sha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.forEachBlock { buffer, count -> digest.update(buffer, 0, count) }
        digest.digest().toHexString()
    } catch (_: IOException) {
        null
    }
}
