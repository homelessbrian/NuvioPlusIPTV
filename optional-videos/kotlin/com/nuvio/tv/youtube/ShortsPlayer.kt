/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.tv.material3.Icon
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiTakeFocus
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/*
 * The Shorts screen, drawn like YouTube's own Shorts on TV: the Short in a portrait frame over a blurred colour taken
 * from its picture, with the title, channel, Subscribe and the Like / Comments / More buttons beside it.
 * Up and Down move to the previous and next Short, OK pauses, and each Short loops until you move on.
 * See CONTROLS.md, "NuTube Shorts".
 */

/** Which way the next Short slides in: from below (Down / next) or from above (Up / previous). */
internal object ShortsMotion {
    @Volatile var fromBelow: Boolean = true
}

/** A Short that takes longer than this to show its first picture wasn't loaded ahead. */
private const val SLOW_START_MS = 350L

/** What the remote is on. VIDEO: the Short itself (nothing highlighted). */
private enum class ShortsSpot { VIDEO, SUBSCRIBE, LIKE, COMMENTS, DOWNLOAD, MORE }

/** The panel open over the Short. */
private enum class ShortsSheet { NONE, COMMENTS, MORE, DOWNLOAD }

/**
 * One player for a whole run of Shorts, plus Media3's preload manager, which loads the start of the Shorts that come
 * next (and of the one before) while the current one plays, so Up and Down switch at once. Each Short gets its own
 * source (its own stream headers).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class ShortsSession(context: Context) {
    private class Entry(val item: MediaItem, val rank: Int, val lookedUpAt: Long)

    private val app = context.applicationContext
    /** How many of the Shorts that come next are loaded. Small boxes only load one. */
    private val aheadCount = if (MemoryBudget.isLowRamTier) 1 else 2
    private val entries = LinkedHashMap<String, Entry>()
    private var nextRank = 0
    private var currentId: String? = null
    private var previousId: String? = null
    private var aheadIds: List<String> = emptyList()
    /** The current Short has enough loaded to play. Until then nothing else is started, so it gets the whole connection. */
    private var currentReady = false
    /**
     * Ranks the manager may keep loaded: the current Short, the ones after it and the one before. The current one has to
     * be in here: the manager empties a source it gets no answer for, which threw away what was loaded ahead just as the
     * player was about to use it. Read on the preload thread.
     */
    @Volatile private var wanted: Set<Int> = emptySet()

    private val manager: DefaultPreloadManager
    val player: ExoPlayer
    private val boost: android.media.audiofx.LoudnessEnhancer?

    init {
        val maxHeight = YouTubeSettings.effectivePreferredHeight(app)
        val mimes = YouTubeSettings.codecMimeOrder(app)
        val builder = DefaultPreloadManager.Builder(
            app,
            object : TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> {
                override fun getTargetPreloadStatus(rankingData: Int): DefaultPreloadManager.PreloadStatus? =
                    if (rankingData in wanted) DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(PRELOAD_MS) else null
            }
        )
            .setMediaSourceFactory(DefaultMediaSourceFactory(videoDataSource(emptyMap())))
            // Starts sooner than the default (1 s), and holds less: a Short is brief, and what comes next is loaded too.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(BUFFER_MS, BUFFER_MS, START_MS, RESTART_MS)
                    .build()
            )
            // The preloads and the player pick the same tracks, so what's loaded ahead is what plays.
            .setTrackSelectorFactory { ctx ->
                DefaultTrackSelector(ctx).also { selector ->
                    selector.setParameters(
                        selector.buildUponParameters()
                            .setPreferredVideoMimeTypes(*mimes.toTypedArray())
                            .limitQuality(maxHeight, upright = true)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                    )
                }
            }
        player = builder.buildExoPlayer(ExoPlayer.Builder(app).setAudioAttributes(AudioAttributes.DEFAULT, true))
        manager = builder.build()
        boost = applyNuTubeVolume(app, player, YouTubeSettings.volumeOffsetDb(app))
        // A Short plays round and round until you move on, like on YouTube.
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY || currentReady) return
                currentReady = true
                manager.invalidate()
            }
        })
    }

    private fun entryFor(video: YtPlayable): Entry {
        entries[video.videoId]?.let { old ->
            if (old.lookedUpAt == video.lookedUpAt) return old
            // Newer links for the same Short.
            manager.remove(old.item)
            entries.remove(video.videoId)
        }
        val item = MediaItem.Builder().setUri(video.url).setMediaId(video.videoId).build()
        val source = DefaultMediaSourceFactory(videoDataSource(video.headers)).createMediaSource(item)
        val entry = Entry(item, RANK_STEP * nextRank++, video.lookedUpAt)
        manager.add(source, entry.rank)
        entries[video.videoId] = entry
        return entry
    }

    /** Only the previous, current and next Shorts stay loaded. */
    private fun refresh() {
        val keep = aheadIds.toSet() + setOfNotNull(previousId, currentId)
        entries.keys.filter { it !in keep }.forEach { id -> entries.remove(id)?.let { manager.remove(it.item) } }
        wanted = entries.values.mapTo(HashSet()) { it.rank }
        if (currentReady) manager.invalidate()
    }

    /** Plays [video], from the preloaded source when there is one. */
    fun start(video: YtPlayable) {
        if (currentId != video.videoId) {
            previousId = currentId
            currentId = video.videoId
            aheadIds = aheadIds - video.videoId
        }
        currentReady = false
        val entry = entryFor(video)
        // One past its rank, so the Short after it is loaded before the one before it.
        manager.setCurrentPlayingIndex(entry.rank + 1)
        refresh()
        val source = manager.getMediaSource(entry.item)
            ?: DefaultMediaSourceFactory(videoDataSource(video.headers)).createMediaSource(entry.item)
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
    }

    /** The Shorts after the current one are known, nearest first: load the start of them. */
    fun preloadAhead(after: String, next: List<YtPlayable>) {
        if (after != currentId) return
        val load = next.filter { it.isShorts && !it.isLive && it.videoId != currentId }.take(aheadCount)
        load.forEach(::entryFor)
        aheadIds = load.map { it.videoId }
        refresh()
    }

    fun release() {
        boost?.release()
        player.release()
        manager.release()
    }

    private companion object {
        /** How much of a Short is loaded ahead. */
        const val PRELOAD_MS = 4_000L
        const val BUFFER_MS = 30_000
        const val START_MS = 500
        const val RESTART_MS = 1_500
        /** Room between ranks, see [start]. */
        const val RANK_STEP = 4
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ShortsPlayer(
    video: YtPlayable,
    feed: YouTubeViewModel,
    details: YouTubePlayerViewModel,
    onPlay: (YtPlayable) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val info by details.state.collectAsState()
    // The whole run of Shorts: one player, kept while Up / Down change the Short.
    val session = remember { ShortsSession(context) }
    val player = session.player
    var active by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var spot by remember { mutableStateOf(ShortsSpot.VIDEO) }
    var progress by remember { mutableFloatStateOf(0f) }
    val rootFocus = remember { FocusRequester() }
    // This Short's own state, fresh for each one.
    val current = video.videoId to video.lookedUpAt
    val recovery = remember(current) { HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES) }
    // The links playing now: the video's own, or the newest ones that replaced them.
    var playing by remember(current) { mutableStateOf(video) }
    val navigation = rememberVideoNavigation(current)
    var refreshing by remember(current) { mutableStateOf(false) }
    var failure by remember(current) { mutableStateOf<String?>(null) }
    var sheet by remember(current) { mutableStateOf(ShortsSheet.NONE) }
    // Width / height of the frame. Shorts are 9:16; a squarer one gets a squarer frame (never wider than square).
    var ratio by remember(current) { mutableFloatStateOf(9f / 16f) }
    val fromBelow = remember(current) { ShortsMotion.fromBelow }
    // 1 while the Short is coming in: covers the picture until its first frame, and slides the details in.
    val enter = remember(current) { Animatable(1f) }
    var firstFrame by remember(current) { mutableStateOf(false) }
    // The Short wasn't loaded ahead (or not enough): it gets the spinner and the slower fade.
    var slowStart by remember(current) { mutableStateOf(false) }

    fun retryPlayback() {
        if (refreshing) return
        val position = player.currentPosition.coerceAtLeast(0L)
        refreshing = true
        scope.launch {
            val fresh = feed.refreshForRetry(playing)
            if (!active) return@launch
            refreshing = false
            if (fresh == null) return@launch
            val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
                .createMediaSource(MediaItem.fromUri(fresh.url))
            failure = null
            playing = fresh
            player.setMediaSource(source, position)
            player.prepare()
            player.play()
        }
    }

    fun switch(next: YtPlayable) {
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onPlay(next)
    }
    /** Down: the next Short. Up: the one before. Nothing there: stay on this one. */
    fun advance(previous: Boolean) {
        if (navigation.waiting || !active || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (refreshing) {
            recovery.cancel()
            refreshing = false
        }
        ShortsMotion.fromBelow = !previous
        navigation.start {
            if (previous) feed.playPrevious(video.videoId, ::switch, {})
            else feed.playNext(video.videoId, ::switch, {})
        }
    }
    fun togglePlay() {
        if (player.playWhenReady) player.pause() else player.play()
    }

    // The session: paused when the app goes to the background, released when Shorts close.
    DisposableEffect(session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            active = false
            lifecycle.removeObserver(observer)
            session.release()
            // Opening a Short from a card slides it in from below.
            ShortsMotion.fromBelow = true
        }
    }
    // Each Short: start it (preloaded when possible), look up its details and what comes after it.
    DisposableEffect(current) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
            }
            override fun onRenderedFirstFrame() {
                firstFrame = true
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height).coerceIn(9f / 16f, 1f)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                fun showFailure() {
                    refreshing = false
                    failure = error.mediaHttpStatus()?.let { "HTTP $it" } ?: error.errorCodeName
                }
                val started = recovery.attempt(
                    scope, error, player.currentPosition,
                    eligible = active && !navigation.waiting && player.playWhenReady,
                    refresh = { feed.refreshPlayback(playing) },
                    current = { active && !navigation.waiting },
                    resume = { fresh, position ->
                        playing = fresh
                        val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
                            .createMediaSource(MediaItem.fromUri(fresh.url))
                        player.setMediaSource(source, position)
                        player.prepare()
                        refreshing = false
                    },
                    failed = ::showFailure
                )
                if (started) refreshing = true else showFailure()
            }
        }
        player.addListener(listener)
        session.start(video)
        details.load(video.videoId)
        // Look up the next Shorts now; as they're found, the session starts loading them.
        feed.prepareNext(video.videoId)
        onDispose {
            recovery.cancel()
            player.removeListener(listener)
        }
    }
    val shortsAhead by feed.shortsAhead.collectAsState()
    LaunchedEffect(shortsAhead, current) {
        val (after, next) = shortsAhead ?: return@LaunchedEffect
        session.preloadAhead(after, next)
    }
    LaunchedEffect(current) {
        delay(SLOW_START_MS)
        if (!firstFrame) slowStart = true
    }
    LaunchedEffect(current, firstFrame) {
        if (firstFrame) enter.animateTo(0f, tween(if (slowStart) 240 else 90, easing = FastOutSlowInEasing))
    }
    // The thin line along the bottom of the frame.
    LaunchedEffect(player) {
        while (true) {
            val duration = player.duration
            progress = if (duration != C.TIME_UNSET && duration > 0L)
                (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
            delay(200L)
        }
    }
    // A like or subscribe answer shows for a few seconds under the buttons.
    LaunchedEffect(info.message, sheet) {
        if (info.message == null || sheet != ShortsSheet.NONE) return@LaunchedEffect
        delay(3_000L)
        details.clearMessage()
    }

    fun press(at: ShortsSpot) {
        when (at) {
            ShortsSpot.VIDEO -> togglePlay()
            ShortsSpot.SUBSCRIBE -> details.toggleSubscribe()
            ShortsSpot.LIKE -> details.toggleLike()
            ShortsSpot.COMMENTS -> sheet = ShortsSheet.COMMENTS
            ShortsSpot.DOWNLOAD -> sheet = ShortsSheet.DOWNLOAD
            ShortsSpot.MORE -> sheet = ShortsSheet.MORE
        }
    }

    /** The remote while no panel is open (see CONTROLS.md, "NuTube Shorts"). */
    fun onRemote(k: KeyEvent): Boolean {
        val down = k.action == KeyEvent.ACTION_DOWN
        val fresh = down && k.repeatCount == 0
        when (k.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (fresh) togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (fresh) player.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (fresh) player.pause(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (fresh) advance(previous = false); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (fresh) advance(previous = true); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> { if (fresh) sheet = ShortsSheet.MORE; return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (!fresh) return true
                if (failure != null) retryPlayback() else press(spot)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (fresh) when (spot) {
                    ShortsSpot.LIKE, ShortsSpot.COMMENTS, ShortsSpot.DOWNLOAD, ShortsSpot.MORE -> { spot = ShortsSpot.SUBSCRIBE }
                    else -> advance(previous = true)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (fresh) when (spot) {
                    ShortsSpot.SUBSCRIBE -> { spot = ShortsSpot.LIKE }
                    else -> advance(previous = false)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (fresh) spot = when (spot) {
                    ShortsSpot.VIDEO -> ShortsSpot.SUBSCRIBE
                    ShortsSpot.LIKE -> ShortsSpot.COMMENTS
                    ShortsSpot.COMMENTS -> ShortsSpot.DOWNLOAD
                    ShortsSpot.DOWNLOAD -> ShortsSpot.MORE
                    else -> spot
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (fresh) spot = when (spot) {
                    ShortsSpot.SUBSCRIBE, ShortsSpot.LIKE -> ShortsSpot.VIDEO
                    ShortsSpot.COMMENTS -> ShortsSpot.LIKE
                    ShortsSpot.DOWNLOAD -> ShortsSpot.COMMENTS
                    ShortsSpot.MORE -> ShortsSpot.DOWNLOAD
                    ShortsSpot.VIDEO -> ShortsSpot.VIDEO
                }
                return true
            }
        }
        return false
    }

    Dialog(
        onDismissRequest = {
            when {
                sheet != ShortsSheet.NONE -> sheet = ShortsSheet.NONE
                spot != ShortsSpot.VIDEO -> spot = ShortsSpot.VIDEO
                else -> onClose()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        // No screen saver while a video is open; remote presses here count as activity.
        com.nuvio.tv.ui.screens.ambient.AmbientWatchingWindow(watching = true)
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        LaunchedEffect(sheet) { if (sheet == ShortsSheet.NONE) muiTakeFocus(rootFocus, 30L) }
        // The background is the app theme's own (the same one the Modern pages draw), not a picture from the Short.
        BoxWithConstraints(Modifier.fillMaxSize().muiScreenBackground()) {
            val frameHeight = maxHeight * 0.92f
            val frameWidth = frameHeight * ratio
            val frameCentre = maxWidth * 0.46f
            val frameStart = frameCentre - frameWidth / 2
            val infoStart = frameStart + frameWidth + 36.dp
            val infoWidth = (maxWidth - infoStart - 48.dp).coerceAtLeast(180.dp)

            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = frameStart)
                    .size(frameWidth, frameHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        createVideoPlayerView(ctx).apply {
                            this.player = player
                            onResume()
                        }
                    },
                    onRelease = { it.onPause(); it.player = null }
                )
                // Covers the picture until the new Short's first frame is up, then fades away.
                if (enter.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = enter.value }.background(Color.Black))
                if (paused && failure == null && !navigation.waiting && !refreshing) {
                    Box(
                        Modifier.align(Alignment.Center).size(72.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                    }
                }
                if (navigation.waiting || refreshing || (slowStart && !firstFrame && failure == null)) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = Color.White, modifier = Modifier.align(Alignment.Center).size(40.dp)
                    )
                }
                failure?.let {
                    LiveText(
                        stringResource(R.string.nutube_play_failed) + " ($it)",
                        size = 13.sp, color = Color.White, maxLines = 4,
                        modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f)).padding(14.dp)
                    )
                }
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White))
                }
            }

            // Title, channel, Subscribe and the buttons, beside the Short (lower half, like YouTube).
            val about = info.info
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = infoStart, bottom = maxHeight * 0.1f)
                    .width(infoWidth)
                    .graphicsLayer {
                        // The details slide in the way the Short came: from below for Down, from above for Up.
                        val shift = enter.value * 60.dp.toPx()
                        translationY = if (fromBelow) shift else -shift
                        alpha = 1f - enter.value
                    },
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LiveText(
                    about?.title?.takeIf { it.isNotBlank() } ?: video.title,
                    size = 22.sp, weight = FontWeight.Bold, color = Mui.Text, maxLines = 3
                )
                val channel = about?.author?.takeIf { it.isNotBlank() }
                if (channel != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (about?.authorImage != null) {
                        AsyncImage(
                            model = about?.authorImage, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f))
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    LiveText(channel, size = 15.sp, weight = FontWeight.SemiBold, color = Mui.Text)
                }
                val subscribed = about?.subscribed == true
                ShortsButton(
                    icon = if (subscribed) null else Icons.Default.Add,
                    label = stringResource(if (subscribed) R.string.nutube_subscribed else R.string.nutube_subscribe),
                    focused = spot == ShortsSpot.SUBSCRIBE
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val liked = about?.liked == true
                    ShortsButton(
                        icon = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        label = about?.likeCount?.takeIf { it.isNotBlank() } ?: stringResource(R.string.nutube_like),
                        focused = spot == ShortsSpot.LIKE,
                        on = liked,
                        iconOnly = about?.likeCount.isNullOrBlank()
                    )
                    ShortsButton(
                        icon = Icons.AutoMirrored.Filled.Comment,
                        label = stringResource(R.string.nutube_comments),
                        focused = spot == ShortsSpot.COMMENTS,
                        iconOnly = true
                    )
                    val saved = rememberVideoDownloaded(video.videoId)
                    ShortsButton(
                        icon = if (saved) Icons.Default.DownloadDone else Icons.Default.Download,
                        label = stringResource(if (saved) R.string.nutube_downloaded else R.string.nutube_download),
                        focused = spot == ShortsSpot.DOWNLOAD,
                        on = saved,
                        iconOnly = true
                    )
                    ShortsButton(
                        icon = Icons.Default.MoreVert,
                        label = stringResource(R.string.nutube_video_actions),
                        focused = spot == ShortsSpot.MORE,
                        iconOnly = true
                    )
                }
                info.message?.takeIf { sheet == ShortsSheet.NONE }?.let {
                    LiveText(it, size = 13.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 2)
                }
            }

            // The remote's one spot while no panel is open.
            Box(
                Modifier.fillMaxSize()
                    .focusRequester(rootFocus)
                    .onKeyEvent { onRemote(it.nativeKeyEvent) }
                    .focusable()
            )

            when (sheet) {
                ShortsSheet.NONE -> Unit
                ShortsSheet.DOWNLOAD -> NuTubeDownloadSheet(
                    YtDownloadTarget(
                        videoId = video.videoId,
                        title = info.info?.title?.takeIf { it.isNotBlank() } ?: video.title,
                        channel = info.info?.author?.takeIf { it.isNotBlank() },
                        channelId = info.info?.channelId,
                        thumbnail = video.poster,
                        durationSec = (player.duration.takeIf { it > 0L } ?: 0L).div(1000L).toInt(),
                    ),
                    feed,
                ) { sheet = ShortsSheet.NONE }
                ShortsSheet.COMMENTS, ShortsSheet.MORE -> YouTubePlayerPanel(
                    video.videoId, details,
                    onClose = { sheet = ShortsSheet.NONE },
                    onOpenChannel = { id, name -> feed.openChannel(id, name); onClose() },
                    onPlayVideo = { item -> feed.activate(item, info.related, ::switch) },
                    onSeekTo = { position -> player.seekTo(position); sheet = ShortsSheet.NONE },
                    onNotInterested = { feed.notInterested(video.videoId) },
                    startInComments = sheet == ShortsSheet.COMMENTS
                )
            }
        }
    }
}

/** A Shorts button: a round pill with an icon, and a label unless [iconOnly]. */
@Composable
private fun ShortsButton(icon: ImageVector?, label: String, focused: Boolean, on: Boolean = false, iconOnly: Boolean = false) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(22.dp)
    val bg = if (focused) colors.FocusBackground else Color.White.copy(alpha = 0.12f)
    val tint = if (on) Mui.Live else colors.TextPrimary
    Row(
        Modifier.height(44.dp)
            .background(bg, shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .padding(horizontal = if (iconOnly) 11.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) Icon(icon, contentDescription = if (iconOnly) label else null, tint = tint, modifier = Modifier.size(22.dp))
        if (!iconOnly) LiveText(label, size = 14.sp, weight = if (focused) FontWeight.Bold else FontWeight.SemiBold, color = colors.TextPrimary)
    }
}
