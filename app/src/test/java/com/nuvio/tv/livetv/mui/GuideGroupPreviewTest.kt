/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.ChannelGroup
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideGroupPreviewTest {
    @Test fun emptyGroupsRequireAnExplicitPick() {
        for (id in listOf(ChannelGroup.FAVORITES, ChannelGroup.RECENT, "custom:weekend", "provider")) {
            val empty = ChannelGroup(id, "Empty", 0)
            assertFalse(empty.canPreviewInGuide(selected = false))
            assertTrue(empty.copy(count = 1).canPreviewInGuide(selected = false))
        }
    }

    @Test fun previewNeverSelectsLockedGroupsSearchOrTheGroupAlreadyShowing() {
        val group = ChannelGroup("provider", "Sports", 8)
        assertFalse(group.copy(locked = true).canPreviewInGuide(selected = false))
        assertFalse(group.copy(id = ChannelGroup.SEARCH).canPreviewInGuide(selected = false))
        assertFalse(group.canPreviewInGuide(selected = true))
    }
}
