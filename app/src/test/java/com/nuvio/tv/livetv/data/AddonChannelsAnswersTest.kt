package com.nuvio.tv.livetv.data

import android.content.pm.ProviderInfo
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnInitializationProvider
import com.nuvio.vpn.android.VpnPlaybackProtection
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** AIOStreams says "too many requests" as a normal list holding one made-up entry. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class AddonChannelsAnswersTest {
    @Before fun initializeVpnProfile() {
        val context = RuntimeEnvironment.getApplication()
        VpnInitializationProvider().attachInfo(context, ProviderInfo().apply {
            authority = "${context.packageName}.vpn.test"
        })
        VpnPlaybackProtection.setActiveUserProfile(1)
    }

    @Test fun `a rate limit answer is waited out, not read as a channel`() = runBlocking {
        MockWebServer().use { server ->
            var refused = false
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val body = when {
                        path.endsWith("/manifest.json") ->
                            """{"catalogs":[{"type":"tv","id":"all","name":"Channels","extra":[{"name":"skip"}]}]}"""
                        "skip=1" in path && !refused -> {
                            refused = true
                            """{"metas":[{"id":"aiostreamserror.x","name":"Error","description":"Rate Limit Exceeded"}]}"""
                        }
                        "skip=1" in path -> """{"metas":[{"id":"b","name":"Two"}]}"""
                        "skip=2" in path -> """{"metas":[]}"""
                        else -> """{"metas":[{"id":"a","name":"One"}]}"""
                    }
                    return MockResponse().setBody(body)
                }
            }
            val out = StringBuilder()
            AddonChannels.download(PlaylistSource("one", "List", server.url("/manifest.json").toString(), addonCatalog = "all", addonType = "tv"), out)
            assertEquals(2, out.lines().count { it.startsWith("#EXTINF") })
            assertFalse("Error" in out)
        }
    }

    @Test fun `an empty page after a full one is asked for again, a short list is not`() = runBlocking {
        MockWebServer().use { server ->
            val asked = java.util.Collections.synchronizedList(ArrayList<String>())
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val again = path in asked
                    asked += path
                    val body = when {
                        path.endsWith("/manifest.json") ->
                            """{"catalogs":[{"type":"tv","id":"all","name":"Channels","extra":[{"name":"skip"}]}]}"""
                        // Two a page; the third page fails once, as an empty one.
                        "skip=2" in path -> """{"metas":[{"id":"c","name":"Three"},{"id":"d","name":"Four"}]}"""
                        "skip=4" in path && again -> """{"metas":[{"id":"e","name":"Five"}]}"""
                        "skip=" in path -> """{"metas":[]}"""
                        else -> """{"metas":[{"id":"a","name":"One"},{"id":"b","name":"Two"}]}"""
                    }
                    return MockResponse().setBody(body)
                }
            }
            val out = StringBuilder()
            AddonChannels.download(PlaylistSource("one", "List", server.url("/manifest.json").toString(), addonCatalog = "all", addonType = "tv"), out)
            assertEquals(5, out.lines().count { it.startsWith("#EXTINF") })
            // The end after a short page is taken at once.
            assertEquals(1, asked.count { "skip=5" in it })
        }
    }

    @Test fun `an empty first page says the list has no channels`() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val body = if (request.path.orEmpty().endsWith("/manifest.json"))
                        """{"catalogs":[{"type":"tv","id":"all","name":"Channels","extra":[{"name":"skip"}]}]}"""
                    else """{"metas":[]}"""
                    return MockResponse().setBody(body)
                }
            }
            val source = PlaylistSource("one", "List", server.url("/manifest.json").toString(), addonCatalog = "all", addonType = "tv")
            // The saved list is kept on this answer (LiveTvRepository.downloadAddonList).
            assertEquals(0, AddonChannels.download(source, StringBuilder()).channels)
        }
    }
}
