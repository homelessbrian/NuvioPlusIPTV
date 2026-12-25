package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.PlaylistSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
class OnDemandEpisodeListTest {
    private lateinit var db: OnDemandDatabase

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("livetv_on_demand.db")
        db = OnDemandDatabase(app)
    }

    @After fun close() = db.close()

    private fun episodes(vararg urls: String): List<VodEpisode> = runBlocking {
        val series = OnDemandRepository.M3U_ID + "show|g"
        db.replaceM3uEpisodes("one", urls.asSequence().map { M3uEpisodeRow(series, 1, 1, "Show S01E01", it, null) })
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        every { prefs.playlists } returns flowOf(listOf(PlaylistSource(id = "one", name = "One", url = "http://host.invalid/list.m3u")))
        val item = VodItem("one", VodKind.SERIES, series, "Show", null, "g", null, null, null, null, 0L)
        OnDemandRepository(mockk<Context>(), db, prefs, mockk(), mockk()).info(item)!!.episodes
    }

    @Test fun `an episode the playlist lists twice shows once`() {
        val url = "http://host.invalid/series/u/p/10.mp4"
        assertEquals(1, episodes(url, url).size)
    }

    @Test fun `two files that share a number both show, each with its own row`() {
        val list = episodes("http://host.invalid/a/1080.mp4", "http://host.invalid/b/1080.mp4")
        assertEquals(2, list.size)
        assertEquals(2, list.map { it.listKey }.toSet().size)
    }
}
