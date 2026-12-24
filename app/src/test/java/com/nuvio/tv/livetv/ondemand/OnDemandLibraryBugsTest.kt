package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class OnDemandLibraryBugsTest {
    private lateinit var db: OnDemandDatabase
    private val server = MockWebServer()
    private var full = ""
    private var byCategory = mapOf<String, MockResponse>()
    private var seriesSeason = "1"
    private var seriesEpisodes = 2

    private fun movie(id: Int, cat: String) = """{"stream_id":$id,"name":"Film $id","category_id":"$cat"}"""

    @Before fun open() {
        // Host tests have no Nuvio profile, so the VPN wrapper would refuse every request.
        mockkStatic(VpnHttpClient::class)
        every { VpnHttpClient.wrapForRefresh(any(), any()) } answers {
            val client = firstArg<OkHttpClient>()
            mockk<VpnHttpClient> { every { newCall(any()) } answers { client.newCall(firstArg<Request>()) } }
        }
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("livetv_on_demand.db")
        db = OnDemandDatabase(app)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val action = url.queryParameter("action").orEmpty()
                return when {
                    action.endsWith("_categories") -> MockResponse().setBody("""[{"category_id":"a","category_name":"A"},{"category_id":"b","category_name":"B"}]""")
                    action == "get_vod_streams" -> url.queryParameter("category_id")?.let { byCategory[it] } ?: MockResponse().setBody(full)
                    action == "get_series_info" -> {
                        val list = (1..seriesEpisodes).joinToString(",") { """{"id":"$it","episode_num":$it,"title":"E$it","season":$seriesSeason}""" }
                        MockResponse().setBody("""{"info":{},"episodes":{"$seriesSeason":[$list]}}""")
                    }
                    else -> MockResponse().setBody("[]")
                }
            }
        }
        server.start()
    }

    @After fun close() {
        db.close()
        server.shutdown()
        unmockkStatic(VpnHttpClient::class)
    }

    private fun repository(): OnDemandRepository {
        val context = mockk<Context>()
        every { context.getString(any()) } returns "problem"
        every { context.getString(any(), *anyVararg()) } returns "problem"
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val login = PlaylistSource(
            id = "one", name = "One", url = "", xtreamServer = server.url("/").toString().trimEnd('/'),
            xtreamUsername = "user", xtreamPassword = "pass"
        )
        every { prefs.playlists } returns flowOf(listOf(login))
        every { prefs.settings } returns flowOf(LiveTvSettings())
        every { prefs.userState } returns flowOf(LiveUserState())
        coEvery { prefs.onDemandImportTimes() } returns emptyMap()
        return OnDemandRepository(context, db, prefs, mockk(), mockk())
    }

    private fun refresh() = runBlocking { repository().refresh(force = true) }

    private fun loadThree() {
        full = "[${movie(1, "a")},${movie(2, "b")},${movie(3, "b")}]"
        refresh()
        assertEquals(3, db.count("one", VodKind.MOVIE))
    }

    @Test fun `titles in a category that failed stay after a cut-off update`() {
        loadThree()
        full = "[${movie(1, "a")},{\"stream_id\":2,\"na"
        byCategory = mapOf("a" to MockResponse().setBody("[${movie(1, "a")}]"), "b" to MockResponse().setResponseCode(503))
        refresh()
        assertEquals(3, db.count("one", VodKind.MOVIE))
    }

    @Test fun `titles really gone are still removed when every category answers`() {
        loadThree()
        full = "[${movie(1, "a")},{\"stream_id\":2,\"na"
        byCategory = mapOf("a" to MockResponse().setBody("[${movie(1, "a")}]"), "b" to MockResponse().setBody("[]"))
        refresh()
        assertEquals(1, db.count("one", VodKind.MOVIE))
    }

    private fun offered(season: Int, episode: Int): Int = runBlocking {
        val show = VodItem("one", VodKind.SERIES, "7", "Show", null, "a", null, "55", null, null, 0L)
        db.replace("one", VodKind.SERIES, listOf("a" to "A"), sequenceOf(show))
        repository().sourcesFor("series", "55", "Show", null, season, episode).size
    }

    @Test fun `another season's episode isn't offered as this one`() {
        seriesSeason = "5"
        assertEquals(0, offered(1, 2))
    }

    @Test fun `a long flat list, a daily show's, still matches by episode number`() {
        seriesEpisodes = 40
        assertEquals(1, offered(4, 2))
    }

    @Test fun `a show with only its first season doesn't offer it as a later one`() {
        seriesEpisodes = 10
        assertEquals(0, offered(2, 3))
    }

    @Test fun `a flat list labelled by year still matches by episode number`() {
        seriesSeason = "2024"
        assertEquals(1, offered(4, 2))
    }

    private fun progress(id: String, name: String, watched: Long) = WatchProgress(
        contentId = id, contentType = "movie", name = name, poster = null, backdrop = null, logo = null,
        videoId = id, season = null, episode = null, episodeTitle = null, position = 10, duration = 100, lastWatched = watched
    )

    private fun cards(onDemandName: String, addonName: String) = VodContinueTwins.collapse(
        listOf(progress(VodHomeIds.metaId("movie:one:1"), onDemandName, 2), progress("tt1", addonName, 1))
    ).size

    @Test fun `a number that is part of a title doesn't merge two films`() {
        assertEquals(2, cards("Blade Runner 2049", "Blade Runner"))
    }

    @Test fun `a release year on the provider's name still merges the two copies`() {
        assertEquals(1, cards("Dune 2021", "Dune"))
    }
}
