package com.nuvio.tv.livetv.data

import android.content.pm.ProviderInfo
import com.nuvio.tv.applicationWithTexts
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnInitializationProvider
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A sign-in or maintenance page answering every address must not replace the saved channels. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class LiveTvWebPageReplyTest {
    @Before fun initializeVpnProfile() {
        val context = RuntimeEnvironment.getApplication()
        VpnInitializationProvider().attachInfo(context, ProviderInfo().apply {
            authority = "${context.packageName}.vpn.test"
        })
        VpnPlaybackProtection.setActiveUserProfile(1)
    }

    @Test fun `xtream get php fallback keeps the saved channels`() = keepsSavedChannels { server, repo, file ->
        val login = PlaylistSource(
            "one", "One", "", xtreamServer = server.url("/").toString().trimEnd('/'),
            xtreamUsername = "user", xtreamPassword = "pass"
        )
        call(repo, "downloadXtream", login, file)
    }

    @Test fun `playlist link with its own user agent keeps the saved channels`() = keepsSavedChannels { server, repo, file ->
        val link = PlaylistSource("one", "One", server.url("/list.m3u").toString(), userAgent = "fixture-agent")
        call(repo, "downloadM3u", link, file, false)
    }

    private fun keepsSavedChannels(update: suspend (MockWebServer, LiveTvRepository, File) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("web-page").toFile()
        try {
            MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        MockResponse().setHeader("Content-Type", "text/html").setBody("<!DOCTYPE html><html>Sign in</html>")
                }
                val saved = "#EXTM3U\n#EXTINF:-1,One\nhttp://fixture.test/1.ts\n"
                val file = directory.resolve("one.m3u").apply { writeText(saved) }
                val repo = LiveTvRepository(applicationWithTexts(), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
                val result = runCatching { update(server, repo, file) }
                assertTrue("The failed update must be reported", result.isFailure)
                assertEquals(saved, file.readText())
            }
        } finally { directory.deleteRecursively() }
    }

    private suspend fun call(repo: LiveTvRepository, name: String, vararg args: Any) {
        suspendCoroutineUninterceptedOrReturn<Any?> { continuation: Continuation<Any?> ->
            LiveTvRepository::class.java.declaredMethods.single { it.name == name }.apply { isAccessible = true }
                .invoke(repo, *args, continuation)
        }
    }
}
