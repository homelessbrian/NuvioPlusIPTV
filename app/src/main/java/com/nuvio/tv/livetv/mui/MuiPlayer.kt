package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.formatClock
import kotlinx.coroutines.delay

private enum class MuiPanel { NONE, CHANNELS, AUDIO, QUALITY }

private class BarAction(
    val label: String, val icon: ImageVector, val tint: Color?, val showLabel: Boolean,
    /** Pushes this button and the ones after it to the right end of the bar. */
    val gapBefore: Boolean = false,
    /** The picture quality tag sits just before this button. */
    val qualityBefore: Boolean = false,
    val run: () -> Unit,
)

/**
 * Full screen. One screen, one set of rules:
 *   - the info bar shows when you arrive, on any key, and goes away by itself after a few seconds
 *   - Up / Down: previous / next channel          Left / Right: move through the bar's buttons
 *   - A video instead: Up focuses the progress bar, Left / Right scrub 10 s, drag jumps to a spot
 *   - OK on a button: do it                        OK with the bar showing and nothing picked: hide the bar
 *   - OK with the bar hidden: back to the channel list, on this channel          Back: same
 * Bar styles (Settings > Live TV > Look): Fade (fades in and out, the only animated one), Panel, Full width.
 */
@Composable
internal fun MuiPlayer(
    vm: LiveTvViewModel,
    channel: LiveChannel?,
    pb: LivePlaybackState,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    isFavorite: Boolean,
    menuOpen: Boolean,
    barStyle: String,
    use24h: Boolean,
    /** Leave full screen. `viaBack` is true for the Back key and the bar's Back button, false for OK. */
    onExit: (viaBack: Boolean) -> Unit,
    onGuide: () -> Unit,
    onOptions: (LiveChannel) -> Unit,
    onOpenSports: () -> Unit = {},
) {
    // While a video plays the Sports artwork and logo lookups wait (they would compete with the stream for the network and the
    // decoder); they carry on when the player closes.
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.nuvio.tv.livetv.sports.SportsPosters.paused = true
        com.nuvio.tv.livetv.sports.SportsLogoResolver.paused = true
        com.nuvio.tv.livetv.sports.SportsUfcHeadshots.paused = true
        com.nuvio.tv.core.image.PlaybackDecodeGate.playing = true
        onDispose {
            com.nuvio.tv.livetv.sports.SportsPosters.paused = false
            com.nuvio.tv.livetv.sports.SportsLogoResolver.paused = false
            com.nuvio.tv.livetv.sports.SportsUfcHeadshots.paused = false
            com.nuvio.tv.core.image.PlaybackDecodeGate.playing = false
        }
    }

    val root = remember { FocusRequester() }
    var barVisible by remember { mutableStateOf(true) }
    var barTick by remember { mutableIntStateOf(0) }
    var option by remember { mutableIntStateOf(-1) }
    // Video scrub bar: Up focuses the progress bar, Left / Right move through the video, drag jumps to a spot.
    var scrubFocused by remember { mutableStateOf(false) }
    var scrubPreviewMs by remember { mutableStateOf<Long?>(null) }
    var panel by remember { mutableStateOf(MuiPanel.NONE) }
    // The player's other sheets (more options, subtitles, backups, recent channels...): see MuiPlayerPanels.
    var sheet by remember { mutableStateOf<PlayerSheet?>(null) }
    val anyPanel = panel != MuiPanel.NONE || sheet != null

    LaunchedEffect(barTick, anyPanel) {
        barVisible = true
        if (!anyPanel) {
            delay(4_500)
            barVisible = false
            option = -1
            scrubFocused = false
            scrubPreviewMs = null
        }
    }
    LaunchedEffect(anyPanel, menuOpen) {
        if (!anyPanel && !menuOpen) {
            delay(40)
            runCatching { root.requestFocus() }
        }
    }

    val audioLabel = remember(channel?.key, pb.isPlaying) {
        runCatching { vm.playback.audioTracks().firstOrNull { it.selected }?.label }.getOrNull()
    }
    val nowMs = now
    val upcomingShow = remember(channel?.key, nowMs / 60_000L, programs) {
        channel?.let { c -> programs[c.key]?.firstOrNull { it.startMs > nowMs } }
    }
    val hasBackups = remember(channel?.key) { channel?.let { vm.backupsFor(it).size > 1 } ?: false }
    val sportsChannel = remember(channel?.key, nowMs / 60_000L) {
        channel != null && runCatching {
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, programs[channel.key]?.firstOrNull { nowMs >= it.startMs && nowMs < it.stopMs })
        }.getOrDefault(false)
    }
    val bellNone = stringResource(R.string.mui7_bell_none)
    val noLangs = stringResource(R.string.mui7_no_other_langs)
    // A video (a highlight or trailer), not a live channel: no EPG, no channel logo, no channel buttons,
    // and the user picks the picture quality instead.
    val isVideo = pb.channelKey?.startsWith("video:") == true
    val barContext = androidx.compose.ui.platform.LocalContext.current
    val actions = remember(channel?.key, isFavorite, audioLabel, pb.isPlaying, hasBackups, sportsChannel, upcomingShow?.startMs, isVideo) {
        buildList {
            add(BarAction(barContext.getString(R.string.action_back), Icons.Filled.ChevronLeft, null, false) { onExit(true) })
            if (isVideo) {
                // The transport (30 back, pause, 30 forward) sits right after Back on the left,
                // before Languages and Quality; only More is on the right.
                add(BarAction(barContext.getString(R.string.iptv_code_back_30_seconds), Icons.Filled.Replay30, null, false) { vm.playback.seekBy(-30_000L) })
                add(BarAction(barContext.getString(if (pb.isPlaying) R.string.mpb_pause else R.string.mpb_play), if (pb.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, false) { vm.playback.togglePause() })
                add(BarAction(barContext.getString(R.string.iptv_code_forward_30_seconds), Icons.Filled.Forward30, null, false) { vm.playback.seekBy(30_000L) })
                add(BarAction(audioLabel?.take(9) ?: barContext.getString(R.string.mui_languages), Icons.Filled.Headphones, null, true) {
                    if (vm.playback.audioTracks().size > 1) panel = MuiPanel.AUDIO else LiveTvNotice.show(noLangs)
                })
                add(BarAction(barContext.getString(R.string.mpb_quality), Icons.Filled.Tune, null, true, qualityBefore = true) { panel = MuiPanel.QUALITY })
                add(BarAction(barContext.getString(R.string.mpb_more), Icons.Filled.MoreHoriz, null, false, gapBefore = true) { sheet = PlayerSheet.GEAR })
            } else {
            add(BarAction(barContext.getString(R.string.mpb_channels), Icons.Filled.Tv, null, true) { panel = MuiPanel.CHANNELS })
            add(BarAction(barContext.getString(R.string.mpb_favorite), if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder, if (isFavorite) Mui.Star else null, true) {
                channel?.let { vm.toggleFavorite(it) }
            })
            add(BarAction(audioLabel?.take(9) ?: barContext.getString(R.string.mui_languages), Icons.Filled.Headphones, null, true) {
                if (vm.playback.audioTracks().size > 1) panel = MuiPanel.AUDIO else LiveTvNotice.show(noLangs)
            })
            add(BarAction(barContext.getString(R.string.mui_guide), Icons.Filled.Layers, null, true, qualityBefore = true) { onGuide() })
            // Transport: 30 seconds back / play or pause / 30 seconds forward.
            add(BarAction(barContext.getString(R.string.iptv_code_back_30_seconds), Icons.Filled.Replay30, null, false, gapBefore = true) { vm.playback.seekBy(-30_000L) })
            add(BarAction(barContext.getString(if (pb.isPlaying) R.string.mpb_pause else R.string.mpb_play), if (pb.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, false) { vm.playback.togglePause() })
            add(BarAction(barContext.getString(R.string.iptv_code_forward_30_seconds), Icons.Filled.Forward30, null, false) { vm.playback.seekBy(30_000L) })
            if (hasBackups) add(BarAction(barContext.getString(R.string.mui7_backups_title), Icons.Filled.SwapHoriz, null, false) { sheet = PlayerSheet.BACKUPS })
            add(BarAction(barContext.getString(R.string.mpb_remind), Icons.Filled.Notifications, null, false) {
                val c = channel
                if (c != null && upcomingShow != null) vm.toggleReminder(c, upcomingShow) else LiveTvNotice.show(bellNone)
            })
            if (sportsChannel) add(BarAction(barContext.getString(R.string.iptv_settings_sports), Icons.Filled.SportsSoccer, null, false) { onOpenSports() })
            add(BarAction(barContext.getString(R.string.mui7_quick), Icons.Filled.History, null, false) { sheet = PlayerSheet.QUICK })
            add(BarAction(barContext.getString(R.string.mpb_more), Icons.Filled.MoreHoriz, null, false) { sheet = PlayerSheet.GEAR })
            }
        }
    }
    val clock = remember(now / 60_000L, use24h) {
        SimpleDateFormat(if (use24h) "EEE d MMM · HH:mm" else "EEE d MMM · h:mm a", Locale.getDefault()).format(Date(now))
    }
    val quality = qualityLabel(pb.videoHeight)

    // The video progress bar moves while the bar is showing: the screen's clock only ticks every 30 s.
    var scrubTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(barVisible, isVideo) {
        while (barVisible && isVideo) { delay(1_000); scrubTick++ }
    }
    val videoTl = remember(scrubTick, isVideo, pb.isPlaying) {
        if (isVideo) vm.playback.ownTimelineNow() else null
    }

    /** Move through the video by [deltaMs] from the spot now showing (what the user just scrubbed to, else live). */
    fun scrubBy(deltaMs: Long) {
        val tl = vm.playback.ownTimelineNow() ?: return
        val next = ((scrubPreviewMs ?: tl.positionMs) + deltaMs).coerceIn(0L, tl.durationMs)
        scrubPreviewMs = next
        vm.playback.seekToMs(next)
        barTick++
    }

    /** Jump to a spot in the video from a fraction of its length (dragging the bar). */
    val onScrubFraction: (Float) -> Unit = { f ->
        val tl = vm.playback.ownTimelineNow()
        if (tl != null) {
            val ms = (f * tl.durationMs).toLong().coerceIn(0L, tl.durationMs)
            scrubPreviewMs = ms
            vm.playback.seekToMs(ms)
            barTick++
        }
    }

    fun zap(delta: Int) {
        val list = vm.zapList()
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.key == channel?.key }
        val next = list[if (i < 0) 0 else (i + delta).mod(list.size)]
        vm.preview(next)
    }

    // Back: leaves the scrub bar first when it is focused, then hides the info bar, then leaves full screen.
    BackHandler(enabled = !anyPanel) {
        if (scrubFocused) { scrubFocused = false; scrubPreviewMs = null; barTick++ }
        else if (barVisible) { barVisible = false; option = -1 } else onExit(true)
    }

    val keyRepeat = remember { MuiKeyRepeat() }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(root)
            .onPreviewKeyEvent { e ->
                if (anyPanel) return@onPreviewKeyEvent false
                val code = e.key
                val handled = code in HANDLED_KEYS
                if (!handled) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) { keyRepeat.up(code); return@onPreviewKeyEvent true }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                val repeat = keyRepeat.isRepeat(code)
                when (code) {
                    Key.DirectionUp, Key.ChannelUp -> {
                        // A video has no channels to zap to: Up focuses its progress bar instead.
                        if (isVideo) { barTick++; if (videoTl != null) scrubFocused = true }
                        else { zap(-1); barTick++ }
                    }
                    Key.DirectionDown, Key.ChannelDown -> {
                        // A video has no channels to zap to: Down goes to the progress bar so the
                        // video can be scrubbed, and leaves it when it is already focused.
                        if (isVideo) {
                            barTick++
                            if (scrubFocused) { scrubFocused = false; scrubPreviewMs = null }
                            else if (videoTl != null) scrubFocused = true
                        }
                        else { zap(1); barTick++ }
                    }
                    Key.DirectionLeft -> {
                        if (isVideo && scrubFocused && videoTl != null) scrubBy(-10_000L)
                        else {
                            option = if (!barVisible || option < 0) 0 else (option - 1).coerceAtLeast(0)
                            barTick++
                        }
                    }
                    Key.DirectionRight -> {
                        if (isVideo && scrubFocused && videoTl != null) scrubBy(10_000L)
                        else {
                            option = if (!barVisible || option < 0) 0 else (option + 1).coerceAtMost(actions.size - 1)
                            barTick++
                        }
                    }
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> vm.playback.togglePause()
                    else -> if (!repeat) { // OK
                        when {
                            // A bar button picked with Left / Right: OK runs it.
                            barVisible && option >= 0 -> actions.getOrNull(option)?.run()
                            // Video (highlights / recaps) only: the scrub bar is focused, OK leaves it.
                            isVideo && barVisible && scrubFocused -> { scrubFocused = false; scrubPreviewMs = null; barTick++ }
                            // Video only: the bar is hidden, OK shows the controls, it never leaves the video.
                            // Back hides the bar, and Back again leaves.
                            isVideo && !barVisible -> barTick++
                            // Video only: the bar is showing but no button is picked yet, OK does nothing;
                            // Left / Right pick one.
                            isVideo -> Unit
                            // Live TV: OK leaves full screen directly, as before.
                            else -> onExit(false)
                        }
                    }
                }
                true
            }
            .focusable()
    ) {
        if (pb.isBuffering && !pb.isPlaying) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(46.dp), color = Mui.accent, strokeWidth = 4.dp)
        }
        if (pb.error != null && !pb.isBuffering) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                MuiText(stringResource(R.string.mui_this_channel_isn_t_playing), size = 22, weight = FontWeight.Bold)
                MuiText(stringResource(R.string.mui_press_up_or_down_for_another_channel), size = 15, color = Mui.Dim)
            }
        }

        val body: @Composable () -> Unit = {
            BarBody(channel, programs, now, use24h, pb, actions, if (barVisible) option else -1, quality, barStyle == "full", isVideo, videoTl, scrubFocused, scrubPreviewMs, onScrubFraction)
        }
        if (barVisible) {
            MuiText(clock, size = 17, weight = FontWeight.SemiBold, color = Color(0xFFBDBDC7),
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 47.dp, end = 63.dp))
        }
        when (barStyle) {
            // Floating panel: the same 24 gap on the left, right and bottom, wider and a little shorter.
            "panel" -> if (barVisible) Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
                    .clip(RoundedCornerShape(26.dp)).background(Mui.Bg.copy(alpha = 0.95f)).padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 24.dp)
            ) { body() }
            "full" -> if (barVisible) Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Mui.Bg.copy(alpha = 0.96f))
            ) { body() }
            else -> {
                // Pure black along the bottom edge, fading upwards into the picture.
                val gradient = Modifier.drawBehind {
                    drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0xA6000000), 0.8f to Color(0xF2000000), 1f to Color.Black))
                }
                if (ModernPrefs.animationsOn) {
                    AnimatedVisibility(
                        visible = barVisible,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn(tween(220)),
                        exit = fadeOut(tween(320)),
                    ) {
                        Box(Modifier.fillMaxWidth().then(gradient).padding(start = 63.dp, end = 63.dp, top = 130.dp, bottom = 40.dp)) { body() }
                    }
                } else if (barVisible) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(gradient).padding(start = 63.dp, end = 63.dp, top = 130.dp, bottom = 40.dp)) { body() }
                }
            }
        }

        when (panel) {
            MuiPanel.CHANNELS -> {
                val list = remember(channel?.key) { vm.zapList().take(400) }
                MuiMenu(
                    title = stringResource(R.string.mui_channels),
                    subtitle = pluralStringResource(R.plurals.iptv_settings_channel_count, list.size, list.size),
                    onClose = { panel = MuiPanel.NONE },
                    wide = true,
                    focusIndex = list.indexOfFirst { it.key == channel?.key }.coerceAtLeast(0),
                    items = list.map { c ->
                        val p = programs[c.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
                        MuiItem("${c.number}  ${c.name}", hint = p?.title, logo = c.logo, selected = c.key == channel?.key) {
                            vm.preview(c); panel = MuiPanel.NONE; barTick++
                        }
                    },
                )
            }
            MuiPanel.AUDIO -> {
                val tracks = remember { vm.playback.audioTracks() }
                MuiMenu(
                    title = stringResource(R.string.mui_languages),
                    subtitle = stringResource(R.string.mui_audio_tracks),
                    onClose = { panel = MuiPanel.NONE },
                    items = tracks.map { t ->
                        MuiItem(t.label, hint = t.language, selected = t.selected) {
                            vm.playback.selectTrack(androidx.media3.common.C.TRACK_TYPE_AUDIO, t); panel = MuiPanel.NONE
                        }
                    },
                )
            }
            MuiPanel.QUALITY -> {
                // Fresh every time the menu opens: the tracks only exist once the player has
                // read the stream, so a list taken earlier can be empty.
                val tracks = vm.playback.videoTracks()
                val auto = vm.playback.isVideoQualityAuto()
                // A YouTube video: the heights it was published in are the real choice (the
                // player only ever sees one file, so its own track list has nothing to pick).
                val ytQualities = if (isVideo) vm.playback.videoQualityOptions() else emptyList()
                val ytItems = ytQualities.map { q ->
                    MuiItem("${q.height}p", selected = pb.videoHeight == q.height) {
                        vm.playback.switchVideoQuality(q); panel = MuiPanel.NONE
                    }
                }
                val autoLabel = stringResource(R.string.mpb_auto)
                MuiMenu(
                    title = stringResource(R.string.mpb_quality),
                    subtitle = stringResource(R.string.iptv_code_picture_quality),
                    onClose = { panel = MuiPanel.NONE },
                    items = if (ytItems.isNotEmpty()) {
                        listOf(
                            // Auto is the best published height: selected while that height is playing.
                            MuiItem(autoLabel, selected = pb.videoHeight == ytQualities.firstOrNull()?.height) {
                                ytQualities.firstOrNull()?.let { vm.playback.switchVideoQuality(it) }
                                panel = MuiPanel.NONE
                            }
                        ) + ytItems
                    } else {
                        listOf(
                            MuiItem(autoLabel, selected = auto) {
                                vm.playback.pickVideoQuality(null); panel = MuiPanel.NONE
                            }
                        ) + tracks.map { t ->
                            MuiItem(t.label, selected = !auto && t.selected) {
                                vm.playback.pickVideoQuality(t); panel = MuiPanel.NONE
                            }
                        }
                    },
                )
            }
            MuiPanel.NONE -> Unit
        }
        sheet?.let { sh ->
            if (channel != null) MuiPlayerSheet(
                sheet = sh, vm = vm, channel = channel, pb = pb, isFavorite = isFavorite,
                open = { sheet = it; if (it == null) barTick++ },
                onAudio = { sheet = null; panel = MuiPanel.AUDIO },
                onOptions = { sheet = null; onOptions(channel) },
                onPickChannel = { c ->
                    if (sh == PlayerSheet.BACKUPS) vm.previewBackup(c, channel) else vm.preview(c)
                    sheet = null
                    barTick++
                },
                isVideo = isVideo,
            )
        }
    }
}

private val HANDLED_KEYS: Set<Key> = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
    Key.ChannelUp, Key.ChannelDown,
    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause,
)

@Composable
private fun BarBody(
    channel: LiveChannel?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    use24h: Boolean,
    pb: LivePlaybackState,
    actions: List<BarAction>,
    option: Int,
    quality: String?,
    wide: Boolean,
    isVideo: Boolean = false,
    videoTimeline: LiveTvPlaybackController.OwnTimeline? = null,
    scrubFocused: Boolean = false,
    scrubPreviewMs: Long? = null,
    onScrubFraction: (Float) -> Unit = {},
) {
    val list = channel?.let { programs[it.key] }
    val cur = list?.firstOrNull { now >= it.startMs && now < it.stopMs }
    val next = list?.firstOrNull { it.startMs >= now && it !== cur }
    // A video has no guide: its title is the video's own name, not "No guide for this channel".
    val title = if (isVideo) channel?.name ?: "" else pb.catchupTitle ?: cur?.title ?: stringResource(R.string.mui_no_guide_for_this_channel)
    if (wide) {
        // Full-width bar: channel + two guide lines on top, a line, then the buttons spread across.
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Mui.Line))
            Box(Modifier.padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 14.dp)) {
                BarHeader(channel, cur, next, title, pb, now, use24h, logoSize = 56.dp, stacked = true, isVideo = isVideo)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Mui.Line))
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 10.dp)) {
                val fit = fitBar(actions, option, quality != null, maxWidth.value, 44f, 8f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (fit.from > 0) Icon(Icons.Filled.ChevronLeft, null, tint = Mui.Dim, modifier = Modifier.size(28.dp))
                    for (i in fit.from until fit.to) {
                        val a = actions[i]
                        if (a.qualityBefore && quality != null) { QualityChip(quality); Spacer(Modifier.weight(1f)) }
                        BarButton(a, i == option, flat = true, labelOnlyWhenOn = !fit.labelsAll)
                        if (i < fit.to - 1) Spacer(Modifier.weight(1f))
                    }
                    if (fit.to < actions.size) Icon(Icons.Filled.ChevronRight, null, tint = Mui.Dim, modifier = Modifier.size(28.dp))
                }
            }
        }
        return
    }
    Column {
        BarHeader(channel, cur, next, title, pb, now, use24h, logoSize = 60.dp, stacked = false, isVideo = isVideo)
        Spacer(Modifier.height(16.dp))
        if (isVideo && videoTimeline != null) VideoScrubBar(videoTimeline, scrubPreviewMs, scrubFocused, onScrubFraction)
        else if (cur != null && pb.catchupTitle == null) MuiProgress(cur.progress(now), height = 5.dp) else MuiProgress(0f, height = 5.dp)
        Spacer(Modifier.height(16.dp))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fit = fitBar(actions, option, quality != null, maxWidth.value, 50f, 10f)
            val all = fit.from == 0 && fit.to == actions.size
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (fit.from > 0) Icon(Icons.Filled.ChevronLeft, null, tint = Mui.Dim, modifier = Modifier.size(28.dp))
                for (i in fit.from until fit.to) {
                    val a = actions[i]
                    if (a.gapBefore && all) Spacer(Modifier.weight(1f))
                    if (a.qualityBefore && quality != null) QualityPill(quality)
                    BarButton(a, i == option, flat = false, labelOnlyWhenOn = !fit.labelsAll)
                }
                if (fit.to < actions.size) Icon(Icons.Filled.ChevronRight, null, tint = Mui.Dim, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** The video progress bar: a plain bar while playing, with a time bubble and a ring when Up focuses it. */
@Composable
private fun VideoScrubBar(
    timeline: LiveTvPlaybackController.OwnTimeline,
    previewMs: Long?,
    focused: Boolean,
    onScrubFraction: (Float) -> Unit,
) {
    val positionMs = previewMs ?: timeline.positionMs
    val durationMs = timeline.durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val density = LocalDensity.current
    var barWidthPx by remember { mutableStateOf(0) }
    var bubbleWidth by remember { mutableStateOf(0.dp) }
    Column(Modifier.fillMaxWidth()) {
        if (focused) {
            // Time bubble above the playhead: "24:10 / 48:32".
            BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                val x = ((maxWidth * fraction) - bubbleWidth / 2).coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))
                Box(
                    Modifier.offset(x = x)
                        .onSizeChanged { bubbleWidth = with(density) { it.width.toDp() } }
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF1C1F24))
                        .border(1.dp, Mui.accent, RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    MuiText("${formatScrubTime(positionMs)} / ${formatScrubTime(durationMs)}", size = 16, weight = FontWeight.SemiBold)
                }
            }
        }
        // The bar itself. Drag anywhere on it to jump to that spot; Left / Right move 10 s while it is focused.
        Box(
            Modifier.fillMaxWidth()
                .height(if (focused) 36.dp else 28.dp)
                .then(if (focused) Modifier.border(2.dp, Mui.accent, RoundedCornerShape(999.dp)) else Modifier)
        ) {
            Box(
                Modifier.fillMaxSize()
                    .onSizeChanged { barWidthPx = it.width }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { off -> if (barWidthPx > 0) onScrubFraction((off.x / barWidthPx).coerceIn(0f, 1f)) },
                            onDrag = { change, _ -> if (barWidthPx > 0) onScrubFraction((change.position.x / barWidthPx).coerceIn(0f, 1f)) },
                        )
                    }
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val barH = if (focused) 10.dp else 6.dp
                    Box(Modifier.align(Alignment.Center).fillMaxWidth().height(barH).clip(RoundedCornerShape(50)).background(Mui.Track))
                    Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(fraction).height(barH).clip(RoundedCornerShape(50)).background(Mui.accent))
                    Box(Modifier.align(Alignment.CenterStart).offset(x = (maxWidth - 18.dp) * fraction).size(18.dp).clip(CircleShape).background(Color.White))
                }
            }
        }
    }
}

private fun formatScrubTime(ms: Long): String {
    val s = (ms / 1_000L).coerceAtLeast(0L)
    val h = s / 3_600L
    val m = (s % 3_600L) / 60L
    val sec = s % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%d:%02d", m, sec)
}

/** Which of the bar's buttons are drawn, and whether they all carry their words. */
private class BarFit(val labelsAll: Boolean, val from: Int, val to: Int)

/**
 * No button is ever squeezed. Everything is measured against the width the bar really has:
 * 1) all buttons with their words, 2) else icons only with the picked one carrying its words,
 * 3) else a window of icons that slides along with the picked button (arrows show there is more).
 */
private fun fitBar(actions: List<BarAction>, option: Int, hasQuality: Boolean, availDp: Float, h: Float, gap: Float): BarFit {
    val n = actions.size
    fun labelW(a: BarAction) = 70f + a.label.length * 10.5f
    val q = if (hasQuality) 140f + gap else 0f
    val gaps = gap * (n - 1)
    val all = actions.sumOf { (if (it.showLabel) labelW(it) else h).toDouble() }.toFloat() + gaps + q
    if (all <= availDp) return BarFit(true, 0, n)
    val extra = if (option in 0 until n && actions[option].showLabel) labelW(actions[option]) - h else 0f
    if (n * h + gaps + q + extra <= availDp) return BarFit(false, 0, n)
    val k = ((availDp - (q + extra + 60f) + gap) / (h + gap)).toInt().coerceIn(3, n)
    val centre = if (option >= 0) option else 0
    val from = (centre - (k - 1) / 2).coerceIn(0, n - k)
    return BarFit(false, from, from + k)
}

/**
 * The top of the info bar. The wide bar keeps three fixed slots (30% / 46% / 24% of the width, like the design):
 * the channel on the left, LIVE and NEXT in the middle, the guide times of what is on on the right.
 * The info bar instead puts LIVE and NEXT on the middle of the bar itself: the start time is pushed left of
 * the tag, the title runs right of it, and the guide times sit at the far right of each line.
 * The slots never change size, so the middle stays exactly where it is whatever the title says: a long title
 * is cut with "…" inside its own space instead of moving or growing the block.
 */
@Composable
private fun BarHeader(
    channel: LiveChannel?,
    cur: EpgProgram?,
    next: EpgProgram?,
    title: String,
    pb: LivePlaybackState,
    now: Long,
    use24h: Boolean,
    logoSize: androidx.compose.ui.unit.Dp,
    stacked: Boolean,
    isVideo: Boolean = false,
) {
    if (isVideo) {
        // A video, not a live channel: just its title. No channel logo, no EPG, no LIVE / NEXT.
        MuiText(title, size = 26, weight = FontWeight.SemiBold, maxLines = 1, marquee = true, modifier = Modifier.fillMaxWidth())
        return
    }
    val curTime = cur?.let { formatClock(it.startMs, use24h) } ?: ""
    val nextTime = next?.let { formatClock(it.startMs, use24h) } ?: ""
    // The time column is as wide as the widest time ("12:59 PM") really is at this size: a time is never cut,
    // only the title next to it is.
    val tw = timeWidth(listOf(curTime, nextTime, if (use24h) "00:00" else "12:59 PM"), if (stacked) 17 else 19)
    // The guide (EPG) of what is on: when it started and ends, and how long is left.
    val guide1 = if (cur != null && pb.catchupTitle == null) stringResource(R.string.mui8_ends_at, formatClock(cur.startMs, use24h), formatClock(cur.stopMs, use24h)) else null
    val guide2 = if (cur != null && pb.catchupTitle == null) stringResource(R.string.mui8_min_left, ((cur.stopMs - now) / 60_000L).coerceAtLeast(0L).toInt()) else null
    if (stacked) {
        // The bar is split down the middle. The left half is only the channel (logo and name). Everything about the
        // programme starts on the middle line: the time, then LIVE / NEXT, then the title (the title is what gets cut).
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                MuiLogo(channel?.logo, logoSize, name = channel?.name)
                Spacer(Modifier.width(18.dp))
                ChannelName(channel, Modifier.weight(1f, fill = false))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    StackedLine(curTime, live = true, title = title, dim = false, timeWidth = tw)
                    if (next != null) StackedLine(nextTime, live = false, title = next.title, dim = true, timeWidth = tw)
                }
                if (guide1 != null) {
                    Column(Modifier.padding(start = 16.dp), horizontalAlignment = Alignment.End) {
                        MuiText(guide1, size = 17, weight = FontWeight.SemiBold, maxLines = 1)
                        if (guide2 != null) MuiText(guide2, size = 15, color = Mui.Dim, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
        return
    }
    // LIVE / NEXT sit on the middle of the bar, not where the programme block starts. The channel is overlaid on
    // the left, capped so a long name never runs under the start time (which now sits left of the middle).
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            InlineLine(curTime, live = true, title = title, dim = false, showTag = pb.catchupTitle == null, timeWidth = tw, guide = guide1)
            if (next != null) InlineLine(nextTime, live = false, title = next.title, dim = true, showTag = true, timeWidth = tw, guide = guide2)
        }
        Row(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.30f), verticalAlignment = Alignment.CenterVertically) {
            MuiLogo(channel?.logo, logoSize, name = channel?.name)
            Spacer(Modifier.width(18.dp))
            ChannelName(channel, Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun ChannelName(channel: LiveChannel?, modifier: Modifier) {
    Column(modifier) {
        Icon(Icons.Filled.KeyboardArrowUp, null, tint = Mui.Dim, modifier = Modifier.padding(start = 6.dp).size(24.dp))
        MuiText(if (channel != null) "${channel.number} ${channel.name}" else "", size = 26, weight = FontWeight.SemiBold, maxLines = 1)
        Icon(Icons.Filled.KeyboardArrowDown, null, tint = Mui.Dim, modifier = Modifier.padding(start = 6.dp).size(24.dp))
    }
}

/**
 * The width a column of times needs: the widest of [samples] measured at [size] (so LIVE and NEXT line up under each
 * other, and no time, with its AM or PM, is ever cut).
 */
@Composable
private fun timeWidth(samples: List<String>, size: Int): androidx.compose.ui.unit.Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(samples, size, density) {
        val style = androidx.compose.ui.text.TextStyle(fontSize = size.sp, fontWeight = FontWeight.SemiBold)
        val px = samples.filter { it.isNotEmpty() }.maxOf { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width }
        with(density) { px.toDp() } + 10.dp
    }
}

@Composable
private fun InlineLine(time: String, live: Boolean, title: String, dim: Boolean, showTag: Boolean, timeWidth: androidx.compose.ui.unit.Dp, guide: String?) {
    // LIVE (or NEXT) sits on the middle of the bar: the time is pushed left of it, the title runs right of it and
    // the guide times sit at the far right. The two sides of the tag are the same width, so the tag stays on the
    // middle whatever the title says (the title is what gets cut).
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            MuiText(time, size = 19, weight = FontWeight.SemiBold, color = if (dim) Mui.Dim else Mui.Text, maxLines = 1, modifier = Modifier.width(timeWidth))
        }
        Box(Modifier.widthIn(min = 66.dp), contentAlignment = Alignment.Center) { if (showTag) { if (live) MuiLiveTag() else MuiNextTag() } }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            MuiText(title, size = 19, weight = FontWeight.SemiBold, color = if (dim) Mui.Dim else Mui.Text, marquee = !dim, modifier = Modifier.weight(1f))
            if (guide != null) {
                Spacer(Modifier.width(16.dp))
                MuiText(guide, size = if (live) 17 else 15, weight = if (live) FontWeight.SemiBold else FontWeight.Normal, color = if (live) Mui.Text else Mui.Dim, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StackedLine(time: String, live: Boolean, title: String, dim: Boolean, timeWidth: androidx.compose.ui.unit.Dp) {
    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(timeWidth), horizontalAlignment = Alignment.CenterHorizontally) {
            MuiText(time, size = 17, weight = FontWeight.SemiBold, color = if (dim) Mui.Dim else Mui.Text, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            if (live) MuiLiveTag() else MuiNextTag()
        }
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(46.dp).background(Mui.Line))
        MuiText(title, size = 18, weight = FontWeight.SemiBold, color = if (dim) Mui.Dim else Mui.Text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun QualityChip(q: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White).padding(horizontal = 7.dp, vertical = 1.dp)) {
            MuiText("HD", size = 14, weight = FontWeight.Black, color = Color.Black)
        }
        Spacer(Modifier.width(10.dp))
        MuiText(q, size = 17, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun QualityPill(q: String) {
    Box(Modifier.height(50.dp).clip(RoundedCornerShape(50)).background(Mui.Raised).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        QualityChip(q)
    }
}

/** One bar button: the focused one turns white (like the design's selected pill). */
@Composable
private fun BarButton(a: BarAction, on: Boolean, flat: Boolean, labelOnlyWhenOn: Boolean = false) {
    // The picked button takes the Appearance accent.
    val fg = if (on) Mui.onAccent else Mui.Text
    val tint = if (on) Mui.onAccent else (a.tint ?: Mui.Text)
    val h = if (flat) 44.dp else 50.dp
    if (!a.showLabel || (labelOnlyWhenOn && !on)) {
        val bg = if (on) Mui.accent else if (flat) Color.Transparent else Mui.Raised
        Box(Modifier.size(h).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(a.icon, null, tint = tint, modifier = Modifier.size(24.dp))
        }
    } else {
        val bg = if (on) Mui.accent else if (flat) Color.Transparent else Mui.Raised
        Row(
            Modifier.height(h).clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(a.icon, null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            MuiText(a.label, size = 17, weight = FontWeight.SemiBold, color = fg)
        }
    }
}
