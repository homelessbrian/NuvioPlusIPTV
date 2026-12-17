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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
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
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SportsColumnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadAlignsTheHeadingDespiteDifferentCardInsets() {
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            @Suppress("DEPRECATION")
            val homeAnimation = NuvioScrollDefaults.smoothScrollSpec.scrollAnimationSpec
            MuiScrollSpec {
                SportsColumn(Modifier.size(240.dp, 200.dp), state, PaddingValues(0.dp), homeAnimation) {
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
}
