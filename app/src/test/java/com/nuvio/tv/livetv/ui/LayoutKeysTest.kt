package com.nuvio.tv.livetv.ui

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutKeysTest {
    @Test
    fun `left to right layouts keep the keys`() {
        for (key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.Back)) {
            assertEquals(key, key.forLayout(rtl = false))
        }
    }

    @Test
    fun `right to left layouts swap only left and right`() {
        assertEquals(Key.DirectionRight, Key.DirectionLeft.forLayout(rtl = true))
        assertEquals(Key.DirectionLeft, Key.DirectionRight.forLayout(rtl = true))
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Back)) {
            assertEquals(key, key.forLayout(rtl = true))
        }
    }
}
