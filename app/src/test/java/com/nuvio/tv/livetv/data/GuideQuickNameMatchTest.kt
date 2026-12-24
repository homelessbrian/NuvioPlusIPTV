package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideQuickNameMatchTest {
    private fun channel(name: String, sourceId: String = "src") =
        LiveChannel(name, sourceId, "Playlist", name, null, null, null, "General", "General", 1, "http://127.0.0.1/1")

    @Test fun `another country's guide channel is not matched by name`() {
        val uk = channel("UK | News")
        assertFalse(LiveTvRepository.quickNameMatchAllowed(uk, "News.us", emptySet()))
        assertTrue(LiveTvRepository.quickNameMatchAllowed(uk, "News.uk", emptySet()))
        assertTrue(LiveTvRepository.quickNameMatchAllowed(uk, "News", emptySet()))
        assertTrue(LiveTvRepository.quickNameMatchAllowed(channel("News"), "News.us", emptySet()))
    }

    @Test fun `a list with name matching off gets no name match`() {
        assertFalse(LiveTvRepository.quickNameMatchAllowed(channel("News", "addon"), "News", setOf("addon")))
        assertTrue(LiveTvRepository.quickNameMatchAllowed(channel("News"), "News", setOf("addon")))
    }
}
