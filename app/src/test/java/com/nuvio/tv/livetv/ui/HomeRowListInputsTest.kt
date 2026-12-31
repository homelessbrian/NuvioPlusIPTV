package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What makes the Home row's channel list (and the guide's lists) be worked out again. */
class HomeRowListInputsTest {
    private val saved = LiveUserState(favorites = listOf("a", "b"), recent = listOf("b"))

    @Test
    fun `saving the last channel does not rebuild the lists`() {
        assertTrue(sameForLiveTvLists(saved, saved.copy(lastChannelKey = "b")))
    }

    @Test
    fun `a new favorite or a newly watched channel does`() {
        assertFalse(sameForLiveTvLists(saved, saved.copy(favorites = listOf("a", "b", "c"))))
        assertFalse(sameForLiveTvLists(saved, saved.copy(recent = listOf("a", "b"))))
        assertFalse(sameForLiveTvLists(saved, saved.copy(hiddenChannels = setOf("a"))))
    }
}
