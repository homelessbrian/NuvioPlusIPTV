package com.nuvio.tv.youtube

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.nuvio.tv.applicationWithTexts
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.reactivex.Observable
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class YouTubeHiddenChannelTest {
    @Test fun `a channel's name is read without its handle, views and time`() {
        assertEquals("someclub", youtubeChannelKey("Some Club"))
        assertEquals("someclub", youtubeChannelKey("Some Club • @someclub • 1.2M views • 3 days ago"))
        assertEquals("", youtubeChannelKey(null))
        assertEquals("", youtubeChannelKey("@someclub"))
    }

    @Test fun `a card without a channel id is matched by the channel's name`() {
        val ids = setOf("club")
        val names = setOf("someclub")

        assertTrue(fromHiddenChannel("club", "Renamed", ids, names))
        assertTrue(fromHiddenChannel(null, "Some Club • 5 views", ids, names))
        // The same name on another channel's id is another channel.
        assertFalse(fromHiddenChannel("other", "Some Club", ids, names))
        assertFalse(fromHiddenChannel(null, "Some Club Fans", ids, names))
        assertFalse(fromHiddenChannel(null, null, ids, emptySet()))
    }

    @Test fun `hiding a channel takes all its cards away and keeps them away`() = withNuTube { open ->
        val opened = open()
        withTimeout(10_000L) { opened.state.first { it.grid.size == 3 } }

        withContext(Dispatchers.Main) {
            opened.openMenu(opened.state.value.grid.first { it.videoId == "with-id" })
            opened.menuBlockChannel()
        }
        assertEquals(listOf("other"), opened.state.value.grid.map { it.videoId })

        withContext(Dispatchers.Main) { opened.selectTab(YtTab.PLAYLISTS) }
        assertEquals(listOf("other"), opened.shown())
    }

    @Test fun `a hidden channel stays off the page NuTube opens on`() = withNuTube { open ->
        YouTubeSettings.hideChannel(applicationWithTexts(), "club", "Some Club")

        assertEquals(listOf("other"), open().shown())
    }

    private suspend fun YouTubeViewModel.shown(): List<String?> =
        withTimeout(10_000L) { state.first { !it.loading && it.grid.isNotEmpty() } }.grid.map { it.videoId }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    private fun withNuTube(test: suspend (open: suspend () -> YouTubeViewModel) -> Unit) = runBlocking {
        val main = newSingleThreadContext("nutube-hidden-test-main")
        Dispatchers.setMain(main)
        mockkObject(YouTubeAccountScopes, YouTubeContentRegion)
        val models = mutableListOf<YouTubeViewModel>()
        try {
            val engine = mockk<ServiceManager>(relaxed = true)
            every { engine.signInService.isSigned } returns true
            every { engine.contentService.playlistsObserve } answers { Observable.just(group()) }
            every { YouTubeAccountScopes.current() } returns AccountScope(Any())
            every { YouTubeAccountScopes.engine(any(), any()) } returns engine
            every { YouTubeContentRegion.apply(any()) } just Runs
            val context = applicationWithTexts()
            YouTubeSettings.setLastTab(context, YtTab.PLAYLISTS)
            val settings = mockk<PlayerSettingsDataStore>()
            every { settings.playerSettings } returns emptyFlow()
            test { withContext(main) { YouTubeViewModel(context, settings) }.also { models += it } }
        } finally {
            models.forEach { it.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
            unmockkObject(YouTubeAccountScopes, YouTubeContentRegion)
            Dispatchers.resetMain()
            main.close()
        }
    }

    private fun group() = mockk<MediaGroup>(relaxed = true) {
        val cards = listOf(
            card("with-id", "Some Club", "club"),
            card("no-id", "Some Club • 1.2M views", null),
            card("other", "Another Channel", null)
        )
        every { mediaItems } returns cards
        every { nextPageKey } returns null
    }

    private fun card(id: String, by: String, channel: String?) = mockk<MediaItem>(relaxed = true) {
        every { type } returns MediaItem.TYPE_VIDEO
        every { videoId } returns id
        every { title } returns id
        every { author } returns by
        every { channelId } returns channel
        every { playlistId } returns null
    }
}
