package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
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
class OnDemandFailedUpdateTest {
    private lateinit var db: OnDemandDatabase
    private val server = MockWebServer()
    private var categories = MockResponse().setBody("""[{"category_id":"a","category_name":"Films"}]""")
    private var list = MockResponse().setBody("""[{"stream_id":1,"name":"One","category_id":"a"}]""")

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
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().contains("_categories")) categories else list
        }
        server.start()
    }

    @After fun close() {
        db.close()
        server.shutdown()
        unmockkStatic(VpnHttpClient::class)
    }

    private fun refresh() = runBlocking {
        val context = mockk<Context>()
        every { context.getString(any()) } returns "problem"
        every { context.getString(any(), *anyVararg()) } returns "problem"
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val login = PlaylistSource(
            id = "one", name = "One", url = "", xtreamServer = server.url("/").toString().trimEnd('/'),
            xtreamUsername = "user", xtreamPassword = "pass"
        )
        every { prefs.playlists } returns flowOf(listOf(login))
        coEvery { prefs.onDemandImportTimes() } returns emptyMap()
        OnDemandRepository(context, db, prefs, mockk(), mockk()).refresh(force = true)
    }

    private fun assertLibraryKept() {
        assertEquals(1, db.count("one", VodKind.MOVIE))
        assertEquals("Films", db.categoryName("one", VodKind.MOVIE, "a"))
    }

    @Test fun `a failed update keeps the saved library`() {
        refresh()
        assertLibraryKept()

        val good = categories
        val goodList = list
        categories = MockResponse().setResponseCode(503)
        list = MockResponse().setResponseCode(503)
        refresh()
        assertLibraryKept()

        // Only the title list fails, on its own and category by category.
        categories = good
        refresh()
        assertLibraryKept()

        // An account error object instead of a list.
        list = MockResponse().setBody("""{"user_info":{"auth":0}}""")
        refresh()
        assertLibraryKept()

        // Only the category request fails.
        categories = MockResponse().setResponseCode(429)
        list = goodList
        refresh()
        assertLibraryKept()
    }

    @Test fun `titles still come in when the categories don't`() {
        categories = MockResponse().setBody("false")
        refresh()
        assertEquals(1, db.count("one", VodKind.MOVIE))
    }

    @Test fun `categories sent as an object are read`() {
        categories = MockResponse().setBody("""{"3":{"category_id":"a","category_name":"Films"}}""")
        refresh()
        assertLibraryKept()
    }
}
