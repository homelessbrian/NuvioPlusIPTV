package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.*
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A provider that refuses the category request and has no get.php. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class XtreamCategoryFallbackTest {
    @get:Rule val folder = TemporaryFolder()

    private val source = PlaylistSource("p", "Fixture", "", xtreamServer = "https://fixture.invalid",
        xtreamUsername = "user", xtreamPassword = "pass")
    private val prefs = spyk(LiveTvPreferences(RuntimeEnvironment.getApplication(),
        mockk(relaxed = true) { every { activeProfileId } returns MutableStateFlow(1) },
        mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
        mockk(relaxed = true) { every { changes } returns flowOf(Unit) }, mockk(relaxed = true)))

    private fun repository(categoryStatus: Int): LiveTvRepository {
        every { prefs.playlists } returns flowOf(listOf(source))
        every { prefs.userState } returns flowOf(LiveUserState())
        coEvery { prefs.currentPlaylists() } returns listOf(source)
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        val repository = LiveTvRepository(RuntimeEnvironment.getApplication(), prefs, mockk(relaxed = true), mockk(relaxed = true))
        val client = mockk<VpnHttpClient>()
        every { client.newCall(any()) } answers {
            val request = firstArg<Request>()
            val url = request.url.toString()
            val (code, body) = when {
                "get.php" in url -> 404 to ""
                "get_live_categories" in url -> categoryStatus to ""
                "get_live_streams" in url -> 200 to """[{"name":"News","stream_id":"42","category_id":"7"}]"""
                else -> 200 to """{"user_info":{"auth":1,"status":"Active"}}"""
            }
            mockk<okhttp3.Call> {
                every { execute() } returns Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(code).message("x").body(body.toResponseBody()).build()
            }
        }
        LiveTvRepository::class.java.getDeclaredField("http").apply { isAccessible = true }.set(repository, client)
        return repository
    }

    @Test fun `a new playlist still loads when the categories are never given`() = runBlocking {
        for (status in listOf(429, 403)) {
            val target = File(folder.root, "new$status.m3u")
            repository(status).downloadXtream(source, target)
            val text = java.util.zip.GZIPInputStream(target.inputStream()).bufferedReader().readText()
            assertTrue(text, "/42." in text)
        }
    }

    @Test fun `a saved playlist is kept when the categories fail`() = runBlocking {
        val target = File(folder.root, "saved.m3u").apply { writeText("saved") }
        assertTrue(runCatching { repository(429).downloadXtream(source, target) }.isFailure)
        assertEquals("saved", target.readText())
    }
}
