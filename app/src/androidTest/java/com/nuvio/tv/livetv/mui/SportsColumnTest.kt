@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 */
package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SportsColumnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadAlignsTheHeadingDespiteDifferentCardInsets() {
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            val verticalAnimation = sportsVerticalAnimation(NuvioScrollDefaults.smoothScrollSpec)
            MuiScrollSpec {
                SportsColumn(Modifier.size(240.dp, 200.dp), state, PaddingValues(0.dp), verticalAnimation) {
                    items(4) { row ->
                        Column(Modifier.fillParentMaxHeight(0.5f).focusGroup()) {
                            // The last-result pill makes some headings taller.
                            Spacer(Modifier.height(if (row % 2 == 0) 22.dp else 30.dp))
                            MuiRowScroll(start = 0.dp) {
                                LazyRow(Modifier.focusRestorer()) {
                                    items(2) { column ->
                                        Box(Modifier.size(90.dp, 50.dp).testTag("$row-$column").focusable())
                                    }
                                }
                            }
                        }
                    }
                    item {
                        LazyRow(Modifier.fillParentMaxHeight()) {
                            item { Box(Modifier.size(90.dp).testTag("follow").focusable()) }
                        }
                    }
                }
            }
        }
        fun move(from: String, key: Key, to: String, index: Int) {
            compose.onNodeWithTag(from).performKeyInput { pressKey(key) }
            compose.onNodeWithTag(to).assertIsFocused()
            compose.runOnIdle {
                assertEquals(index, state.firstVisibleItemIndex)
                assertEquals(0, state.firstVisibleItemScrollOffset)
            }
        }
        compose.onNodeWithTag("0-0").performSemanticsAction(SemanticsActions.RequestFocus)
        move("0-0", Key.DirectionDown, "1-0", 1)
        move("1-0", Key.DirectionRight, "1-1", 1)
        move("1-1", Key.DirectionLeft, "1-0", 1)
        move("1-0", Key.DirectionUp, "0-0", 0)
        repeat(4) { i ->
            move("$i-0", Key.DirectionDown, if (i == 3) "follow" else "${i + 1}-0", i + 1)
        }
        move("follow", Key.DirectionUp, "3-0", 3)
    }

    @Test fun heldUpRealignsMostlyVisibleRowAndHeldDownAdvancesPastIt() {
        lateinit var state: LazyListState
        lateinit var landing: SportsLanding
        val targets = List(4) { FocusRequester() }
        compose.setContent {
            state = rememberLazyListState()
            val scope = rememberCoroutineScope()
            landing = remember { SportsLanding(scope) }
            LazyColumn(Modifier.size(240.dp, 180.dp), state) {
                items(4, key = { "row-$it" }) { row ->
                    Box(Modifier.size(200.dp, 100.dp).testTag("game-$row")
                        .focusRequester(targets[row]).focusable())
                }
            }
        }
        compose.runOnIdle {
            targets.forEachIndexed { i, target -> landing.targets["row-$i"] = target }
            targets.first().requestFocus()
            landing.focusedRow = "row-0"
        }
        compose.runOnIdle {
            state.dispatchRawDelta(state.layoutInfo.visibleItemsInfo.first().size * 0.2f)
            assertEquals("row-0", landing.land(state, -1))
        }
        compose.onNodeWithTag("game-0").assertIsFocused()
        compose.runOnIdle {
            assertEquals(0, state.firstVisibleItemScrollOffset)
            state.dispatchRawDelta(state.layoutInfo.visibleItemsInfo.first().size * 0.2f)
            assertEquals("row-1", landing.land(state, 1))
        }
        compose.onNodeWithTag("game-1").assertIsFocused()
    }

    @Test fun closingGamePageReturnsToTheCardThatOpenedIt() {
        val first = FocusRequester()
        val opener = FocusRequester()
        val panel = FocusRequester()
        compose.setContent {
            Column {
                LazyRow(Modifier.sportsGameRowFocus(first)) {
                    items(2) { index ->
                        Box(
                            Modifier.size(100.dp, 60.dp).testTag("game-$index")
                                .focusRequester(if (index == 0) first else opener).focusable()
                        )
                    }
                }
                Box(Modifier.size(100.dp).testTag("panel").focusRequester(panel).focusable())
            }
        }
        compose.runOnIdle { first.requestFocus() }
        compose.onNodeWithTag("game-0").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("game-1").assertIsFocused()
        compose.runOnIdle { panel.requestFocus() }
        compose.onNodeWithTag("panel").assertIsFocused()
        // The request can succeed even when a parent redirects it to the first card.
        compose.runOnIdle { opener.requestFocus() }
        compose.onNodeWithTag("game-1").assertIsFocused()
    }

    @Test fun downFromTodayStartsAtFirstGameAndRestoresTheChosenCard() {
        val games = List(12) {
            SportsEvent("$it", "nhl", 0L, true, GameState.LIVE, "Game $it", null, null, null, null)
        }
        lateinit var state: LazyListState
        lateinit var rowBack: () -> Boolean
        compose.setContent {
            rowBack = rememberMuiRowBack()
            state = rememberLazyListState()
            Column {
                Box(Modifier.offset(x = 275.dp).size(96.dp, 36.dp).testTag("today").focusable())
                LazyColumn {
                    item {
                        SportsEventRow(games, state, "h:Live", startOnLeading = true) { event, requester, _ ->
                            Box(Modifier.size(200.dp, 110.dp).testTag(event.id).focusRequester(requester).focusable())
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("today").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("today").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("0").assertIsFocused()
        compose.runOnIdle {
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        compose.onNodeWithTag("0").performKeyInput { pressKey(Key.DirectionRight) }
        // Back must fall through to the sidebar without first rewinding the row.
        compose.runOnIdle { assertFalse(rowBack()) }
        compose.onNodeWithTag("1").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("today").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("1").assertIsFocused()
    }

    @Test fun downFromFullScreenStartsOnFirstGameAndRemembersHorizontalMoves() {
        val games = mutableStateOf(List(20) {
            SportsEvent("$it", "nhl", 0L, true, GameState.LIVE, "Game $it", null, null, null, null)
        })
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            Column {
                Box(Modifier.offset(x = 324.dp).size(110.dp, 36.dp).testTag("full").focusable())
                SportsEventRow(games.value, state, "hero", startOnLeading = true, modifier = Modifier.muiBackRow()) { event, requester, _ ->
                    Box(Modifier.size(200.dp, 110.dp).testTag(event.id).focusRequester(requester).focusable())
                }
            }
        }
        fun move(from: String, key: Key, to: String) {
            compose.onNodeWithTag(from).performKeyInput { pressKey(key) }
            compose.onNodeWithTag(to).assertIsFocused()
        }
        compose.onNodeWithTag("full").performSemanticsAction(SemanticsActions.RequestFocus)
        move("full", Key.DirectionDown, "0")
        compose.runOnIdle {
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        move("0", Key.DirectionRight, "1")
        move("1", Key.DirectionUp, "full")
        move("full", Key.DirectionDown, "1")
        move("1", Key.DirectionLeft, "0")

        // Refresh while on the controls, after scrolling beyond the first screen.
        repeat(8) { i -> move("$i", Key.DirectionRight, (i + 1).toString()) }
        move("8", Key.DirectionUp, "full")
        compose.runOnIdle { games.value = games.value.filterNot { it.id == "8" } }
        compose.waitForIdle()
        move("full", Key.DirectionDown, "9")
    }
}
