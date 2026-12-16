/*
 * Contributed by ghbarker (2026) for Nuvio + IPTV.
 * https://github.com/homelessbrian/NuvioPlusIPTV/pull/386
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideSearchRestoreTest {
    private val channel = LiveChannel("a", "p", "Playlist", "News", null, null, null, "local", "Local", 1, "https://example.test/a")

    @Test
    fun returningWithoutSearchTextUsesTheNormalOpeningGroup() {
        for (showAll in listOf(true, false)) {
            val lists = prepareGuideLists(listOf(channel), LiveUserState(), LiveTvSettings(showAllChannelsGroup = showAll))
            val results = lists.select(ChannelGroup.SEARCH, "News", true, false, emptySet())
            assertEquals(ChannelGroup.SEARCH, results.selectedGroupId)
            assertEquals(listOf(channel), results.channels)

            val restored = lists.select(results.selectedGroupId, "", true, false, emptySet())
            assertEquals(if (showAll) ChannelGroup.ALL else "local", restored.selectedGroupId)
            assertEquals(listOf(channel), restored.channels)
        }
    }

    @Test
    fun unmatchedQueriesAndExactHomeRowsDoNotExpandToAllChannels() {
        val lists = prepareGuideLists(listOf(channel), LiveUserState(), LiveTvSettings())
        val miss = lists.select(ChannelGroup.SEARCH, "Weather", true, false, emptySet())
        assertEquals(ChannelGroup.SEARCH, miss.selectedGroupId)
        assertTrue(miss.channels.isEmpty())
        assertTrue(lists.select(ChannelGroup.SEARCH, "", true, true, emptySet()).channels.isEmpty())
        val byShow = lists.select(ChannelGroup.SEARCH, "Weather", true, false, setOf(channel.key))
        assertEquals(listOf(channel), byShow.channels)
    }
}
