package com.jtn.opentaskmanager.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer

internal interface UpdateSource {
    suspend fun check(installedVersionCode: Int, sdk: Int): UpdateCheckResult

    /** Leaves no file behind when it fails or is cancelled. */
    suspend fun download(update: AvailableUpdate, target: File, onProgress: (bytes: Long, total: Long) -> Unit)
}

/**
 * Finds and downloads updates from the GitHub releases of [repository].
 *
 * @param client may be bound to a network. It must be the updater's own, never the one for the Mac.
 */
internal class UpdateClient(
    repository: String,
    client: suspend () -> OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val nanoTime: () -> Long = System::nanoTime,
) : UpdateSource {
    private val urls = GitHubUrls(repository)
    private val http = UpdateHttp(urls, client, io)

    override suspend fun check(installedVersionCode: Int, sdk: Int): UpdateCheckResult =
        withContext(io) { findUpdate(installedVersionCode, sdk) }

    private suspend fun findUpdate(installedVersionCode: Int, sdk: Int): UpdateCheckResult {
        val list = when (val fetched = fetch(urls.releases, "application/vnd.github+json", MAX_LIST_BYTES)) {
            is Fetched.Failed -> return UpdateCheckResult.Failed(fetched.reason)
            is Fetched.Text -> fetched.text
        }
        val releases = decode<List<GitHubRelease>>(list)
            ?: return UpdateCheckResult.Failed(UpdateFailure.INVALID_RESPONSE)
        var failure: UpdateFailure? = null
        for (release in androidReleases(releases).take(MAX_MANIFESTS)) {
            when (val candidate = read(release, installedVersionCode, sdk)) {
                is Candidate.Offer -> return UpdateCheckResult.Available(candidate.update)
                // What follows is older still, so its manifests are not worth a request.
                Candidate.NotNewer -> break
                Candidate.NeedsNewerAndroid -> Unit
                is Candidate.Broken -> failure = failure ?: candidate.reason
            }
        }
        return failure?.let(UpdateCheckResult::Failed) ?: UpdateCheckResult.UpToDate
    }

    private suspend fun read(release: AndroidRelease, installedVersionCode: Int, sdk: Int): Candidate {
        val address = urls.releaseFile(release.manifest.downloadUrl)
        if (address == null || release.manifest.size > MAX_MANIFEST_BYTES) return INVALID
        val text = when (val fetched = fetch(address, "application/json", MAX_MANIFEST_BYTES)) {
            is Fetched.Failed -> return Candidate.Broken(fetched.reason)
            is Fetched.Text -> fetched.text
        }
        val manifest = decode<ReleaseManifest>(text)?.takeIf { it.isValidFor(release) } ?: return INVALID
        if (manifest.versionCode <= installedVersionCode) return Candidate.NotNewer
        if (manifest.minSdk > sdk) return Candidate.NeedsNewerAndroid
        val apk = release.release.assets.firstOrNull { it.name == manifest.apk } ?: return INVALID
        if (urls.releaseFile(apk.downloadUrl) == null || apk.size !in 0..MAX_APK_BYTES) return INVALID
        return Candidate.Offer(
            AvailableUpdate(
                versionCode = manifest.versionCode,
                versionName = manifest.versionName,
                minSdk = manifest.minSdk,
                apkUrl = apk.downloadUrl,
                apkSize = apk.size,
                sha256 = manifest.sha256,
                releaseNotes = sanitizeReleaseNotes(release.release.body?.takeIf(String::isNotBlank) ?: manifest.notes),
            ),
        )
    }

    private fun ReleaseManifest.isValidFor(release: AndroidRelease): Boolean =
        versionName == release.versionName && versionCode > 0 && minSdk > 0 &&
            apk.endsWith(".apk") && SHA256.matches(sha256)

    private suspend fun fetch(url: HttpUrl, accept: String, maxBytes: Long): Fetched = try {
        http.get(url, mapOf("Accept" to accept), CHECK_SECONDS) { response ->
            when {
                response.isSuccessful ->
                    response.body.textUpTo(maxBytes)?.let(Fetched::Text) ?: Fetched.Failed(UpdateFailure.INVALID_RESPONSE)
                response.code in RATE_LIMITED -> Fetched.Failed(UpdateFailure.RATE_LIMITED)
                response.code == NOT_FOUND -> Fetched.Failed(UpdateFailure.NOT_FOUND)
                else -> Fetched.Failed(UpdateFailure.INVALID_RESPONSE)
            }
        }
    } catch (_: IOException) {
        Fetched.Failed(UpdateFailure.NETWORK)
    }

    override suspend fun download(
        update: AvailableUpdate,
        target: File,
        onProgress: (bytes: Long, total: Long) -> Unit,
    ) {
        val url = urls.releaseFile(update.apkUrl) ?: throw IOException("Not a release download")
        var complete = false
        try {
            // Unzipping on the way would hide the size, and an APK doesn't get smaller.
            http.get(url, mapOf("Accept-Encoding" to "identity")) { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                save(response, update.apkSize, target, onProgress)
            }
            complete = true
        } finally {
            if (!complete) withContext(NonCancellable + io) { target.delete() }
        }
    }

    private fun save(response: Response, listedSize: Long, target: File, onProgress: (Long, Long) -> Unit) {
        val limit = if (listedSize in 1..MAX_APK_BYTES) listedSize else MAX_APK_BYTES
        val length = response.body.contentLength()
        if (length > limit) throw IOException("The download is too large")
        val total = maxOf(length, listedSize, 0L)
        val buffer = ByteArray(BUFFER_BYTES)
        var written = 0L
        var reportedAt = nanoTime()
        onProgress(0L, total)
        target.parentFile?.mkdirs()
        target.outputStream().use { out ->
            val input = response.body.byteStream()
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                written += count
                if (written > limit) throw IOException("The download is too large")
                out.write(buffer, 0, count)
                if (nanoTime() - reportedAt >= PROGRESS_NANOS) {
                    reportedAt = nanoTime()
                    onProgress(written, total)
                }
            }
        }
        onProgress(written, total)
    }

    private sealed interface Fetched {
        data class Text(val text: String) : Fetched

        data class Failed(val reason: UpdateFailure) : Fetched
    }

    private sealed interface Candidate {
        data class Offer(val update: AvailableUpdate) : Candidate

        data object NotNewer : Candidate

        data object NeedsNewerAndroid : Candidate

        data class Broken(val reason: UpdateFailure) : Candidate
    }

    companion object {
        const val MAX_LIST_BYTES = 2L * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64L * 1024
        const val MAX_APK_BYTES = 256L * 1024 * 1024
        const val MAX_MANIFESTS = 5
        private const val CHECK_SECONDS = 60L
        private const val PROGRESS_NANOS = 250_000_000L
        private const val BUFFER_BYTES = 16 * 1024
        private const val NOT_FOUND = 404
        private val RATE_LIMITED = setOf(403, 429)
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val INVALID = Candidate.Broken(UpdateFailure.INVALID_RESPONSE)

        private inline fun <reified T> decode(text: String): T? = try {
            updateJson.decodeFromString<T>(text)
        } catch (_: IllegalArgumentException) {
            null
        }

        /** Null when there is more than [maxBytes], whatever the headers said. */
        private fun ResponseBody.textUpTo(maxBytes: Long): String? {
            if (contentLength() > maxBytes) return null
            val text = Buffer()
            while (text.size <= maxBytes) {
                if (source().read(text, maxBytes + 1 - text.size) < 0L) return text.readUtf8()
            }
            return null
        }
    }
}
