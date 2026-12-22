/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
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

class GuideLayoutOptionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun titleWrapsOnlyWhenEnabledAndTheSecondLineIsAvailable() {
        val step = mutableIntStateOf(0)
        val title = "Mickey Mouse Clubhouse"
        val time = "4:00 PM – 4:30 PM"
        compose.setContent {
            Box(Modifier.size(112.dp, 64.dp)) {
                GuideCell(
                    x = 0.dp, w = 112.dp, title = title, live = true, past = false, progress = 0.4f,
                    twoLineTitle = step.intValue != 0, times = time.takeIf { step.intValue == 2 },
                    requester = null, scrollPx = { 0 }, onFocus = {}, onOk = {}, onLong = {},
                )
            }
        }
        fun titleHeight() = compose.onNodeWithText(title).getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val oneLine = titleHeight()
        compose.runOnIdle { step.intValue = 1 }
        val twoLines = titleHeight()
        assertTrue(twoLines > oneLine)
        compose.runOnIdle { step.intValue = 2 }
        assertEquals(oneLine, titleHeight())
        compose.onNodeWithText(time).assertExists()
    }

    @Test fun twoLineChannelNameGetsMoreRoomWithAShortChannelNumber() {
        val number = mutableIntStateOf(9)
        val name = "Disney Junior West"
        val settings = LiveTvSettings(twoLineChannelNames = true, showChannelLogos = true, showChannelNumbers = true)
        compose.setContent {
            val channel = LiveChannel("key", "source", "Source", name, null, null, null,
                "group", "Group", number.intValue, "https://example.invalid")
            Box(Modifier.size(288.dp, 64.dp)) {
                GuideNameCell(channel, settings, false, 288.dp)
            }
        }
        fun nameWidth() = compose.onNodeWithText(name).getUnclippedBoundsInRoot().let { it.right - it.left }
        val shortNumberWidth = nameWidth()
        compose.runOnIdle { number.intValue = 47_936 }
        assertTrue(shortNumberWidth > nameWidth())
        compose.onNodeWithText("47936").assertExists()
    }
}
