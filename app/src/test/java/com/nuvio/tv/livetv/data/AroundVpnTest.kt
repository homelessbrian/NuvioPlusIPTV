package com.nuvio.tv.livetv.data

import com.nuvio.vpn.android.VpnStartupGate.Tunnel
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** "Inside" and "outside" are both stand-ins here, so no test touches the network. */
class AroundVpnTest {
    private val inside = mutableListOf<String>()
    private val outside = mutableListOf<String>()
    private val started = mutableListOf<String>()
    private var allowed = true
    private var tunnel = Tunnel.UP
    private var clock = 1_000_000L
    private var insideAnswer: (Request) -> Response = { answer(it, 200) }
    private var outsideAnswer: (Request) -> Response = { answer(it, 200) }
    private val failed = ConcurrentHashMap<String, Long>()

    private fun answer(request: Request, code: Int, location: String? = null): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body("x".toResponseBody())
            .apply { if (location != null) header("Location", location) }
            .build()

    private fun client(followRedirects: Boolean = true) = OkHttpClient.Builder()
        .addInterceptor(
            AroundVpn.Fallback(
                hosts = setOf("image.tmdb.org", "api.themoviedb.org"),
                followRedirects = followRedirects,
                allowed = { allowed },
                tunnel = { tunnel },
                startTunnel = { started += it },
                outside = { request, _, _ -> outside += request.url.toString(); outsideAnswer(request) },
                failed = failed,
                publicKeys = setOf("app-key"),
                now = { clock },
                pause = { clock += it },
            )
        )
        .addInterceptor(Interceptor { chain ->
            inside += chain.request().url.toString()
            insideAnswer(chain.request())
        })
        .build()

    private val picture = "https://image.tmdb.org/t/p/w342/a.jpg"

    private fun get(url: String, change: Request.Builder.() -> Unit = {}): Int =
        client().newCall(Request.Builder().url(url).apply(change).build()).execute().use { it.code }

    @Test
    fun `inside first, and nothing goes outside while that works`() {
        assertEquals(200, get(picture))
        assertEquals(listOf(picture), inside)
        assertTrue(outside.isEmpty())
    }

    @Test
    fun `a connection failure inside is tried outside, and remembered for ten minutes`() {
        insideAnswer = { throw UnknownHostException("image.tmdb.org") }
        assertEquals(200, get(picture))
        assertEquals(200, get(picture))
        assertEquals(1, inside.size)
        assertEquals(2, outside.size)
        clock += 10 * 60_000L
        get(picture)
        assertEquals(2, inside.size)
    }

    @Test
    fun `a site that turns the VPN away is asked again outside`() {
        for (code in listOf(403, 429, 451, 503)) {
            failed.clear(); outside.clear()
            insideAnswer = { answer(it, code) }
            assertEquals(200, get(picture))
            assertEquals(1, outside.size)
        }
    }

    @Test
    fun `other answers are kept`() {
        for (code in listOf(200, 404, 401, 500)) {
            insideAnswer = { answer(it, code) }
            assertEquals(code, get(picture))
        }
        assertTrue(outside.isEmpty())
    }

    @Test
    fun `when outside fails too the answer from inside stands and nothing is remembered`() {
        insideAnswer = { answer(it, 403) }
        outsideAnswer = { throw IOException("offline") }
        assertEquals(403, get(picture))
        outsideAnswer = { answer(it, 403) }
        assertEquals(403, get(picture))
        assertTrue(failed.isEmpty())
    }

    @Test
    fun `nothing outside the list, or saying who is asking, ever leaves the VPN`() {
        insideAnswer = { throw IOException("down") }
        tunnel = Tunnel.DOWN
        val stays = listOf<Pair<String, Request.Builder.() -> Unit>>(
            "https://provider.example/logo.png" to {},
            "https://image.tmdb.org.provider.example/a.jpg" to {},
            "http://image.tmdb.org/a.jpg" to {},
            "https://user:pass@image.tmdb.org/a.jpg" to {},
            "https://api.themoviedb.org/3/x?api_key=my-own-key" to {},
            "https://api.themoviedb.org/3/x?session_id=1" to {},
            picture to { header("Authorization", "Bearer t") },
            picture to { header("Cookie", "a=b") },
            picture to { header("X-Api-Key", "k") },
            picture to { header("X-App-Key", "k") },
            picture to { header("X-Plex-Token", "t") },
            picture to { post("x".toRequestBody()) },
        )
        for ((url, change) in stays) assertThrows(IOException::class.java) { get(url, change) }
        assertTrue(outside.isEmpty())
        assertEquals(stays.size, inside.size)
    }

    @Test
    fun `the app's own public key may go outside`() {
        insideAnswer = { throw IOException("down") }
        assertEquals(200, get("https://api.themoviedb.org/3/x?api_key=app-key&query=a"))
    }

    @Test
    fun `Never keeps everything inside`() {
        allowed = false
        tunnel = Tunnel.DOWN
        insideAnswer = { answer(it, 403) }
        assertEquals(403, get(picture))
        assertTrue(outside.isEmpty())
    }

    @Test
    fun `no Full app VPN, or a profile not known yet, changes nothing`() {
        insideAnswer = { answer(it, 403) }
        for (state in listOf(Tunnel.NOT_NEEDED, Tunnel.UNKNOWN)) {
            tunnel = state
            assertEquals(403, get(picture))
        }
        assertTrue(outside.isEmpty())
    }

    @Test
    fun `with the tunnel down it waits three seconds, then goes outside and asks for the tunnel`() {
        tunnel = Tunnel.DOWN
        val before = clock
        assertEquals(200, get(picture))
        assertEquals(3_000L, clock - before)
        assertTrue(inside.isEmpty())
        assertEquals(listOf(picture), started)
    }

    @Test
    fun `a redirect off the list is not followed outside`() {
        insideAnswer = { throw IOException("down") }
        outsideAnswer = { answer(it, 302, "https://provider.example/a.jpg") }
        assertThrows(IOException::class.java) { get(picture) }
        assertEquals(listOf(picture), outside)
    }

    @Test
    fun `a redirect inside the list is followed, unless the client follows none`() {
        insideAnswer = { throw IOException("down") }
        val moved = "https://image.tmdb.org/b.jpg"
        outsideAnswer = { if (it.url.toString() == moved) answer(it, 200) else answer(it, 302, moved) }
        assertEquals(200, get(picture))
        assertEquals(listOf(picture, moved), outside)
        failed.clear(); outside.clear()
        val code = client(followRedirects = false)
            .newCall(Request.Builder().url(picture).build()).execute().use { it.code }
        assertEquals(302, code)
        assertEquals(listOf(picture), outside)
    }

    @Test
    fun `Calendar pictures, TVMaze's and episode pictures, are on the picture list`() {
        assertTrue("static.tvmaze.com" in AroundVpn.ARTWORK)
        assertTrue("episodes.metahub.space" in AroundVpn.ARTWORK)
    }
}
