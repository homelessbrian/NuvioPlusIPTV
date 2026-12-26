package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The Modern Interface's play bar (mockups 4, 4b, 4c and 24). Same data, same remote keys and the
 * same buttons as the classic bar (LiveTvPlayerPanel), drawn in the new look:
 *  - the show's poster stands above the bar's top-left corner (Show posters on);
 *  - the channel, what's on and its times, the quality tag and the clock on one line;
 *  - the seek line with "Up to seek"; while seeking, a card above it says the time and where you are;
 *  - behind live: how far behind on the line and a Go live button first in the row;
 *  - no 30-second skip buttons (Up to seek, then Left / Right);
 *  - Quick Channels stay hidden under the bar until Down, with a small hint saying so.
 * Colours come from the app theme; the bar's see-through level follows Bar darkness; sizes follow
 * Interface size (the Modern player is drawn inside it).
 */
@Composable
internal fun ModernPlayBar(
    channel: LiveChannel,
    mode: PanelMode,
    full: Boolean,
    title: String,
    meta: String,
    description: String?,
    poster: String?,
    showPosters: Boolean,
    timeline: PanelTimeline?,
    paused: Boolean,
    controls: List<PanelControl>,
    focused: PanelControl?,
    clock: String,
    resolution: String?,
    showNumber: Boolean,
    nextTitle: String?,
    nextTime: String?,
    catchupAvailable: Boolean,
    recent: List<PanelRecent>?,
    recentFocus: Int?,
    games: List<PanelGame>?,
    hideScores: Boolean,
    use24h: Boolean,
    recentClear: Boolean,
    rowLists: List<PanelRowTab>,
    rowSelected: String?,
    rowPillsFocused: Boolean,
    playingKey: String?,
    browsing: Boolean,
    modifier: Modifier,
    audioBadge: String?,
    background: String,
    hidden: Set<String>,
    bellOn: Boolean,
    pinOn: Boolean,
    onBackupsBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    programAt: (Long) -> String?,
    audioLabel: String,
    favoriteOn: Boolean,
    recordingOn: Boolean,
    playingRecording: Boolean,
    seekPreviewUntilMs: Long = 0L,
) {
    val colors = NuvioTheme.colors
    fun on(part: String) = part !in hidden
    val showProgress = timeline != null && (on(BarPart.PROGRESS) || mode != PanelMode.LIVE || paused)
    val showChannel = on(BarPart.CHANNEL)
    val showTags = on(BarPart.TAGS)
    val showClock = on(BarPart.CLOCK) && clock.isNotEmpty()
    val showNext = on(BarPart.NEXT) && nextTitle != null && mode == PanelMode.LIVE
    val desc = description?.takeIf { it.isNotBlank() && on(BarPart.DESCRIPTION) }
    val withRow = full && recent != null && rowLists.isNotEmpty() && on(BarPart.RECENT)
    val inRow = recentFocus != null || rowPillsFocused
    val rowOpen = withRow && inRow
    val selectedTab = rowLists.firstOrNull { it.id == rowSelected } ?: rowLists.firstOrNull()
    // A game on now: its game card stands in the poster's place, as in the guide.
    val game = if (mode == PanelMode.LIVE && !browsing) com.nuvio.tv.livetv.sports.rememberLiveGameOn(channel.key) else null
    val posterShown = on(BarPart.POSTER) && showPosters && (!poster.isNullOrBlank() || game != null)
    val marks = androidx.compose.runtime.remember(title) { titleMarks(title) }

    val fade = ModernPrefs.fullBar != "panel"
    val glass = glassColor(background)
    val barShape = RoundedCornerShape(20.dp)
    val posterW = 72.dp
    val posterH = 108.dp
    // The poster's bottom lines up with the bottom of the description line (or the title line when there is none):
    // it rises above the bar by what is left of its height. The rows report where they end.
    val barDensity = androidx.compose.ui.platform.LocalDensity.current
    var headBottomPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var descBottomPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val hasDescRow = desc != null || showNext
    // The rows report where they end inside the bar's padding, so the bar's top padding is added back.
    val barTopPad = if (fade) 30.dp else 14.dp
    val lineBottom = with(barDensity) {
        val measured = (if (hasDescRow) descBottomPx else headBottomPx).takeIf { it > 0f }?.toDp()
        barTopPad + (measured ?: (33.dp + (if (hasDescRow) 25.dp else 0.dp)))
    }
    val posterRise = (posterH - lineBottom).coerceAtLeast(0.dp)

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth()
                .padding(horizontal = if (fade) 0.dp else 18.dp)
                .padding(top = if (posterShown) posterRise + 8.dp else 8.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .then(
                        // Fade style: clear at the top, darkening faster than an even ramp so the text sits on a darker
                        // middle, and darker at the bottom; every Bar darkness level keeps its own step.
                        if (fade) Modifier.background(Brush.verticalGradient(
                            0f to glass.copy(alpha = 0f),
                            0.5f to glass.copy(alpha = (glass.alpha - 0.14f).coerceIn(0f, 1f)),
                            1f to glass.copy(alpha = (glass.alpha + 0.18f).coerceAtMost(1f))
                        ))
                        else Modifier.background(glass, barShape).border(1.dp, Color.White.copy(alpha = 0.10f), barShape)
                    )
                    .padding(start = if (fade) 40.dp else 18.dp, end = if (fade) 40.dp else 18.dp, top = barTopPad, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // ---- channel, what's on, tags, clock
                Row(Modifier.onGloballyPositioned { headBottomPx = it.positionInParent().y + it.size.height }, verticalAlignment = Alignment.CenterVertically) {
                    if (posterShown) Spacer(Modifier.width(posterW + 14.dp))
                    if (showChannel && !channel.logo.isNullOrBlank()) {
                        Box(
                            Modifier.size(width = 44.dp, height = 32.dp).background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center
                        ) { ChannelLogo(channel.logo, backup = channel.logoBackup, size = 26.dp) }
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        val head = if (showChannel) ((if (showNumber) "${channel.number}  " else "") + channel.name) else marks.title
                        LiveText(head, size = 15.sp, weight = FontWeight.Bold, color = colors.TextPrimary, maxLines = 1)
                        val times = timeline?.takeIf { mode == PanelMode.LIVE }?.let { it.leftLabel + " – " + it.rightLabel }
                        // The show's title stands out from its times: as big as the channel's name, in the same colour.
                        val show = if (showChannel) marks.title else ""
                        val rest = listOfNotNull(times, meta.takeIf { it.isNotBlank() }).joinToString("  ·  ")
                        if (show.isNotEmpty() || rest.isNotEmpty()) LiveText(
                            if (show.isNotEmpty() && rest.isNotEmpty()) "  ·  $rest" else rest,
                            size = 12.sp, color = colors.TextSecondary, maxLines = 1, marquee = true,
                            lead = show,
                            leadStyle = androidx.compose.ui.text.SpanStyle(
                                color = colors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                    if (showTags) {
                        Spacer(Modifier.width(10.dp))
                        when (mode) {
                            PanelMode.LIVE -> if (!browsing) LiveTag("● " + stringResource(R.string.home_hero_live), LIVE_RED, Color.White)
                            PanelMode.CATCHUP -> LiveTag(
                                stringResource(if (playingRecording) R.string.mpb_recording else R.string.iptv_guide_catch_up).uppercase(),
                                colors.Secondary, colors.OnSecondary,
                            )
                            PanelMode.SHIFT -> Unit // the line says how far behind live
                        }
                        if (mode == PanelMode.LIVE) com.nuvio.tv.livetv.sports.SportsScoreTag(channel.key)
                        if (marks.isNew && mode == PanelMode.LIVE) { Spacer(Modifier.width(6.dp)); ModernChip(stringResource(R.string.iptv_panel_new)) }
                        resolution?.let { Spacer(Modifier.width(6.dp)); ModernChip(qualityTag(it)) }
                        audioBadge?.let { Spacer(Modifier.width(6.dp)); ModernChip(it) }
                        if (catchupAvailable && mode == PanelMode.LIVE) { Spacer(Modifier.width(6.dp)); ModernChip(stringResource(R.string.iptv_guide_catch_up).uppercase()) }
                    }
                    if (showClock) {
                        Spacer(Modifier.width(12.dp))
                        LiveText(clock, size = 13.sp, weight = FontWeight.SemiBold, color = colors.TextSecondary)
                    }
                }
                if (desc != null || showNext) {
                    Row(Modifier.onGloballyPositioned { descBottomPx = it.positionInParent().y + it.size.height }, verticalAlignment = Alignment.CenterVertically) {
                        if (posterShown) Spacer(Modifier.width(posterW + 14.dp))
                        if (desc != null) ScrollingDescription(desc, size = 12.sp, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.weight(1f))
                        else Spacer(Modifier.weight(1f))
                        if (showNext) {
                            Spacer(Modifier.width(12.dp))
                            LiveText(
                                stringResource(R.string.mpb_up_next) + (nextTime?.let { " " + it.substringBefore(" –") } ?: "") + "  " + nextTitle,
                                size = 11.sp, color = colors.TextTertiary, maxLines = 1, modifier = Modifier.widthIn(max = 260.dp)
                            )
                        }
                    }
                }
                // ---- the seek line
                if (showProgress && timeline != null) {
                    ModernSeekLine(
                        timeline, grabbed = focused == PanelControl.TIMELINE && !inRow,
                        canSeek = full && PanelControl.TIMELINE in controls, use24h = use24h, programAt = programAt,
                        elapsedTime = playingRecording && timeline.liveMs == null,
                        seekPreviewUntilMs = seekPreviewUntilMs,
                    )
                } else if (timeline != null) {
                    LiveText(timeline.leftLabel + " – " + timeline.rightLabel + "  ·  " + timeline.status, size = 12.sp, color = colors.TextSecondary)
                }
                // ---- the buttons (OK, Left / Right, or paused). Every button fits on the bar: when the row is
                // wider than the bar, the buttons that aren't highlighted show just their icon (the highlighted one
                // keeps its name), and if that is still too wide the row is drawn a little smaller.
                if (full) {
                    val buttons = controls.filter { it != PanelControl.TIMELINE }
                    FitButtonsRow { compact ->
                        buttons.forEach { c ->
                            val f = focused == c && !inRow
                            val io = compact && !f
                            when (c) {
                                PanelControl.LIVE -> ModernPill(null, stringResource(R.string.mpb_go_live), f, dot = true)
                                PanelControl.PLAY -> ModernPill(
                                    if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    stringResource(if (paused) R.string.mpb_play else R.string.mpb_pause), f, iconOnly = true
                                )
                                PanelControl.CHANNELS -> ModernPill(Icons.Default.Tv, stringResource(R.string.mpb_channels), f, iconOnly = io)
                                PanelControl.GUIDE -> ModernPill(Icons.Default.Layers, stringResource(R.string.mpb_tv_guide), f, iconOnly = io)
                                PanelControl.GAME -> ModernPill(Icons.Default.Leaderboard, stringResource(R.string.mpb_game), f, iconOnly = io)
                                PanelControl.BACKUPS -> Box(Modifier.onGloballyPositioned { onBackupsBounds(it.boundsInWindow()) }) {
                                    ModernPill(Icons.Default.FilterNone, stringResource(R.string.mpb_backups), f, iconOnly = io)
                                }
                                PanelControl.FAVORITE -> ModernPill(if (favoriteOn) Icons.Default.Star else Icons.Default.StarBorder, stringResource(R.string.mpb_favorite), f, on = favoriteOn, iconOnly = io)
                                PanelControl.AUDIO -> ModernPill(Icons.Default.Headphones, audioLabel.takeIf { it.isNotBlank() }?.take(14) ?: stringResource(R.string.mpb_audio), f, iconOnly = io)
                                PanelControl.RECORD -> ModernPill(
                                    Icons.Default.FiberManualRecord,
                                    stringResource(if (recordingOn) R.string.mpb_recording else R.string.mpb_record), f,
                                    tint = if (recordingOn) LIVE_RED else null, iconOnly = io,
                                )
                                PanelControl.QUALITY -> ModernPill(Icons.Default.HighQuality, stringResource(R.string.mpb_quality), f, iconOnly = io)
                                PanelControl.SPORTS -> ModernPill(Icons.Default.GridView, stringResource(R.string.mpb_multiview), f, iconOnly = io)
                                PanelControl.PIN -> ModernPill(if (pinOn) Icons.Default.PushPin else Icons.Outlined.PushPin, stringResource(R.string.mpb_pin), f, on = pinOn, iconOnly = io)
                                PanelControl.BELL -> ModernPill(if (bellOn) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, stringResource(R.string.mpb_remind), f, on = bellOn, iconOnly = io)
                                PanelControl.MORE -> ModernPill(Icons.Default.MoreHoriz, stringResource(R.string.mpb_more), f, iconOnly = true)
                                else -> Unit
                            }
                        }
                    }
                }
                // ---- Quick Channels: hidden under the bar until Down. They are part of the bar itself: inside the
                // same fade (fade style) or the same card, at the bar's width (card / panel style). The hint that they
                // are there sits under the buttons, inside the fade, which reaches the bottom of the screen.
                if (rowOpen && selectedTab != null) {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        ModernRowHeader(rowLists, selectedTab, rowPillsFocused)
                        Spacer(Modifier.height(8.dp))
                        if (games != null && selectedTab.kind == PanelRowTab.Kind.GAMES) ModernGamesRow(games, recentFocus, hideScores, use24h)
                        else ModernRecentRow(recent.orEmpty(), recentFocus, recentClear, playingKey, showNumber)
                    }
                } else if (withRow) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = colors.TextTertiary, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        LiveText(stringResource(R.string.mpb_down_for_quick_channels), size = 10.sp, color = colors.TextTertiary)
                    }
                }
            }
            // ---- the poster, standing above the bar's top-left corner
            if (posterShown) {
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.padding(start = if (fade) 40.dp else 18.dp).offset(y = -posterRise)
                        .size(posterW, posterH)
                        .background(colors.BackgroundCard, shape)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                        .clip(shape),
                    contentAlignment = Alignment.Center
                ) {
                    if (game != null) com.nuvio.tv.livetv.sports.SportsPosterCard(game, Modifier.fillMaxSize())
                    else LivePosterImage(poster!!, Modifier.fillMaxSize()) {
                        ChannelLogo(channel.logo, backup = channel.logoBackup, size = 34.dp)
                    }
                }
            }
        }
        // The card / panel style stands off the bottom edge by the same margin as its sides (also the small bar shown
        // while channel surfing, which used to touch the bottom); the fade runs to the screen's bottom edge.
        if (!fade) Spacer(Modifier.height(18.dp))
    }
}

/**
 * The play bar's button row, always as wide as the bar at most: measured with every name first; when that is too
 * wide it is laid out [compact] (icons only, except the highlighted button), and anything still too wide is drawn
 * smaller to fit.
 */
@Composable
internal fun FitButtonsRow(content: @Composable (compact: Boolean) -> Unit) {
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        val gap = 7.dp.roundToPx()
        fun row(compact: Boolean): @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { content(compact) }
        }
        val probe = subcompose("probe", row(false)).map { it.measure(androidx.compose.ui.unit.Constraints()) }
        val compact = probe.sumOf { it.width } + gap * (probe.size - 1).coerceAtLeast(0) > c.maxWidth
        val real = subcompose("real", row(compact)).map { it.measure(androidx.compose.ui.unit.Constraints()) }
        val w = real.maxOfOrNull { it.width } ?: 0
        val h = real.maxOfOrNull { it.height } ?: 0
        val k = if (w > c.maxWidth && w > 0) c.maxWidth.toFloat() / w else 1f
        layout(c.maxWidth, (h * k).toInt()) {
            real.forEach {
                it.placeWithLayer(0, ((h * k - h) / 2f).toInt()) {
                    scaleX = k; scaleY = k
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }
            }
        }
    }
}

/** "1080p · 50 FPS" → "FHD · 50 FPS", as the mockups tag the picture. */
private fun qualityTag(res: String): String {
    val height = res.substringBefore("p").trim().toIntOrNull() ?: return res.uppercase()
    val tag = when {
        height >= 2000 -> "4K"
        height >= 1000 -> "FHD"
        height >= 700 -> "HD"
        else -> "SD"
    }
    val fps = res.substringAfter(" · ", "").takeIf { it.isNotBlank() }
    return if (fps != null) "$tag · $fps" else tag
}

@Composable
private fun ModernChip(text: String) {
    LiveText(
        text, size = 10.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary,
        modifier = Modifier.background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/**
 * A button on the bar: a rounded pill with an icon and its name. Where the remote is: the theme's
 * focus ring around it; switched on (pinned, reminder set): the theme's accent on the icon.
 */
@Composable
private fun ModernPill(icon: ImageVector?, label: String, focused: Boolean, on: Boolean = false, iconOnly: Boolean = false, dot: Boolean = false, tint: Color? = null) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val bg = if (focused) colors.FocusBackground else Color.White.copy(alpha = 0.08f)
    val fg = colors.TextPrimary
    Row(
        Modifier.height(30.dp)
            .background(bg, shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .padding(horizontal = if (iconOnly) 7.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dot) Box(Modifier.size(7.dp).background(LIVE_RED, CircleShape))
        if (icon != null) Icon(icon, contentDescription = if (iconOnly) label else null, tint = tint ?: if (on) colors.Secondary else fg, modifier = Modifier.size(15.dp))
        if (!iconOnly) LiveText(label, size = 11.sp, weight = if (focused) FontWeight.Bold else FontWeight.SemiBold, color = fg)
    }
}

/**
 * The seek line. Idle: "Up to seek" (or how far behind live you are) at its end. While seeking —
 * the line grabbed (Up), or any seek jump with ◀ ▶ — the handle, and a card above it with the
 * seek picture (or why there is none yet), the time you're at and where that is.
 */
@Composable
private fun ModernSeekLine(
    t: PanelTimeline, grabbed: Boolean, canSeek: Boolean, use24h: Boolean,
    programAt: (Long) -> String?, elapsedTime: Boolean, seekPreviewUntilMs: Long = 0L,
) {
    val colors = NuvioTheme.colors
    val span = (t.endMs - t.startMs).coerceAtLeast(1L).toFloat()
    fun frac(ms: Long) = ((ms - t.startMs) / span).coerceIn(0f, 1f)
    // Wall-clock timelines (live, pause buffer, catch-up) against a replay's own 0…length.
    val wallClock = !elapsedTime && t.startMs > 1_000_000_000_000L
    val behindMs = t.liveMs?.let { (it - t.positionMs).coerceAtLeast(0L) } ?: 0L
    val behind = behindMs > 20_000L
    val behindText = stringResource(R.string.mpb_behind_live, shortDuration(behindMs))
    Row(verticalAlignment = Alignment.CenterVertically) {
        LiveText(t.leftLabel.removePrefix("From "), size = 11.sp, color = colors.TextSecondary)
        Spacer(Modifier.width(10.dp))
        BoxWithConstraints(Modifier.weight(1f).height(18.dp)) {
            val w = maxWidth
            val thin = 5.dp
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(thin).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(3.dp)))
            t.recordedUntilMs?.let { r ->
                Box(Modifier.align(Alignment.CenterStart).width(w * frac(r)).height(thin).background(Color.White.copy(alpha = 0.30f), RoundedCornerShape(3.dp)))
            }
            Box(Modifier.align(Alignment.CenterStart).width(w * frac(t.positionMs)).height(thin).background(colors.TextPrimary.copy(alpha = 0.85f), RoundedCornerShape(3.dp)))
            t.breaks.forEach { (from, to) ->
                val x = w * frac(from)
                Box(Modifier.align(Alignment.CenterStart).offset(x = x).width((w * frac(to) - x).coerceAtLeast(2.dp)).height(thin).background(colors.Secondary.copy(alpha = 0.9f)))
            }
            t.liveMs?.let { l ->
                Box(Modifier.align(Alignment.CenterStart).offset(x = (w * frac(l)) - 1.dp).width(2.dp).fillMaxHeight().background(LIVE_RED))
            }
            // The seek preview card shows while the line is grabbed, and for a moment after any
            // seek jump (◀ ▶ with the bar closed or just the banner up), like the main player's
            // thumbnail does. A seek the player screen noted covers the first ◀ ▶ press, which
            // brings the bar up already at the new spot, so no jump is seen here.
            val lastThumbPos = androidx.compose.runtime.remember { longArrayOf(Long.MIN_VALUE) }
            val lastThumbStart = androidx.compose.runtime.remember { longArrayOf(Long.MIN_VALUE) }
            var seekingUntil by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
            var seekClock by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.elapsedRealtime())
            }
            androidx.compose.runtime.LaunchedEffect(t.positionMs, t.startMs, grabbed) {
                val previous = lastThumbPos[0]
                val previousStart = lastThumbStart[0]
                lastThumbPos[0] = t.positionMs
                lastThumbStart[0] = t.startMs
                // Any jump of more than a few seconds is a seek. A new show or channel (the bar's
                // start moved a long way) is not, even though the position jumps with it.
                if (grabbed || (previous != Long.MIN_VALUE && kotlin.math.abs(t.startMs - previousStart) <= 6_000L &&
                        kotlin.math.abs(t.positionMs - previous) > 6_000L)
                ) {
                    seekingUntil = android.os.SystemClock.elapsedRealtime() + 2_000L
                }
                seekClock = android.os.SystemClock.elapsedRealtime()
                val wait = seekingUntil - seekClock
                if (wait > 0) {
                    kotlinx.coroutines.delay(wait + 50)
                    seekClock = android.os.SystemClock.elapsedRealtime()
                }
            }
            androidx.compose.runtime.LaunchedEffect(seekPreviewUntilMs) {
                seekClock = android.os.SystemClock.elapsedRealtime()
                val wait = seekPreviewUntilMs - seekClock
                if (wait > 0) {
                    kotlinx.coroutines.delay(wait + 50)
                    seekClock = android.os.SystemClock.elapsedRealtime()
                }
            }
            val recentSeek = seekClock < seekingUntil || seekClock < seekPreviewUntilMs
            if (grabbed || behind || recentSeek) {
                val knob: Dp = if (grabbed) 16.dp else 12.dp
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (w * frac(t.positionMs)) - knob / 2).size(knob)
                        .background(colors.TextPrimary, CircleShape)
                        .border(if (grabbed) 3.dp else 0.dp, if (grabbed) colors.FocusRing else Color.Transparent, CircleShape)
                )
            }
            if (grabbed || recentSeek) {
                // The seek preview card (board 4c): the picture at that spot (or why there is none)
                // when seek thumbnails are enabled, then the time you're at and where that is.
                val thumbSettings by com.nuvio.tv.livetv.thumbs.SeekThumbSettings.values.collectAsState()
                val version by com.nuvio.tv.livetv.thumbs.SeekThumbs.version.collectAsState()
                val messages by com.nuvio.tv.livetv.thumbs.SeekThumbs.messages.collectAsState()
                val owner = com.nuvio.tv.livetv.thumbs.SeekThumbs.Owner.LIVE
                val origin = com.nuvio.tv.livetv.thumbs.SeekThumbs.origin(owner)
                val thumbAt = if (origin != null) (t.positionMs - origin).coerceAtLeast(0L) else (t.positionMs - t.startMs).coerceAtLeast(0L)
                androidx.compose.runtime.LaunchedEffect(thumbAt, thumbSettings.enabled) {
                    if (!thumbSettings.enabled) return@LaunchedEffect
                    com.nuvio.tv.livetv.thumbs.SeekThumbs.want(owner, thumbAt)
                }
                val picture = if (thumbSettings.enabled) androidx.compose.runtime.remember(thumbAt, version) { com.nuvio.tv.livetv.thumbs.SeekThumbs.frame(owner, thumbAt) } else null
                val context = androidx.compose.ui.platform.LocalContext.current
                // No picture yet: say why (making them, paused, none for this kind of stream)
                // instead of leaving the card silently pictureless.
                val message = if (thumbSettings.enabled) {
                    messages[owner]?.let { com.nuvio.tv.livetv.thumbs.seekThumbMessageText(context, it) }
                        ?: stringResource(R.string.iptv_thumbs_msg_making)
                } else null
                val showCard = grabbed || (thumbSettings.enabled && (picture != null || message != null))
                if (showCard) {
                    val cardW = 204.dp
                    val x = (w * frac(t.positionMs) - cardW / 2).coerceIn(0.dp, (w - cardW).coerceAtLeast(0.dp))
                    val at = if (wallClock) formatClock(t.positionMs, use24h) else shortDuration(t.positionMs - t.startMs)
                    val where = listOfNotNull(
                        behindText.takeIf { behind },
                        if (wallClock) programAt(t.positionMs) else null,
                    ).joinToString(" · ").ifEmpty { t.status }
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
                            if (picture != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = androidx.compose.runtime.remember(picture) { picture.asImageBitmap() },
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                                )
                            } else if (!message.isNullOrEmpty()) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    androidx.tv.material3.Text(
                                        message,
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 12.sp,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 3.dp)) {
                                LiveText(at, size = 13.sp, weight = FontWeight.ExtraBold, color = colors.TextPrimary)
                                Spacer(Modifier.width(7.dp))
                                LiveText(where, size = 10.sp, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                            }
                        }
                        Box(Modifier.width(2.dp).height(10.dp).background(colors.TextPrimary))
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        when {
            grabbed -> LiveText(stringResource(R.string.mpb_seek_hint), size = 11.sp, color = colors.TextSecondary)
            behind -> LiveText(behindText, size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
            t.liveMs != null -> LiveText(stringResource(R.string.mpb_live), size = 11.sp, weight = FontWeight.Bold, color = LIVE_RED)
            else -> LiveText(t.rightLabel, size = 11.sp, color = colors.TextSecondary)
        }
        if (!grabbed && canSeek) {
            Spacer(Modifier.width(10.dp))
            LiveText(stringResource(R.string.mpb_up_to_seek), size = 11.sp, color = colors.TextTertiary)
        } else if (!grabbed && !behind && t.liveMs == null) {
            Spacer(Modifier.width(10.dp))
            LiveText(t.status, size = 11.sp, color = colors.TextTertiary)
        }
    }
}

/** 12:40 or 1:02:05. */
internal fun shortDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** The "Paused" tag in the top-left corner while live TV is paused (Modern Interface). */
@Composable
internal fun ModernPausedChip(modifier: Modifier = Modifier) {
    val colors = NuvioTheme.colors
    Row(
        modifier.background(glassColor("darker"), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Default.Pause, contentDescription = null, tint = colors.TextPrimary, modifier = Modifier.size(14.dp))
        LiveText(stringResource(R.string.mpb_paused), size = 13.sp, weight = FontWeight.Bold, color = colors.TextPrimary)
    }
}


// ------------------------------------------------------------------ Quick Channels (board 4b)

/** "QUICK CHANNELS" and a pill per list: the list showing filled with the theme's accent, the remote's ring when on the pills. */
@Composable
private fun ModernRowHeader(lists: List<PanelRowTab>, selected: PanelRowTab, pillsFocused: Boolean) {
    val colors = NuvioTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val sel = lists.indexOf(selected).coerceAtLeast(0)
    androidx.compose.runtime.LaunchedEffect(sel) {
        val info = state.layoutInfo
        if (info.visibleItemsInfo.none { it.index == sel && it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }) {
            state.animateScrollToItem(sel)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        LiveText(stringResource(R.string.mpb_quick_channels).uppercase(), size = 10.sp, weight = FontWeight.Bold, color = colors.TextTertiary)
        Spacer(Modifier.width(10.dp))
        androidx.compose.foundation.lazy.LazyRow(
            state = state, modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp), userScrollEnabled = false,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp, horizontal = 2.dp),
        ) {
            items(lists.size) { i ->
                val t = lists[i]
                val isSel = t.id == selected.id
                val focused = isSel && pillsFocused
                val shape = RoundedCornerShape(12.dp)
                LiveText(
                    t.title, size = 11.sp, weight = FontWeight.SemiBold,
                    color = if (isSel) colors.OnSecondary else colors.TextSecondary, marquee = focused,
                    modifier = Modifier.height(24.dp)
                        .background(if (isSel) colors.Secondary else Color.White.copy(alpha = 0.08f), shape)
                        .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
                        .padding(horizontal = 11.dp, vertical = 4.dp)
                        .widthIn(max = 170.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickTile(focused: Boolean, playing: Boolean, width: Dp, content: @Composable () -> Unit) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(width).height(50.dp)
            .background(
                when {
                    focused -> colors.FocusBackground
                    playing -> colors.Secondary.copy(alpha = 0.22f)
                    else -> Color.White.copy(alpha = 0.08f)
                }, shape
            )
            .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .padding(horizontal = 11.dp),
        verticalArrangement = Arrangement.Center
    ) { content() }
}

@Composable
private fun quickRowState(focus: Int?, size: Int): androidx.compose.foundation.lazy.LazyListState {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(focus, size) {
        val f = focus ?: return@LaunchedEffect
        val info = state.layoutInfo
        val fully = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        when {
            fully.isEmpty() -> state.scrollToItem(f)
            f < fully.first().index -> state.animateScrollToItem(f)
            f > fully.last().index -> state.animateScrollToItem((f - (fully.size - 1)).coerceAtLeast(0))
        }
    }
    return state
}

/** TV Guide, the list's channels (the one playing marked), and Clear: the same order as the classic row. */
@Composable
private fun ModernRecentRow(recent: List<PanelRecent>, focus: Int?, showClear: Boolean, playingKey: String?, showNumber: Boolean) {
    val colors = NuvioTheme.colors
    val state = quickRowState(focus, recent.size)
    androidx.compose.foundation.lazy.LazyRow(
        state = state, horizontalArrangement = Arrangement.spacedBy(9.dp), userScrollEnabled = false,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp, horizontal = 2.dp),
    ) {
        item(key = "guide") {
            QuickTile(focus == 0, false, 96.dp) {
                Icon(Icons.Default.Layers, contentDescription = null, tint = colors.TextPrimary, modifier = Modifier.size(15.dp))
                LiveText(stringResource(R.string.mpb_tv_guide), size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
            }
        }
        if (recent.isEmpty()) item(key = "empty") {
            Box(Modifier.height(50.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                LiveText(stringResource(R.string.mpb_no_channels), size = 11.sp, color = colors.TextTertiary)
            }
        }
        recent.forEachIndexed { i, r ->
            item(key = "ch:" + r.channel.key) {
                val f = focus == i + 1
                val watching = r.channel.key == playingKey
                QuickTile(f, watching, 168.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!r.channel.logo.isNullOrBlank()) {
                            ChannelLogo(r.channel.logo, backup = r.channel.logoBackup, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        LiveText(
                            (if (showNumber) "${r.channel.number}  " else "") + r.channel.name,
                            size = 12.sp, weight = FontWeight.Bold, color = colors.TextPrimary, marquee = f, modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    LiveText(
                        if (watching) stringResource(R.string.mpb_playing) + (r.title?.let { " · " + titleMarks(it).title } ?: "")
                        else r.title?.let { titleMarks(it).title } ?: " ",
                        size = 10.sp, color = colors.TextSecondary, marquee = f
                    )
                }
            }
        }
        if (showClear) item(key = "clear") {
            QuickTile(focus == recent.size + 1, false, 96.dp) {
                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = colors.TextSecondary, modifier = Modifier.size(15.dp))
                LiveText(stringResource(R.string.mpb_clear), size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
            }
        }
    }
}

/** TV Guide, then the games: "ARS 2 – 1 CHE" and its clock ("Playing · 67'" for the one you're on). */
@Composable
private fun ModernGamesRow(games: List<PanelGame>, focus: Int?, hideScores: Boolean, use24h: Boolean) {
    val colors = NuvioTheme.colors
    val state = quickRowState(focus, games.size)
    androidx.compose.foundation.lazy.LazyRow(
        state = state, horizontalArrangement = Arrangement.spacedBy(9.dp), userScrollEnabled = false,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp, horizontal = 2.dp),
    ) {
        item(key = "guide") {
            QuickTile(focus == 0, false, 96.dp) {
                Icon(Icons.Default.Layers, contentDescription = null, tint = colors.TextPrimary, modifier = Modifier.size(15.dp))
                LiveText(stringResource(R.string.mpb_tv_guide), size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary)
            }
        }
        games.forEachIndexed { i, g ->
            item(key = "game:" + g.event.id) {
                val f = focus == i + 1
                val ev = g.event
                val league = com.nuvio.tv.livetv.sports.SportsCatalog.league(ev.leagueId)
                val sides = ev.ordered(league?.sport ?: com.nuvio.tv.livetv.sports.Sport.OTHER)
                val live = ev.state == com.nuvio.tv.livetv.sports.GameState.LIVE
                val showScore = ev.hasScore && !hideScores && ev.state != com.nuvio.tv.livetv.sports.GameState.PRE
                QuickTile(f, g.watching, 168.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (sides.size == 2) {
                            com.nuvio.tv.livetv.sports.TeamLogo(sides[0].team, 14.dp)
                            Spacer(Modifier.width(5.dp))
                            LiveText(
                                sides[0].team.abbr.ifBlank { sides[0].team.name } +
                                    (if (showScore) "  ${sides[0].score.orEmpty()} – ${sides[1].score.orEmpty()}  " else "  –  ") +
                                    sides[1].team.abbr.ifBlank { sides[1].team.name },
                                size = 12.sp, weight = FontWeight.Bold, color = colors.TextPrimary
                            )
                            Spacer(Modifier.width(5.dp))
                            com.nuvio.tv.livetv.sports.TeamLogo(sides[1].team, 14.dp)
                        } else LiveText(ev.title, size = 12.sp, weight = FontWeight.Bold, color = colors.TextPrimary, marquee = f)
                    }
                    val status = com.nuvio.tv.livetv.sports.cornerStatus(androidx.compose.ui.platform.LocalContext.current, ev, use24h, hideScores)
                    LiveText(
                        if (g.watching) stringResource(R.string.mpb_playing) + " · " + status else status,
                        size = 10.sp, color = if (live && !g.watching) LIVE_RED else colors.TextSecondary
                    )
                }
            }
        }
    }
}
