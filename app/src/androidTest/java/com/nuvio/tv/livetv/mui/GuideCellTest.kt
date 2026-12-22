/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GuideCellTest {
    @get:Rule val compose = createComposeRule()

    @Test fun ongoingShowKeepsTitleAndTimeInsideTheGridAsItScrolls() {
        val scroll = mutableIntStateOf(0)
        val title = "SportsCentre"
        val time = "5:00 PM - 6:30 PM"
        compose.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(500.dp, 70.dp).clipToBounds()) {
                Box(Modifier.offset(x = -scroll.intValue.dp)) {
                    GuideCell(
                        x = 40.dp, w = 360.dp, title = title, live = true, past = false,
                        progress = 0.67f, liveTag = true, times = time, requester = null,
                        scrollPx = { with(density) { scroll.intValue.dp.roundToPx() } },
                        onFocus = {}, onOk = {}, onLong = {},
                    )
                }
            }
        }
        // Four dp per minute. Move from the full programme to its final half hour and back.
        for (offset in listOf(0, 160, 280, 340, 0)) {
            compose.runOnIdle { scroll.intValue = offset }
            val nameBounds = compose.onNodeWithText(title).getUnclippedBoundsInRoot()
            val timeBounds = compose.onNodeWithText(time).getUnclippedBoundsInRoot()
            val left = maxOf(0, 40 - offset).dp
            val right = (400 - offset).dp
            assertTrue("Title at $offset was $nameBounds", nameBounds.left >= left &&
                nameBounds.right <= right && nameBounds.right > nameBounds.left)
            assertEquals(nameBounds.left, timeBounds.left)
            assertTrue(timeBounds.right <= right && timeBounds.right > timeBounds.left)
        }
    }

    @Test fun channelNameUsesSpaceFromAbsentBadges() {
        val channel = LiveChannel("key", "source", "Source", "Sky Sports Main Event", null, null, null,
            "group", "Group", 32, "https://example.invalid")
        val settings = LiveTvSettings(showChannelLogos = true, showChannelNames = true, showQualityBadges = true)
        val step = mutableIntStateOf(0)
        compose.setContent {
            Box(Modifier.size(290.dp, 70.dp)) {
                GuideNameCell(channel, settings, false, 290.dp, favorite = step.intValue == 2,
                    quality = if (step.intValue == 0) null else "4K")
            }
        }
        fun width() = compose.onNodeWithText(channel.name).getUnclippedBoundsInRoot().let { it.right - it.left }
        val plain = width()
        compose.runOnIdle { step.intValue = 1 }
        val withQuality = width()
        val badge = compose.onNodeWithText("4K").getUnclippedBoundsInRoot()
        val number = compose.onNodeWithText("32").getUnclippedBoundsInRoot()
        assertTrue(badge.top < number.bottom && badge.left >= number.right)
        compose.runOnIdle { step.intValue = 2 }
        assertEquals(plain, withQuality)
        assertTrue(withQuality > width())
        compose.onNodeWithText("4K").assertExists()
    }
}
