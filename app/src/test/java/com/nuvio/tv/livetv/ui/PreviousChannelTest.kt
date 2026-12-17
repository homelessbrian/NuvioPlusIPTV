/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PreviousChannelTest {
    private val group = ChannelGroup.CUSTOM_PREFIX + "games"
    private val a = LiveChannel(
        "a", "one", "One", "Sports", null, null, null, "one/live", "Live", 42, "https://example.invalid/a"
    )
    private val b = a.copy(key = "b", name = "News", number = 43, url = "https://example.invalid/b")
    private val spotA = ChannelPlacement.keyFor(a.key, group)
    private val spotB = ChannelPlacement.keyFor(b.key, group)
    private val user = LiveUserState(
        customGroups = listOf(CustomGroup(group, "Games", listOf(spotB, spotA))),
        channelNames = mapOf(spotA to "Local sports"),
        ownOrderLists = setOf(group)
    )

    private fun guide(state: LiveUserState = user) = buildUi(
        listOf(a, b), state, LiveTvSettings(sequentialNumbers = true), group, "", true
    )

    @Test
    fun repeatedLastChannelUsesTheActualRowsAndKeepsTheSameFeed() {
        val ui = guide()
        assertEquals(group, ui.selectedGroupId)
        // Returning from full screen falls back to the playlist if this row is missing.
        assertNull(ui.channels.find { it.key == ui.rowKey(a.key) })
        val previous = requireNotNull(ui.resolvePreviousChannel(a.key) { a })
        assertSame(ui.channels[1], previous)
        assertEquals(spotA, ui.rowKey(previous.key))
        assertEquals("Local sports", previous.name)
        assertEquals(2, previous.number)
        assertEquals(a.url, previous.url)
        assertSame(ui.channels[0], ui.resolvePreviousChannel(b.key) { b })
    }

    @Test
    fun customGroupWithOriginalKeysKeepsItsOwnNumbering() {
        val legacy = CustomGroup(group, "Games", listOf(b.key, a.key))
        val ui = guide(user.copy(customGroups = listOf(legacy)))
        val previous = requireNotNull(ui.resolvePreviousChannel(a.key) { a })
        assertSame(ui.channels[1], previous)
        assertEquals(2, previous.number)
    }

    @Test
    fun hiddenOrAbsentCopiesFallBackToTheOriginalLookup() {
        val ui = guide(user.copy(hiddenChannels = setOf(spotA)))
        assertSame(a, ui.resolvePreviousChannel(a.key) { a })
        val other = a.copy(key = "other", sourceId = "two", name = "News")
        assertSame(other, ui.resolvePreviousChannel(other.key) { other })
        assertNull(ui.resolvePreviousChannel("removed") { null })
        assertNull(ui.resolvePreviousChannel(null) { error("No history") })
    }

    @Test
    fun otherGroupsKeepTheNormalLookupEvenIfTheListContainsACopy() {
        for (id in listOf(ChannelGroup.ALL, ChannelGroup.FAVORITES, ChannelGroup.RECENT, a.groupId)) {
            val ui = guide().copy(selectedGroupId = id)
            assertSame(a, ui.resolvePreviousChannel(a.key) { a })
        }
    }
}
