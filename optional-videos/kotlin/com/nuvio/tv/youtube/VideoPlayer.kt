/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import com.nuvio.tv.ui.screens.player.PlaybackTimelineState
import kotlinx.coroutines.delay
import kotlin.math.pow

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createVideoPlayerView(context: Context): PlayerView {
    val view = LayoutInflater.from(context).inflate(R.layout.nuvio_videos_player, null) as PlayerView
    // Keep Media3's controller and its visibility animations. Only the controls need contrast.
    view.findViewById<View>(androidx.media3.ui.R.id.exo_controls_background)?.background = null
    view.findViewById<View>(androidx.media3.ui.R.id.exo_progress)
        ?.setBackgroundResource(R.drawable.nuvio_video_control)
    view.setShowSubtitleButton(true)
    view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
    return view
}

/** Handle each dialog dismissal once. A buffering player that intends to play isn't paused. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun handleVideoBack(player: Player, view: PlayerView?, onHome: () -> Unit, onClose: () -> Unit) {
    val paused = !player.playWhenReady &&
        (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
    if (paused && view?.isControllerFullyVisible == true) {
        view.hideController()
        return
    }
    if (paused) onHome()
    onClose()
}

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
    var panel by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(true) }
    var waiting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val recovery = remember { HttpStreamRecovery("NuTube") }
    var refreshing by remember { mutableStateOf(false) }
    val info by details.state.collectAsState()
    var appearance by remember { mutableStateOf(loadChatAppearance(context)) }
    var controls by remember { mutableStateOf(false) }
    var chatOptions by remember { mutableStateOf(false) }
    var looping by remember { mutableStateOf(false) }
    var captionLanguage by remember { mutableStateOf<String?>(null) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(videoDataSource(video.headers)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
    }
    val sponsor = remember { if (video.isLive) null else SponsorBlockSession(context, video.videoId) }
    fun save() {
        if (video.isLive || player.duration <= 0) return
        YouTubeProgress.record(context, YouTubeProgress.ID_PREFIX + video.videoId,
            player.currentPosition, player.duration, video.title, info.info?.author, video.poster)
    }
    fun switch(next: YtPlayable) {
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onPlay(next)
    }
    fun advance(previous: Boolean = false) {
        if (waiting) return
        if (refreshing) {
            recovery.cancel()
            refreshing = false
            failure = player.playerError?.errorCodeName
        }
        waiting = true
        val unavailable = {
            waiting = false
            if (active && player.playbackState == Player.STATE_ENDED) onClose()
        }
        if (previous) feed.playPrevious(video.videoId, ::switch, unavailable)
        else feed.playNext(video.videoId, ::switch, unavailable)
    }
    fun prepare() {
        val item = MediaItem.Builder().setUri(video.url)
        if (video.isLive && video.url.contains("m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (video.isLive) player.setMediaItem(item.build())
        else player.setMediaItem(item.build(), YouTubeProgress.resumeMs(context, video.videoId))
        player.prepare()
        player.playWhenReady = true
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackParametersChanged(parameters: androidx.media3.common.PlaybackParameters) {
                if (active && !video.isLive) YouTubeSettings.setPlaybackSpeed(context, parameters.speed)
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                captionLanguage = tracks.groups.firstNotNullOfOrNull { group ->
                    if (group.type != C.TRACK_TYPE_TEXT) null else
                        (0 until group.length).firstOrNull(group::isTrackSelected)?.let { group.getTrackFormat(it).language }
                }?.takeIf { YouTubeMpdServer.hasTranslatedTrack(video.videoId, it) }
            }
            override fun onPlayerError(error: PlaybackException) {
                fun showFailure() {
                    refreshing = false
                    failure = error.errorCodeName
                }
                val started = recovery.attempt(
                    scope, error, player.currentPosition,
                    eligible = active && !waiting && !video.isLive && player.playWhenReady,
                    refresh = { feed.refreshPlayback(video) },
                    current = { active && !waiting },
                    resume = { fresh, position ->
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
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED || !active) return
                if (!video.isLive && YouTubeSettings.autoplayNext(context)) advance() else onClose()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { player.pause(); save() }
        }
        lifecycle.addObserver(observer)
        player.addListener(listener)
        val maxHeight = YouTubeSettings.effectivePreferredHeight(context)
        val mimeOrder = YouTubeSettings.codecMimeOrder(context)
        val report = VideoPlaybackReport(YouTubeSettings.codecPreference(context), mimeOrder.first(), display)
        player.addAnalyticsListener(report)
        player.setVideoFrameMetadataListener(report)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredVideoMimeTypes(*mimeOrder.toTypedArray())
            .apply { if (maxHeight > 0) setMaxVideoSize(Int.MAX_VALUE, maxHeight) }
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !YouTubeSettings.autoSubtitles(context))
            .build()
        player.volume = 10.0.pow(YouTubeSettings.volumeOffsetDb(context) / 20.0).coerceAtMost(1.0).toFloat()
        if (!video.isLive) player.setPlaybackSpeed(YouTubeSettings.playbackSpeed(context).coerceIn(0.25f, 2f))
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
            player.release()
            YouTubeStoryboards.clear(video.videoId)
        }
    }
    LaunchedEffect(chat, info.info?.liveChatKey) {
        if (chat) details.startChat() else details.stopChat()
    }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    Dialog(
        onDismissRequest = {
            when {
                panel -> panel = false
                chatOptions -> chatOptions = false
                controls -> controls = false
                waiting || refreshing || failure != null -> onClose()
                else -> handleVideoBack(player, view, onHome = {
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
        // lifetime of the video, even when Media3 has hidden its controls.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        LaunchedEffect(panel, view, controls, chatOptions) { if (!panel && !controls && !chatOptions) view?.requestFocus() }
        Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            val keyEvent = event.nativeKeyEvent
            if (panel || keyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            when (keyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> when {
                    failure != null -> { failure = null; player.prepare(); player.play(); true }
                    SponsorBlockUi.isShowing -> SponsorBlockUi.accept()
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (view?.isControllerFullyVisible == false) {
                    panel = true; true
                } else false
                KeyEvent.KEYCODE_MENU -> { controls = true; true }
                KeyEvent.KEYCODE_INFO -> { panel = true; true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { advance(); true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { advance(previous = true); true }
                KeyEvent.KEYCODE_CAPTIONS -> if (video.isLive) { chat = !chat; true } else false
                else -> false
            }
        }) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    createVideoPlayerView(ctx).apply {
                        this.player = player
                        onResume()
                        view = this
                    }
                },
                onRelease = { it.onPause(); it.player = null }
            )
            if (chat) YouTubeChatOverlay(details, appearance)
            TranslatedLines(player, video.videoId, captionLanguage)
            if (!video.isLive) VideoScrubPreview(view, video.videoId, info.info?.chapters.orEmpty())
            if (chatOptions) YouTubeChatSettingsPanel(appearance, {
                appearance = it
                saveChatAppearance(it, context)
            }) { chatOptions = false }
            if (controls) VideoControls(
                video.isLive, player, looping, chat,
                onLoop = {
                    looping = !looping
                    player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                },
                onChat = { chat = !chat },
                onChatOptions = { controls = false; chatOptions = true },
                onDetails = { controls = false; panel = true },
                onDismiss = { controls = false }
            )
            if (panel) {
                YouTubePlayerPanel(video.videoId, details,
                    onClose = { panel = false },
                    onOpenChannel = { id, name -> feed.openChannel(id, name); onClose() },
                    onPlayVideo = { item -> feed.activate(item, info.related, ::switch) },
                    onSeekTo = { position -> player.seekTo(position); panel = false })
            } else {
                SponsorSkipCard()
                var timeline by remember { mutableStateOf(PlaybackTimelineState()) }
                LaunchedEffect(player) {
                    var lastSaved = player.currentPosition
                    while (true) {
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
                if (timeline.duration > 0L) YouTubeUpNext(video.videoId, feed, timeline, looping = looping)
                if (failure != null || waiting || refreshing) Text(
                    if (failure != null) "Playback stopped ($failure). Press OK to retry or Back to return." else "Loading…",
                    color = Color.White, modifier = Modifier.align(Alignment.Center).background(Color.Black).padding(16.dp)
                )
            }
        }
    }
}
