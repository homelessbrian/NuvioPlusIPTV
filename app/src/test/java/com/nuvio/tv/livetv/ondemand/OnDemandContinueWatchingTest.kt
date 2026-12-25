package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which Continue Watching cards play from your provider, and which Nuvio still handles. */
class OnDemandContinueWatchingTest {
    private fun card(contentId: String, type: String, season: Int? = null, episode: Int? = null) = ContinueWatchingItem.InProgress(
        WatchProgress(
            contentId = contentId, contentType = type, name = "Title", poster = null, backdrop = null, logo = null,
            videoId = "", season = season, episode = episode, episodeTitle = null,
            position = 10, duration = 100, lastWatched = 1
        )
    )

    private val played = mutableListOf<Pair<String, Boolean>>()
    private val others = mutableListOf<String>()
    private val resume = OnDemandContinueWatching { card, startFromBeginning -> played += card.videoId to startFromBeginning }
    private fun nuvios(item: ContinueWatchingItem) { others += (item as ContinueWatchingItem.InProgress).progress.contentId }

    private val film = VodHomeIds.metaId("movie:one:m3u:http://host.invalid/movie/u/p/1.mp4")
    private val show = VodHomeIds.metaId("series:one:7")

    @Test fun `a title watched from your provider plays from it`() {
        resume.click(::nuvios)(card(film, "movie"))
        resume.startOver(::nuvios)(card(show, "series", 2, 3))
        assertEquals(listOf(film to false, "$show:2:3" to true), played)
        assertEquals(emptyList<String>(), others)
    }

    @Test fun `every other card is left to Nuvio`() {
        resume.click(::nuvios)(card("tt0000001", "movie"))
        resume.startOver(::nuvios)(card("tt0000001", "movie"))
        resume.manual(::nuvios)(card("tt0000001", "movie"))
        assertEquals(emptyList<Pair<String, Boolean>>(), played)
        assertEquals(3, others.size)
    }
}
