/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingButtonsTest {
    /** German at Extra large: four buttons, then Repeat and Music video on a shorter second row. */
    private val rows = listOf(
        Rect(0f, 0f, 90f, 30f), Rect(94f, 0f, 200f, 30f), Rect(204f, 0f, 260f, 30f), Rect(264f, 0f, 400f, 30f),
        Rect(0f, 34f, 90f, 64f), Rect(94f, 34f, 190f, 64f)
    )

    private fun next(from: Int, key: Key) = nextNowButton(rows, from, key, rtl = false)

    @Test fun downReachesTheSecondRowFromEveryButton() {
        assertEquals(listOf(4, 5, 5, 5), (0..3).map { next(it, Key.DirectionDown) })
    }

    @Test fun upFromTheSecondRowGoesToTheFirst() {
        assertEquals(listOf(0, 1), (4..5).map { next(it, Key.DirectionUp) })
        assertNull(next(0, Key.DirectionUp))
    }

    @Test fun rightAndLeftGoOnToTheOtherRow() {
        assertEquals(4, next(3, Key.DirectionRight))
        assertEquals(3, next(4, Key.DirectionLeft))
        assertNull(next(0, Key.DirectionRight))
        assertNull(next(5, Key.DirectionRight))
    }

    @Test fun rightToLeftLanguagesGoOnWithLeft() {
        val mirrored = rows.map { Rect(400f - it.right, it.top, 400f - it.left, it.bottom) }
        assertEquals(4, nextNowButton(mirrored, 3, Key.DirectionLeft, rtl = true))
        assertEquals(3, nextNowButton(mirrored, 4, Key.DirectionRight, rtl = true))
    }

    @Test fun downFromTheLastRowReachesTheTimeBar() {
        assertEquals(listOf(NOW_TIME_BAR, NOW_TIME_BAR), (4..5).map { next(it, Key.DirectionDown) })
        val oneRow = rows.take(4)
        assertEquals(List(4) { NOW_TIME_BAR }, (0..3).map { nextNowButton(oneRow, it, Key.DirectionDown, rtl = false) })
    }

    @Test fun otherKeysOnOneRowAreLeftToTheNormalSearch() {
        val row = rows.take(4)
        for (key in listOf(Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight)) {
            assertNull(nextNowButton(row, 3, key, rtl = false))
        }
    }
}
