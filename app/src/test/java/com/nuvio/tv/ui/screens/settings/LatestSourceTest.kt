package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource
import org.junit.Assert.assertEquals
import org.junit.Test

class LatestSourceTest {
    @Test fun `a dialog saves over the source as it is now, not as it was when it opened`() {
        val opened = PlaylistSource("p", "Playlist", "https://example.invalid/list.m3u")
        val synced = opened.copy(guideShiftMinutes = 60, serverTimezone = "Europe/Paris")
        assertEquals(synced.copy(name = "Renamed"), listOf(opened.copy(id = "other"), synced).latest(opened).copy(name = "Renamed"))
        assertEquals(opened, emptyList<PlaylistSource>().latest(opened))

        val guide = EpgSource("g", "Guide", "https://example.invalid/guide.xml")
        val shifted = guide.copy(shiftMinutes = 30)
        assertEquals(shifted, listOf(shifted).latest(guide))
        assertEquals(guide, emptyList<EpgSource>().latest(guide))
    }
}
