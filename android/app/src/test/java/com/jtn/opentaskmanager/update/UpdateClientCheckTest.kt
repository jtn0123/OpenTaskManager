package com.jtn.opentaskmanager.update

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okhttp3.Authenticator
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateClientCheckTest {
    private val gitHub = FakeGitHub()

    @After
    fun tearDown() = gitHub.close()

    private fun check(installed: Int = 1, sdk: Int = 36, client: UpdateClient = gitHub.updater()): UpdateCheckResult =
        runBlocking { client.check(installed, sdk) }

    private fun offered(installed: Int = 1, sdk: Int = 36): AvailableUpdate? =
        (check(installed, sdk) as? UpdateCheckResult.Available)?.update

    private fun assertFailed(reason: UpdateFailure, result: UpdateCheckResult = check()) =
        assertEquals(UpdateCheckResult.Failed(reason), result)

    @Test
    fun offersTheNewestRelease() {
        gitHub.publish(
            FakeRelease("0.9.0", 9),
            FakeRelease("0.10.0", 10, body = "## New\\n- **Updates**"),
            FakeRelease("0.2.0", 2),
        )
        assertEquals(
            AvailableUpdate(
                versionCode = 10,
                versionName = "0.10.0",
                minSdk = 29,
                apkUrl = FakeGitHub.download("android-v0.10.0", "opentaskmanager-0.10.0.apk"),
                apkSize = 1_000,
                sha256 = SOME_SHA256,
                releaseNotes = "New\n• Updates",
            ),
            offered(),
        )
        assertEquals(
            listOf(FakeGitHub.LIST, FakeGitHub.download("android-v0.10.0", "release.json")),
            gitHub.addresses,
        )
    }

    @Test
    fun ignoresMacReleasesAndOtherTags() {
        val tags = listOf(
            "v9.0.0", "9.0.0", "android-9.0.0", "android-v9.0", "android-v9.0.0.0", "android-v9.0.0-beta",
            "android-v9.0.0+1", "android-vnext", "xandroid-v9.0.0", "ANDROID-V9.0.0", "android-v-9.0.0",
            "android-v99999999999999999999.0.0", "",
        )
        gitHub.publish(*tags.map { FakeRelease("9.0.0", 90, tag = it) }.toTypedArray(), FakeRelease("0.2.0", 2))
        assertEquals("0.2.0", offered()?.versionName)
        assertEquals(2, gitHub.requests.size)
    }

    @Test
    fun neverFallsBackToTheLatestRelease() {
        gitHub.publish(FakeRelease("2.0.0", 20, tag = "v2.0.0"))
        assertEquals(UpdateCheckResult.UpToDate, check())
        gitHub.answer(FakeGitHub.LIST, MockResponse(code = 403))
        assertFailed(UpdateFailure.RATE_LIMITED)
        assertEquals(listOf(FakeGitHub.LIST, FakeGitHub.LIST), gitHub.addresses)
    }

    @Test
    fun ignoresDraftsPrereleasesAndReleasesWithoutAManifest() {
        gitHub.publish(
            FakeRelease("0.5.0", 5, draft = true),
            FakeRelease("0.4.0", 4, prerelease = true),
            FakeRelease("0.3.0", 3, manifest = null),
            FakeRelease("0.2.0", 2),
        )
        assertEquals("0.2.0", offered()?.versionName)
    }

    @Test
    fun saysNothingAboutTheUserPhoneOrMac() {
        gitHub.publish(FakeRelease("0.2.0", 2))
        gitHub.answer(
            FakeGitHub.LIST,
            MockResponse.Builder().body("[${FakeRelease("0.2.0", 2).listed()}]").setHeader("Set-Cookie", "a=b").build(),
        )
        check()
        assertEquals(2, gitHub.requests.size)
        gitHub.requests.forEach { request ->
            assertEquals("GET", request.method)
            assertEquals("OpenTaskManager-Android", request.headers["User-Agent"])
            assertEquals(
                setOf("accept", "accept-encoding", "connection", "host", "user-agent"),
                request.headers.names().map { it.lowercase() }.toSet(),
            )
        }
    }

    @Test
    fun staysStrictWhateverClientItIsGiven() {
        gitHub.redirect(FakeGitHub.LIST, "https://elsewhere.example/releases")
        val talkative = gitHub.client.newBuilder()
            .followRedirects(true)
            .authenticator(Authenticator { _, response ->
                response.request.newBuilder().header("Authorization", "Bearer secret").build()
            })
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
                override fun loadForRequest(url: HttpUrl) =
                    listOf(Cookie.Builder().name("a").value("b").domain(url.host).build())
            })
            .build()
        assertFailed(UpdateFailure.NETWORK, check(client = gitHub.updater(client = talkative)))
        gitHub.answer(FakeGitHub.LIST, MockResponse(code = 401))
        assertFailed(UpdateFailure.INVALID_RESPONSE, check(client = gitHub.updater(client = talkative)))
        assertEquals(listOf(FakeGitHub.LIST, FakeGitHub.LIST), gitHub.addresses)
        gitHub.requests.forEach {
            assertNull(it.headers["Cookie"])
            assertNull(it.headers["Authorization"])
        }
    }

    @Test
    fun readsAtMostFiveManifests() {
        val releases = (2..9).map { FakeRelease("0.$it.0", it, minSdk = 37) }
        gitHub.publish(*releases.toTypedArray())
        assertEquals(UpdateCheckResult.UpToDate, check(sdk = 36))
        assertEquals(1 + 5, gitHub.requests.size)
        assertEquals(releases.reversed().take(5).map { it.manifestUrl }, gitHub.addresses.drop(1))
    }

    @Test
    fun offersAnOlderReleaseToAnOlderPhone() {
        gitHub.publish(FakeRelease("0.4.0", 4, minSdk = 33), FakeRelease("0.3.0", 3, minSdk = 30), FakeRelease("0.2.0", 2))
        assertEquals("0.4.0", offered(sdk = 33)?.versionName)
        assertEquals("0.3.0", offered(sdk = 32)?.versionName)
        assertEquals("0.2.0", offered(sdk = 29)?.versionName)
    }

    @Test
    fun isUpToDateOnTheSameOrANewerVersion() {
        gitHub.publish(FakeRelease("0.4.0", 4), FakeRelease("0.3.0", 3, manifest = "broken"))
        assertEquals(UpdateCheckResult.UpToDate, check(installed = 4))
        assertEquals(UpdateCheckResult.UpToDate, check(installed = 5))
        // The broken manifest of an even older release was not worth a request.
        assertEquals(4, gitHub.requests.size)
    }

    @Test
    fun refusesAManifestThatIsNotForItsTag() {
        gitHub.publish(FakeRelease("0.4.0", 4, manifest = manifestJson("0.5.0", 5, apk = "opentaskmanager-0.4.0.apk")))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
        gitHub.publish(FakeRelease("0.4.0", 4, manifest = manifestJson("v0.4.0", 4, apk = "opentaskmanager-0.4.0.apk")))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    @Test
    fun refusesAReleaseWithoutTheApkItNames() {
        gitHub.publish(FakeRelease("0.4.0", 4, listsApk = false))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
        gitHub.publish(FakeRelease("0.4.0", 4, manifest = manifestJson("0.4.0", 4, apk = "opentaskmanager-0.3.0.apk")))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    @Test
    fun skipsABrokenReleaseWhenAnOlderOneIsNewEnough() {
        gitHub.publish(FakeRelease("0.4.0", 4, listsApk = false), FakeRelease("0.3.0", 3))
        assertEquals("0.3.0", offered()?.versionName)
        assertFailed(UpdateFailure.INVALID_RESPONSE, check(installed = 3))
    }

    @Test
    fun refusesIncompleteOrWronglyTypedManifests() {
        val good = manifestJson("0.4.0", 4)
        listOf(
            "", "null", "[]", "[$good]", "\"text\"", "{}", good.dropLast(1),
            good.replace("\"versionCode\":4,", ""),
            good.replace("\"versionCode\":4", "\"versionCode\":4.5"),
            good.replace("\"versionCode\":4", "\"versionCode\":null"),
            good.replace("\"versionCode\":4", "\"versionCode\":99999999999"),
            good.replace("\"versionCode\":4", "\"versionCode\":0"),
            good.replace("\"versionCode\":4", "\"versionCode\":-4"),
            good.replace("\"versionName\":\"0.4.0\"", "\"versionName\":4"),
            good.replace("\"minSdk\":29", "\"minSdk\":0"),
            good.replace("\"minSdk\":29,", ""),
            good.replace(SOME_SHA256, SOME_SHA256.drop(1)),
            good.replace(SOME_SHA256, SOME_SHA256.uppercase()),
            good.replace(SOME_SHA256, "g".repeat(64)),
            good.replace("\"sha256\":\"$SOME_SHA256\"", "\"sha256\":null"),
        ).forEach { manifest ->
            gitHub.publish(FakeRelease("0.4.0", 4, manifest = manifest))
            assertEquals(manifest, UpdateCheckResult.Failed(UpdateFailure.INVALID_RESPONSE), check())
        }
        // The asset exists, but it is no APK.
        gitHub.publish(FakeRelease("0.4.0", 4, apk = "opentaskmanager-0.4.0.zip"))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    @Test
    fun readsAManifestWithoutNotesAndWithUnknownKeys() {
        val manifest = manifestJson("0.4.0", 4).replace("\"notes\":\"From the manifest\"", "\"later\":[{\"a\":1}]")
        gitHub.publish(FakeRelease("0.4.0", 4, manifest = manifest))
        assertEquals("", offered()?.releaseNotes)
    }

    @Test
    fun prefersTheReleaseTextToTheManifestsNotes() {
        gitHub.publish(FakeRelease("0.4.0", 4, body = "From the [release](https://elsewhere.example)"))
        assertEquals("From the release", offered()?.releaseNotes)
        gitHub.publish(FakeRelease("0.4.0", 4, body = " \\n"))
        assertEquals("From the manifest", offered()?.releaseNotes)
    }

    @Test
    fun refusesAssetsThatAreNotThisRepositorysReleaseFiles() {
        listOf(
            "http://github.com/jtn0123/OpenTaskManager/releases/download/android-v0.4.0/release.json",
            "https://elsewhere.example/release.json",
            "https://github.com/someone/Other/releases/download/android-v0.4.0/release.json",
            "https://github.com/jtn0123/OpenTaskManager/releases/download/../../../../someone/release.json",
        ).forEach { url ->
            gitHub.publish(FakeRelease("0.4.0", 4, manifestUrl = url))
            assertFailed(UpdateFailure.INVALID_RESPONSE)
            gitHub.publish(FakeRelease("0.4.0", 4, apkUrl = url))
            assertFailed(UpdateFailure.INVALID_RESPONSE)
        }
        assertTrue(gitHub.addresses.none { "elsewhere" in it || "someone" in it })
    }

    @Test
    fun saysWhyTheListCouldNotBeRead() {
        mapOf(
            403 to UpdateFailure.RATE_LIMITED,
            429 to UpdateFailure.RATE_LIMITED,
            404 to UpdateFailure.NOT_FOUND,
            500 to UpdateFailure.INVALID_RESPONSE,
            304 to UpdateFailure.INVALID_RESPONSE,
        ).forEach { (code, reason) ->
            gitHub.answer(FakeGitHub.LIST, MockResponse(code = code))
            assertFailed(reason)
        }
        listOf("", "{}", "{\"message\":\"Moved\"}", "[1]", "[{\"tag_name\":\"android-v1.0.0\"}]", "[{]").forEach { body ->
            gitHub.answer(FakeGitHub.LIST, body)
            assertFailed(UpdateFailure.INVALID_RESPONSE)
        }
        gitHub.answer(FakeGitHub.LIST, MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build())
        assertFailed(UpdateFailure.NETWORK)
    }

    @Test
    fun saysWhyAManifestCouldNotBeRead() {
        val release = FakeRelease("0.4.0", 4)
        gitHub.publish(release)
        gitHub.answer(release.manifestUrl, MockResponse(code = 429))
        assertFailed(UpdateFailure.RATE_LIMITED)
        gitHub.answer(release.manifestUrl, MockResponse(code = 404))
        assertFailed(UpdateFailure.NOT_FOUND)
    }

    @Test
    fun limitsTheSizeOfTheList() {
        val release = "[${FakeRelease("0.4.0", 4).listed()}]"
        gitHub.publish(FakeRelease("0.4.0", 4))
        gitHub.answer(FakeGitHub.LIST, release.padEnd(UpdateClient.MAX_LIST_BYTES.toInt()))
        assertEquals("0.4.0", offered()?.versionName)
        assertTooLarge(FakeGitHub.LIST, release.padEnd(UpdateClient.MAX_LIST_BYTES.toInt() + 1))
    }

    @Test
    fun limitsTheSizeOfAManifest() {
        val release = FakeRelease("0.4.0", 4)
        val manifest = manifestJson("0.4.0", 4)
        gitHub.publish(release.copy(manifest = manifest.padEnd(UpdateClient.MAX_MANIFEST_BYTES.toInt())))
        assertEquals("0.4.0", offered()?.versionName)
        assertTooLarge(release.manifestUrl, manifest.padEnd(UpdateClient.MAX_MANIFEST_BYTES.toInt() + 1))
        gitHub.publish(release.copy(manifestSize = UpdateClient.MAX_MANIFEST_BYTES + 1))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    private fun assertTooLarge(address: String, body: String) {
        gitHub.answer(address, body)
        assertFailed(UpdateFailure.INVALID_RESPONSE)
        // Without a Content-Length it has to be noticed while reading.
        gitHub.answer(address, MockResponse.Builder().chunkedBody(body, 8_192).build())
        assertFailed(UpdateFailure.INVALID_RESPONSE)
        // And a small zipped answer must not unfold into a large one.
        val zipped = Buffer().also { out -> okio.GzipSink(out).use { it.write(Buffer().writeUtf8(body), body.length.toLong()) } }
        gitHub.answer(address, MockResponse.Builder().body(zipped).setHeader("Content-Encoding", "gzip").build())
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    @Test
    fun limitsTheSizeOfAnApkBeforeOfferingIt() {
        gitHub.publish(FakeRelease("0.4.0", 4, apkSize = UpdateClient.MAX_APK_BYTES))
        assertEquals("0.4.0", offered()?.versionName)
        gitHub.publish(FakeRelease("0.4.0", 4, apkSize = UpdateClient.MAX_APK_BYTES + 1))
        assertFailed(UpdateFailure.INVALID_RESPONSE)
    }

    @Test
    fun cancellingBreaksOffAStalledCheck() = runBlocking {
        gitHub.answer(FakeGitHub.LIST, MockResponse.Builder().body("[]").headersDelay(1, TimeUnit.MINUTES).build())
        val check = async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { gitHub.updater().check(1, 36) }
        while (gitHub.requests.isEmpty()) Thread.sleep(5)
        withTimeout(5_000) { check.cancelAndJoin() }
    }
}
