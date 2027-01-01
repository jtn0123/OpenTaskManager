package com.jtn.opentaskmanager.update

/** An `android-vX.Y.Z` release. The Mac app's `vX.Y.Z` releases live in the same list. */
internal data class AndroidRelease(
    val versionName: String,
    val version: List<Long>,
    val manifest: GitHubAsset,
    val release: GitHubRelease,
)

/** The published Android releases that have a manifest, newest version first. */
internal fun androidReleases(releases: List<GitHubRelease>): List<AndroidRelease> = releases
    .mapNotNull(::androidRelease)
    .sortedWith { a, b -> compareVersions(b.version, a.version) }

private fun androidRelease(release: GitHubRelease): AndroidRelease? {
    if (release.draft || release.prerelease) return null
    val parts = ANDROID_TAG.matchEntire(release.tagName)?.groupValues?.drop(1) ?: return null
    val manifest = release.assets.firstOrNull { it.name == MANIFEST_NAME } ?: return null
    return AndroidRelease(parts.joinToString("."), parts.map(String::toLong), manifest, release)
}

private fun compareVersions(a: List<Long>, b: List<Long>): Int =
    a.zip(b) { x, y -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0

internal const val MANIFEST_NAME = "release.json"

private val ANDROID_TAG = Regex("""android-v(\d{1,9})\.(\d{1,9})\.(\d{1,9})""")
