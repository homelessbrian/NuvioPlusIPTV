/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.youtube

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.tv.material3.Icon
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.mui.muiOwnsRemote
import com.nuvio.tv.livetv.mui.muiTakeFocus
import com.nuvio.tv.livetv.ui.FitButtonsRow
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveInterfaceSize
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.glassColor
import com.nuvio.tv.livetv.ui.muiRowFocus
import com.nuvio.tv.livetv.ui.muiSheetColor
import com.nuvio.tv.livetv.ui.shortDuration
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale

/*
 * The NuTube full screen player's own play bar and pop-ups, drawn like the Live TV play bar (Modern Interface).
 * The bar never takes the remote itself: the player keeps the highlight on one spot and says which button is
 * highlighted, so nothing on the bar can lose the remote. The pop-ups take the highlight while they are open and
 * hand it back to the player when they close.
 */

/** Which pop-up is open over the NuTube player. */
internal enum class PlayerSheet { NONE, DETAILS, CHAT_STYLE, CAPTIONS, AUDIO, QUALITY, SPEED, DOWNLOAD }

/** The NuTube play bar's buttons, in the order they sit on the bar. */
internal enum class BarButton { PLAY, GO_LIVE, BACK, FORWARD, NEXT, CHAT, CHAT_STYLE, CAPTIONS, AUDIO, DOWNLOAD, QUALITY, SPEED, LOOP, DETAILS }

/** Where the video is, for the seek line. */
internal class BarTimeline(val position: Long, val duration: Long, val buffered: Long)

/** How far each Right press jumps forward in full screen (and the forward button and Fast forward). */
internal const val NUTUBE_FORWARD_MS = 30_000L

/** How far each Left press jumps back in full screen (and the back button and Rewind). */
internal const val NUTUBE_BACK_MS = 10_000L

/** The speeds the Speed pop-up offers. */
internal val NUTUBE_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal fun speedText(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed.toString().trimEnd('0')}×"

/** One line in a pop-up list (a caption track, a quality, a speed). */
internal class SheetChoice(val label: String, val selected: Boolean, val apply: () -> Unit)

private fun trackName(format: Format): String? {
    val label = format.label?.takeIf { it.isNotBlank() }
    if (label != null) return label
    val language = format.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED } ?: return null
    return Locale.forLanguageTag(language).getDisplayName(Locale.getDefault())
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }
        .takeIf { it.isNotBlank() } ?: language
}

/** The caption tracks the video has, with Off first. Empty when it has none. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun captionChoices(player: Player, off: String, unnamed: (Int) -> String): List<SheetChoice> {
    val params = player.trackSelectionParameters
    val disabled = C.TRACK_TYPE_TEXT in params.disabledTrackTypes
    val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val tracks = mutableListOf<SheetChoice>()
    val seen = HashSet<String>()
    var anyOn = false
    groups.forEach { group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val name = trackName(group.getTrackFormat(i)) ?: unnamed(tracks.size + 1)
            val on = !disabled && group.isTrackSelected(i)
            if (on) anyOn = true
            // YouTube can list the same language more than once; one line each.
            if (!seen.add(name)) continue
            tracks += SheetChoice(name, on) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                    .build()
            }
        }
    }
    if (tracks.isEmpty()) return emptyList()
    val offChoice = SheetChoice(off, !anyOn) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
    return listOf(offChoice) + tracks
}

/** The sound tracks (languages, original / dubbed), one line each. Fewer than two: nothing to pick. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun audioChoices(player: Player, unnamed: (Int) -> String): List<SheetChoice> {
    val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val byName = LinkedHashMap<String, MutableList<androidx.media3.common.Tracks.Group>>()
    groups.forEachIndexed { n, group ->
        val first = (0 until group.length).firstOrNull(group::isTrackSupported) ?: return@forEachIndexed
        val name = trackName(group.getTrackFormat(first)) ?: unnamed(n + 1)
        byName.getOrPut(name) { mutableListOf() } += group
    }
    if (byName.size < 2) return emptyList()
    return byName.map { (name, list) ->
        val group = list.first()
        SheetChoice(name, list.any { it.isSelected }) {
            val supported = (0 until group.length).filter(group::isTrackSupported)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, supported))
                .build()
        }
    }
}

// ------------------------------------------------------------------------------------------------- the bar

@Composable
internal fun NuTubePlayBar(
    title: String,
    channel: String?,
    avatar: String?,
    meta: String?,
    live: Boolean,
    paused: Boolean,
    buttons: List<BarButton>,
    focused: BarButton?,
    seekFocused: Boolean,
    canSeek: Boolean,
    time: BarTimeline,
    pending: Long?,
    sponsor: List<Pair<Long, Long>>,
    chapters: List<Pair<String, Long>>,
    preview: ImageBitmap?,
    qualityChip: String?,
    captionsOn: Boolean,
    looping: Boolean,
    chatOn: Boolean,
    speed: Float,
    qualityText: String,
    modifier: Modifier = Modifier,
    /** This video is saved in Downloads (or on its way there). */
    downloaded: Boolean = false,
    /** A live stream playing this far behind live; null at live, and for videos. */
    behindLiveMs: Long? = null,
    /** The suggestions row under the buttons; null while it's closed. */
    suggestions: List<YtItem>? = null,
    suggestionsLoading: Boolean = false,
    /** The suggestion the remote is on. */
    suggestion: Int = 0,
) {
    val colors = NuvioTheme.colors
    val fade = ModernPrefs.fullBar != "panel"
    val glass = glassColor(ModernPrefs.barGlass)
    val barShape = RoundedCornerShape(20.dp)
    LiveInterfaceSize {
        Column(modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = if (fade) 0.dp else 18.dp)
                    .then(
                        if (fade) Modifier.background(Brush.verticalGradient(
                            0f to glass.copy(alpha = 0f),
                            0.5f to glass.copy(alpha = (glass.alpha - 0.14f).coerceIn(0f, 1f)),
                            1f to glass.copy(alpha = (glass.alpha + 0.18f).coerceAtMost(1f))
                        ))
                        else Modifier.background(glass, barShape).border(1.dp, Color.White.copy(alpha = 0.10f), barShape)
                    )
                    .padding(start = if (fade) 40.dp else 18.dp, end = if (fade) 40.dp else 18.dp, top = if (fade) 30.dp else 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // ---- the channel's picture, the title, who made it, tags
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!avatar.isNullOrBlank()) {
                        AsyncImage(
                            model = avatar, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(34.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        LiveText(title, size = 15.sp, weight = FontWeight.Bold, color = colors.TextPrimary, maxLines = 1)
                        val second = listOfNotNull(channel?.takeIf { it.isNotBlank() }, meta?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
                        if (second.isNotEmpty()) LiveText(second, size = 12.sp, color = colors.TextSecondary, maxLines = 1, marquee = true)
                    }
                    Spacer(Modifier.width(10.dp))
                    if (behindLiveMs != null) BarChip(stringResource(R.string.mpb_behind_live, shortDuration(behindLiveMs)))
                    else if (live) BarTag("● " + stringResource(R.string.mpb_live).uppercase(), LIVE_RED, Color.White)
                    qualityChip?.let { Spacer(Modifier.width(6.dp)); BarChip(it) }
                    if (captionsOn) { Spacer(Modifier.width(6.dp)); BarChip("CC") }
                    if (paused) { Spacer(Modifier.width(6.dp)); BarChip(stringResource(R.string.mpb_paused).uppercase()) }
                }
                // ---- the seek line
                if (canSeek && time.duration > 0L) {
                    SeekLine(time, pending, seekFocused, sponsor, if (live) emptyList() else chapters, preview, live)
                }
                // ---- the buttons. Too many for the bar: the ones not highlighted show only their icon.
                FitButtonsRow { compact ->
                    buttons.forEach { b ->
                        val f = b == focused && !seekFocused && suggestions == null
                        val io = compact && !f
                        when (b) {
                            BarButton.PLAY -> BarPill(
                                if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                stringResource(if (paused) R.string.mpb_play else R.string.mpb_pause), f, iconOnly = !f,
                            )
                            BarButton.GO_LIVE -> BarPill(Icons.Default.Sensors, stringResource(R.string.mpb_go_live), f)
                            BarButton.BACK -> BarPill(null, stringResource(R.string.remote_action_seek_back) + " " + NUTUBE_BACK_MS / 1000, f, iconOnly = !f, jump = -1)
                            BarButton.FORWARD -> BarPill(null, stringResource(R.string.remote_action_seek_forward) + " " + NUTUBE_FORWARD_MS / 1000, f, iconOnly = !f, jump = 1)
                            BarButton.NEXT -> BarPill(Icons.Default.SkipNext, stringResource(R.string.remote_button_next), f, iconOnly = !f)
                            BarButton.CHAT -> BarPill(Icons.AutoMirrored.Filled.Chat, stringResource(R.string.nutube_live_chat), f, on = chatOn, iconOnly = io)
                            BarButton.CHAT_STYLE -> BarPill(Icons.Default.FormatColorText, stringResource(R.string.nutube_chat_appearance), f, iconOnly = io)
                            BarButton.CAPTIONS -> BarPill(Icons.Default.ClosedCaption, stringResource(R.string.iptv_player_captions), f, on = captionsOn, iconOnly = io)
                            BarButton.AUDIO -> BarPill(Icons.Default.Audiotrack, stringResource(R.string.mpb_audio), f, iconOnly = io)
                            BarButton.DOWNLOAD -> BarPill(
                                if (downloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                                stringResource(if (downloaded) R.string.nutube_downloaded else R.string.nutube_download), f, on = downloaded, iconOnly = io,
                            )
                            BarButton.QUALITY -> BarPill(Icons.Default.HighQuality, qualityText, f, iconOnly = io)
                            BarButton.SPEED -> BarPill(Icons.Default.Speed, speedText(speed), f, on = speed != 1f, iconOnly = io)
                            BarButton.LOOP -> BarPill(Icons.Default.Repeat, stringResource(R.string.nutube_loop), f, on = looping, iconOnly = io)
                            BarButton.DETAILS -> BarPill(Icons.AutoMirrored.Filled.Comment, stringResource(R.string.nutube_details_comments), f, iconOnly = io)
                        }
                    }
                }
                if (suggestions != null) SuggestionsRow(suggestions, suggestionsLoading, suggestion)
            }
            if (!fade) Spacer(Modifier.height(18.dp))
        }
    }
}

/** "Up next and suggestions" under the buttons: Left / Right picks a video, OK plays it, Up or Back goes back up. */
@Composable
private fun SuggestionsRow(items: List<YtItem>, loading: Boolean, at: Int) {
    val colors = NuvioTheme.colors
    LiveText(stringResource(R.string.nutube_more_title), size = 14.sp, weight = FontWeight.Bold, color = colors.TextPrimary, modifier = Modifier.padding(top = 2.dp))
    if (items.isEmpty()) {
        LiveText(
            stringResource(if (loading) R.string.nutube_loading_recommendations else R.string.nutube_no_recommendations),
            size = 12.sp, color = colors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp),
        )
        return
    }
    val row = rememberLazyListState()
    LaunchedEffect(at) { row.animateScrollToItem((at - 1).coerceAtLeast(0)) }
    LazyRow(
        state = row, userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(4.dp),
    ) {
        itemsIndexed(items, key = { i, item -> item.videoId + "#" + i }) { i, item ->
            val shape = RoundedCornerShape(11.dp)
            Column(Modifier.width(188.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .border(if (i == at) 2.dp else 0.dp, if (i == at) colors.FocusRing else Color.Transparent, shape)
                        .padding(if (i == at) 4.dp else 0.dp).clip(shape).background(Color.White.copy(alpha = 0.10f))
                ) {
                    AsyncImage(model = item.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    val badge = item.badge?.takeIf { it.isNotBlank() }
                    if (badge != null) LiveText(
                        badge, size = 10.sp, weight = FontWeight.SemiBold, color = Color.White,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                            .background(if (item.isLive) LIVE_RED else Color.Black.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                LiveText(item.title, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 2, modifier = Modifier.padding(top = 3.dp))
                item.author?.takeIf { it.isNotBlank() }?.let { LiveText(it, size = 11.sp, color = colors.TextSecondary, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun BarTag(text: String, bg: Color, fg: Color) {
    LiveText(
        text, size = 10.sp, weight = FontWeight.Bold, color = fg,
        modifier = Modifier.background(bg, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

@Composable
private fun BarChip(text: String) {
    LiveText(
        text, size = 10.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary,
        modifier = Modifier.background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/**
 * A button on the bar, as on the Live TV play bar: the theme's focus colour and ring where the remote is, the
 * accent on the icon when it is switched on. [jump] draws the back 10 / forward 30 seconds icon.
 */
@Composable
private fun BarPill(icon: ImageVector?, label: String, focused: Boolean, on: Boolean = false, iconOnly: Boolean = false, jump: Int = 0) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val bg = if (focused) colors.FocusBackground else Color.White.copy(alpha = 0.08f)
    val fg = colors.TextPrimary
    val tint = if (on) colors.Secondary else fg
    Row(
        Modifier.height(30.dp)
            .background(bg, shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .padding(horizontal = if (iconOnly) 7.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (jump != 0) {
            Box(Modifier.size(17.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Replay, contentDescription = if (iconOnly) label else null, tint = tint,
                    modifier = Modifier.fillMaxSize().graphicsLayer { if (jump > 0) scaleX = -1f }
                )
                LiveText(((if (jump > 0) NUTUBE_FORWARD_MS else NUTUBE_BACK_MS) / 1000).toString(), size = 6.sp, weight = FontWeight.Bold, color = tint, modifier = Modifier.offset(y = 1.dp))
            }
        } else if (icon != null) {
            Icon(icon, contentDescription = if (iconOnly) label else null, tint = tint, modifier = Modifier.size(15.dp))
        }
        if (!iconOnly) LiveText(label, size = 11.sp, weight = if (focused) FontWeight.Bold else FontWeight.SemiBold, color = fg)
    }
}

/**
 * The seek line. Up from the buttons selects it: Left / Right move a marker (10 seconds a press, faster while held)
 * with a picture of that spot above it, OK jumps there, Back or Down stays where you are.
 */
@Composable
private fun SeekLine(
    t: BarTimeline,
    pending: Long?,
    grabbed: Boolean,
    sponsor: List<Pair<Long, Long>>,
    chapters: List<Pair<String, Long>>,
    preview: ImageBitmap?,
    /** A live stream: the line runs from its start to the live moment, and says so instead of the times. */
    live: Boolean = false,
) {
    val colors = NuvioTheme.colors
    val span = t.duration.coerceAtLeast(1L).toFloat()
    fun frac(ms: Long) = (ms / span).coerceIn(0f, 1f)
    val marker = pending ?: t.position
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!live) LiveText(shortDuration(marker), size = 11.sp, color = if (pending != null) colors.TextPrimary else colors.TextSecondary)
        if (!live) Spacer(Modifier.width(10.dp))
        BoxWithConstraints(Modifier.weight(1f).height(18.dp)) {
            val w = maxWidth
            val thin = if (grabbed) 7.dp else 5.dp
            val line = RoundedCornerShape(4.dp)
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(thin).background(Color.White.copy(alpha = 0.16f), line))
            Box(Modifier.align(Alignment.CenterStart).width(w * frac(t.buffered)).height(thin).background(Color.White.copy(alpha = 0.30f), line))
            Box(Modifier.align(Alignment.CenterStart).width(w * frac(t.position)).height(thin).background(colors.Secondary, line))
            if (pending != null && pending != t.position) {
                val from = minOf(pending, t.position)
                val to = maxOf(pending, t.position)
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = w * frac(from)).width((w * frac(to) - w * frac(from)).coerceAtLeast(2.dp))
                        .height(thin).background(colors.FocusRing.copy(alpha = 0.75f))
                )
            }
            // SponsorBlock parts in yellow, as YouTube marks them.
            sponsor.forEach { (from, to) ->
                val x = w * frac(from)
                Box(Modifier.align(Alignment.CenterStart).offset(x = x).width((w * frac(to) - x).coerceAtLeast(2.dp)).height(thin).background(Mui.Star))
            }
            // A small gap where each chapter starts.
            chapters.forEach { (_, start) ->
                if (start > 0L) Box(Modifier.align(Alignment.CenterStart).offset(x = w * frac(start) - 1.dp).width(2.dp).height(thin).background(Color.Black.copy(alpha = 0.7f)))
            }
            val knob: Dp = if (grabbed) 16.dp else 10.dp
            Box(
                Modifier.align(Alignment.CenterStart).offset(x = w * frac(marker) - knob / 2).size(knob)
                    .background(colors.TextPrimary, CircleShape)
                    .border(if (grabbed) 3.dp else 0.dp, if (grabbed) colors.FocusRing else Color.Transparent, CircleShape)
            )
            if (grabbed && pending != null) {
                val cardW = 204.dp
                val x = (w * frac(pending) - cardW / 2).coerceIn(0.dp, (w - cardW).coerceAtLeast(0.dp))
                val delta = pending - t.position
                val deltaText = (if (delta >= 0) "+" else "−") + shortDuration(kotlin.math.abs(delta))
                val chapter = chapters.lastOrNull { it.second <= pending }?.first
                Column(
                    Modifier.align(Alignment.BottomStart).offset(x = x, y = (-9).dp).width(cardW)
                        .wrapContentSize(unbounded = true, align = Alignment.BottomStart),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        Modifier.width(cardW)
                            .background(colors.BackgroundCard.copy(alpha = 0.96f), RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (preview != null) {
                            Image(
                                preview, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 3.dp)) {
                            LiveText(
                                when {
                                    !live -> shortDuration(pending)
                                    t.duration - pending < 1_000L -> stringResource(R.string.mpb_live)
                                    else -> stringResource(R.string.mpb_behind_live, shortDuration(t.duration - pending))
                                }, size = 13.sp, weight = FontWeight.ExtraBold, color = colors.TextPrimary)
                            Spacer(Modifier.weight(1f))
                            LiveText(deltaText, size = 10.sp, weight = FontWeight.Bold, color = colors.FocusRing)
                        }
                        if (chapter != null) {
                            LiveText(chapter, size = 10.sp, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.padding(horizontal = 3.dp))
                        }
                    }
                    Box(Modifier.width(2.dp).height(10.dp).background(colors.TextPrimary))
                }
            }
        }
        if (!live) Spacer(Modifier.width(10.dp))
        if (live) Unit
        else if (grabbed) {
            LiveText(stringResource(R.string.mpb_seek_hint), size = 11.sp, color = colors.TextSecondary)
        } else {
            LiveText(shortDuration(t.duration), size = 11.sp, color = colors.TextSecondary)
            Spacer(Modifier.width(10.dp))
            LiveText(stringResource(R.string.mpb_up_to_seek), size = 11.sp, color = colors.TextTertiary)
        }
    }
    if (live) Row(verticalAlignment = Alignment.CenterVertically) {
        LiveText(stringResource(R.string.nutube_live_start), size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
        Spacer(Modifier.weight(1f))
        LiveText(
            stringResource(if (grabbed) R.string.mpb_seek_hint else R.string.mpb_up_to_seek), size = 11.sp,
            color = if (grabbed) colors.TextSecondary else colors.TextTertiary,
        )
        Spacer(Modifier.weight(1f))
        LiveText(stringResource(R.string.mpb_live), size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
    }
    }
}

/**
 * Left / Right in full screen with the bar hidden: how far you've jumped so far (+15s, +30s…), where you are now,
 * and a thin line along the bottom of the screen.
 */
@Composable
internal fun BoxScope.NuTubeJumpTag(
    totalMs: Long,
    time: BarTimeline,
    /** A live stream: how far behind live it plays (0 at live), said instead of the times. */
    behindLiveMs: Long? = null,
) {
    val colors = NuvioTheme.colors
    val forward = totalMs >= 0
    val seconds = kotlin.math.abs(totalMs) / 1000
    val amount = (if (forward) "+" else "−") + (if (seconds >= 60) shortDuration(seconds * 1000) else "${seconds}s")
    LiveInterfaceSize {
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier.align(Alignment.CenterEnd).padding(end = 40.dp)
                    .background(glassColor(ModernPrefs.barGlass), RoundedCornerShape(18.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                    .padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(34.dp).background(colors.Secondary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (forward) Icons.Default.FastForward else Icons.Default.FastRewind, null, tint = colors.OnSecondary, modifier = Modifier.size(20.dp))
                }
                Column {
                    LiveText(amount, size = 20.sp, weight = FontWeight.ExtraBold, color = colors.TextPrimary)
                    if (time.duration > 0L) {
                        LiveText(
                            when {
                                behindLiveMs == null -> shortDuration(time.position) + " / " + shortDuration(time.duration)
                                behindLiveMs <= 0L -> stringResource(R.string.mpb_live)
                                else -> stringResource(R.string.mpb_behind_live, shortDuration(behindLiveMs))
                            }, size = 11.sp, color = colors.TextSecondary)
                    }
                }
            }
            if (time.duration > 0L) {
                BoxWithConstraints(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.18f))) {
                    Box(Modifier.width(maxWidth * (time.position.toFloat() / time.duration).coerceIn(0f, 1f)).fillMaxHeight().background(colors.Secondary))
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- pop-ups

/**
 * A pop-up over the NuTube player in the Modern style: a drawer on the right (the video stays visible beside it),
 * the theme's colours and highlight. It takes the highlight when it opens (and keeps trying until it lands, so a
 * slow TV can't leave the remote on nothing), keeps it inside until it closes, and closes with Back.
 * [content] gets the requester to put on the line that should take the highlight first.
 */
@Composable
internal fun NuTubeSheet(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    content: @Composable ColumnScope.(first: FocusRequester) -> Unit,
) {
    val first = remember { FocusRequester() }
    // A hold of OK that opened this pop-up (hold OK on a song or video) lets go in here: until OK is pressed
    // afresh inside, its repeats and release are ignored so they don't press the first line.
    val okReady = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) { muiTakeFocus(first) }
    MuiTheme {
        LiveInterfaceSize {
            Box(
                Modifier.fillMaxSize()
                    .onPreviewKeyEvent { e ->
                        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                        if (!ok) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) okReady[0] = true
                        !okReady[0]
                    }
                    .muiOwnsRemote(onClose)
            ) {
                Column(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(360.dp)
                        .background(muiSheetColor(ModernPrefs.barGlass))
                        .padding(horizontal = 18.dp, vertical = 24.dp)
                        .focusProperties { exit = { FocusRequester.Cancel } }
                        .focusGroup()
                ) {
                    LiveText(title, size = 18.sp, weight = FontWeight.Bold, color = Mui.Text, maxLines = 2, modifier = Modifier.padding(horizontal = 6.dp))
                    if (subtitle != null) {
                        LiveText(subtitle, size = 12.sp, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Spacer(Modifier.height(2.dp))
                        content(first)
                    }
                }
            }
        }
    }
}

/** A line in a [NuTubeSheet]: its name, what it is set to, a tick when it is the one picked. */
@Composable
internal fun NuTubeSheetRow(
    label: String,
    value: String? = null,
    selected: Boolean = false,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    MuiFocusBox(Modifier.fillMaxWidth(), shape = shape, scale = 1f, ring = false, requester = requester, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth()
                .muiRowFocus(focused, shape, idle = if (selected) Mui.accent.copy(alpha = 0.16f) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiveText(label, size = 15.sp, weight = if (selected) FontWeight.Bold else FontWeight.SemiBold, color = Mui.Text, maxLines = 1, modifier = Modifier.weight(1f))
            if (value != null) {
                Spacer(Modifier.width(10.dp))
                LiveText(value, size = 13.sp, color = if (focused) Mui.Text else Mui.Dim, maxLines = 1)
            }
            if (selected) {
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Default.Check, contentDescription = null, tint = Mui.accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** A pop-up that lists [choices] and closes once one is picked. The picked one takes the highlight first. */
@Composable
internal fun NuTubeChoiceSheet(title: String, choices: List<SheetChoice>, onClose: () -> Unit) {
    val start = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
    NuTubeSheet(title, onClose) { first ->
        choices.forEachIndexed { i, c ->
            NuTubeSheetRow(c.label, selected = c.selected, requester = if (i == start) first else null) {
                c.apply()
                onClose()
            }
        }
    }
}
