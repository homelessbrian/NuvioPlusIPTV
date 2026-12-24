package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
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
}
