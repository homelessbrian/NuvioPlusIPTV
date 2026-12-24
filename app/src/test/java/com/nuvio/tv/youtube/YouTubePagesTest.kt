package com.nuvio.tv.youtube

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.nuvio.tv.applicationWithTexts
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.reactivex.Observable
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Moving between the feeds and the pages opened from them, with only the YouTube engine replaced. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class YouTubePagesTest {
    private lateinit var main: ExecutorCoroutineDispatcher
    private val context by lazy { applicationWithTexts() }
    private val content = mockk<ContentService>(relaxed = true)
    private val models = ArrayList<YouTubeViewModel>()

    @Before fun setUp() {
        main = newSingleThreadContext("nutube-pages-test-main")
        Dispatchers.setMain(main)
        val engine = mockk<ServiceManager>(relaxed = true)
        every { engine.contentService } returns content
        every { engine.signInService.isSigned } returns true
        mockkObject(YouTubeAccountScopes, YouTubeContentRegion)
        every { YouTubeAccountScopes.current() } returns AccountScope(Any())
        every { YouTubeAccountScopes.engine(any(), any()) } returns engine
        every { YouTubeContentRegion.apply(any()) } just Runs
        mockkStatic(SubscriptionsPage::class)
        every { SubscriptionsPage.load() } returns null
        YouTubeSettings.setDeArrowTitles(context, false)
        YouTubeSettings.setDeArrowThumbnails(context, false)
        YouTubeSettings.setLastTab(context, YtTab.PLAYLISTS)
    }

    @After fun tearDown() {
        runBlocking { models.forEach { it.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() } }
        unmockkObject(YouTubeAccountScopes, YouTubeContentRegion)
        unmockkStatic(SubscriptionsPage::class)
        Dispatchers.resetMain()
        main.close()
    }

    @Test fun `Back from a channel opened during the first load goes to the feed`() = runBlocking {
        val release = CountDownLatch(1)
        every { content.playlistsObserve } returns Observable.fromCallable { release.await(); group(playlist("Mine")) }
        every { content.getChannelObserve("channel") } returns Observable.just(listOf(group(playlist("Theirs"))))
        val model = model()

        onMain { model.openChannel("channel", "A channel") }
        model.await { !it.loading && it.subTitle == "A channel" }
        release.countDown()

        assertTrue(onMain { model.back() })
        assertEquals(listOf("Mine"), model.await { !it.loading && it.subTitle == null }.grid.map { it.title })
    }

    @Test fun `trying again reloads the page that failed, not its tab`() = runBlocking {
        every { content.playlistsObserve } returns Observable.just(group(playlist("Mine")))
        every { content.getPlaylist("list") } returns null andThen group(playlist("Found"))
        val model = model()
        model.await { it.grid.isNotEmpty() }

        onMain { model.openPlaylistById("list", "A playlist") }
        model.await { !it.loading && it.subTitle == "A playlist" && it.isEmpty }
        onMain { model.retry() }

        val shown = model.await { it.grid.isNotEmpty() }
        assertEquals("A playlist", shown.subTitle)
        assertEquals(listOf("Found"), shown.grid.map { it.title })
    }

    @Test fun `a page opened while the last one loads more can load more itself`() = runBlocking {
        val feed = group(playlist("Mine"), next = "feed-2")
        val opened = group(playlist("One"), next = "list-2")
        val never = CountDownLatch(1)
        every { content.playlistsObserve } returns Observable.just(feed)
        every { content.continueGroupObserve(feed) } returns Observable.fromCallable { never.await(); group() }
        every { content.getPlaylist("list") } returns opened
        every { content.continueGroupObserve(opened) } returns Observable.just(group(playlist("Two")))
        val model = model()
        model.await { it.grid.isNotEmpty() }

        onMain { model.loadMore() }
        model.await { it.loadingMore }
        onMain { model.openPlaylistById("list", "A playlist") }
        model.await { it.subTitle == "A playlist" && it.grid.isNotEmpty() }
        onMain { model.loadMore() }

        val shown = model.await { it.grid.size == 2 }
        never.countDown()
        assertEquals(listOf("One", "Two"), shown.grid.map { it.title })
    }

    @Test fun `History still shows everything after a page opened from it`() = runBlocking {
        YouTubeSettings.setLastTab(context, YtTab.HISTORY)
        YouTubeSettings.setHideShorts(context, true)
        val feed = group(short("first"), next = "history-2")
        every { content.historyObserve } returns Observable.just(feed)
        every { content.continueGroupObserve(feed) } returns Observable.just(group(short("second")))
        every { content.getPlaylist("list") } returns group(playlist("One"))
        val model = model()
        model.await { it.grid.isNotEmpty() }

        onMain { model.openPlaylistById("list", "A playlist") }
        model.await { it.subTitle != null && it.grid.isNotEmpty() }
        onMain { model.back() }
        onMain { model.loadMore() }

        assertEquals(listOf("first", "second"), model.await { !it.loadingMore && !it.canLoadMore }.grid.map { it.videoId })
    }

    @Test fun `a channel opened from the Sports tab keeps its Shorts`() = runBlocking {
        YouTubeSettings.setLastTab(context, YtTab.SPORTS)
        every { content.sportsObserve } returns Observable.just(listOf(group(playlist("Match"), short("clip"))))
        every { content.getPlaylist("list") } returns group(short("clip"))
        val model = model()
        assertEquals(listOf("Match"), model.await { it.rows.isNotEmpty() }.rows.single().items.map { it.title })

        onMain { model.openPlaylistById("list", "A playlist") }

        assertEquals("clip", model.await { it.subTitle != null && !it.loading }.grid.singleOrNull()?.videoId)
    }

    @Test fun `a page opened from Subscriptions that comes back empty says so`() = runBlocking {
        YouTubeSettings.setLastTab(context, YtTab.SUBSCRIPTIONS)
        every { content.subscriptionsObserve } returns Observable.just(group(playlist("Latest")))
        every { content.subscribedChannelsByNameObserve } returns Observable.just(group(item(MediaItem.TYPE_CHANNEL, null, "A channel")))
        every { content.getPlaylist("list") } returns null
        val model = model()
        model.await { !it.loading && it.subs?.channels?.size == 1 }

        onMain { model.openPlaylistById("list", "A playlist") }

        val shown = model.await { it.subTitle != null && !it.loading }
        assertNull(shown.subs)
        assertTrue(shown.isEmpty)
    }

    private suspend fun model(): YouTubeViewModel = onMain {
        val settings = mockk<PlayerSettingsDataStore>()
        every { settings.playerSettings } returns emptyFlow()
        YouTubeViewModel(context, settings).also { models += it }
    }

    private suspend fun <T> onMain(block: () -> T): T = withContext(main) { block() }

    private suspend fun YouTubeViewModel.await(ready: (YtUiState) -> Boolean): YtUiState =
        withTimeout(10_000L) { state.first(ready) }

    private fun group(vararg items: MediaItem, next: String? = null) = mockk<MediaGroup>(relaxed = true) {
        every { title } returns "Row"
        every { mediaItems } returns items.toList()
        every { nextPageKey } returns next
    }

    private fun playlist(name: String) = item(MediaItem.TYPE_PLAYLIST, null, name)
    private fun short(id: String) = item(MediaItem.TYPE_VIDEO, id, id).also { every { it.isShorts } returns true }

    private fun item(kind: Int, id: String?, name: String) = mockk<MediaItem>(relaxed = true) {
        every { type } returns kind
        every { videoId } returns id
        every { title } returns name
        every { channelId } returns null
        every { reloadPageKey } returns null
    }
}
