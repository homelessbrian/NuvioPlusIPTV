@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Tv
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.formatClock
import kotlinx.coroutines.delay

private const val HALF_HOUR = 30 * 60_000L
private val PPM = 5.5.dp        // width of one minute (design: 165 px per half hour)
private val NAME_W = 313.dp
private val ROW_H = 64.dp

/**
 * The Guide tab: a detail card for the show you are on, a time ruler, and one row per channel with
 * its shows laid out by time. All rows scroll sideways together; only the cells that sit in the
 * 12 hour window are drawn. OK on a show opens what you can do with it.
 */
@Composable
internal fun MuiGuide(
    vm: LiveTvViewModel,
    channels: List<LiveChannel>,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    use24h: Boolean,
    playingKey: String?,
    groupTitle: String,
    onWatch: (LiveChannel) -> Unit,
    onChannelMenu: (LiveChannel) -> Unit,
    /** Where the info panel's video box is (the screen draws the picture there). */
    onPreviewRect: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** The channel playing (for the "playing" tag on the video box). */
    playing: LiveChannel? = null,
) {
    // The guide fits whatever room it gets: the channel column is about a quarter of the width and the
    // timeline shows roughly three hours, on a 32" TV, a 4K screen or a monitor alike, with nothing cut off.
    var wPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val density = LocalDensity.current
    val wDp = with(density) { wPx.toDp() }
    val nameW = if (wDp > 0.dp) (wDp * 0.26f).coerceIn(190.dp, 330.dp) else NAME_W
    val ppm = if (wDp > 0.dp) ((wDp - nameW) / 195f).coerceIn(3.4.dp, 6.5.dp) else PPM
    val windowStart = remember(now / HALF_HOUR) { (now - 45 * 60_000L) / HALF_HOUR * HALF_HOUR }
    val windowEnd = windowStart + 12 * 60 * 60_000L
    val totalW = ppm * ((windowEnd - windowStart) / 60_000L).toInt()
    val hScroll = rememberScrollState()
    val listState = rememberLazyListState()
    var selected by remember { mutableStateOf<Pair<LiveChannel, EpgProgram?>?>(null) }
    var menu by remember { mutableStateOf<Pair<LiveChannel, EpgProgram?>?>(null) }
    var restore by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val startKey = playingKey?.takeIf { k -> channels.any { it.key == k } } ?: channels.firstOrNull()?.key
    val scope = rememberCoroutineScope()
    // One focus requester per cell, so Up and Down can land on a chosen cell (the one at the same time).
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun reqFor(k: String): FocusRequester {
        if (reqs.size > 1500) reqs.clear()
        return reqs.getOrPut(k) { FocusRequester() }
    }
    fun cellKey(ch: LiveChannel, p: EpgProgram?) = ch.key + "|" + (p?.startMs ?: -1L)
    val nav = remember { GuideNav(now) }

    LaunchedEffect(wPx > 0) {
        if (wPx == 0) return@LaunchedEffect
        hScroll.scrollTo(with(density) { (((now - windowStart) / 60_000f - 50f) * ppm.toPx()).toInt().coerceAtLeast(0) })
        val idx = channels.indexOfFirst { it.key == startKey }.coerceAtLeast(0)
        listState.scrollToItem((idx - 2).coerceAtLeast(0))
        delay(120)
        val ch = channels.getOrNull(idx)
        if (ch != null) {
            val inWin = programs[ch.key].orEmpty().filter { it.stopMs > windowStart && it.startMs < windowEnd }
            val cell = inWin.firstOrNull { it.isLive(now) } ?: inWin.firstOrNull()
            runCatching { reqFor(cellKey(ch, cell)).requestFocus() }
        }
    }
    LaunchedEffect(restore) {
        if (restore > 0) {
            delay(60)
            val s = selected
            if (s != null) runCatching { reqFor(cellKey(s.first, s.second)).requestFocus() }
        }
    }
    LaunchedEffect(listState, channels) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { i ->
            vm.ensureGuideRange(windowStart, windowEnd, channels.drop(i).take(40).map { it.key })
        }
    }

    val dateLabel = remember(now / 3_600_000L, groupTitle) {
        (groupTitle + " · " + SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(now))).uppercase()
    }
    val ppmPx = with(density) { ppm.toPx() }
    val nameWPx = with(density) { nameW.toPx() }
    Column(Modifier.fillMaxSize().onSizeChanged { wPx = it.width }) {
        GuideInfoPanel(vm, selected, now, use24h, playing, onPreviewRect)
        Spacer(Modifier.height(10.dp))
        // ---- ruler (the red chip is now); the line below it runs down through every row
        val nowX = ppm * (((now - windowStart) / 60_000f)).toInt()
        Row(Modifier.fillMaxWidth().height(61.dp)) {
            Box(Modifier.width(nameW).fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                MuiText(dateLabel, size = 15, color = Mui.Dim, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
            }
            Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll)) {
                Box(Modifier.width(totalW).fillMaxHeight()) {
                    var t = windowStart
                    while (t < windowEnd) {
                        val x = ppm * ((t - windowStart) / 60_000L).toInt()
                        if (kotlin.math.abs((x - nowX).value) > 40f) {
                            MuiText(
                                formatClock(t, use24h), size = 15, color = Mui.Dim, weight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.BottomStart).offset(x = x - 22.dp).padding(bottom = 14.dp),
                            )
                        }
                        t += HALF_HOUR
                    }
                    Box(
                        Modifier.align(Alignment.BottomStart).offset(x = nowX - 28.dp).padding(bottom = 10.dp).clip(RoundedCornerShape(8.dp))
                            .background(Mui.Live).padding(horizontal = 10.dp, vertical = 2.dp)
                    ) { MuiText(formatClock(now, use24h), size = 15, weight = FontWeight.Bold, color = Color.White) }
                }
            }
        }

        // ---- rows. Up and Down land on the show at the same time in the next channel (not on whichever
        // cell happens to be nearest), the list keeps the row you are on in the middle, and Left and Right
        // only scroll when the show would otherwise be off the edge.
        Box(
            Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent { e ->
                val up = e.key == Key.DirectionUp
                if (e.type != KeyEventType.KeyDown || (!up && e.key != Key.DirectionDown)) return@onPreviewKeyEvent false
                val sel = selected ?: return@onPreviewKeyEvent false
                val from = channels.indexOfFirst { it.key == sel.first.key }
                val to = from + if (up) -1 else 1
                // Past the first or last row the normal focus search takes over (tabs above, detail card below).
                if (from < 0 || to !in channels.indices) return@onPreviewKeyEvent false
                val ch = channels[to]
                val inWin = programs[ch.key].orEmpty().filter { it.stopMs > windowStart && it.startMs < windowEnd }
                val target = inWin.firstOrNull { nav.anchor >= it.startMs && nav.anchor < it.stopMs }
                    ?: inWin.minByOrNull { kotlin.math.abs(it.startMs - nav.anchor) }
                nav.vertical = true
                scope.launch {
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == to }) {
                        listState.scrollToItem((to - 2).coerceAtLeast(0))
                        withFrameNanos { }
                        withFrameNanos { }
                    }
                    var ok = runCatching { reqFor(cellKey(ch, target)).requestFocus() }.getOrDefault(false)
                    if (!ok) { withFrameNanos { }; ok = runCatching { reqFor(cellKey(ch, target)).requestFocus() }.getOrDefault(false) }
                    if (!ok) nav.vertical = false
                }
                true
            },
        ) {
            MuiCenterScroll {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(channels, key = { it.key }) { ch ->
                    val list = programs[ch.key].orEmpty()
                    val rowSel by remember(ch.key) { androidx.compose.runtime.derivedStateOf { selected?.first?.key == ch.key } }
                    Row(Modifier.fillMaxWidth().height(ROW_H)) {
                        Row(
                            Modifier.width(nameW).fillMaxHeight().padding(vertical = 4.dp).padding(end = 12.dp)
                                .clip(RoundedCornerShape(14.dp))
                                // The channel of the show you are on is marked, so the eye can follow the row.
                                .background(if (rowSel) Mui.Card else Color.Transparent)
                                .padding(start = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MuiLogo(ch.logo, 42.dp, name = ch.name)
                            Spacer(Modifier.width(13.dp))
                            Column(Modifier.weight(1f)) {
                                MuiText(ch.name, size = 17, weight = FontWeight.Bold, color = if (rowSel) Mui.Text else Mui.Text.copy(alpha = 0.86f))
                                MuiText("${ch.number}", size = 15, color = Mui.Dim)
                            }
                        }
                        GuideEdgeScroll {
                        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll)) {
                            Box(Modifier.width(totalW).fillMaxHeight()) {
                                val inWindow = list.filter { it.stopMs > windowStart && it.startMs < windowEnd }
                                if (inWindow.isEmpty()) {
                                    GuideCell(
                                        x = 0.dp, w = totalW, title = stringResource(R.string.mui_no_information), live = false, past = false, progress = 0f,
                                        requester = reqFor(cellKey(ch, null)), scrollPx = { hScroll.value },
                                        onFocus = { selected = ch to null; nav.focused(now, null, 0L) },
                                        onOk = { onWatch(ch) }, onLong = { onChannelMenu(ch) },
                                    )
                                } else inWindow.forEach { p ->
                                    val s = maxOf(p.startMs, windowStart)
                                    val e = minOf(p.stopMs, windowEnd)
                                    val x = ppm * ((s - windowStart) / 60_000L).toInt()
                                    val w = (ppm * ((e - s) / 60_000L).toInt() - 4.dp).coerceAtLeast(28.dp)
                                    val live = p.isLive(now)
                                    GuideCell(
                                        x = x, w = w, title = p.title, live = live, past = p.stopMs <= now,
                                        progress = if (live) p.progress(now) else 0f,
                                        requester = reqFor(cellKey(ch, p)), scrollPx = { hScroll.value },
                                        onFocus = {
                                            selected = ch to p
                                            nav.focused(now, p, windowStart + (hScroll.value / ppmPx * 60_000f).toLong())
                                        },
                                        onOk = { if (live) onWatch(ch) else menu = ch to p },
                                        onLong = { menu = ch to p },
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }
            }
            // The red line for now: one line over all rows (and their cells), drawn from the scroll position.
            Canvas(Modifier.fillMaxSize()) {
                val x = nameWPx + (now - windowStart) / 60_000f * ppmPx - hScroll.value
                if (x >= nameWPx && x <= size.width) {
                    drawRect(Mui.Live, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                }
            }
        }

    }

    val m = menu
    if (m != null) {
        val (ch, p) = m
        MuiMenu(
            title = p?.title ?: ch.name,
            subtitle = p?.let { "${ch.name} · ${formatClock(it.startMs, use24h)} – ${formatClock(it.stopMs, use24h)}" } ?: ch.name,
            onClose = { menu = null; restore++ },
            items = buildList {
                if (p == null || p.isLive(now)) add(MuiItem(stringResource(R.string.mui_watch_now), icon = Icons.Filled.Tv) { menu = null; onWatch(ch) })
                if (p != null && vm.canWatchFromStart(ch) && p.startMs < now) {
                    add(MuiItem(stringResource(R.string.mui_watch_from_the_start), icon = Icons.Filled.Replay) {
                        menu = null
                        val ok = if (p.isLive(now)) vm.watchFromStart(ch) else vm.playCatchup(ch, p)
                        if (ok) onWatch(ch) else LiveTvNotice.show("This channel can't replay that")
                    })
                }
                if (p != null && p.stopMs > now) add(MuiItem(stringResource(R.string.mui_record), icon = Icons.Filled.FiberManualRecord) { menu = null; LiveTvNotice.show(vm.scheduler.add(ch, p)) })
                if (p != null && p.startMs > now) add(MuiItem(stringResource(R.string.mui_remind_me), icon = Icons.Filled.Notifications) { menu = null; vm.toggleReminder(ch, p) })
                add(MuiItem(stringResource(R.string.mui_channel_options), icon = Icons.Filled.MoreHoriz) { menu = null; onChannelMenu(ch) })
            },
        )
    }
}

/** What the guide remembers between key presses: the time Up and Down should land on. */
private class GuideNav(var anchor: Long) {
    /** True while a vertical move we started is landing, so it does not reset [anchor]. */
    var vertical = false

    /**
     * A cell took the focus. If it came from Left/Right (or an opening), remember the time at its
     * visible left edge (for the live show: now), so the next Up/Down finds the show at that time.
     */
    fun focused(now: Long, p: EpgProgram?, visibleStartMs: Long) {
        if (vertical) { vertical = false; return }
        anchor = when {
            p == null || p.isLive(now) -> now
            else -> maxOf(p.startMs, visibleStartMs) + 60_000L
        }
    }
}

/** Rows scroll sideways only far enough to show the cell you moved to; no centring on this axis. */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
private fun GuideEdgeScroll(content: @Composable () -> Unit) {
    val spec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
                get() = muiScrollSpec()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val end = offset + size
                return when {
                    offset >= 0f && end <= containerSize -> 0f
                    offset < 0f -> offset
                    size > containerSize -> offset
                    else -> end - containerSize
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content,
    )
}

@Composable
private fun GuideCell(
    x: androidx.compose.ui.unit.Dp,
    w: androidx.compose.ui.unit.Dp,
    title: String,
    live: Boolean,
    past: Boolean,
    progress: Float,
    requester: FocusRequester?,
    scrollPx: () -> Int,
    onFocus: () -> Unit,
    onOk: () -> Unit,
    onLong: () -> Unit,
) {
    MuiFocusBox(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp),
        shape = RoundedCornerShape(14.dp),
        scale = 1f,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onClick = onOk,
        onLong = onLong,
    ) { focused ->
        val accent = Mui.accent
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                // Now: tinted with the accent; the show under the cursor: the lighter highlight and an accent bar.
                .background(if (focused) Mui.Focus else if (live) accent.copy(alpha = 0.14f) else Mui.Card)
                .drawBehind {
                    if (focused) {
                        drawRoundRect(
                            accent, Offset(0f, size.height * 0.2f), Size(4.dp.toPx(), size.height * 0.6f),
                            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                    if (live && progress > 0f) {
                        drawRect(accent.copy(alpha = 0.85f), Offset(0f, size.height - 3.dp.toPx()), Size(size.width * progress.coerceIn(0f, 1f), 3.dp.toPx()))
                    }
                }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            MuiText(
                title, size = 17, weight = FontWeight.SemiBold,
                color = if (past && !focused) Mui.Dim else Mui.Text,
                // A show that began before the part you are looking at keeps its title in view: the title
                // slides along with the left edge instead of scrolling away with the cell.
                modifier = Modifier.layout { measurable, constraints ->
                    val cellX = x.roundToPx()
                    val room = (constraints.maxWidth - 72.dp.roundToPx()).coerceAtLeast(0)
                    val shift = (scrollPx() - cellX).coerceIn(0, room)
                    val placeable = measurable.measure(
                        constraints.copy(minWidth = 0, maxWidth = (constraints.maxWidth - shift).coerceAtLeast(0)),
                    )
                    layout(placeable.width + shift, placeable.height) { placeable.placeRelative(shift, 0) }
                },
            )
        }
    }
}

/**
 * The guide's info panel across the top (Guide board): the show's poster (Show posters on; the channel's logo
 * when off or none is found), where and when it's on, how far in, its description and tags, and the video
 * box on the right where the channel playing keeps showing.
 */
@Composable
private fun GuideInfoPanel(
    vm: LiveTvViewModel,
    selected: Pair<LiveChannel, EpgProgram?>?,
    now: Long,
    use24h: Boolean,
    playing: LiveChannel?,
    onPreviewRect: (androidx.compose.ui.geometry.Rect) -> Unit,
) {
    val settings by vm.settings.collectAsState()
    Row(Modifier.fillMaxWidth().height(172.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        val ch = selected?.first
        val p = selected?.second
        val poster by androidx.compose.runtime.produceState<String?>(null, ch?.key, p?.startMs, settings.showPosters, vm.matchFixes.collectAsState().value) {
            value = null
            if (ch == null || !settings.showPosters) return@produceState
            if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)) {
                delay(250); value = vm.channelPoster(ch, p); return@produceState
            }
            if (p == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) return@produceState
            value = p.icon?.takeIf { it.isNotBlank() }
            delay(250) // no lookup for every show while moving quickly
            vm.posterFor(p.title, p, ch)?.let { value = it }
        }
        // ---- poster (2:3), or the channel's logo
        Box(
            Modifier.width(114.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(Mui.Raised),
            contentAlignment = Alignment.Center,
        ) {
            val shown = poster
            if (!shown.isNullOrBlank()) {
                com.nuvio.tv.livetv.ui.LivePosterImage(shown, Modifier.fillMaxSize()) {
                    if (ch != null) MuiLogo(ch.logo, 54.dp, name = ch.name)
                }
            } else if (ch != null) MuiLogo(ch.logo, 54.dp, name = ch.name)
        }
        // ---- what's on
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (ch == null) {
                MuiText(stringResource(R.string.mui_move_over_a_show_to_see_it_here), size = 17, color = Mui.Dim)
                return@Column
            }
            val live = p != null && p.isLive(now)
            val whenText = when {
                p == null -> null
                live -> stringResource(R.string.mpb_on_now)
                p.stopMs <= now -> stringResource(R.string.mpb_earlier)
                else -> stringResource(R.string.mpb_later)
            }
            MuiText(listOfNotNull(ch.name, whenText).joinToString(" · ").uppercase(), size = 13, weight = FontWeight.Bold, color = Mui.Dim)
            MuiText(p?.title ?: stringResource(R.string.mui_no_guide_for_this_channel), size = 26, weight = FontWeight.Bold, strong = true)
            if (p != null) {
                val left = if (live) stringResource(R.string.mpb_min_left, ((p.stopMs - now) / 60_000L).coerceAtLeast(0).toInt()) else null
                MuiText(
                    listOfNotNull(p.episode?.takeIf { it.isNotBlank() }, "${formatClock(p.startMs, use24h)} – ${formatClock(p.stopMs, use24h)}", left).joinToString(" · "),
                    size = 15, color = Mui.Text.copy(alpha = 0.82f),
                )
                if (live) MuiProgress(p.progress(now), Modifier.width(300.dp).padding(top = 2.dp), height = 4.dp)
                if (!p.description.isNullOrBlank()) MuiText(p.description ?: "", size = 14, color = Mui.Dim, maxLines = 2)
            }
            val tags = listOfNotNull(
                "CATCH-UP".takeIf { ch.catchup != null },
                p?.category?.takeIf { it.isNotBlank() }?.uppercase(),
            )
            if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { t ->
                    Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Mui.Raised).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        MuiText(t, size = 11, weight = FontWeight.Bold)
                    }
                }
            }
        }
        // ---- the video box (16:9): the screen draws the playing channel's picture here
        Box(
            Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)
                .onGloballyPositioned { onPreviewRect(it.boundsInWindow()) }
        ) {
            if (playing != null) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    MuiText("${playing.number} ${playing.name} · " + stringResource(R.string.mpb_playing), size = 12, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}
