package com.jtn.opentaskmanager.update

import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkVerifierTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val inspector = FakeInspector()
    private val content = "an app".toByteArray()
    private val update = testUpdate(content)

    private fun verify(
        update: AvailableUpdate = this.update,
        sdk: Int = 36,
        file: File = File(folder.root, "update.apk").apply { writeBytes(content) },
    ): ApkRejection? {
        val problem = ApkVerifier(inspector, RELEASE_CERT, sdk).findProblem(file, update)
        assertEquals("Only a good file may stay", problem == null, file.exists())
        return problem
    }

    @Test
    fun acceptsANewerReleaseOfThisApp() {
        assertNull(verify())
        assertNull(verify(sdk = 29))
    }

    @Test
    fun refusesAFileThatIsNotTheOneInTheManifest() {
        assertEquals(ApkRejection.DAMAGED, verify(update.copy(sha256 = "0".repeat(64))))
        assertEquals(ApkRejection.DAMAGED, verify(update.copy(sha256 = "")))
        assertEquals(ApkRejection.DAMAGED, ApkVerifier(inspector, RELEASE_CERT, 36).findProblem(File(folder.root, "gone"), update))
        assertEquals("Android never saw the file", 0, inspector.archivesRead)
    }

    @Test
    fun refusesWhatAndroidCannotRead() {
        inspector.archive = null
        assertEquals(ApkRejection.UNREADABLE, verify())
        inspector.failure = IllegalArgumentException("Not an APK")
        assertEquals(ApkRejection.UNREADABLE, verify())
    }

    @Test
    fun refusesAnotherAppOrVersion() {
        val good = GOOD_ARCHIVE
        mapOf(
            good.copy(packageName = "com.jtn.opentaskmanager.debug") to ApkRejection.OTHER_APP,
            good.copy(packageName = "") to ApkRejection.OTHER_APP,
            good.copy(versionCode = 3) to ApkRejection.OTHER_VERSION,
            good.copy(versionCode = 2L + (1L shl 32)) to ApkRejection.OTHER_VERSION,
            good.copy(versionName = "0.3.0") to ApkRejection.OTHER_VERSION,
            good.copy(versionName = null) to ApkRejection.OTHER_VERSION,
            good.copy(minSdk = 37) to ApkRejection.NEEDS_NEWER_ANDROID,
        ).forEach { (archive, reason) ->
            inspector.archive = archive
            assertEquals(reason, verify())
        }
    }

    @Test
    fun refusesTheSameOrAnOlderVersion() {
        inspector.installed = INSTALLED.copy(versionCode = 2)
        assertEquals(ApkRejection.NOT_NEWER, verify())
        inspector.installed = INSTALLED.copy(versionCode = 3)
        assertEquals(ApkRejection.NOT_NEWER, verify())
    }

    @Test
    fun refusesEveryOtherSigner() {
        listOf(
            emptyList(),
            listOf(DEBUG_CERT),
            listOf(RELEASE_CERT, DEBUG_CERT),
            listOf(DEBUG_CERT, RELEASE_CERT),
            listOf(RELEASE_CERT, RELEASE_CERT),
            listOf(""),
        ).forEach { signers ->
            inspector.archive = GOOD_ARCHIVE.copy(signers = signers)
            assertEquals(ApkRejection.OTHER_SIGNER, verify())
        }
    }

    @Test
    fun refusesWhenTheInstalledAppIsNotARelease() {
        // Even when both are signed alike: the key has to be the pinned one.
        inspector.archive = GOOD_ARCHIVE.copy(signers = listOf(DEBUG_CERT))
        inspector.installed = INSTALLED.copy(signers = listOf(DEBUG_CERT))
        assertEquals(ApkRejection.OTHER_SIGNER, verify())
        inspector.archive = GOOD_ARCHIVE
        assertEquals(ApkRejection.OTHER_SIGNER, verify())
        inspector.installed = null
        assertEquals(ApkRejection.OTHER_SIGNER, verify())
    }

    @Test
    fun knowsAReleaseByItsCertificateAlone() {
        val verifier = ApkVerifier(inspector, RELEASE_CERT, 36)
        assertTrue(verifier.isReleaseInstalled())
        listOf(
            INSTALLED.copy(signers = listOf(DEBUG_CERT)),
            INSTALLED.copy(signers = listOf(RELEASE_CERT, DEBUG_CERT)),
            INSTALLED.copy(signers = emptyList()),
            null,
        ).forEach {
            inspector.installed = it
            assertFalse(verifier.isReleaseInstalled())
        }
        inspector.installed = INSTALLED
        inspector.failure = SecurityException()
        assertFalse(verifier.isReleaseInstalled())
    }

    @Test
    fun everyRefusalHasItsOwnReason() {
        assertEquals(ApkRejection.entries.size, ApkRejection.entries.map { it.message }.toSet().size)
    }

    @Test
    fun asksAndroid10ForTheOldSignaturesToo() {
        val certificates = PackageManager.GET_SIGNING_CERTIFICATES
        assertEquals(certificates or 0x40, AndroidApkInspector.archiveFlags(29))
        (30..37).forEach { assertEquals(certificates, AndroidApkInspector.archiveFlags(it)) }
    }
}

internal val RELEASE_CERT = "1f".repeat(32)
internal val DEBUG_CERT = "2e".repeat(32)
internal val INSTALLED = ApkMetadata("com.jtn.opentaskmanager", 1, "0.1.0", 29, listOf(RELEASE_CERT))
internal val GOOD_ARCHIVE = ApkMetadata("com.jtn.opentaskmanager", 2, "0.2.0", 29, listOf(RELEASE_CERT))

internal fun testUpdate(apk: ByteArray, code: Int = 2, version: String = "0.2.0", minSdk: Int = 29) = AvailableUpdate(
    versionCode = code,
    versionName = version,
    minSdk = minSdk,
    apkUrl = FakeGitHub.download("android-v$version", "opentaskmanager-$version.apk"),
    apkSize = apk.size.toLong(),
    sha256 = MessageDigest.getInstance("SHA-256").digest(apk).toHexString(),
    releaseNotes = "Notes",
)

internal class FakeInspector(
    var installed: ApkMetadata? = INSTALLED,
    var archive: ApkMetadata? = GOOD_ARCHIVE,
) : ApkInspector {
    var failure: RuntimeException? = null
    var archivesRead = 0

    override fun archive(apk: File): ApkMetadata? {
        archivesRead++
        failure?.let { throw it }
        return archive
    }

    override fun installed(): ApkMetadata? {
        failure?.let { throw it }
        return installed
    }
}
