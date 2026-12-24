package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's Recent and Favorites lists leave out what the guide leaves out. */
class PlayerPanelListsTest {
    private val news = LiveChannel(
        "p|news", "p", "Playlist", "News", null, null, null, "g", "Group", 1, "https://example.test/news"
    )
    private val copy = news.copy(key = ChannelPlacement.keyFor(news.key, "custom:mine"))

    @Test fun `a channel nobody hid is listed`() {
        assertTrue(shownInPanel(news, LiveUserState()))
        assertTrue(shownInPanel(copy, LiveUserState()))
    }

    @Test fun `a hidden channel and its copies are not`() {
        val user = LiveUserState(hiddenChannels = setOf(news.key))
        assertFalse(shownInPanel(news, user))
        assertFalse(shownInPanel(copy, user))
    }

    @Test fun `a channel from a playlist this profile does not show is not`() {
        assertFalse(shownInPanel(news, LiveUserState(hiddenPlaylists = setOf("p"))))
    }
}
