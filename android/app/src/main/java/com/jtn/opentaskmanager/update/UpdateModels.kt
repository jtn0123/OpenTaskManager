package com.jtn.opentaskmanager.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Unknown keys are fine, missing or wrongly typed ones are not. */
internal val updateJson = Json { ignoreUnknownKeys = true }

/** The `release.json` attached to every Android release. */
@Serializable
internal data class ReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val apk: String,
    val sha256: String,
    val notes: String? = null,
)

/** One entry of GitHub's list of releases, reduced to what the updater reads. */
@Serializable
internal data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
internal data class GitHubAsset(
    val name: String,
    @SerialName("browser_download_url") val downloadUrl: String,
    val size: Long = 0L,
)

/** A newer version that this phone can run. Saved between launches. */
@Serializable
data class AvailableUpdate(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val apkUrl: String,
    /** 0 when GitHub did not say. */
    val apkSize: Long,
    val sha256: String,
    /** Plain text, already sanitized. */
    val releaseNotes: String,
)

sealed interface UpdateCheckResult {
    data class Available(val update: AvailableUpdate) : UpdateCheckResult

    data object UpToDate : UpdateCheckResult

    data class Failed(val reason: UpdateFailure) : UpdateCheckResult
}

enum class UpdateFailure(val message: String) {
    NETWORK("Couldn’t reach GitHub. Check your connection and try again."),
    RATE_LIMITED("GitHub is limiting requests from this network. Try again later."),
    NOT_FOUND("Couldn’t find the releases on GitHub. Try again later."),
    INVALID_RESPONSE("Couldn’t read the release information. Try again later."),
}
