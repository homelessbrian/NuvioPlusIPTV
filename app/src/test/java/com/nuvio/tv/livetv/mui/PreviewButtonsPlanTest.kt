/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The buttons and the hint under the Channels preview of a channel with catch-up. */
class PreviewButtonsPlanTest {

    @Test
    fun `short names sit beside each other with the hint above`() {
        val plan = previewButtonsPlan(past = 150.dp, options = 62.dp, width = 380.dp, height = 220.dp)
        assertFalse(plan.stacked)
        assertEquals(17, plan.pastSize)
        assertEquals(PreviewHint.ABOVE, plan.hint)
    }

    @Test
    fun `at Extra large the hint goes beside Options instead of missing`() {
        val plan = previewButtonsPlan(past = 150.dp, options = 62.dp, width = 280.dp, height = 110.dp)
        assertTrue(plan.stacked)
        assertEquals(17, plan.pastSize)
        assertEquals(PreviewHint.BESIDE, plan.hint)
    }

    @Test
    fun `a name too long for its own line gets smaller text`() {
        val plan = previewButtonsPlan(past = 270.dp, options = 74.dp, width = 280.dp, height = 110.dp)
        assertTrue(plan.stacked)
        assertEquals(13, plan.pastSize)
        assertTrue(270.dp * (plan.pastSize / 17f) + 57.dp <= 280.dp)
    }

    @Test
    fun `both lines fit the room even when it is tight`() {
        for (h in 82..140) {
            val plan = previewButtonsPlan(past = 270.dp, options = 74.dp, width = 280.dp, height = h.dp)
            val hint = if (plan.hint == PreviewHint.ABOVE) 28.dp else 0.dp
            assertTrue("$h", plan.stacked && plan.pill * 2 + plan.gap + hint <= h.dp)
        }
    }
}
