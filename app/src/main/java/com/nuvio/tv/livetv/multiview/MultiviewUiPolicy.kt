package com.nuvio.tv.livetv.multiview

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Coordinates are fractions of the available video area; IDs identify the current visible slots. */
data class MultiviewPaneBounds(
    val id: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class MultiviewDirection { LEFT, RIGHT, UP, DOWN }

fun multiviewPaneBounds(layout: MultiviewLayout): List<MultiviewPaneBounds> = when (layout) {
    MultiviewLayout.ONE -> listOf(MultiviewPaneBounds(0, 0f, 0f, 1f, 1f))
    MultiviewLayout.TWO -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, .5f, 1f),
        MultiviewPaneBounds(1, .5f, 0f, 1f, 1f)
    )
    MultiviewLayout.THREE -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, .5f, .5f),
        MultiviewPaneBounds(1, .5f, 0f, 1f, .5f),
        MultiviewPaneBounds(2, 0f, .5f, 1f, 1f)
    )
    MultiviewLayout.FOUR -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, .5f, .5f),
        MultiviewPaneBounds(1, .5f, 0f, 1f, .5f),
        MultiviewPaneBounds(2, 0f, .5f, .5f, 1f),
        MultiviewPaneBounds(3, .5f, .5f, 1f, 1f)
    )
    MultiviewLayout.TWO_STACKED -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, 1f, .5f),
        MultiviewPaneBounds(1, 0f, .5f, 1f, 1f)
    )
    // One wide pane on top, two below.
    MultiviewLayout.THREE_WIDE_TOP -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, 1f, .6f),
        MultiviewPaneBounds(1, 0f, .6f, .5f, 1f),
        MultiviewPaneBounds(2, .5f, .6f, 1f, 1f)
    )
    // One big pane on the left, two stacked on the right.
    MultiviewLayout.THREE_BIG_LEFT -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, .6f, 1f),
        MultiviewPaneBounds(1, .6f, 0f, 1f, .5f),
        MultiviewPaneBounds(2, .6f, .5f, 1f, 1f)
    )
    // One wide pane on top, three in a row below.
    MultiviewLayout.FOUR_WIDE_TOP -> listOf(
        MultiviewPaneBounds(0, 0f, 0f, 1f, .6f),
        MultiviewPaneBounds(1, 0f, .6f, 1f / 3f, 1f),
        MultiviewPaneBounds(2, 1f / 3f, .6f, 2f / 3f, 1f),
        MultiviewPaneBounds(3, 2f / 3f, .6f, 1f, 1f)
    )
}

/** Focus stays on a visible pane when a smaller layout removes the current pane. */
fun multiviewVisiblePane(layout: MultiviewLayout, paneId: Int): Int =
    paneId.coerceIn(0, layout.paneCount - 1)

/** Remote navigation cannot escape the video area or wrap unexpectedly at its edges. */
fun multiviewNextPane(layout: MultiviewLayout, fromPane: Int, direction: MultiviewDirection): Int {
    val pane = multiviewVisiblePane(layout, fromPane)
    return when (layout) {
        MultiviewLayout.ONE -> pane
        MultiviewLayout.TWO -> when (direction) {
            MultiviewDirection.LEFT -> 0
            MultiviewDirection.RIGHT -> 1
            else -> pane
        }
        MultiviewLayout.THREE -> when (direction) {
            MultiviewDirection.LEFT -> if (pane == 1) 0 else pane
            MultiviewDirection.RIGHT -> if (pane == 0) 1 else pane
            MultiviewDirection.UP -> if (pane == 2) 0 else pane
            MultiviewDirection.DOWN -> 2
        }
        MultiviewLayout.FOUR -> when (direction) {
            MultiviewDirection.LEFT -> if (pane % 2 == 1) pane - 1 else pane
            MultiviewDirection.RIGHT -> if (pane % 2 == 0) pane + 1 else pane
            MultiviewDirection.UP -> if (pane >= 2) pane - 2 else pane
            MultiviewDirection.DOWN -> if (pane < 2) pane + 2 else pane
        }
        MultiviewLayout.TWO_STACKED -> when (direction) {
            MultiviewDirection.UP -> 0
            MultiviewDirection.DOWN -> 1
            else -> pane
        }
        MultiviewLayout.THREE_WIDE_TOP -> when (direction) {
            MultiviewDirection.LEFT -> if (pane == 2) 1 else pane
            MultiviewDirection.RIGHT -> if (pane == 1) 2 else pane
            MultiviewDirection.UP -> 0
            MultiviewDirection.DOWN -> if (pane == 0) 1 else pane
        }
        MultiviewLayout.THREE_BIG_LEFT -> when (direction) {
            MultiviewDirection.LEFT -> 0
            MultiviewDirection.RIGHT -> if (pane == 0) 1 else pane
            MultiviewDirection.UP -> if (pane == 2) 1 else pane
            MultiviewDirection.DOWN -> if (pane == 1) 2 else pane
        }
        MultiviewLayout.FOUR_WIDE_TOP -> when (direction) {
            MultiviewDirection.LEFT -> if (pane >= 2) pane - 1 else pane
            MultiviewDirection.RIGHT -> if (pane in 1..2) pane + 1 else pane
            MultiviewDirection.UP -> 0
            MultiviewDirection.DOWN -> if (pane == 0) 2 else pane
        }
    }
}

/** How long the top bar, pane names and pane edges stay up after the last button press. */
const val MULTIVIEW_OVERLAY_MS = 5_000L

/** The overlays never fade while the highlight is on the top bar or a picker is open. */
fun multiviewOverlaysStay(barFocused: Boolean, pickerOpen: Boolean): Boolean = barFocused || pickerOpen

/** A pane that is still loading or has failed keeps its name and edge, so it is never an unnamed black box. */
fun multiviewPaneKeepsLabel(isBuffering: Boolean, hasError: Boolean): Boolean = isBuffering || hasError

/**
 * Whether a pane plays in one of the TV's own video windows. Panes that already do (Amlogic
 * boxes, protected channels) always keep doing so. Otherwise panes are drawn with the rest of
 * the screen, which shows a picture on every box — with two HDR exceptions. An HDR pane taken
 * full screen always uses a window: only one picture is visible then, so even boxes with few
 * video windows can show it, and the TV's own HDR handling stops it looking dark. And an HDR
 * pane in the grid may use one when [gridWindow] says so (a guarded trial, or a box that has
 * already passed one; see below). Normal (non-HDR) panes never change.
 */
fun multiviewPaneUsesVideoWindow(
    inVideoWindow: Boolean,
    fullScreen: Boolean,
    isHdr: Boolean,
    gridWindow: Boolean = false,
): Boolean = inVideoWindow || gridWindow || (fullScreen && isHdr)

/** At most this many HDR panes play in video windows side by side in the grid. */
const val MULTIVIEW_MAX_GRID_WINDOWS = 2

/**
 * Which HDR panes may play in a video window in the grid, from the panes that could (HDR, not
 * already in a window, on a box not known to have too few windows), in pane order. A box that
 * failed its trial gets none, ever. A box that passed gets up to [maxWindows]. A box that has
 * not been tried gets exactly one — the trial pane — so two HDR panes never gamble at once.
 */
fun multiviewHdrGridWindows(
    eligible: List<Int>,
    proven: Boolean,
    failed: Boolean,
    maxWindows: Int = MULTIVIEW_MAX_GRID_WINDOWS,
): Set<Int> = when {
    failed -> emptySet()
    proven -> eligible.take(maxWindows).toSet()
    else -> eligible.take(1).toSet()
}

enum class MultiviewTrialVerdict { KEEP_WATCHING, PASSED, FAILED_BLACK, FAILED_CHOPPY }

/** Playing time after which frames made but none shown means a black picture with sound. */
const val MULTIVIEW_TRIAL_BLACK_MS = 3_000L

/** Playing time the trial watches before it decides the picture is smooth enough. */
const val MULTIVIEW_TRIAL_DECIDE_MS = 10_000L

/**
 * Judges an HDR pane's trial in a video window from the frames it really showed ([shown]) and
 * skipped ([skipped]) over [playedMs] of playing. Nothing drawn at all yet (still loading, or
 * put away behind a full-screen pane) is no verdict either way. Frames made but none shown
 * after a few seconds is a black picture. After the full watch, the same rule as the choppy
 * report line decides: clearly fewer frames than the stream has is a slide show.
 */
fun multiviewTrialVerdict(shown: Int, skipped: Int, playedMs: Long, streamRate: Float?): MultiviewTrialVerdict {
    if (shown == 0 && skipped == 0) return MultiviewTrialVerdict.KEEP_WATCHING
    if (shown == 0 && playedMs >= MULTIVIEW_TRIAL_BLACK_MS) return MultiviewTrialVerdict.FAILED_BLACK
    if (playedMs < MULTIVIEW_TRIAL_DECIDE_MS) return MultiviewTrialVerdict.KEEP_WATCHING
    val perSecond = shown * 1000f / playedMs
    val choppy = (streamRate != null && perSecond < streamRate * 0.8f) ||
        (streamRate == null && perSecond < 22f) ||
        skipped > shown / 20
    return if (choppy) MultiviewTrialVerdict.FAILED_CHOPPY else MultiviewTrialVerdict.PASSED
}

enum class MultiviewBack { CLOSE_PICKER, ALL_PANES, HIDE_OVERLAYS, LEAVE }

/**
 * Back steps out one level at a time: the picker, then a full-screen pane back to all panes, then
 * the overlays, and only leaves Multiview once they are hidden.
 */
fun multiviewBackAction(pickerOpen: Boolean, overlaysShown: Boolean, fullScreen: Boolean = false): MultiviewBack = when {
    pickerOpen -> MultiviewBack.CLOSE_PICKER
    fullScreen -> MultiviewBack.ALL_PANES
    overlaysShown -> MultiviewBack.HIDE_OVERLAYS
    else -> MultiviewBack.LEAVE
}

/** Left/Right in full screen: the next pane that has something in it, going round; [from] if there is no other. */
fun multiviewNextFullPane(filled: List<Int>, from: Int, forward: Boolean): Int {
    if (filled.isEmpty()) return from
    val at = filled.indexOf(from)
    if (at < 0) return filled.first()
    return filled[(at + (if (forward) 1 else -1) + filled.size) % filled.size]
}

/** Picker data deliberately has no stream URL, provider headers, or credentials. */
data class MultiviewChannelOption(
    val key: String,
    val title: String,
    val number: Int,
    val group: String
)

/**
 * The caller supplies only currently allowed channels. A new query/list cancels the previous
 * search, including scans through large playlists that have no matching channel.
 */
suspend fun searchMultiviewChannels(
    options: List<MultiviewChannelOption>,
    query: String,
    limit: Int = 200
): List<MultiviewChannelOption> = withContext(Dispatchers.Default) {
    require(limit >= 0)
    currentCoroutineContext().ensureActive()
    if (limit == 0) return@withContext emptyList()
    val terms = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter(String::isNotEmpty)
    val matches = ArrayList<MultiviewChannelOption>(minOf(options.size, limit))
    for (index in options.indices) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        val channel = options[index]
        val searchable = if (terms.isEmpty()) "" else
            "${channel.title}\n${channel.number}\n${channel.group}".lowercase(Locale.ROOT)
        if (terms.all { searchable.contains(it) }) {
            matches.add(channel)
            if (matches.size == limit) break
        }
    }
    currentCoroutineContext().ensureActive()
    matches
}

/** A group in the channel picker, in the guide's order (see MultiviewViewModel.pickerGroups). */
data class MultiviewGroup(
    val id: String,
    val title: String,
    val count: Int,
    /** The playlist this group comes from, and its name (null for Favorites, Recent and your own groups). */
    val sourceId: String? = null,
    val sourceName: String? = null,
)
