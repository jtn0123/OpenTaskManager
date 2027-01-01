package com.jtn.opentaskmanager.update

import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateClientDownloadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val gitHub = FakeGitHub()
    private val address = FakeGitHub.download("android-v0.2.0", "opentaskmanager-0.2.0.apk")
    private val files = "https://release-assets.githubusercontent.com/files"
    private val content = ByteArray(200_000) { (it * 31).toByte() }
    private val target: File
        get() = File(folder.root, "updates/update.apk")

    @After
    fun tearDown() = gitHub.close()

    private fun update(size: Long = content.size.toLong(), url: String = address) =
        AvailableUpdate(2, "0.2.0", 29, url, size, SOME_SHA256, "")

    private fun body(bytes: ByteArray = content) = MockResponse.Builder().body(Buffer().write(bytes))

    private fun download(
        update: AvailableUpdate = update(),
        client: UpdateClient = gitHub.updater(),
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ) = runBlocking { client.download(update, target, onProgress) }

    private fun assertRefused(update: AvailableUpdate = update()) {
        assertThrows(IOException::class.java) { download(update) }
        assertFalse(target.exists())
    }

    @Test
    fun downloadsTheFileFromWhereGitHubKeepsIt() {
        gitHub.redirect(address, "$files/1?sig=a%2Fb")
        gitHub.answer("$files/1?sig=a%2Fb", body().build())
        download()
        assertArrayEquals(content, target.readBytes())
        assertEquals(listOf(address, "$files/1?sig=a%2Fb"), gitHub.addresses)
        gitHub.requests.forEach { request ->
            assertEquals("identity", request.headers["Accept-Encoding"])
            assertEquals(
                setOf("accept-encoding", "connection", "host", "user-agent"),
                request.headers.names().map { it.lowercase() }.toSet(),
            )
        }
    }

    @Test
    fun reportsProgressAtMostFourTimesASecond() {
        gitHub.answer(address, body().build())
        val reports = mutableListOf<Pair<Long, Long>>()
        // No time passes, so only the start and the end are worth telling.
        download(client = gitHub.updater(nanoTime = { 0L })) { bytes, total -> reports += bytes to total }
        assertEquals(listOf(0L to 200_000L, 200_000L to 200_000L), reports)

        reports.clear()
        var time = 0L
        download(client = gitHub.updater(nanoTime = { time.also { time += 250_000_000L } })) { bytes, total ->
            reports += bytes to total
        }
        assertTrue(reports.size > 3)
        assertEquals(reports.sortedBy { it.first }, reports)
    }

    @Test
    fun usesTheListedSizeWhenTheServerDoesNotSayOne() {
        gitHub.answer(address, MockResponse.Builder().chunkedBody(Buffer().write(content), 8_192).build())
        val totals = mutableSetOf<Long>()
        download { _, total -> totals += total }
        assertEquals(setOf(200_000L), totals)
        totals.clear()
        download(update(size = 0L)) { _, total -> totals += total }
        assertEquals(setOf(0L), totals)
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun refusesMoreBytesThanListed() {
        gitHub.answer(address, body().build())
        assertRefused(update(size = 199_999L))
        gitHub.answer(address, MockResponse.Builder().chunkedBody(Buffer().write(content), 8_192).build())
        assertRefused(update(size = 199_999L))
    }

    @Test
    fun refusesMoreThanAnApkMayHave() {
        gitHub.answer(address, body().setHeader("Content-Length", UpdateClient.MAX_APK_BYTES + 1).build())
        assertRefused(update(size = 0L))
        // A saved size above the limit doesn't raise it.
        assertRefused(update(size = UpdateClient.MAX_APK_BYTES * 2))
    }

    @Test
    fun leavesNothingAfterABrokenDownload() {
        gitHub.answer(address, MockResponse(code = 404))
        assertRefused()
        gitHub.answer(address, body().onResponseBody(SocketEffect.ShutdownConnection).build())
        assertRefused()
        gitHub.answer(address, body().setHeader("Content-Length", 400_000).onResponseEnd(SocketEffect.ShutdownConnection).build())
        assertRefused(update(size = 400_000L))
    }

    @Test
    fun replacesALeftoverFile() {
        target.parentFile?.mkdirs()
        target.writeBytes(ByteArray(300_000))
        gitHub.answer(address, body().build())
        download()
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun refusesAnAddressOutsideTheReleases() {
        listOf(
            "http://github.com/jtn0123/OpenTaskManager/releases/download/android-v0.2.0/a.apk",
            "https://elsewhere.example/a.apk",
            "https://github.com/someone/Other/releases/download/android-v0.2.0/a.apk",
        ).forEach { assertRefused(update(url = it)) }
        assertEquals(emptyList<String>(), gitHub.addresses)
    }

    @Test
    fun refusesRedirectsToOtherPlaces() {
        listOf(
            "http://release-assets.githubusercontent.com/1",
            "https://elsewhere.example/a.apk",
            "https://release-assets.githubusercontent.com:8443/1",
            "https://user:word@release-assets.githubusercontent.com/1",
            "/someone/Other/releases/download/android-v0.2.0/a.apk",
        ).forEach { place ->
            gitHub.redirect(address, place)
            assertRefused()
        }
        // The second stop is checked as well.
        gitHub.redirect(address, "$files/1")
        gitHub.redirect("$files/1", "https://elsewhere.example/a.apk")
        assertRefused()
        gitHub.answer(address, MockResponse(code = 302))
        assertRefused()
        assertEquals(setOf(address, "$files/1"), gitHub.addresses.toSet())
    }

    @Test
    fun takesTheWayThatIsOpenAtEachStop() {
        gitHub.redirect(address, "$files/1")
        gitHub.answer("$files/1", body().build())
        // The phone changes networks after the first answer, and the old way is gone.
        val old = gitHub.client.newBuilder().dns { host ->
            if (host == "github.com") gitHub.client.dns.lookup(host) else throw UnknownHostException(host)
        }.build()
        val ways = ArrayDeque(listOf(old, gitHub.client))
        download(client = gitHub.updater { ways.removeFirst() })
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun followsFiveRedirectsAndNoMore() {
        gitHub.redirect(address, "$files/1", code = 301)
        gitHub.redirect("$files/1", "/files/2", code = 302)
        gitHub.redirect("$files/2", "3", code = 303)
        gitHub.redirect("$files/3", "$files/4", code = 307)
        gitHub.redirect("$files/4", "$files/5", code = 308)
        gitHub.answer("$files/5", body().build())
        download()
        assertArrayEquals(content, target.readBytes())

        gitHub.redirect("$files/5", "$files/6")
        gitHub.answer("$files/6", body().build())
        assertRefused()
        assertFalse("$files/6" in gitHub.addresses)
    }

    @Test
    fun cancellingBreaksOffAStalledDownload() = runBlocking {
        // One byte a minute: the read that is waiting can't finish by itself.
        gitHub.answer(address, body().throttleBody(64_000, 1, TimeUnit.MINUTES).build())
        val started = CountDownLatch(1)
        val job = launch(Dispatchers.Default) {
            gitHub.updater(nanoTime = { System.nanoTime() * 1_000 }).download(update(), target) { bytes, _ ->
                if (bytes > 0L) started.countDown()
            }
        }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        assertTrue(target.exists())
        withTimeout(5_000) { job.cancelAndJoin() }
        assertFalse(target.exists())
    }
}
