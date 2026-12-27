package com.nuvio.tv.ui.util

import androidx.compose.ui.layout.PinnableContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PresentItemPinTest {
    @Test
    fun `an item still in the list is pinned as usual`() {
        val handle = PinnableContainer.PinnedHandle { }
        val item = object : PinnableContainer {
            override fun pin() = handle
        }
        assertSame(handle, PresentItemPin(item).pin())
    }

    @Test
    fun `an item already removed is ignored`() {
        var asked = 0
        val item = object : PinnableContainer {
            override fun pin(): PinnableContainer.PinnedHandle {
                asked++
                throw IllegalStateException("Pin should not be called on an already disposed item")
            }
        }
        PresentItemPin(item).pin().release()
        assertEquals(1, asked)
    }
}
