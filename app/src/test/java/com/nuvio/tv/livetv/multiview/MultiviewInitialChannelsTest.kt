package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.livetv.model.ChannelPlacement
import org.junit.Assert.assertEquals
import org.junit.Test

class MultiviewInitialChannelsTest {
    @Test
    fun queuedGuideCopiesResolveToTheirOriginalChannelsAndDeduplicate() {
        MultiviewQueue.take()
        try {
            val copy = ChannelPlacement.keyFor("one", "custom")
            assertEquals(1, MultiviewQueue.add(copy))
            assertEquals(1, MultiviewQueue.add("one"))
            assertEquals(2, MultiviewQueue.add(ChannelPlacement.keyFor("two", "custom")))
            val startup = MultiviewInitialChannels(copy, MultiviewQueue.take())
            val panes = mutableMapOf<Int, String>()
            assertEquals(listOf("one", "two"), startup.keys)
            assertEquals(setOf(0, 1), resolve(startup, panes, "one", "two"))
            assertEquals(mapOf(0 to "one", 1 to "two"), panes)
        } finally {
            MultiviewQueue.take()
        }
    }

    @Test
    fun fullscreenAndGuideSelectionsSurviveAnUnrelatedFirstSnapshot() {
        val startup = MultiviewInitialChannels("fullscreen", listOf("guide"))
        val panes = mutableMapOf<Int, String>()
        assertEquals(emptySet<Int>(), resolve(startup, panes, "unrelated"))
        assertEquals(setOf(0, 1), resolve(startup, panes, "unrelated", "fullscreen", "guide"))
        assertEquals(mapOf(0 to "fullscreen", 1 to "guide"), panes)
        assertEquals(emptySet<Int>(), resolve(startup, panes, "fullscreen", "guide"))
    }

    @Test
    fun latePrimaryKeepsItsPaneWhenAnotherChannelArrivesFirst() {
        val startup = MultiviewInitialChannels("primary", listOf("second"))
        val panes = mutableMapOf<Int, String>()
        assertEquals(setOf(1), resolve(startup, panes, "second"))
        assertEquals(mapOf(1 to "second"), panes)
        assertEquals(setOf(0), resolve(startup, panes, "primary", "second"))
        assertEquals(mapOf(0 to "primary", 1 to "second"), panes)
    }

    @Test
    fun playlistChannelStartsWhileItsQueuedSportsSourceIsStillLoading() {
        val startup = MultiviewInitialChannels("primary", listOf("addon:sports"))
        val panes = mutableMapOf<Int, String>()
        assertEquals(setOf(0), resolve(startup, panes, "primary"))
        assertEquals(setOf(1), resolve(startup, panes, "primary", "addon:sports"))
        assertEquals(mapOf(0 to "primary", 1 to "addon:sports"), panes)
    }

    @Test
    fun manualPickAndRemovedPanesDoNotGetOverwritten() {
        val startup = MultiviewInitialChannels(null, listOf("one", "two", "three"))
        val panes = mutableMapOf(0 to "manual")
        startup.cancel(0)
        startup.cancelFrom(2)
        assertEquals(setOf(1), resolve(startup, panes, "one", "two", "three"))
        assertEquals(mapOf(0 to "manual", 1 to "two"), panes)
    }

    @Test
    fun launchReservesSpaceForDelayedPanesAndKeepsAnEqualSizedLayout() {
        val startup = MultiviewInitialChannels("primary", listOf("second", "third"))
        assertEquals(MultiviewLayout.THREE, startup.layout(MultiviewLayout.TWO, 2))
        assertEquals(MultiviewLayout.THREE_WIDE_TOP, startup.layout(MultiviewLayout.THREE_WIDE_TOP, 2))
        val noSelections = MultiviewInitialChannels(null, emptyList())
        assertEquals(MultiviewLayout.FOUR_WIDE_TOP, noSelections.layout(MultiviewLayout.FOUR_WIDE_TOP, 2))
    }

    private fun resolve(
        startup: MultiviewInitialChannels,
        panes: MutableMap<Int, String>,
        vararg visible: String,
    ): Set<Int> = startup.assignReady { pane, key ->
        if (key !in visible) false else {
            panes[pane] = key
            true
        }
    }
}
