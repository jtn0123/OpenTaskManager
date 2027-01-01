package com.jtn.opentaskmanager.update

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubUrlsTest {
    private val urls = GitHubUrls(FakeGitHub.REPOSITORY)
    private val good = FakeGitHub.download("android-v0.2.0", "opentaskmanager-0.2.0.apk")

    @Test
    fun asksTheApiForThisRepositorysReleases() {
        assertEquals(FakeGitHub.LIST, urls.releases.toString())
    }

    @Test
    fun acceptsThisRepositorysReleaseFiles() {
        assertEquals(good, urls.releaseFile(good).toString())
    }

    @Test
    fun refusesEveryOtherReleaseFileAddress() {
        val files = "https://github.com/jtn0123/OpenTaskManager/releases/download/android-v0.2.0"
        listOf(
            good.replace("https://", "http://"),
            good.replace("github.com", "github.com.elsewhere.example"),
            good.replace("github.com", "elsewhere.example"),
            good.replace("github.com", "github.com:8443"),
            good.replace("github.com", "github.com:443"),
            good.replace("github.com", "user@github.com"),
            good.replace("github.com", "user:word@github.com"),
            good.replace("github.com", "GITHUB.com"),
            good.replace("https://github.com", "https://release-assets.githubusercontent.com"),
            good.replace("https://github.com", "https://api.github.com"),
            good.replace("jtn0123/", "someone/"),
            good.replace("OpenTaskManager/", "Other/"),
            good.replace("/releases/download/", "/raw/main/"),
            "https://github.com/jtn0123/OpenTaskManager/releases/latest/download/opentaskmanager-0.2.0.apk",
            "https://github.com/someone/Other/../../jtn0123/OpenTaskManager/releases/download/android-v0.2.0/a.apk",
            "$files/../../../../../../someone/Other/releases/download/v1/a.apk",
            "$files/../a.apk",
            "$files/./a.apk",
            "$files/%2e%2e/a.apk",
            "$files/..%2fa.apk",
            "$files/a%2Fb.apk",
            "$files/a%5Cb.apk",
            "$files/a%2Eapk",
            "$files\\a.apk",
            "$files//a.apk",
            "$files/a/b.apk",
            "$files/",
            "$good?token=1",
            "$good#part",
            " $good",
            "not an address",
            "",
        ).forEach { assertNull(it, urls.releaseFile(it)) }
    }

    @Test
    fun redirectsStayOnGitHubsHosts() {
        val from = good.toHttpUrl()
        listOf(
            "https://objects.githubusercontent.com/github-production-release-asset/1/2?X-Amz-Signature=a%2Fb",
            "https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=a%3D&sp=r",
            "https://api.github.com/repositories/1/releases?per_page=100",
            "/jtn0123/OpenTaskManager/releases/download/android-v0.2.0/opentaskmanager-0.2.0.apk",
        ).forEach { assertNotNull(it, urls.redirect(from, it)) }
        listOf(
            "http://release-assets.githubusercontent.com/1",
            "https://release-assets.githubusercontent.com:8443/1",
            "https://user@release-assets.githubusercontent.com/1",
            "https://:word@release-assets.githubusercontent.com/1",
            "https://raw.githubusercontent.com/1",
            "https://elsewhere.example/1",
            "https://192.0.2.1/1",
            "//elsewhere.example/1",
            "/someone/Other/releases/download/v1/a.apk",
            "/login",
            "ftp://github.com/1",
            "https://",
        ).forEach { assertNull(it, urls.redirect(from, it)) }
    }
}
