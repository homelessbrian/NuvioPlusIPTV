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
import com.nuvio.tv.livetv.model.OpenGroup
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideBrowseReturnTest {
    private val group = ChannelGroup("custom:weekend", "Weekend", 4)
    private val channel = "playlist|1|News"
    private val left = GuideBrowseReturn(1, group.id, channel)

    @Test fun continuingPreviewDoesNotOwnTheGroup() {
        for (id in listOf(group.id, ChannelGroup.FAVORITES, ChannelGroup.ALL, "playlist|News")) {
            val visit = left.copy(group = id)
            assertTrue(visit.keepsGroup(1, id, channel, OpenGroup.LAST, listOf(group.copy(id = id))))
        }
    }

    @Test fun aResumedCopyHasTheSameStreamButItsOwnGroup() {
        val watched = ChannelPlacement.keyFor(channel, "custom:another")
        assertTrue(left.copy(preview = watched).keepsGroup(1, group.id, channel, OpenGroup.LAST, listOf(group)))
        assertTrue(left.copy(preview = null).keepsGroup(1, group.id, channel, OpenGroup.LAST, listOf(group)))
        assertFalse(left.keepsGroup(1, group.id, "playlist|2|Sports", OpenGroup.LAST, listOf(group)))
    }

    @Test fun otherProfilesExplicitSelectionsAndOpeningPreferencesWin() {
        assertFalse(left.keepsGroup(2, group.id, channel, OpenGroup.LAST, listOf(group)))
        assertFalse(left.keepsGroup(1, ChannelGroup.ALL, channel, OpenGroup.LAST, listOf(group)))
        for (opening in listOf(OpenGroup.DEFAULT, OpenGroup.FAVORITES)) {
            assertFalse(left.keepsGroup(1, group.id, channel, opening, listOf(group)))
        }
    }

    @Test fun neverRestoresSearchLockedHiddenOrRemovedGroups() {
        for (item in listOf(group.copy(locked = true), group.copy(count = 0), group.copy(id = ChannelGroup.SEARCH))) {
            assertFalse(left.copy(group = item.id).keepsGroup(1, item.id, channel, OpenGroup.LAST, listOf(item)))
        }
        assertFalse(left.keepsGroup(1, group.id, channel, OpenGroup.LAST, emptyList()))
    }
}
