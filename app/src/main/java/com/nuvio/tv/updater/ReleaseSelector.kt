package com.nuvio.tv.updater

import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto

internal object ReleaseSelector {
    private const val RETURN_PREFIX = "stable-return-"
    private val publicBeta = Regex("""(\d+)\.(\d+)\.(\d+)-beta\.([1-9]\d{0,2})""")

    // A return is a separately signed rebuild of the previous Stable tag. Only
    // look it up for a public Beta of the immediately following patch.
    fun returnTag(installed: String, stable: String): String? {
        val match = publicBeta.matchEntire(installed) ?: return null
        val (major, minor, patch, _) = match.destructured
        val previous = (patch.toIntOrNull() ?: return null) - 1
        return "test-$installed".takeIf { stable == "$major.$minor.$previous" }
    }

    fun returnAssets(installed: String, stable: String, release: GitHubReleaseDto): List<GitHubAssetDto> {
        val expected = returnTag(installed, stable) ?: return emptyList()
        if (release.draft || !release.prerelease || release.tagName != expected) return emptyList()
        return release.assets.filter {
            it.name.startsWith("$RETURN_PREFIX$stable-for-$installed-") &&
                it.name.endsWith(".apk") && it.browserDownloadUrl.startsWith("https://") &&
                Checksum.fromDigest(it.digest) != null
        }
    }

    private val prereleaseNamePattern = Regex(
        "(?:^|[\\s._-])(alpha|beta|rc|preview)(?:[\\s._-]|$)",
        RegexOption.IGNORE_CASE
    )

    fun eligibleReleases(
        releases: List<GitHubReleaseDto>,
        channel: UpdateChannel
    ): List<GitHubReleaseDto> = releases
        .asSequence()
        .filterNot(GitHubReleaseDto::draft)
        .mapNotNull { published ->
            // Older apps opted everyone into prereleases. Only the new updater
            // understands test-* tags. Keep titles non-versioned for the same reason.
            val tag = published.tagName
            val release = if (tag != null && tag.startsWith("test-")) {
                val build = tag.removePrefix("test-")
                if (!published.prerelease || !VersionUtils.isPrerelease(build)) return@mapNotNull null
                published.copy(
                    tagName = build,
                    assets = published.assets.filterNot { it.name.startsWith(RETURN_PREFIX) }
                )
            } else published
            val version = releaseVersion(release) ?: return@mapNotNull null
            ReleaseCandidate(
                release = release,
                version = version,
                prerelease = isPrerelease(release, version)
            )
        }
        .filter { candidate -> channel == UpdateChannel.BETA || !candidate.prerelease }
        .sortedByDescending(ReleaseCandidate::version)
        .map(ReleaseCandidate::release)
        .toList()

    private fun releaseVersion(release: GitHubReleaseDto): SemanticVersion? =
        VersionUtils.parse(release.tagName) ?: VersionUtils.parse(release.name)

    private fun isPrerelease(
        release: GitHubReleaseDto,
        version: SemanticVersion
    ): Boolean = release.prerelease ||
        version.prerelease.isNotEmpty() ||
        prereleaseNamePattern.containsMatchIn(release.name.orEmpty())

    private data class ReleaseCandidate(
        val release: GitHubReleaseDto,
        val version: SemanticVersion,
        val prerelease: Boolean
    )
}
