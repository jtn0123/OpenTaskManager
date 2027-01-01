package com.jtn.opentaskmanager.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Sends the updater's GET requests. They carry nothing about the user, the phone or the Mac. */
internal class UpdateHttp(
    private val urls: GitHubUrls,
    private val client: suspend () -> OkHttpClient,
    private val io: CoroutineDispatcher,
) {
    /**
     * Follows redirects by hand, so that every stop is checked, and hands the last response to
     * [read] on [io]. Each stop asks for the [client] again, as the way to GitHub may have changed.
     * Cancelling the coroutine cancels the request at once.
     *
     * @param totalSeconds limits the whole request. 0 leaves only the time between two reads limited.
     */
    suspend fun <T> get(
        url: HttpUrl,
        headers: Map<String, String>,
        totalSeconds: Long = 0L,
        read: (Response) -> T,
    ): T {
        var target = url
        repeat(MAX_REDIRECTS + 1) {
            val client = withContext(io) { hardened(client()) }
            val request = Request.Builder().url(target).header("User-Agent", USER_AGENT)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
            val call = client.newCall(request).apply { timeout().timeout(totalSeconds, TimeUnit.SECONDS) }
            val answer = call.awaitAnswer { response ->
                if (response.code in REDIRECTS) {
                    val location = response.header("Location") ?: throw IOException("Redirect without an address")
                    Answer.Moved(urls.redirect(target, location) ?: throw IOException("Redirect to another place"))
                } else {
                    Answer.Arrived(read(response))
                }
            }
            when (answer) {
                is Answer.Moved -> target = answer.to
                is Answer.Arrived -> return answer.value
            }
        }
        throw IOException("Too many redirects")
    }

    /** Blocks a thread of [io], but not the cancellation: the second coroutine breaks off a stalled read. */
    private suspend fun <T> Call.awaitAnswer(read: (Response) -> T): T = coroutineScope {
        val watcher = launch(io, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                cancel()
            }
        }
        try {
            withContext(io) { execute().use(read) }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw error
        } finally {
            watcher.cancel()
        }
    }

    private sealed interface Answer<out T> {
        data class Moved(val to: HttpUrl) : Answer<Nothing>

        data class Arrived<T>(val value: T) : Answer<T>
    }

    companion object {
        const val USER_AGENT = "OpenTaskManager-Android"
        private const val MAX_REDIRECTS = 5
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private const val CONNECT_SECONDS = 15L
        private const val READ_SECONDS = 30L

        /** Whatever client the caller passes in, these hold. */
        private fun hardened(client: OkHttpClient): OkHttpClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .cache(null)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
