package com.jtn.opentaskmanager.update

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Decides where update requests may go: GitHub over HTTPS, and nowhere else. */
internal class GitHubUrls(repository: String) {
    val releases: HttpUrl = "https://$API_HOST/repos/$repository/releases?per_page=100".toHttpUrl()

    /**
     * The whole address, so there is no room for a user, a port or a query. The names mean the same
     * in a URL as they read: no dot segments and nothing encoded.
     */
    private val releaseFile =
        Regex("https://github\\.com/${Regex.escape(repository)}/releases/download/$PLAIN_NAME/$PLAIN_NAME")

    /** A release file's address as GitHub lists it. Null unless it belongs to this repository. */
    fun releaseFile(address: String): HttpUrl? = address.takeIf(releaseFile::matches)?.toHttpUrl()

    fun redirect(from: HttpUrl, location: String): HttpUrl? =
        from.resolve(location)?.takeIf { releaseFile.matches(it.toString()) || isOnGitHubsOtherHosts(it) }

    private fun isOnGitHubsOtherHosts(url: HttpUrl): Boolean =
        url.isHttps && url.port == HTTPS_PORT && url.username.isEmpty() && url.password.isEmpty() && url.host in OTHER_HOSTS

    private companion object {
        const val API_HOST = "api.github.com"

        /** github.com sends a download on to one of the last two. */
        val OTHER_HOSTS = setOf(API_HOST, "objects.githubusercontent.com", "release-assets.githubusercontent.com")
        const val HTTPS_PORT = 443
        const val PLAIN_NAME = "[A-Za-z0-9][A-Za-z0-9._-]*"
    }
}
