package com.nuvio.tv.livetv.calendar

import android.content.Context
import com.nuvio.tv.livetv.data.ForkHttp
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** A request that fails must not be saved as an answer of "nothing there". */
class CalendarSourcesFailedRequestTest {
    @get:Rule val folder = TemporaryFolder()

    /** The status and body for an address; null stands for no network. */
    private var server: (String) -> Pair<Int, String>? = { null }

    @Before
    fun setUp() {
        mockkObject(ForkHttp)
        every { ForkHttp.builder() } answers {
            OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                val (code, body) = server(chain.request().url.toString()) ?: throw IOException("offline")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("").body(body.toResponseBody()).build()
            })
        }
    }

    @After
    fun tearDown() = unmockkObject(ForkHttp)

    private fun sources(): CalendarSources {
        val context = mockk<Context>()
        every { context.filesDir } returns folder.root
        return CalendarSources(context, tmdbKey = "key")
    }

    @Test
    fun `a show is looked up again after a failed lookup`() = runBlocking {
        val sources = sources()
        assertNull(sources.tvmazeId("tt1", null))
        server = { 200 to """{"id":7}""" }
        assertEquals(7, sources.tvmazeId("tt1", null))
    }

    @Test
    fun `a show TVmaze does not know is remembered`() = runBlocking {
        val sources = sources()
        server = { url -> if ("tvmaze" in url) 404 to "" else 200 to "{}" }
        assertNull(sources.tvmazeId("tt1", null))
        server = { 200 to """{"id":7}""" }
        assertNull(sources.tvmazeId("tt1", null))
    }

    @Test
    fun `a failed seasons request keeps the saved episodes`() = runBlocking {
        val sources = sources()
        server = { url ->
            200 to when {
                url.endsWith("/seasons") -> """[{"id":3,"number":1,"premiereDate":"${LocalDate.now()}"}]"""
                url.endsWith("/episodes") -> """[{"season":1,"number":1,"airdate":"${LocalDate.now()}"}]"""
                else -> """{"id":7,"name":"Show"}"""
            }
        }
        assertEquals(1, sources.fetchShow(7)?.episodes?.size)
        server = { url -> if (url.endsWith("/seasons")) null else 200 to """{"id":7,"name":"Show"}""" }
        assertNull(sources.fetchShow(7))
        assertEquals(1, sources.cachedShow(7)?.episodes?.size)
    }

    @Test
    fun `a failed Airing Today request is not saved`() = runBlocking {
        val sources = sources()
        val today = LocalDate.now()
        assertEquals(0, sources.airingOn(today, "US").size)
        server = { url ->
            200 to if ("/web" in url) "[]" else """[{"season":1,"number":1,"show":{"id":7,"name":"Show"}}]"""
        }
        assertEquals(1, sources.airingOn(today, "US").size)
    }

    @Test
    fun `a failed TMDB request keeps the saved movie dates`() = runBlocking {
        val day = LocalDate.now().plusDays(3)
        File(folder.root, "calendar").mkdirs()
        File(folder.root, "calendar/movies.json").writeText(
            JSONObject().put("tt1|US", JSONObject().put("at", 0L).put("ok", true).put("d", day.toString())).toString()
        )
        val sources = sources()
        assertEquals(day, sources.movieDates("tt1", 5, "US")?.digital)
        assertEquals(day, sources.movieDates("tt1", 5, "US", cachedOnly = true)?.digital)
    }
}
