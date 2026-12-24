package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** The link a Continue Watching card plays; "offered in streams" is off throughout. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class OnDemandResumeLinkTest {
    private lateinit var db: OnDemandDatabase
    private val server = MockWebServer()
    private var user = LiveUserState()

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("livetv_on_demand.db")
        db = OnDemandDatabase(app)
        server.start()
    }

    @After fun close() {
        db.close()
        server.shutdown()
    }

    private val xtream get() = PlaylistSource(
        id = "x", name = "X", url = "", xtreamServer = server.url("/").toString().trimEnd('/'),
        xtreamUsername = "user", xtreamPassword = "pass"
    )

    private fun repository(): OnDemandRepository {
        val context = mockk<Context>()
        every { context.getString(any()) } returns "text"
        every { context.getString(any(), *anyVararg()) } returns "text"
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val m3u = PlaylistSource(id = "one", name = "One", url = "http://host.invalid/list.m3u")
        every { prefs.playlists } returns flowOf(listOf(m3u, xtream))
        every { prefs.settings } returns flowOf(LiveTvSettings(onDemandInStreams = false))
        every { prefs.userState } returns flowOf(user)
        return OnDemandRepository(context, db, prefs, mockk(), mockk())
    }

    private fun save(item: VodItem) = db.replace(item.playlistId, item.kind, listOf("a" to "Films"), sequenceOf(item))

    private fun link(item: VodItem, season: Int? = null, episode: Int? = null) = runBlocking {
        OnDemandPlay.resumeLink(repository(), item.uid, season, episode) { null }?.url
    }

    private val film = "http://host.invalid/movie/u/p/1.mp4"
    private val playlistFilm = VodItem("one", VodKind.MOVIE, OnDemandRepository.M3U_ID + film, "Film", null, "a", "mp4", null, null, null, 0L)

    @Test fun `a playlist film plays its own link`() {
        save(playlistFilm)
        assertEquals(film, link(playlistFilm))
    }

    @Test fun `an Xtream film plays from the login`() {
        val item = VodItem("x", VodKind.MOVIE, "5", "Film", null, "a", "mkv", null, null, null, 0L)
        save(item)
        assertEquals("${xtream.xtreamServer}/movie/user/pass/5.mkv", link(item))
    }

    @Test fun `an Xtream series plays the saved episode`() {
        val item = VodItem("x", VodKind.SERIES, "7", "Show", null, "a", null, null, null, null, 0L)
        save(item)
        server.enqueue(MockResponse().setBody(
            """{"info":{},"episodes":{"2":[{"id":"90","episode_num":1,"season":2,"title":"One"},{"id":"91","episode_num":2,"season":2,"title":"Two"}]}}"""
        ))
        assertEquals("${xtream.xtreamServer}/series/user/pass/91.mp4", link(item, 2, 2))
    }

    @Test fun `a title in a hidden category doesn't play`() {
        save(playlistFilm)
        user = LiveUserState(vodHiddenCategories = setOf("movie:one:a"))
        assertNull(link(playlistFilm))
    }

    @Test fun `a title the provider no longer lists doesn't play`() {
        assertNull(link(playlistFilm))
    }
}
