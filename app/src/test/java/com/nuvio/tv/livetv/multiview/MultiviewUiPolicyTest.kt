package com.nuvio.tv.livetv.multiview

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MultiviewUiPolicyTest {
    @Test
    fun `layouts cover the video area once with stable visible pane IDs`() {
        for (layout in MultiviewLayout.entries) {
            val panes = multiviewPaneBounds(layout)
            assertEquals((0 until layout.paneCount).toList(), panes.map { it.id })
            var area = 0f
            for (pane in panes) {
                assertTrue(pane.left >= 0f && pane.top >= 0f && pane.right <= 1f && pane.bottom <= 1f)
                assertTrue(pane.right > pane.left && pane.bottom > pane.top)
                area += (pane.right - pane.left) * (pane.bottom - pane.top)
                for (other in panes.filter { it.id > pane.id }) {
                    val overlapWidth = minOf(pane.right, other.right) - maxOf(pane.left, other.left)
                    val overlapHeight = minOf(pane.bottom, other.bottom) - maxOf(pane.top, other.top)
                    assertTrue(overlapWidth <= 0f || overlapHeight <= 0f)
                }
            }
            assertEquals(1f, area, 1e-5f)
        }
    }

    @Test
    fun `new layouts move between panes the way the picture shows`() {
        assertEquals(1, multiviewNextPane(MultiviewLayout.TWO_STACKED, 0, MultiviewDirection.DOWN))
        assertEquals(0, multiviewNextPane(MultiviewLayout.TWO_STACKED, 1, MultiviewDirection.UP))
        assertEquals(1, multiviewNextPane(MultiviewLayout.THREE_WIDE_TOP, 0, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.THREE_WIDE_TOP, 1, MultiviewDirection.RIGHT))
        assertEquals(0, multiviewNextPane(MultiviewLayout.THREE_WIDE_TOP, 2, MultiviewDirection.UP))
        assertEquals(1, multiviewNextPane(MultiviewLayout.THREE_BIG_LEFT, 0, MultiviewDirection.RIGHT))
        assertEquals(0, multiviewNextPane(MultiviewLayout.THREE_BIG_LEFT, 2, MultiviewDirection.LEFT))
        assertEquals(2, multiviewNextPane(MultiviewLayout.THREE_BIG_LEFT, 1, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.FOUR_WIDE_TOP, 0, MultiviewDirection.DOWN))
        assertEquals(3, multiviewNextPane(MultiviewLayout.FOUR_WIDE_TOP, 2, MultiviewDirection.RIGHT))
        assertEquals(1, multiviewNextPane(MultiviewLayout.FOUR_WIDE_TOP, 2, MultiviewDirection.LEFT))
        assertEquals(0, multiviewNextPane(MultiviewLayout.FOUR_WIDE_TOP, 3, MultiviewDirection.UP))
    }

    @Test
    fun `the pane count picks the original layouts`() {
        for (count in 1..4) assertEquals(count, MultiviewLayout.entries.first { it.paneCount == count }.paneCount)
        assertEquals(MultiviewLayout.TWO, MultiviewLayout.entries.first { it.paneCount == 2 })
        assertEquals(MultiviewLayout.THREE, MultiviewLayout.entries.first { it.paneCount == 3 })
        assertEquals(MultiviewLayout.FOUR, MultiviewLayout.entries.first { it.paneCount == 4 })
    }

    @Test
    fun `dual is side by side and triple has a full width bottom pane`() {
        assertEquals(MultiviewPaneBounds(0, 0f, 0f, .5f, 1f), multiviewPaneBounds(MultiviewLayout.TWO)[0])
        assertEquals(MultiviewPaneBounds(1, .5f, 0f, 1f, 1f), multiviewPaneBounds(MultiviewLayout.TWO)[1])
        assertEquals(MultiviewPaneBounds(2, 0f, .5f, 1f, 1f), multiviewPaneBounds(MultiviewLayout.THREE)[2])
    }

    @Test
    fun `one pane fills the video area and every direction remains on that pane`() {
        assertEquals(listOf(MultiviewPaneBounds(0, 0f, 0f, 1f, 1f)), multiviewPaneBounds(MultiviewLayout.ONE))
        for (from in listOf(-1, 0, 1, 3)) {
            assertEquals(0, multiviewVisiblePane(MultiviewLayout.ONE, from))
            for (direction in MultiviewDirection.entries) {
                assertEquals(0, multiviewNextPane(MultiviewLayout.ONE, from, direction))
            }
        }
    }

    @Test
    fun `remote moves between neighboring panes without wrapping at edges`() {
        assertEquals(1, multiviewNextPane(MultiviewLayout.TWO, 0, MultiviewDirection.RIGHT))
        assertEquals(0, multiviewNextPane(MultiviewLayout.TWO, 0, MultiviewDirection.LEFT))
        assertEquals(1, multiviewNextPane(MultiviewLayout.TWO, 1, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.THREE, 0, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.THREE, 1, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.THREE, 2, MultiviewDirection.RIGHT))
        assertEquals(0, multiviewNextPane(MultiviewLayout.THREE, 2, MultiviewDirection.UP))
        assertEquals(3, multiviewNextPane(MultiviewLayout.FOUR, 1, MultiviewDirection.DOWN))
        assertEquals(2, multiviewNextPane(MultiviewLayout.FOUR, 3, MultiviewDirection.LEFT))
        assertEquals(1, multiviewNextPane(MultiviewLayout.FOUR, 3, MultiviewDirection.UP))
        assertEquals(3, multiviewNextPane(MultiviewLayout.FOUR, 3, MultiviewDirection.DOWN))
    }

    @Test
    fun `layout reduction always returns a visible focus target`() {
        assertEquals(1, multiviewVisiblePane(MultiviewLayout.TWO, 3))
        assertEquals(2, multiviewVisiblePane(MultiviewLayout.THREE, 3))
        assertEquals(0, multiviewVisiblePane(MultiviewLayout.FOUR, -1))
        assertEquals(1, multiviewNextPane(MultiviewLayout.TWO, 3, MultiviewDirection.UP))
    }

    @Test
    fun `picker search matches names numbers and groups case insensitively in provider order`() = runBlocking {
        val channels = listOf(
            MultiviewChannelOption("one", "Arena One", 101, "Sports UK"),
            MultiviewChannelOption("two", "Arena Two", 102, "Sports US"),
            MultiviewChannelOption("three", "News", 202, "Local")
        )
        assertEquals(listOf("one"), searchMultiviewChannels(channels, "  ARENA  uk ").map { it.key })
        assertEquals(listOf("two"), searchMultiviewChannels(channels, "102").map { it.key })
        assertEquals(listOf("one", "two"), searchMultiviewChannels(channels, "sports").map { it.key })
        assertEquals(channels.take(2), searchMultiviewChannels(channels, "", limit = 2))
        assertTrue(searchMultiviewChannels(channels, "", limit = 0).isEmpty())
    }

    @Test
    fun `search finds an item at the end of a 16000 channel list`() = runBlocking {
        val channels = List(16_000) { index -> MultiviewChannelOption("$index", "Channel $index", index, "Live") }
        assertEquals(listOf("15999"), searchMultiviewChannels(channels, "15999").map { it.key })
        assertEquals(200, searchMultiviewChannels(channels, "").size)
    }

    @Test
    fun `cancelled search stops scanning the old channel list`() = runBlocking {
        val searchJob = Job()
        val reads = AtomicInteger()
        val channels = object : AbstractList<MultiviewChannelOption>() {
            override val size: Int = 16_000
            override fun get(index: Int): MultiviewChannelOption {
                reads.incrementAndGet()
                if (index == 300) searchJob.cancel()
                return MultiviewChannelOption("$index", "Channel $index", index, "Live")
            }
        }
        try {
            withContext(searchJob) { searchMultiviewChannels(channels, "missing") }
            fail("Expected the obsolete search to be cancelled")
        } catch (_: CancellationException) {
            assertTrue("Search should stop at the next cancellation check", reads.get() in 301..320)
        }
    }

    @Test
    fun `overlays stay up on the bar or a picker and Back hides them before leaving`() {
        assertTrue(multiviewOverlaysStay(barFocused = true, pickerOpen = false))
        assertTrue(multiviewOverlaysStay(barFocused = false, pickerOpen = true))
        assertTrue(!multiviewOverlaysStay(barFocused = false, pickerOpen = false))
        assertEquals(MultiviewBack.CLOSE_PICKER, multiviewBackAction(pickerOpen = true, overlaysShown = true))
        assertEquals(MultiviewBack.HIDE_OVERLAYS, multiviewBackAction(pickerOpen = false, overlaysShown = true))
        assertEquals(MultiviewBack.LEAVE, multiviewBackAction(pickerOpen = false, overlaysShown = false))
    }

    @Test
    fun `only an HDR pane taken full screen moves to a video window`() {
        // Panes already in a video window (Amlogic boxes, protected channels) never change.
        assertTrue(multiviewPaneUsesVideoWindow(inVideoWindow = true, fullScreen = false, isHdr = false))
        assertTrue(multiviewPaneUsesVideoWindow(inVideoWindow = true, fullScreen = true, isHdr = false))
        // Drawn with the screen in the grid, HDR or not: the way that shows a picture everywhere.
        assertTrue(!multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = false, isHdr = true))
        assertTrue(!multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = false, isHdr = false))
        // Full screen: only HDR moves, so people running fine today see no change.
        assertTrue(multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = true, isHdr = true))
        assertTrue(!multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = true, isHdr = false))
        // In the grid, only a pane the session picked (trial or proven box) moves.
        assertTrue(multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = false, isHdr = true, gridWindow = true))
        assertTrue(!multiviewPaneUsesVideoWindow(inVideoWindow = false, fullScreen = false, isHdr = true, gridWindow = false))
    }

    @Test
    fun `the grid trial runs one pane at a time and a proven box gets at most two`() {
        // Not tried yet: exactly one trial pane, the first that could, however many are HDR.
        assertEquals(setOf(1), multiviewHdrGridWindows(listOf(1, 3), proven = false, failed = false))
        assertEquals(emptySet<Int>(), multiviewHdrGridWindows(emptyList(), proven = false, failed = false))
        // Passed: up to two side by side; the rest stay drawn with the screen.
        assertEquals(setOf(0, 2), multiviewHdrGridWindows(listOf(0, 2, 3), proven = true, failed = false))
        assertEquals(setOf(2), multiviewHdrGridWindows(listOf(2), proven = true, failed = false))
        // Failed: none, ever — the worst case stays today's picture.
        assertEquals(emptySet<Int>(), multiviewHdrGridWindows(listOf(0, 1), proven = false, failed = true))
        assertEquals(emptySet<Int>(), multiviewHdrGridWindows(listOf(0, 1), proven = true, failed = true))
    }

    @Test
    fun `the trial fails fast on black and judges smoothness after the full watch`() {
        // Nothing drawn at all: still loading, or put away — no verdict either way.
        assertEquals(MultiviewTrialVerdict.KEEP_WATCHING, multiviewTrialVerdict(shown = 0, skipped = 0, playedMs = 30_000, streamRate = 50f))
        // Frames made but none shown: keep watching briefly, then it is a black picture.
        assertEquals(MultiviewTrialVerdict.KEEP_WATCHING, multiviewTrialVerdict(shown = 0, skipped = 40, playedMs = 2_000, streamRate = 50f))
        assertEquals(MultiviewTrialVerdict.FAILED_BLACK, multiviewTrialVerdict(shown = 0, skipped = 40, playedMs = 3_000, streamRate = 50f))
        // Smooth for the full watch passes (50 frames a second from a 50-frame stream).
        assertEquals(MultiviewTrialVerdict.KEEP_WATCHING, multiviewTrialVerdict(shown = 250, skipped = 0, playedMs = 5_000, streamRate = 50f))
        assertEquals(MultiviewTrialVerdict.PASSED, multiviewTrialVerdict(shown = 500, skipped = 0, playedMs = 10_000, streamRate = 50f))
        // Clearly fewer frames than the stream has is a slide show; so is skipping too many.
        assertEquals(MultiviewTrialVerdict.FAILED_CHOPPY, multiviewTrialVerdict(shown = 200, skipped = 0, playedMs = 10_000, streamRate = 50f))
        assertEquals(MultiviewTrialVerdict.FAILED_CHOPPY, multiviewTrialVerdict(shown = 500, skipped = 100, playedMs = 10_000, streamRate = 50f))
        // With no stream rate known, under 22 frames a second is choppy.
        assertEquals(MultiviewTrialVerdict.FAILED_CHOPPY, multiviewTrialVerdict(shown = 150, skipped = 0, playedMs = 10_000, streamRate = null))
        assertEquals(MultiviewTrialVerdict.PASSED, multiviewTrialVerdict(shown = 300, skipped = 0, playedMs = 10_000, streamRate = null))
    }

    @Test
    fun `a loading or failed pane keeps its name`() {
        assertTrue(multiviewPaneKeepsLabel(isBuffering = true, hasError = false))
        assertTrue(multiviewPaneKeepsLabel(isBuffering = false, hasError = true))
        assertTrue(!multiviewPaneKeepsLabel(isBuffering = false, hasError = false))
    }

    @Test
    fun `Back from a full-screen pane returns to all panes and Left Right go round the filled panes`() {
        assertEquals(MultiviewBack.CLOSE_PICKER, multiviewBackAction(pickerOpen = true, overlaysShown = true, fullScreen = true))
        assertEquals(MultiviewBack.ALL_PANES, multiviewBackAction(pickerOpen = false, overlaysShown = true, fullScreen = true))
        assertEquals(MultiviewBack.ALL_PANES, multiviewBackAction(pickerOpen = false, overlaysShown = false, fullScreen = true))
        assertEquals(3, multiviewNextFullPane(listOf(0, 1, 3), 1, forward = true))
        assertEquals(0, multiviewNextFullPane(listOf(0, 1, 3), 3, forward = true))
        assertEquals(3, multiviewNextFullPane(listOf(0, 1, 3), 0, forward = false))
        assertEquals(2, multiviewNextFullPane(listOf(2), 2, forward = true))
        assertEquals(1, multiviewNextFullPane(emptyList(), 1, forward = true))
    }
}
