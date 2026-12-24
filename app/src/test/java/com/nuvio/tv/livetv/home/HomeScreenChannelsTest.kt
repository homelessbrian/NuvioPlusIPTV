package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeScreenChannelsTest {
    private val settings = LiveTvSettings(parentalPin = "1234")

    private fun allowed(groupId: String?, group: String?, name: String = "News", locked: Set<String> = setOf("h-late"), s: LiveTvSettings = settings) =
        LiveTvLauncherRows.allowedOnHomeScreen(name, groupId, group, s, locked)

    @Test
    fun `locked and adult groups stay off the home screen`() {
        assertTrue(allowed("g-news", "News"))
        assertFalse(allowed("h-late", "Late"))
        assertFalse(allowed("g-x", "XXX"))
        assertFalse(allowed("g-news", "News", name = "XXX One"))
    }

    @Test
    fun `they stay off after the PIN is entered in the app`() {
        ParentalControls.unlock("h-late", "1234", settings)
        assertFalse(allowed("h-late", "Late"))
    }

    @Test
    fun `a channel kept without its group waits while a PIN is set`() {
        assertFalse(allowed(null, null))
        assertTrue(allowed(null, null, s = LiveTvSettings()))
    }

    private val copy = ChannelPlacement.keyFor("p|news", "custom:mine")

    private fun spot(locked: Set<String> = emptySet(), hidden: Set<String> = emptySet(), name: String = "Mine") =
        LiveTvLauncherRows.savedKeys(listOf(copy, "p|films")) {
            LiveTvLauncherRows.shownSpot(it, settings, locked, hidden, hidden) { _ -> name }
        }

    @Test
    fun `a favorite saved for a copy shows as the channel`() {
        assertEquals(listOf("p|news", "p|films"), spot())
    }

    @Test
    fun `a copy in a locked, adult or hidden spot stays off`() {
        assertEquals(listOf("p|films"), spot(locked = setOf("custom:mine")))
        assertEquals(listOf("p|films"), spot(name = "XXX"))
        assertEquals(listOf("p|films"), spot(hidden = setOf("custom:mine")))
        assertEquals(listOf("p|films"), spot(hidden = setOf(copy)))
    }
}
