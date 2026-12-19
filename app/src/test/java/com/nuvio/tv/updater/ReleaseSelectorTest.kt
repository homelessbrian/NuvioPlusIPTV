package com.nuvio.tv.updater

import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseSelectorTest {
    @Test
    fun `return APK belongs only to its exact Beta and Stable pair`() {
        val installed = "1.2.1-beta.2"
        val asset = GitHubAssetDto(
            name = "stable-return-1.2.0-for-$installed-universal.apk",
            browserDownloadUrl = "https://example.org/return.apk",
            digest = "sha256:" + "a".repeat(64)
        )
        val regular = asset.copy(name = "beta.apk")
        val build = GitHubReleaseDto(tagName = "test-$installed", prerelease = true, assets = listOf(asset, regular))
        fun returns(dto: GitHubReleaseDto) = ReleaseSelector.returnAssets(installed, "1.2.0", dto)
        assertEquals(listOf(asset), returns(build))
        assertEquals(listOf(regular), ReleaseSelector.eligibleReleases(listOf(build), UpdateChannel.BETA).single().assets)
        assertEquals(emptyList<GitHubAssetDto>(), returns(build.copy(draft = true)))
        assertEquals(emptyList<GitHubAssetDto>(), returns(build.copy(prerelease = false)))
        assertEquals(emptyList<GitHubAssetDto>(), returns(build.copy(assets = listOf(asset.copy(digest = null)))))
        assertEquals(emptyList<GitHubAssetDto>(), returns(build.copy(tagName = "test-1.2.1-beta.1")))
        assertEquals(null, ReleaseSelector.returnTag(installed, "1.2.1"))
        assertEquals(null, ReleaseSelector.returnTag("1.2.1-test.200", "1.2.0"))
    }

    @Test
    fun `return waits for a newer Beta or the next Stable`() {
        val stable = "1.2.0"
        val returnedCode = 102_001_004
        assertEquals(true, VersionUtils.isRemoteNewer("1.2.1-beta.1", stable, 102_000_999))
        assertEquals(false, VersionUtils.isRemoteNewer(stable, stable, returnedCode))
        assertEquals(false, VersionUtils.isRemoteNewer("1.2.1-beta.1", stable, returnedCode))
        assertEquals(false, VersionUtils.isRemoteNewer("1.2.1-beta.2", stable, returnedCode))
        assertEquals(true, VersionUtils.isRemoteNewer("1.2.1-beta.3", stable, returnedCode))
        assertEquals(true, VersionUtils.isRemoteNewer("1.2.1", stable, returnedCode))
        assertEquals(true, VersionUtils.isRemoteNewer("1.2.1", stable, 102_001_998))
    }

    @Test
    fun `stable channel excludes GitHub and tag prereleases`() {
        val releases = listOf(
            release("1.1.0-beta.2", prerelease = true),
            release("1.1.0-beta.1"),
            release("1.0.1"),
            release("1.0.0")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE)

        assertEquals(listOf("1.0.1", "1.0.0"), selected.map { it.tagName })
    }

    @Test
    fun `beta channel prefers final promotion over its betas`() {
        val releases = listOf(
            release("1.1.0-beta.10", prerelease = true),
            release("1.1.0"),
            release("1.1.0-beta.9", prerelease = true)
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)

        assertEquals(
            listOf("1.1.0", "1.1.0-beta.10", "1.1.0-beta.9"),
            selected.map { it.tagName }
        )
    }

    @Test
    fun `legacy release title marks beta without tag suffix`() {
        val releases = listOf(
            release(tag = "0.7.18", name = "Beta 0.7.18 Hotfix"),
            release(tag = "0.7.17")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE)

        assertEquals(listOf("0.7.17"), selected.map { it.tagName })
    }

    @Test
    fun `drafts and invalid tags are excluded`() {
        val releases = listOf(
            release("1.2.0", draft = true),
            release("nightly"),
            release("1.1.0")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)

        assertEquals(listOf("1.1.0"), selected.map { it.tagName })
    }

    @Test
    fun testTagsRequireBetaAndGiveWayToTheNextStableRelease() {
        val releases = listOf(
            release("test-1.2.1-beta.12", name = "Nuvio + IPTV 1.2.1-beta.12", prerelease = true),
            release("test-1.2.1-beta.2", prerelease = true),
            release("test-2.0.0", prerelease = true),
            release("test-2.0.0-beta.1"),
            release("1.2.0")
        )
        assertEquals(listOf("1.2.0"), ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE).map { it.tagName })
        val beta = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)
        assertEquals(listOf("1.2.1-beta.12", "1.2.1-beta.2", "1.2.0"), beta.map { it.tagName })
        val promoted = ReleaseSelector.eligibleReleases(releases + release("1.2.1"), UpdateChannel.BETA)
        assertEquals("1.2.1", promoted.first().tagName)
    }

    @Test
    fun betaRequiresAnExplicitChoiceOnThisDevice() {
        listOf(null, "stable", "unknown", "beta", "BETA").forEach {
            assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve(it, betaConfirmed = false))
        }
        assertEquals(UpdateChannel.BETA, UpdateChannel.resolve("beta", betaConfirmed = true))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve("stable", betaConfirmed = true))
    }

    private fun release(
        tag: String,
        name: String = tag,
        draft: Boolean = false,
        prerelease: Boolean = false
    ) = GitHubReleaseDto(
        tagName = tag,
        name = name,
        draft = draft,
        prerelease = prerelease
    )
}
