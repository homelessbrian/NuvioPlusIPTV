package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.streams.PlaybackAvailability
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.components.canStream
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Continue Watching with no add-on installed and On Demand not offered in streams. */
class OnDemandResumeCardTest {
    private fun card(contentId: String, type: String) = ContinueWatchingItem.InProgress(
        WatchProgress(
            contentId = contentId, contentType = type, name = "Title", poster = null, backdrop = null, logo = null,
            videoId = contentId, season = null, episode = null, episodeTitle = null,
            position = 10, duration = 100, lastWatched = 1
        )
    )

    @Test fun `a title watched from your provider can be opened`() {
        val nothing = PlaybackAvailability()
        assertTrue(nothing.canStream(card(VodHomeIds.metaId("movie:one:m3u:http://host.invalid/movie/u/p/1.mp4"), "movie")))
        assertTrue(nothing.canStream(card(VodHomeIds.metaId("series:one:7"), "series")))
        assertFalse(nothing.canStream(card("tt0000001", "movie")))
    }
}
