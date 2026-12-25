package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.ChannelGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryOrderTest {
    private fun group(id: String) = ChannelGroup(id, id, 1, sourceId = id.take(1))
    private val groups = listOf("a1", "b1", "b2", "b3", "c1").map(::group)

    @Test fun movesStayInsidePlaylist() {
        val order = CategoryOrder(groups, true, "b2")
        assertEquals(1, order.index)
        assertEquals(listOf("a1", "b2", "b1", "b3", "c1"), order.moveTo(0))
        assertEquals(listOf("a1", "b1", "b3", "b2", "c1"), order.moveTo(2))
        assertEquals(listOf("c1"), CategoryOrder(groups, true, "c1").peers)
    }

    @Test fun splitRunsRejoinInVisibleHeadingOrder() {
        val split = listOf("a1", "d1", "b1", "d2", "b2").map(::group)
        assertEquals(listOf("a1", "d2", "d1", "b1", "b2"), CategoryOrder(split, true, "d2").moveTo(0))
    }

    @Test fun unheadedRowsStayAbovePlaylists() {
        val rows = listOf(group("search").copy(special = true), group("b0").copy(favorite = true),
            ChannelGroup("custom", "Custom", 1)) + groups
        assertEquals(listOf("b0", "custom", "a1", "b3", "b1", "b2", "c1"),
            CategoryOrder(rows, true, "b3").moveTo(0))
    }

    @Test fun flatListStillAllowsGlobalMoves() {
        assertEquals(listOf("b3", "a1", "b1", "b2", "c1"), CategoryOrder(groups, false, "b3").moveTo(0))
    }

    @Test fun arrangingKeepsOtherPlaylistsAndNewGroups() {
        val order = CategoryOrder(groups, true, "b2")
        assertEquals(listOf("a1", "b3", "b1", "b2", "c1"), order.arrange(listOf("b3", "b1", "b2")))
        assertEquals(listOf("a1", "b3", "b1", "b2", "c1"), order.arrange(listOf("b3", "gone", "b1")))
    }
}
