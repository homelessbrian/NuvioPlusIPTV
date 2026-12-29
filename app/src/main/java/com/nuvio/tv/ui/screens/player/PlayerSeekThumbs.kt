package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.livetv.thumbs.SeekThumbSettings
import com.nuvio.tv.livetv.home.SavedHomeIds
import com.nuvio.tv.livetv.ondemand.VodHomeIds
import com.nuvio.tv.livetv.thumbs.SeekThumbs
import com.nuvio.tv.livetv.thumbs.SeekrSettings
import com.nuvio.tv.livetv.thumbs.SeekrThumbs
import com.nuvio.tv.livetv.thumbs.seekrContent
import com.nuvio.tv.ui.screens.player.seekpreview.SeekPreviewCoordinator
import kotlinx.coroutines.delay

/**
 * Seek thumbnails for the main player: prefers Seekr.tv sprites when available and automatically
 * falls back to on-device generation (libnuvioseekthumb) while scrubbing/playing when Seekr is
 * unavailable or has no key configured.
 */
@Composable
internal fun PlayerSeekThumbsHook(viewModel: PlayerViewModel) {
    val context = LocalContext.current
    val settings by SeekThumbSettings.values.collectAsState()
    LaunchedEffect(settings) {
        SeekThumbSettings.load(context)
        SeekrSettings.load(context)
        while (true) {
            update(context, viewModel)
            delay(2_000)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            SeekPreviewCoordinator.close()
            SeekThumbs.close(SeekThumbs.Owner.MAIN)
            SeekrThumbs.close()
        }
    }
}

private fun update(context: android.content.Context, viewModel: PlayerViewModel) {
    val owner = SeekThumbs.Owner.MAIN
    if (!SeekThumbSettings.values.value.enabled) {
        SeekPreviewCoordinator.close()
        SeekThumbs.close(owner)
        SeekrThumbs.close()
        return
    }
    val c = viewModel.controller
    c._exoPlayer?.videoFormat.let { f -> SeekThumbs.playingFormat(owner, f?.sampleMimeType, f?.width ?: 0, f?.height ?: 0, f?.colorInfo?.colorTransfer) }
    val timeline = viewModel.playbackTimeline.value
    val state = viewModel.uiState.value
    val url = viewModel.getCurrentStreamUrl()
    if (timeline.isLive) {
        SeekPreviewCoordinator.close()
        SeekThumbs.close(owner)
        SeekrThumbs.close()
        return
    }
    // Before the returns below: Seekr also covers videos no pictures can be made from here.
    SeekrThumbs.open(seekrTitle(c), timeline.duration)
    if (c.isTorrentStream) { SeekThumbs.unsupported(owner, SeekThumbs.MSG_TORRENT); return }
    if (url.isBlank() || timeline.duration <= 0L) return

    // Always try Seekr first (works even for torrents & DASH streams).
    SeekPreviewCoordinator.ensureLoaded(
        context = context,
        contentId = c.contentId,
        videoId = c.currentVideoId,
        contentType = c.contentType,
        season = c.currentSeason,
        episode = c.currentEpisode,
        durationMs = timeline.duration,
    )
    if (!SeekPreviewCoordinator.shouldGenerateOnDevice()) {
        SeekThumbs.close(owner)
        return
    }

    if (c.isTorrentStream) { SeekThumbs.unsupported(owner, SeekThumbs.MSG_TORRENT); return }
    val file = url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
    val identity = c.currentVideoId ?: c.contentId ?: ""
    val key = "$identity|$file|${timeline.duration / 1000}"
    // A downloaded movie or episode: read straight from the file on this box or its USB drive.
    val local = url.startsWith("file:", true) || url.startsWith("content:", true) || url.startsWith("/")
    if (!local && !url.startsWith("http://", true) && !url.startsWith("https://", true)) {
        SeekThumbs.unsupported(owner, "No thumbnails for this kind of link")
        return
    }
    val hls = !local && isHls(url, c.currentStreamMimeType)
    if (!local && !hls && isSegmented(url, c.currentStreamMimeType)) { SeekThumbs.unsupported(owner, SeekThumbs.MSG_STREAMED); return }
    val headers = viewModel.getCurrentHeaders()
    SeekThumbs.open(
        context = context,
        owner = owner,
        // Streamed (HLS) links are read piece by piece, from their smallest version.
        source = when {
            local -> SeekThumbs.Source.Local(url, "local|$key|${url.hashCode()}")
            hls -> SeekThumbs.Source.Hls(url, headers, "hls|$key|${url.hashCode()}")
            else -> SeekThumbs.Source.Remote(url, headers, key)
        },
        durationMs = timeline.duration,
        videoHeight = c.currentVideoHeight ?: 0,
        hdr = state.isHdrVideo,
        playback = SeekThumbs.Playback(
            isPlaying = { viewModel.uiState.value.isPlaying },
            positionMs = { viewModel.playbackTimeline.value.currentPosition },
            bufferedAheadMs = {
                val t = viewModel.playbackTimeline.value
                (t.bufferedPosition - t.currentPosition).coerceAtLeast(0L)
            },
        ),
    )
}

/** What's playing, as Seekr knows titles. On Demand, Downloaded and Recordings cards stand for a real title. */
private fun seekrTitle(c: PlayerRuntimeController): tv.seekr.previews.core.SeekrContent? {
    fun real(id: String?): String? = when {
        id == null -> null
        id.startsWith("nuviovod:") -> VodHomeIds.tmdbLookupId(id)
        SavedHomeIds.isSaved(id) -> SavedHomeIds.lookupId(id)
        else -> id
    }
    return seekrContent(real(c.contentId), real(c.currentVideoId), c.currentSeason, c.currentEpisode)
}

private val HLS_TYPES = setOf(
    "application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "audio/x-mpegurl",
)

/** An HLS link: read piece by piece for thumbnails. */
internal fun isHls(url: String, mimeType: String?): Boolean {
    if (mimeType != null && mimeType.trim().lowercase() in HLS_TYPES) return true
    val path = url.substringBefore('#').substringBefore('?').trimEnd('/').lowercase()
    return path.endsWith(".m3u8") || path.endsWith(".m3u")
}

private val SEGMENTED_TYPES = setOf(
    "application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "audio/x-mpegurl",
    "application/dash+xml", "application/vnd.ms-sstr+xml",
)

/** HLS, DASH or Smooth Streaming. */
internal fun isSegmented(url: String, mimeType: String?): Boolean {
    if (mimeType != null && mimeType.trim().lowercase() in SEGMENTED_TYPES) return true
    val path = url.substringBefore('#').substringBefore('?').trimEnd('/').lowercase()
    return listOf(".m3u8", ".m3u", ".mpd", ".ism", ".ism/manifest").any { path.endsWith(it) }
}
