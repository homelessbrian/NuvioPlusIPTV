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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class YouTubeSubscriptionsTest {
    @Test fun `a channel is listed once when one list has no ids`() {
        val merged = mergeSubscribedChannels(
            all = listOf(channel("Zebra", null), channel("Apple", null)),
            fromPage = listOf(channel("apple", "id-apple", hasNew = true))
        )

        assertEquals(listOf("id-apple", null), merged.map { it.channelId })
        assertTrue(merged.first().hasNew)
    }

    @Test fun `channels that share a name stay apart when both lists have ids`() {
        val merged = mergeSubscribedChannels(
            all = listOf(channel("News", "one"), channel("News", "two")),
            fromPage = listOf(channel("News", "two"), channel("News", "three"))
        )

        assertEquals(setOf("one", "two", "three"), merged.map { it.channelId }.toSet())
        assertEquals(3, merged.size)
    }

    @Test fun `a video is found in the channel's list past the headings and Shorts`() {
        val videos = (0..5).map { video("v$it") }
        val shorts = listOf(video("s0"))

        assertEquals(1, subsChannelFeedIndex("v0", videos, shorts, cols = 4))
        assertEquals(7, subsChannelFeedIndex("v4", videos, shorts, cols = 4))
        assertEquals(5, subsChannelFeedIndex("v4", videos, emptyList(), cols = 4))
        assertEquals(6, subsChannelFeedIndex("s0", videos, shorts, cols = 4))
        assertEquals(1, subsChannelFeedIndex("s0", emptyList(), shorts, cols = 4))
        assertNull(subsChannelFeedIndex("other", videos, shorts, cols = 4))
    }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    @Test fun `the feed loads again when the account changes`() = runBlocking {
        val main = newSingleThreadContext("nutube-account-test-main")
        Dispatchers.setMain(main)
        mockkObject(YouTubeAccountScopes, YouTubeContentRegion)
        var model: YouTubeViewModel? = null
        try {
            var account = "First"
            val engine = mockk<ServiceManager>(relaxed = true)
            every { engine.signInService.isSigned } returns true
            every { engine.contentService.playlistsObserve } answers { Observable.just(group(account)) }
            every { YouTubeAccountScopes.current() } returns AccountScope(Any())
            every { YouTubeAccountScopes.engine(any(), any()) } returns engine
            every { YouTubeContentRegion.apply(any()) } just Runs
            val context = applicationWithTexts()
            YouTubeSettings.setLastTab(context, YtTab.PLAYLISTS)
            val settings = mockk<PlayerSettingsDataStore>()
            every { settings.playerSettings } returns emptyFlow()
            val opened = withContext(main) { YouTubeViewModel(context, settings) }
            model = opened
            suspend fun await(name: String) =
                withTimeout(10_000L) { opened.state.first { it.grid.singleOrNull()?.title == name } }
            await("First")

            withContext(main) { opened.useAccount(1) }
            account = "Second"
            // Told the same again, as after every video: the page stays.
            withContext(main) {
                opened.subscriptionsPick = "a:id:channel"
                opened.useAccount(1)
            }
            assertEquals("a:id:channel", opened.subscriptionsPick)

            withContext(main) { opened.useAccount(2) }
            await("Second")
            assertNull(opened.subscriptionsPick)
        } finally {
            model?.let { it.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
            unmockkObject(YouTubeAccountScopes, YouTubeContentRegion)
            Dispatchers.resetMain()
            main.close()
        }
    }

    private fun group(name: String) = mockk<MediaGroup>(relaxed = true) {
        every { mediaItems } returns listOf(mockk<MediaItem>(relaxed = true) {
            every { type } returns MediaItem.TYPE_PLAYLIST
            every { title } returns name
        })
        every { nextPageKey } returns null
    }

    private fun channel(name: String, id: String?, hasNew: Boolean = false) = item(YtKind.CHANNEL, null, name, id, hasNew)
    private fun video(id: String) = item(YtKind.VIDEO, id, id, null, false)

    private fun item(kind: YtKind, videoId: String?, title: String, channelId: String?, hasNew: Boolean) = YtItem(
        kind = kind, videoId = videoId, title = title, author = null, thumbnail = null, badge = null, isLive = false,
        channelId = channelId, percentWatched = 0, source = mockk(relaxed = true), hasNew = hasNew
    )
}
