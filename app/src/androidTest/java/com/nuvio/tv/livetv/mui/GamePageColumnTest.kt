/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.sports.SportsWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class GamePageColumnTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun playingMarkerFollowsTheActualFeedAndOnlyItsGame() {
        val first = SportsWindow("provider-a:1", "game")
        val second = SportsWindow("provider-b:1", "game")
        val rows = listOf("provider-b:1", "provider-a:1")
        assertEquals(listOf("provider-a:1"), rows.filter { it == first.playingKeyForPage("game", null) })
        assertEquals(listOf("provider-b:1"), rows.reversed().filter { it == second.playingKeyForPage("game", null) })
        assertNull(first.playingKeyForPage("other", "other"))

        val beforeKickoff = SportsWindow("addon:1", null)
        assertEquals("addon:1", beforeKickoff.playingKeyForPage("game", "game"))
        assertNull(beforeKickoff.playingKeyForPage("other", "game"))
        assertNull(beforeKickoff.playingKeyForPage("game", null))
    }

    @Test
    fun scrollingAndChangingTabsKeepTheSamePreviewVisibleUntilClosed() {
        val state = LazyListState()
        val playing = mutableStateOf(false)
        val tab = mutableStateOf("Channels")
        var attached = 0
        var disposed = 0

        compose.setContent {
            GamePageColumn(
                modifier = Modifier.size(480.dp, 400.dp),
                state = state,
                showPreview = playing.value,
                preview = {
                    DisposableEffect(Unit) {
                        attached++
                        onDispose { disposed++ }
                    }
                    Box(Modifier.size(330.dp, 186.dp).testTag("preview"))
                },
            ) {
                val label = tab.value
                items(30, key = { "$label-$it" }) { index ->
                    Box(Modifier.fillMaxWidth().height(64.dp).testTag("$label-$index"))
                }
            }
        }

        val preview = compose.onNodeWithTag("preview")
        preview.assertDoesNotExist()
        compose.runOnIdle { playing.value = true }
        val bounds = preview.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        for (label in listOf("Channels", "Overview", "Form", "Table")) {
            compose.runOnIdle { tab.value = label }
            compose.runOnIdle { state.requestScrollToItem(20) }
            compose.onNodeWithTag("$label-20").assertIsDisplayed()
            assertEquals(bounds, preview.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { state.requestScrollToItem(0) }
            compose.onNodeWithTag("$label-0").assertIsDisplayed()
        }
        compose.runOnIdle {
            assertEquals(1, attached)
            assertEquals(0, disposed)
            playing.value = false
        }
        preview.assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, disposed) }
    }
    @Test
    fun startingAnotherPreviewKeepsTheChannelListPosition() {
        val state = LazyListState()
        val preview = mutableStateOf<String?>(null)
        compose.setContent {
            GamePageColumn(
                modifier = Modifier.size(480.dp, 400.dp),
                state = state,
                showPreview = preview.value != null,
                preview = { Box(Modifier.size(330.dp, 186.dp).testTag("preview")) },
            ) {
                items(60, key = { "channel-$it" }) { index ->
                    Box(Modifier.fillMaxWidth().height(64.dp).testTag("channel-$index"))
                }
            }
        }
        compose.runOnIdle { state.requestScrollToItem(25); preview.value = "first" }
        compose.onNodeWithTag("channel-25").assertIsDisplayed()
        compose.runOnIdle { preview.value = "second" }
        compose.onNodeWithTag("channel-25").assertIsDisplayed()
        compose.runOnIdle { assertEquals(25, state.firstVisibleItemIndex) }
    }
}
