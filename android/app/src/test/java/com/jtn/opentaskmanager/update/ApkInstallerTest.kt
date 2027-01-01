package com.jtn.opentaskmanager.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkInstallerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val sessions = FakeSessions()
    private val store = FakeStore()
    private val content = ByteArray(100_000) { it.toByte() }
    private val update = testUpdate(content)
    private lateinit var installer: ApkInstaller
    private lateinit var apk: File

    @Before
    fun setUp() {
        installer = ApkInstaller(sessions, store, File(folder.root, "updates"), Dispatchers.Unconfined, now = { NOW })
        apk = installer.downloadFile(update).apply {
            parentFile?.mkdirs()
            writeBytes(content)
        }
    }

    @Test
    fun commitsExactlyTheVerifiedBytes() = runTest {
        var announced = 0
        sessions.onCommit = { assertEquals("Known before Android asks", NOW, store.committedMs) }
        installer.install(apk, update.sha256) { announced = it }
        assertEquals(listOf(announced), sessions.committed)
        assertArrayEquals(content, sessions.written[announced])
        assertEquals(emptyList<Int>(), sessions.abandoned)
    }

    @Test
    fun neverCommitsAFileThatChangedAfterItWasVerified() = runTest {
        apk.writeBytes(content.copyOf().apply { this[50_000]++ })
        assertFails<IOException> { installer.install(apk, update.sha256) {} }
        apk.writeBytes(content.copyOf(99_999))
        assertFails<IOException> { installer.install(apk, update.sha256) {} }
        assertEquals(emptyList<Int>(), sessions.committed)
        assertEquals(listOf(1, 2), sessions.abandoned)
    }

    @Test
    fun abandonsTheSessionWhenAndroidRefusesIt() = runTest {
        sessions.onCommit = { throw SecurityException("No") }
        assertFails<SecurityException> { installer.install(apk, update.sha256) {} }
        sessions.onWrite = { throw IOException("Disk full") }
        assertFails<IOException> { installer.install(apk, update.sha256) {} }
        assertEquals(listOf(1, 2), sessions.abandoned)
    }

    @Test
    fun neverCommitsAfterCancelling() = runTest {
        val job = Job()
        sessions.onWrite = job::cancel
        assertFails<CancellationException> {
            withContext(job) { installer.install(apk, update.sha256) {} }
        }
        assertEquals(emptyList<Int>(), sessions.committed)
        assertEquals(listOf(1), sessions.abandoned)
    }

    @Test
    fun clearsEarlierSessionsBeforeANewOne() = runTest {
        sessions.open += listOf(OwnSession(70, false), OwnSession(71, true))
        installer.install(apk, update.sha256) {}
        assertEquals(listOf(70, 71), sessions.abandoned)
    }

    @Test
    fun leavesTheQuestionOnScreenAloneWhenTheAppRestarts() {
        listOf(NOW, NOW - 29 * 60_000L).forEach { committedMs ->
            sessions.open += listOf(OwnSession(1, isCommitted = true), OwnSession(2, isCommitted = false))
            store.committedMs = committedMs
            installer.abandonStaleSessions()
            assertEquals(listOf(2), sessions.abandoned)
            sessions.abandoned.clear()
        }
    }

    @Test
    fun clearsAQuestionThatNobodyAnswered() {
        // Long ago, unknown, or in the future because the clock was set back.
        listOf(NOW - 31 * 60_000L, 0L, NOW + 60_000L).forEach { committedMs ->
            sessions.open += OwnSession(1, isCommitted = true)
            store.committedMs = committedMs
            installer.abandonStaleSessions()
            assertEquals(listOf(1), sessions.abandoned)
            sessions.abandoned.clear()
        }
    }

    @Test
    fun deletesAllDownloads() {
        File(apk.parentFile, "older.apk").writeText("x")
        installer.deleteDownloads()
        assertFalse(apk.exists())
        assertTrue(folder.root.list().orEmpty().isEmpty())
        installer.deleteDownloads()
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}

internal suspend inline fun <reified T : Throwable> assertFails(crossinline block: suspend () -> Unit) {
    val failure = runCatching { block() }.exceptionOrNull()
    assertThrows(T::class.java) { failure?.let { throw it } }
}

/** Remembers what was asked of Android. */
internal class FakeSessions : PackageSessions {
    var allowed = true
    var onWrite: () -> Unit = {}
    var onCommit: (Int) -> Unit = {}

    /** What Android still holds. */
    val open = mutableListOf<OwnSession>()
    val written = mutableMapOf<Int, ByteArray>()
    val committed: MutableList<Int> = CopyOnWriteArrayList()
    val abandoned = mutableListOf<Int>()
    var created = 0

    override fun canInstall(): Boolean = allowed

    override fun create(size: Long): Int {
        open += OwnSession(++created, isCommitted = false)
        return created
    }

    override fun write(id: Int, size: Long, copy: (OutputStream) -> Unit) {
        onWrite()
        written[id] = ByteArrayOutputStream().also(copy).toByteArray()
    }

    override fun commit(id: Int) {
        onCommit(id)
        committed += id
        open.replaceAll { if (it.id == id) it.copy(isCommitted = true) else it }
    }

    override fun abandon(id: Int) {
        abandoned += id
        open.removeAll { it.id == id }
    }

    override fun own(): List<OwnSession> = open.toList()
}
