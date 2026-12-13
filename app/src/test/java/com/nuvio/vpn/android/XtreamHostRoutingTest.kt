@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.vpn.android

import android.app.Application
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.tv.livetv.data.XtreamEndpoints
import com.nuvio.tv.livetv.data.XtreamHostRouting

import com.nuvio.tv.livetv.player.XtreamMediaDataSourceFactory
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.sync.LiveTvBackupFile
import com.nuvio.tv.livetv.sync.projectXtreamBackupHosts
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import com.nuvio.vpn.core.VpnPreferences
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class XtreamHostRoutingTest {
    @After fun clearRoutes() {
        XtreamHostRouting.update(emptyList())
    }

    @Test fun aDeadPrimaryStillLoadsTheCatalogGuideAndChannel() {
        val address = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, address).use { it.localPort }
        val primary = "http://127.0.0.1:$port/panel"
        MockWebServer().use { backup ->
            backup.start(address, 0)
            val alternate = backup.url("/mirror").toString()
            XtreamHostRouting.update(listOf(login(primary, alternate)))
            val client = client(XtreamHostRouting)

            backup.enqueue(MockResponse().setBody("""[{"stream_id":7,"name":"Test channel"}]"""))
            val catalog = read(client, "$primary/player_api.php?username=user&password=pass&action=get_live_streams")
            assertTrue(catalog.contains("\"stream_id\":7"))
            assertEquals(alternate + "/xmltv.php?username=user&password=pass",
                XtreamHostRouting.attempts("$primary/xmltv.php?username=user&password=pass").first().url.toString())

            backup.enqueue(MockResponse().setBody("<tv><channel id=\"test\"/></tv>"))
            assertTrue(read(client, "$primary/xmltv.php?username=user&password=pass").contains("id=\"test\""))

            // Exercise the Media3 failover path with the original dead address too.
            XtreamHostRouting.update(emptyList())
            XtreamHostRouting.update(listOf(login(primary, alternate)))
            backup.enqueue(MockResponse().setBody("fixture-media"))
            val media = XtreamMediaDataSourceFactory(OkHttpDataSource.Factory(OkHttpClient())).createDataSource()
            try {
                assertEquals(13L, media.open(DataSpec(Uri.parse("$primary/live/user/pass/7.ts"))))
                assertEquals("$alternate/live/user/pass/7.ts", media.uri.toString())
                val bytes = ByteArray(13)
                var received = 0
                while (received < bytes.size) {
                    val count = media.read(bytes, received, bytes.size - received)
                    assertTrue(count > 0)
                    received += count
                }
                assertEquals("fixture-media", bytes.decodeToString())
            } finally {
                media.close()
            }
            assertEquals(listOf("/mirror/player_api.php", "/mirror/xmltv.php", "/mirror/live/user/pass/7.ts"),
                List(3) { backup.takeRequest(2, TimeUnit.SECONDS)?.path?.substringBefore('?') })
        }
    }

    @Test fun retriesServerErrorsInOrderAndRemembersTheWorkingAddress() {
        MockWebServer().use { primary -> MockWebServer().use { first -> MockWebServer().use { second ->
            val route = XtreamEndpoints()
            val server = primary.url("/panel").toString()
            route.update(listOf(login(server, first.url("/a").toString(), second.url("/b").toString())))
            val client = client(route)
            val url = "$server/player_api.php?username=user&password=pass"
            primary.enqueue(MockResponse().setResponseCode(502))
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(MockResponse().setBody("OK"))
            second.enqueue(MockResponse().setBody("STILL OK"))
            assertEquals("OK", read(client, url))
            assertEquals("STILL OK", read(client, url))
            assertEquals(listOf(1, 1, 2), listOf(primary.requestCount, first.requestCount, second.requestCount))
        } } }
    }

    @Test fun invalidCredentialsNeverTryAnotherHost() {
        MockWebServer().use { primary -> MockWebServer().use { backup ->
            val route = XtreamEndpoints()
            val server = primary.url("/panel").toString()
            route.update(listOf(login(server, backup.url("/mirror").toString())))
            val client = client(route)
            for (status in listOf(401, 403)) {
                primary.enqueue(MockResponse().setResponseCode(status))
                client.newCall(Request.Builder().url("$server/player_api.php?username=user&password=pass").build())
                    .execute().use { assertEquals(status, it.code) }
            }
            assertEquals(0, backup.requestCount)
            assertTrue(route.attempts("$server/player_api.php?username=other&password=pass").isEmpty())
            assertTrue(route.attempts("https://other.example/panel/live/user/pass/7.ts").isEmpty())
        } }
    }

    @Test fun mediaRetriesWrappedServerErrorsAndStopsAtWrappedLoginErrors() = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        VpnPlaybackProtection.initialize(context)
        VpnPlaybackProtection.setActiveUserProfile(1)
        AndroidVpnSettings(context).save(VpnPreferences.defaults())
        MockWebServer().use { primary -> MockWebServer().use { backup ->
            val server = primary.url("/panel").toString()
            XtreamHostRouting.update(listOf(login(server, backup.url("/mirror").toString())))
            val client = OkHttpDataSource.Factory(OkHttpClient())
            val transport = XtreamMediaDataSourceFactory(VpnDataSources.route(client, client))
            val spec = DataSpec(Uri.parse("$server/live/user/pass/7.ts"))
            primary.enqueue(MockResponse().setResponseCode(403))
            val first = transport.createDataSource()
            try {
                kotlin.test.assertFailsWith<java.io.IOException> { first.open(spec) }
                assertEquals(0, backup.requestCount)
            } finally { first.close() }

            primary.enqueue(MockResponse().setResponseCode(502))
            backup.enqueue(MockResponse().setBody("working"))
            val second = transport.createDataSource()
            try {
                assertEquals(7L, second.open(spec))
                assertEquals("/mirror/live/user/pass/7.ts", backup.takeRequest(2, TimeUnit.SECONDS)?.path)
            } finally { second.close() }
        } }
    }

    @Test fun aHeaderTimeoutTriesTheNextHost() {
        MockWebServer().use { primary -> MockWebServer().use { backup ->
            val route = XtreamEndpoints()
            val server = primary.url("/panel").toString()
            route.update(listOf(login(server, backup.url("/mirror").toString())))
            val client = client(route).newBuilder().readTimeout(300, TimeUnit.MILLISECONDS).build()
            primary.enqueue(MockResponse().setHeadersDelay(2, TimeUnit.SECONDS).setBody("too late"))
            backup.enqueue(MockResponse().setBody("OK"))
            assertEquals("OK", read(client, "$server/player_api.php?username=user&password=pass"))
            assertEquals(1, primary.requestCount)
            assertEquals(1, backup.requestCount)
        } }
    }

    @Test fun portableBackupOmitsHostsAndRestoreKeepsMatchingLocalHosts() {
        val primary = "https://primary.example/panel"
        val backup = "https://backup.example/mirror"
        val source = login(primary, backup)
        val record = JSONObject().put("id", source.id).put("xtreamServer", primary)
            .put("xtreamUsername", source.xtreamUsername).put("xtreamPassword", source.xtreamPassword)
            .put("xtreamBackupHosts", JSONArray(source.xtreamBackupHosts))
        val data = JSONObject().put("playlists", JSONObject().put("t", "str")
            .put("v", JSONArray().put(record).toString()))
        val decoded = checkNotNull(LiveTvBackupFile.decode(LiveTvBackupFile.encode(data)))
        fun backupHosts(payload: JSONObject): List<String> {
            val playlist = JSONArray(payload.getJSONObject("playlists").getString("v")).getJSONObject(0)
            val hosts = playlist.optJSONArray("xtreamBackupHosts") ?: return emptyList()
            return (0 until hosts.length()).map(hosts::getString)
        }
        assertEquals(emptyList(), backupHosts(decoded.data))
        assertEquals(listOf(backup), backupHosts(data))
        assertEquals(listOf(backup), backupHosts(projectXtreamBackupHosts(decoded.data, listOf(source))))
        assertEquals(emptyList(), backupHosts(
            projectXtreamBackupHosts(decoded.data, listOf(source.copy(xtreamPassword = "different")))
        ))
    }

    private fun login(primary: String, vararg hosts: String) = PlaylistSource(
        id = "fixture", name = "Test playlist", url = "",
        xtreamServer = primary, xtreamUsername = "user", xtreamPassword = "pass",
        xtreamBackupHosts = hosts.toList(),
    )

    private fun client(route: XtreamEndpoints): OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false).readTimeout(3, TimeUnit.SECONDS).addInterceptor(route.interceptor).build()

    private fun read(client: OkHttpClient, url: String): String =
        client.newCall(Request.Builder().url(url).build()).execute().use {
            assertTrue(it.isSuccessful)
            it.body.string()
        }
}
