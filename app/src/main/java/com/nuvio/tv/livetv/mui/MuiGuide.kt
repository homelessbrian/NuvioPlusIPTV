@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.FiberNew
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Tv
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.nuvio.tv.livetv.ui.preferredEnglishEventTitle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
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
import com.nuvio.tv.livetv.ui.BarPart
import com.nuvio.tv.livetv.ui.GuideInfoPart
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.livetv.ui.ReadableDescription
import com.nuvio.tv.livetv.ui.dpadScrollsText
import com.nuvio.tv.livetv.model.descriptionText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

private const val HALF_HOUR = 30 * 60_000L
private val NAME_W = 313.dp
private val ROW_H = 64.dp
/** The space on each side of a tile, above and below and left and right; two tiles are twice this apart. */
private val GUIDE_ROW_INSET = 2.dp
/**
 * The space between the channel column and the shows, on the column's side. A show starting at the left edge adds its
 * own inset (5 dp in all); one cut off by the edge adds nothing (3 dp). Both stay within 1 dp of the 4 dp elsewhere.
 */
private val GUIDE_NAME_GAP = 3.dp
/** The channel, show and group tiles: the tightly packed lists' smaller corners. */
private val GUIDE_TILE_SHAPE = MuiListTileShape
private const val GUIDE_STEP_ROWS = 3

/**
 * The Guide tab: a detail card for the show you are on, a time ruler, and one row per channel with
 * its shows laid out by time. All rows scroll sideways together; only the cells that sit in the
 * window are drawn. OK on a show on now plays it, OK on a past show with catch-up replays it, OK on any
 * other show (and hold OK on any) opens what you can do with it.
 *
 * The Live TV settings for the guide apply here as in the classic guide: the info panel and its parts,
 * the preview window, the smaller top, guide darkness and background colour, channel numbers, logos and
 * names (two-line names, detailed rows).
 *
 * Remote (see CONTROLS.md):
 *   Left on the first show of a row (or with nothing to the left), or Back from the channels: the group list
 *   slides in on the left, as in the classic guide (see [GuideGroupColumn]). Holding Left on a channel with
 *   catch-up keeps going back into earlier shows, as far as the channel's catch-up goes.
 *   Up on the first channel: a tap goes round to the last; holding Up stops at the first channel, and held on
 *   there, it goes up to the tabs. Down on the last channel: a tap goes round to the first; holding stops.
 */
@Composable
internal fun MuiGuide(
    vm: LiveTvViewModel,
    channels: List<LiveChannel>,
    programs: Map<String, List<EpgProgram>>,
    loadingChannels: Boolean,
    now: Long,
    use24h: Boolean,
    playingKey: String?,
    groupTitle: String,
    /** The group shown; a new one brings the guide back to its first channel. */
    groupId: String = "",
    onWatch: (LiveChannel) -> Unit,
    onWatchArchive: () -> Unit,
    onChannelMenu: (LiveChannel) -> Unit,
    pickedDate: LocalDate?,
    previewWidth: Dp,
    /** Where the info panel's video box is (the screen draws the picture there); null while there is none. */
    onPreviewRect: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** The channel playing (for the "playing" tag on the video box). */
    playing: LiveChannel? = null,
    /** Every group (the group list on the left is made from these, with playlist headings). */
    groups: List<com.nuvio.tv.livetv.model.ChannelGroup> = emptyList(),
    /** OK on a group locked by parental controls: the screen asks for the PIN. */
    onPickLocked: (com.nuvio.tv.livetv.model.ChannelGroup) -> Unit = {},
    /** Hold OK on a group: its menu. */
    onGroupMenu: (com.nuvio.tv.livetv.model.ChannelGroup) -> Unit = {},
    /** The Search button at the top of the group list. */
    onSearch: () -> Unit = {},
    /** The words searched for while search results are showing (for the "no channels match" message). */
    searchQuery: String = "",
    /** Still looking for matching shows: no "no matches" message yet. */
    searchingShows: Boolean = false,
    /** Up held on the first channel: up to the tabs (the tab you are on). */
    onUpToTabs: () -> Unit = {},
    /** Opens a show's menu (drawn by the screen, over everything). */
    onShowMenu: (LiveChannel, EpgProgram?) -> Unit = { _, _ -> },
    /** Back while looking at another day: the guide goes back to today. */
    onBackToToday: () -> Unit = {},
    /** OK on a channel or a show on now: honours Show preview / open full screen on select, as the classic guide does. */
    onChannelOk: ((LiveChannel) -> Unit)? = null,
    /** The channel the highlight is on (the remote's Menu / Info button opens its menu). */
    onChannelFocus: (String) -> Unit = {},
    /** A channel to jump to (a number typed on the remote); [onJumpUsed] once the highlight has gone there. */
    jumpKey: String? = null,
    onJumpUsed: () -> Unit = {},
    /** Hold OK on a playlist heading in the group list: that playlist's menu. */
    onPlaylistMenu: (String) -> Unit = {},
    /** Goes up each time a group's menu closes: the group may be gone from the list, and the highlight with it. */
    groupRestoreTick: Int = 0,
    /** The search box or the PIN prompt is showing. */
    promptOpen: Boolean = false,
    /** A search was sent and its results don't have the highlight yet; [searchReady] once they are the channels shown. */
    searchSent: Boolean = false,
    searchReady: Boolean = false,
    onSearchShown: () -> Unit = {},
) {
    val settings by vm.settings.collectAsState()
    val okChannel: (LiveChannel) -> Unit = onChannelOk ?: onWatch
    val replayUnavailable = stringResource(R.string.mui_guide_replay_unavailable)
    // The guide sizes its channel column and timeline from the available width.
    // Use the last measured width on return from Home so the first frame does not have
    // to lay out every cell at the fallback width. onSizeChanged still handles resizing.
    var wPx by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val density = LocalDensity.current
    val wDp = with(density) { wPx.toDp() }
    val detailed = settings.showChannelNames && settings.detailedGuideRows
    val nameW = when {
        wDp <= 0.dp -> NAME_W
        !settings.showChannelNames -> guideWidthWithoutNames(settings)
        else -> guideNameColumnWidth(wDp, detailed, com.nuvio.tv.livetv.modern.ModernPrefs.sizeFactor)
    }
    val ppm = guidePixelsPerMinute((wDp - nameW).value, settings.guideTimeSlots).dp
    val ppmPx = with(density) { ppm.toPx() }
    // The current day opens around now. Other days open at local midnight, including DST changes.
    val zone = ZoneId.systemDefault()
    val calendarToday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    // Midnight passing is no reason to start again at now and at the first channel: see [GuideToday].
    val todayShown = remember { GuideToday(calendarToday, groupId) }
    val today = todayShown.on(calendarToday, pickedDate, groupId)
    val day = pickedDate?.takeIf { it != calendarToday } ?: today
    val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val baseStart = remember(day) {
        // Leave room to show the beginning of a live broadcast when returning to it.
        // rowStart still excludes finished programmes on channels without catch-up.
        if (day == today) guideSlot(now) - LIVE_LOOKBACK else dayStart
    }
    val focusTime = if (day == today) now else dayStart
    // Forward paging and local weekday labels contributed by ghbarker (2026) for Nuvio + IPTV.
    val opening = remember(day, today, settings.epgFutureDays) {
        val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        GuideTimeline.open(baseStart, midnight, now, day == today, settings.epgFutureDays)
    }
    var timeline by remember(opening, groupId) { mutableStateOf(opening) }
    val windowStart = timeline.start
    val windowEnd = timeline.end
    val totalW = ppm * ((windowEnd - windowStart) / 60_000L).toInt()
    var hScroll by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = ScrollState.Saver) {
        mutableStateOf(ScrollState(0))
    }
    // Preserve the time at the left edge when the display setting or screen scale changes.
    var previousPpmPx by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0f) }
    LaunchedEffect(ppmPx) {
        val offset = guideRescaleOffset(hScroll.value, previousPpmPx, ppmPx)
        previousPpmPx = ppmPx
        if (offset != hScroll.value) hScroll = ScrollState(offset)
    }
    // Settings › Guide rows: that many rows fill the space under the times. The height is kept like the width
    // above, so coming back to the guide doesn't lay it out at the standard height first.
    var rowsAreaPx by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val pickedRowPx = guideRowHeightPx(rowsAreaPx, settings.guideRows)
    val rowH = pickedRowPx?.let { with(density) { it.toDp() } } ?: ROW_H
    // More rows than fit with the standard layout: they get a tighter one, so the picked count is always what shows.
    val tight = rememberGuideTightRows(pickedRowPx, with(density) { GUIDE_ROW_INSET.roundToPx() }, settings)
    // Let LazyColumn use idle frame time to prepare nearby rows, including one for a
    // reversal. The cache is bounded in rows regardless of the size of the playlist.
    val listState = rememberLazyListState(
        cacheWindow = remember { LazyLayoutCacheWindow(ahead = ROW_H * GUIDE_STEP_ROWS, behind = ROW_H) },
    )
    var selected by remember { mutableStateOf<Pair<LiveChannel, EpgProgram?>?>(null) }
    // The group list on the left is showing (see openGroups below).
    var groupsOpen by remember { mutableStateOf(false) }
    val startKey = remember(playingKey, channels) {
        playingKey?.takeIf { k -> channels.any { it.key == k } } ?: channels.firstOrNull()?.key
    }
    val scope = rememberCoroutineScope()
    // One focus requester per cell, so Up and Down can land on a chosen cell (the one at the same time).
    val reqs = remember(day) { GuideFocusTargets() }
    fun reqFor(k: String): FocusRequester = reqs.of(k)
    fun cellKey(ch: LiveChannel, p: EpgProgram?) = ch.key + "|" + guideCellId(p)
    fun nameKey(ch: LiveChannel) = ch.key + "|name"
    // Favourite channels get a star after their name (as in the classic guide and the Channels tab).
    val userNow = vm.userState.collectAsState().value
    val favoriteList = userNow.favorites
    // Quality badges (Settings › Quality badges): what the channel last played at, else what its name announces.
    val showQuality = settings.showQualityBadges
    val qualityMap = if (showQuality) userNow.channelQuality else emptyMap()
    val favoriteKeys = remember(favoriteList) { favoriteList.toHashSet() }
    // Browse by channel name: true while the highlight is on a channel's name (Up / Down move between names).
    var onName by remember { mutableStateOf(false) }
    val nav = remember(day) { GuideNav(focusTime) }
    // Guide row input coalescing contributed by ghbarker (2026) for Nuvio + IPTV.
    val steps = remember(day, groupId, channels) { GuideRowSteps() }
    DisposableEffect(steps) { onDispose { steps.cancel() } }
    // Event channels that take their schedule from the channel name, and the English event titles (the language filter),
    // come from the guide presentation, as in the classic guide.
    val presentation by vm.guidePresentation.collectAsState()
    fun overrideOf(ch: LiveChannel) = presentation.programOverrides[ch.key]
    fun englishOf(ch: LiveChannel) = ch.key in presentation.eventLabels ||
        com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) in presentation.eventLabels
    fun listings(ch: LiveChannel) = (overrideOf(ch) ?: vm.programs.value[ch.key] ?: programs[ch.key]).orEmpty()
    fun earliestFor(ch: LiveChannel) = guideHistoryStart(now, ch.catchup?.days, settings.epgPastHours)
    fun rowStart(ch: LiveChannel) = maxOf(windowStart, earliestFor(ch))
    fun inWindow(ch: LiveChannel) = guideRowShows(listings(ch), rowStart(ch), windowEnd)
    // The cells the highlight can stand on: the shows, and the "No information" stretches between them.
    fun cells(ch: LiveChannel) = inWindow(ch) + guideGapCells(listings(ch), rowStart(ch), windowStart, windowEnd)
    fun neighbor(ch: LiveChannel, at: Long, forward: Boolean, jump: Boolean = false) =
        adjacentGuideShow(cells(ch), at, forward, rowStart(ch), windowEnd, jump)
    fun showNeighbor(ch: LiveChannel, at: Long, forward: Boolean, jump: Boolean = false) =
        adjacentGuideShow(listings(ch), at, forward, rowStart(ch), windowEnd, jump)
    fun replayable(ch: LiveChannel, p: EpgProgram) =
        p.stopMs <= now && ch.catchup != null && com.nuvio.tv.livetv.data.CatchupUrlBuilder.isAvailable(ch, p, now)

    /**
     * Up / Down, as in the classic guide: the list stays still and only the highlight moves; at the top or
     * bottom edge the list moves straight away by whole rows, just far enough to show the row.
     */
    suspend fun showRow(to: Int) {
        val info = listState.layoutInfo
        val visible = info.visibleItemsInfo
        if (visible.isEmpty()) return
        val first = visible.firstOrNull { it.offset >= info.viewportStartOffset }?.index ?: visible.first().index
        val whole = visible.count { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }.coerceAtLeast(1)
        val last = first + whole - 1
        val target = when {
            to < first -> to
            to > last -> (to - whole + 1).coerceAtLeast(0)
            else -> return
        }
        // Whole-row scrolling lets LazyColumn prefetch the next row in the direction of
        // travel. Keep indexed jumps for long moves and partially scrolled layouts.
        val delta = target - listState.firstVisibleItemIndex
        if (kotlin.math.abs(delta) in 1..GUIDE_STEP_ROWS && listState.firstVisibleItemScrollOffset == 0) {
            listState.scrollBy(delta * visible.first().size.toFloat())
        } else {
            listState.scrollToItem(target)
        }
    }

    /** Focuses the show on now (or the first one there is) on row [idx], scrolling it into view first. */
    suspend fun focusNow(idx: Int, centre: Boolean = true) {
        val ch = channels.getOrNull(idx) ?: return
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            listState.scrollToItem(if (centre) (idx - 2).coerceAtLeast(0) else idx)
            withFrameNanos { }
            withFrameNanos { }
        }
        // Browse by channel name (Settings › Live TV): the highlight goes on the channel's name, not a show.
        if (settings.browseByChannelName) {
            nav.anchor = focusTime
            repeat(3) {
                if (runCatching { reqFor(nameKey(ch)).requestFocus() }.getOrDefault(false)) return
                withFrameNanos { }
            }
            return
        }
        nav.anchor = focusTime
        repeat(3) {
            // A listing can arrive between layout and focus. Resolve its current cell
            // again on a retry rather than repeatedly targeting the old placeholder.
            val cell = cells(ch).firstOrNull { it.isLive(focusTime) } ?: inWindow(ch).firstOrNull()
            if (runCatching { reqFor(cellKey(ch, cell)).requestFocus() }.getOrDefault(false)) return
            withFrameNanos { }
        }
    }

    /**
     * Nothing on at the time you are on (a gap in the listings): the nearest show that is at least partly on
     * screen, so Up / Down never slide the times sideways to reach one; only if none is, the nearest at all.
     */
    fun nearestShown(list: List<EpgProgram>): EpgProgram? {
        val px = with(density) { ppm.toPx() }.coerceAtLeast(0.1f)
        val from = windowStart + (hScroll.value / px * 60_000f).toLong()
        val to = from + (hScroll.viewportSize / px * 60_000f).toLong()
        val onScreen = list.filter { it.stopMs > from && it.startMs < to }
        return (onScreen.ifEmpty { list }).minByOrNull { kotlin.math.abs(it.startMs.coerceAtLeast(from) - nav.anchor) }
    }

    /** Moves the highlight to row [to], keeping the time you are on (Page Up / Down and CH+ / CH-). */
    suspend fun jumpRow(to: Int) {
        val ch = channels.getOrNull(to) ?: return
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == to }) {
            listState.scrollToItem((to - 2).coerceAtLeast(0))
            withFrameNanos { }
            withFrameNanos { }
        }
        if (onName) {
            runCatching { reqFor(nameKey(ch)).requestFocus() }
            return
        }
        val target = cells(ch).firstOrNull { it.isLive(nav.anchor) } ?: nearestShown(inWindow(ch))
        nav.vertical = true
        var ok = runCatching { reqFor(cellKey(ch, target)).requestFocus() }.getOrDefault(false)
        if (!ok) { withFrameNanos { }; ok = runCatching { reqFor(cellKey(ch, target)).requestFocus() }.getOrDefault(false) }
        if (!ok) nav.vertical = false
    }
    // A channel number typed on the remote: the highlight goes to that channel (its group is already showing).
    LaunchedEffect(jumpKey, channels) {
        val k = jumpKey ?: return@LaunchedEffect
        val idx = channels.indexOfFirst { it.key == k }
        if (idx < 0) return@LaunchedEffect
        delay(80)
        focusNow(idx)
        onJumpUsed()
    }

    /**
     * Where the times sit for time [t] (as in the classic guide): the left edge on the half hour at or before it,
     * so the guide stays hugged to the left with whole half hours across the top.
     */
    fun slotScrollPx(t: Long, start: Long): Int =
        with(density) { (((guideSlot(t) - start) / 60_000f) * ppm.toPx()).toInt().coerceAtLeast(0) }

    fun liveScrollPx(show: EpgProgram?, start: Long): Int {
        val width = with(density) { ((wDp - nameW) / ppm).toInt() }
        return slotScrollPx(guideLiveSlot(now, show?.startMs, width), start)
    }

    // Back to what's on now from another day: the row the highlight goes to once that day is showing.
    var pendingNowRow by remember { mutableStateOf<Int?>(null) }
    var guideOpened by remember { mutableStateOf(false) }
    var seenGroup by remember { mutableStateOf(groupId) }
    // The first layout can be empty. Wait for a real, placed row, not a timer that
    // can expire before the saved channels arrive or after the first remote press.
    LaunchedEffect(wPx > 0, day, channels.isNotEmpty()) {
        if (wPx == 0 || channels.isEmpty()) return@LaunchedEffect
        hScroll.scrollTo(slotScrollPx(focusTime, windowStart))
        // Selecting a date keeps the highlight on its toolbar control.
        // Back to now and a new group each pick the row themselves.
        if (guideOpened && (pickedDate != null || pendingNowRow != null || groupId != seenGroup)) return@LaunchedEffect
        guideOpened = true
        seenGroup = groupId
        if (groupsOpen || jumpKey != null) return@LaunchedEffect
        val idx = channels.indexOfFirst { it.key == startKey }.coerceAtLeast(0)
        listState.scrollToItem((idx - 2).coerceAtLeast(0))
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == idx } }.first { it }
        if (!groupsOpen) focusNow(idx)
    }
    // Another group picked: back to its first channel, at now.
    LaunchedEffect(groupId, channels.firstOrNull()?.key) {
        if (groupId == seenGroup || channels.isEmpty()) return@LaunchedEffect
        seenGroup = groupId
        listState.scrollToItem(0)
        hScroll.scrollTo(slotScrollPx(focusTime, windowStart))
        // Browsing the group list: the highlight stays in the list (OK or Right goes to the channels).
        if (groupsOpen) return@LaunchedEffect
        // A typed channel number picks the row itself.
        if (jumpKey != null) return@LaunchedEffect
        delay(60)
        focusNow(0)
    }
    com.nuvio.tv.livetv.ui.StalkerGuideRows(vm, listState, channels, focusTime / HALF_HOUR * HALF_HOUR)
    // Like the classic guide, read in blocks with a margin on either side. A
    // replacement guide or time shift needs a new read even at the same cursor.
    val guideGeneration by vm.guideGeneration.collectAsState()
    var preparing by remember(opening, groupId) { mutableStateOf<GuideTimeline?>(null) }

    /**
     * Reveal the selected slot before moving Left. At the end of a partial day even
     * a sliver of the previous cell counts as visible to the normal edge rule.
     * Return to the beginning of a live show if it fits with the current time in view.
     */
    fun revealStart(p: EpgProgram) {
        // A stretch with nothing listed has no beginning of its own: only the one on now is worth going back to.
        if (p.isGuideGap && !p.isLive(now)) return
        val target = if (p.isLive(now)) liveScrollPx(p.takeUnless { it.isGuideGap }, timeline.start) else slotScrollPx(p.startMs, timeline.start)
        if (hScroll.value > target) hScroll.dispatchRawDelta((target - hScroll.value).toFloat())
    }

    val leftRepeats = remember(day, groupId) { GuideLeftRepeats() }
    val titlePace = remember(day, groupId) { GuideTitlePace() }
    var holdingLeft by remember(day, groupId) { mutableStateOf(false) }
    // Only open groups at key-up. A repeat turns the tap into a history step.
    var leftTap by remember(day, groupId) { mutableStateOf(false) }
    var pendingStep by remember(day, groupId, guideGeneration, settings.epgOffsetMinutes, settings.epgPastHours) {
        mutableStateOf<GuidePageStep?>(null)
    }

    // The current row can be too short for the new offset. In that case start
    // at the right slot on the new page instead of displaying a clamped frame.
    fun moveWindow(next: GuideTimeline) {
        if (next == timeline) return
        val delta = with(density) { (ppm * ((timeline.start - next.start) / 60_000L).toInt()).toPx() }
        val target = hScroll.value + delta.toInt()
        val capped = target > hScroll.maxValue
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            preparing = null
            timeline = next
            if (capped) hScroll = ScrollState(target) else hScroll.dispatchRawDelta(delta)
        }
    }

    /** The times are past where they open, so there is something to the left to move back to. */
    fun aheadOfOpening(): Boolean =
        timeline.start + (hScroll.value / ppmPx * 60_000f).toLong() > guideSlot(focusTime) + 60_000L

    /**
     * The times sit more than a half hour before now, as after Left went back to the beginning of a long show.
     * Measured against how far the page can scroll, so late in the day it can't stay true for ever.
     */
    fun behindNow(): Boolean =
        hScroll.value < minOf(slotScrollPx(now - HALF_HOUR, timeline.start), hScroll.maxValue) - ppmPx

    /**
     * Moves the times by an hour under the highlight, reading the next page when they reach its edge. For a stretch
     * with nothing after it, where there is no next cell to step to.
     */
    fun moveTimes(forward: Boolean) {
        val left = timeline.start + (hScroll.value / ppmPx * 60_000f).toLong()
        val wanted = guideSlot(left + (if (forward) HOUR_STEP else -HOUR_STEP) + 60_000L)
        val target = if (forward) wanted else maxOf(wanted, guideSlot(focusTime))
        val width = (hScroll.viewportSize / ppmPx * 60_000f).toLong()
        moveWindow(guidePanPage(timeline, target, width, baseStart))
        // Up and Down go to what is on at the time now shown.
        nav.anchor = maxOf(focusTime, target + 60_000L)
        scope.launch {
            repeat(2) { withFrameNanos { } }
            hScroll.scrollTo(((target - timeline.start) / 60_000f * ppmPx).toInt().coerceAtLeast(0))
        }
    }

    // A media jump may span the first page even while its adjacent cell is already visible.
    var loadedPage by remember(opening, groupId, guideGeneration, settings.epgOffsetMinutes) {
        mutableStateOf<GuideTimeline?>(null)
    }
    // Read the new edge before moving the grid under a held key. Moving first
    // lays out every row twice, once without the incoming programmes.
    LaunchedEffect(listState, channels, opening, groupId, guideGeneration, settings.epgOffsetMinutes) {
        snapshotFlow { (preparing ?: timeline) to listState.firstVisibleItemIndex / 8 }.collectLatest { (page, block) ->
            val first = (block * 8 - 8).coerceIn(0, channels.size)
            val last = (first + 40).coerceAtMost(channels.size)
            val read = vm.requestGuidePage(page.start, page.end, channels.subList(first, last).map { it.key })
            read?.join()
            if (read?.isCancelled != true) {
                loadedPage = page
                if (preparing == page) moveWindow(page)
            }
        }
    }

    fun stepAcrossPage(ch: LiveChannel, from: EpgProgram?, forward: Boolean, jump: Boolean = false) {
        if (pendingStep != null) return
        val at = from?.startMs ?: now
        val earliest = earliestFor(ch)
        if (!forward && at <= earliest) return
        // Live-only rows may return from a future page to live. They never request history.
        val next = if (forward) timeline.later(from?.stopMs ?: return)
            else timeline.earlier(guideSlot(earliest))
        if (next == timeline && (forward || ch.catchup == null)) return
        if (from != null && from.startMs >= next.end) return
        pendingStep = GuidePageStep(ch.key, at, forward, jump)
        moveWindow(next)
    }

    // Read focus in its own composition scope. A D-pad step updates the header and selected
    // rows without invalidating the ruler, group controls or programme grid.
    val header: @Composable () -> Unit = {
        val selection = selected?.takeIf { (_, p) ->
            channels.isNotEmpty() && (p == null || (p.stopMs > windowStart && p.startMs < windowEnd))
        }
        // Only the info panel waits. Paging, preview playback and remote actions
        // always use the actual focus, even while the header is showing the last stop.
        var settled by remember(day, groupId) { mutableStateOf(selection) }
        val waitMs = titlePace.waitMs
        val panel = if (waitMs > 0 && selection != null && !groupsOpen) {
            LaunchedEffect(selection, waitMs) {
                delay(waitMs)
                titlePace.reset()
            }
            settled
        } else {
            androidx.compose.runtime.SideEffect { settled = selection }
            selection
        }
        val lookupDelay = if (holdingLeft) 500L else 250L
        val shownPanel = panel?.let { (ch, show) -> ch to currentListing(show?.takeUnless { it.isGuideGap }, listings(ch)) }
        GuideInfoPanel(vm, settings, shownPanel, now, use24h, playing, previewWidth, onPreviewRect,
            showSelectionHint = channels.isNotEmpty(), lookupDelay = lookupDelay)

        val edgeChannel = selection?.first
        val edgeShow = selection?.second
        val pending = pendingStep
        // Catch-up preparation contributed by ghbarker (2026) for Nuvio + IPTV.
        // A tap opens groups. While the remote is waiting to send its first repeat,
        // prepare the older shows without moving focus or waiting on input.
        if (leftTap && !onName && !groupsOpen && day == today && edgeShow?.isLive(now) == true && edgeChannel?.catchup != null) {
            LaunchedEffect(opening, selection) {
                if (timeline != opening) return@LaunchedEffect
                delay(ARCHIVE_PREFETCH_DELAY_MS)
                if (!leftTap || timeline != opening || selected != selection || preparing != null) return@LaunchedEffect
                val prior = opening.earlier(earliestFor(edgeChannel))
                if (prior == opening) return@LaunchedEffect
                preparing = prior
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    if (preparing == prior) preparing = null
                    // Release before the first repeat is still a tap.
                    if (!holdingLeft && pendingStep == null && selected == selection && timeline == prior) moveWindow(opening)
                }
            }
        }
        // A held key can outrun a page read. Keep one step, never a backlog of
        // repeats. Changing direction or leaving this cell cancels the request.
        LaunchedEffect(pending, edgeChannel?.key, edgeShow?.startMs, onName, groupsOpen) {
            if (pending == null) return@LaunchedEffect
            val (key, at, forward) = pending
            val ch = edgeChannel
            // The first stretch of a row starts where the page does, so it moves with the page.
            val sameCell = edgeShow == null || edgeShow.startMs == at || edgeShow.isGuideGap
            if (ch != null && ch.key == key && sameCell && !onName && !groupsOpen) {
                if (pending.jump) {
                    val requested = timeline
                    kotlinx.coroutines.withTimeoutOrNull(2_000) { snapshotFlow { loadedPage }.first { it == requested } }
                }
                if (!forward && ch.catchup != null && showNeighbor(ch, at, false) == null) {
                    vm.fillGuideHistory(ch, rowStart(ch), minOf(at, now))
                }
                // Wait for shows to be read before settling for a stretch with nothing listed.
                val requested = timeline
                awaitGuideStep(vm.programs, snapshotFlow { loadedPage == requested }) {
                    showNeighbor(ch, at, forward, pending.jump) != null
                }
                val target = neighbor(ch, at, forward, pending.jump)
                if (target != null) {
                    for (attempt in 1..3) {
                        withFrameNanos { }
                        if (pendingStep != pending || selected != selection || onName || groupsOpen) break
                        if (!forward) revealStart(target)
                        if (runCatching { reqFor(cellKey(ch, target)).requestFocus() }.getOrDefault(false)) break
                    }
                }
            }
            if (pendingStep == pending) pendingStep = null
        }
        LaunchedEffect(edgeChannel?.key, edgeShow?.startMs, edgeShow?.stopMs, windowStart, windowEnd, pending, pendingNowRow) {
            // On the way back to now the highlight is still on the later show: following it turned the page forward again.
            if (pendingNowRow != null) return@LaunchedEffect
            // A stretch with nothing listed ends where the page does: following it would page on for ever.
            val p = edgeShow?.takeUnless { it.isGuideGap } ?: return@LaunchedEffect
            if (pending != null || onName || groupsOpen) return@LaunchedEffect
            val earliest = if (p.stopMs <= now && edgeChannel != null) earliestFor(edgeChannel) else baseStart
            val page = timeline
            val next = page.around(p.startMs, p.stopMs, earliest)
            if (next == page) return@LaunchedEffect
            // Start the read immediately. A delay here gets cancelled on every fast
            // repeat and leaves the cursor waiting at the end of the loaded page.
            if (selected == selection && timeline == page && pendingStep == null && !onName && !groupsOpen) {
                if (!holdingLeft) {
                    moveWindow(next)
                } else {
                    preparing = next
                    try {
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        if (preparing == next) preparing = null
                    }
                }
            }
        }
    }

    val nameWPx = with(density) { nameW.toPx() }
    // Keep the full focus path for long jumps, but avoid measuring titles for hours beyond the
    // visible guide. Accessibility services still get the full text of every programme.
    val accessibility = androidx.compose.ui.platform.LocalContext.current
        .getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    val exposeAll = accessibility?.isEnabled == true
    val renderWindow by remember(hScroll, ppmPx, windowStart, baseStart, exposeAll, wPx, nameWPx) {
        val scroll = hScroll
        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            when {
                exposeAll -> null
                windowStart < baseStart -> archiveRenderWindow(windowStart, scroll.value, scroll.viewportSize, ppmPx, wPx + with(density) { MuiMargin.roundToPx() } - nameWPx.toInt())
                else -> guideRenderWindow(windowStart, scroll.value, scroll.viewportSize, ppmPx)
            }
        }
    }
    // Up and Down at the ends of the list: a tap goes round, a hold stops; held on at the top, up to the tabs.
    var heldAtTopSince by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    // A press of Up on the first channel (or Down on the last) waits for the key to come back up before going round:
    // a tap goes round, a hold (the key repeating) stays and, for Up, goes up to the tabs. Going round on the first key
    // event made a hold impossible: the list had already jumped to the other end.
    var endTap by remember { mutableStateOf<Int?>(null) }

    // ---- the group list, as in the classic guide: hidden off the left edge, it slides in and pushes the guide over.
    var rowsFocused by remember { mutableStateOf(false) }

    // Both media keys and D-pad repeats can arrive just before a newly read
    // cell is attached. Never let a delayed focus request follow a new selection.
    fun focusNeighbor(from: Pair<LiveChannel, EpgProgram?>, target: EpgProgram) {
        val requester = reqFor(cellKey(from.first, target))
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) return
        scope.launch {
            repeat(3) {
                withFrameNanos { }
                if (selected != from || onName || groupsOpen || !rowsFocused || pendingStep != null) return@launch
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }

    val startup = com.nuvio.tv.ui.components.LocalStartupLoadingState.current
    if (startup != null && !startup.guideReady && rowsFocused && selected != null) {
        androidx.compose.runtime.SideEffect { startup.guideReady = true }
    }
    // The group the list was opened on: closing on the same group puts the highlight back on the show you were on.
    var openedOn by remember { mutableStateOf(groupId) }
    val groupReq = remember { FocusRequester() }
    val groupSearchReq = remember { FocusRequester() }
    val groupListState = rememberLazyListState()
    val collapsed by vm.collapsedPlaylists.collectAsState()
    val playlistNames by vm.playlistNames.collectAsState()
    val lazyGroupRows = remember(groups, collapsed, playlistNames, settings.groupPlaylistHeadings) {
        lazy(LazyThreadSafetyMode.NONE) {
            muiGroupEntries(groups, settings.groupPlaylistHeadings, collapsed, playlistNames)
        }
    }
    val groupRows by lazyGroupRows
    // Opening the list can unfold a playlist first: look the group up in the rows as they are by then.
    val latestGroupRows by androidx.compose.runtime.rememberUpdatedState(lazyGroupRows)
    // How many openings are still waiting for the highlight to reach the list. The first one after full screen builds
    // the list from nothing, which can take a slower TV longer than the wait before a stuck list is put away.
    var groupsOpening by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    fun openGroups() {
        // Left again while the list is still on its way in.
        if (groupsOpen && groupsOpening > 0) return
        // Already showing (the highlight was taken away by a menu or panel): just bring the highlight back into it.
        if (!groupsOpen) {
            openedOn = groupId
            // The group on screen sits in a folded playlist: unfold it so it can take the highlight.
            groups.firstOrNull { it.id == groupId }?.section?.let { src -> if (src in collapsed) vm.togglePlaylistCollapsed(src) }
            groupsOpen = true
        }
        scope.launch {
            groupsOpening++
            try {
                val landed = kotlinx.coroutines.withTimeoutOrNull(GROUPS_OPEN_LIMIT_MS) {
                    repeat(2) { withFrameNanos { } }
                    // Search sits above the group list. While filtering, no list row owns groupReq.
                    val selectedIndex = muiSelectedIndex(latestGroupRows.value, groupId, groups)
                    val target = if (selectedIndex < 0) groupSearchReq else groupReq
                    val at = selectedIndex.coerceAtLeast(0)
                    if (groupListState.layoutInfo.visibleItemsInfo.none { it.index == at }) runCatching { groupListState.scrollToItem((at - 3).coerceAtLeast(0)) }
                    repeat(8) {
                        withFrameNanos { }
                        // Put away meanwhile: a list sliding shut must not take the highlight with it.
                        if (!groupsOpen) return@withTimeoutOrNull true
                        if (runCatching { target.requestFocus() }.getOrDefault(false)) return@withTimeoutOrNull true
                        delay(30)
                    }
                    false
                }
                // The list never got the highlight: put it away rather than leave it showing with no way into it.
                if (landed != true) groupsOpen = false
            } finally {
                groupsOpening--
            }
        }
    }
    // The list showing while the highlight is on the shows (after a menu or panel, or a settings change moved it):
    // put the list away, so it never stays stuck open beside the guide. Not while it is still opening: it would slide
    // shut just as the highlight reached it, and the highlight then ended up on the Guide button.
    LaunchedEffect(groupsOpen, rowsFocused, groupsOpening) {
        if (!rowsFocused || groupsOpen) {
            steps.cancel()
            titlePace.reset()
        }
        if (!groupsOpen || !rowsFocused || groupsOpening > 0) return@LaunchedEffect
        delay(400)
        if (rowsFocused && groupsOpening == 0) groupsOpen = false
    }
    // Hiding or deleting a group from its menu takes away the row the menu hands the highlight back to.
    var groupsFocused by remember { mutableStateOf(false) }
    val restoredTick = remember { intArrayOf(groupRestoreTick) }
    LaunchedEffect(groupRestoreTick) {
        if (groupRestoreTick == restoredTick[0]) return@LaunchedEffect
        restoredTick[0] = groupRestoreTick
        // The menu tries its opener twice, the second time after 90 ms.
        delay(200)
        if (groupsOpen && !groupsFocused && !rowsFocused) openGroups()
    }
    // Search and the PIN prompt put the list away as they open. Closed without a new group, they would hand the
    // highlight back to a row that is no longer there: show the list again instead.
    var promptFrom by remember { mutableStateOf<String?>(null) }
    val latestGroupId by androidx.compose.runtime.rememberUpdatedState(groupId)
    LaunchedEffect(promptOpen) {
        val from = promptFrom
        if (promptOpen || from == null) return@LaunchedEffect
        promptFrom = null
        // Searching again from the results keeps the group: the new results take the highlight, not the list.
        if (searchSent) return@LaunchedEffect
        delay(200)
        if (latestGroupId == from && !groupsFocused && !rowsFocused) openGroups()
    }
    LaunchedEffect(searchReady, channels.firstOrNull()?.key) {
        if (!searchReady) return@LaunchedEffect
        delay(200)
        when {
            groupsFocused || rowsFocused && selected?.first?.key == channels.firstOrNull()?.key -> Unit
            channels.isEmpty() -> openGroups()
            else -> { listState.scrollToItem(0); focusNow(0) }
        }
        onSearchShown()
    }
    /** Puts the list away; the highlight goes to the first channel of a new group, or back to the show you were on. */
    fun closeGroups() {
        if (!groupsOpen) return
        groupsOpen = false
        val changed = groupId != openedOn
        val back = selected
        scope.launch {
            withFrameNanos { }
            if (changed || back == null || channels.none { it.key == back.first.key }) focusNow(0)
            else if (!runCatching { reqFor(if (onName) nameKey(back.first) else cellKey(back.first, back.second)).requestFocus() }.getOrDefault(false)) {
                focusNow(channels.indexOfFirst { it.key == back.first.key }.coerceAtLeast(0))
            }
        }
    }
    /**
     * Keeps the left edge on the current half hour for a few frames after the highlight has moved to a show on now.
     * The cell it came from is gone from the page, and the grid can still follow that a frame or two later.
     */
    suspend fun holdAtNow() {
        repeat(4) {
            withFrameNanos { }
            hScroll.scrollTo(slotScrollPx(now, timeline.start))
        }
    }

    // Back on a show that isn't on now (later today, earlier, or another day): back to what's on now on the same
    // channel, as in the classic guide. Back on the show on now: the group list (Back there goes on to Nuvio's menu).
    LaunchedEffect(pendingNowRow, day) {
        val r = pendingNowRow ?: return@LaunchedEffect
        if (day != today) return@LaunchedEffect
        withFrameNanos { }
        hScroll.scrollTo(slotScrollPx(now, timeline.start))
        focusNow(r, centre = false)
        holdAtNow()
        pendingNowRow = null
    }
    /**
     * Back to what's on now on row [row], like the classic guide's reset: the times put back with the left edge on the
     * current half hour, and the next Up / Down measured from now. The highlight moves onto the row's show on now
     * before the earlier hours are dropped: left on a show that went away, it fell on some other show, which slid the
     * times sideways, and Up / Down then jumped left and right. The times are held there until the highlight
     * has settled, so nothing that scrolled on the way can leave them off.
     */
    fun resetToNow(row: Int, toName: Boolean) {
        val ch = channels.getOrNull(row) ?: return
        scope.launch {
            val live = cells(ch).firstOrNull { it.isLive(now) }
            if (!toName) runCatching { reqFor(cellKey(ch, live)).requestFocus() }
            timeline = opening
            hScroll.scrollTo(slotScrollPx(now, baseStart))
            withFrameNanos { }
            if (toName) runCatching { reqFor(nameKey(ch)).requestFocus() } else focusNow(row, centre = false)
            holdAtNow()
            nav.vertical = false
            nav.anchor = now
        }
    }

    fun backToNow(): Boolean {
        preparing = null
        val (ch, p) = selected ?: return false
        val row = channels.indexOfFirst { it.key == ch.key }
        if (row < 0) return false
        pendingStep = null
        if (day != today || timeline.start > baseStart || timeline.end <= now) {
            pendingNowRow = row
            timeline = opening
            todayShown.follow(calendarToday)
            if (day != today) onBackToToday()
            return true
        }
        // Browse by channel name: Back on a show goes to its channel's name first (as in the classic guide).
        // Back also drops the earlier hours that holding Left loaded, so one tap of Left reaches the groups again.
        val wasExtended = timeline.start != baseStart
        val toName = settings.browseByChannelName && !onName
        // A stretch with nothing listed stays highlighted while the times move under it.
        val movedOn = (p == null || p.isGuideGap) && aheadOfOpening()
        if (!toName && !wasExtended && !movedOn && (p == null || p.isLive(now))) {
            if (today != calendarToday || !behindNow()) return false
            // On the show on now with the times still back at its beginning: the times return to now first.
            nav.anchor = now
            scope.launch { hScroll.scrollTo(slotScrollPx(now, timeline.start)) }
            return true
        }
        if (today != calendarToday) {
            // Midnight has passed since: back to now means the new day's page.
            pendingNowRow = row
            todayShown.follow(calendarToday)
            return true
        }
        resetToNow(row, toName)
        return true
    }
    androidx.activity.compose.BackHandler(enabled = rowsFocused && !groupsOpen) { if (!backToNow()) openGroups() }
    // Size the drawer on its first open and retain its width while browsing the same groups.
    val groupTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val groupsFitW by remember(groups, settings.groupIcons, settings.showGroupCounts, density, groupTextMeasurer) {
        lazy(LazyThreadSafetyMode.NONE) {
            val style = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            val extra = 56.dp + (if (settings.groupIcons) 39.dp else 0.dp) + (if (settings.showGroupCounts) 46.dp else 0.dp)
            var width = 210.dp
            for (group in groups) {
                if (group.id == com.nuvio.tv.livetv.model.ChannelGroup.SEARCH) continue
                val measured = groupTextMeasurer.measure(group.title, style, maxLines = 1).size.width
                width = maxOf(width, with(density) { measured.toDp() } + extra)
                if (width >= 330.dp) break
            }
            width.coerceAtMost(330.dp)
        }
    }
    // A settled empty grid has no cell to receive Back or Left. Keep the group list
    // reachable even after dismissing Search or settings, without moving focus.
    val emptyGuide = channels.isEmpty() && !loadingChannels && !searchingShows &&
        groups.any { it.id != ChannelGroup.SEARCH }
    val groupsW by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (groupsOpen || emptyGuide) groupsFitW else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "guideGroupsW",
    )
    val rulerH = if (settings.smallHeader) 42.dp else 46.dp
    // Read here: the list and timeline below are laid out left to right in every language.
    val previewOverSearch = settings.showPreview &&
        androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl

    // The shows run on through the page's margin to the edge of the screen. The margin isn't counted in the width the
    // times and the channel column are worked out from, so both keep their size, and the info panel stays inside it.
    Column(Modifier.fillMaxSize().onSizeChanged { wPx = (it.width - with(density) { MuiMargin.roundToPx() }).coerceAtLeast(0) }) {
        Box(Modifier.absolutePadding(right = MuiMargin)) { header() }
        // Time runs left to right here in every language. Mirrored, in Arabic and Hebrew, the shows ran the other way
        // from the times over them, the now line and what Left and Right do. Text still follows its own direction.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        ) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (groupsW > 1.dp) GuideGroupColumn(
            width = groupsW, rulerHeight = rulerH, searchHeight = guideSearchHeight(rulerH, previewOverSearch), rows = groupRows, groups = groups, selectedId = groupId,
            collapsed = collapsed, settings = settings, tight = tight, listState = groupListState,
            selectedReq = groupReq, searchReq = groupSearchReq,
            onPreviewGroup = {
                if (groupsOpen || emptyGuide) {
                    // Keep the list open when a preview supplies the first rows.
                    groupsOpen = true
                    vm.selectGroup(it.id)
                }
            },
            onPick = { g ->
                when {
                    g.locked -> { promptFrom = groupId; closeGroups(); onPickLocked(g) }
                    else -> {
                        if (g.id != groupId) vm.selectGroup(g.id)
                        if (g.count > 0) closeGroups()
                    }
                }
            },
            onGroupMenu = onGroupMenu,
            onToggleHeading = { vm.togglePlaylistCollapsed(it) },
            onPlaylistMenu = onPlaylistMenu,
            onSearch = { promptFrom = groupId; groupsOpen = false; onSearch() },
            onRight = { if (channels.isNotEmpty()) closeGroups() },
            onFocusChange = { groupsFocused = it },
        )
        Column(Modifier.weight(1f).fillMaxHeight()) {
        // ---- ruler (the red chip is now); the line below it runs down through every row
        val nowX = ppm * (((now - windowStart) / 60_000f)).toInt()
        val dayLabels = com.nuvio.tv.livetv.ui.rememberGuideDayLabels()
        Row(Modifier.fillMaxWidth().height(rulerH)) {
            // Over the channel list, as in the classic guide: the day at the left edge of the shows in view ("Today",
            // "Yesterday", or the date), so going back past midnight says so. No group name here (it was cut short on
            // narrow lists); Left opens the groups.
            val edgePxPerMin = with(density) { ppm.toPx() }
            val edgeDayStart by remember(windowStart, edgePxPerMin) {
                androidx.compose.runtime.derivedStateOf {
                    val edge = windowStart + (hScroll.value / edgePxPerMin.coerceAtLeast(0.01f) * 60_000f).toLong()
                    Instant.ofEpochMilli(edge).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
                }
            }
            // The day keeps clear of the last RULER_SPILL of the column, where the first time can reach into.
            GuideDayHeading(dayLabels, edgeDayStart, now, Modifier.width(nameW).fillMaxHeight().padding(start = 14.dp, end = RULER_SPILL, bottom = 6.dp))
            // The times move with the shows (same scroll), but the first one on screen is drawn whole: centred on its
            // mark, it reaches into the empty space at the right of the channel column instead of being cut at the
            // edge. Times whose mark has gone past the edge are hidden, so nothing piles up over the channel column.
            Box(
                Modifier.weight(1f).fillMaxHeight().drawWithContent {
                    clipRect(left = -RULER_SPILL.toPx()) { this@drawWithContent.drawContent() }
                }
            ) {
                Box(
                    Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(totalW).fillMaxHeight()
                        .graphicsLayer { translationX = -hScroll.value.toFloat(); clip = false }
                ) {
                    fun Modifier.hiddenPastEdge(mark: androidx.compose.ui.unit.Dp) =
                        graphicsLayer { alpha = if (mark.toPx() < hScroll.value - 1f) 0f else 1f }
                    // Keep the moving ruler independent of the grid. Reuse labels by time
                    // across page shifts and only lay out the ticks near the viewport.
                    val ticks: @Composable () -> Unit = {
                        val range = renderWindow
                        val first = maxOf(windowStart, range?.first ?: windowStart)
                        val last = minOf(windowEnd - 1, range?.last ?: windowEnd)
                        for (t in first..last step HALF_HOUR) {
                            androidx.compose.runtime.key(t) {
                                val x = ppm * ((t - windowStart) / 60_000L).toInt()
                                val label = remember(dayLabels, t, calendarToday, use24h) { dayLabels.dayClock(t, now, use24h) }
                                val slotWidth = ppm * 30 - 4.dp
                                val mark = Modifier.align(Alignment.BottomStart).offset(x = x - 22.dp).hiddenPastEdge(x)
                                    .widthIn(max = slotWidth)
                                // Keep the midnight highlight, with the weekday and time in the same slot.
                                val midnight = Instant.ofEpochMilli(t).atZone(zone).let { it.hour == 0 && it.minute == 0 }
                                val clear = rulerTimeClear(t, now, now in windowStart until windowEnd, ppm.value)
                                if (midnight && clear) {
                                    Box(
                                        mark.padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp))
                                            .background(Mui.Focus).border(1.dp, Mui.accent, RoundedCornerShape(8.dp)).padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) { MuiText(label, size = 13, weight = FontWeight.Bold, color = Mui.Text) }
                                } else if (clear) {
                                    MuiText(
                                        label, size = 15, color = Mui.Dim, weight = FontWeight.SemiBold,
                                        modifier = mark.padding(bottom = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    ticks()
                    if (now in windowStart until windowEnd) Box(
                        Modifier.align(Alignment.BottomStart).offset(x = nowX - 28.dp).hiddenPastEdge(nowX).padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp))
                            .background(Mui.Live).padding(horizontal = 10.dp, vertical = 2.dp)
                    ) { MuiText(formatClock(now, use24h), size = 15, weight = FontWeight.Bold, color = Color.White) }
                }
            }
        }

        // ---- rows. Up and Down land on the show at the same time in the next channel (not on whichever
        // cell happens to be nearest), the list stays still until you reach its top or bottom edge (as in the classic guide), and Left and Right
        // only scroll when the show would otherwise be off the edge.
        Box(
            // The rows run all the way to the bottom of the screen, like the group list beside them (the last row may
            // be partly shown). Stopping at a whole number of rows left an empty gap up to a row tall under the list.
            Modifier.weight(1f).fillMaxWidth().guideEdgeFade(listState, right = true, bottom = rowH == ROW_H).onFocusChanged { rowsFocused = it.hasFocus }.onPreviewKeyEvent { e ->
                val up = e.key == Key.DirectionUp
                val down = e.key == Key.DirectionDown
                if (!up && !down && e.type == KeyEventType.KeyDown) steps.cancel()
                val left = e.key == Key.DirectionLeft
                val right = e.key == Key.DirectionRight
                if (left || up || down || right) {
                    val event = e.nativeKeyEvent
                    if (e.type == KeyEventType.KeyDown) {
                        titlePace.press(event.keyCode, event.eventTime, event.repeatCount > 0)
                    } else if (e.type == KeyEventType.KeyUp) {
                        titlePace.release(event.keyCode)
                    }
                } else if (e.type == KeyEventType.KeyDown) titlePace.reset()
                holdingLeft = left && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0
                if (e.type == KeyEventType.KeyDown) {
                    if (!left) leftTap = false
                    val pending = pendingStep
                    if (pending != null && !pending.matches(e.key)) pendingStep = null
                }
                if (left && e.type == KeyEventType.KeyUp) {
                    if (!leftTap) return@onPreviewKeyEvent false
                    leftTap = false
                    val pressed = selected
                    if (pressed != null && !onName && guideKeyWasHeld(e.nativeKeyEvent.downTime, e.nativeKeyEvent.eventTime) &&
                        canStepLeft(pressed.second, now, pressed.first.catchup != null, held = true)
                    ) {
                        val (ch, p) = pressed
                        val target = p?.let { neighbor(ch, it.startMs, false) }
                        if (target != null) {
                            revealStart(target)
                            focusNeighbor(pressed, target)
                        } else if ((p?.startMs ?: now) > earliestFor(ch)) stepAcrossPage(ch, p, false)
                        return@onPreviewKeyEvent true
                    }
                    // Browse by channel name: a tap of Left from the shows goes to the channel's name; on the name, the groups.
                    val on = selected?.first
                    if (settings.browseByChannelName && !onName && on != null) {
                        scope.launch {
                            hScroll.scrollTo(slotScrollPx(now, windowStart))
                            runCatching { reqFor(nameKey(on)).requestFocus() }
                        }
                    } else openGroups()
                    return@onPreviewKeyEvent true
                }
                if ((up || down) && e.type == KeyEventType.KeyUp) {
                    heldAtTopSince = 0L
                    val to = endTap ?: return@onPreviewKeyEvent false
                    endTap = null
                    steps.cancel()
                    // Held, on a remote that sends no repeats: stay here, and Up goes on to the tabs.
                    if (guideKeyWasHeld(e.nativeKeyEvent.downTime, e.nativeKeyEvent.eventTime)) {
                        if (up) onUpToTabs()
                        return@onPreviewKeyEvent true
                    }
                    // A tap at the end goes round to the other end.
                    // At the time you are on, like every other Up / Down.
                    scope.launch { jumpRow(to) }
                    return@onPreviewKeyEvent true
                }
                // CH+ / CH- and Page Up / Down: eight channels at a time. Fast-forward / rewind: about two hours along the row.
                val pageUp = e.key == Key.PageUp || e.key == Key.ChannelUp
                val pageDown = e.key == Key.PageDown || e.key == Key.ChannelDown
                val forward = e.key == Key.MediaFastForward
                val rewind = e.key == Key.MediaRewind
                if (pageUp || pageDown || forward || rewind) {
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    val on = selected ?: return@onPreviewKeyEvent true
                    if (pageUp || pageDown) {
                        val at = channels.indexOfFirst { it.key == on.first.key }
                        if (at < 0) return@onPreviewKeyEvent true
                        val to = (at + if (pageUp) -8 else 8).coerceIn(0, channels.lastIndex)
                        if (to != at) { nav.anchor = on.second?.takeUnless { it.isGuideGap }?.startMs ?: nav.anchor; scope.launch { jumpRow(to) } }
                    } else if (!onName && pendingStep == null) {
                        val ch = on.first
                        val from = on.second?.startMs ?: now
                        val to = neighbor(ch, from, forward, jump = true)
                        if (to != null && !timeline.needsJumpPage(from, forward, earliestFor(ch), on.second?.stopMs)) {
                            focusNeighbor(on, to)
                        } else stepAcrossPage(ch, on.second, forward, jump = true)
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown || (!up && !down && !left && !right)) return@onPreviewKeyEvent false
                val held = e.nativeKeyEvent.repeatCount > 0
                val sel = selected
                if (left || right) {
                    val cell = sel?.second
                    if (sel != null && !onName && (cell == null || cell.isGuideGap) && (right || aheadOfOpening()) &&
                        (cell == null || neighbor(sel.first, cell.startMs, right) == null)
                    ) {
                        leftTap = false
                        pendingStep = null
                        moveTimes(forward = right)
                        return@onPreviewKeyEvent true
                    }
                    // Let the channel name's own focus properties enter the programme grid.
                    if (right && (sel?.second == null || onName)) return@onPreviewKeyEvent false
                    // A hold that starts on the show on now goes back at the old steady pace, so it doesn't fly
                    // far into catch-up. A hold that starts on an earlier show follows the remote, like Right.
                    if (left && !held) leftRepeats.start(fromLive = sel?.second?.isLive(now) == true && !onName)
                    if (sel == null || onName) { leftTap = !held; return@onPreviewKeyEvent true }
                    val (ch, p) = sel
                    if (pendingStep != null) return@onPreviewKeyEvent true
                    if (left && held && !leftRepeats.accept(e.nativeKeyEvent.eventTime)) return@onPreviewKeyEvent true
                    if (left && !canStepLeft(p, now, ch.catchup != null, held)) {
                        leftTap = !held
                        return@onPreviewKeyEvent true
                    }
                    leftTap = false
                    val target = p?.let { cur -> neighbor(ch, cur.startMs, right) }
                    if (target != null) {
                        // Navigate by programme. Layout-based focus search can stall as a page joins.
                        if (left) revealStart(target)
                        focusNeighbor(sel, target)
                        return@onPreviewKeyEvent true
                    }
                    // A sparse row can run out of cells even on a future page.
                    if (right || (p?.startMs ?: now) > earliestFor(ch)) stepAcrossPage(ch, p, right)
                    else leftTap = !held
                    return@onPreviewKeyEvent true
                }
                if (sel == null) return@onPreviewKeyEvent false
                val from = steps.pending ?: listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == sel.first.key }?.index
                    ?.takeIf { channels.getOrNull(it)?.key == sel.first.key }
                    ?: channels.indexOfFirst { it.key == sel.first.key }
                if (from < 0) return@onPreviewKeyEvent false
                val to = from + if (up) -1 else 1
                if (to !in channels.indices) {
                    if (!held) {
                        // Maybe a tap: go round once the key comes back up (see endTap).
                        val other = if (up) channels.lastIndex else 0
                        endTap = other.takeIf { it != from }
                    } else if (up) {
                        endTap = null
                        // Holding Up: stop on the first channel; held on there a moment more, up to the tabs.
                        val t = android.os.SystemClock.uptimeMillis()
                        if (heldAtTopSince == 0L) heldAtTopSince = t
                        else if (t - heldAtTopSince > 400L) { heldAtTopSince = 0L; onUpToTabs() }
                    }
                    if (held) endTap = null
                    return@onPreviewKeyEvent true
                }
                heldAtTopSince = 0L
                endTap = null
                // Remote repeats can arrive faster than frames. Count each step, but only lay out
                // the destination once per frame at most. Scrolling normally attaches it immediately.
                steps.move(from, to, scope) { row ->
                    val ch = channels[row]
                    showRow(row)
                    val name = onName
                    val key = if (name) nameKey(ch) else {
                        cellKey(ch, cells(ch).firstOrNull { it.isLive(nav.anchor) } ?: nearestShown(inWindow(ch)))
                    }
                    fun focus(): Boolean {
                        if (name == onName && selected?.let { (c, p) ->
                                (if (name) nameKey(c) else cellKey(c, p)) == key
                            } == true) return true
                        nav.vertical = !name
                        val ok = runCatching { reqs[key]?.requestFocus() == true }.getOrDefault(false)
                        if (!ok) nav.vertical = false
                        return ok
                    }
                    if (!focus()) {
                        withFrameNanos { }
                        if (steps.pending == row) focus()
                    }
                }
                true
            },
        ) {
            val searchGroup = groupId == com.nuvio.tv.livetv.model.ChannelGroup.SEARCH
            if (channels.isEmpty() && (loadingChannels || !(searchGroup && searchingShows))) {
                MuiText(
                    if (loadingChannels) stringResource(R.string.iptv_guide_loading_guide_channels)
                    else muiEmptyChannelsText(vm, groupId, searchQuery, vm.uiState.collectAsStateWithLifecycle().value.hasSources),
                    size = 17, color = Mui.Dim, maxLines = 6, modifier = Modifier.padding(24.dp))
            }
            GuideRowText(tight) {
            GuideRowScroll {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().onSizeChanged { rowsAreaPx = it.height }) {
                items(channels, key = { it.key }) { ch ->
                    val list = (overrideOf(ch) ?: programs[ch.key]).orEmpty()
                    val rowSel by remember(ch.key) {
                        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
                            selected?.first?.key == ch.key
                        }
                    }
                    Row(Modifier.fillMaxWidth().height(rowH)) {
                        if (settings.browseByChannelName) {
                            // Browse by channel name: the name takes the highlight; OK plays the channel, Right goes to its shows.
                            MuiFocusBox(
                                Modifier.width(nameW).fillMaxHeight().focusProperties {
                                    // The show on now, or on a page without it (another day) the nearest one on screen.
                                    right = reqFor(cellKey(ch, cells(ch).firstOrNull { it.isLive(now) } ?: nearestShown(inWindow(ch))))
                                },
                                shape = GUIDE_TILE_SHAPE, scale = 1f, ring = false,
                                requester = reqFor(nameKey(ch)),
                                onFocusChange = { f ->
                                    if (f) {
                                        onName = true
                                        onChannelFocus(ch.key)
                                        selected = ch to (overrideOf(ch) ?: programs[ch.key]).orEmpty().firstOrNull { it.isLive(now) }
                                        nav.anchor = now
                                    }
                                },
                                onClick = { okChannel(ch) }, onLong = { onChannelMenu(ch) },
                            ) { focused -> GuideNameCell(ch, settings, rowSel, nameW, focused, favorite = ch.key in favoriteKeys, playing = ch.key == playingKey, quality = guideQuality(ch, qualityMap, showQuality)) }
                        } else {
                            // Only the channel label observes row highlighting, not its programme list.
                            val label: @Composable () -> Unit = {
                                GuideNameCell(ch, settings, rowSel, nameW, favorite = ch.key in favoriteKeys, playing = ch.key == playingKey, quality = guideQuality(ch, qualityMap, showQuality))
                            }
                            label()
                        }
                        GuideEdgeScroll(slotPx = ppmPx * 30f) {
                        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll)) {
                            Box(Modifier.width(totalW).fillMaxHeight()) {
                                // The render margin moves every half hour. Reuse the page's
                                // listings and gap order until the data or the page changes.
                                // Up/Down, focus retries and the cells drawn here must agree on the row's history.
                                val start = rowStart(ch)
                                val inWindow = remember(list, start, windowEnd) {
                                    guideRowShows(list, start, windowEnd)
                                }
                                val gapCells = remember(list, start, windowStart, windowEnd) {
                                    guideGapCells(list, start, windowStart, windowEnd)
                                }
                                val rowCells = remember(inWindow, gapCells) { inWindow + gapCells }
                                // Remember focus on the temporary cell itself. A new listing
                                // removes its focus node, so transfer to the same row in this
                                // composition, before Android picks a toolbar button instead.
                                var emptyCellFocused by remember(ch.key) { mutableStateOf(false) }
                                // A live-only row can lose its focused cell when the clock ticks over.
                                val expired by remember(ch.key, start) {
                                    androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
                                        selected?.let { (row, show) -> row.key == ch.key && show != null && show.stopMs <= start } == true
                                    }
                                }
                                if ((expired || (inWindow.isNotEmpty() && emptyCellFocused)) && rowSel && !groupsOpen && !onName) {
                                    val target = rowCells.firstOrNull { it.isLive(nav.anchor) } ?: nearestShown(inWindow)
                                    val requester = reqFor(cellKey(ch, target))
                                    androidx.compose.runtime.SideEffect {
                                        emptyCellFocused = false
                                        if (!groupsOpen && selected?.first?.key == ch.key) {
                                            runCatching { requester.requestFocus() }
                                        }
                                    }
                                }
                                // A guide update can replace the show the highlight is on. Its cell is gone, so
                                // the highlight goes to the show that takes its place (and the info panel with
                                // it), here in the same composition, before a toolbar button can take it.
                                val replaced by remember(ch.key, rowCells, start, windowEnd) {
                                    androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
                                        selected?.let { (row, show) ->
                                            row.key == ch.key && show != null &&
                                                guideSelectionAfterUpdate(rowCells, show, nav.anchor, start, windowEnd) != show
                                        } == true
                                    }
                                }
                                if (replaced) {
                                    val from = selected
                                    val old = from?.second
                                    if (from != null && old != null) {
                                        val next = guideSelectionAfterUpdate(rowCells, old, nav.anchor, start, windowEnd)
                                        // A menu opened on the old cell holds its focus target, to hand the highlight
                                        // back when it closes: the new cell takes that target over.
                                        val newCell = cellKey(ch, next) != cellKey(ch, old)
                                        if (newCell) reqs.move(cellKey(ch, old), cellKey(ch, next))
                                        // The same start time is the same cell: the highlight is still on it.
                                        val move = newCell && !onName && !groupsOpen && rowsFocused
                                        val requester = if (move) reqFor(cellKey(ch, next)) else null
                                        androidx.compose.runtime.SideEffect {
                                            if (selected !== from) return@SideEffect
                                            selected = from.first to next
                                            if (requester != null) {
                                                nav.vertical = true
                                                if (!runCatching { requester.requestFocus() }.getOrDefault(false)) nav.vertical = false
                                            }
                                        }
                                    }
                                }
                                if (inWindow.isEmpty()) {
                                    // Nothing listed: the channel's name, so you can see what the row is (as in the classic guide);
                                    // dimmed like a past show, except 24/7 channels, whose names say what's on.
                                    GuideCell(
                                        x = 0.dp, w = totalW, title = ch.name, live = false,
                                        past = !com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(ch), progress = 0f,
                                        requester = reqFor(cellKey(ch, null)), scrollPx = { hScroll.value },
                                        onFocusChange = { emptyCellFocused = it },
                                        onFocus = {
                                            onName = false
                                            onChannelFocus(ch.key)
                                            selected = ch to null
                                            nav.focused(now, null, 0L)
                                            // On a deep archive page the new row may have no eligible
                                            // time at all. Return to live as Back does on this page.
                                            if (start >= windowEnd && windowEnd <= now) backToNow()
                                        },
                                        onOk = { okChannel(ch) }, onLong = { onChannelMenu(ch) },
                                    )
                                } else {
                                val drawRange = renderWindow
                                // Stretches with nothing listed: a dimmed "No information" block (as in the classic guide).
                                // Like a show, it takes the highlight; OK plays the channel.
                                run {
                                    var cursor = windowStart
                                    val gapText = stringResource(R.string.mui_no_information)
                                    val ordered = remember(inWindow) { inWindow.sortedBy { it.startMs } }
                                    // Too short to stop on: drawn only.
                                    fun shownOnly(from: Long, to: Long) = to - from > 60_000L && gapCells.none { it.startMs == from } &&
                                        (drawRange == null || (from <= drawRange.last && to >= drawRange.first))
                                    for (g in ordered) {
                                        if (shownOnly(cursor, g.startMs)) GuideGap(ppm * ((cursor - windowStart) / 60_000L).toInt(), ppm * ((g.startMs - cursor) / 60_000L).toInt(), gapText)
                                        cursor = maxOf(cursor, g.stopMs)
                                    }
                                    if (shownOnly(cursor, windowEnd)) GuideGap(ppm * ((cursor - windowStart) / 60_000L).toInt(), ppm * ((windowEnd - cursor) / 60_000L).toInt(), gapText)
                                    for (gap in gapCells) androidx.compose.runtime.key(gap.providerProgramId) {
                                        GuideGapCell(
                                            x = ppm * ((gap.startMs - windowStart) / 60_000L).toInt(),
                                            w = ppm * ((gap.stopMs - gap.startMs) / 60_000L).toInt(),
                                            text = gapText,
                                            render = drawRange == null || (gap.startMs <= drawRange.last && gap.stopMs >= drawRange.first),
                                            requester = reqFor(cellKey(ch, gap)), scrollPx = { hScroll.value },
                                            onFocus = {
                                                onName = false
                                                onChannelFocus(ch.key)
                                                selected = ch to gap
                                                nav.focused(now, gap, windowStart + (hScroll.value / ppmPx * 60_000f).toLong())
                                            },
                                            onOk = {
                                                // A time gone by is replayed by the clock, as in the classic guide.
                                                val past = gap.copy(title = ch.name, providerProgramId = null)
                                                if (ch.stalkerRef == null && replayable(ch, past)) {
                                                    if (vm.playCatchup(ch, past)) onWatchArchive() else LiveTvNotice.show(replayUnavailable)
                                                } else okChannel(ch)
                                            },
                                            onLong = { onChannelMenu(ch) },
                                        )
                                    }
                                }
                                val english = englishOf(ch)
                                // Rows can lose leading cells while the selected programme remains on screen.
                                for (p in inWindow) androidx.compose.runtime.key(p.startMs) {
                                    val s = maxOf(p.startMs, windowStart)
                                    val e = minOf(p.stopMs, windowEnd)
                                    val x = ppm * ((s - windowStart) / 60_000L).toInt()
                                    val w = (ppm * ((e - s) / 60_000L).toInt()).coerceAtLeast(28.dp)
                                    // A block made from the channel's name (an event channel): no live bar, catch-up or marks, and it says where it came from.
                                    val schedule = p.channelNameSchedule
                                    val live = schedule == null && p.isLive(now)
                                    val replay = schedule == null && !p.isLive(now) && replayable(ch, p)
                                    // "(New)", "New:", "Live:" and small raised marks in the title become NEW / LIVE tags.
                                    val title = if (english) p.preferredEnglishEventTitle() ?: p.title else p.title
                                    val marks = com.nuvio.tv.livetv.ui.titleMarks(title)
                                    val scheduleText = schedule?.let {
                                        stringResource(if (it == com.nuvio.tv.livetv.model.ChannelNameSchedule.ESTIMATED_END) R.string.livetv_guide_channel_name_estimated else R.string.livetv_guide_channel_name_schedule)
                                    }
                                    GuideCell(
                                        x = x, w = w, title = marks.title, live = live, past = p.stopMs <= now,
                                        render = drawRange == null || (s <= drawRange.last && e >= drawRange.first),
                                        liveTag = schedule == null && marks.live && p.stopMs > now, newTag = schedule == null && marks.isNew,
                                        twoLineTitle = settings.twoLineProgramTitles,
                                        times = scheduleText ?: if (settings.showProgramTimes && w > 64.dp) com.nuvio.tv.livetv.ui.formatRange(p.startMs, p.stopMs, settings.use24HourClock) else null,
                                        // The bar runs to the now line: measured across the part of the show that's on screen
                                        // (the block is cut at the window's left edge), not the whole show.
                                        progress = if (live) ((ppm * ((now - windowStart) / 60_000f) - x - GUIDE_ROW_INSET) / (w - GUIDE_ROW_INSET * 2).coerceAtLeast(1.dp)).coerceIn(0f, 1f) else 0f,
                                        replay = replay,
                                        requester = reqFor(cellKey(ch, p)), scrollPx = { hScroll.value },
                                        moving = { holdingLeft },
                                        onFocus = {
                                            onName = false
                                            onChannelFocus(ch.key)
                                            selected = ch to p
                                            // Taking the highlight never moves the times back to a show's beginning: entering
                                            // a group would shift every channel by hours. Only Left does (revealStart).
                                            nav.focused(now, p, windowStart + (hScroll.value / ppmPx * 60_000f).toLong())
                                        },
                                        onOk = {
                                            when {
                                                live || schedule != null -> okChannel(ch)
                                                // A past show with catch-up: OK plays it (hold OK still opens the menu).
                                                replay -> if (vm.playCatchup(ch, p)) onWatchArchive() else LiveTvNotice.show(replayUnavailable)
                                                else -> onShowMenu(ch, p)
                                            }
                                        },
                                        onLong = { onShowMenu(ch, p) },
                                    )
                                }
                                }
                            }
                        }
                        }
                    }
                }
            }
            }
            }
            // The red line for now: one line over all rows (and their cells), drawn from the scroll position.
            if (settings.showNowLine) Canvas(Modifier.fillMaxSize()) {
                val x = nameWPx + (now - windowStart) / 60_000f * ppmPx - hScroll.value
                if (x >= nameWPx && x <= size.width) {
                    drawRect(Mui.Live, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                }
            }
        }
        }
        }
        }

    }

}

/**
 * A show's menu in the guide (hold OK, or OK on a show that isn't on now and can't be replayed). Drawn by the Live TV
 * screen over everything (drawn inside the guide it had no room and was invisible, while still holding the remote).
 */
@Composable
internal fun MuiGuideShowMenu(
    vm: LiveTvViewModel,
    ch: LiveChannel,
    p: EpgProgram?,
    now: Long,
    use24h: Boolean,
    onWatch: (LiveChannel) -> Unit,
    onWatchArchive: () -> Unit,
    onChannelMenu: (LiveChannel) -> Unit,
    onProgramInfo: (EpgProgram) -> Unit,
    onFixMatch: (EpgProgram) -> Unit,
    onClose: () -> Unit,
    /** Closes this menu because another pop-up is opening in its place: that pop-up takes the highlight, not the guide behind. */
    onHandOff: () -> Unit = onClose,
) {
    val replayUnavailable = stringResource(R.string.mui_guide_replay_unavailable)
    fun replayable(ch: LiveChannel, p: EpgProgram) =
        p.stopMs <= now && ch.catchup != null && com.nuvio.tv.livetv.data.CatchupUrlBuilder.isAvailable(ch, p, now)
    // A block made from the channel's name has no real listing behind it: no replay, recording or reminder.
    val real = p?.channelNameSchedule == null
    // The Calendar's bell: follow this show, or put this movie's airing on the Calendar.
    val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(
        p?.takeIf { real && !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) }, ch,
    )
    val dayLabels = com.nuvio.tv.livetv.ui.rememberGuideDayLabels()
    MuiMenu(
        title = p?.let { com.nuvio.tv.livetv.ui.titleMarks(if (vm.guidePresentation.value.let { pr -> ch.key in pr.eventLabels || com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) in pr.eventLabels }) it.preferredEnglishEventTitle() ?: it.title else it.title).title } ?: ch.name,
        // The day in front of the time for a show on another day ("Tue 8:00 PM – 9:00 PM"), as in the classic guide.
        subtitle = p?.let { "${ch.name} · ${dayLabels.dayClock(it.startMs, now, use24h)} – ${formatClock(it.stopMs, use24h)}" } ?: ch.name,
        onClose = onClose,
        items = buildList {
            if (p == null || p.isLive(now)) add(MuiItem(stringResource(R.string.mui_watch_now), icon = Icons.Filled.Tv) { onClose(); onWatch(ch) })
            if (p != null && real && vm.canWatchFromStart(ch) && p.startMs < now) {
                add(MuiItem(stringResource(R.string.mui_watch_from_the_start), icon = Icons.Filled.Replay) {
                    onClose()
                    val ok = if (p.isLive(now)) vm.watchFromStart(ch) else vm.playCatchup(ch, p)
                    if (ok) onWatchArchive() else LiveTvNotice.show(replayUnavailable)
                })
            } else if (p != null && real && p.stopMs <= now && replayable(ch, p)) {
                add(MuiItem(stringResource(R.string.mui_watch_from_the_start), icon = Icons.Filled.Replay) {
                    onClose()
                    if (vm.playCatchup(ch, p)) onWatchArchive() else LiveTvNotice.show(replayUnavailable)
                })
            }
            if (p != null) {
                add(MuiItem(stringResource(R.string.iptv_guide_program_info), icon = Icons.Filled.Info) { onHandOff(); onProgramInfo(p) })
                if (real && vm.canFixMatch(p, ch)) {
                    add(MuiItem(stringResource(R.string.iptv_od_fix_match), icon = Icons.Filled.Image) { onHandOff(); onFixMatch(p) })
                }
                // A show that is over is saved from catch-up, while the channel still keeps it.
                val over = p.stopMs <= now
                val record = when {
                    vm.scheduler.isScheduled(ch.key, p) -> R.string.livetv_backups_cancel_recording
                    over -> R.string.iptv_guide_save_to_recordings
                    else -> R.string.mui_record
                }
                if (real && (!over || replayable(ch, p))) add(MuiItem(stringResource(record), icon = Icons.Filled.FiberManualRecord) {
                    onClose(); vm.toggleScheduled(ch, p)
                })
                // Record this show's series (the show you are on, not the one playing now).
                if (real && !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) {
                    val series = vm.isSeries(ch, p)
                    add(MuiItem(stringResource(if (series) R.string.mui7_stop_series else R.string.mui7_record_series), icon = androidx.compose.material.icons.Icons.Filled.Subscriptions) {
                        onClose(); LiveTvNotice.show(vm.toggleSeries(ch, p))
                    })
                    if (!series) add(MuiItem(stringResource(R.string.mui7_record_new_only), icon = androidx.compose.material.icons.Icons.Filled.FiberNew) {
                        onClose(); LiveTvNotice.show(vm.toggleSeries(ch, p, newOnly = true))
                    })
                }
                val base = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)
                val reminded = vm.userState.value.reminders.any { it.channelKey == base && it.startMs == p.startMs }
                val reminder = if (reminded) R.string.iptv_guide_cancel_reminder else R.string.mui_remind_me
                if (real && p.startMs > now) add(MuiItem(stringResource(reminder), icon = Icons.Filled.Notifications) {
                    onClose(); vm.toggleReminder(ch, p)
                })
                bell?.let { b ->
                    add(MuiItem(b.label, hint = b.value, selected = b.on, icon = Icons.Filled.Event) { onClose(); b.toggle() })
                }
            }
            add(MuiItem(stringResource(R.string.mui_channel_options), icon = Icons.Filled.MoreHoriz) { onHandOff(); onChannelMenu(ch) })
        },
    )
}

@Composable
internal fun GuideProgramDescription(vm: LiveTvViewModel, channel: LiveChannel, programme: EpgProgram, onClose: () -> Unit) {
    val description = rememberMuiShowInfo(vm, channel, programme, pauseMs = 0L).description
    val close = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    LiveDialog(onDismiss = onClose, width = 640.dp) {
        Column(Modifier.dpadScrollsText(scroll, scope, step)) {
            MuiText(programme.title, size = 24, weight = FontWeight.Bold, maxLines = 2)
            Spacer(Modifier.height(12.dp))
            ReadableDescription(description ?: stringResource(R.string.iptv_guide_no_description), scroll, size = 16.sp, maxLines = 10)
            Spacer(Modifier.height(12.dp))
            MenuItem(stringResource(R.string.action_close), Modifier.focusRequester(close), onClick = onClose)
        }
        LaunchedEffect(Unit) { muiTakeFocus(close) }
    }
}

/**
 * The channel at the start of a guide row, following Live TV's settings: number, logo and name each on or off,
 * long names on two lines, or detailed rows (the matchup above the feed name and number).
 */
@Composable
internal fun GuideNameCell(ch: LiveChannel, s: com.nuvio.tv.livetv.model.LiveTvSettings, rowSel: Boolean, nameW: androidx.compose.ui.unit.Dp, focused: Boolean = false, favorite: Boolean = false, playing: Boolean = false, quality: String? = null) {
    val nameColor = if (rowSel) Mui.Text else Mui.Text.copy(alpha = 0.86f)
    val accent = Mui.accent
    Row(
        Modifier.width(nameW).fillMaxHeight().padding(vertical = GUIDE_ROW_INSET).padding(end = GUIDE_NAME_GAP)
            .clip(GUIDE_TILE_SHAPE)
            // The channel of the show you are on is marked, so the eye can follow the row. Browsing by channel name,
            // the name under the highlight gets the same look as a highlighted show (lighter fill, accent bar).
            .background(if (focused) Mui.Focus else if (rowSel) Mui.Card else Color.Transparent)
            .drawBehind {
                if (focused) drawRoundRect(
                    accent, Offset(0f, size.height * 0.2f), Size(4.dp.toPx(), size.height * 0.6f),
                    androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
                // Settings › Live TV › Mark the playing channel: an outline around the channel that is playing.
                if (playing && s.markPlayingChannel && !focused) drawRoundRect(
                    accent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(MuiListTileCorner.toPx(), MuiListTileCorner.toPx()),
                )
            }
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tight = LocalGuideTightRows.current
        // A bigger Interface size alone doesn't ask for a second line in tight rows: there is no room to give it.
        val twoLines = if (tight != null) s.twoLineChannelNames else guideNamesOnTwoLines(s, com.nuvio.tv.livetv.modern.ModernPrefs.sizeFactor)
        // Tight rows: the number goes between the logo and the name.
        val numberByName = tight != null && s.showChannelNumbers && s.showChannelNames && !s.detailedGuideRows
        val numberAside = !numberByName && s.showChannelNumbers && (!s.showChannelNames || (twoLines && !s.detailedGuideRows))
        if (numberAside) {
            val numberWidth = if (s.showChannelNames) {
                Modifier.widthIn(min = 28.dp).padding(end = 6.dp)
            } else Modifier.width(56.dp)
            MuiText("${ch.number}", size = if (s.showChannelNames) 15 else 17, weight = FontWeight.SemiBold,
                color = Mui.Dim, modifier = numberWidth)
        }
        if (s.showChannelLogos) {
            // Wider slots so wide logos read at a glance; bigger still when names are off.
            if (s.showChannelNames) MuiLogo(ch.logo, tight?.logo ?: 44.dp, wide = 1.5f, name = ch.name)
            else MuiLogo(ch.logo, tight?.let { minOf(LOGO_ONLY_H, it.row - GUIDE_ROW_INSET * 2) } ?: LOGO_ONLY_H, wide = LOGO_ONLY_WIDE, name = ch.name)
            if (s.showChannelNames) Spacer(Modifier.width(if (numberByName) 11.dp else if (numberAside) 8.dp else 13.dp))
        }
        if (numberByName) MuiText("${ch.number}", size = 15, color = Mui.Dim, modifier = Modifier.padding(end = 11.dp))
        // In the standard two-row layout the number has room beside it for quality.
        // Keep the separate badge position when the channel column is very narrow.
        val numberBadge = quality?.takeIf {
            s.showQualityBadges && s.showChannelNames && s.showChannelNumbers &&
                tight == null && !twoLines && !s.detailedGuideRows && (nameW >= 260.dp || !s.showChannelLogos)
        }
        if (s.showChannelNames) Column(Modifier.weight(1f)) {
            when {
                s.detailedGuideRows -> {
                    val label = remember(ch.name) { com.nuvio.tv.livetv.ui.guideFeedLabel(ch.name) }
                    MuiText(label.first, size = 16, weight = FontWeight.Bold, color = nameColor, marquee = focused, keepEnd = true)
                    val sub = listOfNotNull(label.second, ch.number.takeIf { s.showChannelNumbers }?.toString()).joinToString(" · ")
                    if (sub.isNotBlank()) MuiText(sub, size = 13, color = Mui.Dim)
                }
                twoLines -> MuiTwoLineName(ch.name, nameW, size = 16, color = nameColor)
                else -> {
                    MuiText(ch.name, size = 17, weight = FontWeight.Bold, color = nameColor, marquee = focused, keepEnd = true)
                    if (numberBadge != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MuiText("${ch.number}", size = 15, color = Mui.Dim, modifier = Modifier.weight(1f))
                            MuiQualityBadge(numberBadge, rowSel, Modifier.padding(start = 6.dp))
                        }
                    } else if (s.showChannelNumbers && !numberByName) MuiText("${ch.number}", size = 15, color = Mui.Dim)
                }
            }
        }

        // Names off: the marks sit at the right end of the column.
        if (!s.showChannelNames) Spacer(Modifier.weight(1f))
        // Let names use the space of absent badges. Keep the fixed slots in logo-only mode.
        if (s.showGuideFavoriteBadge && (favorite || !s.showChannelNames)) Box(Modifier.padding(start = 6.dp).size(16.dp)) {
            if (favorite) androidx.compose.material3.Icon(Icons.Filled.Star, null, tint = Mui.Star, modifier = Modifier.fillMaxSize())
        }
        if (s.showGuideCatchupBadge && (ch.catchup != null || !s.showChannelNames)) Box(Modifier.padding(start = 6.dp).size(16.dp)) {
            if (ch.catchup != null) androidx.compose.material3.Icon(
                Icons.Filled.History,
                stringResource(R.string.iptv_guide_catch_up),
                tint = if (rowSel) Mui.Text else Mui.Dim,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (s.showQualityBadges && numberBadge == null) {
            if (!s.showChannelNames) {
                Box(Modifier.padding(start = 6.dp).width(QUALITY_SLOT), contentAlignment = Alignment.CenterStart) {
                    if (quality != null) MuiQualityBadge(quality, rowSel)
                }
            } else if (quality != null) {
                MuiQualityBadge(quality, rowSel, Modifier.padding(start = 6.dp))
            }
        }
    }
}

/**
 * The channel column's width when names show. A bigger Interface size lays the guide out on fewer
 * design dp while the text keeps its design size, so the column takes a bigger share there, or names
 * are cut to a few letters.
 */
internal fun guideNameColumnWidth(width: Dp, detailed: Boolean, sizeFactor: Float): Dp {
    val grow = sizeFactor.coerceAtLeast(1f)
    return if (detailed) (width * (0.34f * grow).coerceAtMost(0.40f)).coerceIn(230.dp, 420.dp)
    else (width * (0.26f * grow)).coerceIn(190.dp, 330.dp)
}

/** Names wrap to a second line when the setting says so, and always at a bigger Interface size. */
internal fun guideNamesOnTwoLines(s: com.nuvio.tv.livetv.model.LiveTvSettings, sizeFactor: Float): Boolean =
    s.twoLineChannelNames || sizeFactor > 1f

// Reserve the same enabled slots for every channel so the programme grid stays aligned.
internal fun guideWidthWithoutNames(s: com.nuvio.tv.livetv.model.LiveTvSettings): Dp =
    (30.dp + // cell padding
        (if (s.showChannelNumbers) 56.dp else 0.dp) +
        (if (s.showChannelLogos) LOGO_ONLY_H * LOGO_ONLY_WIDE else 0.dp) +
        (if (s.showGuideFavoriteBadge) 22.dp else 0.dp) +
        (if (s.showGuideCatchupBadge) 22.dp else 0.dp) +
        (if (s.showQualityBadges) QUALITY_SLOT + 6.dp else 0.dp)).coerceAtLeast(90.dp)

/** Logo size in the guide's channel column when channel names are off (height, and width as a multiple of it). */
private val LOGO_ONLY_H = 46.dp
private const val LOGO_ONLY_WIDE = 2f

/** The quality badge's fixed spot at the end of a channel's name cell (fits FHD / UHD), so badges line up. */
private val QUALITY_SLOT = 46.dp

/** A channel's quality badge in the guide: the quality it last played at, else what its name or group announces. */
@Composable
private fun guideQuality(ch: LiveChannel, played: Map<String, String>, on: Boolean): String? {
    if (!on) return null
    val guessed = remember(ch.key, ch.name, ch.group) { com.nuvio.tv.livetv.model.QualityGuess.of(ch.name, ch.group) }
    return played[ch.key] ?: played[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)] ?: guessed
}

// Modern Guide rendering window contributed by ghbarker (2026) for Nuvio + IPTV.
/** Round out to slots and prepare one extra slot each side before the next horizontal step. */
internal fun guideRenderWindow(start: Long, offset: Int, width: Int, pixelsPerMinute: Float): LongRange? {
    if (width <= 0 || pixelsPerMinute <= 0f) return null
    val slot = 30.0 * pixelsPerMinute
    val left = kotlin.math.floor(offset / slot).toLong() - 1
    val right = kotlin.math.ceil((offset.toDouble() + width) / slot).toLong() + 1
    return (start + left * HALF_HOUR)..(start + right * HALF_HOUR)
}

/** Keep a small band of titles ready while moving back. Focus still moves one show at a time. */
internal fun archiveRenderWindow(
    start: Long, offset: Int, width: Int, pixelsPerMinute: Float,
    initialWidth: Int = 0,
): LongRange? {
    // A replacement ScrollState has no viewport until layout. Use the measured
    // grid width for that frame so we don't build every title and immediately drop it.
    val viewport = if (width > 0) width else initialWidth
    if (viewport <= 0 || pixelsPerMinute <= 0f) return null
    val slot = 30.0 * pixelsPerMinute
    // A half-hour start is rounded down to whole pixels by slotScrollPx.
    // Snap back to the nearest slot before grouping, so moving the page
    // under the same selection cannot put it in a different band.
    val nearest = kotlin.math.round(offset / slot).toLong()
    val band = nearest / 4 * 4
    val visible = kotlin.math.ceil(viewport / slot).toLong()
    return (start + (band - 1) * HALF_HOUR)..(start + (band + 4 + visible) * HALF_HOUR)
}

// Give a tap time to open groups before preparing the archive. Never pace navigation with this delay.
private const val ARCHIVE_PREFETCH_DELAY_MS = 250L
/** The longest the group list gets to take the highlight as it opens, before it is put away again. */
private const val GROUPS_OPEN_LIMIT_MS = 3_000L

/** A shared page can extend much further back for a neighbouring channel than for this one. */
internal fun guideHistoryStart(now: Long, catchupDays: Int?, keptHours: Int): Long {
    if (catchupDays == null) return now
    val hours = minOf(catchupDays.coerceIn(1, 14) * 24, keptHours.coerceAtLeast(1))
    return guideSlot(now - hours * 3_600_000L)
}

internal fun guideRowShows(shows: List<EpgProgram>, start: Long, end: Long) =
    if (start >= end) emptyList() else shows.filter { it.stopMs > start && it.startMs < end }

private const val HOUR_STEP = 60 * 60_000L

/** The page to show [width] of time from [target] on: the next or the one before when it runs past [page]. */
internal fun guidePanPage(page: GuideTimeline, target: Long, width: Long, earliest: Long): GuideTimeline = when {
    target + width > page.end -> page.later(page.end)
    target < page.start -> page.earlier(earliest)
    else -> page
}

/** A shorter hole in the listings is drawn but the highlight passes over it. */
private const val GUIDE_GAP_CELL_MS = 10 * 60_000L
private const val GUIDE_GAP_ID = "gap:"

internal val EpgProgram.isGuideGap: Boolean get() = providerProgramId?.startsWith(GUIDE_GAP_ID) == true

private fun guideCellId(p: EpgProgram?): String = when {
    p == null -> "-1"
    p.isGuideGap -> p.providerProgramId.orEmpty()
    else -> p.startMs.toString()
}

/**
 * The stretches with nothing listed, as cells the highlight can stand on. They are cut where the guide draws them:
 * from [windowStart] to [end], between the shows of the row that starts at [start]. A row with no shows at all has
 * none (one cell covers it). Each is named after the show before it, so it stays the same cell when the page moves.
 */
internal fun guideGapCells(listings: List<EpgProgram>, start: Long, windowStart: Long, end: Long): List<EpgProgram> {
    val shows = guideRowShows(listings, start, end).sortedBy { it.startMs }
    if (shows.isEmpty()) return emptyList()
    val gaps = ArrayList<EpgProgram>()
    var cursor = windowStart
    fun gap(to: Long) {
        if (to - cursor < GUIDE_GAP_CELL_MS || to <= start) return
        val after = listings.filter { it.stopMs <= to }.maxOfOrNull { it.stopMs }
        gaps += EpgProgram(cursor, to, "", providerProgramId = GUIDE_GAP_ID + (after ?: "first"))
    }
    for (p in shows) {
        gap(p.startMs)
        cursor = maxOf(cursor, p.stopMs)
    }
    gap(end)
    return gaps
}

/**
 * Waits, at most 2 s, for the show a step is heading to while its page is read. Once the page has been read there is
 * nothing more to wait for, so a channel with nothing listed further on does not hold the remote up on every page.
 */
internal suspend fun awaitGuideStep(programs: Flow<*>, pageRead: Flow<Boolean>, hasShow: () -> Boolean) {
    kotlinx.coroutines.withTimeoutOrNull(2_000) {
        combine(programs, pageRead) { _, read -> read }.first { hasShow() || it }
        // The listings reach [programs] a moment after the read ends.
        if (!hasShow()) kotlinx.coroutines.withTimeoutOrNull(250) { programs.first { hasShow() } }
    }
}

private data class GuidePageStep(val channel: String, val start: Long, val forward: Boolean, val jump: Boolean) {
    fun matches(key: Key): Boolean = if (forward) key == Key.DirectionRight || key == Key.MediaFastForward
        else key == Key.DirectionLeft || key == Key.MediaRewind
}

/** A media key aims two hours away. If that is still the same show or a gap, step one cell. */
internal fun adjacentGuideShow(
    shows: List<EpgProgram>, at: Long, forward: Boolean, start: Long, end: Long, jump: Boolean = false,
): EpgProgram? {
    if (start >= end || (!forward && at <= start)) return null
    val seek = maxOf(start, guideJumpTime(at, forward))
    var nearest: EpgProgram? = null
    for (p in shows) {
        if (p.stopMs <= start || p.startMs >= end) continue
        val inDirection = if (forward) p.startMs > at else p.startMs < at
        if (!inDirection) continue
        if (jump && p.isLive(seek)) return p
        if (forward) {
            if (nearest == null || p.startMs < nearest.startMs) nearest = p
        } else if (nearest == null || p.startMs > nearest.startMs) nearest = p
    }
    return nearest
}

/**
 * Many remotes send no repeats while a button is held. When the key comes back up without one, how long it was down
 * tells a hold from a tap (the same half second as holding Back).
 */
internal fun guideKeyWasHeld(downTime: Long, eventTime: Long): Boolean = eventTime - downTime >= 500L

/** A tap at live opens groups. Once in catch-up, taps and repeats both step one show. */
internal fun canStepLeft(show: EpgProgram?, now: Long, catchup: Boolean, held: Boolean): Boolean =
    (show != null && show.startMs > now) || (catchup && (held || (show != null && show.stopMs <= now)))

// Modern Guide title pacing contributed by ghbarker (2026) for Nuvio + IPTV.
/** A single press or reversal updates the panel in the same frame as the cursor. */
internal class GuideTitlePace {
    private companion object {
        const val RAPID_TAP_MS = 170L
    }

    private var direction = -1
    private var lastDown = 0L
    private var holding = false
    var waitMs by androidx.compose.runtime.mutableLongStateOf(0L)
        private set

    fun press(code: Int, at: Long, repeat: Boolean) {
        // A real hold ends on key-up. Allow for slow remotes, but
        // also settle if focus stops at the edge or the remote loses key-up.
        waitMs = when {
            repeat -> 375L
            code == direction && !holding && at - lastDown in 0L..RAPID_TAP_MS -> RAPID_TAP_MS
            else -> 0L
        }
        direction = code
        lastDown = at
        holding = repeat
    }

    fun release(code: Int) {
        if (holding && code == direction) reset()
    }

    fun reset() {
        direction = -1
        holding = false
        waitMs = 0L
    }
}

/** Holding Left from the show on now: the time between steps (about four a second, the classic guide's pace). */
private const val HELD_LEFT_FROM_LIVE_STEP_MS = 250L

/** Paces a Left hold that started on the show on now. Other holds take every repeat. */
internal class GuideLeftRepeats {
    private var paced = false
    private var lastAccepted = -HELD_LEFT_FROM_LIVE_STEP_MS

    fun start(fromLive: Boolean) {
        paced = fromLive
        lastAccepted = -HELD_LEFT_FROM_LIVE_STEP_MS
    }

    /** A slow frame can deliver two well-spaced repeats together. Pace the input, not its dispatch. */
    fun accept(eventTime: Long): Boolean {
        if (!paced) return true
        if (eventTime - lastAccepted < HELD_LEFT_FROM_LIVE_STEP_MS) return false
        lastAccepted = eventTime
        return true
    }
}

/** How far the first time on the ruler may reach left into the channel column (about half a time's width). */
private val RULER_SPILL = 40.dp

/** Main-thread only. Use the requested row until focus has caught up with the remote. */
internal class GuideRowSteps {
    private var targetRow = 0
    val pending: Int? get() = targetRow.takeIf { job?.isActive == true }
    private var job: Job? = null

    fun move(from: Int, to: Int, scope: kotlinx.coroutines.CoroutineScope, focus: suspend (Int) -> Unit) {
        targetRow = to
        if (job?.isActive == true) return
        job = scope.launch {
            var shown = from
            do {
                // Use the latest destination, including reversals. Never replace a whole screen
                // of cells in one frame just because the remote sent a burst of keys.
                val step = withFrameNanos {
                    (targetRow - shown).coerceIn(-GUIDE_STEP_ROWS, GUIDE_STEP_ROWS)
                }
                shown += step
                focus(shown)
            } while (targetRow != shown)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

/**
 * The date the guide's page for "today" was opened on. When midnight passes, that page stays as it is (it already runs
 * on into the next day), with the highlight and the times where they are. The new date is taken over the next time the
 * page starts again anyway: another group, another day, or Back to what's on now.
 */
internal class GuideToday(opened: LocalDate, private var group: String) {
    private var date by mutableStateOf(opened)

    fun on(calendar: LocalDate, picked: LocalDate?, groupId: String): LocalDate {
        val restarts = groupId != group || (picked != null && picked != calendar)
        group = groupId
        if (restarts && date != calendar) date = calendar
        return date
    }

    fun follow(calendar: LocalDate) { date = calendar }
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

/**
 * The channel list moves like the classic guide's: not at all while the row you move to is wholly on screen,
 * otherwise straight away (no glide), just far enough to show it. No centring. (Up / Down move it by whole rows: showRow.)
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
private fun GuideRowScroll(content: @Composable () -> Unit) {
    val spec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
                get() = androidx.compose.animation.core.snap()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val end = offset + size
                return when {
                    offset >= -1f && end <= containerSize + 1f -> 0f
                    offset < 0f -> offset
                    else -> end - containerSize
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content,
    )
}

/**
 * Rows move sideways the way the classic guide's time window did: in whole half hours, and only when the show you
 * move to is past the edge. A show already under way stays cut at the left edge (the guide stays hugged to the
 * left instead of sliding back to the show's start); moving Right shifts the times only once a show starts in the
 * last quarter hour on screen; moving Left shifts them back only once the show is wholly off the left edge.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
private fun GuideEdgeScroll(slotPx: Float, content: @Composable () -> Unit) {
    val slot by androidx.compose.runtime.rememberUpdatedState(slotPx)
    val spec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
                get() = androidx.compose.animation.core.snap()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val step = slot.coerceAtLeast(1f)
                val end = offset + size
                return when {
                    // Wholly off the left edge: back by whole half hours until its end is on screen.
                    end <= 0f -> -step * (kotlin.math.floor(-end / step) + 1f)
                    // Starts in the last quarter hour on screen (or past it): on by whole half hours.
                    offset >= containerSize - step / 2f ->
                        step * (kotlin.math.floor((offset - (containerSize - step / 2f)) / step) + 1f)
                    else -> 0f
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content,
    )
}

// The grid scrolls the full programme, including its focus bounds and progress line.
// Lay out all labels together in just the part remaining on screen. Reading scroll
// in measure avoids recomposing the row on every pixel of horizontal movement.
private fun Modifier.guideVisibleContent(x: Dp, scrollPx: () -> Int): Modifier =
    layout { measurable, constraints ->
        val hidden = (scrollPx() - x.roundToPx() - GUIDE_ROW_INSET.roundToPx()).coerceIn(0, constraints.maxWidth)
        val visible = constraints.maxWidth - hidden
        // Keep normal spacing on wide cells, but give compact cells the text area first.
        val inset = minOf(16.dp.roundToPx(), visible / 6, maxOf(4.dp.roundToPx(), (visible - 108.dp.roundToPx()) / 2))
        val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = visible - 2 * inset))
        layout(constraints.maxWidth, child.height) { child.placeRelative(hidden + inset, 0) }
    }

// A badge must not displace the programme title in a narrow remainder.
private fun Modifier.guideTitleAccessory(): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    if (constraints.maxWidth - child.width < 72.dp.roundToPx()) layout(0, 0) {}
    else layout(child.width, child.height) { child.placeRelative(0, 0) }
}

/** A small LIVE / NEW tag after a show's title. */
@Composable
internal fun GuideTitleTag(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.padding(start = 8.dp).clip(RoundedCornerShape(5.dp)).background(color.copy(alpha = 0.18f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        MuiText(text, size = 11, weight = FontWeight.Black, color = color, maxLines = 1)
    }
}

/** Nothing is listed for this stretch of a channel's row: a dimmed block (it cannot take the highlight). */
@Composable
private fun GuideGap(x: androidx.compose.ui.unit.Dp, w: androidx.compose.ui.unit.Dp, text: String) {
    if (w <= 8.dp) return
    Box(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(GUIDE_ROW_INSET)
            .clip(GUIDE_TILE_SHAPE).background(Mui.Sheer.copy(alpha = 0.5f)).padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (w > 90.dp) MuiText(text, size = 15, color = Mui.Dim.copy(alpha = 0.7f), maxLines = 1)
    }
}

/** A [GuideGap] the highlight can stand on. */
@Composable
private fun GuideGapCell(
    x: androidx.compose.ui.unit.Dp,
    w: androidx.compose.ui.unit.Dp,
    text: String,
    render: Boolean,
    requester: FocusRequester,
    scrollPx: () -> Int,
    onFocus: () -> Unit,
    onOk: () -> Unit,
    onLong: () -> Unit,
) {
    MuiFocusBox(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(GUIDE_ROW_INSET),
        shape = GUIDE_TILE_SHAPE,
        scale = 1f,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onClick = onOk,
        onLong = onLong,
    ) { focused ->
        if (!render && !focused) return@MuiFocusBox
        val accent = Mui.accent
        Box(
            Modifier.fillMaxSize().clip(GUIDE_TILE_SHAPE)
                .background(if (focused) Mui.Focus else Mui.Sheer.copy(alpha = 0.5f))
                .drawBehind {
                    if (focused) {
                        drawRoundRect(
                            accent, Offset(0f, size.height * 0.2f), Size(4.dp.toPx(), size.height * 0.6f),
                            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                }
                // The words stay on screen when the stretch starts off the left edge.
                .guideVisibleContent(x, scrollPx),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (w > 90.dp || focused) MuiText(text, size = 15, color = if (focused) Mui.Text else Mui.Dim.copy(alpha = 0.7f), maxLines = 1)
        }
    }
}

@Composable
internal fun GuideCell(
    x: androidx.compose.ui.unit.Dp,
    w: androidx.compose.ui.unit.Dp,
    title: String,
    live: Boolean,
    past: Boolean,
    progress: Float,
    /** A past show catch-up can still play: a small replay mark before its title. */
    replay: Boolean = false,
    /** The title marks the show as live / new (shown as tags after the title, as in the classic guide). */
    liveTag: Boolean = false,
    newTag: Boolean = false,
    /** Allow a second title line when there is no time or schedule label under it. */
    twoLineTitle: Boolean = false,
    /** The show's start and end under its title (Settings › Live TV › Show program times). */
    times: String? = null,
    render: Boolean = true,
    requester: FocusRequester?,
    scrollPx: () -> Int,
    moving: () -> Boolean = { false },
    onFocus: () -> Unit,
    onOk: () -> Unit,
    onLong: () -> Unit,
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    MuiFocusBox(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(GUIDE_ROW_INSET),
        shape = GUIDE_TILE_SHAPE,
        scale = 1f,
        requester = requester,
        onFocusChange = { focused ->
            onFocusChange?.invoke(focused)
            if (focused) onFocus()
        },
        onClick = onOk,
        onLong = onLong,
    ) { focused ->
        // The outer focusable box keeps its exact width and position, including during fast-forward.
        if (!render && !focused) return@MuiFocusBox
        val accent = Mui.accent
        val fill = if (focused) Mui.Focus else if (live) accent.copy(alpha = 0.14f) else Mui.Sheer
        // Only the highlight and progress bars touch the edge. A rounded background
        // avoids a clipping layer for every other cell. Text is inset by 16 dp.
        val shape = GUIDE_TILE_SHAPE
        val surface = if (focused || (live && progress > 0f)) {
            Modifier.clip(shape).background(fill)
        } else {
            Modifier.background(fill, shape)
        }
        Box(
            Modifier.fillMaxSize().then(surface)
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
                .guideVisibleContent(x, scrollPx),
            contentAlignment = Alignment.CenterStart,
        ) {
            // Marquee starts after 1.2 s. Only the focused cell needs to observe
            // the hold so we can start it once, when the user stops moving.
            val marquee = focused && !moving()
            // Tight rows without show times: only a show with a line under its title is drawn smaller.
            val tight = LocalGuideTightRows.current
            val lineScale = if (tight != null && times != null) (tight.underTitleScale / tight.textScale).coerceAtMost(1f) else 1f
            val textDensity = LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDensity provides if (lineScale == 1f) textDensity
                else androidx.compose.ui.unit.Density(textDensity.density, textDensity.fontScale * lineScale),
            ) {
            Column(verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
            if (replay) {
                androidx.compose.material3.Icon(
                    Icons.Filled.Replay, null, tint = if (focused) Mui.accent else Mui.Dim,
                    modifier = Modifier.guideTitleAccessory().padding(end = 6.dp).size(16.dp),
                )
            }
            MuiText(
                title, size = 17, weight = FontWeight.SemiBold, marquee = marquee,
                maxLines = if (twoLineTitle && times == null) 2 else 1,
                color = if (past && !focused) Mui.Dim else Mui.Text,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (liveTag) GuideTitleTag(stringResource(R.string.home_hero_live), Mui.Live, Modifier.guideTitleAccessory())
            if (newTag) GuideTitleTag(stringResource(R.string.iptv_panel_new), Mui.accent, Modifier.guideTitleAccessory())
            }
            if (times != null) MuiText(times, size = 13, color = Mui.Dim, maxLines = 1, marquee = marquee)
            }
            }
        }
    }
}

/**
 * The show the highlight should be on after its row's listings were read again: [selected] itself while it is
 * still listed (or belongs to hours not shown, between [start] and [end]), the new record of a show starting when
 * it did, else the one taking its place: on at [at] (the time you were on, kept within the old show), or the
 * nearest to it. Null when the row has nothing left in these hours.
 */
internal fun guideSelectionAfterUpdate(row: List<EpgProgram>, selected: EpgProgram, at: Long, start: Long, end: Long): EpgProgram? {
    if (selected.stopMs <= start || selected.startMs >= end) return selected
    val time = at.coerceIn(selected.startMs, maxOf(selected.startMs, selected.stopMs - 1))
    // A show split in two starts when it did, but its first part may be over by the time you were on.
    row.firstOrNull { it.startMs == selected.startMs && it.stopMs > time }?.let { return it }
    val shown = row.filter { it.stopMs > start && it.startMs < end }
    return shown.firstOrNull { time >= it.startMs && time < it.stopMs }
        ?: shown.minByOrNull { if (time < it.startMs) it.startMs - time else time - it.stopMs }
}

/**
 * Short guide listings have no description in memory: a moment after a show is highlighted (no lookup for every
 * show passed while moving quickly), its description and cast are read from the stored guide; for a 24/7 channel
 * with no real listing, what the channel plays (its show's description from TMDB or your add-ons), as the classic
 * guide does.
 */
/** [show] as the guide lists it now. An update can replace it with another that starts at the same time. */
internal fun currentListing(show: EpgProgram?, shows: List<EpgProgram>): EpgProgram? =
    if (show == null) null else shows.firstOrNull { it.startMs == show.startMs } ?: show

/** The show a menu opened on [show] is about, now that its row reads [row]. */
internal fun guideMenuShow(row: List<EpgProgram>, show: EpgProgram, now: Long): EpgProgram =
    if (show in row) show else guideSelectionAfterUpdate(row, show, now, show.startMs, show.stopMs) ?: show

internal data class MuiShowInfo(val program: EpgProgram?, val description: String?, val about: String?)

@Composable
internal fun rememberMuiShowInfo(vm: LiveTvViewModel, ch: LiveChannel?, p: EpgProgram?, pauseMs: Long = 250L): MuiShowInfo =
    androidx.compose.runtime.key(ch?.key, p?.startMs, p?.title) {
        // Start with this show's cached details in the same frame as focus. A reused producer
        // would first display the previous show's details and then invalidate the panel again.
        val initial = MuiShowInfo(p, p?.descriptionText?.takeIf { it.isNotBlank() }, null)
        androidx.compose.runtime.produceState(initial, vm) {
            if (ch == null) return@produceState
            if (pauseMs > 0) delay(pauseMs)
            val full = if (p != null) runCatching { vm.details(ch.key, p) }.getOrDefault(p) else null
            val filler = com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)
            val meta = if (filler || full?.descriptionText.isNullOrBlank()) runCatching { if (filler) vm.channelAbout(ch, p?.title) else null }.getOrNull() else null
            value = MuiShowInfo(
                full,
                meta?.description?.takeIf { it.isNotBlank() } ?: full?.descriptionText?.takeIf { it.isNotBlank() },
                meta?.let { com.nuvio.tv.livetv.ui.aboutLine(it) }?.takeIf { it.isNotBlank() },
            )
        }.value
    }

/**
 * The Search box above the group list, short enough to leave a gap under the show's poster (which ends right where the
 * row of times starts). In Arabic and Hebrew the preview picture is above it and reaches down into that row, so there
 * the box is shorter still and starts below the picture.
 */
internal fun guideSearchHeight(rulerHeight: Dp, underPreview: Boolean): Dp {
    val above = if (underPreview) GUIDE_PREVIEW_DROP + SEARCH_OUTLINE else SEARCH_TOP_GAP
    return rulerHeight - SEARCH_BOTTOM_GAP - above
}

private val SEARCH_TOP_GAP = 6.dp
private val SEARCH_BOTTOM_GAP = 6.dp
// The highlight's outline reaches outside the box, and has to stay clear of the picture too.
private val SEARCH_OUTLINE = 3.dp

/**
 * How far the preview picture reaches down into the row of times. The current time's red marker is under the picture
 * whenever the guide is moved back (and always near it in Arabic and Hebrew), so the picture ends above it.
 */
internal val GUIDE_PREVIEW_DROP = 11.dp

/**
 * The guide's info panel across the top (Guide board): the show's poster (Show posters on; the channel's logo
 * when off or none is found), where and when it's on, how far in, its description and tags, and the video
 * box on the right where the channel playing keeps showing. Follows the guide display settings: the panel and
 * each of its parts on or off, the preview window, a smaller one-line top (more rows fit) and guide darkness.
 */
@Composable
private fun GuideInfoPanel(
    vm: LiveTvViewModel,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    selected: Pair<LiveChannel, EpgProgram?>?,
    now: Long,
    use24h: Boolean,
    playing: LiveChannel?,
    previewWidth: Dp,
    onPreviewRect: (androidx.compose.ui.geometry.Rect?) -> Unit,
    showSelectionHint: Boolean,
    lookupDelay: Long,
) {
    val details = settings.showProgramDetails
    val preview = settings.showPreview
    if (!preview) androidx.compose.runtime.SideEffect { onPreviewRect(null) }
    if (!details && !preview) { Spacer(Modifier.height(4.dp)); return }
    val small = settings.smallHeader
    val hid = remember(settings.guideInfoHidden) { BarPart.parse(settings.guideInfoHidden) }
    // The board's open look: no card behind the info panel (the classic look's Guide darkness doesn't apply here).
    Row(
        Modifier.fillMaxWidth().height(if (small) 104.dp else 156.dp),
        horizontalArrangement = Arrangement.spacedBy(if (small) 14.dp else 20.dp),
    ) {
        val ch = selected?.first
        val p = selected?.second
        if (details) {
            if (BarPart.POSTER !in hid) {
                val poster by androidx.compose.runtime.produceState<String?>(null, ch?.key, p?.startMs to p?.title, settings.showPosters, vm.matchFixes.collectAsState().value) {
                    value = null
                    if (ch == null || !settings.showPosters) return@produceState
                    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)) {
                        delay(lookupDelay); com.nuvio.tv.RemoteMotion.awaitIdle(); value = vm.channelPoster(ch, p); return@produceState
                    }
                    if (p == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) return@produceState
                    delay(lookupDelay)
                    // Your poster service's poster; the guide's own image only if it has none (never for a game: its card
                    // or the channel's logo stands there).
                    value = vm.posterFor(p.title, p, ch) ?: p.icon?.takeIf { it.isNotBlank() && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(ch, p) }
                }
                // A game: its card in the design picked in Sports settings, in the poster's place.
                val game = if (!settings.showPosters) null
                else com.nuvio.tv.livetv.home.rememberGameOn(ch?.key, p) { shown -> if (ch != null) vm.details(ch.key, shown) else shown }
                // ---- poster (2:3), or the channel's logo
                Box(
                    Modifier.fillMaxHeight().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(Mui.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    val shown = poster
                    if (game != null) com.nuvio.tv.livetv.home.GamePosterCard(game, Modifier.fillMaxSize(), aired = p != null && p.stopMs <= now)
                    else if (!shown.isNullOrBlank()) {
                        com.nuvio.tv.livetv.ui.LivePosterImage(shown, Modifier.fillMaxSize()) {
                            if (ch != null) MuiLogo(ch.logo, if (small) 40.dp else 54.dp, name = ch.name)
                        }
                    } else if (ch != null) MuiLogo(ch.logo, if (small) 40.dp else 54.dp, name = ch.name)
                }
            }
            // ---- what's on
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (small) 3.dp else 5.dp)) {
                if (ch == null) {
                    if (showSelectionHint) {
                        MuiText(stringResource(R.string.mui_move_over_a_show_to_see_it_here), size = 17, color = Mui.Dim)
                    }
                    return@Column
                }
                val infoDays = com.nuvio.tv.livetv.ui.rememberGuideDayLabels()
                val info = rememberMuiShowInfo(vm, ch, p, pauseMs = lookupDelay)
                val full = info.program ?: p
                val fromName = p?.channelNameSchedule != null
                val live = p != null && !fromName && p.isLive(now)
                val whenText = when {
                    p == null || fromName -> null
                    live -> stringResource(R.string.mpb_on_now)
                    p.stopMs <= now -> dayOrWord(p.startMs, now, stringResource(R.string.mpb_earlier))
                    else -> dayOrWord(p.startMs, now, stringResource(R.string.mpb_later))
                }
                val playlistNames by vm.playlistNames.collectAsState()
                val playlist = if (settings.showPlaylistInInfo) playlistNames[ch.sourceId] else null
                if (!small && GuideInfoPart.CHANNEL !in hid) {
                    val label = buildList {
                        if (settings.showChannelNumbers) add("${ch.number}")
                        add(ch.name)
                        if (whenText != null) add(whenText)
                        if (playlist != null) add(playlist)
                    }.joinToString(" · ")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (settings.showChannelLogos) { MuiLogo(ch.logo, 22.dp, name = ch.name); Spacer(Modifier.width(8.dp)) }
                        MuiText(label.uppercase(), size = 13, weight = FontWeight.Bold, color = Mui.Dim)
                    }
                }
                val marks = p?.let { com.nuvio.tv.livetv.ui.titleMarks(it.title) }
                val liveText = stringResource(R.string.home_hero_live)
                val newText = stringResource(R.string.iptv_panel_new)
                val catchupText = stringResource(R.string.iptv_guide_catch_up).uppercase()
                val tags = if (small || GuideInfoPart.TAGS in hid) emptyList() else listOfNotNull(
                    // The title's own LIVE / NEW marks, as tags (as in the classic guide).
                    (liveText to Mui.Live).takeIf { marks?.live == true && p != null && p.stopMs > now },
                    (newText to Mui.accent).takeIf { marks?.isNew == true },
                    (catchupText to Mui.Text).takeIf { ch.catchup != null },
                    full?.category?.takeIf { it.isNotBlank() && GuideInfoPart.CATEGORY !in hid }?.uppercase()?.let { it to Mui.Text },
                )
                @Composable
                fun TagChips() {
                    tags.forEach { (t, c) ->
                        Box(Modifier.clip(RoundedCornerShape(5.dp)).background(if (c == Mui.Text) Mui.Raised else c.copy(alpha = 0.18f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                            MuiText(t, size = 11, weight = FontWeight.Bold, color = c)
                        }
                    }
                }
                // The tags sit beside the title (not on a line of their own), leaving the description another line.
                if (GuideInfoPart.TITLE !in hid) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MuiText(p?.let { com.nuvio.tv.livetv.ui.titleMarks(if (ch.key in vm.guidePresentation.value.eventLabels || com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) in vm.guidePresentation.value.eventLabels) it.preferredEnglishEventTitle() ?: it.title else it.title).title } ?: ch.name, size = if (small) 21 else 26, weight = FontWeight.Bold, strong = true, modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp))
                    TagChips()
                } else if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { TagChips() }
                if (p != null) {
                    val left = if (live && GuideInfoPart.LEFT !in hid) stringResource(R.string.mpb_min_left, ((p.stopMs - now) / 60_000L).coerceAtLeast(0).toInt()) else null
                    val meta = listOfNotNull(
                        full?.episode?.takeIf { it.isNotBlank() && settings.showEpisodeNumbers },
                        // Another day's show says which day ("Tue 8:00 PM – 9:00 PM"), as in the classic guide.
                        "${infoDays.dayClock(p.startMs, now, use24h)} – ${formatClock(p.stopMs, use24h)}".takeIf { GuideInfoPart.TIME !in hid },
                        left,
                        // Only here when it isn't already a tag beside the title.
                        full?.category?.takeIf { it.isNotBlank() && GuideInfoPart.CATEGORY !in hid && (small || GuideInfoPart.TAGS in hid) },
                        // The small top has no channel line: the channel (and playlist) go here.
                        ch.name.takeIf { small && GuideInfoPart.CHANNEL !in hid },
                        playlist.takeIf { small && GuideInfoPart.CHANNEL !in hid },
                        info.about,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) MuiText(meta, size = if (small) 14 else 15, color = Mui.Text.copy(alpha = 0.82f))
                    if (live && GuideInfoPart.PROGRESS !in hid) MuiProgress(p.progress(now), Modifier.width(300.dp).padding(top = 2.dp), height = 4.dp)
                }
                // The description last, in as many lines as the room left holds (the small top included, as in the classic
                // guide). Measured last, so the lines above it never push it out of sight.
                // A 24/7 channel with nothing listed has no show, but its show's description (found by the channel's name) still goes here.
                if (p == null && GuideInfoPart.DESCRIPTION !in hid) info.about?.takeIf { it.isNotBlank() }?.let { MuiText(it, size = if (small) 14 else 15, color = Mui.Text.copy(alpha = 0.82f)) }
                if ((p != null || com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(ch)) && GuideInfoPart.DESCRIPTION !in hid) info.description?.let { d ->
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val textSize = if (small) 13 else 14
                        // The classic guide's slow reading scroll: a line is 1.3 times the text size, and the text
                        // fills the room, then slowly scrolls through the rest.
                        val lineH = with(LocalDensity.current) { (textSize * 1.3f).sp.toDp() }
                        val lines = (maxHeight / lineH).toInt()
                        if (lines >= 1) com.nuvio.tv.livetv.ui.ScrollingDescription(d, color = Mui.Dim, size = textSize.sp, maxLines = lines)
                    }
                }
            }
        } else Spacer(Modifier.weight(1f))
        // ---- the video box (16:9): the screen draws the playing channel's picture here
        if (preview) Box(
            // Use the space reserved at the end of the toolbar above. Keep the bottom
            // on the info panel baseline so the timeline never loses a channel row.
            Modifier.width(previewWidth).fillMaxHeight().wrapContentHeight(Alignment.Bottom, unbounded = true)
                .offset(y = GUIDE_PREVIEW_DROP)
                .aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)
                .onGloballyPositioned { onPreviewRect(it.boundsInWindow()) }
        ) {
            if (playing != null && !small) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    MuiText("${playing.number} ${playing.name} · " + stringResource(R.string.mpb_playing), size = 12, weight = FontWeight.SemiBold)
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

/**
 * The guide's group list, working like the classic guide's group column: it sits on the left, beside the times and
 * the channel rows, and its tiles are the same height and shape as the guide's rows so the two lists read as one.
 *   Up / Down: one group at a time (the guide shows each group as you pass it). Up from the first group: Search.
 *   Left from a group further down: up to Search; Left on Search: Nuvio's menu.
 *   OK: show that group from its first channel and put the list away. Right: put the list away.
 *   Hold OK on a group: its menu. OK on a playlist heading: fold or unfold it.
 */
@Composable
private fun GuideGroupColumn(
    width: androidx.compose.ui.unit.Dp,
    rulerHeight: androidx.compose.ui.unit.Dp,
    rows: List<MuiGroupEntry>,
    groups: List<com.nuvio.tv.livetv.model.ChannelGroup>,
    selectedId: String,
    collapsed: Set<String>,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    tight: GuideTightRows?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    selectedReq: FocusRequester,
    searchReq: FocusRequester,
    onPreviewGroup: (ChannelGroup) -> Unit,
    onPick: (com.nuvio.tv.livetv.model.ChannelGroup) -> Unit,
    onGroupMenu: (com.nuvio.tv.livetv.model.ChannelGroup) -> Unit,
    onToggleHeading: (String) -> Unit,
    onPlaylistMenu: (String) -> Unit = {},
    onSearch: () -> Unit,
    onRight: () -> Unit,
    onFocusChange: (Boolean) -> Unit = {},
    searchHeight: Dp = 34.dp,
) {
    val scope = rememberCoroutineScope()
    var searchFocused by remember { mutableStateOf(false) }
    val categoryFocus = remember(listState, scope) { MuiCategoryFocus(listState, scope) }
    val at = muiSelectedIndex(rows, selectedId, groups)
    val towardList = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    val towardEdge = if (towardList == Key.DirectionRight) Key.DirectionLeft else Key.DirectionRight
    Column(
        Modifier.width(width).fillMaxHeight().padding(end = 10.dp).onFocusChanged { onFocusChange(it.hasFocus) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key == towardList
                when {
                    e.key == towardList -> { onRight(); true }
                    e.key == Key.DirectionUp && !searchFocused -> {
                        categoryFocus.up(rows) { runCatching { searchReq.requestFocus() }.getOrDefault(false) }
                    }
                    // From a group further down: back up to Search. On Search itself Left goes on to Nuvio's menu.
                    e.key == towardEdge && !searchFocused -> {
                        scope.launch {
                            runCatching { listState.scrollToItem(0) }
                            withFrameNanos { }
                            runCatching { searchReq.requestFocus() }
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        // Search, level with the times (as in the classic guide).
        Box(Modifier.fillMaxWidth().height(rulerHeight), contentAlignment = Alignment.BottomStart) {
            MuiFocusBox(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).height(searchHeight),
                shape = RoundedCornerShape(14.dp), scale = 1f, requester = searchReq,
                onFocusChange = { searchFocused = it }, onClick = onSearch,
            ) { focused ->
                Row(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(if (focused) Mui.Focus else Mui.Sheer).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Icon(Icons.Filled.Search, null, tint = if (focused) Mui.Text else Mui.Dim, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    MuiText(stringResource(R.string.mui_search), size = 16, weight = FontWeight.SemiBold, color = if (focused) Mui.Text else Mui.Dim)
                }
            }
        }
        // Rows the same height as the guide's, kept in the middle the same way, so the two lists line up.
        Box(Modifier.weight(1f).fillMaxWidth().guideEdgeFade(listState, right = false)) {
            GuideRowText(tight) { MuiCenterScroll {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(rows.size, key = { rows[it].key }) { i ->
                        val e = rows[i]
                        val requester = if (i == at) selectedReq else remember(e.key) { FocusRequester() }
                        val trackFocus = categoryFocus.attach(e.key, requester)
                        val h = e.heading
                        if (h != null) {
                            GuidePlaylistHeading(
                                e, folded = h in collapsed,
                                holdsSelected = groups.any { it.id == selectedId && it.section == h },
                                requester = requester, modifier = trackFocus,
                                onOk = { onToggleHeading(h) },
                                onLong = { onPlaylistMenu(h) },
                            )
                        } else e.group?.let { g ->
                            GuideGroupTile(
                                g, selected = g.id == selectedId, requester = requester, modifier = trackFocus,
                                showCount = settings.showGroupCounts, showIcon = settings.groupIcons,
                                onPreview = { onPreviewGroup(g) }, onOk = { onPick(g) },
                                onLong = { if (g.id != com.nuvio.tv.livetv.model.ChannelGroup.SEARCH) onGroupMenu(g) },
                            )
                        }
                    }
                }
            } }
        }
    }
}

/** Passing an empty group on the way to Guide tools must not replace the current lineup. */
internal fun ChannelGroup.canPreviewInGuide(selected: Boolean): Boolean =
    !selected && count > 0 && !locked && id != ChannelGroup.SEARCH

/** One group in the guide's group list: the guide row's height and its cells' rounded shape. */
@Composable
private fun GuideGroupTile(
    g: com.nuvio.tv.livetv.model.ChannelGroup,
    selected: Boolean,
    requester: FocusRequester?,
    showCount: Boolean,
    showIcon: Boolean,
    onPreview: () -> Unit,
    onOk: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MuiFocusBox(
        modifier.fillMaxWidth().height(LocalGuideTightRows.current?.row ?: ROW_H).padding(vertical = GUIDE_ROW_INSET, horizontal = 2.dp),
        shape = GUIDE_TILE_SHAPE, scale = 1f, requester = requester,
        onClick = onOk, onLong = onLong,
    ) { focused ->
        // Leaving the row for Search, the toolbar or a different group cancels the delay.
        if (focused && g.canPreviewInGuide(selected)) {
            LaunchedEffect(g.id) {
                delay(350)
                onPreview()
            }
        }
        val accent = Mui.accent
        val lit = focused || selected
        Row(
            Modifier.fillMaxSize().clip(GUIDE_TILE_SHAPE)
                // Like the guide's cells: the highlight is the lighter fill with an accent bar; the group on screen
                // is tinted with the accent (theme colour = picked).
                .background(if (focused) Mui.Focus else if (selected) accent.copy(alpha = 0.14f) else Mui.Sheer)
                .drawBehind {
                    if (focused) {
                        drawRoundRect(
                            accent, Offset(0f, size.height * 0.2f), Size(4.dp.toPx(), size.height * 0.6f),
                            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    val tint = if (lit) Mui.Text else Mui.Dim
                    when (g.id) {
                        com.nuvio.tv.livetv.model.ChannelGroup.FAVORITES ->
                            androidx.compose.material3.Icon(Icons.Filled.Star, null, tint = Mui.Star, modifier = Modifier.size(22.dp))
                        com.nuvio.tv.livetv.model.ChannelGroup.RECENT ->
                            androidx.compose.material3.Icon(Icons.Filled.History, null, tint = tint, modifier = Modifier.size(22.dp))
                        com.nuvio.tv.livetv.model.ChannelGroup.ALL ->
                            androidx.compose.material3.Icon(Icons.Filled.GridView, null, tint = tint, modifier = Modifier.size(20.dp))
                        else -> {
                            val flag = remember(g.title) { com.nuvio.tv.livetv.modern.ModernPrefs.flags && MuiFlags.detect(g.title) != null }
                            if (flag) MuiFlagFor(g.title, 24.dp)
                            else androidx.compose.material3.Icon(categoryIcon(g.title), null, tint = tint, modifier = Modifier.size(21.dp))
                        }
                    }
                }
                Spacer(Modifier.width(15.dp))
            }
            MuiText(
                if (g.id == com.nuvio.tv.livetv.model.ChannelGroup.RECENT) stringResource(R.string.mui_recents) else g.title,
                size = 17, weight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (lit) Mui.Text else Mui.Dim, modifier = Modifier.weight(1f),
            )
            if (g.locked) androidx.compose.material3.Icon(Icons.Filled.Lock, null, tint = Mui.Dim, modifier = Modifier.padding(end = 6.dp).size(15.dp))
            if (showCount) MuiText("${g.count}", size = 16, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
    }
}

/** A playlist's heading in the guide's group list: same height and shape as a group, ▾ / ▸ folds it with OK. */
@Composable
private fun GuidePlaylistHeading(
    e: MuiGroupEntry,
    folded: Boolean,
    holdsSelected: Boolean,
    requester: FocusRequester?,
    onOk: () -> Unit,
    onLong: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    MuiFocusBox(
        modifier.fillMaxWidth().height(LocalGuideTightRows.current?.row ?: ROW_H).padding(vertical = GUIDE_ROW_INSET, horizontal = 2.dp),
        shape = GUIDE_TILE_SHAPE, scale = 1f, requester = requester, onClick = onOk, onLong = onLong,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().clip(GUIDE_TILE_SHAPE).background(if (focused) Mui.Focus else Color.Transparent).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(
                if (folded) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown, null,
                tint = if (focused) Mui.Text else Mui.accent, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            MuiText(e.headingName.uppercase(), size = 14, weight = FontWeight.Bold, color = if (focused) Mui.Text else Mui.accent, modifier = Modifier.weight(1f))
            // Folded with the group you are in inside it: a dot instead of the count, so you can tell where it went.
            MuiText(if (folded && holdsSelected) "•" else "${e.headingCount}", size = 14, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
    }
}

/**
 * The day over the channel list. Never cut short with "…": the longest wording that fits is used — the full
 * wording ("Today", "Yesterday", "Tomorrow", or "Wed, Dec 16"), then the date without its day name ("Dec 16"), then
 * the day name over the date on two lines, and only then slightly smaller text (very narrow lists).
 */
@Composable
private fun GuideDayHeading(labels: com.nuvio.tv.livetv.ui.GuideDayLabels, dayStartMs: Long, now: Long, modifier: Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.BottomStart) {
        val roomPx = constraints.maxWidth
        val roomHPx = constraints.maxHeight
        fun style(size: Int) = androidx.compose.ui.text.TextStyle(
            fontSize = size.sp, fontWeight = FontWeight.Bold, fontFamily = com.nuvio.tv.ui.theme.MuiStrongFamily,
        )
        fun fits(text: String, size: Int): Boolean {
            val r = measurer.measure(text, style(size), softWrap = false)
            return r.size.width <= roomPx && r.size.height <= roomHPx
        }
        val word = labels.isNearDay(dayStartMs, now)
        val full = labels.label(dayStartMs, now)
        val short = if (word) full else labels.monthDayOnly(dayStartMs)
        val twoLines = if (word) null else labels.twoLineDate(dayStartMs)
        val (text, size) = remember(full, roomPx, roomHPx) {
            when {
                fits(full, 15) -> full to 15
                fits(short, 15) -> short to 15
                twoLines != null && fits(twoLines, 12) -> twoLines to 12
                else -> (twoLines ?: short).let { t -> t to (listOf(13, 12, 11, 10, 9).firstOrNull { fits(t, it) } ?: 9) }
            }
        }
        MuiText(text, size = size, weight = FontWeight.Bold, strong = true, color = Mui.Text, maxLines = if ('\n' in text) 2 else 1)
    }
}

/** "Earlier" / "Later" for a show today; the day itself (e.g. "Mon 14 Dec") for a show on another day. */
private fun dayOrWord(startMs: Long, now: Long, word: String): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
    if (d == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) return word
    return java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date(startMs))
}

/**
 * The soft edges of the guide (as on the Sports pages): shows running past the right edge fade out, and while the
 * list can still scroll down the row cut off at the bottom fades out, so nothing looks cut off. The rows themselves fade
 * (no colour band is painted over them), so whatever background is picked shows through. One layer for the whole list.
 */
@Composable
private fun Modifier.guideEdgeFade(
    state: androidx.compose.foundation.lazy.LazyListState,
    right: Boolean,
    /** Off when a chosen number of rows fills the list exactly: the last one is whole and isn't dimmed. */
    bottom: Boolean = true,
): Modifier {
    val canScroll by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollForward } }
    val more = bottom && canScroll
    val strip = muiFadePx()
    // Rows here are low: the full strip would reach into the title of the row cut off at the bottom.
    val low = muiFadePx(small = true)
    if (!right && !more) return this
    return this
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (right) {
                val w = strip.coerceAtMost(size.width / 2f)
                if (w > 0f) drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                    topLeft = Offset(size.width - w, 0f), size = Size(w, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            if (more) {
                // Only the row cut off by the bottom edge fades, never a whole one (it can be the row you are on).
                val h = low.coerceAtMost(state.cutOffRowPx().toFloat())
                if (h > 0f) drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
                    topLeft = Offset(0f, size.height - h), size = Size(size.width, h),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
        }
}
