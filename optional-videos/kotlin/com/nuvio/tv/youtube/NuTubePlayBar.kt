/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.youtube

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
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
internal enum class PlayerSheet {
    NONE, DETAILS, DESCRIPTION, COMMENTS, PLAYLISTS, CHAPTERS, SETTINGS, CHAT_STYLE, CAPTIONS, AUDIO, QUALITY, SPEED, DOWNLOAD
}

/** The NuTube play bar's buttons, in the order they sit on the bar. */
internal enum class BarButton {
    CHANNEL, DESCRIPTION, SUBSCRIBE,
    BACK, PREVIOUS, PLAY, NEXT, FORWARD,
    GO_LIVE, LIKE, DISLIKE, COMMENTS, CHAT, SAVE, DOWNLOAD, CAPTIONS, SETTINGS,
}

/** Where the video is, for the seek line. */
internal class BarTimeline(val position: Long, val duration: Long, val buffered: Long)

/** How far each Right press jumps forward in full screen (and the forward button and Fast forward). */
internal const val NUTUBE_FORWARD_MS = 30_000L

/** How far each Left press jumps back in full screen (and the back button and Rewind). */
internal const val NUTUBE_BACK_MS = 10_000L

/** The speeds the Speed pop-up offers. */
internal val NUTUBE_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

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

/** How much of the suggestions peeks out under the buttons: the tops of their pictures. */
private val PEEK_HEIGHT = 50.dp

/**
 * The bar, laid out like YouTube's: the title at the top of the screen; at the bottom the seek line, then who made
 * the video on the left, playing in the middle, what you can do with it on the right, and the tops of the next
 * videos peeking out below. Its colours are the Nuvio theme's.
 */
@Composable
internal fun BoxScope.NuTubePlayBar(
    title: String,
    channel: String?,
    avatar: String?,
    subscribers: String?,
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
    chatOn: Boolean,
    liked: Boolean,
    disliked: Boolean,
    likeCount: String?,
    subscribed: Boolean,
    /** What came of the button just pressed ("Liked", "Sign in first…"); null when there's nothing to say. */
    message: String?,
    /** This video is saved in Downloads (or on its way there). */
    downloaded: Boolean,
    /** A live stream playing this far behind live; null at live, and for videos. */
    behindLiveMs: Long?,
    suggestions: List<YtItem>,
    suggestionsLoading: Boolean,
    /** The remote is in the suggestions: the row is open, not only peeking. */
    browsing: Boolean,
    /** The suggestion the remote is on. */
    suggestion: Int,
) {
    val colors = NuvioTheme.colors
    val fade = ModernPrefs.fullBar != "panel"
    val glass = glassColor(ModernPrefs.barGlass)
    val barShape = RoundedCornerShape(20.dp)
    val side = if (fade) 40.dp else 18.dp
    LiveInterfaceSize {
        Box(Modifier.matchParentSize()) {
            // ---- the title, who made it and when, at the top
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(glass, glass.copy(alpha = 0f))))
                    .padding(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 44.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LiveText(title, size = 20.sp, weight = FontWeight.Bold, color = colors.TextPrimary, maxLines = 2, shadow = true, modifier = Modifier.widthIn(max = 640.dp))
                    val second = listOfNotNull(channel?.takeIf { it.isNotBlank() }, meta?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
                    if (second.isNotEmpty()) LiveText(second, size = 12.sp, color = colors.TextPrimary, maxLines = 1, shadow = true)
                }
                Spacer(Modifier.width(16.dp))
                if (live) BarTag("● " + stringResource(R.string.mpb_live).uppercase(), LIVE_RED, Color.White)
                qualityChip?.let { Spacer(Modifier.width(6.dp)); BarChip(it) }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                if (message != null) LiveText(
                    message, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 2,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 40.dp)
                        .background(colors.BackgroundCard.copy(alpha = 0.96f), RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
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
                        .padding(top = if (fade) 40.dp else 14.dp)
                ) {
                    Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (canSeek && time.duration > 0L) {
                            SeekLine(time, pending, seekFocused, sponsor, if (live) emptyList() else chapters, preview, live, behindLiveMs)
                        }
                        BarButtons(
                            buttons, focused.takeIf { !seekFocused && !browsing }, paused, channel, avatar, subscribers,
                            captionsOn, chatOn, liked, disliked, likeCount, subscribed, downloaded,
                        )
                    }
                    val cards = suggestions.isNotEmpty() || suggestionsLoading || browsing
                    Spacer(Modifier.height(14.dp))
                    if (cards) Suggestions(suggestions, suggestionsLoading, browsing, suggestion, side)
                }
                if (!fade) Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun BarButtons(
    buttons: List<BarButton>,
    focused: BarButton?,
    paused: Boolean,
    channel: String?,
    avatar: String?,
    subscribers: String?,
    captionsOn: Boolean,
    chatOn: Boolean,
    liked: Boolean,
    disliked: Boolean,
    likeCount: String?,
    subscribed: Boolean,
    downloaded: Boolean,
) {
    @Composable
    fun plain(b: BarButton, icon: ImageVector, label: String, on: Boolean = false) {
        if (b in buttons) BarIcon(icon, label, focused == b, on = on, plain = true)
    }
    ThreePartRow(
        left = {
            if (BarButton.CHANNEL in buttons) ChannelButton(channel, avatar, subscribers, focused == BarButton.CHANNEL)
            if (BarButton.DESCRIPTION in buttons) BarWord(stringResource(R.string.nutube_description), focused == BarButton.DESCRIPTION)
            if (BarButton.SUBSCRIBE in buttons) BarWord(
                stringResource(if (subscribed) R.string.nutube_subscribed else R.string.nutube_subscribe), focused == BarButton.SUBSCRIBE,
            )
        },
        middle = {
            if (BarButton.BACK in buttons) BarIcon(
                Icons.Default.Replay, stringResource(R.string.remote_action_seek_back), focused == BarButton.BACK, named = false, jump = -1,
            )
            BarIcon(Icons.Default.SkipPrevious, stringResource(R.string.remote_button_previous), focused == BarButton.PREVIOUS, named = false)
            PlayButton(paused, focused == BarButton.PLAY)
            BarIcon(Icons.Default.SkipNext, stringResource(R.string.remote_button_next), focused == BarButton.NEXT, named = false)
            if (BarButton.FORWARD in buttons) BarIcon(
                Icons.Default.Replay, stringResource(R.string.remote_action_seek_forward), focused == BarButton.FORWARD, named = false, jump = 1,
            )
        },
        right = {
            if (BarButton.GO_LIVE in buttons) BarWord(stringResource(R.string.mpb_go_live), focused == BarButton.GO_LIVE)
            BarGroup {
                val like = stringResource(if (liked) R.string.nutube_liked else R.string.nutube_like).substringBefore('✓').trim()
                plain(
                    BarButton.LIKE, if (liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                    listOfNotNull(like, likeCount?.takeIf { it.isNotBlank() }).joinToString("  ·  "), liked,
                )
                plain(
                    BarButton.DISLIKE, if (disliked) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                    stringResource(if (disliked) R.string.nutube_disliked else R.string.nutube_dislike).substringBefore('✓').trim(), disliked,
                )
                plain(BarButton.COMMENTS, Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.nutube_comments))
                plain(
                    BarButton.CHAT, if (chatOn) Icons.AutoMirrored.Filled.Chat else Icons.AutoMirrored.Outlined.Chat,
                    stringResource(R.string.nutube_live_chat), chatOn,
                )
                plain(BarButton.SAVE, Icons.Outlined.BookmarkBorder, stringResource(R.string.nutube_save_to_playlist))
                plain(
                    BarButton.DOWNLOAD, if (downloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                    stringResource(if (downloaded) R.string.nutube_downloaded else R.string.nutube_download), downloaded,
                )
            }
            BarGroup {
                plain(
                    BarButton.CAPTIONS, if (captionsOn) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaption,
                    stringResource(R.string.iptv_player_captions), captionsOn,
                )
                plain(BarButton.SETTINGS, Icons.Default.Settings, stringResource(R.string.mpb_settings))
            }
        },
    )
}

/**
 * The bar's three groups: one at each end and one in the middle of the screen. A long name on a highlighted button
 * moves the middle group aside; when all three don't fit (large Interface size, long words) they are drawn smaller.
 */
@Composable
private fun ThreePartRow(
    left: @Composable RowScope.() -> Unit,
    middle: @Composable RowScope.() -> Unit,
    right: @Composable RowScope.() -> Unit,
) {
    val part: @Composable (@Composable RowScope.() -> Unit) -> Unit = { content ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
    Layout(
        content = { part(left); part(middle); part(right) },
        modifier = Modifier.fillMaxWidth()
    ) { parts, constraints ->
        val placed = parts.map { it.measure(Constraints()) }
        val width = constraints.maxWidth
        val gap = 14.dp.roundToPx()
        val needed = placed.sumOf { it.width } + gap * 2
        val k = if (needed > width) width.toFloat() / needed else 1f
        val sizes = placed.map { (it.width * k).toInt() }
        val space = (gap * k).toInt()
        val rightX = width - sizes[2]
        val middleX = ((width - sizes[1]) / 2)
            .coerceAtMost(rightX - space - sizes[1])
            .coerceAtLeast(sizes[0] + space)
        val height = ((placed.maxOfOrNull { it.height } ?: 0) * k).toInt()
        layout(width, height) {
            listOf(0, middleX, rightX).forEachIndexed { i, x ->
                val item = placed[i]
                item.placeWithLayer(x, ((height - item.height * k) / 2f).toInt()) {
                    scaleX = k
                    scaleY = k
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/**
 * "Up next and suggestions" under the buttons. Closed, only the tops of the cards show; Down opens the row, then
 * Left / Right picks a video, OK plays it, Up or Back goes back up.
 */
@Composable
private fun Suggestions(items: List<YtItem>, loading: Boolean, open: Boolean, at: Int, side: Dp) {
    val colors = NuvioTheme.colors
    val row = rememberLazyListState()
    LaunchedEffect(at) { row.animateScrollToItem((at - 1).coerceAtLeast(0)) }
    Column(
        Modifier.fillMaxWidth()
            .animateContentSize(tween(220))
            .then(if (open) Modifier.padding(bottom = 14.dp) else Modifier.height(PEEK_HEIGHT))
            .clipToBounds()
            .wrapContentHeight(align = Alignment.Top, unbounded = true)
    ) {
        if (open) LiveText(
            stringResource(R.string.nutube_more_title), size = 14.sp, weight = FontWeight.Bold, color = colors.TextPrimary,
            modifier = Modifier.padding(start = side, bottom = 4.dp),
        )
        when {
            items.isNotEmpty() -> LazyRow(
                state = row, userScrollEnabled = false,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 4.dp),
            ) {
                itemsIndexed(items, key = { i, item -> item.videoId + "#" + i }) { i, item -> SuggestionCard(item, open && i == at) }
            }
            // The cards' places while YouTube answers, so the bar doesn't jump up when they arrive.
            loading -> LazyRow(
                userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 4.dp),
            ) {
                items(5) { Box(Modifier.width(188.dp).aspectRatio(16f / 9f).background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(11.dp))) }
            }
            else -> LiveText(
                stringResource(R.string.nutube_no_recommendations), size = 12.sp, color = colors.TextSecondary,
                modifier = Modifier.padding(horizontal = side),
            )
        }
    }
}

@Composable
private fun SuggestionCard(item: YtItem, focused: Boolean) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(11.dp)
    // Every card as tall as one with a two-line title, so the row keeps its height while you move along it.
    val words = with(LocalDensity.current) { 48.sp.toDp() } + 6.dp
    Column(Modifier.width(188.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .border(if (focused) 2.dp else 0.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
                .padding(if (focused) 4.dp else 0.dp).clip(shape).background(Color.White.copy(alpha = 0.10f))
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
        Column(Modifier.heightIn(min = words).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            LiveText(item.title, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 2, lineHeight = 15.sp)
            item.author?.takeIf { it.isNotBlank() }?.let { LiveText(it, size = 11.sp, color = colors.TextSecondary, maxLines = 1, lineHeight = 14.sp) }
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

/** The highlighted button is filled with the theme's highlight colour; what's drawn on it stays readable on any theme. */
@Composable
private fun onHighlight(): Color =
    if (NuvioTheme.colors.FocusRing.luminance() > 0.3f) NuvioTheme.colors.TextInverse else NuvioTheme.colors.TextPrimary

/** Buttons that sit together in one rounded shape. */
@Composable
private fun BarGroup(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.height(32.dp).background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp)).padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** A button that is a word (Description, Subscribe, Go live). */
@Composable
private fun BarWord(label: String, focused: Boolean) {
    val colors = NuvioTheme.colors
    Box(
        Modifier.height(32.dp)
            .background(if (focused) colors.FocusRing else Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        LiveText(label, size = 12.sp, weight = FontWeight.SemiBold, color = if (focused) onHighlight() else colors.TextPrimary)
    }
}

/**
 * An icon button. Highlighted it shows its name too, unless it isn't [named]; the theme's accent is on the icon when
 * it is switched on. [plain]: inside a [BarGroup], so it has no background of its own. [jump] draws the back 10 /
 * forward 30 seconds icon.
 */
@Composable
private fun BarIcon(
    icon: ImageVector,
    label: String,
    focused: Boolean,
    on: Boolean = false,
    plain: Boolean = false,
    named: Boolean = true,
    jump: Int = 0,
) {
    val colors = NuvioTheme.colors
    val size = if (plain) 28.dp else 32.dp
    val fg = if (focused) onHighlight() else colors.TextPrimary
    val tint = if (on && !focused) colors.Secondary else fg
    val words = focused && named
    Row(
        Modifier.height(size)
            .then(if (words) Modifier else Modifier.width(size))
            .background(
                when { focused -> colors.FocusRing; plain -> Color.Transparent; else -> Color.White.copy(alpha = 0.14f) },
                RoundedCornerShape(size / 2)
            )
            .padding(horizontal = if (words) 11.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        if (jump != 0) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                Icon(
                    icon, contentDescription = label, tint = tint,
                    modifier = Modifier.fillMaxSize().graphicsLayer { if (jump > 0) scaleX = -1f }
                )
                LiveText(((if (jump > 0) NUTUBE_FORWARD_MS else NUTUBE_BACK_MS) / 1000).toString(), size = 7.sp, weight = FontWeight.Bold, color = tint, modifier = Modifier.offset(y = 1.dp))
            }
        } else Icon(icon, contentDescription = if (words) null else label, tint = tint, modifier = Modifier.size(17.dp))
        if (words) LiveText(label, size = 12.sp, weight = FontWeight.Bold, color = fg)
    }
}

/** Play / Pause, the big round one in the middle. */
@Composable
private fun PlayButton(paused: Boolean, focused: Boolean) {
    val colors = NuvioTheme.colors
    Box(
        Modifier.size(44.dp).background(if (focused) colors.FocusRing else Color.White.copy(alpha = 0.20f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
            contentDescription = stringResource(if (paused) R.string.mpb_play else R.string.mpb_pause),
            tint = if (focused) onHighlight() else colors.TextPrimary, modifier = Modifier.size(24.dp)
        )
    }
}

/** The channel's picture. Highlighted it also says whose channel it opens, and how many follow it. */
@Composable
private fun ChannelButton(name: String?, avatar: String?, subscribers: String?, focused: Boolean) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.height(32.dp).background(if (focused) colors.FocusRing else Color.White.copy(alpha = 0.14f), shape).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(colors.BackgroundCard), contentAlignment = Alignment.Center) {
            LiveText(name.orEmpty().trim().take(1).uppercase(), size = 14.sp, weight = FontWeight.Bold, color = colors.TextPrimary)
            if (!avatar.isNullOrBlank()) AsyncImage(
                model = avatar, contentDescription = stringResource(R.string.nutube_open_channel), contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        val words = listOfNotNull(name?.takeIf { it.isNotBlank() }, subscribers?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
        if (focused && words.isNotEmpty()) LiveText(
            words, size = 12.sp, weight = FontWeight.Bold, color = onHighlight(), maxLines = 1,
            modifier = Modifier.padding(start = 8.dp, end = 10.dp).widthIn(max = 200.dp)
        )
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
    /** A live stream: how far behind live it plays; null at live. */
    behindLiveMs: Long? = null,
) {
    val colors = NuvioTheme.colors
    val span = t.duration.coerceAtLeast(1L).toFloat()
    fun frac(ms: Long) = (ms / span).coerceIn(0f, 1f)
    val marker = pending ?: t.position
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // Where it is and the chapter's name on the left, how long it is on the right.
        Row(verticalAlignment = Alignment.CenterVertically) {
            val behind = if (pending != null) (t.duration - pending).takeIf { it >= 1_000L } else behindLiveMs
            val here = when {
                !live -> listOfNotNull(shortDuration(marker), chapters.lastOrNull { it.second <= marker }?.first).joinToString("  ·  ")
                behind != null -> stringResource(R.string.mpb_behind_live, shortDuration(behind))
                else -> stringResource(R.string.mpb_live)
            }
            LiveText(here, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, modifier = Modifier.weight(1f))
            if (grabbed) {
                Spacer(Modifier.width(12.dp))
                LiveText(stringResource(R.string.mpb_seek_hint), size = 11.sp, color = colors.TextSecondary)
            }
            Spacer(Modifier.width(12.dp))
            LiveText(
                if (live) stringResource(R.string.mpb_live) else shortDuration(t.duration),
                size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(18.dp)) {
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
                if (start > 0L) Box(Modifier.align(Alignment.CenterStart).offset(x = w * frac(start) - 1.5.dp).width(3.dp).height(thin).background(Color.Black.copy(alpha = 0.7f)))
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

/** One line of the player's Settings pop-up. */
internal class PlayerSetting(val label: String, val value: String? = null, val onClick: () -> Unit)

/** The gear on the bar: everything about the video that isn't a button of its own. [start] takes the highlight first. */
@Composable
internal fun NuTubeSettingsSheet(rows: List<PlayerSetting>, start: Int, onPicked: (Int) -> Unit, onClose: () -> Unit) {
    val at = start.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
    NuTubeSheet(stringResource(R.string.mpb_settings), onClose) { first ->
        rows.forEachIndexed { i, row ->
            NuTubeSheetRow(row.label, value = row.value, requester = if (i == at) first else null) {
                onPicked(i)
                row.onClick()
            }
        }
    }
}
