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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GuideChannelBadgesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hidingBadgesLetsTwoLineNamesExpandAndKeepsTheNumber() {
        val channel = LiveChannel(
            "test", "source", "Source", "Adventure Kids Junior West", null, null, null,
            "group", "Group", 32, "https://example.invalid",
            catchup = CatchupInfo("default", null, 3),
        )
        val settings = mutableStateOf(LiveTvSettings(twoLineChannelNames = true))
        val catchUp = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.iptv_guide_catch_up)
        compose.setContent {
            Box(Modifier.size(290.dp, 70.dp)) {
                GuideNameCell(channel, settings.value, false, 290.dp, favorite = true, quality = "HD")
            }
        }
        fun nameWidth() = compose.onNodeWithText(channel.name).getUnclippedBoundsInRoot().let { it.right - it.left }
        val widthWithBadges = nameWidth()
        compose.onNodeWithText("HD").assertExists()
        compose.onNodeWithContentDescription(catchUp).assertExists()

        compose.runOnIdle { settings.value = settings.value.copy(showGuideChannelBadges = false) }
        assertTrue(nameWidth() > widthWithBadges)
        compose.onNodeWithText("32").assertExists()
        compose.onNodeWithText("HD").assertDoesNotExist()
        compose.onNodeWithContentDescription(catchUp).assertDoesNotExist()
    }
}
