/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.mui.muiTakeFocus
import com.nuvio.tv.ui.screens.player.PlaybackTimelineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createVideoPlayerView(context: Context): PlayerView {
    val view = LayoutInflater.from(context).inflate(R.layout.nuvio_videos_player, null) as PlayerView
    // The play bar is drawn in Compose (NuTubePlayBar). The view only shows the picture, the subtitles and the
    // buffering spinner, and it never takes the remote, so nothing in it can pull the highlight away.
    view.useController = false
    view.isFocusable = false
    view.isFocusableInTouchMode = false
    view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
    return view
}

/** Back with nothing showing over the video. A paused video also goes back to NuTube's Home. */
internal fun handleVideoBack(player: Player, onHome: () -> Unit, onClose: () -> Unit) {
    val paused = !player.playWhenReady &&
        (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
    if (paused) onHome()
    onClose()
}

/** Which links a live stream is on, for reports. Never the links themselves. */
private fun reportLiveLinks(video: YtPlayable) = com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
    "NuTube live: client ${video.clientName ?: "unknown"}, ${if (video.livePieces) "own pieces" else "live playlist"}"
)

/** Keep signed media URLs and temporary manifests out of navigation, recordings and cloud progress. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoPlayer(
    video: YtPlayable,
    feed: YouTubeViewModel,
    details: YouTubePlayerViewModel,
    onPlay: (YtPlayable) -> Unit,
    onClose: () -> Unit
) = key(video.videoId, video.lookedUpAt) {
    val context = LocalContext.current
    val display = LocalView.current.display
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var chat by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(true) }
    val navigation = rememberVideoNavigation(video.videoId)
    val scope = rememberCoroutineScope()
    val recovery = remember { HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES, live = video.isLive) }
    // The links playing now: the video's own, or the newest ones that replaced them.
    var playing by remember(video) { mutableStateOf(video) }
    var refreshing by remember { mutableStateOf(false) }
    val info by details.state.collectAsState()
    var appearance by remember { mutableStateOf(loadChatAppearance(context)) }
    var looping by remember { mutableStateOf(false) }
    var captionLanguage by remember { mutableStateOf<String?>(null) }
    // What is showing over the video. The remote stays on one spot ([rootFocus]) while no pop-up is open; the bar
    // only shows which of its buttons is highlighted ([barFocus]), so it can never lose the remote.
    var sheet by remember { mutableStateOf(PlayerSheet.NONE) }
    var bar by remember { mutableStateOf(false) }
    var barFocus by remember { mutableStateOf(BarButton.PLAY) }
    // The gear's pop-up: a pop-up opened from it goes back to it, on the line that opened it.
    var fromSettings by remember { mutableStateOf(false) }
    var settingsAt by remember { mutableIntStateOf(0) }
    // A like, subscribe… was just pressed on the bar: its answer shows above the seek line for a moment.
    var answering by remember { mutableStateOf(false) }
    var onSeek by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Long?>(null) }
    var lastKeyAt by remember { mutableLongStateOf(0L) }
    var lastStepAt by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var jumpTotal by remember { mutableLongStateOf(0L) }
    var jumpAt by remember { mutableLongStateOf(0L) }
    var jumpShown by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(BarTimeline(0L, 0L, 0L)) }
    var speed by remember { mutableFloatStateOf(1f) }
    var videoHeight by remember { mutableIntStateOf(0) }
    /** An upright video: its quality limit counts the width. Known once its tracks are. */
    var upright by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(YouTubeSettings.preferredHeight(context)) }
    val rootFocus = remember { FocusRequester() }
    // A live stream can be gone back in as far as YouTube keeps it (known once it plays).
    var liveSpot by remember { mutableStateOf<LiveSpot?>(null) }
    val canSeek = !video.isLive || liveSpot?.seekable == true
    val behindLive = liveSpot?.takeIf { it.seekable && !it.atLive }?.behind
    // The suggestions under the bar (their tops always peek out below the buttons): open, and the card the remote is on.
    var more by remember { mutableStateOf(false) }
    var moreAt by remember { mutableIntStateOf(0) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(
                // A saved copy is a file here, on a drive or behind the app's own network-folder link.
                if (video.saved) androidx.media3.datasource.DefaultDataSource.Factory(context) else videoDataSource(video.headers)
            ))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
    }
    val sponsor = remember { if (video.isLive) null else SponsorBlockSession(context, video.videoId) }
    /** Puts the live stream on from the links playing now. */
    fun openLiveStream() {
        val item = MediaItem.Builder().setUri(playing.url)
            .apply { if (playing.url.contains("m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        player.setMediaSource(DefaultMediaSourceFactory(videoDataSource(playing.headers)).createMediaSource(item))
        player.prepare()
    }
    val live = remember {
        if (!video.isLive) null else LiveSeek(
            player, scope,
            // Its own pieces already reach as far back as YouTube keeps them.
            loadRewind = { if (playing.livePieces) null else feed.liveRewind(video.videoId) },
            openLive = ::openLiveStream,
            openRewind = { source, at -> player.setMediaItem(MediaItem.fromUri(source.url), at); player.prepare() },
        )
    }
    fun save() {
        if (video.isLive || player.duration <= 0) return
        YouTubeProgress.record(context, YouTubeProgress.ID_PREFIX + video.videoId,
            player.currentPosition, player.duration, video.title, info.info?.author, video.poster)
    }
    fun switch(next: YtPlayable) {
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onPlay(next)
    }
    fun advance(previous: Boolean = false) {
        if (navigation.waiting || !active || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (refreshing) {
            recovery.cancel()
            refreshing = false
            failure = player.playerError?.errorCodeName
        }
        val unavailable = {
            if (active && player.playbackState == Player.STATE_ENDED) onClose()
        }
        navigation.start {
            if (previous) feed.playPrevious(video.videoId, ::switch, unavailable)
            else feed.playNext(video.videoId, ::switch, unavailable)
        }
    }
    fun retryPlayback() {
        if (refreshing) return
        if (video.saved) {
            failure = null
            player.prepare()
            player.play()
            return
        }
        val position = player.currentPosition.coerceAtLeast(0L)
        refreshing = true
        scope.launch {
            val fresh = feed.refreshForRetry(playing)
            if (!active) return@launch
            refreshing = false
            if (fresh == null) return@launch
            if (live != null) {
                failure = null
                playing = fresh
                reportLiveLinks(fresh)
                live.reopen()
                player.play()
                return@launch
            }
            val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
                .createMediaSource(MediaItem.fromUri(fresh.url))
            failure = null
            playing = fresh
            player.setMediaSource(source, position)
            player.prepare()
            player.play()
        }
    }

    fun prepare() {
        if (video.isLive) {
            reportLiveLinks(playing)
            openLiveStream()
        } else {
            player.setMediaItem(MediaItem.fromUri(video.url), if (video.fromStart) 0L else YouTubeProgress.resumeMs(context, video.videoId))
            player.prepare()
        }
        player.playWhenReady = true
        live?.start()
    }
    DisposableEffect(player) {
        val maxHeight = YouTubeSettings.effectivePreferredHeight(context)
        val mimeOrder = YouTubeSettings.codecMimeOrder(context)
        val report = VideoPlaybackReport(YouTubeSettings.codecPreference(context), mimeOrder.first(), display, video.clientName)
        val listener = object : Player.Listener {
            override fun onPlaybackParametersChanged(parameters: androidx.media3.common.PlaybackParameters) {
                speed = parameters.speed
                if (active && !video.isLive) YouTubeSettings.setPlaybackSpeed(context, parameters.speed)
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                captionLanguage = tracks.groups.firstNotNullOfOrNull { group ->
                    if (group.type != C.TRACK_TYPE_TEXT) null else
                        (0 until group.length).firstOrNull(group::isTrackSelected)?.let { group.getTrackFormat(it).language }
                }?.takeIf { YouTubeMpdServer.hasTranslatedTrack(video.videoId, it) }
                tracksVersion++
                val nowUpright = tracks.hasUprightVideo()
                if (active && !tracks.isEmpty && nowUpright != upright) {
                    upright = nowUpright
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .limitQuality(YouTubeSettings.effectivePreferredHeight(context), upright).build()
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) sponsor?.startOver()
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                videoHeight = videoSize.height
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
                // A paused video keeps its bar up, as the old controls did. It comes up on Play, as it does on OK.
                if (!playWhenReady && active) {
                    if (!bar) barFocus = BarButton.PLAY
                    bar = true
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (active && live?.onError(error) == true) return
                fun showFailure() {
                    refreshing = false
                    // Opening it again must not get the links that just failed.
                    if (!video.saved) feed.forgetLinks(video.videoId)
                    failure = error.mediaHttpStatus()?.let { "HTTP $it" } ?: error.errorCodeName
                }
                val started = recovery.attempt(
                    scope, error, player.currentPosition,
                    eligible = active && !navigation.waiting && !video.saved && player.playWhenReady,
                    // Refused links: another client. Links that work but don't play: this client's live playlist.
                    refresh = {
                        feed.refreshPlayback(playing, playlistOnly = playing.livePieces && error.mediaHttpStatus() !in setOf(403, 410))
                    },
                    current = { active && !navigation.waiting },
                    resume = { fresh, position ->
                        playing = fresh
                        report.clientName = fresh.clientName ?: "unknown"
                        if (live != null) {
                            reportLiveLinks(fresh)
                            live.reopen()
                        } else {
                            val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
                                .createMediaSource(MediaItem.fromUri(fresh.url))
                            player.setMediaSource(source, position)
                            player.prepare()
                        }
                        refreshing = false
                    },
                    failed = ::showFailure
                )
                if (started) refreshing = true else showFailure()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && active) live?.onReady()
                if (state != Player.STATE_ENDED || !active) return
                if (live?.onEnded() == true) return
                // The stream is over: its LIVE card goes from the page too.
                if (video.isLive) feed.liveEnded(video.videoId)
                if (!video.isLive && YouTubeSettings.autoplayNext(context)) advance() else onClose()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { player.pause(); save() }
        }
        lifecycle.addObserver(observer)
        player.addListener(listener)
        player.addAnalyticsListener(report)
        player.setVideoFrameMetadataListener(report)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredVideoMimeTypes(*mimeOrder.toTypedArray())
            .limitQuality(maxHeight, upright)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !YouTubeSettings.autoSubtitles(context))
            .setPreferredTextLanguages(*feed.subtitleLanguages.toTypedArray())
            .build()
        val boost = applyNuTubeVolume(context, player, YouTubeSettings.volumeOffsetDb(context))
        if (!video.isLive) player.setPlaybackSpeed(YouTubeSettings.playbackSpeed(context).coerceIn(NUTUBE_SPEEDS.first(), NUTUBE_SPEEDS.last()))
        if (!video.isLive) YouTubeStoryboards.ensure(video.videoId)
        details.load(video.videoId)
        prepare()
        onDispose {
            active = false
            recovery.cancel()
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.clearVideoFrameMetadataListener(report)
            player.removeAnalyticsListener(report)
            report.finish()
            save()
            details.stopChat()
            SponsorBlockUi.clear()
            boost?.release()
            player.release()
            YouTubeStoryboards.clear(video.videoId)
        }
    }
    LaunchedEffect(chat, info.info?.liveChatKey) {
        if (chat) details.startChat() else details.stopChat()
    }

    // ---- the play bar's state
    fun refreshTime() {
        if (live != null) {
            val spot = live.spot()
            liveSpot = spot
            val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
            time = BarTimeline(spot.position, spot.total, (spot.position + ahead).coerceAtMost(spot.total))
            return
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        time = BarTimeline(player.currentPosition.coerceAtLeast(0L), duration, player.bufferedPosition.coerceAtLeast(0L))
    }
    fun togglePlay() {
        if (player.playWhenReady) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            player.play()
        }
    }
    /** Jumps [delta] from where the video is. [tag]: the bar is hidden, so show how far on the jump tag. */
    fun jump(delta: Long, tag: Boolean) {
        if (!canSeek) return
        if (live != null) live.jump(delta)
        else {
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        var target = (player.currentPosition + delta).coerceAtLeast(0L)
        if (duration != null) target = target.coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
        player.seekTo(target)
        }
        refreshTime()
        if (tag) {
            val now = SystemClock.uptimeMillis()
            // Presses in a row add up (+30, +60 forward; -10, -20 back); turning round starts again.
            jumpTotal = if (jumpShown && now - jumpAt < 1_600L && (jumpTotal >= 0L) == (delta >= 0L)) jumpTotal + delta else delta
            jumpAt = now
            jumpShown = true
        }
    }
    fun showBar() {
        if (!bar) {
            barFocus = BarButton.PLAY
            onSeek = false
            pending = null
            more = false
            moreAt = 0
        }
        bar = true
        refreshTime()
    }
    fun hideBar() {
        bar = false
        onSeek = false
        pending = null
        more = false
        answering = false
    }
    /** Closes the pop-up, back to the gear's when it was opened from there. */
    fun closeSheet() {
        sheet = if (fromSettings) PlayerSheet.SETTINGS else PlayerSheet.NONE
        fromSettings = false
    }
    /** Does something about the video on YouTube and shows what came of it on the bar. */
    fun act(action: () -> Unit) {
        details.clearMessage()
        answering = true
        if (info.info != null) action()
        else if (!info.loading) details.say(context.getString(R.string.nutube_details_failed))
    }
    val suggestions = remember(info.related) { info.related.filter { it.kind == YtKind.VIDEO && it.videoId != null } }
    /** Left / Right on the seek line: 10 seconds a press; held, 30 seconds and then a minute at a time. */
    fun step(forward: Boolean, k: KeyEvent) {
        val duration = (if (live != null) time.duration else player.duration).takeIf { it != C.TIME_UNSET && it > 0L } ?: return
        val now = SystemClock.uptimeMillis()
        if (k.repeatCount > 0 && now - lastStepAt < 110L) return
        lastStepAt = now
        val held = k.eventTime - k.downTime
        val size = when {
            k.repeatCount == 0 || held < 1_500L -> 10_000L
            held < 4_000L -> 30_000L
            else -> 60_000L
        }
        val from = pending ?: if (live != null) time.position else player.currentPosition
        // A live stream's line ends at the live moment, so the marker may go right to it.
        val last = if (live != null) duration else (duration - 1_000L).coerceAtLeast(0L)
        pending = (from + if (forward) size else -size).coerceIn(0L, last)
    }

    val offLabel = stringResource(R.string.mpb_off)
    val unnamed: (Int) -> String = { n -> context.getString(R.string.nutube_track_n, n) }
    val captions = remember(tracksVersion, offLabel) { captionChoices(player, offLabel, unnamed) }
    val audio = remember(tracksVersion) { audioChoices(player, unnamed) }
    val captionsOn = captions.drop(1).any { it.selected }
    val downloaded = rememberVideoDownloaded(video.videoId)
    val about = info.info
    val hasChannel = about?.channelId != null
    // Shown while the details load, so the bar doesn't change under the highlight; gone when there is no text.
    val hasDescription = about == null || !about.description.isNullOrBlank()
    val buttons = remember(captions.isNotEmpty(), video.isLive, canSeek, behindLive != null, hasChannel, hasDescription) {
        buildList {
            if (hasChannel) add(BarButton.CHANNEL)
            if (hasDescription) add(BarButton.DESCRIPTION)
            add(BarButton.SUBSCRIBE)
            if (canSeek) add(BarButton.BACK)
            add(BarButton.PREVIOUS)
            add(BarButton.PLAY)
            add(BarButton.NEXT)
            if (canSeek) add(BarButton.FORWARD)
            if (behindLive != null) add(BarButton.GO_LIVE)
            add(BarButton.LIKE)
            add(BarButton.DISLIKE)
            add(if (video.isLive) BarButton.CHAT else BarButton.COMMENTS)
            add(BarButton.SAVE)
            if (!video.isLive) add(BarButton.DOWNLOAD)
            if (captions.isNotEmpty()) add(BarButton.CAPTIONS)
            add(BarButton.SETTINGS)
        }
    }
    val focusShown = barFocus.takeIf { it in buttons } ?: BarButton.PLAY

    fun press(b: BarButton) {
        when (b) {
            BarButton.CHANNEL -> about?.channelId?.let { feed.openChannel(it, about.author); onClose() }
            BarButton.DESCRIPTION -> sheet = PlayerSheet.DESCRIPTION
            BarButton.SUBSCRIBE -> act { details.toggleSubscribe() }
            BarButton.PLAY -> togglePlay()
            BarButton.GO_LIVE -> { live?.goLive(); refreshTime(); barFocus = BarButton.PLAY }
            BarButton.BACK -> jump(-NUTUBE_BACK_MS, tag = false)
            BarButton.FORWARD -> jump(NUTUBE_FORWARD_MS, tag = false)
            BarButton.PREVIOUS -> advance(previous = true)
            BarButton.NEXT -> advance()
            BarButton.LIKE -> act { details.toggleLike() }
            BarButton.DISLIKE -> act { details.toggleDislike() }
            BarButton.COMMENTS -> act { answering = false; sheet = PlayerSheet.COMMENTS }
            BarButton.CHAT -> chat = !chat
            // Signed out, there are no playlists to wait for: this only says to sign in.
            BarButton.SAVE -> act {
                if (info.signedIn) { answering = false; sheet = PlayerSheet.PLAYLISTS }
                details.loadPlaylists()
            }
            BarButton.CAPTIONS -> sheet = PlayerSheet.CAPTIONS
            BarButton.DOWNLOAD -> sheet = PlayerSheet.DOWNLOAD
            BarButton.SETTINGS -> { settingsAt = 0; sheet = PlayerSheet.SETTINGS }
        }
    }

    /** The remote while no pop-up is open (see CONTROLS.md, "NuTube player"). */
    fun onRemote(k: KeyEvent): Boolean {
        val down = k.action == KeyEvent.ACTION_DOWN
        val fresh = down && k.repeatCount == 0
        if (down) lastKeyAt = SystemClock.uptimeMillis()
        when (k.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (fresh) togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (fresh) player.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (fresh) player.pause(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) jump(NUTUBE_FORWARD_MS, tag = !bar); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) jump(-NUTUBE_BACK_MS, tag = !bar); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (fresh) advance(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (fresh) advance(previous = true); return true }
            KeyEvent.KEYCODE_CAPTIONS -> {
                if (fresh) {
                    if (video.isLive) chat = !chat
                    else if (captions.isNotEmpty()) sheet = PlayerSheet.CAPTIONS
                }
                return true
            }
            KeyEvent.KEYCODE_MENU -> { if (fresh) showBar(); return true }
            KeyEvent.KEYCODE_INFO -> { if (fresh) sheet = PlayerSheet.DETAILS; return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (!fresh) return true
                when {
                    failure != null -> retryPlayback()
                    !bar && SponsorBlockUi.isShowing -> SponsorBlockUi.accept()
                    !bar -> showBar()
                    more -> suggestions.getOrNull(moreAt)?.let { feed.activate(it, info.related, ::switch) }
                    onSeek -> pending?.let {
                        if (live != null) live.goTo(time.duration - it) else player.seekTo(it)
                        pending = null
                        refreshTime()
                    }
                    else -> press(focusShown)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!down) return true
                val right = k.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                when {
                    !bar -> {
                        // Held: one jump every quarter second, not one for every key repeat.
                        val now = SystemClock.uptimeMillis()
                        if (k.repeatCount == 0 || now - lastStepAt >= 250L) {
                            lastStepAt = now
                            jump(if (right) NUTUBE_FORWARD_MS else -NUTUBE_BACK_MS, tag = true)
                        }
                    }
                    more -> if (suggestions.isNotEmpty()) moreAt = (moreAt + if (right) 1 else -1).coerceIn(0, suggestions.lastIndex)
                    onSeek -> step(right, k)
                    else -> {
                        val i = buttons.indexOf(focusShown)
                        barFocus = buttons[(i + if (right) 1 else -1).coerceIn(0, buttons.lastIndex)]
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (fresh) when {
                    !bar -> showBar()
                    more -> { more = false; moreAt = 0 }
                    !onSeek && canSeek && time.duration > 0L -> { onSeek = true; pending = null }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (fresh) when {
                    !bar -> showBar()
                    onSeek -> { onSeek = false; pending = null }
                    !more -> {
                        more = true
                        if (info.related.isEmpty() && !info.relatedLoading) details.loadRelated()
                    }
                }
                return true
            }
        }
        return false
    }

    // The bar's clock and the jump tag follow the video four times a second while they show.
    LaunchedEffect(bar, jumpShown) {
        while (bar || jumpShown) {
            refreshTime()
            delay(250L)
        }
    }
    // The bar hides itself 5 seconds after the last key while the video plays (never while paused or seeking).
    // The suggestions stay three times as long: reading them takes a while.
    LaunchedEffect(bar, lastKeyAt, paused, sheet, pending, more) {
        if (!bar || paused || sheet != PlayerSheet.NONE || pending != null) return@LaunchedEffect
        delay(if (more) 15_000L else 5_000L)
        hideBar()
    }
    // The cards that peek out under the buttons, asked for whenever the bar comes up (pausing brings it up too).
    LaunchedEffect(bar) {
        if (bar && info.related.isEmpty() && !info.relatedLoading) details.loadRelated()
    }
    LaunchedEffect(answering, info.message) {
        if (!answering || info.message == null) return@LaunchedEffect
        delay(4_000L)
        answering = false
        details.clearMessage()
    }
    LaunchedEffect(jumpAt) {
        if (!jumpShown) return@LaunchedEffect
        delay(1_600L)
        jumpShown = false
    }
    // The picture of the spot the seek marker is on.
    val storyboardVersion by YouTubeStoryboards.version.collectAsState()
    val storyboard = remember(video.videoId, storyboardVersion) { if (!video.isLive) YouTubeStoryboards.get(video.videoId) else null }
    val frames = remember(storyboard) { storyboard?.let { openYouTubeStoryboardFrameSource(context, it, video.videoId) } }
    DisposableEffect(frames) { onDispose { frames?.close() } }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(frames, pending) {
        val at = pending
        if (at == null) { preview = null; return@LaunchedEffect }
        delay(65L)
        preview = withContext(Dispatchers.IO) { runCatching { frames?.frameAt(at, 400) }.getOrNull() }
    }
    // Sponsor skipping, saving where you are and the Up next card keep going whatever is open over the video.
    var timeline by remember { mutableStateOf(PlaybackTimelineState()) }
    LaunchedEffect(player) {
        var lastSaved = player.currentPosition
        while (true) {
            // Whether there's something to go back to, and whether it plays live; the bar follows the rest itself.
            if (live != null) live.spot().let { now ->
                val shown = liveSpot
                if (shown == null || shown.seekable != now.seekable || shown.atLive != now.atLive) liveSpot = now
            }
            if (player.isPlaying) {
                val position = player.currentPosition
                sponsor?.onPosition(position) { player.seekTo(it) }
                if (kotlin.math.abs(position - lastSaved) >= 10_000L) {
                    save()
                    lastSaved = position
                }
                if (!video.isLive && player.duration > 0L && player.duration - position < 90_000) {
                    timeline = PlaybackTimelineState(position, player.duration)
                } else if (timeline.duration > 0L) timeline = PlaybackTimelineState()
            }
            delay(if (player.isPlaying) 500 else 1000)
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                sheet != PlayerSheet.NONE -> closeSheet()
                more -> { more = false; moreAt = 0 }
                pending != null -> pending = null
                bar -> hideBar()
                navigation.waiting || refreshing || failure != null -> onClose()
                else -> handleVideoBack(player, onHome = {
                    val page = feed.state.value
                    if (page.tab != YtTab.HOME || page.subTitle != null || feed.canGoBack) {
                        feed.selectTab(YtTab.HOME)
                    }
                }, onClose = onClose)
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        // The player already fills the screen. Avoid a separate system dim layer for the
        // lifetime of the video, even when its bar is hidden.
        // No screen saver while a video is open; remote presses here count as activity.
        com.nuvio.tv.ui.screens.ambient.AmbientWatchingWindow(watching = true)
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        // With no pop-up open, the remote always comes back to the player (keeps trying until it lands, so a pop-up
        // that closes while the screen is still busy can't leave the remote on nothing).
        LaunchedEffect(sheet) { if (sheet == PlayerSheet.NONE) muiTakeFocus(rootFocus, 30L) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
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
            if (chat) YouTubeChatOverlay(details, appearance)
            TranslatedLines(player, video.videoId, captionLanguage)
            Box(
                Modifier.fillMaxSize()
                    .focusRequester(rootFocus)
                    .onKeyEvent { onRemote(it.nativeKeyEvent) }
                    .focusable()
            ) {
                if (sheet == PlayerSheet.NONE && !bar) SponsorSkipCard()
                if (sheet == PlayerSheet.NONE && timeline.duration > 0L) YouTubeUpNext(video.videoId, feed, timeline, looping = looping)
                // The bar runs left to right in every language: Right goes forward, and to the button on the right.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                if (bar) {
                    NuTubePlayBar(
                        title = about?.title?.takeIf { it.isNotBlank() } ?: video.title,
                        channel = about?.author,
                        avatar = about?.authorImage,
                        subscribers = about?.subscribers,
                        meta = listOfNotNull(about?.viewCount, about?.publishedDate).joinToString("  ·  "),
                        live = video.isLive,
                        paused = paused,
                        buttons = buttons,
                        focused = focusShown,
                        seekFocused = onSeek,
                        canSeek = canSeek,
                        time = time,
                        pending = pending,
                        sponsor = sponsor?.shownSegments().orEmpty(),
                        chapters = about?.chapters.orEmpty(),
                        preview = preview,
                        qualityChip = videoHeight.takeIf { it > 0 }?.let { "${it}p" },
                        captionsOn = captionsOn,
                        chatOn = chat,
                        liked = about?.liked == true,
                        disliked = about?.disliked == true,
                        likeCount = about?.likeCount,
                        subscribed = about?.subscribed == true,
                        message = info.message.takeIf { answering },
                        downloaded = downloaded,
                        behindLiveMs = behindLive,
                        suggestions = suggestions,
                        suggestionsLoading = info.relatedLoading,
                        browsing = more,
                        suggestion = moreAt,
                    )
                } else if (jumpShown) {
                    NuTubeJumpTag(jumpTotal, time, if (video.isLive) behindLive ?: 0L else null)
                }
                }
                if (failure != null || navigation.waiting || refreshing) Text(
                    if (failure != null) stringResource(R.string.nutube_playback_stopped, failure.orEmpty()) else stringResource(R.string.mui_loading),
                    color = Color.White, modifier = Modifier.align(Alignment.Center).background(Color.Black).padding(16.dp)
                )
            }
            when (sheet) {
                PlayerSheet.DETAILS -> YouTubePlayerPanel(video.videoId, details,
                    onClose = { sheet = PlayerSheet.NONE },
                    onOpenChannel = { id, name -> feed.openChannel(id, name); onClose() },
                    onPlayVideo = { item -> feed.activate(item, info.related, ::switch) },
                    onSeekTo = { position -> if (!video.isLive) player.seekTo(position); sheet = PlayerSheet.NONE },
                    onNotInterested = { feed.notInterested(video.videoId) })
                PlayerSheet.DESCRIPTION, PlayerSheet.COMMENTS, PlayerSheet.PLAYLISTS, PlayerSheet.CHAPTERS -> YouTubePlayerPanel(
                    video.videoId, details,
                    onClose = ::closeSheet,
                    onOpenChannel = { id, name -> feed.openChannel(id, name); onClose() },
                    onSeekTo = { position ->
                        if (!video.isLive) player.seekTo(position)
                        fromSettings = false
                        sheet = PlayerSheet.NONE
                    },
                    only = when (sheet) {
                        PlayerSheet.COMMENTS -> PanelPage.COMMENTS
                        PlayerSheet.PLAYLISTS -> PanelPage.PLAYLISTS
                        PlayerSheet.CHAPTERS -> PanelPage.CHAPTERS
                        else -> PanelPage.DESCRIPTION
                    })
                PlayerSheet.SETTINGS -> {
                    val openSheet: (PlayerSheet) -> Unit = { fromSettings = true; sheet = it }
                    val on = stringResource(R.string.mpb_on)
                    val off = stringResource(R.string.mpb_off)
                    val hiddenDone = stringResource(R.string.nutube_not_interested_done)
                    val rows = mutableListOf<PlayerSetting>()
                    rows += PlayerSetting(stringResource(R.string.mpb_quality), if (quality <= 0) stringResource(R.string.mpb_auto) else "${quality}p") { openSheet(PlayerSheet.QUALITY) }
                    if (!video.isLive) rows += PlayerSetting(
                        stringResource(R.string.cd_playback_speed), if (speed == 1f) stringResource(R.string.player_speed_normal) else speedText(speed)
                    ) { openSheet(PlayerSheet.SPEED) }
                    if (audio.isNotEmpty()) rows += PlayerSetting(stringResource(R.string.mpb_audio), audio.firstOrNull { it.selected }?.label) { openSheet(PlayerSheet.AUDIO) }
                    if (!video.isLive && !about?.chapters.isNullOrEmpty()) rows += PlayerSetting(
                        stringResource(R.string.nutube_chapters), about?.chapters?.size?.toString()
                    ) { openSheet(PlayerSheet.CHAPTERS) }
                    if (!video.isLive) rows += PlayerSetting(stringResource(R.string.nutube_loop), if (looping) on else off) {
                        looping = !looping
                        player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    }
                    if (video.isLive) {
                        rows += PlayerSetting(stringResource(R.string.nutube_chat_appearance)) { openSheet(PlayerSheet.CHAT_STYLE) }
                        // The bar has the live chat; a stream can have comments as well.
                        if (!about?.commentsKey.isNullOrBlank()) rows += PlayerSetting(stringResource(R.string.nutube_comments)) { openSheet(PlayerSheet.COMMENTS) }
                    }
                    rows += PlayerSetting(stringResource(R.string.nutube_not_interested)) {
                        sheet = PlayerSheet.NONE
                        feed.notInterested(video.videoId)
                        act { details.say(hiddenDone) }
                    }
                    if (hasChannel) rows += PlayerSetting(stringResource(R.string.nutube_hide_channel)) {
                        sheet = PlayerSheet.NONE
                        act { details.hideChannel() }
                    }
                    NuTubeSettingsSheet(rows, settingsAt, onPicked = { settingsAt = it }, onClose = { sheet = PlayerSheet.NONE })
                }
                PlayerSheet.CHAT_STYLE -> YouTubeChatSettingsPanel(appearance, {
                    appearance = it
                    saveChatAppearance(it, context)
                }, ::closeSheet)
                PlayerSheet.CAPTIONS -> NuTubeChoiceSheet(stringResource(R.string.iptv_player_captions), captions, ::closeSheet)
                // Picking something in a pop-up opened from the gear closes both; Back goes back to the gear.
                PlayerSheet.AUDIO -> NuTubeChoiceSheet(stringResource(R.string.mpb_audio), audio.map { c ->
                    SheetChoice(c.label, c.selected) { c.apply(); fromSettings = false }
                }, ::closeSheet)
                PlayerSheet.QUALITY -> {
                    val auto = stringResource(R.string.mpb_auto)
                    val heights = YouTubeSettings.qualityCycle(context).distinct()
                    val ordered = heights.filter { it <= 0 } + heights.filter { it > 0 }.sortedDescending()
                    NuTubeChoiceSheet(stringResource(R.string.mpb_quality), ordered.map { h ->
                        SheetChoice(if (h <= 0) auto else "${h}p", h == quality) {
                            YouTubeSettings.onUserSelectedQuality(context, h)
                            YouTubeSettings.setPreferredHeight(context, h)
                            quality = h
                            fromSettings = false
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .limitQuality(YouTubeSettings.effectivePreferredHeight(context), upright).build()
                        }
                    }, ::closeSheet)
                }
                PlayerSheet.SPEED -> {
                    val normal = stringResource(R.string.player_speed_normal)
                    NuTubeChoiceSheet(stringResource(R.string.cd_playback_speed), NUTUBE_SPEEDS.map { s ->
                        SheetChoice(if (s == 1f) normal else speedText(s), s == speed) { player.setPlaybackSpeed(s); fromSettings = false }
                    }, ::closeSheet)
                }
                PlayerSheet.DOWNLOAD -> {
                    val about = info.info
                    NuTubeDownloadSheet(
                        YtDownloadTarget(
                            videoId = video.videoId,
                            title = about?.title?.takeIf { it.isNotBlank() } ?: video.title,
                            channel = about?.author?.takeIf { it.isNotBlank() },
                            channelId = about?.channelId,
                            thumbnail = video.poster,
                            durationSec = (time.duration.takeIf { it > 0L } ?: player.duration.takeIf { it > 0L } ?: 0L).div(1000L).toInt(),
                        ),
                        feed, ::closeSheet,
                    )
                }
                PlayerSheet.NONE -> Unit
            }
        }
    }
}
