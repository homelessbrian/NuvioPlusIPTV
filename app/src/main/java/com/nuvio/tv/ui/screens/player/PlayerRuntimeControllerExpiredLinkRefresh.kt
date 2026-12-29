package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val CACHED_LINK_REFRESH_POLL_COUNT = 30
private const val CACHED_LINK_REFRESH_POLL_INTERVAL_MS = 500L

/** What is known about the source behind a saved link, used to find it again among fresh streams. */
internal data class CachedSourceIdentity(
    val addonName: String?,
    val streamName: String?,
    val infoHash: String?,
    val filename: String?,
    val bingeGroup: String?,
    val fileIdx: Int? = null,
    val videoSize: Long? = null,
    val description: String? = null
)

/**
 * Fetches the playing source again from its add-on (re-resolving debrid) and continues from the
 * saved position when its link has likely expired:
 * - a link reopened from the reuse-last-link cache, which may have expired since it was saved;
 * - a link with expiring credentials in its URL, which may already be stale when picked from
 *   cached results or may expire during playback.
 * Only the same file is ever started again ([sameFile]); without it the usual error handling goes on.
 * Each failed URL is refreshed at most once.
 *
 * Returns `true` when a refresh was started and the error must not be shown yet.
 */
internal fun PlayerRuntimeController.tryRefreshExpiredLinkAfterError(errorMessage: String): Boolean {
    val failedUrl = currentStreamUrl
    if (failedUrl.isBlank() || failedUrl.startsWith("torrent://")) return false
    val fromLinkCache = failedUrl == linkCacheSourceUrl
    if (!fromLinkCache && !failedUrl.hasLikelyExpiringPlaybackCredentials()) return false
    if (failedUrl == linkRefreshAttemptedUrl) return false
    linkRefreshAttemptedUrl = failedUrl
    linkCacheSourceUrl = null

    val state = _uiState.value
    val expected = CachedSourceIdentity(
        addonName = currentAddonName,
        streamName = state.currentStreamName ?: streamName,
        infoHash = state.currentStreamInfoHash ?: navigationArgs.infoHash,
        filename = currentFilename,
        bingeGroup = currentStreamBingeGroup,
        fileIdx = state.currentStreamFileIdx,
        videoSize = currentVideoSize,
        description = currentStreamDescription
    )
    val season = currentSeason
    val episode = currentEpisode
    Log.i(PlayerRuntimeController.TAG, "Link likely expired, fetching the source again from ${expected.addonName}")

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        showRecoveryOverlay()
        streamCacheKey?.let { streamLinkCacheDataStore.remove(it) }
        loadSourceStreams(forceRefresh = true)

        var candidate: Stream? = null
        var polls = 0
        while (polls < CACHED_LINK_REFRESH_POLL_COUNT) {
            val sources = _uiState.value
            candidate = findCachedSourceRefreshCandidate(sources.sourceAllStreams, failedUrl, expected)
            if (candidate != null || (!sources.isLoadingSourceStreams && sources.sourceAllStreams.isNotEmpty())) break
            delay(CACHED_LINK_REFRESH_POLL_INTERVAL_MS)
            polls++
        }

        val refreshed = candidate?.let { found ->
            // Debrid links are always requested anew; a prepared or in-memory one may be the expired link.
            val unresolved = if (found.debridResolved) {
                found.copy(url = null, externalUrl = null, debridResolved = false)
            } else {
                found
            }
            val result = directDebridResolver.resolveToPlayableStream(
                stream = unresolved,
                season = season,
                episode = episode,
                forceRefresh = true
            )
            (result as? DirectDebridPlayableResult.Success)?.stream
        }?.takeIf { stream ->
            val url = stream.getStreamUrl()
            !url.isNullOrBlank() && url != failedUrl
        }

        if (refreshed == null) {
            Log.w(PlayerRuntimeController.TAG, "No fresh link was found for the failed source")
            showErrorUnlessSourceFallback(errorMessage)
            return@launch
        }
        val wasAutoSelected = failedUrl == autoSelectedSourceUrl
        // Saves the fresh link for reuse and resumes from the saved position.
        switchToSourceStream(refreshed, recoveringPlayback = true)
        if (wasAutoSelected) autoSelectedSourceUrl = currentStreamUrl
    }
    return true
}

/**
 * Whether [stream] is the file that was playing: the same torrent and file in it, or the same file name and size.
 * Null when neither side says enough to tell; the entry's text then decides ([sameText]).
 */
private fun sameFile(stream: Stream, expected: CachedSourceIdentity): Boolean? {
    val hash = stream.getEffectiveInfoHash()?.takeIf { it.isNotBlank() }
    val expectedHash = expected.infoHash?.takeIf { it.isNotBlank() }
    val name = stream.behaviorHints?.filename?.takeIf { it.isNotBlank() }
    val expectedName = expected.filename?.takeIf { it.isNotBlank() }
    val size = stream.behaviorHints?.videoSize?.takeIf { it > 0L }
    val expectedSize = expected.videoSize?.takeIf { it > 0L }
    val otherSize = size != null && expectedSize != null && size != expectedSize
    val otherName = name != null && expectedName != null && !name.equals(expectedName, ignoreCase = true)

    if (hash != null && hash.equals(expectedHash, ignoreCase = true)) {
        val fileIdx = stream.getEffectiveFileIdx()
        if (fileIdx != null && expected.fileIdx != null) return fileIdx == expected.fileIdx
        return !(otherName && otherSize)
    }
    if (name != null && expectedName != null) return !otherName && !otherSize
    // Some add-ons end every address in the same name, such as video.mp4, so there the size has to agree too.
    val addressName = stream.getStreamUrl()?.let(::streamFilenameFromUrl)
    if (addressName != null && addressName.equals(expectedName, ignoreCase = true) && size != null && size == expectedSize) return true
    return if (otherSize || (hash != null && expectedHash != null)) false else null
}

private fun sameText(stream: Stream, expected: CachedSourceIdentity): Boolean {
    val description = expected.description?.takeIf { it.isNotBlank() }
    return (stream.name?.takeIf { it.isNotBlank() } ?: stream.addonName) == expected.streamName &&
        (description == null || stream.description == description)
}

/** The playing file in the add-on's fresh list, with a new address or one that can be made. */
internal fun findCachedSourceRefreshCandidate(
    streams: List<Stream>,
    failedUrl: String,
    expected: CachedSourceIdentity
): Stream? {
    val addonName = expected.addonName?.takeIf { it.isNotBlank() } ?: return null
    val known = streams.filter { it.addonName == addonName }.map { it to sameFile(it, expected) }
    val sameFiles = known.filter { it.second == true }.map { it.first }
    // Told apart by their text alone, two entries that read the same could be different files.
    val candidates = sameFiles.ifEmpty {
        known.filter { it.second == null && sameText(it.first, expected) }.map { it.first }.takeIf { it.size == 1 }.orEmpty()
    }
    return candidates
        .asSequence()
        .mapNotNull { stream ->
            val url = stream.getStreamUrl()
            val hasFreshUrl = !url.isNullOrBlank() && url != failedUrl
            val canResolve = stream.debridResolved ||
                (url.isNullOrBlank() && (stream.isDirectDebrid() || stream.needsLocalDebridResolve()))
            if (!hasFreshUrl && !canResolve) return@mapNotNull null

            var score = 100
            if (!expected.infoHash.isNullOrBlank() &&
                stream.getEffectiveInfoHash().equals(expected.infoHash, ignoreCase = true)
            ) {
                score += 60
            }
            val name = stream.name?.takeIf { it.isNotBlank() } ?: stream.addonName
            if (!expected.streamName.isNullOrBlank() && name == expected.streamName) score += 40
            if (!expected.filename.isNullOrBlank() && stream.behaviorHints?.filename == expected.filename) score += 30
            if (!expected.bingeGroup.isNullOrBlank() && stream.behaviorHints?.bingeGroup == expected.bingeGroup) {
                score += 20
            }
            if (url?.hasLikelyExpiringPlaybackCredentials() == true) score += 5
            score to stream
        }
        .maxByOrNull { (score, _) -> score }
        ?.second
}
