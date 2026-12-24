package com.nuvio.tv.livetv.home

import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeWithoutAddonsTest {
    private val noAddons = "no sources"
    private val watching = listOf(
        ContinueWatchingItem.InProgress(
            WatchProgress(
                contentId = "nuviovod:movie:one:1", contentType = "movie", name = "Film", poster = null, backdrop = null,
                logo = null, videoId = "nuviovod:movie:one:1", season = null, episode = null, episodeTitle = null,
                position = 10, duration = 100, lastWatched = 1
            )
        )
    )

    private fun error(state: HomeUiState) = state.showingContinueWatching(noAddons).error

    @Test fun `something to continue shows instead of the no add-ons message`() {
        assertNull(error(HomeUiState(error = noAddons, continueWatchingItems = watching)))
    }

    @Test fun `the message stays when there is nothing to continue`() {
        assertEquals(noAddons, error(HomeUiState(error = noAddons)))
        assertEquals(noAddons, error(HomeUiState(error = noAddons, continueWatchingItems = watching, continueWatchingEnabled = false)))
    }

    @Test fun `other errors are left alone`() {
        assertEquals("offline", error(HomeUiState(error = "offline", continueWatchingItems = watching)))
    }
}
