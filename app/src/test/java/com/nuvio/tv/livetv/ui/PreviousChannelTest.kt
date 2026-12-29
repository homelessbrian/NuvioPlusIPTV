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

    @Test fun backupFromAnotherProviderKeepsTheOriginalCustomRowAcrossSwitches() {
        val ui = guide()
        val first = requireNotNull(ui.backupReturnFor(1, spotA, "other-provider", null))
        assertEquals(spotA, first.row)
        assertEquals(group, first.group)
        val next = requireNotNull(ui.backupReturnFor(1, "other-provider", "third", first))
        assertEquals(first.copy(feed = "third"), next)
        assertNull(next.validFor(2, "third", ui))
        assertNull(next.validFor(1, "other-provider", ui))
        assertEquals(next, next.validFor(1, "third", ui))
        assertEquals(spotA, ui.backupReturnFor(1, a.key, "third", null)?.row)
    }

    @Test fun aMissingLockedOrFilteredRowCannotRestoreAStaleBackup() {
        val ui = guide()
        val origin = requireNotNull(ui.backupReturnFor(1, spotA, "backup", null))
        assertNull(origin.validFor(1, "backup", ui.copy(channels = listOf(ui.channels.first()))))
        assertNull(origin.validFor(1, "backup", ui.copy(groups = emptyList())))
        assertNull(origin.validFor(1, "backup", ui.copy(groups = ui.groups.map { it.copy(locked = true) })))
        assertNull(ui.copy(selectedGroupId = ChannelGroup.SEARCH).backupReturnFor(1, spotA, "backup", null))
        assertNull(ui.backupReturnFor(1, "missing", "backup", null))
    }

    @Test fun providerGroupsAndFavoritesKeepTheirOwnPosition() {
        for (id in listOf(a.groupId, ChannelGroup.FAVORITES)) {
            val ui = LiveTvUiState(groups = listOf(ChannelGroup(id, "Live", 2)), selectedGroupId = id, channels = listOf(a, b))
            assertEquals(BackupGuideReturn(1, "backup", id, b.key), ui.backupReturnFor(1, b.key, "backup", null))
        }
    }

    @Test fun aChannelFromALockedGroupNeedsThePinUntilItIsUnlocked() {
        val settings = LiveTvSettings(parentalPin = "4821")
        val channel = a.copy(groupId = "previous-test/locked")
        val copy = b.copy(key = spotB)
        assertEquals(false, channelNeedsPin(channel, settings, user))
        assertEquals(true, channelNeedsPin(channel, settings, user.copy(lockedGroups = setOf(channel.groupId))))
        assertEquals(true, channelNeedsPin(copy, settings, user.copy(lockedGroups = setOf(group))))
        assertEquals(false, channelNeedsPin(channel, LiveTvSettings(), user.copy(lockedGroups = setOf(channel.groupId))))
        com.nuvio.tv.livetv.parental.ParentalControls.unlock(channel.groupId, "4821", settings)
        assertEquals(false, channelNeedsPin(channel, settings, user.copy(lockedGroups = setOf(channel.groupId))))
    }

    @Test fun `channel up and down step from the playing channel when it is not in the group on screen`() {
        val c = a.copy(key = "c", name = "Films", number = 44, url = "https://example.invalid/c")
        val d = a.copy(key = "d", name = "Music", number = 45, url = "https://example.invalid/d")
        val lineup = listOf(a, b, c, d)
        val shown = listOf(a, b)
        // In the group: its neighbours there, wrapping round.
        assertSame(b, zapTarget(shown, "a", 1, lineup))
        assertSame(b, zapTarget(shown, "a", -1, lineup))
        // Not in the group: its neighbours in the whole lineup, not the group's first channel both ways.
        assertSame(d, zapTarget(shown, "c", 1, lineup))
        assertSame(b, zapTarget(shown, "c", -1, lineup))
        // Nothing playing, or a channel that is nowhere: the first one on screen, as before.
        assertSame(a, zapTarget(shown, null, 1, lineup))
        assertSame(a, zapTarget(shown, "gone", 1, lineup))
        assertNull(zapTarget(emptyList(), "a", 1, lineup))
    }

    @Test fun `a copy of another station is a change of channel, a copy of the one playing is not`() {
        val ui = guide()
        val forA = BackupGuideReturn(1, "a2", group, spotA)
        // Watching A, and a copy of A takes over: A isn't the channel before.
        assertEquals(a.key, ui.replacedByBackup(a.key, forA, null))
        // Then a second copy of A takes over from the first.
        assertEquals("a2", ui.replacedByBackup("a2", forA.copy(feed = "a3"), forA))
        // Watching B, and a copy of A is picked in the guide: Last Channel goes back to B.
        assertNull(ui.replacedByBackup(b.key, forA, null))
        // The same from a copy of B.
        assertNull(ui.replacedByBackup("b2", forA, BackupGuideReturn(1, "b2", group, spotB)))
        // Not a backup at all.
        assertNull(ui.replacedByBackup(a.key, null, forA))
    }
}
